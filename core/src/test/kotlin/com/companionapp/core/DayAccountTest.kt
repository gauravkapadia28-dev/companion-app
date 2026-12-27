package com.companionapp.core

import kotlinx.coroutines.runBlocking
import java.time.LocalDate
import java.time.LocalTime
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Today, Diary and Chat tell the same day, whoever asks first. */
class DayAccountTest {
    private val fri = LocalDate.of(2027, 1, 15)
    private val sat = fri.plusDays(1)
    private val sun = fri.plusDays(2)
    private val mon = fri.plusDays(3)
    private val clock = FixedClock(0).also { it.time = it.at(fri, LocalTime.of(9, 0)) }
    private fun at(d: LocalDate, h: Int, m: Int = 0) = clock.at(d, LocalTime.of(h, m))
    private fun now(d: LocalDate, h: Int, m: Int = 0) { clock.time = at(d, h, m) }
    private var client = FakeClient { _, _ -> error("no call expected") }

    private fun block(id: Int, days: String, start: String, end: String, what: String, kind: String, phone: String, with: String = "") =
        RoutineBlock(days = days, start = start, end = end, what = what, kind = kind, phone = phone, with = with, id = "blk_$id", jitterMinutes = 0)

    private fun engine(quiet: Boolean = true, illPerYear: Double = 0.0): CompanionEngine {
        val store = InMemoryStore()
        val b = repoBehaviour().let { Behaviour(it.version, it.prompts, it.models, it.timing, it.voice, it.guardrails, it.memory,
            it.life.copy(events = if (quiet) emptyList() else it.life.events, illness = it.life.illness.copy(perYear = illPerYear)),
            it.outreach, it.scout, it.evolution, it.testing, it.loops, it.shaping, it.tags, it.stance, it.feelings, it.options, it.weekContent) }
        val settings = UserSettings(slipOneIn = 0.0)
        val e = CompanionEngine(store, Router(client, store, { b }, { settings }, clock), { b }, { settings }, clock)
        e.saveCharacter(CharacterCard(name = "Mina", userName = "Alex", city = "Delhi"))
        e.life.records.saveCast(CastMember("c1", "Asha", "friend"))
        e.life.records.saveRoutine(Routine(listOf(
            block(1, LifeEngine.ALL_DAYS, "23:30", "07:30", "asleep", "sleep", "asleep"),
            block(2, "Fri", "17:00", "21:00", "Bookshop", "work", "away"),
            block(3, "Sat", "19:00", "21:00", "dinner with Asha", "social", "people", "Asha"))))
        return e
    }

    private val clue = "you two got stuck on sixteen down of the crossword"
    private fun CompanionEngine.puzzle() = life.records.saveEvents(sat.toString(), listOf(
        LifeEvent("e1", sat.toString(), at(sat, 16), "work", "a parcel of books arrived"),
        LifeEvent("e2", sat.toString(), at(sat, 20, 45), "friends", clue, Feelings(mood = -0.1), with = "Asha")))
    private fun DayAccount.text() = plan.blocks.joinToString { "${it.what} ${it.note}" } + happened.joinToString { it.text }

    @Test fun nothingShowsBeforeItsTime() {
        val e = engine()
        e.puzzle()
        now(sat, 20, 44)
        assertFalse("sixteen" in e.life.account(sat).text())
        assertFalse("sixteen" in e.life.context(clock.now()))
        assertTrue("dinner with Asha" in e.life.context(clock.now()))
        assertTrue("parcel" in e.life.account(sat).text(), "what has happened stays")
        now(sat, 20, 45)
        assertTrue("sixteen" in e.life.account(sat).plan.blocks.single { it.what == "dinner with Asha" }.note)
        assertEquals(listOf("e1", "e2"), e.life.account(sat).happened.map { it.id })
        assertTrue("sixteen" in e.life.context(clock.now()))
    }

    @Test fun lookingAheadSettlesNothing() {
        val e = engine(quiet = false, illPerYear = 365.0)
        now(sat, 10)
        val before = e.life.account(sun)
        assertTrue(before.ahead && before.happened.isEmpty() && before.plan.blocks.isNotEmpty())
        assertNull(e.life.records.plan(sun.toString()))
        assertNull(e.life.records.events(sun.toString()))
        assertTrue(e.life.records.illnesses().isEmpty())
    }

    @Test fun overnightWordingWaitsForItsBlock() {
        val plan = DayPlan(sat.toString(), listOf(PlanBlock(at(sat, 19), at(sat, 21), "dinner", note = "they give up on the last clue")), "nightly")
        val events = listOf(LifeEvent("e2", sat.toString(), at(sat, 20, 45), "friends", clue))
        assertEquals("", DayAccounts.visible(plan, emptyList(), at(sat, 18)).blocks.single().note)
        assertEquals("", DayAccounts.visible(plan, events, at(sat, 20)).blocks.single().note)
        assertEquals("they give up on the last clue", DayAccounts.visible(plan, events, at(sat, 21)).blocks.single().note)
    }

    @Test fun theOvernightWriterIsNotToldWhatIsStillToHappen() = runBlocking {
        val asked = mutableListOf<String>()
        client = FakeClient { _, m -> asked += m.last().content; "{}" }
        val e = engine()
        e.puzzle()
        now(sat, 4)
        e.life.planDay(sat)
        assertTrue("dinner with Asha" in asked.single())
        assertFalse("sixteen" in asked.single())
    }

    /** The phone was off from Friday evening to Monday morning, with nothing running in the background. */
    @Test fun everyOrderOfReadingGivesTheSameWeekend() = runBlocking {
        val orders = listOf("TCD", "TDC", "CTD", "CDT", "DTC", "DCT")
        for (ill in listOf(0.0, 90.0)) {
            val seen = orders.map { order ->
                val written = mutableListOf<String>()
                client = FakeClient { _, m -> written += m.last().content; "We had dinner." }
                val e = engine(quiet = false, illPerYear = ill)
                e.life.account(fri)
                now(mon, 9)
                var chat = ""
                for (c in order) when (c) {
                    'T' -> e.life.account(sat)
                    'C' -> { val calls = client.calls.size; chat = e.life.context(clock.now(), "how was the weekend?"); assertEquals(calls, client.calls.size) }
                    'D' -> e.life.writeDiary(sat)
                }
                fun facts(d: LocalDate) = e.life.account(d).let { a -> a.plan to a.happened.map { it.copy(id = "") } }
                // Chat quotes the entry once there is one; the days behind it are the same.
                e.life.records.saveDiary(DiaryEntry(sat.toString(), "We had dinner."))
                listOf(facts(sat), facts(sun), facts(mon), e.life.records.illnesses().map { it.start to it.end },
                    written.single().substringAfter("block by block:").substringBefore("How it felt"), e.life.context(clock.now(), "how was the weekend?")).also { assertTrue(chat.isNotBlank()) }
            }
            seen.forEachIndexed { i, x -> assertEquals(seen.first(), x, "${orders[i]} with $ill") }
        }
    }

    @Test fun mondayCanTellSaturdayWithoutAnEntryAndLeavesAnOpenVisitOpen() {
        val e = engine()
        e.life.account(fri)
        e.puzzle()
        now(mon, 9)
        for (asked in listOf("How was dinner?", "how was your weekend", "did you two get the crossword done?"))
            assertTrue("sixteen" in e.life.context(clock.now(), asked), asked)
        assertFalse("sixteen" in e.life.context(clock.now(), "good morning"))
        assertFalse("sixteen" in e.life.context(clock.now(), "how is work today"))
        assertNull(e.life.account(sat).diary)
        assertTrue(client.calls.isEmpty(), "opening after a gap calls nobody")

        val open = engine()
        open.life.account(fri)
        val t = open.life.timetable()
        open.evolution.saveTimetable(t, assertNotNull(TimetableEdit.changeOne(t, OccurrenceChange("blk_3", sat.toString(), undecided = true)).after))
        open.life.context(clock.now(), "how was dinner?").let { assertTrue("undecided: dinner with Asha" in it && "may not have happened" in it, it) }
    }

    @Test fun correctingThePuzzleKeepsTheMeal() {
        val e = engine()
        e.puzzle()
        now(mon, 9)
        e.life.account(sat)
        e.life.records.saveDiary(DiaryEntry(sat.toString(), "Dinner with Asha. We got stuck on sixteen down."))
        e.life.records.saveDiary(DiaryEntry(sun.toString(), "Sixteen down of the crossword, stuck again. Bus was late."))
        val told = e.store.addMemory(Memory(about = "Mina", text = "Mina got stuck on sixteen down of the crossword", createdAt = at(sun, 9)))
        val other = e.store.addMemory(Memory(about = "Mina", text = "Mina had dinner with Asha", createdAt = at(sun, 9)))
        val o = Opening("o1", mon.toString(), at(mon, 12), at(mon, 20), "news", "the crossword", "stuck on sixteen down", listOf("sixteen down!"), 1.0, at(mon, 8))
        e.outreach.saveOpening(o)

        val cs = assertNotNull(e.evolution.correctEvent(sat, "e2"))
        val a = e.life.account(sat)
        assertTrue(a.plan.blocks.any { it.what == "dinner with Asha" && it.note.isBlank() })
        assertEquals(listOf("e1"), a.happened.map { it.id })
        assertEquals("Dinner with Asha. We got stuck on sixteen down.", a.diary?.text, "her words stay")
        assertEquals(listOf(DiaryCorrection(sat.toString(), clue)), a.diary?.corrections)
        assertEquals(1, e.life.account(sun).diary?.corrections?.size)
        assertTrue("didn't happen" in e.life.context(clock.now()))
        assertNull(e.store.memory(told))
        assertNotNull(e.store.memory(other))
        assertTrue(e.outreach.pending().isEmpty())
        assertTrue(e.life.records.routine()!!.blocks.any { it.id == "blk_3" })

        assertTrue(e.evolution.undo(cs.id))
        assertEquals(2, e.life.account(sat).happened.size)
        assertTrue(e.life.account(sat).diary!!.corrections.isEmpty())
        assertNotNull(e.store.memory(told))
    }

    @Test fun aCorrectedPartIsToldTheNewWay() {
        val e = engine()
        e.puzzle()
        now(sat, 12)
        assertNull(e.evolution.correctEvent(sat, "e2", "x"), "it hasn't happened yet")
        now(mon, 9)
        e.life.records.saveDiary(DiaryEntry(sat.toString(), "Stuck on sixteen down."))
        assertNotNull(e.evolution.correctEvent(sat, "e2", "Asha solved the crossword"))
        assertNotNull(e.evolution.correctEvent(sat, "e2", "Asha finished the crossword alone"))
        val a = e.life.account(sat)
        assertEquals("Asha finished the crossword alone", a.plan.blocks.single { it.what == "dinner with Asha" }.note)
        assertEquals(listOf(DiaryCorrection(sat.toString(), clue, "Asha finished the crossword alone")), a.diary?.corrections)
    }

    @Test fun aCancelledDinnerTakesItsStoryAlong() {
        val e = engine()
        e.puzzle()
        now(mon, 9)
        e.life.account(sat)
        e.life.records.saveDiary(DiaryEntry(sat.toString(), "Dinner with Asha."))
        val t = e.life.timetable()
        assertNotNull(e.evolution.saveTimetable(t, assertNotNull(TimetableEdit.changeOne(t, OccurrenceChange("blk_3", sat.toString(), skipped = true)).after)))
        val a = e.life.account(sat)
        assertFalse("Asha" in a.text() || "sixteen" in a.text())
        assertEquals(listOf("e1"), a.happened.map { it.id })
        assertEquals(setOf("dinner with Asha, 19:00 to 21:00", clue), a.diary?.corrections?.map { it.was }?.toSet())
        assertTrue(e.life.account(sat.plusDays(7)).plan.blocks.any { it.what == "dinner with Asha" })
    }

    @Test fun anEveningThatDidNotHappenGoesWithWhatHappenedThere() {
        val e = engine()
        val evening = PlanBlock(at(sun, 19), at(sun, 21), "drinks with Asha", with = "Asha", phone = "people", kind = "social")
        e.life.records.saveEvents(sun.toString(), listOf(
            LifeEvent("e1", sun.toString(), at(sun, 19), "social", "drinks with Asha", with = "Asha", block = evening),
            LifeEvent("e2", sun.toString(), at(sun, 20), "friends", "Asha told a long story", with = "Asha")))
        now(mon, 9)
        assertTrue("drinks" in e.life.account(sun).text())
        assertNotNull(e.evolution.correctEvent(sun, "e1"))
        assertFalse("Asha" in e.life.account(sun).text())
        assertTrue(e.life.account(sun).happened.isEmpty())
    }

    @Test fun anEntryWrittenFromAnOlderVersionOfTheDayIsNotSaved() = runBlocking {
        lateinit var e: CompanionEngine
        client = FakeClient { _, _ -> e.evolution.correctEvent(sat, "e2"); "Stuck on sixteen down." }
        e = engine()
        e.puzzle()
        now(sun, 4)
        assertFalse(e.life.writeDiary(sat))
        assertNull(e.life.account(sat).diary)
    }

    @Test fun olderEntriesStillLoad() {
        assertEquals("Fine.", lenientJson.decodeFromString(DiaryEntry.serializer(), """{"date":"2027-01-16","text":"Fine."}""").told())
    }
}
