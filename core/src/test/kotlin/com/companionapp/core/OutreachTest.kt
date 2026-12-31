package com.companionapp.core

import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonObject
import java.time.LocalDate
import java.time.LocalTime
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class OutreachTest {
    private val zc = FixedClock(0)
    private val monday = LocalDate.of(2026, 12, 14)
    private fun at(h: Int, m: Int = 0, d: LocalDate = monday) = zc.at(d, LocalTime.of(h, m))

    private val planJson = """{"threads":[{"id":"","topic":"G's interview at the bank","about":"you","follow_up_on":"2026-12-14","close":false}],
      "ideas":[
        {"kind":"followup","topic":"how the bank interview went","why":"G had the bank interview today","matters":8,"timely":0.9,"best_at":"18:30","stale_after":"22:30","tone":"warm","thread":"","again":false},
        {"kind":"its_news","topic":"the bus driver singing old songs","why":"a funny moment from its commute","matters":4,"timely":0.6,"best_at":"09:00","stale_after":"14:00","tone":"light","thread":"","again":false},
        {"kind":"affection","topic":"nothing much","why":"filler","matters":0,"timely":0.0,"best_at":"20:00","stale_after":"22:00","tone":"light","thread":"","again":false}]}"""

    private fun replies(plan: String = planJson): (String, List<ChatMessage>) -> String = { _, msgs ->
        val sys = msgs.first().content
        val user = msgs.last().content
        when {
            sys.contains("You plan the day ahead for") -> plan
            user.contains("You are texting") -> """{"drafts":[{"n":1,"bubbles":["the bus driver was singing kishore kumar the whole way","full volume"]},{"n":2,"bubbles":["sooo how did it go??"]}]}"""
            sys.contains("You read the newest") -> """{"wants":"chat","mood":"fine","tone":"light","situation":"banter","matters":1,"topics":[],"query":"","needs_reply":true,"sincere_ai_question":false,"crisis":false,"note":""}"""
            sys.contains("check a draft text message") -> """{"ok":true}"""
            else -> """{"move":"reply","bubbles":["ok"]}"""
        }
    }

    private fun engine(client: OpenRouterClient, now: Long, settings: UserSettings = UserSettings(slipOneIn = 0.0)):
        Pair<CompanionEngine, FixedClock> {
        val store = InMemoryStore()
        val clock = FixedClock(now)
        val b = repoBehaviour()
        val router = Router(client, store, { b }, { settings }, clock)
        val e = CompanionEngine(store, router, { b }, { settings }, clock, Random(11))
        e.saveCharacter(CharacterCard(name = "Riya", userName = "G", city = "Pune", work = "designer",
            samples = "[banter] lol no\nhaha ok"))
        return e to clock
    }

    private fun opening(e: CompanionEngine, id: String, sendAt: Long, staleAt: Long, topic: String = "a thing",
                        status: String = "pending", createdAt: Long = sendAt - 3_600_000L, sentAt: Long? = null) =
        Opening(id, e.life.dateOf(sendAt).toString(), sendAt, staleAt, "its_news", topic, "why $id", listOf("bubble $id"),
            0.7, createdAt, status, sentAt = sentAt).also { e.outreach.saveOpening(it) }

    @Test fun behaviourHasOutreach() {
        val b = repoBehaviour()
        assertEquals(3, b.outreach.perDay)
        assertNotNull(b.models.jobs["outreach_plan"])
        assertTrue(b.prompt("outreach_write").contains("{{openings}}"))
    }

    @Test fun plansTheDayAndSendsWithAReason() = runTest {
        val client = FakeClient(replies())
        val (e, clock) = engine(client, at(7, 30))
        val report = e.outreach.plan()
        assertEquals(2, report.planned, report.note)
        val pending = e.outreach.pending()
        assertEquals(2, pending.size)
        pending.zipWithNext().forEach { (a, b) -> assertTrue(b.sendAt - a.sendAt >= 90 * 60_000L, "kept apart") }
        pending.forEach { assertFalse(e.outreach.inQuietHours(it.sendAt)) }
        assertTrue(e.loops.open().any { it.what.contains("interview") }, "the loop tracker kept the interview")
        // The low-value idea was not planned.
        assertTrue(pending.none { it.topic == "nothing much" })
        // Its voice, not the reply format, for writing.
        val writeCall = client.calls.last().second
        assertFalse(writeCall.first().content.contains("OUTPUT"))

        val first = pending.first()
        clock.time = first.sendAt + 60_000L
        val r = e.outreach.deliverDue(background = true)
        assertTrue(r.sent.isNotEmpty())
        assertTrue(r.sent.all { it.kind == Message.KIND_OPENING })
        assertEquals(first.why, e.outreach.whyFor(r.sent.first().exchangeId))
        assertEquals(pending[1].sendAt, r.nextAt)
        assertEquals("sent", e.outreach.openings().first { it.id == first.id }.status)
    }

    @Test fun waitsAfterTwoUnanswered() = runTest {
        val client = FakeClient(replies())
        val (e, clock) = engine(client, at(7, 30))
        e.store.addMessage(Message(role = Role.USER, text = "night!", createdAt = at(23, 0, monday.minusDays(2))))
        opening(e, "o1", at(10, 0, monday.minusDays(1)), at(12, 0, monday.minusDays(1)), status = "sent", sentAt = at(10, 0, monday.minusDays(1)))
        opening(e, "o2", at(18, 0, monday.minusDays(1)), at(20, 0, monday.minusDays(1)), status = "sent", sentAt = at(18, 0, monday.minusDays(1)))
        assertTrue(e.outreach.paused())
        val report = e.outreach.plan()
        assertEquals(0, report.planned)
        assertTrue(client.calls.isEmpty(), "no model call while it waits for you")
        // Your reply lifts the pause.
        e.store.addMessage(Message(role = Role.USER, text = "sorry was swamped", createdAt = clock.now() - 1_000L))
        assertFalse(e.outreach.paused())
    }

    @Test fun quietHoursHoldOrDrop() = runTest {
        val (e, clock) = engine(FakeClient(replies()), at(23, 30))
        opening(e, "late", at(23, 20), at(23, 55))
        opening(e, "keep", at(23, 25), at(12, 0, monday.plusDays(1)))
        clock.time = at(23, 30)
        val r = e.outreach.deliverDue(background = true)
        assertTrue(r.sent.isEmpty())
        // Two were due, so only the newest is kept; the other is let go.
        assertEquals("dropped", e.outreach.openings().first { it.id == "late" }.status)
        val kept = e.outreach.openings().first { it.id == "keep" }
        assertEquals("pending", kept.status)
        assertTrue(kept.sendAt >= at(8, 0, monday.plusDays(1)), "moved to after your quiet hours")
    }

    @Test fun afterThePhoneWasOffOnlyOneCatchUp() = runTest {
        val (e, clock) = engine(FakeClient(replies()), at(13, 0))
        opening(e, "a", at(9, 0), at(10, 0))
        opening(e, "b", at(10, 30), at(16, 0))
        opening(e, "c", at(12, 0), at(16, 0))
        clock.time = at(13, 10)
        val r = e.outreach.deliverDue(background = true)
        assertEquals(listOf("bubble c"), r.sent.map { it.text })
        val byId = e.outreach.openings().associateBy { it.id }
        assertEquals("went stale", byId["a"]!!.note)
        assertEquals("dropped", byId["b"]!!.status)
    }

    @Test fun droppedWhenItAlreadyCameUp() = runTest {
        val (e, clock) = engine(FakeClient(replies()), at(18, 0))
        opening(e, "o", at(18, 30), at(22, 0), topic = "how the bank interview went", createdAt = at(7, 0))
        e.store.addMessage(Message(role = Role.USER, text = "bank interview went really well btw", createdAt = at(12, 0)))
        clock.time = at(18, 31)
        val r = e.outreach.deliverDue(background = true)
        assertTrue(r.sent.isEmpty())
        assertEquals("it already came up", e.outreach.openings().first().note)
    }

    @Test fun waitsWhileYouAreTexting() = runTest {
        val (e, clock) = engine(FakeClient(replies()), at(18, 0))
        opening(e, "o", at(18, 30), at(22, 0), topic = "the bus driver singing")
        e.store.addMessage(Message(role = Role.USER, text = "what are you cooking", createdAt = at(18, 25)))
        e.store.addMessage(Message(role = Role.COMPANION, text = "dal again", createdAt = at(18, 26), deliverAt = at(18, 27)))
        clock.time = at(18, 31)
        val r = e.outreach.deliverDue(background = false)
        assertTrue(r.sent.isEmpty())
        val o = e.outreach.openings().first()
        assertEquals("pending", o.status)
        assertTrue(o.sendAt > at(18, 31), "moved later")
    }

    @Test fun offMeansNothingIsPlannedOrSent() = runTest {
        val client = FakeClient(replies())
        val (e, clock) = engine(client, at(7, 30), UserSettings(slipOneIn = 0.0, outreach = false))
        assertEquals(0, e.outreach.plan().planned)
        assertTrue(client.calls.isEmpty())
        opening(e, "o", at(9, 0), at(12, 0))
        clock.time = at(9, 1)
        assertTrue(e.outreach.deliverDue(true).sent.isEmpty())
    }

    @Test fun anUnansweredPointComesBackOnceAtMost() = runTest {
        val (e, _) = engine(FakeClient(replies()), at(13, 0))
        opening(e, "o", at(9, 0), at(12, 0), topic = "how the bank interview went", status = "sent", sentAt = at(9, 0))
        val idea = OutreachIdea("followup", "how the bank interview went", "again", 8, 0.9, "18:00", "22:00")
        assertTrue(e.outreach.choose(listOf(idea), at(13, 0), monday, 2).isEmpty(), "not again without being a lighter second try")
        assertEquals(1, e.outreach.choose(listOf(idea.copy(again = true)), at(13, 0), monday, 2).size)
    }

    @Test fun migrationTurnsThreadsIntoLoops() {
        val (e, _) = engine(FakeClient(replies()), at(7, 0))
        e.outreach.saveThread(ChatThread(id = "t1", topic = "G's interview at the bank", about = "you",
            openedOn = "2026-12-14", followUpOn = "2026-12-14", open = true))
        e.outreach.saveThread(ChatThread(id = "t2", topic = "old closed thing", about = "you",
            openedOn = "2026-11-01", open = false))
        e.outreach.migrateThreads(at(7, 0))
        assertTrue(e.loops.open().any { it.what.contains("interview") }, "the open thread became a loop")
        assertTrue(e.outreach.threads().isEmpty(), "no thread records are left")
        val before = e.loops.all().size
        e.outreach.migrateThreads(at(7, 0))
        assertEquals(before, e.loops.all().size, "running it twice does not duplicate")
    }

    @Test fun ideasParseWithDefaults() {
        val (e, _) = engine(FakeClient(replies()), at(7, 0))
        val o = extractJsonObject("""{"topic":"x","matters":40,"timely":3}""")
        val idea = e.outreach.parseIdea(o)!!
        assertEquals(10, idea.matters)
        assertEquals(1.0, idea.timely)
        assertEquals("followup", idea.kind)
        assertEquals(null, e.outreach.parseIdea(extractJsonObject("""{"why":"no topic"}""")))
    }

    private val picturePlan = """{"threads":[],"ideas":[
        {"kind":"picture","topic":"on the terrace after work","why":"a clear evening","matters":9,"timely":0.9,"best_at":"18:30","stale_after":"22:00","tone":"light"},
        {"kind":"picture","topic":"at the market this morning","why":"the flower stalls","matters":9,"timely":0.8,"best_at":"10:00","stale_after":"14:00","tone":"light"},
        {"kind":"picture","topic":"making chai in the kitchen","why":"a slow morning","matters":8,"timely":0.7,"best_at":"09:00","stale_after":"12:00","tone":"warm"},
        {"kind":"picture","topic":"waiting for the bus","why":"a funny queue","matters":7,"timely":0.6,"best_at":"20:00","stale_after":"22:30","tone":"light"},
        {"kind":"picture","topic":"the last light on the roof","why":"a good sunset","matters":7,"timely":0.5,"best_at":"19:30","stale_after":"21:00","tone":"warm"}]}"""

    private class PictureClient(private val say: (String, List<ChatMessage>) -> String, private val bytes: ByteArray?,
                                private val prompts: MutableList<String> = mutableListOf()) :
        OpenRouterClient({ "k" }) {
        override suspend fun chat(model: String, messages: List<ChatMessage>, maxTokens: Int, temperature: Double,
                                  policy: ProviderPolicy, reasoning: JsonObject?): LlmResult =
            LlmResult(say(model, messages), model, "TestProvider", 100, 20, 0, 0.0001, 5)

        override suspend fun embed(model: String, inputs: List<String>, policy: ProviderPolicy): EmbedResult =
            EmbedResult(inputs.map { FakeClient.hashVector(it) }, model, "TestProvider", inputs.size * 10, 0.000001, 3)

        override suspend fun generateImage(model: String, prompt: String, references: List<String>, resolution: String?,
                                           quality: String?, maxUsdPerImage: Double?): ImageResult {
            prompts += prompt
            val b = bytes ?: throw LlmException("no picture today", 500)
            return ImageResult(b, model, "P", 0.01, "gen-$model", 5)
        }

        override suspend fun endpoints(model: String): List<EndpointInfo> =
            listOf(EndpointInfo("P", null, null, 0, 1.0, perImageUsd = 0.01))
    }

    private fun pictureEngine(now: Long, imagesOn: Boolean = true, bytes: ByteArray? = byteArrayOf(1, 2, 3),
                              plan: String = picturePlan,
                              prompts: MutableList<String> = mutableListOf()): Pair<CompanionEngine, FixedClock> {
        val store = InMemoryStore()
        val clock = FixedClock(now)
        val base = repoBehaviour()
        val b = Behaviour(base.version, base.prompts,
            base.models.copy(images = base.models.images.copy(perDayMin = 2, perDayMax = 2)), base.timing, base.voice,
            base.guardrails, base.memory, base.life, base.outreach, base.scout, base.evolution, base.testing, base.loops,
            base.shaping, base.tags, base.stance, base.feelings, base.options)
        val settings = UserSettings(slipOneIn = 0.0, imagesEnabled = if (imagesOn) true else null)
        val client = PictureClient(replies(plan), bytes, prompts)
        val router = Router(client, store, { b }, { settings }, clock)
        val e = CompanionEngine(store, router, { b }, { settings }, clock, Random(11))
        var n = 0
        e.saveGeneratedImage = { "gen_chat_${++n}.jpg" }
        e.saveCharacter(CharacterCard(name = "Riya", userName = "G", city = "Pune", age = "29", appearance = "Tall, short dark hair.",
            work = "designer", samples = "[banter] lol no\nhaha ok"))
        return e to clock
    }

    @Test fun pictureIdeasAreCappedByTheDailyAllowance() = runTest {
        val (e, _) = pictureEngine(at(7, 30))
        e.outreach.plan()
        val pending = e.outreach.pending()
        val pics = pending.filter { it.kind == Message.KIND_PICTURE }
        assertEquals(2, pics.size, "five picture ideas with an allowance of two keep two: ${pending.map { it.topic }}")
        assertTrue(pending.all { it.kind == Message.KIND_PICTURE })
        // With pictures off the same ideas are dropped entirely: never a text-only opening pretending to be a picture.
        val (off, _) = pictureEngine(at(7, 30), imagesOn = false)
        off.outreach.plan()
        assertTrue(off.outreach.pending().none { it.kind == Message.KIND_PICTURE }, off.outreach.pending().map { it.topic }.toString())
    }

    @Test fun aPictureOpeningSendsAPictureBubble() = runTest {
        val (e, clock) = pictureEngine(at(7, 30))
        e.outreach.saveOpening(Opening("op1", e.life.dateOf(at(18, 30)).toString(), at(18, 30), at(22, 0), Message.KIND_PICTURE,
            "on the terrace after work", "a clear evening", listOf("look at this sky"), 0.8, at(7, 0)))
        clock.time = at(18, 31)
        val r = e.outreach.deliverDue(background = true)
        val sent = r.sent.single()
        assertEquals(Message.KIND_PICTURE, sent.kind)
        assertEquals("look at this sky", sent.text, "the caption is the opening's first bubble")
        val takes = PictureTakes.load(e.store, sent.id.toString())
        assertEquals(2, takes.size, "two takes are recorded under the message id")
        assertTrue(PictureTakes.load(e.store, "outreach_op1").isEmpty(), "nothing is left under the working id")
        val saved = e.outreach.openings().single { it.id == "op1" }
        assertEquals("sent", saved.status)
        assertEquals(listOf(sent.id), saved.messageIds)
    }

    @Test fun theSceneComesFromLifeNotThePlannerTopic() = runTest {
        val prompts = mutableListOf<String>()
        val (e, clock) = pictureEngine(at(7, 30), prompts = prompts)
        e.outreach.saveOpening(Opening("op3", e.life.dateOf(at(18, 30)).toString(), at(18, 30), at(22, 0), Message.KIND_PICTURE,
            "a violet lantern party", "a clear evening", listOf("look at this"), 0.8, at(7, 0)))
        clock.time = at(18, 31)
        val r = e.outreach.deliverDue(background = true)
        assertEquals(Message.KIND_PICTURE, r.sent.single().kind)
        assertTrue(prompts.isNotEmpty(), "the picture was made")
        val activity = runCatching { e.life.liveState(at(18, 31)) }.getOrNull()?.activity?.trim().orEmpty()
            .ifBlank { "free time" }
        prompts.forEach { p ->
            assertTrue(activity in p, "the scene comes from life: $p")
            assertFalse("violet" in p.lowercase(), "the planner topic never reaches the image prompt: $p")
        }
    }

    @Test fun aPictureOpeningWithNoTakesIsDroppedNotSent() = runTest {
        val (e, clock) = pictureEngine(at(7, 30), bytes = null)
        e.outreach.saveOpening(Opening("op2", e.life.dateOf(at(18, 30)).toString(), at(18, 30), at(22, 0), Message.KIND_PICTURE,
            "on the terrace after work", "a clear evening", listOf("look at this sky"), 0.8, at(7, 0)))
        val before = e.store.recentMessages(50).size
        clock.time = at(18, 31)
        val r = e.outreach.deliverDue(background = true)
        assertTrue(r.sent.isEmpty())
        assertEquals("dropped", e.outreach.openings().single { it.id == "op2" }.status)
        assertEquals(before, e.store.recentMessages(50).size, "no message is added without a picture")
    }

    /** Round 4, A6 (J4): an opening planned from a loop follows the loop's new date, and never survives a closed loop. */
    @Test fun movingOrClosingALoopMovesOrDropsItsPlannedOpening() {
        val (e, _) = engine(FakeClient(replies()), at(7, 30, monday))
        val loop = e.loops.add("user", "design interview", "event", "Monday 11:00", 5, emptyList(), at(20, 0, monday.minusDays(1)))
        val tuesday = monday.plusDays(1)
        e.outreach.saveOpening(Opening("o-int", monday.toString(), at(18, 30), at(22, 0), "followup",
            "how the Monday design interview went", "the design interview was on Monday",
            listOf("how did the Monday design interview go?"), 0.8, at(7, 0), "pending",
            thread = loop.id, followUpId = loop.followUps.first { it.kind == "after" }.id))
        val now = at(10, 0, monday)
        val afterMove = assertNotNull(e.loops.update(loop.id, "moved", "Tuesday 11:00", null, now))
        val moved = e.outreach.onLoopChanged(loop, afterMove, now)
        assertEquals(1, moved.size)
        val o = moved.single()
        assertEquals("pending", o.status)
        assertEquals(tuesday.toString(), o.date)
        assertEquals(zc.at(tuesday, LocalTime.of(18, 30)), o.sendAt, "same local time on the new day")
        assertTrue("Tuesday" in o.topic && "Monday" !in o.topic, o.topic)
        assertTrue("Tuesday" in o.bubbles.single() && "Monday" !in o.bubbles.single(), o.bubbles.toString())
        assertTrue("Tuesday" in o.why && "Monday" !in o.why, o.why)
        assertEquals(afterMove.followUps.first { it.kind == "after" && !it.done }.id, o.followUpId)
        assertEquals(o, e.outreach.openings().single { it.id == "o-int" }, "the moved opening is saved")

        val closed = assertNotNull(e.loops.update(loop.id, "cancelled", null, null, now))
        val dropped = e.outreach.onLoopChanged(afterMove, closed, now)
        assertEquals("dropped", dropped.single().status)
        assertTrue("plan changed" in dropped.single().note, dropped.single().note)
        assertEquals("dropped", e.outreach.openings().single { it.id == "o-int" }.status)
        assertTrue(e.outreach.onLoopChanged(closed, closed, now).isEmpty(), "no pending openings left to touch")
    }

    @Test fun togglingOutreachOffThenOnMidPlanDropsStaleOpenings() = runTest {
        var e: CompanionEngine? = null
        val base = replies()
        val client = FakeClient { model, msgs ->
            e?.let {
                it.outreach.saveSettings(it.settings().copy(outreach = false))
                it.outreach.saveSettings(it.settings().copy(outreach = true))
            }
            base(model, msgs)
        }
        val pair = engine(client, at(7, 30, monday))
        val eng = pair.first
        e = eng
        eng.loops.add("user", "design interview", "event", "Monday 11:00", 5, emptyList(), at(20, 0, monday.minusDays(1)))
        val report = eng.outreach.plan(midday = false)
        assertEquals(0, report.planned)
        assertTrue(eng.outreach.pending().isEmpty(), "stale opening must not be saved after off->on toggle")
    }

    @Test fun turningOutreachOffCancelsUndeliveredOpeningInTypingInterval() = runTest {
        val (e, clock) = engine(FakeClient(replies()), at(10, 0, monday))
        e.saveCharacter(e.character().copy(name = "Mina"))
        e.outreach.saveOpening(Opening("op-typing", monday.toString(), clock.now(), clock.now() + 3_600_000L,
            "checkin", "tea", "quiet day", listOf("Want some chai later this evening?"), 0.9, clock.now()))
        val delivered = e.outreach.deliverDue(background = false)
        val bubble = delivered.sent.single()
        assertTrue(bubble.deliverAt > clock.now(), "opening bubble should have typing delay when background=false")
        e.outreach.saveSettings(e.settings().copy(outreach = false))
        assertTrue(e.store.message(bubble.id)?.deletedAt != null, "undelivered opening bubble must be cancelled when outreach turns off")
    }
}
