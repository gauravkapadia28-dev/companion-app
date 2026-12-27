package com.companionapp.core

import java.time.LocalDate
import java.time.LocalTime
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Jobs that end, hours nobody knows yet, and one visit that differs from the usual week. */
class TimetableTest {
    private val mon = LocalDate.of(2026, 12, 14)
    private val wed = mon.plusDays(2)
    private val thu = mon.plusDays(3)
    private val fri = mon.plusDays(4)
    private val sat = mon.plusDays(5)
    private val clock = FixedClock(0).also { it.time = it.at(mon, LocalTime.of(9, 0)) }
    private fun at(d: LocalDate, h: Int, m: Int = 0) = clock.at(d, LocalTime.of(h, m))
    private fun now(d: LocalDate, h: Int, m: Int = 0) { clock.time = at(d, h, m) }

    private val week = WeekPlan(listOf(
        WeekActivity("act_1", WeekKinds.STUDY, "Accounting"), WeekActivity("act_2", WeekKinds.JOB, "Bookshop")))
    private fun block(id: Int, days: String, start: String, end: String, what: String, kind: String = "work", phone: String = "away") =
        RoutineBlock(days = days, start = start, end = end, what = what, kind = kind, phone = phone, id = "blk_$id", jitterMinutes = 0)
    private val sleep = block(1, LifeEngine.ALL_DAYS, "23:30", "07:30", "asleep", "sleep", "asleep")
    private val lesson = block(2, "Wed", "10:00", "12:00", "Accounting", "class")
    private val shift = block(3, "Fri", "17:00", "21:00", "Bookshop")

    private fun engine(vararg extra: RoutineBlock, routine: List<RoutineBlock> = listOf(sleep, lesson, shift)): CompanionEngine {
        val store = InMemoryStore()
        val b = repoBehaviour().let { Behaviour(it.version, it.prompts, it.models, it.timing, it.voice, it.guardrails, it.memory,
            it.life.copy(events = emptyList(), illness = it.life.illness.copy(perYear = 0.0)), it.outreach, it.scout, it.evolution, it.testing,
            it.loops, it.shaping, it.tags, it.stance, it.feelings, it.options, it.weekContent) }
        val settings = UserSettings(slipOneIn = 0.0)
        val e = CompanionEngine(store, Router(FakeClient { _, _ -> "{}" }, store, { b }, { settings }, clock), { b }, { settings }, clock)
        e.saveCharacter(CharacterCard(name = "Mina", userName = "Alex", city = "Delhi", week = week, work = "Works at a bookshop."))
        e.life.applySchedule(Routine(routine + extra), WeekLinks(listOf(WeekRoutineLink("act_1", "id:blk_2"), WeekRoutineLink("act_2", "id:blk_3"))))
        return e
    }

    private fun CompanionEngine.save(change: (Timetable) -> TimetableResult): ChangeSet {
        val before = life.timetable()
        val r = change(before)
        return assertNotNull(evolution.saveTimetable(before, assertNotNull(r.after, r.problem), lines = r.lines))
    }
    private fun CompanionEngine.doing(d: LocalDate, h: Int, m: Int = 0) = life.liveState(at(d, h, m)).activity
    private fun CompanionEngine.facts() = Facts.weekFacts(character(), behaviour().weekContent, behaviour().options).joinToString(" ") { it.text }

    @Test fun leavingAJobKeepsItsPastAndAMistakeRemovesIt() {
        val e = engine()
        assertEquals("Bookshop", e.doing(fri.minusDays(7), 18))
        now(sat, 10)
        assertEquals("Bookshop", e.doing(fri.plusDays(7), 18))
        val before = e.life.timetable()

        // Looking at the change and cancelling writes nothing.
        assertTrue(TimetableEdit.end(before, "act_2", fri.minusDays(7), sat).ok)
        assertEquals(before, e.life.timetable())

        val left = e.save { TimetableEdit.end(it, "act_2", fri.minusDays(7), sat) }
        assertEquals("Bookshop", e.doing(fri.minusDays(7), 18), "the last shift stays")
        assertEquals("free time at home", e.doing(fri, 18), "a shift after the last one goes, even on a day already planned")
        assertEquals("free time at home", e.doing(fri.plusDays(7), 18))
        assertTrue(e.character().week!!.activity("act_2")!!.past)
        assertTrue("last day of Bookshop is 2026-12-11" in e.facts(), e.facts())
        assertEquals("Accounting", e.doing(wed.plusDays(7), 11))

        assertTrue(e.evolution.undoWithResult(left.id).skippedFields.isEmpty())
        assertEquals(before, e.life.timetable())
        assertEquals("Bookshop", e.doing(fri, 18))

        e.save { TimetableEdit.mistake(it, "act_2", sat, e.character().work).also { r -> assertTrue(r.lines.any { l -> "still mention bookshop" in l }, r.lines.toString()) } }
        assertEquals("free time at home", e.doing(fri.minusDays(7), 18), "never worked there, so not in the past either")
        assertNull(e.character().week!!.activity("act_2"))
        assertFalse("Bookshop" in e.facts())
        assertEquals("Accounting", e.doing(wed.plusDays(7), 11))
    }

    @Test fun theLastShiftRunsPastMidnightAndTheJobEndsWithIt() {
        val e = engine(routine = listOf(sleep, lesson, shift.copy(start = "22:00", end = "02:00")))
        e.save { TimetableEdit.end(it, "act_2", fri, mon) }
        assertFalse(e.character().week!!.activity("act_2")!!.past)
        now(sat, 1)
        assertEquals("Bookshop", e.doing(sat, 1, 30))
        assertEquals("asleep", e.doing(sat, 2, 0))
        val t = e.life.timetable()
        assertFalse(TimetableEdit.isPastAt(t, "act_2", sat.atTime(1, 59)))
        assertTrue(TimetableEdit.isPastAt(t, "act_2", sat.atTime(2, 0)))
        assertNotEquals("Bookshop", e.doing(fri.plusDays(7), 23))
        val both = listOf(fri, sat).map { d -> e.life.visitOf(e.life.ensureDay(d).blocks.first { it.what == "Bookshop" })?.key }
        assertEquals(listOf("blk_3@2026-12-18", "blk_3@2026-12-18"), both, "both days open the same shift")
    }

    @Test fun aJobEndingFridayAndAnotherStartingMondayDontDependOnWhenYouLook() {
        val e = engine()
        now(fri, 20)
        e.save { t ->
            val ended = TimetableEdit.end(t, "act_2", fri, fri).after!!
            val (w, id) = WeekEdit.addActivity(ended.week, WeekKinds.JOB, "Museum")
            val museum = shift.copy(id = WeekRoutine.nextBlockId(ended.routine), days = "Mon,Fri", what = "Museum", firstDay = mon.plusDays(7).toString())
            TimetableResult(ended.copy(week = w, routine = ended.routine.copy(blocks = ended.routine.blocks + museum), links = ended.links.link(id, "id:${museum.id}")))
        }
        now(mon.plusDays(7), 9)
        assertEquals("Bookshop", e.doing(fri, 18), "Friday was never opened before Monday")
        assertEquals("Museum", e.doing(mon.plusDays(7), 18))
        assertEquals("Museum", e.doing(fri.plusDays(7), 18))
    }

    @Test fun onlyTheEndOfThursdayIsKnown() {
        val known = RoutinePlanner.addHours(week, RoutineDraft(Routine(listOf(sleep, lesson, shift)), WeekLinks()), "act_2", "Thu", "", "21:00", "Bookshop", kind = "work")
        assertEquals("Thu until 21:00 Bookshop", WeekRoutine.label(assertNotNull(known.draft, known.problem).routine.blocks.last()))
        val e = engine(known.draft!!.routine.blocks.last())
        val five = e.life.liveState(at(thu, 17))
        assertTrue(five.open)
        assertEquals("Bookshop, ends at 21:00, start unknown", five.activity)
        assertTrue(e.life.ensureDay(thu).blocks.none { it.kind == "work" })
        assertTrue("don't say you're there" in e.life.context(at(thu, 17)))
        assertEquals("free time at home", e.doing(thu, 21, 30))
        // Finding out the start completes the same shift.
        val done = RoutinePlanner.editBlock(RoutinePlanner.start(e.life.routine(), WeekLinks.read(e.store)), "id:blk_4", known.draft!!.routine.blocks.last().copy(start = "17:00"))
        e.life.applySchedule(done.draft!!.routine, done.draft!!.links)
        assertEquals("free time at home", e.doing(thu, 16))
        assertEquals("Bookshop", e.doing(thu, 18))
    }

    @Test fun dinnerMovesToSaturdayAndIsBackOnFridayNextWeek() {
        val dinner = block(4, "Fri", "19:00", "21:00", "Dinner with Asha", "social", "people")
        val e = engine(dinner, routine = listOf(sleep, lesson))
        e.save { TimetableEdit.changeOne(it, OccurrenceChange("blk_4", fri.toString(), toDate = sat.toString())) }
        val cover = e.life.timetable()
        e.save { TimetableEdit.addOnce(it, fri, shift.copy(start = "18:00", end = "23:00"), "act_2") }
        assertEquals("Bookshop", e.doing(fri, 20))
        assertEquals("Dinner with Asha", e.doing(sat, 20))
        assertEquals("Dinner with Asha", e.doing(fri.plusDays(7), 20))
        assertEquals("free time at home", e.doing(sat.plusDays(7), 20))

        // An unrelated class moves later, through the ordinary routine screen's save.
        val draft = RoutinePlanner.start(e.life.routine(), WeekLinks.read(e.store))
        val edited = RoutinePlanner.editBlock(draft, "id:blk_2", lesson.copy(start = "11:00", end = "13:00")).draft!!
        e.life.applySchedule(edited.routine, edited.links)
        assertEquals("Dinner with Asha", e.doing(sat, 20))
        assertEquals("Bookshop", e.doing(fri, 20), "cover isn't lost either")
        assertEquals("Accounting", e.doing(wed, 12, 30))
        assertNull(e.evolution.saveTimetable(cover, cover.copy(changes = emptyList())), "a change made from an older timetable is refused")

        // From now on they meet on Saturdays: past Fridays stay.
        now(sat, 9)
        e.save { TimetableEdit.changeFrom(it, "blk_4", mon.plusDays(7), dinner.copy(days = "Sat")) }
        assertEquals("Dinner with Asha", e.doing(fri.minusDays(7), 20))
        assertEquals("Dinner with Asha", e.doing(sat.plusDays(7), 20))
        assertEquals("free time at home", e.doing(fri.plusDays(7), 20))
    }

    @Test fun aClashCanStayUndecidedForOneFriday() {
        val dinner = block(4, "Fri", "19:00", "22:00", "Dinner with Asha", "social", "people")
        val e = engine(routine = listOf(sleep, shift, dinner))
        val clash = Occurrences.overlaps(fri, e.life.routine()).single()
        assertEquals(fri.atTime(19, 0) to fri.atTime(21, 0), clash.from to clash.to)
        e.save { TimetableEdit.undecided(it, clash) }
        val s = e.life.liveState(at(fri, 20))
        assertTrue(s.open)
        assertEquals("undecided: Bookshop or Dinner with Asha", s.activity)
        assertEquals("Dinner with Asha", e.doing(fri.plusDays(7), 21, 30))
    }

    @Test fun hoursToCheckHoldOnlyThatJobUntilTheyAreKnown() {
        val e = engine()
        e.save { TimetableEdit.hold(it, "act_2") }
        assertTrue(e.life.liveState(at(fri, 18)).open)
        assertTrue("hours at Bookshop have changed" in e.life.context(at(mon, 9)))
        assertEquals("Accounting", e.doing(wed, 11))
        e.save { TimetableEdit.changeFrom(it, "blk_3", mon, shift.copy(days = "Thu")) }
        assertEquals("Bookshop", e.doing(thu, 18))
        assertEquals("free time at home", e.doing(fri, 18))
        assertFalse("hours at Bookshop have changed" in e.life.context(at(mon, 9)))
        assertEquals("act_2", WeekLinks.read(e.store).ownerOf("id:blk_4"))
    }

    @Test fun aBreakInOneNightShiftAndATripThatMissesIt() {
        val e = engine(routine = listOf(sleep, shift.copy(start = "22:00", end = "02:00")))
        e.save { TimetableEdit.addOnce(it, sat, RoutineBlock(start = "01:00", end = "01:15", what = "a break", phone = "free")) }
        assertEquals("Bookshop", e.doing(sat, 0, 59))
        assertEquals("a break", e.doing(sat, 1, 5))
        assertEquals("Bookshop", e.doing(sat, 1, 15))
        assertEquals("Bookshop", e.doing(sat.plusDays(7), 1, 5))
        e.life.records.savePlace(LocationPeriod("p1", "Pune", fri.toString(), fri.toString()))
        e.life.replanFrom(mon)
        assertNotEquals("Bookshop", e.doing(sat, 1, 30), "missing the shift misses its last hours too")
    }

    @Test fun undoKeepsALaterEditAndARemovedBlocksIdIsNeverReused() {
        val e = engine()
        val gone = e.save { TimetableEdit.mistake(it, "act_2", mon) }
        val t = e.life.timetable()
        assertEquals("blk_4", WeekRoutine.nextBlockId(t.routine))
        val edited = RoutinePlanner.editBlock(RoutineDraft(t.routine, t.links), "id:blk_2", lesson.copy(start = "11:00", end = "13:00")).draft!!
        e.life.applySchedule(edited.routine, edited.links)
        assertTrue(e.evolution.undoWithResult(gone.id).skippedFields.isEmpty())
        assertEquals("Bookshop", e.doing(fri, 18))
        assertEquals("Accounting", e.doing(wed, 12, 30))
        assertEquals("act_2", WeekLinks.read(e.store).ownerOf("id:blk_3"))
    }

    @Test fun unsentNewsAboutAGoneShiftIsDropped() {
        val e = engine()
        fun opening(id: String, topic: String) = Opening(id, fri.toString(), at(fri, 20), at(fri, 23), "life", topic, topic, bubbles = listOf(topic), score = 1.0, createdAt = clock.time)
        e.outreach.saveOpening(opening("o1", "a customer at the bookshop"))
        e.outreach.saveOpening(opening("o2", "crossword practice at nine"))
        e.save { TimetableEdit.mistake(it, "act_2", mon) }
        assertEquals(listOf("o2"), e.outreach.pending().map { it.id })
    }

    @Test fun addingASeparateActivityAddsASecondOne() {
        val b = repoBehaviour()
        val option = b.weekContent.optionsFor("job_role", b.options).first { it.id == "work_baker" }
        val one = WeekEdit.choose(WeekPlan(), option, b.weekContent).plan
        assertTrue(WeekEdit.choose(one, option, b.weekContent).offerExisting)
        val two = WeekEdit.chooseSeparate(one, option, b.weekContent)
        assertEquals(2, two.plan.activities.size)
        assertEquals("act_2", two.activityId)
    }

    @Test fun anOlderRoutineStillLoads() {
        val old = """{"blocks":[{"start":"09:00","end":"17:00","what":"Work","id":"blk_1"}]}"""
        val r = lenientJson.decodeFromString(Routine.serializer(), old)
        assertEquals("" to false, r.blocks.single().lastDay to r.blocks.single().check)
    }
}
