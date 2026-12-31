package com.companionapp.core

import kotlinx.coroutines.test.runTest
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import java.time.LocalDate
import java.time.LocalTime
import kotlin.random.Random
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Forgetting one detail. Every request body is read at a fake server, below anything the app could forget to check. */
class ExclusionsTest {
    private val day = LocalDate.of(2026, 12, 12)
    private val ref = FixedClock(0)
    private fun at(d: LocalDate, h: Int, m: Int = 0) = ref.at(d, LocalTime.of(h, m))

    private val server = MockWebServer()
    private val bodies = java.util.Collections.synchronizedList(mutableListOf<String>())
    /** Runs while a request is with the provider. */
    private var during: (String) -> Unit = {}
    private var answer: (String) -> String = { "{}" }
    @AfterTest fun stop() = server.shutdown()

    private val store = InMemoryStore()
    private val clock = FixedClock(at(day, 20))
    private val settings = UserSettings(pacing = false)
    private val engine: CompanionEngine

    init {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val body = request.body.readUtf8()
                bodies += body
                during(body)
                if (request.path!!.endsWith("/embeddings")) {
                    val n = (lenientJson.parseToJsonElement(body) as kotlinx.serialization.json.JsonObject)["input"]
                        .let { (it as kotlinx.serialization.json.JsonArray).size }
                    return MockResponse().setBody("""{"model":"m","data":[${(0 until n).joinToString { """{"index":$it,"embedding":[1.0,0.5]}""" }}],"usage":{"cost":0.0}}""")
                }
                val text = kotlinx.serialization.json.JsonPrimitive(answer(body)).toString()
                return MockResponse().setBody("""{"model":"m","choices":[{"message":{"content":$text}}],"usage":{"cost":0.0}}""")
            }
        }
        server.start()
        val client = OpenRouterClient({ "k" }, server.url("/api/v1").toString().trimEnd('/'))
        val b = repoBehaviour()
        engine = CompanionEngine(store, Router(client, store, { b }, { settings }, clock), { b }, { settings }, clock, Random(3))
        engine.saveCharacter(CharacterCard(name = "Mina", userName = "Alex", city = "Pune", work = "Barista at a small cafe"))
    }

    private val keeper get() = engine.memory
    private fun say(text: String, t: Long = clock.now(), role: Role = Role.USER) =
        store.addMessage(Message(role = role, text = text, createdAt = t, deliverAt = t, exchangeId = t.takeIf { role == Role.COMPANION }))
    private fun said(bodies: List<String> = this.bodies.toList()) = bodies.joinToString("\n")
    private val readJson = """{"wants":"chat","mood":"fine","tone":"light","situation":"banter","matters":1,"topics":[],"query":"train","needs_reply":true,"crisis":false,"note":""}"""

    private fun assertTimeStays(where: String = said()) {
        for (form in listOf("8:10", "08:10", "8.10", "ten past eight", "eight ten", "the 810"))
            assertFalse(form in where, "\"$form\" left the phone in: ${where.lines().firstOrNull { form in it }?.take(400)}")
    }

    /** The PRD's commute: one message gives the time, another only the train. */
    private fun commute(): Long {
        val a = say("My train leaves at 8:10. Can we practise my interview on the way?", at(day.minusDays(1), 9))
        say("sure, sounds good", at(day.minusDays(1), 9, 1), Role.COMPANION)
        val b = say("I'm on the train now", at(day.minusDays(1), 10))
        return store.addMemory(Memory(text = "They usually take the 8:10 train to work", about = "commute", importance = 6, pinned = true,
            createdAt = at(day.minusDays(1), 11), sourceIds = listOf(a, b)))
    }

    private fun forgetTime(id: Long): Long =
        assertNotNull(keeper.details.forget(id, keeper.details.detailsOf(store.memory(id)!!).single { it.kind == DetailKind.TIME }))

    // ---- reading times and whose they are ----

    @Test fun timesAreFoundHoweverTheyAreWritten() {
        for (s in listOf("8:10", "08.10", "8:10am", "ten past eight", "10 past 8", "eight ten", "the 810 one", "8h10"))
            assertTrue(SpokenTimes.find(s).any { it.minute == 490 }, s)
        assertTrue(SpokenTimes.find("quarter to nine").any { it.minute == 525 })
        assertTrue(SpokenTimes.find("we paid 1200 for two tickets in 2026").none { it.minute == 490 })
    }

    @Test fun onlyThePassagesThatGiveTheTimeAreHeld() {
        forgetTime(commute())
        val g = engine.router.exclusions()
        for (s in listOf("My train leaves at 8:10.", "I'll catch the 8:10", "it leaves at ten past eight", "The usual 8:10 was packed today",
            "[Friday 11 December, 08:12] Alex: train at 8.10 as ever", "be at the station by 8:10", "8:10 again", "the train goes just after 8"))
            assertTrue(g.states(s), s)
        for (s in listOf("My piano lesson is at 8:10", "[Friday 11 December, 08:10] Alex: on the train", "I'm on the train", "practise at nine?",
            "Time: Friday 11 December, 08:10. Mina is free.", "[#3] 08:10 Alex: I'm on the train now", "the 8:10 lesson moved"))
            assertFalse(g.states(s), s)
        assertEquals("#2 Alex: Can we practise on the way?", g.clean("#2 Alex: My train leaves at 8:10. Can we practise on the way?"))
        assertEquals("can we practise?", g.clean("my train's at 8:10, can we practise?"))
        assertEquals("one\ntwo", g.clean("one\nthe train is at 8:10\ntwo"))
    }

    // ---- nothing leaves the phone ----

    @Test fun noRequestCarriesTheForgottenTime() = runTest {
        val id = commute()
        val lesson = say("My piano lesson is at 8:10 on Saturday", at(day.minusDays(1), 11))
        store.addMessage(Message(role = Role.COMPANION, text = "good luck on the 8:10!", createdAt = at(day.minusDays(1), 12)))
        store.addSummary(Summary(period = "day", start = at(day.minusDays(1), 0), end = at(day, 0), createdAt = 1,
            text = "They take the 8:10 train. We practised interview questions."))
        forgetTime(id)
        bodies.clear()

        answer = { body -> when {
            "You read the newest" in body -> readJson
            "private notes on their conversations" in body -> "We practised interview questions."
            "You keep the long-term memory" in body -> """{"items":[]}"""
            "You tidy the long-term memory" in body -> """{"ops":[]}"""
            else -> """{"move":"reply","bubbles":["morning!"]}"""
        } }
        val quoting = engine.receiveUserMessage("what did i say about the train?", replyTo = 1L)
        assertTrue(quoting > 0)
        clock.time = maxOf(clock.time, engine.dueAt()!!)
        assertIs<ExchangeOutcome.Replied>(engine.runDueExchange())
        clock.time = at(day.plusDays(1), 4)
        assertEquals(emptyList(), keeper.nightly().errors)
        runCatching { engine.life.nightly() }
        runCatching { engine.outreach.plan(false) }
        runCatching { engine.evolution.daily() }
        runCatching { engine.router.callDecision(listOf(ChatMessage("user", "the train is at 8:10"))) }
        runCatching { engine.router.generateImage("m", "a commuter on the 8:10 train", emptyList(), ImageGenConfig()) }
        engine.router.embed(listOf("They take the 8:10 train", "piano"))
        engine.router.call("impact", listOf(ChatMessage("system", "x"), ChatMessage("user", "Alex's train is at 8:10")))

        assertTrue(bodies.size >= 8, "read, compose, capture, summary, curate and more: ${bodies.size}")
        val all = said()
        assertTrue("My piano lesson is at 8:10 on Saturday" in all, "something else at the same time still goes")
        assertTrue("Can we practise my interview on the way?" in all, "the rest of the message still goes")
        assertTimeStays(all.replace("My piano lesson is at 8:10 on Saturday", ""))
        assertNotNull(store.message(lesson))
        assertTrue("8:10" in store.message(1)!!.text, "the original stays readable in Chat")
        assertTrue(store.summaries().none { "8:10" in it.text }, "the account was written again without it")
    }

    @Test fun webLookupsPassTheSameCheck() = runTest {
        forgetTime(commute())
        val asked = mutableListOf<String>()
        engine.web = { object : WebSearch {
            override val name = "t"; override val pricePerRequest = 0.0
            override suspend fun search(query: String, count: Int): List<WebResult> { asked += query; return emptyList() }
            override suspend fun fetch(url: String): WebPage? { asked += url; return null }
        } }
        engine.scout.search("8:10 train platform", 3)
        engine.scout.fetch("https://x.test/?q=8:10+train")
        engine.scout.search("pottery glazes", 3)
        assertEquals(listOf("pottery glazes"), asked)
    }

    @Test fun aWholeForgottenMemoryIsNeverSentEvenAsAnInstructionToLeaveItOut() = runTest {
        val u = say("I'm seeing someone called Dev. Work was fine.", at(day, 19))
        val id = store.addMemory(Memory(text = "They are seeing someone called Dev", about = "Dev", createdAt = 1, sourceIds = listOf(u)))
        keeper.delete(id)
        answer = { """{"items":[]}""" }
        clock.time = at(day, 21)
        keeper.capture()
        assertFalse("Dev" in said())
        assertTrue("Work was fine." in said())
        engine.router.call("impact", listOf(ChatMessage("user", "Work: Barista at a small cafe")))
        assertTrue("Barista at a small cafe" in bodies.last())
    }

    // ---- late answers ----

    @Test fun aLateEmbeddingOrSummaryCannotBringItBack() = runTest {
        val id = commute()
        val s = store.addSummary(Summary(period = "week", start = 0, end = 1, createdAt = 1, text = "They take the 8:10 train."))
        var done = false
        during = { if (!done) { done = true; forgetTime(id) } }
        runCatching { keeper.embedMissing() }
        assertTrue(store.memories().none { "8:10" in it.text })
        assertTrue(store.summaries().single { it.id == s }.needsRewrite)
        assertNull(store.memory(id)!!.embedding, "a vector for the old words isn't kept")
        assertNull(store.summaries().single { it.id == s }.embedding)
    }

    @Test fun anAnswerAskedForBeforeTheForgetIsAskedAgainWithoutIt() = runTest {
        val id = commute()
        var done = false
        during = { if (!done) { done = true; forgetTime(id) } }
        answer = { body -> if ("8:10" in body) "They take the 8:10 train." else "They take the train." }
        val r = engine.router.call("impact", listOf(ChatMessage("user", "Alex's train is at 8:10. They like tea.")))
        assertEquals("They take the train.", r.text)
        assertEquals(2, bodies.size)
        assertTimeStays(bodies[1])
    }

    @Test fun aReplyWrittenFromAnOldCopyDoesNotRestoreTheWords() {
        val id = commute()
        val old = store.memory(id)!!
        val recalled = listOf(Recalled(old, null, Recollection.SURE, 1.0, "- ${old.text}"))
        forgetTime(id)
        keeper.markUsed(recalled, listOf("the 8:10 train to work, usually"))
        assertEquals("They usually take the train to work", store.memory(id)!!.text)
    }

    @Test fun aRetryWrittenWhileSomethingWasForgottenReplacesNothing() = runTest {
        val id = commute()
        answer = { if ("You read the newest" in it) readJson else """{"move":"reply","bubbles":["morning!"]}""" }
        engine.receiveUserMessage("morning mina")
        clock.time = maxOf(clock.time, engine.dueAt()!!)
        val first = assertIs<ExchangeOutcome.Replied>(engine.runDueExchange()).messages.first()
        clock.time = first.deliverAt + 60_000
        var done = false
        during = { if (!done && "asked you to answer this again" in it) { done = true; forgetTime(id) } }
        assertEquals(ExchangeOutcome.ReviewChanges(ExchangeOutcome.Changed.FORGOTTEN), engine.retry(first.id))
        assertNull(store.message(first.id)!!.deletedAt)
        assertIs<ExchangeOutcome.Replied>(engine.retry(first.id))
    }

    // ---- what goes and what stays ----

    @Test fun thePreviewSaysWhatStaysAndForgettingDoesExactlyThat() {
        val id = commute()
        val now = clock.now()
        val guess = store.addMemory(Memory(text = "They leave home by eight", about = "morning", createdAt = now, derivedFrom = listOf(id), source = Memory.SOURCE_CURATOR))
        val own = store.addMemory(Memory(text = "They go out at eight to walk the dog", about = "dog", createdAt = now, derivedFrom = listOf(id), source = Memory.SOURCE_YOU))
        val lesson = store.addMemory(Memory(text = "Their piano lesson is at 8:10 on Saturdays", about = "piano", createdAt = now))
        engine.loops.add("user", "leave for the train", "event", "tomorrow 8am", 3, listOf(1), now)
        engine.loops.add("user", "practise interview answers", "plan_together", "tomorrow 9pm", 3, listOf(1), now)
        engine.outreach.saveOpening(Opening("o1", "", now + 1, now + 9_999_999, "followup", "their commute", "", listOf("did you make the 8:10?"), 1.0, now))
        val detail = keeper.details.detailsOf(store.memory(id)!!).single()
        assertEquals("8:10", detail.shown)

        val p = assertNotNull(keeper.details.preview(id, detail))
        assertEquals(listOf("They usually take the train to work"), p.keep)
        assertEquals(listOf("They leave home by eight"), p.drop)
        assertEquals(listOf("leave for the train"), p.reminders.map { it.what })
        assertEquals(1, p.plannedMessages)
        assertEquals("They usually take the 8:10 train to work", store.memory(id)!!.text, "looking changes nothing")

        assertNotNull(keeper.details.forget(id, detail))
        assertEquals("They usually take the train to work", store.memory(id)!!.text)
        assertTrue(store.memory(id)!!.pinned)
        assertNull(store.memory(guess))
        assertNotNull(store.memory(own)); assertNotNull(store.memory(lesson))
        assertEquals(listOf("practise interview answers"), engine.loops.open().map { it.what })
        assertEquals("dropped", engine.outreach.openings().single().status)
        assertFalse(engine.router.exclusions().states("They go out at eight to walk the dog"))
    }

    @Test fun namesAndPlacesCanBeForgottenOnTheirOwn() {
        val a = store.addMemory(Memory(text = "Their sister Meera lives in Nashik", about = "Meera", createdAt = 1))
        val found = keeper.details.detailsOf(store.memory(a)!!)
        assertEquals(setOf(DetailKind.NAME to "Meera", DetailKind.PLACE to "Nashik"), found.map { it.kind to it.value }.toSet())
        keeper.details.forget(a, found.single { it.kind == DetailKind.NAME })
        assertEquals("Their sister lives in Nashik", store.memory(a)!!.text)
        assertEquals("", store.memory(a)!!.about)
        assertTrue(engine.router.exclusions().states("meera called today"))
        keeper.details.forget(a, found.single { it.kind == DetailKind.PLACE })
        assertEquals("Their sister lives", store.memory(a)!!.text)
        assertTrue(engine.router.exclusions().states("my sister is in Nashik this week"))
        assertFalse(engine.router.exclusions().states("the football match in Nashik was rained off"))
    }

    @Test fun aFailedSaveForgetsNothing() {
        val id = commute()
        val failing = object : Store by store {
            override fun <T> transaction(block: () -> T): T = store.transaction { block(); throw IllegalStateException("disk full") }
        }
        val d = DetailForgetting(failing, clock)
        assertTrue(runCatching { d.forget(id, d.detailsOf(store.memory(id)!!).single()) }.isFailure)
        assertEquals("They usually take the 8:10 train to work", store.memory(id)!!.text)
        assertTrue(Exclusions.all(store).isEmpty())
    }

    @Test fun aLapseNeverAsksForItAgain() = runTest {
        val id = commute()
        store.updateMemory(store.memory(id)!!.copy(pinned = false, importance = 1, strength = 0.1, lastUsedAt = 0, updatedAt = 0))
        forgetTime(id)
        store.updateMemory(store.memory(id)!!.copy(updatedAt = 0, lastUsedAt = 0))
        assertTrue(keeper.recallFor("train to work", Long.MAX_VALUE, embed = false).none { "ask again" in it.line })
    }

    // ---- changing their mind ----

    @Test fun undoPutsBackOnlyWhatItsSourcesStillSay() = runTest {
        val id = commute()
        val e = forgetTime(id)
        assertIs<UndoForget.Restored>(keeper.details.undo(e))
        assertEquals("They usually take the 8:10 train to work", store.memory(id)!!.text)
        assertFalse(engine.router.exclusions().active)
        assertEquals(UndoForget.NotForgotten, keeper.details.undo(e))

        val again = forgetTime(id)
        clock.time += 1000
        assertTrue(engine.editMessage(1, "My train leaves at 8:40. Can we practise my interview on the way?"))
        val review = assertIs<UndoForget.Review>(keeper.details.undo(again))
        assertTrue("8:40" in review.text)
        assertTrue(engine.router.exclusions().states("the train leaves at 8:10"), "nothing is restored while it waits for review")
        assertEquals("They usually take the 8:40 train to work", keeper.details.settle(again, "They usually take the 8:40 train to work")!!.text)
        val g = engine.router.exclusions()
        assertTrue(g.states("the train leaves at 8:10"), "the old time stays out")
        assertFalse(g.states("the train leaves at 8:40"))
    }

    @Test fun undoWithoutASourceAsksForTheDetail() = runTest {
        val id = commute()
        val e = forgetTime(id)
        engine.deleteMessage(1)
        engine.deleteMessage(3)
        assertEquals(UndoForget.SourceGone, keeper.details.undo(e))
        assertTrue(store.memoriesIncludingPending().none { "8:10" in it.text })
    }

    @Test fun undoingOneForgetLeavesTheOther() {
        val now = clock.now()
        val a = store.addMemory(Memory(text = "Their dentist in Baner sees them at 4:30", about = "dentist", createdAt = now, source = Memory.SOURCE_YOU))
        val s = store.addSummary(Summary(period = "day", start = 0, end = 1, createdAt = 1, text = "The dentist in Baner moved them to 4:30."))
        val d = keeper.details.detailsOf(store.memory(a)!!)
        val time = keeper.details.forget(a, d.single { it.kind == DetailKind.TIME })!!
        keeper.details.forget(a, d.single { it.kind == DetailKind.PLACE })!!
        assertEquals("Their dentist sees them", store.memory(a)!!.text)
        assertIs<UndoForget.Restored>(keeper.details.undo(time))
        assertFalse("Baner" in store.memory(a)!!.text)
        assertTrue(store.summaries().single { it.id == s }.needsRewrite, "still holds the place")
    }

    @Test fun learningAgainNeedsANewMessage() {
        val e = forgetTime(commute())
        say("the train is at 8:40 these days")
        assertTrue(engine.router.exclusions().states("the train leaves at 8:40"), "a changed time is still the forgotten time")
        assertTrue(keeper.details.letLearnAgain(e))
        val g = engine.router.exclusions()
        assertTrue(g.states("My train leaves at 8:10.") && g.states("the train leaves at 8:40"), "what was said before stays forgotten")
        say("I still take the 8:10")
        val now = engine.router.exclusions()
        assertFalse(now.states("They take the 8:10 train"))
        assertTrue(now.states("the train leaves at 8:40"))
    }

    @Test fun anotherAppIsGivenNothingForgotten() {
        forgetTime(commute())
        val card = engine.character()
        val r = LinkSnapshot.build(store, { card }, emptyMap(), WeekContent.EMPTY, emptyList(), "p1",
            LinkGrant(id = "g1", person = "p1", installation = 1), java.util.UUID.randomUUID().toString(), 1, clock.now())
        val out = assertIs<LinkSnapshot.BuildResult.Ok>(r).built.bytes.toString(Charsets.UTF_8)
        assertTimeStays(out)
        assertTrue("Can we practise my interview on the way?" in out)
    }

    /** Only the router may use a provider client, so a new feature can't send words the check hasn't seen. */
    @Test fun onlyTheRouterTalksToAProvider() {
        val roots = listOf("src/main/kotlin", "../app/src/main/java").map { java.io.File(it) }
        assertTrue(roots.all { it.isDirectory })
        val direct = Regex("""\b(?:chatNonZdr|executeChat)\(|\bclient\w*\.(?:chat|embed|generateImage)\(""")
        val found = roots.flatMap { r -> r.walkTopDown().filter { it.extension == "kt" } }
            .filter { it.name != "OpenRouter.kt" && direct.containsMatchIn(it.readText()) }.map { it.name }
        assertEquals(emptyList(), found)
    }

    @Test fun keywordRecallExcludesMemoryWhenOnlyAboutContainsForgottenDetail() {
        val m = store.addMemory(Memory(text = "They usually take the train to work", about = "8:10 train", createdAt = clock.now(), source = Memory.SOURCE_YOU))
        val piano = store.addMemory(Memory(text = "Their piano lesson is at 8:10 on Saturdays", about = "piano", createdAt = clock.now(), source = Memory.SOURCE_YOU))
        store.put("memory.exclusion.99", """{"id":99,"kind":"TIME","about":"train","subject":["train"],"values":["490"],"at":${clock.now()}}""")
        val recall = Recall(store, { engine.behaviour().memory }, Forgetting({ engine.behaviour().memory }, { settings }), clock)
        val hits = recall.recall("train piano 8:10", null, null, Long.MAX_VALUE, clock.now())
        assertTrue(hits.none { it.memory?.id == m }, "excluded detail in m.about must block keyword recall")
        assertTrue(hits.any { it.memory?.id == piano }, "unrelated piano lesson stays recallable")
    }

    @Test fun undoReviewRemainsHeldAcrossRestartBeforeSettle() = runTest {
        val id = commute()
        val f = forgetTime(id)
        clock.time += 1000
        assertTrue(engine.editMessage(1, "My train leaves at 8:40. Can we practise my interview on the way?"))
        val firstReview = assertIs<UndoForget.Review>(keeper.details.undo(f))
        assertTrue(firstReview.text.contains("8:40"))
        // Simulate reopen before calling settle().
        val reopenedEngine = CompanionEngine(store, engine.router, { engine.behaviour() }, { settings }, clock)
        assertTrue(reopenedEngine.router.exclusions().states("the train leaves at 8:10"), "8:10 must stay blocked across restart")
        assertIs<UndoForget.Review>(reopenedEngine.memory.details.undo(f))
    }
}
