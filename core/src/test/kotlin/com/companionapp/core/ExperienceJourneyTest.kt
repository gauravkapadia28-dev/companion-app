package com.companionapp.core

import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonObject
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import java.io.File
import java.time.LocalDate
import java.time.LocalTime
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Round 4, A6 (try living with the choices): the nine journeys of `a6-experience.md` and the dated ledger
 * from Friday 2027-01-08 to Tuesday 2027-01-12, all local with fixed clocks, fake providers and synthetic
 * profiles. Every assertion about the model is made on the serialized request captured at the provider
 * boundary BEFORE the fake answers; a scripted reply is only delivery evidence.
 */
class ExperienceJourneyTest {
    private val zone = FixedClock(0)
    private val friday = LocalDate.of(2027, 1, 8)
    private val saturday = friday.plusDays(1)
    private val sunday = friday.plusDays(2)
    private val monday = friday.plusDays(3)
    private val tuesday = friday.plusDays(4)
    private fun at(d: LocalDate, h: Int, m: Int = 0): Long = zone.at(d, LocalTime.of(h, m))

    // ---- the shared week: Mira, architecture student, café shift Saturdays, short replies ----

    private fun miraCard(): CharacterCard = CharacterCard(
        name = "Mira", age = "22", pronouns = "she/her", city = "Pune", userName = "Alex",
        relationship = "close friend", relationshipKind = "close friend", stage = "middle",
        work = "Studies architecture at college and rebuilds models for studio critiques.",
        home = "A small flat near the architecture college.",
        family = "Her brother Dev is a mechanic in Nashik.",
        friends = "Her friend Leela runs a bookshop.",
        values = "kindness, honesty",
        interests = "Sketching buildings and making paper models.",
        biography = "Failed an exam in her twenties and repeated a year; picked herself up with help.",
        personality = "warm, dry humour; shows care by remembering small details",
        appearance = "short dark hair, round glasses",
        samples = "[banter] lol no way\n[comfort] ugh that's rough",
        voice = VoiceProfile(casing = "lowercase", usualWordsMax = 8),
    )

    /** Mira's Saturday café shift 08:00–14:00, phone away, and her sleep; no jitter so times are exact. */
    private fun cafeRoutine(): Routine = Routine(listOf(
        RoutineBlock(id = "blk_1", days = "Mon,Tue,Wed,Thu,Fri,Sat,Sun", start = "23:30", end = "07:00",
            what = "asleep", where = "home", phone = "asleep", kind = "sleep", jitterMinutes = 0),
        RoutineBlock(id = "blk_2", days = "Sat", start = "08:00", end = "14:00", what = "café shift",
            where = "café", phone = "away", kind = "work", jitterMinutes = 0),
    ))

    private fun testSettings(
        pacing: Boolean = false, outreach: Boolean = false, web: Boolean = false, evolution: Boolean = true,
        dailyCapUsd: Double = 5.0, selective: Boolean = true, quietStart: String = "23:00",
        quietEnd: String = "08:00", openingsPerDay: Int? = null, imagesEnabled: Boolean? = null,
        intimacyModule: Boolean = false,
    ) = UserSettings(selectiveContext = selective, pacing = pacing, slipOneIn = 0.0, outreach = outreach, web = web,
        evolution = evolution, dailyCapUsd = dailyCapUsd, quietStart = quietStart, quietEnd = quietEnd,
        openingsPerDay = openingsPerDay, imagesEnabled = imagesEnabled, intimacyModule = intimacyModule)

    private fun readJson(
        topics: List<String> = emptyList(), query: String = "", needsReply: Boolean = true,
        picture: Boolean = false, extraJson: String = "",
    ): String {
        val t = topics.joinToString(",") { "\"${it.replace("\"", "\\\"")}\"" }
        val extra = if (extraJson.isBlank()) "" else ",$extraJson"
        return """{"wants":"chat","mood":"fine","tone":"light","situation":"banter","matters":1,"topics":[$t],""" +
            """"query":"$query","needs_reply":$needsReply,"sincere_ai_question":false,"picture":$picture,"crisis":false,"note":""$extra}"""
    }

    private fun replyOf(vararg bubbles: String, replyTo: Int? = null, react: String = ""): String {
        val b = bubbles.joinToString(",") { "\"${it.replace("\"", "\\\"")}\"" }
        val rt = replyTo?.let { ",\"reply_to\":$it" } ?: ""
        return """{"move":"reply","bubbles":[$b]$rt$react}"""
    }

    /** A fake OpenRouter boundary: classifies the job from the system prompt, counts calls and never answers first. */
    private class JourneyClient(
        var onRead: (List<ChatMessage>) -> String = { journeyBaseRead() },
        var onCompose: (Int, List<ChatMessage>) -> String = { _, _ -> "{\"move\":\"reply\",\"bubbles\":[\"mhm, tell me\"]}" },
        var onOther: (String, List<ChatMessage>) -> String = { _, _ -> "{}" },
    ) : OpenRouterClient({ "k" }) {
        val calls = mutableListOf<Pair<String, List<ChatMessage>>>()
        var readCount = 0
        var composeCount = 0
        var decisionCount = 0
        var otherCount = 0
        var failComposeWith: (() -> Throwable)? = null

        override suspend fun chat(
            model: String, messages: List<ChatMessage>, maxTokens: Int, temperature: Double,
            policy: ProviderPolicy, reasoning: JsonObject?,
        ): LlmResult {
            val sys = messages.first().content
            val job = when {
                sys.contains("You read the newest") -> "read"
                sys.contains("choose which profile facts") -> "decision"
                sys.contains("You are writing as") -> "compose"
                else -> "other"
            }
            calls += job to messages
            val text = when (job) {
                "read" -> { readCount++; onRead(messages) }
                "decision" -> { decisionCount++; "{\"include\":[],\"exclude\":[],\"reasons\":[]}" }
                "compose" -> {
                    composeCount++
                    failComposeWith?.let { throw it() }
                    onCompose(composeCount, messages)
                }
                else -> { otherCount++; onOther(job, messages) }
            }
            return LlmResult(text, model, "TestProvider", 50, 20, 0, 0.0001, 5)
        }

        override suspend fun embed(model: String, inputs: List<String>, policy: ProviderPolicy): EmbedResult =
            EmbedResult(inputs.map { FakeClient.hashVector(it) }, model, "TestProvider", inputs.size * 10, 0.000001, 3)
    }

    private fun newEngine(
        clock: FixedClock, client: JourneyClient, card: CharacterCard = miraCard(),
        settings: UserSettings = testSettings(), behaviour: Behaviour = repoBehaviour(),
        store: Store = InMemoryStore(), seed: Int = 7,
    ): CompanionEngine {
        val router = Router(client, store, { behaviour }, { settings }, clock)
        return CompanionEngine(store, router, { behaviour }, { settings }, clock, Random(seed)).also { it.saveCharacter(card) }
    }

    private fun behaviourWith(reactRate: Double, base: Behaviour = repoBehaviour()): Behaviour =
        Behaviour(base.version, base.prompts, base.models, base.timing, base.voice.copy(reactRate = reactRate),
            base.guardrails, base.memory, base.life, base.outreach, base.scout, base.evolution, base.testing,
            base.loops, base.shaping, base.tags, base.stance, base.feelings, base.options, base.weekContent)

    private suspend fun exchange(e: CompanionEngine, clock: FixedClock, text: String): ExchangeOutcome.Replied {
        clock.time = maxOf(clock.time, e.receiveUserMessage(text))
        return e.runDueExchange() as ExchangeOutcome.Replied
    }

    private fun composeMessages(c: JourneyClient): List<ChatMessage> = c.calls.last { it.first == "compose" }.second
    private fun composeSystem(c: JourneyClient): String = composeMessages(c).first().content
    private fun composeText(c: JourneyClient): String = composeMessages(c).joinToString("\n") { it.content }
    private fun cardSection(system: String): String =
        system.substringAfter("WHO YOU ARE\n").substringBefore("\n\nHOW YOU TEXT")
    private fun readPrompt(c: JourneyClient): String =
        c.calls.last { it.first == "read" }.second.joinToString("\n") { it.content }

    private fun opening(
        e: CompanionEngine, id: String, date: LocalDate, h: Int, m: Int = 0, staleH: Int, topic: String = "a thing",
        why: String = "why $id", bubbles: List<String> = listOf("bubble $id"), status: String = "pending",
        sentAt: Long? = null, thread: String? = null, followUpId: String? = null, createdAt: Long = 0L,
    ): Opening = Opening(id, date.toString(), at(date, h, m), at(date, staleH, 0), "followup", topic, why, bubbles,
        0.8, createdAt, status, sentAt = sentAt, thread = thread, followUpId = followUpId).also { e.outreach.saveOpening(it) }

    // ---- J1 · Friday «how was the review?» (L-01, L-02) and the change-one-input matrix ----

    @Test fun j1_fridayReviewUsesStudioProjectAndFridayThreadWithoutInventingOutcomes() = runTest {
        val clock = FixedClock(at(friday, 19, 0))
        val store = InMemoryStore()
        val client = JourneyClient(
            onRead = { readJson(topics = listOf("critique", "studio", "project"), query = "critique studio project") },
            onCompose = { _, _ -> replyOf("mm, how did it feel?") },
        )
        val e = newEngine(clock, client, store = store)
        // L-01: the last conversation explicitly mentions Mira's critique on Friday; no result is recorded.
        store.addMessage(Message(role = Role.COMPANION, text = "studio critique is friday morning, still rebuilding the model",
            createdAt = at(friday.minusDays(1), 20)))
        store.addMessage(Message(role = Role.USER, text = "good luck, that studio project is really good",
            createdAt = at(friday.minusDays(1), 20, 1)))
        val critique = e.loops.add("companion", "Mira's studio critique", "event", "Friday 10:00", 4, emptyList(), at(friday.minusDays(1), 20))
        val interview = e.loops.add("user", "design interview", "event", "Monday 11:00", 5, emptyList(), at(friday.minusDays(1), 20))

        // L-02: +1 read +1 compose; the prompt itself carries the studio project and the Friday thread.
        val out = exchange(e, clock, "how was the review?")
        assertEquals(1, client.readCount)
        assertEquals(1, client.composeCount)
        assertEquals(0, client.decisionCount)
        val decision = assertNotNull(e.decisionFor(out.messages.first().exchangeId!!))
        val who = cardSection(composeSystem(client))
        assertTrue("rebuilds models for studio critiques" in who, who)
        assertTrue("studio critique" in composeText(client), "the Friday thread reaches the reply prompt")
        assertFalse("grade" in composeText(client).lowercase(), "no fictitious grade is supplied")
        assertFalse("interview" in who.lowercase(), "the owner's interview is not her event: $who")
        assertEquals("topics", decision.contextMode)
        assertTrue(decision.contextIncluded.any { it.startsWith("work:") }, decision.contextIncluded.toString())
        assertTrue("appearance:0" in decision.contextExcluded, decision.contextExcluded.toString())
        assertTrue("biography:0" in decision.contextExcluded, decision.contextExcluded.toString())
        val read = readPrompt(client)
        assertTrue("Mira's studio critique" in read, "the critique loop is open in the read: $read")
        assertTrue("design interview" in read, "the owner's interview loop is a different loop")
        assertEquals(critique.id, e.loops.open().first { "critique" in it.what }.id)
        assertEquals(interview.id, e.loops.open().first { "interview" in it.what }.id)

        // A later dinner question does not pull the whole biography back in.
        clock.time = at(friday, 20, 30)
        client.onRead = { readJson() }
        client.onCompose = { _, _ -> replyOf("pasta probably") }
        val dinner = exchange(e, clock, "what's for dinner?")
        val dinnerPrompt = composeText(client)
        for (unrelated in listOf("failed an exam", "Her brother Dev", "Her friend Leela", "round glasses")) {
            assertFalse(unrelated in dinnerPrompt, "a dinner question dragged in '$unrelated'")
        }
        val dinnerDecision = assertNotNull(e.decisionFor(dinner.messages.first().exchangeId!!))
        assertTrue("biography:0" in dinnerDecision.contextExcluded, dinnerDecision.contextExcluded.toString())

        // Change the question from "the review" to "my interview": the owner's date and event, no invented result.
        clock.time = at(monday, 19, 0)
        client.onRead = { readJson(topics = listOf("interview", "design"), query = "interview design") }
        client.onCompose = { _, _ -> replyOf("how do you think it went?") }
        exchange(e, clock, "how did my interview go?")
        val interviewPrompt = composeText(client)
        val interviewWho = cardSection(composeSystem(client))
        assertTrue("design interview" in interviewPrompt, "the owner's interview follow-up reaches the prompt")
        assertFalse("interview" in interviewWho.lowercase(), "still not turned into her own fact")
        assertFalse("grade" in interviewPrompt.lowercase(), "no outcome is invented for either event")
        assertFalse("failed an exam" in interviewPrompt, "her unrelated biography stayed out")
    }

    // ---- J2 · Saturday: three quick texts, a quoted message and an emoji (L-03) ----

    @Test fun j2_saturdayThreeQuickTextsQuoteAndEmojiKeepIdentityAndOrderAndForceSkipsTimingOnly() = runTest {
        val clock = FixedClock(at(saturday, 9, 0))
        lateinit var eRef: CompanionEngine
        val client = JourneyClient(
            onRead = { readJson() },
            onCompose = { _, _ ->
                assertTrue(eRef.replying(), "the in-flight flag shows Responding while generating")
                "{\"move\":\"reply\",\"bubbles\":[\"on break https://bad.example/x\",\"talk in a bit\"]," +
                    "\"reply_to\":1,\"react\":{\"to\":2,\"emoji\":\"😊\"}}"
            },
        )
        val e = newEngine(clock, client, settings = testSettings(pacing = true), behaviour = behaviourWith(reactRate = 1.0))
        eRef = e
        e.life.records.saveRoutine(cafeRoutine())
        e.life.replanFrom(saturday)
        assertEquals(Availability.BUSY_AWAY, e.liveState(at(saturday, 9)).availability)
        assertEquals("café shift", e.liveState(at(saturday, 9)).activity)
        val earlier = e.store.addMessage(Message(role = Role.COMPANION, text = "night! good luck at the cafe tomorrow",
            createdAt = at(friday, 22)))

        // Three quick texts, one of them quoting her earlier message, plus an emoji reaction.
        val start = at(saturday, 9, 0)
        val due1 = e.receiveUserMessage("morning!")
        clock.time = start + 20_000
        e.receiveUserMessage("busy?", replyTo = earlier)
        clock.time = start + 40_000
        e.receiveUserMessage("the model is still on the table lol")
        e.reactAsUser(earlier, "😂")
        val users = e.store.recentMessages(20).filter { it.role == Role.USER }
        assertEquals(listOf("morning!", "busy?", "the model is still on the table lol"), users.map { it.text }, "order kept")
        assertEquals(earlier, e.reactions.replyTo(users[1].id), "quote target kept")
        val reaction = e.reactions.on(earlier, clock.now()).single()
        assertEquals("😂", reaction.emoji)
        assertEquals("user", reaction.role)
        assertTrue(due1 > start, "phone away delays the normal response")
        assertTrue(e.transcript(e.character(), e.store.recentMessages(20)).contains("(replying to \"night! good luck"),
            "displayed history keeps the quote")

        // Get reply now: Responding until delivery, repeated tap harmless, force skips timing only.
        val tap1 = assertNotNull(e.replyNow())
        assertEquals(tap1, e.replyNow(), "a repeated tap is harmless")
        assertTrue(e.forcedWaitingNow(), "shows as Responding while the forced turn waits")
        clock.time = tap1
        val out = e.runDueExchange() as ExchangeOutcome.Replied
        assertFalse(e.replying())
        assertFalse(e.forcedWaitingNow())
        assertNull(e.dueAt())
        assertTrue(out.messages.all { it.deliverAt == tap1 && it.typingMs == 0L }, "force skips pacing only")
        assertEquals(listOf("on break", "talk in a bit"), out.messages.map { it.text }, "order kept, unapproved link stripped")
        val first = out.messages.first()
        assertEquals(earlier, e.reactions.replyTo(first.id), "her reply quotes the message")
        val tapback = e.reactions.on(users[0].id, clock.now() + 10_000).single { it.role == "companion" }
        assertEquals("😊", tapback.emoji, "reaction identity kept")
        val d = assertNotNull(e.decisionFor(first.exchangeId!!))
        assertTrue(d.forced && d.busy)
        assertEquals(1, client.readCount)
        assertEquals(1, client.composeCount)
        assertNull(e.store.get(CompanionEngine.KEY_FORCE))
        assertNull(e.store.get(CompanionEngine.KEY_PENDING_TURN))
        val read = readPrompt(client)
        assertTrue("reacted 😂" in read, "the reaction cue reached the read")
        assertTrue("the model is still on the table lol" in read, "all three quick texts arrived together")
        assertTrue("Never use pressure or guilt" in composeSystem(client), "the no-guilt rule stays in every prompt")
    }

    // ---- J3 / A6.2 · interrupted operations, ledger I-01 to I-06, provider-call deltas ----

    @Test fun j3_stopsAfterTheMessageAfterTheForceAndDuringTheProviderRequest() = runTest {
        // I-01: stop after the user message is persisted, before its due time is stored: 0 provider calls.
        val backing = InMemoryStore()
        class Stop : Error()
        val dyingStore = object : Store by backing {
            var armed = true
            override fun put(key: String, value: String?) {
                if (armed && key == CompanionEngine.KEY_DUE && value != null) { armed = false; throw Stop() }
                backing.put(key, value)
            }
        }
        val clock = FixedClock(at(saturday, 9, 0))
        val client0 = JourneyClient()
        val first = newEngine(clock, client0, store = dyingStore)
        assertFailsWith<Stop> { first.receiveUserMessage("you around?") }
        assertEquals("you around?", backing.recentMessages(10).last { it.role == Role.USER }.text, "the user bubble is durable")
        assertNull(backing.get(CompanionEngine.KEY_DUE))
        assertEquals(0, client0.readCount + client0.composeCount, "no provider call at interruption point 1")
        val client1 = JourneyClient()
        val reopened = newEngine(clock, client1, store = backing)
        assertNull(reopened.recoverPendingWork(), "nothing was due yet")
        assertEquals(0, client1.readCount + client1.composeCount)
        assertNull(reopened.dueAt())

        // I-02: stop after the forced marker: KEY_DUE=now, KEY_FORCE=1, KEY_FORCE_TURN names the user message.
        val store2 = InMemoryStore()
        val clock2 = FixedClock(at(saturday, 10, 0))
        val client2 = JourneyClient(onCompose = { _, _ -> replyOf("here now") })
        val e2 = newEngine(clock2, client2, store = store2)
        e2.receiveUserMessage("you there?")
        val pendingId = store2.recentMessages(10).last { it.role == Role.USER }.id
        val tapped = assertNotNull(e2.replyNow())
        assertEquals(tapped.toString(), store2.get(CompanionEngine.KEY_DUE))
        assertEquals("1", store2.get(CompanionEngine.KEY_FORCE))
        assertEquals("m:$pendingId", store2.get(CompanionEngine.KEY_FORCE_TURN))
        assertEquals(0, client2.readCount + client2.composeCount, "no provider call from the tap alone")
        assertEquals(tapped, e2.replyNow(), "repeated tap is harmless")
        clock2.time = maxOf(clock2.time, tapped)
        val out2 = e2.runDueExchange() as ExchangeOutcome.Replied
        assertEquals(1, client2.readCount)
        assertEquals(1, client2.composeCount)
        assertTrue(e2.decisionFor(out2.messages.first().exchangeId!!)!!.forced)
        assertNull(store2.get(CompanionEngine.KEY_FORCE), "force is consumed exactly once")

        // I-03: stop during the provider request: one compose in flight, pending-turn marker survives.
        val store3 = InMemoryStore()
        val clock3 = FixedClock(at(saturday, 11, 0))
        val dying = JourneyClient()
        dying.failComposeWith = { Error("simulated process death during the provider request") }
        val e3 = newEngine(clock3, dying, store = store3)
        e3.receiveUserMessage("you there?")
        e3.replyNow()
        clock3.time = maxOf(clock3.time, assertNotNull(e3.dueAt()))
        assertFailsWith<Error> { e3.runDueExchange() }
        assertEquals(1, dying.readCount)
        assertEquals(1, dying.composeCount, "one compose call was in flight")
        assertNotNull(store3.get(CompanionEngine.KEY_PENDING_TURN))
        assertEquals("1", store3.get(CompanionEngine.KEY_FORCE))
        assertNull(store3.get(CompanionEngine.KEY_DUE))
        val recoveredClient = JourneyClient(onCompose = { _, _ -> replyOf("here now") })
        val restarted = newEngine(clock3, recoveredClient, store = store3)
        val due3 = assertNotNull(restarted.recoverPendingWork())
        assertNull(store3.get(CompanionEngine.KEY_PENDING_TURN))
        clock3.time = maxOf(clock3.time, due3)
        val out3 = restarted.runDueExchange() as ExchangeOutcome.Replied
        assertEquals(listOf("here now"), out3.messages.map { it.text })
        assertTrue(restarted.decisionFor(out3.messages.first().exchangeId!!)!!.forced)
        assertEquals(1, store3.recentMessages(50).count { it.role == Role.COMPANION && it.kind == Message.KIND_TEXT },
            "one delivered exchange, never two")
        assertEquals(1, recoveredClient.readCount)
        assertEquals(1, recoveredClient.composeCount)
    }

    @Test fun j3_secondMessageDuringAnActiveExchangeKeepsItsOwnTurn() = runTest {
        val clock = FixedClock(at(saturday, 12, 0))
        var injected = false
        lateinit var eRef: CompanionEngine
        val client = JourneyClient(
            onRead = {
                if (!injected) { injected = true; eRef.receiveUserMessage("also one more thing") }
                readJson()
            },
            onCompose = { _, _ -> replyOf("mhm") },
        )
        val e = newEngine(clock, client)
        eRef = e
        val firstDue = e.receiveUserMessage("first one")
        clock.time = maxOf(clock.time, firstDue)
        val out = e.runDueExchange() as ExchangeOutcome.Replied
        val users = e.store.recentMessages(20).filter { it.role == Role.USER }
        assertEquals(2, users.size, "both user bubbles are visible and kept")
        assertEquals(users[0].id.toString(), e.store.get(CompanionEngine.KEY_LAST_ANSWERED), "the first exchange answers only the first")
        assertTrue(out.messages.all { it.exchangeId == out.messages.first().exchangeId })
        assertNotNull(e.store.get(CompanionEngine.KEY_DUE), "the second message kept its own due time")
        assertEquals(1, client.readCount)
        assertEquals(1, client.composeCount, "the second message did not join the first exchange")
        clock.time = maxOf(clock.time, assertNotNull(e.dueAt()))
        val second = e.runDueExchange() as ExchangeOutcome.Replied
        assertTrue(second.messages.isNotEmpty())
        assertEquals(users[1].id.toString(), e.store.get(CompanionEngine.KEY_LAST_ANSWERED))
        assertEquals(2, client.readCount)
        assertEquals(2, client.composeCount)
    }

    @Test fun j3_atomicReplyWriteAndRecoveryAfterAPersistedReplySpendNoExtraCompose() = runTest {
        // I-04: the bubbles are committed in one transaction; an interruption during the write leaves no half reply.
        val backing = InMemoryStore()
        val clock = FixedClock(at(saturday, 13, 0))
        class Interrupted : Error()
        val interrupted = object : Store by backing {
            var writes = 0
            override fun addMessage(m: Message): Long {
                if (m.role == Role.COMPANION && ++writes == 2) throw Interrupted()
                return backing.addMessage(m)
            }
        }
        val client = JourneyClient(onCompose = { _, _ -> replyOf("one", "two") })
        val first = newEngine(clock, client, store = interrupted)
        first.receiveUserMessage("hey")
        first.replyNow()
        assertFailsWith<Interrupted> { first.runDueExchange() }
        assertTrue(backing.recentMessages(20).none { it.role == Role.COMPANION }, "an interrupted write cannot commit half a reply")
        assertNotNull(backing.get(CompanionEngine.KEY_PENDING_TURN))
        val resumed = newEngine(clock, JourneyClient(onCompose = { _, _ -> replyOf("one", "two") }), store = backing)
        assertEquals(clock.now(), resumed.recoverPendingWork())
        val out = resumed.runDueExchange() as ExchangeOutcome.Replied
        assertEquals(listOf("one", "two"), out.messages.map { it.text })
        assertTrue(resumed.decisionFor(out.messages.first().exchangeId!!)!!.forced)
        val bubbles = backing.recentMessages(50).filter { it.role == Role.COMPANION && it.kind == Message.KIND_TEXT }
        assertEquals(2, bubbles.size, "both bubbles of the one reply are delivered")
        assertEquals(1, bubbles.mapNotNull { it.exchangeId }.distinct().size, "one delivered exchange, never two")

        // I-05: death after the reply is durable but before completion markers: recovery calls no model at all.
        val store2 = InMemoryStore()
        val clock2 = FixedClock(at(saturday, 13, 30))
        val e2 = newEngine(clock2, JourneyClient(onCompose = { _, _ -> replyOf("here now") }), store = store2)
        clock2.time = e2.receiveUserMessage("hey")
        val userId = store2.recentMessages(10).last { it.role == Role.USER }.id
        e2.replyNow()
        val out2 = e2.runDueExchange() as ExchangeOutcome.Replied
        val exchangeId = out2.messages.first().exchangeId!!
        store2.put(CompanionEngine.KEY_LAST_ANSWERED, null)
        store2.put(CompanionEngine.KEY_FORCE, "1")
        store2.put(CompanionEngine.KEY_FORCE_TURN, "m:$userId")
        store2.put(CompanionEngine.KEY_PENDING_TURN, "$exchangeId|${clock2.now()}|$userId|")
        val messages = store2.recentMessages(100).size
        val costs = store2.recentCosts(100).size
        val memories = store2.memories().size
        val loops = e2.loops.all().size
        val noCalls = JourneyClient(
            onRead = { error("recovery must not call a model") },
            onCompose = { _, _ -> error("recovery must not call a model") },
        )
        val restarted = newEngine(clock2, noCalls, store = store2)
        assertNull(restarted.recoverPendingWork(), "a persisted reply needs no new schedule")
        assertEquals(userId.toString(), store2.get(CompanionEngine.KEY_LAST_ANSWERED))
        assertNull(store2.get(CompanionEngine.KEY_PENDING_TURN))
        assertNull(store2.get(CompanionEngine.KEY_FORCE))
        assertEquals(0, noCalls.readCount + noCalls.composeCount + noCalls.otherCount, "no duplicate compose charge")
        assertEquals(messages, store2.recentMessages(100).size, "no duplicate bubble")
        assertEquals(costs, store2.recentCosts(100).size, "no duplicate charge")
        assertEquals(memories, store2.memories().size)
        assertEquals(loops, restarted.loops.all().size)
        assertTrue(restarted.runDueExchange() is ExchangeOutcome.Nothing)
    }

    // ---- J4 · Sunday «Actually it's Tuesday» (L-04, L-05) ----

    @Test fun j4_sundayCorrectionMovesTheMondayLoopAndItsOpeningAndKeepsHerFridayCritiqueSeparate() = runTest {
        val clock = FixedClock(at(sunday, 10, 0))
        val store = InMemoryStore()
        val client = JourneyClient(onCompose = { _, _ -> replyOf("ah tuesday, noted") })
        val e = newEngine(clock, client, store = store, settings = testSettings(outreach = true))
        val critique = e.loops.add("companion", "Mira's studio critique", "event", "Friday 10:00", 4, emptyList(), at(friday.minusDays(1), 20))
        val interview = e.loops.add("user", "design interview", "event", "Monday 11:00", 5, emptyList(), at(sunday, 8, 0))
        val afterInterview = interview.followUps.first { it.kind == "after" }
        e.outreach.saveOpening(Opening(
            id = "o-int", date = monday.toString(), sendAt = at(monday, 18, 30), staleAt = at(monday, 22, 0),
            kind = "followup", topic = "how the Monday design interview went", why = "the design interview was on Monday",
            bubbles = listOf("how did the Monday design interview go?"), score = 0.8, createdAt = at(sunday, 7, 0),
            status = "pending", thread = interview.id, followUpId = afterInterview.id,
        ))
        val sentCritique = Opening(
            id = "o-crit", date = friday.toString(), sendAt = at(friday, 18, 30), staleAt = at(friday, 22, 0),
            kind = "followup", topic = "how Mira's studio critique went", why = "her critique was on Friday",
            bubbles = listOf("how did the studio critique go?"), score = 0.8, createdAt = at(friday, 7, 0),
            status = "sent", sentAt = at(friday, 18, 30), thread = critique.id,
        )
        e.outreach.saveOpening(sentCritique)
        val open = e.loops.open()
        val ref = "L${open.indexOfFirst { it.id == interview.id } + 1}"
        client.onRead = { readJson(extraJson = "\"loop_updates\":[{\"loop\":\"$ref\",\"state\":\"moved\",\"new_when\":\"Tuesday 11:00\"}]") }

        // L-04: +1 read +1 compose; the correction retitles the loop and its planned opening.
        exchange(e, clock, "actually it's Tuesday")
        assertEquals(1, client.readCount)
        assertEquals(1, client.composeCount)
        val moved = assertNotNull(e.loops.get(interview.id))
        assertEquals("open", moved.state)
        assertEquals(tuesday, e.life.dateOf(assertNotNull(moved.dueAt)), "the interview loop moved to Tuesday")
        assertTrue("Tuesday" in moved.dueText, moved.dueText)
        val opening = e.outreach.openings().first { it.id == "o-int" }
        assertEquals("pending", opening.status)
        assertEquals(tuesday.toString(), opening.date)
        assertEquals(at(tuesday, 18, 30), opening.sendAt, "same local time on the new day")
        assertTrue("Tuesday" in opening.topic && "Monday" !in opening.topic, opening.topic)
        assertTrue("Tuesday" in opening.bubbles.single() && "Monday" !in opening.bubbles.single(), opening.bubbles.toString())
        assertTrue("Tuesday" in opening.why && "Monday" !in opening.why, opening.why)
        assertEquals(moved.followUps.first { it.kind == "after" && !it.done }.id, opening.followUpId,
            "the opening points at the rescheduled follow-up")
        assertTrue(e.outreach.pending().none { e.life.dateOf(it.sendAt) == monday }, "no Monday opening is left")
        // Her Friday critique opening and loop stay separate and untouched.
        assertEquals(sentCritique, e.outreach.openings().first { it.id == "o-crit" })
        assertTrue(e.loops.open().any { it.id == critique.id })
        // L-05: Monday brings no interview reminder and no provider call.
        val callsBefore = client.readCount + client.composeCount
        clock.time = at(monday, 18, 31)
        val report = e.outreach.deliverDue(background = true)
        assertTrue(report.sent.isEmpty(), "no Monday interview reminder")
        assertTrue(e.store.recentMessages(50).none { it.kind == Message.KIND_OPENING && "interview" in it.text })
        assertEquals(callsBefore, client.readCount + client.composeCount, "no provider call for the corrected day")
        // On Tuesday the corrected opening is the one that goes out, with the recorded reason.
        clock.time = at(tuesday, 18, 31)
        assertEquals(null, e.outreach.gate(opening, clock.now()),
            "the corrected opening can go on Tuesday: ${e.outreach.openings().first { it.id == "o-int" }}")
        val sent = e.outreach.deliverDue(background = true)
        val delivered = assertNotNull(sent.sent.firstOrNull(), "status ${e.outreach.openings().first { it.id == "o-int" }}")
        assertEquals("how did the Tuesday design interview go?", delivered.text)
        assertEquals(opening.why, e.outreach.whyFor(delivered.exchangeId))
    }

    @Test fun j4_closingTheLoopDropsItsPlannedOpeningAndQuietNeverPressures() = runTest {
        val clock = FixedClock(at(monday, 10, 0))
        val client = JourneyClient(onCompose = { _, _ -> replyOf("noted") })
        val e = newEngine(clock, client, settings = testSettings(outreach = true))
        val interview = e.loops.add("user", "design interview", "event", "Monday 11:00", 5, emptyList(), at(sunday, 8, 0))
        e.outreach.saveOpening(Opening(
            id = "o-int", date = monday.toString(), sendAt = at(monday, 18, 30), staleAt = at(monday, 22, 0),
            kind = "followup", topic = "how the design interview went", why = "the interview was today",
            bubbles = listOf("how did the design interview go?"), score = 0.8, createdAt = at(sunday, 7, 0),
            status = "pending", thread = interview.id, followUpId = interview.followUps.first().id,
        ))
        assertEquals(interview.id, e.loops.open().first().id, "the interview is the only open loop")
        client.onRead = { readJson(extraJson = "\"loop_updates\":[{\"loop\":\"L1\",\"state\":\"cancelled\"}]") }
        exchange(e, clock, "forget the interview, it got cancelled")
        assertEquals("cancelled", e.loops.get(interview.id)!!.state)
        val opening = e.outreach.openings().first { it.id == "o-int" }
        assertEquals("dropped", opening.status)
        assertTrue("plan changed" in opening.note, opening.note)
        clock.time = at(monday, 18, 31)
        assertTrue(e.outreach.deliverDue(background = true).sent.isEmpty(), "a closed loop never revives its planned opening")

        // Quiet never pressures: two unanswered openings pause planning with no calls and no reminder.
        val quietClient = JourneyClient()
        val q = newEngine(FixedClock(at(monday, 20, 0)), quietClient, store = InMemoryStore(), settings = testSettings(outreach = true))
        q.outreach.saveOpening(Opening("a", monday.toString(), at(monday, 9, 0), at(monday, 10, 0), "its_news", "a", "why",
            listOf("hi"), 0.7, at(monday, 7, 0), "sent", sentAt = at(monday, 9, 0)))
        q.outreach.saveOpening(Opening("b", monday.toString(), at(monday, 12, 0), at(monday, 13, 0), "its_news", "b", "why",
            listOf("hey"), 0.7, at(monday, 7, 0), "sent", sentAt = at(monday, 12, 0)))
        assertTrue(q.outreach.paused(), "after two unanswered it waits for you")
        val callsBefore = quietClient.readCount + quietClient.composeCount + quietClient.otherCount
        val plan = q.outreach.plan()
        assertEquals(0, plan.planned)
        assertTrue("waiting for you" in plan.note, plan.note)
        assertEquals(callsBefore, quietClient.readCount + quietClient.composeCount + quietClient.otherCount,
            "no provider call while quiet")
        assertTrue(q.store.recentMessages(10).none { it.kind == Message.KIND_NOTICE || "guilt" in it.text.lowercase() })
    }

    // ---- J5 · Tuesday: an opening written ahead yields to an active exchange (L-06) ----

    @Test fun j5_tuesdayOpeningYieldsToAnActiveExchangeAndMissedOpeningsExpireWithoutAFlood() = runTest {
        val clock = FixedClock(at(tuesday, 18, 31))
        val client = JourneyClient(onCompose = { _, _ -> replyOf("hey") })
        val e = newEngine(clock, client, settings = testSettings(outreach = true, openingsPerDay = 2))
        // An exchange is already active: the owner wrote and a reply was delivered moments ago.
        e.store.addMessage(Message(role = Role.USER, text = "hey, you around?", createdAt = at(tuesday, 18, 29)))
        e.store.addMessage(Message(role = Role.COMPANION, text = "yep!", createdAt = at(tuesday, 18, 29), deliverAt = at(tuesday, 18, 30)))
        e.outreach.saveOpening(Opening("o-int", tuesday.toString(), at(tuesday, 18, 30), at(tuesday, 22, 0), "followup",
            "how the Tuesday interview went", "the interview was today", listOf("how did the interview go?"), 0.8,
            at(tuesday, 7, 0), "pending"))
        val now = at(tuesday, 18, 31)
        val report = e.outreach.deliverDue(background = true)
        assertTrue(report.sent.isEmpty(), "a written-ahead opening yields to the active exchange")
        val moved = e.outreach.openings().first { it.id == "o-int" }
        assertEquals("pending", moved.status)
        assertTrue(moved.sendAt > now, "moved past the conversation")

        // Explanations identify the actual cause in plain language.
        e.outreach.saveOpening(Opening("sent-1", tuesday.toString(), at(tuesday, 8, 30), at(tuesday, 9, 30), "its_news", "x",
            "why", listOf("x"), 0.7, at(tuesday, 7, 0), "sent", sentAt = at(tuesday, 8, 30)))
        e.outreach.saveOpening(Opening("sent-2", tuesday.toString(), at(tuesday, 10, 30), at(tuesday, 11, 30), "its_news", "x",
            "why", listOf("x"), 0.7, at(tuesday, 7, 0), "sent", sentAt = at(tuesday, 10, 30)))
        val quietOp = Opening("quiet", tuesday.toString(), at(tuesday, 23, 30), at(tuesday, 23, 55), "its_news", "the bus",
            "why", listOf("hi"), 0.7, at(tuesday, 7, 0), "pending")
        assertTrue(e.outreach.inQuietHours(at(tuesday, 23, 30)))
        val quietWhy = assertNotNull(e.outreach.gate(quietOp, at(tuesday, 23, 30)))
        assertTrue(quietWhy.startsWith("wait:"), "quiet hours hold until they end: $quietWhy")
        val limitOp = Opening("limit", tuesday.toString(), at(tuesday, 19, 0), at(tuesday, 21, 0), "its_news", "a thing",
            "why", listOf("hi"), 0.7, at(tuesday, 7, 0), "pending")
        assertEquals("today's limit was reached", e.outreach.gate(limitOp, at(tuesday, 19, 0)),
            "the daily limit names itself")

        // A phone that was off: one catch-up at most, the rest expire with a plain note, and nothing repeats.
        val clock3 = FixedClock(at(tuesday, 19, 0))
        val e3 = newEngine(clock3, JourneyClient(), settings = testSettings(outreach = true))
        for ((id, hour) in listOf("m1" to 10, "m2" to 12, "m3" to 14)) {
            e3.outreach.saveOpening(Opening(id, tuesday.toString(), at(tuesday, hour, 0), at(tuesday, 20, 0), "its_news",
                "topic $id", "why $id", listOf("bubble $id"), 0.7, at(tuesday, 7, 0), "pending"))
        }
        val catchUp = e3.outreach.deliverDue(background = true)
        assertEquals(1, catchUp.sent.size, "one catch-up after downtime, never a flood")
        assertEquals("why m3", e3.outreach.whyFor(catchUp.sent.single().exchangeId), "the sent opening records why")
        val byId = e3.outreach.openings().associateBy { it.id }
        assertEquals(2, byId.values.count { it.status == "dropped" }, "the rest expired")
        assertTrue(byId.values.filter { it.status == "dropped" }.all { it.note.isNotBlank() }, "each drop names its cause")
        assertTrue(e3.outreach.deliverDue(background = true).sent.isEmpty(), "nothing more goes out")
    }

    // ---- J6 · remove the Saturday shift and move temporarily ----

    @Test fun j6_removingTheSaturdayShiftChangesTodayAndFuturePlansButKeepsThePast() {
        val clock = FixedClock(at(friday, 19, 0))
        val e = newEngine(clock, JourneyClient(), settings = testSettings(outreach = true))
        e.life.records.saveRoutine(cafeRoutine())
        e.life.replanFrom(friday)
        val fridayPlan = e.life.ensureDay(friday)
        val fridayDiary = DiaryEntry(friday.toString(), "Studio critique day. Rebuilt the model twice.")
        e.life.records.saveDiary(fridayDiary)
        assertTrue(e.life.ensureDay(saturday).blocks.any { it.what == "café shift" && it.phone == "away" })
        val before = e.life.liveState(at(saturday, 9, 30))
        assertEquals(Availability.BUSY_AWAY, before.availability)
        assertEquals("café shift", before.activity)
        assertEquals(at(saturday, 14), before.until)
        // Background planning sees the effective day: a Saturday opening during the shift waits.
        val satOpening = Opening("o-sat", saturday.toString(), at(saturday, 10, 0), at(saturday, 14, 30), "its_news",
            "a small thing", "why", listOf("hi"), 0.7, at(friday, 7, 0), "pending")
        e.outreach.saveOpening(satOpening)
        val gated = assertNotNull(e.outreach.gate(satOpening, at(saturday, 10, 5)))
        assertTrue(gated.startsWith("wait:"), gated)
        // Remove the Saturday shift the way the week editor does, then replan from that day.
        val routine = assertNotNull(e.life.records.routine())
        val cafe = routine.blocks.mapIndexedNotNull { i, b ->
            if (b.what == "café shift") BlockRef(i, WeekRoutine.key(b), b) else null
        }
        e.life.records.saveRoutine(WeekRoutine.removeBlocks(routine, cafe))
        e.life.replanFrom(saturday)
        assertEquals(Availability.FREE, e.life.liveState(at(saturday, 9, 30)).availability, "the removed shift is gone")
        assertNull(e.outreach.gate(satOpening, at(saturday, 10, 5)), "background planning follows the new timetable")
        // Old events stay historical: Friday's stored plan and diary are untouched.
        assertEquals(fridayPlan, e.life.records.plan(friday.toString()))
        assertEquals(fridayDiary, e.life.records.diary(friday.toString()))
        // A plan already stored for a later day is invalidated and rebuilt from the new routine.
        e.life.ensureDay(monday)
        e.life.replanFrom(saturday)
        assertNull(e.life.records.plan(monday.toString()))
    }

    @Test fun j6_temporaryMovePausesTheRoutineAndFamilyStaysAvailableWhileTheBigMoveWaitsForApproval() = runTest {
        val clock = FixedClock(at(saturday, 13, 0))
        val client = JourneyClient(
            onRead = { readJson(topics = listOf("Dev", "family"), query = "Dev brother") },
            onCompose = { _, _ -> replyOf("he's good") },
        )
        val e = newEngine(clock, client, settings = testSettings(evolution = true))
        e.life.records.saveRoutine(cafeRoutine())
        e.life.records.saveCast(CastMember("c1", "Dev", "brother"))
        e.life.records.saveCast(CastMember("c2", "Leela", "friend"))
        e.life.records.savePlace(LocationPeriod("trip-1", "Goa", saturday.toString(), monday.toString(), "cousin's wedding"))
        e.life.replanFrom(friday)
        val plan = e.life.ensureDay(saturday)
        assertEquals("Goa", plan.place)
        assertTrue(plan.blocks.none { it.what == "café shift" }, "the routine pauses while away")
        assertEquals("Goa", e.life.placeOn(saturday))
        assertEquals(Availability.WITH_PEOPLE, e.life.liveState(at(saturday, 13)).availability)
        assertEquals("Away in Goa until Monday", TheirPage.places(e, at(saturday, 13)))
        assertTrue(e.life.context(at(saturday, 13)).contains("You're away in Goa"), e.life.context(at(saturday, 13)))
        assertEquals("Pune", e.life.placeOn(tuesday), "home again after the trip")
        e.life.replanFrom(tuesday)
        assertTrue(e.life.ensureDay(tuesday.plusDays(4)).blocks.any { it.what == "café shift" }, "the routine resumes after the trip")
        // Home, family and friends are still available when relevant, while the day itself is away.
        exchange(e, clock, "how's Dev doing?")
        val prompt = composeText(client)
        assertTrue("Her brother Dev is a mechanic in Nashik." in prompt, prompt)
        assertTrue("Their people: Dev, brother" in prompt, prompt)
        assertFalse("Leela" in prompt, "only the person asked about is kept")
        assertFalse("café shift" in prompt, "the day's work context is not dragged in")
        // A permanent move still waits for the existing approval.
        val move = Proposal("pr-move", "big", "move", "Move to Goa", "A fresh start by the sea",
            startsOn = "2027-02-01", place = PlaceChange("Goa", "2027-02-01", "2027-03-01", "a new job"), createdAt = clock.now())
        e.evolution.saveProposal(move)
        assertEquals(listOf("pr-move"), e.evolution.pendingBig().map { it.id })
        assertEquals(0, e.evolution.applyDue(), "a pending big move waits for your yes")
        assertEquals("Goa", e.life.placeOn(saturday), "only the temporary trip is active")
    }

    // ---- J7 · switch relationship kind and keep closeness constant ----

    @Test fun j7_switchingKindKeepsBondChangesRegisterAndUndoSkipsLaterManualChanges() = runTest {
        val clock = FixedClock(at(friday, 19, 0))
        val client = JourneyClient(
            onRead = { readJson(topics = listOf("course", "design"), query = "course design") },
            onCompose = { _, _ -> replyOf("mm, sounds good") },
        )
        val e = newEngine(clock, client, settings = testSettings(outreach = true))
        val bond = Bond(familiarity = 0.46, trust = 0.52, warmth = 0.55, playfulness = 0.44, fromStage = "middle")
        e.evolution.saveBond(bond)
        val stageBefore = e.evolution.stage()
        assertEquals(bond, e.evolution.bond())

        // Switch friend -> partner. The register follows the kind; the stored Bond numbers stay exactly as they were.
        val base = e.character()
        val switched = base.copy(
            relationshipKind = "partner", relationship = "partner", neverWords = "babe\nbro",
            neverDo = "Never mention the ex", tags = "quick responder",
            biography = "Studied an architecture course at college.",
            voice = base.voice.copy(usualWordsMax = 7),
        )
        assertTrue(e.saveCharacter(switched))
        assertEquals("partner", e.character().relationshipKind)
        assertEquals(bond, e.evolution.bond(), "never reset Bond incidentally")
        assertEquals(stageBefore, e.evolution.stage())
        val system = e.composeMessages(switched, LiveState(Availability.FREE, "at home", null), emptyList(),
            listOf(Message(role = Role.USER, text = "guess who got the job", createdAt = clock.now())), ReadResult(), "")
            .first().content
        val register = system.substringAfter("WHERE THE TWO OF YOU ARE\n").substringBefore("\n\nNEVER").trim()
        assertEquals(e.behaviour().stance.registers.getValue("partner").getValue(stageBefore), register)
        assertTrue(register != e.behaviour().stance.registers.getValue("close friend").getValue(stageBefore))
        assertTrue("Messages are usually 2 to 7 words" in system, "message length control stays active")
        assertTrue("Words you never use" in system && "babe" in system && "bro" in system, "boundaries stay active")
        assertTrue("Things you don't do" in system && "Never mention the ex" in system)
        assertTrue("You answer fast and don't overthink it" in system, "the tag override shapes the prompt")

        // Corrections still supersede older card lines after the switch.
        e.store.addMemory(Memory(text = "Mira switched her course to interior design this term.", importance = 5,
            createdAt = clock.now(), source = Memory.SOURCE_YOU, pinned = true))
        exchange(e, clock, "how's the course going?")
        val prompt = composeText(client)
        assertTrue("Correction: Mira switched her course to interior design this term." in prompt, prompt)
        assertFalse("Studied an architecture course" in prompt, "the corrected card line stays excluded")

        // Friction remains editable and reaches the intended control (an affectionate opening is held back).
        e.life.applyFriction(1, "they laughed at my gig plans", "none", emptyList(), clock.now())
        assertEquals("they laughed at my gig plans", e.life.frictionNow(clock.now())!!.cause)
        val gateOp = Opening("o-fric", friday.toString(), at(friday, 20, 0), at(friday, 22, 0), "its_news", "a thing",
            "why", listOf("hi"), 0.7, at(friday, 7, 0), "pending")
        assertEquals("things are still sore between you", e.outreach.gate(gateOp, clock.now()))

        // Undo skips later manual changes and names the skipped field in plain words.
        val undoId = assertNotNull(e.evolution.saveStudioEdit(
            e.character().copy(work = "Works at an architecture studio.", interests = "Sketching buildings.")))
        assertTrue(e.saveCharacter(e.character().copy(work = "Now works at a different studio.")))
        val result = e.evolution.undoWithResult(undoId)
        assertTrue(result.undone)
        assertEquals(setOf("work"), result.skippedFields)
        assertEquals("Now works at a different studio.", e.character().work, "the later manual change is kept")
        assertEquals("Sketching buildings and making paper models.", e.character().interests, "the untouched field is restored")
        val note = assertNotNull(HistoryText.skippedNote(result.skippedFields))
        assertTrue("Work" in note && "Interests" !in note, note)
        assertEquals(bond, e.evolution.bond(), "no closeness reset anywhere in the switch, edit or undo")
    }

    // ---- J8 · a photograph after changing hair ----

    @Test fun j8_photographAfterChangingHairUsesOnlyTheCurrentLookInBothOutboundPaths() = runTest {
        val clock = FixedClock(at(friday, 18, 0))
        val store = InMemoryStore()
        val b = repoBehaviour()
        val options = b.options
        val before = miraCard().copy(age = "22", appearance = "short dark hair, round glasses", profileText = "",
            picks = mapOf("appearance" to listOf("appearance_hair_colour_black")))
        val after = before.copy(appearance = "long copper hair, round glasses",
            picks = mapOf("appearance" to listOf("appearance_hair_colour_copper")))
        // 1) Chat path: the shared sanitised builder.
        val chat = assertIs<ImageSanitiser.Outcome.Ok>(
            PicturePrompt.forCard(after, options, "this morning, at the studio", listOf("Leela", "Dev", "Alex")))
        assertTrue("long copper hair" in chat.prompt, chat.prompt)
        assertFalse("short dark hair" in chat.prompt, chat.prompt)
        for (canary in listOf("Leela", "Dev", "Alex", "Nashik", "interview", "grade")) {
            assertFalse(canary in chat.prompt, "$canary leaked into the chat picture prompt: ${chat.prompt}")
        }
        // 2) Profile picture path: the same shared builder.
        val profile = assertIs<ImageSanitiser.Outcome.Ok>(ProfilePictures.prompt(
            AppearanceSheet.line(after, options), ProfilePictures.SCENES.first(), after.age,
            listOf("Mira", "Alex", "Leela", "Dev"), description = after.profileText))
        assertTrue("long copper hair" in profile.prompt, profile.prompt)
        assertFalse("short dark hair" in profile.prompt, profile.prompt)
        for (canary in listOf("Leela", "Dev", "Alex", "Nashik")) {
            assertFalse(canary in profile.prompt, "$canary leaked into the profile picture prompt: ${profile.prompt}")
        }
        // 3) One request, one take per model, both from the same current description.
        val generatedPrompts = mutableListOf<String>()
        val maker = ImageMaker(store, clock,
            { ImageGenConfig(enabled = true, models = listOf("meta/muse-image-2", "black-forest-labs/flux-3-1-image"),
                takes = 2, maxUsdPerImage = 0.05) },
            { model, prompt, _ ->
                generatedPrompts += prompt
                ImageResult(byteArrayOf(1, 2, 3), model, "P", 0.01, "gen-$model", 5)
            },
            { null }, { listOf(EndpointInfo("P", null, null, 0, 1.0, perImageUsd = 0.01)) })
        var saved = 0
        val moments = PictureMoments(store, clock, maker, { after }, { options },
            save = { "kept_${++saved}.jpg" }, delete = {}, people = { listOf("Leela", "Dev", "Alex") })
        val picture = moments.make("chat_42", scene = "this morning, at the studio", asked = true)
        assertEquals(2, picture.usable.size, "two takes, one per model")
        assertEquals(listOf("meta/muse-image-2", "black-forest-labs/flux-3-1-image"), picture.takes.map { it.model })
        assertEquals(1, generatedPrompts.distinct().size, "both takes depict one request")
        val sentPrompt = generatedPrompts.first()
        assertTrue("long copper hair" in sentPrompt, sentPrompt)
        assertFalse("short dark hair" in sentPrompt, sentPrompt)
        for (canary in listOf("Leela", "Dev", "Alex", "Nashik", "nose ring")) {
            assertFalse(canary in sentPrompt, "$canary leaked into the image request: $sentPrompt")
        }
        assertEquals(2, PictureTakes.load(store, "chat_42").size)
        assertEquals(2, PictureTakes.load(store, "chat_42").map { it.model }.distinct().size)

        // Enable a privacy-sensitive photo request: current permitted appearance only, nothing else.
        val client = JourneyClient(
            onRead = { readJson(topics = listOf("photo"), query = "selfie", picture = true) },
            onCompose = { _, _ -> replyOf("one sec") },
        )
        val e = newEngine(clock, client, card = after)
        exchange(e, clock, "send me a selfie")
        val prompt = composeText(client)
        assertTrue("How you look: long copper hair, round glasses" in prompt, prompt)
        for (canary in listOf("Her brother Dev", "Her friend Leela", "failed an exam", "design interview", "Nashik", "short dark hair")) {
            assertFalse(canary in prompt, "$canary leaked into the photo request: $prompt")
        }
    }

    @Test fun j8_pictureSettingsKeepTheirGuardsAfterTheHairChange() = runTest {
        val clock = FixedClock(at(friday, 18, 0))
        val b = repoBehaviour()
        val baseImages = b.models.images
        assertFalse(PictureSettings.config(UserSettings(), baseImages).enabled, "pictures are off until enabled")
        assertTrue(PictureSettings.config(UserSettings(imagesEnabled = true), baseImages).enabled)
        assertEquals(0.05, PictureSettings.config(UserSettings(imagesMaxUsdPerImage = 0.10), baseImages).maxUsdPerImage,
            "the per-image limit can only go lower than 5 cents")
        assertEquals(0.02, PictureSettings.config(UserSettings(imagesMaxUsdPerImage = 0.02), baseImages).maxUsdPerImage)
        val off = ImageMaker(InMemoryStore(), clock, { ImageGenConfig(enabled = false) },
            { _, _, _ -> error("no picture call while off") }, { null }, { emptyList() }).make("x")
        assertNotNull(off.notTried)
        assertTrue(off.usable.isEmpty())
        val failMaker = ImageMaker(InMemoryStore(), clock,
            { ImageGenConfig(enabled = true, models = listOf("meta/muse-image-2", "black-forest-labs/flux-3-1-image"), takes = 2) },
            { model, _, _ ->
                if (model.startsWith("black")) throw LlmException("no picture today", 500)
                else ImageResult(byteArrayOf(9), model, "P", 0.01, "gen", 5)
            },
            { null }, { listOf(EndpointInfo("P", null, null, 0, 1.0, perImageUsd = 0.01)) })
        val partial = failMaker.make("x")
        assertEquals(1, partial.usable.size, "the good take stays usable when the other fails")
        val moments = PictureMoments(InMemoryStore(), clock, failMaker, { miraCard() }, { b.options },
            save = { "p.jpg" }, delete = {})
        assertNull(moments.failureNotice(partial), "a usable take means no failure notice")
        val stopped = ImageMaker(InMemoryStore(), clock,
            { ImageGenConfig(enabled = true, models = listOf("meta/muse-image-2", "black-forest-labs/flux-3-1-image"),
                takes = 2, maxUsdPerImage = 0.05) },
            { model, _, _ -> ImageResult(byteArrayOf(1), model, "P", 0.07, "gen", 5) },
            { null }, { listOf(EndpointInfo("P", null, null, 0, 1.0, perImageUsd = 0.01)) }).make("x")
        assertNotNull(stopped.stopNotice, "a take over 5 cents trips the existing hard stop")
        assertEquals(1, stopped.usable.size, "the paid take is kept and usable")
    }

    // ---- J9 · turn off web and background activity, change key, export then recover ----

    @Test fun j9_disabledJobsMakeNoCallsAndAKeyErrorNamesOnlyItsService() = runTest {
        val clock = FixedClock(at(friday, 10, 0))
        val b = repoBehaviour()
        val client = JourneyClient()
        val e = newEngine(clock, client, settings = testSettings(outreach = false, web = false, evolution = false))
        val web = FakeWeb()
        e.web = { web }
        assertEquals(0, e.scout.run().searched)
        assertTrue(web.queries.isEmpty() && web.fetched.isEmpty(), "no web request from a disabled scout")
        assertEquals(0, e.outreach.plan().planned)
        assertTrue(e.outreach.deliverDue(background = true).sent.isEmpty())
        val bridge = IntimacyBridge(e.store, clock, { testSettings(intimacyModule = false) },
            options = { b.options }, weekContent = { b.weekContent })
        assertEquals("", bridge.snapshotJson(), "sharing is off until it is turned on")
        assertEquals(0, client.readCount + client.composeCount + client.otherCount, "no provider call from disabled jobs")

        // A key error names the affected service only.
        val orServer = MockWebServer()
        orServer.enqueue(MockResponse().setResponseCode(401).setBody("{\"error\":{\"message\":\"bad key\"}}"))
        val orClient = OpenRouterClient({ "bad-key" }, orServer.url("/api/v1").toString().trimEnd('/'))
        val orLine = KeyCheckText.summary(Router(orClient, InMemoryStore(), { b }, { UserSettings() }, clock).checkKey())
        assertTrue("OpenRouter" in orLine, orLine)
        assertFalse("DeepSeek" in orLine, orLine)
        orServer.shutdown()
        val dsServer = MockWebServer()
        dsServer.enqueue(MockResponse().setResponseCode(401).setBody("{\"error\":{\"message\":\"bad key\"}}"))
        val ds = DeepSeekWeb({ "bad-key" }, dsServer.url("/v1/tools").toString().trimEnd('/'))
        val dsError = assertFailsWith<WebException> { ds.search("sourdough", 3) }
        assertTrue("DeepSeek" in (dsError.message ?: ""), dsError.message)
        assertFalse("OpenRouter" in (dsError.message ?: ""), dsError.message)
        dsServer.shutdown()

        // Recent calls and spending explain failures.
        val failing = JourneyClient(onRead = { throw LlmException("provider down", 503) })
        failing.failComposeWith = { LlmException("provider down", 503) }
        val eFail = newEngine(clock, failing)
        eFail.receiveUserMessage("hello")
        assertTrue(eFail.runDueExchange() is ExchangeOutcome.Failed)
        val costs = eFail.store.recentCosts(40)
        assertTrue(costs.any { !it.ok && (it.error ?: "").contains("provider down") }, costs.toString())
        assertTrue(costs.filter { !it.ok }.isNotEmpty(), "a failed call is in the recent calls list")
    }

    @Test fun j9_restoreNeverRevivesAnOldGrantAndSyncKeepsIdsAndUnknowns() = runTest {
        val clock = FixedClock(at(friday, 10, 0))
        // Restore never revives an old sync/background grant or saved routes from an older generation.
        val grantStore = InMemoryStore()
        Entry.enableBackground(grantStore, 5)
        assertTrue(Entry.backgroundAllowed(grantStore, 5))
        Entry.onRestoredInstallation(grantStore)
        assertFalse(Entry.backgroundAllowed(grantStore, 5), "a restored installation starts with no grant")
        assertFalse(Entry.backgroundAllowed(grantStore, 6), "the next generation is not covered either")
        assertFalse(Entry.stackIsCurrent(savedGeneration = 5, currentGeneration = 6), "old saved routes are stale after a restore")

        // Behaviour update and rollback preserve selected IDs and unknown ids.
        val repoDir = listOf(File("../behaviour"), File("behaviour")).first { it.exists() }
        val bundled = repoDir.walkTopDown().filter { it.isFile }
            .associate { it.relativeTo(repoDir).path.replace(File.separatorChar, '/') to it.readText() }
        val v0 = bundled.getValue("VERSION").trim().toInt()
        val vNext = "behaviour-v${v0 + 1}"
        val files = bundled.toMutableMap().also { f ->
            f["VERSION"] = "${v0 + 1}\n"
            f["prompts/compose_system.txt"] = f.getValue("prompts/compose_system.txt") + "\n(release ${v0 + 1})"
        }
        val source = object : BehaviourSource {
            override suspend fun tags(): List<String> = listOf(vNext)
            override suspend fun files(tag: String): Map<String, String> = if (tag == vNext) files else emptyMap()
            override suspend fun revoked(): Set<String> = emptySet()
            override suspend fun minAppBuild(tag: String): Int? = null
        }
        val syncStore = InMemoryStore()
        val sync = BehaviourSync(syncStore, { bundled[it] }, clock, 200) { source }
        fun syncEngine(): CompanionEngine {
            val st = testSettings()
            val c = JourneyClient()
            return CompanionEngine(syncStore, Router(c, syncStore, { sync.current() }, { st }, clock),
                { sync.current() }, { st }, clock, Random(7))
        }
        val card = miraCard().copy(picks = mapOf("appearance" to listOf("appearance_hair_colour_black", "legacy_mystery_pick_zz")))
        syncEngine().saveCharacter(card)
        assertEquals("Switched to $vNext.", sync.check())
        val afterSwitch = syncEngine().character()
        assertEquals(listOf("appearance_hair_colour_black", "legacy_mystery_pick_zz"),
            afterSwitch.picks.getValue("appearance"), "selected ids and unknowns survive an update")
        val unknown = Facts.fieldFacts(afterSwitch, "appearance", sync.current().options)
            .first { it.sourceId == "appearance:pick:legacy_mystery_pick_zz" }
        assertFalse(unknown.verified, "an unknown imported id stays an editable unverified detail")
        sync.rollBack("A6 journey rollback")
        assertEquals(v0.toString(), sync.current().version, "rollback returns to the bundled behaviour")
        val afterRollback = syncEngine().character()
        assertEquals(listOf("appearance_hair_colour_black", "legacy_mystery_pick_zz"),
            afterRollback.picks.getValue("appearance"), "selected ids and unknowns survive a rollback")
    }

    // ---- A6.1 change-one-input checks ----

    @Test fun a61_selectiveOffShowsMoreFactsButNeverStaleSupersededOrTombstonedData() = runTest {
        val clock = FixedClock(at(friday, 19, 0))
        fun card() = miraCard().copy(
            work = "Works as a barista at the café.",
            interests = "Enjoys cooking experiments and plays guitar.",
            biography = "Studied an architecture course at college.",
            picks = mapOf("interests" to listOf("interests_music_guitar")),
            fieldDrafts = mapOf("interests" to FieldDraft(sourceIds = listOf("interests_music_gigs"), revision = "old", edited = false)),
        )
        fun client() = JourneyClient(
            onRead = { readJson(topics = listOf("music", "guitar"), query = "music guitar") },
            onCompose = { _, _ -> replyOf("mm, nice") },
        )
        val off = client()
        val eOff = newEngine(clock, off, card = card(), settings = testSettings(selective = false))
        eOff.store.addMemory(Memory(text = "Mira changed jobs: she is now an architect at a studio.", importance = 5,
            createdAt = clock.now(), source = Memory.SOURCE_YOU, pinned = true))
        val secretId = eOff.store.addMemory(Memory(text = "Mira has a secret lighthouse picture.", importance = 4, createdAt = clock.now()))
        assertEquals(1, eOff.memory.delete(secretId))
        exchange(eOff, clock, "what music are you into? any tattoo stories?")
        val promptOff = composeText(off)
        assertTrue("They play guitar, badly and happily." in promptOff, "the picked fact shows with selective off")
        assertFalse("Enjoys cooking experiments" in promptOff, "a stale generated note stays out")
        assertTrue("Her brother Dev is a mechanic in Nashik." in promptOff, "more current facts may appear")
        assertFalse("barista" in promptOff, "a superseded role stays out")
        assertFalse("lighthouse" in promptOff, "a tombstoned memory stays out")

        val on = client()
        val onClock = FixedClock(at(friday, 19, 0))
        val eOn = newEngine(onClock, on, card = card(), settings = testSettings(selective = true))
        exchange(eOn, onClock, "what music are you into? any tattoo stories?")
        val promptOn = composeText(on)
        assertTrue("They play guitar, badly and happily." in promptOn, promptOn)
        assertFalse("Enjoys cooking experiments" in promptOn, "stale generated note excluded with selective on too")
        assertFalse("Her brother Dev is a mechanic in Nashik." in promptOn, "unrelated family stays out in selective mode")
        assertFalse("barista" in promptOn, "superseded role stays out")
        assertFalse("lighthouse" in promptOn, "tombstoned memory stays out")
    }

    @Test fun a61_replacingTheSaturdayShiftWithFlexibleTimeChangesAvailabilityAndJobContextOnly() = runTest {
        val shared = testSettings(selective = true)
        fun engineFor(work: String, routine: Routine): Triple<CompanionEngine, FixedClock, JourneyClient> {
            val clock = FixedClock(at(saturday, 9, 0))
            val client = JourneyClient(
                onRead = { readJson(topics = listOf("work", "cafe", "saturday"), query = "work cafe saturday") },
                onCompose = { _, _ -> replyOf("mm") },
            )
            val e = newEngine(clock, client, card = miraCard().copy(work = work), settings = shared)
            e.life.records.saveRoutine(routine)
            e.life.replanFrom(saturday)
            e.life.records.savePlace(LocationPeriod("trip", "Goa", monday.toString(), tuesday.toString(), "a short trip"))
            return Triple(e, clock, client)
        }
        val (fixed, fixedClock, fixedClient) = engineFor("Works café shifts at the café on Saturdays.", cafeRoutine())
        val flexibleRoutine = Routine(cafeRoutine().blocks.filterNot { it.what == "café shift" })
        val (flex, flexClock, flexClient) = engineFor("Works flexible café shifts at the café when she wants.", flexibleRoutine)
        assertEquals(Availability.BUSY_AWAY, fixed.liveState(at(saturday, 9)).availability)
        assertEquals(Availability.FREE, flex.liveState(at(saturday, 9)).availability, "availability follows the change")
        exchange(fixed, fixedClock, "how's work?")
        exchange(flex, flexClock, "how's work?")
        val pFixed = composeText(fixedClient)
        val pFlex = composeText(flexClient)
        assertTrue("Works café shifts at the café on Saturdays." in pFixed, pFixed)
        assertTrue("Works flexible café shifts at the café when she wants." in pFlex, pFlex)
        fun section(text: String, from: String, to: String) = text.substringAfter(from).substringBefore(to)
        assertEquals(section(composeSystem(fixedClient), "HOW YOU TEXT", "WHERE THE TWO OF YOU ARE"),
            section(composeSystem(flexClient), "HOW YOU TEXT", "WHERE THE TWO OF YOU ARE"), "texting style unchanged")
        assertEquals(section(composeSystem(fixedClient), "WHERE THE TWO OF YOU ARE", "NEVER"),
            section(composeSystem(flexClient), "WHERE THE TWO OF YOU ARE", "NEVER"), "relationship register unchanged")
        assertEquals(fixed.evolution.bond(), flex.evolution.bond(), "closeness unchanged")
        assertTrue("this is the start of your chat" in pFixed && "this is the start of your chat" in pFlex,
            "past messages unchanged")
        assertEquals("Goa", fixed.life.placeOn(monday))
        assertEquals("Goa", flex.life.placeOn(monday), "independent appointments unchanged")
    }
}

/** The neutral synthetic reader response used by the journeys (no topic, no picture, needs a reply). */
private fun journeyBaseRead(): String =
    "{\"wants\":\"chat\",\"mood\":\"fine\",\"tone\":\"light\",\"situation\":\"banter\",\"matters\":1," +
        "\"topics\":[],\"query\":\"\",\"needs_reply\":true,\"sincere_ai_question\":false,\"picture\":false," +
        "\"crisis\":false,\"note\":\"\"}"
