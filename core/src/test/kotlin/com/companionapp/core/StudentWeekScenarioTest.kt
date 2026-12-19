package com.companionapp.core

import kotlinx.coroutines.test.runTest
import java.time.LocalDate
import java.time.LocalTime
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/** Round 3, D5: S1 (the student week) and S5 (initiative arc) with fake clock and hand-written model fixtures. */
class StudentWeekScenarioTest {
    private val zone = FixedClock(0)
    private val monday = LocalDate.of(2027, 1, 4)
    private fun at(d: LocalDate, h: Int, m: Int = 0) = zone.at(d, LocalTime.of(h, m))

    private fun readJson(topics: List<String> = emptyList(), needsReply: Boolean = true) =
        """{"wants":"chat","mood":"fine","tone":"light","situation":"banter","matters":1,"topics":[${topics.joinToString(",") { "\"$it\"" }}],"query":"${topics.joinToString(" ")}","needs_reply":$needsReply,"sincere_ai_question":false,"crisis":false,"note":""}"""
    private fun reply(vararg bubbles: String) = """{"move":"reply","bubbles":[${bubbles.joinToString(",") { "\"$it\"" }}]}"""

    private class Script(var read: String = "", var compose: String = "") { val prompts = mutableListOf<String>() }

    private fun engine(
        clock: FixedClock, script: Script, card: CharacterCard,
        settings: UserSettings = UserSettings(pacing = true, slipOneIn = 0.0, outreach = false, web = false, evolution = false, dailyCapUsd = 5.0),
        seed: Int = 7,
    ): CompanionEngine {
        val store = InMemoryStore()
        val b = repoBehaviour()
        val client = FakeClient { _, msgs ->
            val sys = msgs.first().content
            if (sys.contains("You read the newest")) script.read
            else {
                script.prompts += msgs.joinToString("\n") { it.content }
                script.compose
            }
        }
        return CompanionEngine(store, Router(client, store, { b }, { settings }, clock), { b }, { settings }, clock, Random(seed))
            .also { it.saveCharacter(card) }
    }

    private suspend fun exchange(e: CompanionEngine, clock: FixedClock, text: String): ExchangeOutcome.Replied {
        clock.time = maxOf(clock.time, e.receiveUserMessage(text))
        return e.runDueExchange() as ExchangeOutcome.Replied
    }

    @Test fun s1_theStudentWeekVariesTimingKeepsTheExamFactAndAllowsSilence() = runTest {
        val clock = FixedClock(at(monday, 11, 0))
        val script = Script(readJson())
        val card = ReplyContextHarness.studentCard.copy(
            schedule = SimpleSchedule(wake = "07:30", sleep = "23:45", workDays = "Mon,Tue,Wed,Thu,Fri,Sat",
                workStart = "09:30", workEnd = "18:30", workPhone = "nearby"),
            // Round 4, A6: the Friday thread, asserted on the captured prompt before the fake answers.
            biography = ReplyContextHarness.studentCard.biography + "\nShe is rebuilding models for a studio critique on Friday.",
        )
        val e = engine(clock, script, card)

        val before = clock.now()
        val busyDue = e.receiveUserMessage("stuck in the lab, it overran")
        assertTrue(busyDue > before && busyDue - before <= 25 * 60_000, "busy glance is minutes, got ${(busyDue - before) / 60000}m")
        clock.time = busyDue
        script.compose = reply("in the lab, talk after class")
        val busyOut = e.runDueExchange() as ExchangeOutcome.Replied
        assertEquals(listOf("in the lab, talk after class"), busyOut.messages.map { it.text })
        assertTrue(busyOut.lastDeliverAt - busyDue <= 60_000, "brief glance reply is short")

        clock.time = at(monday, 20, 30)
        script.read = readJson(listOf("exam", "course"))
        script.compose = reply("the one you repeated? how did it go?")
        val freeBefore = clock.now()
        val freeDue = e.receiveUserMessage("free now, how did the exam go?")
        assertTrue(freeDue - freeBefore <= 3 * 60_000, "free notice is quick, got ${(freeDue - freeBefore) / 1000}s")
        clock.time = freeDue
        val examOut = e.runDueExchange() as ExchangeOutcome.Replied
        assertTrue("failed an exam" in script.prompts.last(), "the exam fact reaches the reply request")
        assertFalse("round glasses" in script.prompts.last(), "unrelated appearance stays out")
        val examDecision = assertNotNull(e.decisionFor(examOut.messages.single().exchangeId!!))
        assertTrue("exam" in examDecision.topics, "the decision records the exam topic")
        // The delivered text itself is scripted model output (delivery evidence only, not model-quality evidence).
        assertEquals("the one you repeated? how did it go?", examOut.messages.single().text)
        assertTrue(clock.time <= at(monday, 21, 30) + 60_000, "picked up the same evening")

        // Chronological week: Tuesday to Friday evenings, with an unforced silent turn mid-week.
        for (d in 1..4) {
            clock.time = at(monday.plusDays(d.toLong()), 20)
            script.read = readJson()
            script.compose = reply("sounds good")
            if (d == 4) {
                // Friday's review question: the studio project and the Friday critique thread reach the request.
                script.read = readJson(listOf("critique", "studio", "project"))
                script.compose = reply("mm, how did that go?")
            }
            val out = exchange(e, clock, if (d == 4) "how was the review?" else "how was your day?")
            assertTrue(out.messages.isNotEmpty(), "day $d got a reply")
            if (d == 4) {
                val sent = script.prompts.last()
                assertTrue("rebuilding models for a studio critique" in sent, "the studio project reaches the reply request")
                assertTrue("studio critique" in sent, "the Friday critique thread reaches the reply request")
                assertFalse("failed an exam" in sent, "the exam biography is not dragged into the review")
                assertFalse("round glasses" in sent, "unrelated appearance stays out on Friday too")
            }
            clock.time = out.lastDeliverAt + 60_000
            if (d == 2) {
                script.read = readJson(needsReply = true)
                script.compose = """{"move":"none"}"""
                val quiet = exchange(e, clock, "ok lol")
                assertTrue(quiet.messages.isEmpty(), "an unforced 'ok lol' can end in nothing")
            }
        }

        // Saturday tutoring is a busy glance; the reply lands after the glance and the week stays monotonic.
        clock.time = at(monday.plusDays(5), 11, 0)
        script.read = readJson()
        val sat = e.receiveUserMessage("you free?")
        assertTrue(sat - clock.now() <= 25 * 60_000, "Saturday tutoring is a busy glance")
        script.compose = reply("tutoring now, talk after")
        clock.time = sat
        val satOut = e.runDueExchange() as ExchangeOutcome.Replied
        assertTrue(satOut.messages.isNotEmpty())
        clock.time = satOut.lastDeliverAt + 60_000
        // Sunday afternoon is a free quick notice.
        clock.time = at(monday.plusDays(6), 17, 0)
        val sun = e.receiveUserMessage("sunday hello")
        assertTrue(sun - clock.now() <= 3 * 60_000, "Sunday afternoon is a free quick notice")
    }

    @Test fun s5_initiativePrefersItsFindMentionsTheCastAndDropsStaleDrafts() = runTest {
        val clock = FixedClock(at(monday, 7, 30))
        val card = CharacterCard(name = "Mira", userName = "Alex", city = "Pune", stage = "middle", relationshipKind = "close friend",
            interests = "sourdough baking, trail running", samples = "[banter] lol no way")
        val settings = UserSettings(pacing = false, slipOneIn = 0.0, outreach = true, web = false, evolution = false)
        val planJson = """{"threads":[],"ideas":[
            {"kind":"its_news","topic":"a cold starter trick https://bread.example/starter","why":"from my reading","matters":6,"timely":0.6,"best_at":"10:00","stale_after":"20:00","tone":"light"},
            {"kind":"followup","topic":"how the job interview went","why":"the interview was today","matters":6,"timely":0.6,"best_at":"10:00","stale_after":"20:00","tone":"light"},
            {"kind":"share","topic":"Rohan's engineering project","why":"Rohan told me","matters":6,"timely":0.6,"best_at":"10:00","stale_after":"20:00","tone":"light"}
        ]}"""
        val drafts = """{"drafts":[
            {"n":1,"bubbles":["look https://bread.example/starter and https://bad.example/x"]},
            {"n":2,"bubbles":["how did the job interview go?"]},
            {"n":3,"bubbles":["Rohan's project is going well"]}
        ]}"""
        val store = InMemoryStore()
        val b = repoBehaviour()
        val client = FakeClient { _, msgs ->
            val sys = msgs.first().content; val user = msgs.last().content
            when {
                sys.contains("You plan the day ahead") -> planJson
                user.contains("You are texting") -> drafts
                sys.contains("check a draft text message") -> """{"ok":true}"""
                else -> """{"move":"reply","bubbles":["ok"]}"""
            }
        }
        val e = CompanionEngine(store, Router(client, store, { b }, { settings }, clock), { b }, { settings }, clock, Random(11))
        e.saveCharacter(card)
        e.scout.saveFind(Find("f1", "https://bread.example/starter", "Cold starters", gist = "Bakers cool their starter.",
            whyForYou = "you bake", topic = "sourdough starters", foundAt = at(monday, 6)))
        e.life.records.saveCast(CastMember("c1", "Rohan", "brother"))
        e.loops.add("user", "job interview", "event", "today", 5, emptyList(), clock.now())

        val report = e.outreach.plan()
        assertEquals(3, report.planned, report.note)
        val pending = e.outreach.pending()
        assertTrue(pending.first().topic.contains("bread.example/starter"), "the real find ranks first: ${pending.map { it.topic }}")
        assertTrue(pending.map { it.topic }.any { "interview" in it })
        assertTrue(pending.map { it.topic }.any { "Rohan" in it }, "a cast member's life reaches initiative")

        clock.time = pending.first().sendAt + 60_000
        val sent = e.outreach.deliverDue(background = true)
        assertTrue(sent.sent.any { "https://bread.example/starter" in it.text })
        assertTrue(sent.sent.none { "bad.example" in it.text }, "an unapproved link is stripped")
        assertNotNull(e.scout.finds().single().sharedAt, "the find is marked shared")

        clock.time = at(monday.plusDays(1), 10, 0)
        val stale = Opening("stale", e.life.dateOf(clock.now()).toString(), clock.now() + 30_000, clock.now() + 3_600_000L,
            "followup", "job interview", "the interview", listOf("how did it go?"), 0.7, clock.now(), "pending")
        e.outreach.saveOpening(stale)
        store.addMessage(Message(role = Role.USER, text = "so about the job interview tomorrow", createdAt = clock.now()))
        clock.time = stale.sendAt + 1_000
        val after = e.outreach.deliverDue(background = true)
        assertTrue(after.sent.none { it.text == "how did it go?" })
        assertEquals("dropped", e.outreach.openings().first { it.id == "stale" }.status)
        assertTrue("already came up" in e.outreach.openings().first { it.id == "stale" }.note)
    }
}
