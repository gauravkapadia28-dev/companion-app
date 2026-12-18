package com.companionapp.core

import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonObject
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Round 2, item 5: the rotating model pool and the first-run key check. */
class PoolTest {
    private val start = 1_800_000_000_000L

    private val pool = ModelPool(
        enabled = true,
        tries = 3,
        visionJobs = listOf("vision"),
        models = listOf(
            PoolModel("m/a", 40.0),
            PoolModel("m/b", 35.0),
            PoolModel("m/c", 30.0, PoolModel.TIER_CLOSE),
            PoolModel("m/d", 32.0),
            PoolModel("v/only", 30.0, PoolModel.TIER_VISION, vision = true),
            PoolModel("m/sees", 38.0, vision = true),
        ),
    )

    private fun withPool(p: ModelPool): Behaviour {
        val b = repoBehaviour()
        return Behaviour(b.version, b.prompts, b.models.copy(pool = p), b.timing, b.voice, b.guardrails, b.memory, b.life,
            b.outreach, b.scout, b.evolution, b.testing, b.loops, b.shaping, b.tags, b.stance, b.feelings, b.options)
    }

    // ---- the order ----

    @Test fun orderTakesThreeNeverVisionOnlyAndSkipsBlocked() {
        repeat(20) { seed ->
            val o = PoolPick.order(pool, "compose", emptyMap(), setOf("m/a"), seed.toLong())
            assertEquals(3, o.size)
            assertFalse("m/a" in o, "a blocked model is left out")
            assertFalse("v/only" in o, "a vision-only model never answers text jobs")
            assertEquals(o.distinct(), o)
        }
    }

    @Test fun visionJobsOnlyGetModelsThatSee() {
        val o = PoolPick.order(pool, "vision", emptyMap(), emptySet(), 1)
        assertEquals(setOf("v/only", "m/sees"), o.toSet())
    }

    @Test fun modelsFoundOutAreLeftOutAndTheOrderRotates() {
        val states = mapOf("m/b" to PoolState("m/b", start, ok = false, reason = "gone"))
        val firsts = (0L until 40L).map { PoolPick.order(pool, "compose", states, emptySet(), it) }
        assertTrue(firsts.none { "m/b" in it })
        assertTrue(firsts.map { it.first() }.toSet().size > 1, "different models go first on different days")
    }

    @Test fun disabledOrEmptyPoolAppliesToNothing() {
        assertFalse(pool.copy(enabled = false).appliesTo("compose"))
        assertFalse(pool.copy(models = emptyList()).appliesTo("compose"))
        assertFalse(pool.appliesTo("embed"))
        assertTrue(PoolPick.order(pool.copy(enabled = false), "compose", emptyMap(), emptySet(), 1).isEmpty())
    }

    // ---- the router's plan ----

    @Test fun repoPoolIsOnAndCoversTheReplyJob() {
        val b = repoBehaviour(pool = true)
        assertTrue(b.models.pool.enabled)
        assertTrue(b.models.pool.appliesTo("compose"))
        assertFalse(b.models.pool.appliesTo("embed"))
        assertEquals(0.15, b.models.pool.maxInputUsdPerM)
        assertEquals(0.60, b.models.pool.maxOutputUsdPerM)
        assertTrue(b.models.pool.candidates("vision").all { it.vision })
    }

    @Test fun poolModelsComeFirstThenTheJobsOwnAsLastResort() {
        val b = repoBehaviour(pool = true)
        val r = Router(FakeClient { _, _ -> "ok" }, InMemoryStore(), { b }, { UserSettings() }, FixedClock(start))
        val plan = r.plan("compose")
        val own = b.models.jobs.getValue("compose").let { listOfNotNull(it.model, it.fallback) + it.fallbacks }
        assertEquals(b.models.pool.tries, plan.takeWhile { it.fromPool }.size)
        assertEquals(own.toSet(), plan.dropWhile { it.fromPool }.map { it.model }.toSet())
        assertTrue(plan.dropWhile { it.fromPool }.none { it.fromPool })
    }

    @Test fun withoutThePoolThePlanIsTheJobsOwnChain() {
        val b = repoBehaviour()
        val r = Router(FakeClient { _, _ -> "ok" }, InMemoryStore(), { b }, { UserSettings() }, FixedClock(start))
        val c = b.models.jobs.getValue("compose")
        assertEquals(listOfNotNull(c.model, c.fallback) + c.fallbacks, r.chain("compose"))
        assertTrue(r.plan("compose").none { it.fromPool })
    }

    @Test fun aPinnedModelOrTheUsersOwnTurnsSkipThePool() {
        val b = repoBehaviour(pool = true)
        val pinned = Router(FakeClient { _, _ -> "ok" }, InMemoryStore(), { b }, { UserSettings(replyModel = "x/mine") }, FixedClock(start))
        assertEquals("x/mine", pinned.chain("compose").first())
        assertTrue(pinned.plan("compose").none { it.fromPool })
        val cycling = Router(FakeClient { _, _ -> "ok" }, InMemoryStore(), { b },
            { UserSettings(cycleModels = mapOf("compose" to listOf("u/one", "u/two"))) }, FixedClock(start))
        assertTrue(cycling.plan("compose").none { it.fromPool })
        assertTrue(cycling.chain("compose", "o/only") == listOf("o/only"))
    }

    @Test fun poolCallsCarryThePriceCeilingAndZeroRetention() = runTest {
        val server = MockWebServer()
        server.enqueue(MockResponse().setBody("""{"model":"m","provider":"P","choices":[{"message":{"content":"hi"}}],"usage":{"cost":0}}"""))
        server.enqueue(MockResponse().setBody("""{"model":"m","provider":"P","choices":[{"message":{"content":"hi"}}],"usage":{"cost":0}}"""))
        server.start()
        val client = OpenRouterClient({ "test-key" }, server.url("/api/v1").toString().trimEnd('/'))
        val b = withPool(pool)
        val r = Router(client, InMemoryStore(), { b }, { UserSettings() }, FixedClock(start))
        r.call("compose", listOf(ChatMessage("user", "hi")))
        val pooled = server.takeRequest().body.readUtf8()
        assertTrue(""""max_price":{"prompt":0.15,"completion":0.6}""" in pooled, pooled)
        assertTrue(""""zdr":true""" in pooled)
        r.call("compose", listOf(ChatMessage("user", "hi")), modelOverride = "x/pinned")
        val pinned = server.takeRequest().body.readUtf8()
        assertFalse("max_price" in pinned, "a model you picked yourself isn't held to the pool's ceiling")
        assertTrue(""""zdr":true""" in pinned)
        server.shutdown()
    }

    @Test fun aModelOverTheCeilingIsSkippedUntilItWorksAgain() = runTest {
        val tried = mutableListOf<String>()
        var refuse = true
        val client = object : OpenRouterClient({ "k" }) {
            override suspend fun chat(model: String, messages: List<ChatMessage>, maxTokens: Int, temperature: Double,
                                      policy: ProviderPolicy, reasoning: JsonObject?): LlmResult {
                tried += model
                if (refuse && policy.maxPrice != null) throw LlmException("no", 404,
                    """{"error":{"message":"No endpoints found that satisfy max_price"}}""")
                return LlmResult("ok", model, "P", 1, 1, 0, 0.0, 1)
            }
        }
        val b = withPool(pool.copy(models = listOf(PoolModel("m/a", 40.0))))
        val store = InMemoryStore()
        val clock = FixedClock(start)
        val r = Router(client, store, { b }, { UserSettings() }, clock)
        val first = r.call("compose", listOf(ChatMessage("user", "x")))
        assertEquals("m/a", tried.first())
        assertTrue(first.model != "m/a" || tried.size > 1, "the job's own models answered after the pool refused")
        assertNotNull(store.get(Router.KEY_OVER_PRICE + "m/a"))
        assertTrue(r.plan("compose").none { it.fromPool }, "marked over the ceiling, it is left out for a day")
        assertTrue(r.privacyWarnings().isEmpty(), "being over price is not a privacy warning")
        clock.advance(86_400_001L)
        refuse = false
        assertTrue(r.plan("compose").first().fromPool, "after a day it is tried again")
        r.call("compose", listOf(ChatMessage("user", "x")))
        assertNull(store.get(Router.KEY_OVER_PRICE + "m/a"))
    }

    // ---- the daily check ----

    private fun keeper(store: Store, clock: FixedClock, endpoints: suspend (String) -> List<EndpointInfo>,
                       probe: suspend (String) -> LlmResult) = PoolKeeper(store, clock, { pool }, endpoints, probe)

    @Test fun keeperChecksEveryModelOnceADay() = runTest {
        val store = InMemoryStore()
        val clock = FixedClock(start)
        val probed = mutableListOf<String>()
        val k = keeper(store, clock, { id ->
            when (id) {
                "m/b" -> throw LlmException("gone", 404)
                "m/c" -> listOf(EndpointInfo("Dear", 0.50, 2.00, 0, 1.0))
                "m/d" -> listOf(EndpointInfo("Down", 0.05, 0.10, -2, 0.0))
                else -> listOf(EndpointInfo("Pricey", 0.40, 1.00, 0, 1.0), EndpointInfo("Cheap", 0.03, 0.12, 0, 1.0))
            }
        }) { id -> probed += id; LlmResult("ok", id, "Cheap", 1, 1, 0, 0.0, 1) }
        assertTrue(k.due())
        val found = k.refresh().associateBy { it.id }
        assertFalse(found.getValue("m/b").ok)
        assertEquals("OpenRouter no longer lists it", found.getValue("m/b").reason)
        assertFalse(found.getValue("m/c").ok, "every provider above the ceiling")
        assertFalse(found.getValue("m/d").ok, "no provider up")
        assertTrue(found.getValue("m/a").ok)
        assertEquals("Cheap", found.getValue("m/a").provider)
        assertEquals(0.03, found.getValue("m/a").inUsdPerM)
        assertEquals(setOf("m/a", "v/only", "m/sees"), probed.toSet(), "only models that could pass are called")
        assertFalse(k.due())
        clock.advance(25 * 3_600_000L)
        assertTrue(k.due())
        assertEquals(found.getValue("m/a"), k.state("m/a"))
    }

    @Test fun aCapOrKeyProblemDoesNotCountAgainstAModel() = runTest {
        val store = InMemoryStore()
        val clock = FixedClock(start)
        var problem: Exception = CapReachedException(0.5, 0.5)
        val k = keeper(store, clock, { listOf(EndpointInfo("P", 0.05, 0.2, 0, 1.0)) }) { throw problem }
        assertTrue(k.refresh().all { it.ok })
        problem = LlmException("no credit", 402)
        assertTrue(k.refresh(force = true).all { it.ok })
        problem = LlmException("No endpoints found matching your data policy", 404, """{"error":{"message":"zdr"}}""")
        assertTrue(k.refresh(force = true).none { it.ok })
    }

    @Test fun refreshIfDueNeverThrows() = runTest {
        val client = object : OpenRouterClient({ "k" }) {
            override suspend fun endpoints(model: String): List<EndpointInfo> = throw IllegalStateException("boom")
            override suspend fun chat(model: String, messages: List<ChatMessage>, maxTokens: Int, temperature: Double,
                                      policy: ProviderPolicy, reasoning: JsonObject?): LlmResult = throw IllegalStateException("boom")
        }
        val r = Router(client, InMemoryStore(), { withPool(pool) }, { UserSettings() }, FixedClock(start))
        r.refreshPoolIfDue()
        assertTrue(r.poolKeeper.states().values.none { it.ok })
    }

    // ---- the first-run key check (item 1) ----

    private val keyBody = """{"data":{"label":"sk-or-v1-abc","limit":null,"limit_remaining":null,"usage":0.12,"is_free_tier":false}}"""
    private val okReply = """{"model":"m","provider":"P","choices":[{"message":{"content":"ok"}}],"usage":{"cost":0}}"""

    @Test fun keyCheckAsksTheKeyThenTheReplyModelWithReasoningOff() = runTest {
        val server = MockWebServer()
        server.enqueue(MockResponse().setBody(keyBody))
        server.enqueue(MockResponse().setBody(okReply))
        server.start()
        val client = OpenRouterClient({ "test-key" }, server.url("/api/v1").toString().trimEnd('/'))
        val r = Router(client, InMemoryStore(), { repoBehaviour() }, { UserSettings() }, FixedClock(start))
        val result = assertIs<KeyCheck.KeyOk>(r.checkKey())
        assertNotNull(result.reply)
        assertNull(result.modelProblem)
        assertEquals("/api/v1/key", server.takeRequest().path)
        val chat = server.takeRequest().body.readUtf8()
        assertTrue(""""max_tokens":64""" in chat, chat)
        assertTrue(""""enabled":false""" in chat, chat)
        server.shutdown()
    }

    @Test fun aRefusedKeySaysSoWithoutCallingAModel() = runTest {
        val server = MockWebServer()
        server.enqueue(MockResponse().setResponseCode(401).setBody("""{"error":{"message":"No auth credentials found"}}"""))
        server.start()
        val client = OpenRouterClient({ "bad" }, server.url("/api/v1").toString().trimEnd('/'))
        val r = Router(client, InMemoryStore(), { repoBehaviour() }, { UserSettings() }, FixedClock(start))
        assertIs<KeyCheck.BadKey>(r.checkKey())
        assertEquals(1, server.requestCount)
        server.shutdown()
    }

    @Test fun aGoodKeyStaysGoodWhenTheModelDoesNotAnswer() = runTest {
        val server = MockWebServer()
        server.enqueue(MockResponse().setBody(keyBody))
        repeat(4) { server.enqueue(MockResponse().setResponseCode(503).setBody("""{"error":{"message":"busy"}}""")) }
        server.start()
        val client = OpenRouterClient({ "test-key" }, server.url("/api/v1").toString().trimEnd('/'))
        val r = Router(client, InMemoryStore(), { repoBehaviour() }, { UserSettings() }, FixedClock(start))
        val result = assertIs<KeyCheck.KeyOk>(r.checkKey())
        assertNull(result.reply)
        assertNotNull(result.modelProblem)
        server.shutdown()
    }

    @Test fun noKeyAndNoCredit() = runTest {
        val none = Router(OpenRouterClient({ null }), InMemoryStore(), { repoBehaviour() }, { UserSettings() }, FixedClock(start))
        assertIs<KeyCheck.NoKey>(none.checkKey())
        val server = MockWebServer()
        server.enqueue(MockResponse().setBody("""{"data":{"label":"k","limit":5.0,"limit_remaining":0.0,"usage":5.0,"is_free_tier":false}}"""))
        server.start()
        val client = OpenRouterClient({ "test-key" }, server.url("/api/v1").toString().trimEnd('/'))
        val r = Router(client, InMemoryStore(), { repoBehaviour() }, { UserSettings() }, FixedClock(start))
        assertIs<KeyCheck.NoCredit>(r.checkKey())
        server.shutdown()
    }
}
