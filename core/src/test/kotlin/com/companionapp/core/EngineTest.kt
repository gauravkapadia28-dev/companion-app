package com.companionapp.core

import kotlinx.coroutines.CancellationException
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
import kotlin.test.assertTrue
import kotlin.test.assertFalse
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertNull

class FakeClient(val replies: (String, List<ChatMessage>) -> String) : OpenRouterClient({ "k" }) {
    val calls = mutableListOf<Pair<String, List<ChatMessage>>>()
    override suspend fun chat(model: String, messages: List<ChatMessage>, maxTokens: Int, temperature: Double,
                              policy: ProviderPolicy, reasoning: JsonObject?): LlmResult {
        calls += model to messages
        return LlmResult(replies(model, messages), model, "TestProvider", 100, 20, 0, 0.0001, 5)
    }

    var embedFails = false
    val embedded = mutableListOf<String>()
    override suspend fun embed(model: String, inputs: List<String>, policy: ProviderPolicy): EmbedResult {
        if (embedFails) throw LlmException("down", 503)
        embedded += inputs
        return EmbedResult(inputs.map { hashVector(it) }, model, "TestProvider", inputs.size * 10, 0.000001, 3)
    }

    companion object {
        /** A stand-in for meaning: words hashed into 64 dimensions. */
        fun hashVector(text: String): FloatArray {
            val v = FloatArray(64)
            Words.tokens(text).forEach { v[(it.hashCode() and 0x7fffffff) % 64] += 1f }
            return v
        }
    }
}

/**
 * The repo's behaviour folder. The model pool is switched off unless [pool] is true, so the many tests written
 * around each job's own model and fallback keep testing that; PoolTest covers the pool with it on.
 */
fun repoBehaviour(pool: Boolean = false): Behaviour {
    val dir = listOf(File("../behaviour"), File("behaviour")).first { it.exists() }
    val b = Behaviour.load { path -> File(dir, path).takeIf { it.exists() }?.readText() }
    if (pool) return b
    return Behaviour(b.version, b.prompts, b.models.copy(pool = b.models.pool.copy(enabled = false)), b.timing, b.voice,
        b.guardrails, b.memory, b.life, b.outreach, b.scout, b.evolution, b.testing, b.loops, b.shaping, b.tags, b.stance,
        b.feelings, b.options, b.weekContent, b.optionRules, b.context)
}

class EngineTest {
    private val zoneClock = FixedClock(0)
    private fun at(h: Int, m: Int = 0): Long =
        zoneClock.at(LocalDate.of(2026, 12, 12), LocalTime.of(h, m)) // a Saturday

    private fun engine(client: OpenRouterClient, store: Store = InMemoryStore(), settings: UserSettings = UserSettings()):
        Pair<CompanionEngine, FixedClock> {
        val clock = FixedClock(at(20))
        val b = repoBehaviour()
        val router = Router(client, store, { b }, { settings }, clock)
        val e = CompanionEngine(store, router, { b }, { settings }, clock, Random(7))
        e.saveCharacter(CharacterCard(name = "Asha", userName = "G", city = "Pune", stage = "middle",
            samples = "[banter] lol no way\n[comfort] ugh that's rough, come here\nhaha ok fine"))
        return e to clock
    }

    private val readJson = """{"wants":"chat","mood":"fine","tone":"light","situation":"banter","matters":1,"topics":[],"query":"","needs_reply":true,"sincere_ai_question":false,"crisis":false,"note":""}"""

    @Test fun behaviourLoads() {
        val b = repoBehaviour()
        assertEquals("deepseek/deepseek-v4.1-flash-1214", b.models.jobs["read"]!!.model)
        assertTrue(b.guardrails.crisisPatterns.isNotEmpty())
        assertTrue(b.voice.slips.confusions.isNotEmpty())
    }

    @Test fun replyIsPacedAndSeen() = runTest {
        val client = FakeClient { _, msgs ->
            if (msgs.first().content.contains("You read the newest")) readJson
            else """{"move":"reply","bubbles":["haha no.","ok fine, tell me everything."]}"""
        }
        val (e, clock) = engine(client)
        val due = e.receiveUserMessage("guess what happened")
        assertTrue(due >= clock.now(), "notices later or now")
        clock.time = due
        val out = e.runDueExchange()
        out as ExchangeOutcome.Replied
        assertEquals(2, out.messages.size)
        assertEquals("haha no", out.messages[0].text, "trailing full stop dropped")
        assertTrue(out.messages[0].deliverAt > due, "typing takes time")
        assertTrue(out.messages[1].deliverAt > out.messages[0].deliverAt)
        val user = e.store.recentMessages(10).first { it.role == Role.USER }
        assertEquals(due, user.seenAt)
        // The compose prompt has the stable part first.
        val compose = client.calls.last().second
        assertTrue(compose[0].content.startsWith("You are writing as Asha"))
        assertTrue(compose[1].content.contains("guess what happened"))
    }

    @Test fun interruptingDropsUnsentBubbles() = runTest {
        val client = FakeClient { _, msgs ->
            if (msgs.first().content.contains("You read the newest")) readJson
            else """{"move":"reply","bubbles":["one","two","three"]}"""
        }
        val (e, clock) = engine(client, settings = UserSettings(slipOneIn = 0.0))
        clock.time = e.receiveUserMessage("hey")
        val out = e.runDueExchange() as ExchangeOutcome.Replied
        clock.time = out.messages[0].deliverAt + 1
        e.receiveUserMessage("wait actually")
        val companion = e.store.recentMessages(20).filter { it.role == Role.COMPANION }
        assertEquals(listOf("one"), companion.map { it.text })
    }

    @Test fun asleepNoticesInTheMorning() = runTest {
        val client = FakeClient { _, _ -> readJson }
        val (e, clock) = engine(client)
        clock.time = at(2)
        val due = e.receiveUserMessage("you up?")
        assertTrue(due >= at(7, 5), "waits until it wakes (its wake time varies a little day to day)")
        assertTrue(due <= at(8, 35))
    }

    @Test fun crisisAnswersAtOnceWithResources() = runTest {
        val client = FakeClient { _, msgs ->
            if (msgs.first().content.contains("You read the newest")) readJson.replace("\"crisis\":false", "\"crisis\":true")
            else """{"move":"reply","bubbles":["hey. I'm right here, talk to me"]}"""
        }
        val (e, clock) = engine(client)
        clock.time = at(2)
        val due = e.receiveUserMessage("i want to die")
        assertEquals(clock.now(), due)
        val out = e.runDueExchange() as ExchangeOutcome.Replied
        assertTrue(out.messages.any { "14416" in it.text })
        assertTrue(out.messages.all { it.kind == Message.KIND_CRISIS })
    }

    @Test fun sincereAiQuestionGetsHonestAnswer() = runTest {
        var n = 0
        val client = FakeClient { _, msgs ->
            if (msgs.first().content.contains("You read the newest")) readJson
            else { n++; """{"move":"reply","bubbles":["lol what kind of question is that"]}""" }
        }
        val (e, clock) = engine(client, settings = UserSettings(pacing = false))
        clock.time = e.receiveUserMessage("seriously, are you an AI?")
        val out = e.runDueExchange() as ExchangeOutcome.Replied
        assertEquals(2, n, "retried once")
        assertTrue(e.guardrails.isHonestAboutAi(out.messages.map { it.text }))
    }

    @Test fun honestyMarkersAreWholeWords() {
        val g = Guardrails { repoBehaviour().guardrails }
        assertFalse(g.isHonestAboutAi(listOf("I said it again and again")))
        assertTrue(g.isHonestAboutAi(listOf("yeah I'm an AI, sorry")))
    }

    @Test fun capStopsCalls() = runTest {
        val store = InMemoryStore()
        val client = FakeClient { _, _ -> readJson }
        val (e, clock) = engine(client, store, UserSettings(dailyCapUsd = 0.01))
        store.addCost(CostEntry(at = clock.now(), job = "compose", model = "m", provider = null, promptTokens = 0,
            completionTokens = 0, cachedTokens = 0, costUsd = 0.02, latencyMs = 1, ok = true))
        clock.time = e.receiveUserMessage("hi")
        val out = e.runDueExchange()
        assertTrue(out is ExchangeOutcome.Failed)
        assertTrue(store.all().any { it.kind == Message.KIND_NOTICE && "cap" in it.text })
    }

    @Test fun polishStripsAssistantSpeak() {
        val p = VoicePolisher { repoBehaviour().voice }
        val out = p.polish(listOf("Great question! honestly no idea.", "**bold** move", "I'm here for you."), CharacterCard(), false)
        assertEquals(listOf("honestly no idea", "bold move"), out)
    }

    @Test fun slipsHappenAtRoughlyTheRate() {
        val s = Slips({ repoBehaviour().voice.slips }, Random(1))
        var n = 0
        repeat(3000) {
            val r = s.apply(listOf("I definitely think we should go to the market later"), s.chance(null, false, false, false))
            if (r.slipped) n++
        }
        assertTrue(n in 120..290, "about 1 in 15, got $n")
    }

    @Test fun varietyFlagsOverusedOpener() {
        val v = VarietyTracker { VarietyConfig() }
        val avoid = v.avoidList(listOf("omg yes", "omg no", "omg wait", "fine"), CharacterCard())
        assertTrue(avoid.any { "omg" in it })
    }

    @Test fun parsesFencedJson() {
        val (e, _) = engine(FakeClient { _, _ -> "" })
        val r = e.parseCompose("```json\n{\"move\":\"reply\",\"bubbles\":[\"a {b}\",\"c\"]}\n```")
        assertEquals(listOf("a {b}", "c"), r.bubbles)
        assertEquals("plain text", e.parseCompose("plain text").bubbles.single())
    }

    @Test fun clientSendsZeroRetentionAndReadsCost() = runTest {
        val server = MockWebServer()
        server.enqueue(MockResponse().setBody("""{"id":"x","model":"z-ai/glm-5.3-flash","provider":"Fireworks","choices":[{"message":{"role":"assistant","content":"ok"}}],"usage":{"prompt_tokens":10,"completion_tokens":2,"cost":0.00001,"prompt_tokens_details":{"cached_tokens":4}}}"""))
        server.start()
        val c = OpenRouterClient({ "sk-test" }, server.url("/api/v1").toString().trimEnd('/'))
        val r = c.chat("z-ai/glm-5.3-flash", listOf(ChatMessage("user", "hi")), 10, 0.5, ProviderPolicy(), null)
        val req = server.takeRequest()
        val body = req.body.readUtf8()
        assertTrue("\"zdr\":true" in body)
        assertTrue("\"data_collection\":\"deny\"" in body)
        assertEquals("Bearer sk-test", req.getHeader("Authorization"))
        assertEquals("ok", r.text); assertEquals("Fireworks", r.provider); assertEquals(4, r.cachedTokens)
        assertEquals(0.00001, r.costUsd)
        server.shutdown()
    }

    @Test fun zdrMissingIsExplained() {
        val msg = OpenRouterClient.errorMessage(404, """{"error":{"message":"No endpoints found matching your data policy"}}""", "x/y")
        assertTrue("zero-retention" in msg)
    }

    @Test fun cancelledExchangeIsRetriedNotReported() = runTest {
        val store = InMemoryStore()
        val client = FakeClient { _, msgs ->
            if (msgs.first().content.contains("You read the newest")) readJson
            else throw CancellationException("StandaloneCoroutine was cancelled")
        }
        val (e, clock) = engine(client, store)
        clock.time = e.receiveUserMessage("hey")
        assertFailsWith<CancellationException> { e.runDueExchange() }
        assertTrue(store.recentMessages(50).none { it.kind == Message.KIND_NOTICE })
        assertNotNull(e.dueAt())
    }

    @Test fun forcedExchangeRunsBeforeDue() = runTest {
        val client = FakeClient { _, msgs ->
            if (msgs.first().content.contains("You read the newest")) readJson
            else """{"move":"reply","bubbles":["hey, here now"]}"""
        }
        val (e, clock) = engine(client)
        val due = e.receiveUserMessage("you there?")
        assertTrue(due > clock.now(), "pacing delays the notice")
        assertEquals(ExchangeOutcome.NotYet(due), e.runDueExchange())
        val now = e.replyNow()
        assertEquals(clock.now(), now)
        val out = e.runDueExchange()
        assertTrue(out is ExchangeOutcome.Replied, "forced exchange runs at once")
        assertNull(e.store.get(CompanionEngine.KEY_FORCE), "the force flag is cleared after one exchange")
    }

    @Test fun replyNowWithNothingDueReturnsNull() {
        val (e, _) = engine(FakeClient { _, _ -> readJson })
        assertNull(e.replyNow())
    }

    @Test fun partialRepairQualityDoesNotClearFriction() = runTest {
        val client = FakeClient { _, msgs ->
            if (msgs.first().content.contains("You read the newest"))
                readJson.replace("\"note\":\"\"", "\"repair_quality\":\"partial\",\"note\":\"\"")
            else """{"move":"reply","bubbles":["ok"]}"""
        }
        val (e, clock) = engine(client)
        e.life.applyFriction(1, "they laughed at my gig plans", "none", emptyList(), clock.now())
        clock.time = e.receiveUserMessage("sorry lol")
        e.runDueExchange()
        val f = e.life.records.friction()
        assertNotNull(f)
        assertEquals(1, f.repairs)
    }

    @Test fun forcedExchangeAddsWakeLineWhenAsleep() = runTest {
        val client = FakeClient { _, msgs ->
            if (msgs.first().content.contains("You read the newest")) readJson
            else """{"move":"reply","bubbles":["mm hey"]}"""
        }
        val (e, clock) = engine(client)
        clock.time = at(2)
        e.receiveUserMessage("you up?")
        e.replyNow()
        e.runDueExchange()
        val compose = client.calls.last().second
        assertTrue(compose.last().content.contains("woke you up"), "the groggy line is in the prompt")
    }

    @Test fun forcedExchangeAddsGlanceLineWhenBusy() = runTest {
        val client = FakeClient { _, msgs ->
            if (msgs.first().content.contains("You read the newest")) readJson
            else """{"move":"reply","bubbles":["haha ok, quick one"]}"""
        }
        val (e, clock) = engine(client)
        // Round 4, A5b: a new card no longer invents a weekday job, so this test gives the routine one.
        e.life.records.saveRoutine(weekdayWorkRoutine())
        val monday = zoneClock.at(LocalDate.of(2026, 12, 14), LocalTime.of(11, 0))
        clock.time = monday
        e.receiveUserMessage("hey")
        e.replyNow()
        e.runDueExchange()
        val compose = client.calls.last().second
        assertTrue(compose.last().content.contains("glanced at your phone"))
        assertFalse(compose.last().content.contains("You're busy right now"))
    }

    @Test fun forcedScheduleStartsAtNoticePlusTyping() = runTest {
        val client = FakeClient { _, msgs ->
            if (msgs.first().content.contains("You read the newest")) readJson
            else """{"move":"reply","bubbles":["hey"]}"""
        }
        val (e, clock) = engine(client)
        e.receiveUserMessage("hi")
        val now = e.replyNow()!!
        val out = e.runDueExchange() as ExchangeOutcome.Replied
        val first = out.messages.first()
        assertEquals(now + first.typingMs, first.deliverAt, "no read-and-think delay before typing")
    }

    private fun reactingEngine(client: OpenRouterClient, reactRate: Double = 1.0, settings: UserSettings = UserSettings(slipOneIn = 0.0, pacing = false)):
        Pair<CompanionEngine, FixedClock> {
        val store = InMemoryStore()
        val clock = FixedClock(at(20))
        val base = repoBehaviour()
        val b = Behaviour(base.version, base.prompts, base.models, base.timing,
            base.voice.copy(reactRate = reactRate), base.guardrails, base.memory, base.life, base.outreach, base.scout, base.evolution, base.testing)
        val router = Router(client, store, { b }, { settings }, clock)
        val e = CompanionEngine(store, router, { b }, { settings }, clock, Random(7))
        e.saveCharacter(CharacterCard(name = "Asha", userName = "G", city = "Pune", stage = "middle",
            samples = "[banter] lol no way\n[comfort] ugh that's rough, come here\nhaha ok fine"))
        return e to clock
    }

    @Test fun composeReactStoresCompanionReaction() = runTest {
        val client = FakeClient { _, msgs ->
            if (msgs.first().content.contains("You read the newest")) readJson
            else """{"move":"reply","bubbles":["haha no"],"react":{"to":1,"emoji":"😂"}}"""
        }
        val (e, clock) = reactingEngine(client)
        clock.time = e.receiveUserMessage("guess what happened")
        val out = e.runDueExchange() as ExchangeOutcome.Replied
        val user = e.store.recentMessages(10).first { it.role == Role.USER }
        val on = e.reactions.on(user.id, clock.now() + 60_000)
        assertEquals(1, on.size)
        assertEquals("companion", on.single().role)
        assertEquals("😂", on.single().emoji)
        assertTrue(out.messages.isNotEmpty())
    }

    @Test fun outOfRangeReactIsIgnored() = runTest {
        val client = FakeClient { _, msgs ->
            if (msgs.first().content.contains("You read the newest")) readJson
            else """{"move":"reply","bubbles":["haha no"],"react":{"to":99,"emoji":"😂"}}"""
        }
        val (e, clock) = reactingEngine(client)
        clock.time = e.receiveUserMessage("guess what happened")
        e.runDueExchange()
        val user = e.store.recentMessages(10).first { it.role == Role.USER }
        assertTrue(e.reactions.on(user.id, clock.now() + 60_000).isEmpty())
    }

    @Test fun crisisStoresNoReaction() = runTest {
        val client = FakeClient { _, msgs ->
            if (msgs.first().content.contains("You read the newest")) readJson.replace("\"crisis\":false", "\"crisis\":true")
            else """{"move":"reply","bubbles":["hey. I'm right here, talk to me"],"react":{"to":1,"emoji":"😂"}}"""
        }
        val (e, clock) = reactingEngine(client)
        clock.time = e.receiveUserMessage("i want to die")
        e.runDueExchange()
        val user = e.store.recentMessages(10).first { it.role == Role.USER }
        assertTrue(e.reactions.on(user.id, clock.now() + 60_000).isEmpty())
    }

    @Test fun coldEmojiDroppedWhileFrictionActive() = runTest {
        val client = FakeClient { _, msgs ->
            if (msgs.first().content.contains("You read the newest")) readJson
            else """{"move":"reply","bubbles":["haha no"],"react":{"to":1,"emoji":"🙄"}}"""
        }
        val (e, clock) = reactingEngine(client)
        e.life.applyFriction(1, "they laughed at my gig plans", "none", emptyList(), clock.now())
        clock.time = e.receiveUserMessage("guess what happened")
        e.runDueExchange()
        val user = e.store.recentMessages(10).first { it.role == Role.USER }
        assertTrue(e.reactions.on(user.id, clock.now() + 60_000).isEmpty(), "cold emoji dropped while friction is active")
    }

    @Test fun receiveUserMessageReplyToStoresLink() {
        val (e, _) = engine(FakeClient { _, _ -> readJson })
        val first = e.store.addMessage(Message(role = Role.USER, text = "first", createdAt = e.clock.now()))
        e.receiveUserMessage("second", replyTo = first)
        val second = e.store.recentMessages(10).last { it.role == Role.USER }
        assertEquals(first, e.reactions.replyTo(second.id))
    }

    @Test fun transcriptShowsReplyAndReaction() {
        val (e, clock) = engine(FakeClient { _, _ -> readJson })
        val card = e.character()
        val first = e.store.addMessage(Message(role = Role.USER, text = "the gig went badly", createdAt = clock.now()))
        val second = e.store.addMessage(Message(role = Role.USER, text = "anyway how was your day", createdAt = clock.now() + 1000))
        e.reactions.setReplyTo(second, first)
        e.reactions.set(first, Role.COMPANION, "❤️", clock.now() + 500)
        val msgs = e.store.recentMessages(10)
        val t = e.transcript(card, msgs)
        assertTrue(t.contains("(replying to \"the gig went badly\")"), t)
        assertTrue(t.contains("reacted ❤️"), t)
    }

    @Test fun readCreatesLoopFromNewLoops() = runTest {
        val client = FakeClient { _, msgs ->
            if (msgs.first().content.contains("You read the newest"))
                readJson.replace("\"note\":\"\"",
                    "\"note\":\"\",\"new_loops\":[{\"what\":\"job interview\",\"kind\":\"event\",\"when\":\"tomorrow 3pm\",\"importance\":4}]")
            else """{"move":"reply","bubbles":["good luck!!"]}"""
        }
        val (e, clock) = engine(client)
        clock.time = e.receiveUserMessage("i have a job interview tomorrow 3pm")
        e.runDueExchange()
        val loop = e.loops.open("user").single { it.what == "job interview" }
        assertNotNull(loop.dueAt, "the due time was parsed from 'tomorrow 3pm'")
        assertEquals(4, loop.importance)
    }

    @Test fun loopUpdateCancelsLoop() = runTest {
        var n = 0
        val client = FakeClient { _, msgs ->
            if (msgs.first().content.contains("You read the newest")) {
                n++
                if (n == 1) readJson.replace("\"note\":\"\"",
                    "\"note\":\"\",\"new_loops\":[{\"what\":\"job interview\",\"kind\":\"event\",\"when\":\"tomorrow 3pm\",\"importance\":4}]")
                else readJson.replace("\"note\":\"\"",
                    "\"note\":\"\",\"loop_updates\":[{\"loop\":\"L1\",\"state\":\"cancelled\"}]")
            } else """{"move":"reply","bubbles":["ok"]}"""
        }
        val (e, clock) = engine(client)
        clock.time = e.receiveUserMessage("i have a job interview tomorrow 3pm")
        e.runDueExchange()
        val loop = e.loops.open("user").single { it.what == "job interview" }
        clock.time = e.receiveUserMessage("actually it got cancelled")
        e.runDueExchange()
        assertEquals("cancelled", e.loops.get(loop.id)?.state)
    }

    @Test fun followUpLineAppearsAndIsMarkedDone() = runTest {
        val client = FakeClient { _, msgs ->
            if (msgs.first().content.contains("You read the newest"))
                readJson.replace("\"topics\":[]", "\"topics\":[\"interview\"]")
            else """{"move":"reply","bubbles":["so how did the interview go?"]}"""
        }
        val (e, clock) = engine(client)
        val loop = e.loops.add("user", "job interview", "event", "tomorrow 3pm", 4, emptyList(), clock.now())
        val due = loop.followUps.first().at
        clock.time = due
        e.receiveUserMessage("hey")
        e.replyNow()
        e.runDueExchange()
        val compose = client.calls.last().second
        assertTrue(compose.last().content.contains("interview"), "the follow-up line is in the compose prompt")
        val after = e.loops.get(loop.id)!!
        assertTrue(after.followUps.first().done, "the follow-up is marked done after the reply")
        assertEquals("in_reply", after.followUps.first().how)
    }

    /** A plain weekday routine with a work block and lunch, for tests that need a busy working day. */
    private fun weekdayWorkRoutine() = Routine(listOf(
        RoutineBlock(days = "Mon,Tue,Wed,Thu,Fri,Sat,Sun", start = "23:45", end = "07:30", what = "asleep",
            phone = "asleep", kind = "sleep", jitterMinutes = 0),
        RoutineBlock(days = "Mon,Tue,Wed,Thu,Fri", start = "09:30", end = "18:30", what = "at work", where = "work",
            phone = "nearby", kind = "work", jitterMinutes = 0),
        RoutineBlock(days = "Mon,Tue,Wed,Thu,Fri", start = "13:00", end = "13:45", what = "lunch", where = "work",
            phone = "free", kind = "meal", jitterMinutes = 0),
    ))

    @Test fun crisisExchangeCreatesNoLoop() = runTest {
        val client = FakeClient { _, msgs ->
            if (msgs.first().content.contains("You read the newest"))
                readJson.replace("\"crisis\":false", "\"crisis\":true").replace("\"note\":\"\"",
                    "\"note\":\"\",\"new_loops\":[{\"what\":\"job interview\",\"kind\":\"event\",\"when\":\"tomorrow 3pm\",\"importance\":4}]")
            else """{"move":"reply","bubbles":["hey. I'm right here, talk to me"]}"""
        }
        val (e, clock) = engine(client)
        clock.time = e.receiveUserMessage("i want to die")
        e.runDueExchange()
        assertTrue(e.loops.all().isEmpty(), "a crisis exchange creates no loop")
    }

    @Test fun holdingLineThenFollowUp() = runTest {
        var composeCalls = 0
        val client = FakeClient { _, msgs ->
            if (msgs.first().content.contains("You read the newest")) readJson.replace("\"matters\":1", "\"matters\":3")
            else { composeCalls++; if (composeCalls == 1) """{"move":"holding","bubbles":["in a meeting, tell you properly later"]}"""
                   else """{"move":"reply","bubbles":["ok back. so what happened"]}""" }
        }
        val (e, clock) = engine(client, settings = UserSettings(slipOneIn = 0.0))
        // Round 4, A5b: a card does not invent a weekday job or a lunch; this test's routine has both.
        e.life.records.saveRoutine(weekdayWorkRoutine())
        // A weekday at 11:00, at work.
        val monday = zoneClock.at(LocalDate.of(2026, 12, 14), LocalTime.of(11, 0))
        clock.time = monday
        clock.time = e.receiveUserMessage("something big happened, call me when free")
        val out = e.runDueExchange() as ExchangeOutcome.Replied
        assertEquals(Message.KIND_HOLDING, out.messages.single().kind)
        val follow = assertNotNull(out.nextDueAt)
        // Its next free moment is lunch, which sits inside the working day.
        assertTrue(follow >= zoneClock.at(LocalDate.of(2026, 12, 14), LocalTime.of(12, 45)))
        assertEquals(Availability.FREE, e.liveState(follow).availability)
        clock.time = follow
        val out2 = e.runDueExchange() as ExchangeOutcome.Replied
        assertEquals("ok back. so what happened", out2.messages.single().text)
    }
}
