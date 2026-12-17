package com.companionapp.core

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonPrimitive
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer
import java.io.File
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

class AuditRegressionTest {
    private val date = LocalDate.of(2026, 3, 8)
    private val zone = ZoneId.of("America/New_York")
    private val now = date.atTime(0, 30).atZone(zone).toInstant().toEpochMilli()
    private val behaviour by lazy {
        val dir = listOf(File("behaviour"), File("../behaviour")).first { it.isDirectory }
        Behaviour.load { path -> dir.resolve(path).takeIf { it.isFile }?.readText() }
    }

    private fun modelClient(reply: (String) -> String): OpenRouterClient {
        val http = OkHttpClient.Builder().addInterceptor { chain ->
            val request = chain.request()
            val body = Buffer()
            request.body?.writeTo(body)
            val content = JsonPrimitive(reply(body.readUtf8()))
            val json = """{"id":"test","model":"test/model","choices":[{"message":{"role":"assistant","content":$content},"finish_reason":"stop"}],"usage":{"prompt_tokens":1,"completion_tokens":1,"cost":0.0}}"""
            Response.Builder().request(request).protocol(Protocol.HTTP_1_1).code(200).message("OK")
                .body(json.toResponseBody("application/json".toMediaType())).build()
        }.build()
        return OpenRouterClient({ "test-key" }, http = http)
    }

    private fun engine(
        store: Store, clock: FixedClock, client: OpenRouterClient,
        settings: UserSettings = UserSettings(pacing = false, evolution = false, dailyCapUsd = 1.0),
    ): CompanionEngine =
        CompanionEngine(store, Router(client, store, { behaviour }, { settings }, clock), { behaviour }, { settings }, clock)

    private fun cappedStore(clock: FixedClock, reset: Long): Store = object : Store by InMemoryStore() {
        override fun costSince(at: Long): Double = if (clock.now() < reset) 2.0 else 0.0
    }

    @Test fun cancelledRevocationCheckIsNotTreatedAsAnEmptyList() = runBlocking {
        val store = InMemoryStore()
        val cancelled = CancellationException("cancelled during revocation check")
        val source = object : BehaviourSource {
            override suspend fun tags(): List<String> = emptyList()
            override suspend fun revoked(): Set<String> = throw cancelled
            override suspend fun files(tag: String): Map<String, String> = error("unexpected download")
        }
        val sync = BehaviourSync(store, { null }, FixedClock(now, zone)) { source }

        assertSame(cancelled, assertFailsWith<CancellationException> { sync.check() })
        assertNull(sync.state().lastCheck)
    }

    @Test fun modelOperationListMustBeExplicitAndValid() {
        fun items(text: String) = checkNotNull(extractJsonObject(text)).modelObjects("items") { "op" in it }

        assertEquals(0, items("""{"items":[]}""").size)
        assertFailsWith<IllegalStateException> { items("""{}""") }
        assertFailsWith<IllegalStateException> { items("""{"items":{}}""") }
        assertFailsWith<IllegalStateException> { items("""{"items":[{"op":"add"},{}]}""") }
    }

    @Test fun cappedExchangeRetriesTheSameMessageAtLocalMidnight() = runBlocking {
        val clock = FixedClock(now, zone)
        val midnight = clock.at(date.plusDays(1), LocalTime.MIDNIGHT)
        val store = cappedStore(clock, midnight)
        val engine = engine(store, clock, modelClient {
            assertTrue(clock.now() >= midnight)
            """{"needs_reply":true,"move":"reply","bubbles":["hello back"],"ok":true}"""
        })
        engine.receiveUserMessage("hello")
        val id = store.messagesAfter(0L).single().id

        val failed = assertIs<ExchangeOutcome.Failed>(engine.runDueExchange())
        assertEquals(midnight, failed.nextDueAt)
        assertEquals(midnight, engine.dueAt())
        assertNull(store.get(CompanionEngine.KEY_LAST_ANSWERED))
        assertEquals(listOf(id), store.messagesAfter(0L).filter { it.role == Role.USER }.map { it.id })

        clock.time = midnight - 1
        assertEquals(ExchangeOutcome.NotYet(midnight), engine.runDueExchange())
        clock.time = midnight
        assertTrue(assertIs<ExchangeOutcome.Replied>(engine.runDueExchange()).messages.isNotEmpty())
        assertEquals(id.toString(), store.get(CompanionEngine.KEY_LAST_ANSWERED))
        assertNull(engine.dueAt())
    }

    @Test fun simulationMaintenanceLetsTheCapReachTheBudgetHandler() = runBlocking {
        val clock = FixedClock(now, zone)
        val store = cappedStore(clock, clock.at(date.plusDays(1), LocalTime.MIDNIGHT))
        val client = modelClient { error("The cap should stop the call before HTTP") }
        val engine = engine(store, clock, client)
        val simulation = Simulation(engine, client)
        store.addMessage(Message(role = Role.USER, text = "hello", createdAt = now))

        assertFailsWith<CapReachedException> {
            simulation.simulationStep { engine.memory.nightly(stopOnCap = true) }
        }
        assertNull(store.get(MemoryKeeper.KEY_NIGHTLY_DONE))
    }

    @Test fun malformedCurationLeavesTheNightUnfinishedAndDefersRetry() = runBlocking {
        val store = InMemoryStore()
        val clock = FixedClock(now, zone)
        val replies = ArrayDeque(listOf("""{"items":[]}""", """{}""", """{"ops":[]}"""))
        val memory = engine(store, clock, modelClient { replies.removeFirst() }).memory
        clock.time = memory.nightlyDueAt()
        store.addMessage(Message(role = Role.USER, text = "hello", createdAt = clock.now()))

        assertTrue(memory.nightly().errors.any { it.startsWith("curation:") })
        assertNull(store.get(MemoryKeeper.KEY_CURATED_AT))
        assertNull(store.get(MemoryKeeper.KEY_NIGHTLY_DONE))
        val retry = memory.nightlyDueAt()
        assertEquals(clock.now() + 30 * 60_000L, retry)

        clock.time = retry
        assertEquals(emptyList(), memory.nightly().errors)
        assertEquals(retry.toString(), store.get(MemoryKeeper.KEY_CURATED_AT))
        assertEquals(clock.zoned(retry).toLocalDate().toString(), store.get(MemoryKeeper.KEY_NIGHTLY_DONE))
        assertNull(store.get(MemoryKeeper.KEY_NIGHTLY_WAIT))
    }

    @Test fun failedPlanSaveRestoresStoryAndCastBeforeRetry() = runBlocking {
        val ledger = InMemoryStore()
        var failPlanSave = false
        val store = object : Store by ledger {
            override fun putRecord(kind: String, key: String, json: String?) {
                if (failPlanSave && kind == LifeRecords.K_PLAN && key == date.toString()) {
                    failPlanSave = false
                    error("plan write failed")
                }
                ledger.putRecord(kind, key, json)
            }
        }
        val clock = FixedClock(now, zone)
        val life = engine(store, clock, modelClient {
            """{"plan":[],"steps":[{"id":"audit-story","text":"I tried watercolours"}],"new_people":[{"name":"Jo"}]}"""
        }).life
        val originalPlan = life.ensureDay(date)
        val story = Storyline("audit-story", "Art class", "self", "other", 0, nextStepOn = date.toString())
        life.records.saveStory(story)
        failPlanSave = true

        assertFailsWith<IllegalStateException> { life.planDay(date) }
        assertEquals(originalPlan, life.records.plan(date.toString()))
        assertEquals(listOf(story), life.records.storylines())
        assertTrue(life.records.cast().isEmpty())

        assertTrue(life.planDay(date))
        assertEquals("nightly", life.records.plan(date.toString())?.source)
        assertEquals(1, life.records.storylines().single().steps.size)
        assertEquals("Jo", life.records.cast().single().name)
    }

    @Test fun malformedOutreachDraftDoesNotCommitThreadUpdates() = runBlocking {
        val store = InMemoryStore()
        val clock = FixedClock(now, zone)
        val replies = ArrayDeque(listOf(
            """{"ideas":[{"topic":"the art class","matters":10,"timely":1,"best_at":"11:00"}],"threads":[{"topic":"the art class"}]}""",
            """{}""",
        ))
        val engine = engine(store, clock, modelClient { replies.removeFirst() },
            UserSettings(outreach = true, evolution = false, dailyCapUsd = 1.0))
        engine.saveCharacter(CharacterCard())

        assertFailsWith<IllegalStateException> { engine.outreach.plan() }
        assertTrue(replies.isEmpty())
        assertTrue(engine.loops.open().isEmpty())
        assertTrue(engine.outreach.pending().isEmpty())
        assertNull(store.get(Outreach.KEY_PLANNED))
        assertNull(store.get(Outreach.KEY_PLANNED_AT))
    }

    @Test fun captureCursorCannotPassAnUndeliveredLowerId() = runBlocking {
        val store = InMemoryStore()
        val clock = FixedClock(now, zone)
        val requests = mutableListOf<String>()
        var output = """{}"""
        val memory = engine(store, clock, modelClient { request ->
            requests += request
            output
        }).memory
        val first = store.addMessage(Message(role = Role.USER, text = "first", createdAt = now - 2))
        val delivery = now + 60_000L
        val pending = store.addMessage(Message(role = Role.COMPANION, text = "pending",
            createdAt = now - 1, deliverAt = delivery))
        val later = store.addMessage(Message(role = Role.USER, text = "later", createdAt = now))

        assertEquals(listOf(first, later, pending), store.messagesAfter(0L).map { it.id })
        memory.capture(force = true)
        assertNull(store.get(MemoryKeeper.KEY_CAPTURED))

        output = """{"items":[]}"""
        memory.capture(force = true)
        assertEquals(first.toString(), store.get(MemoryKeeper.KEY_CAPTURED))
        assertTrue("[#$later]" !in requests.last())
        memory.capture(force = true)
        assertEquals(2, requests.size)
        assertEquals(first.toString(), store.get(MemoryKeeper.KEY_CAPTURED))

        clock.time = delivery
        memory.capture(force = true)
        assertEquals(later.toString(), store.get(MemoryKeeper.KEY_CAPTURED))
        assertEquals(3, requests.size)
        assertTrue("[#$pending]" in requests.last())
        assertTrue("[#$later]" in requests.last())
    }
}
