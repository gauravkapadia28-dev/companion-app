package com.companionapp.core

import java.time.LocalDate
import java.time.LocalTime
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Round 4, A5b: the clock table from `prep/A5b-clock.tsv`. Explicit weekday labels name the day a
 * commitment starts; overnight periods are one commitment across midnight and split per local date;
 * intervals include their start and exclude their end; an explicit Saturday 03:00 sleep stays Saturday;
 * the fallback reads the same routine block at exact times; invalid, equal or overlapping edits are named.
 */
class TimetableClockTest {
    private val zc = FixedClock(0)
    private val fri = LocalDate.of(2027, 1, 8)
    private val sat = fri.plusDays(1)
    private val sun = fri.plusDays(2)
    private val mon = fri.plusDays(3)
    private val wed = LocalDate.of(2027, 1, 6)
    private fun at(d: LocalDate, h: Int, m: Int = 0) = zc.at(d, LocalTime.of(h, m))

    private fun engine(): CompanionEngine {
        val store = InMemoryStore()
        val clock = FixedClock(at(fri, 12))
        val b = repoBehaviour()
        val settings = UserSettings(slipOneIn = 0.0, evolution = false)
        val e = CompanionEngine(store, Router(FakeClient { _, _ -> "{}" }, store, { b }, { settings }, clock), { b }, { settings }, clock, Random(3))
        e.saveCharacter(CharacterCard(name = "Mira", userName = "Alex", city = "Pune"))
        return e
    }

    /** SHIFT fixture from the clock table: Fri 22:00-Sat 02:00 shift, Sat 03:00-10:00 sleep, Sun repeat. */
    private fun shiftRoutine() = Routine(listOf(
        RoutineBlock(id = "s1", days = "Fri", start = "22:00", end = "02:00", what = "night shift", where = "hospital",
            phone = "away", kind = "work", jitterMinutes = 0),
        RoutineBlock(id = "s2", days = "Sat", start = "03:00", end = "10:00", what = "asleep", where = "home",
            phone = "asleep", kind = "sleep", jitterMinutes = 0),
        RoutineBlock(id = "s3", days = "Sat", start = "02:00", end = "03:00", what = "commute home",
            phone = "nearby", kind = "commute", jitterMinutes = 0),
        RoutineBlock(id = "s4", days = "Sun", start = "22:00", end = "02:00", what = "night shift", where = "hospital",
            phone = "away", kind = "work", jitterMinutes = 0),
    ))

    /** MIRA fixture: Mon/Wed 10:00-12:00 studying nearby, Sat 08:00-14:00 away, no commute. */
    private fun miraRoutine() = Routine(listOf(
        RoutineBlock(id = "m0", days = LifeEngine.ALL_DAYS, start = "23:45", end = "07:30", what = "asleep",
            where = "home", phone = "asleep", kind = "sleep", jitterMinutes = 0),
        RoutineBlock(id = "m1", days = "Mon,Wed", start = "10:00", end = "12:00", what = "studying", where = "college",
            phone = "nearby", kind = "work", jitterMinutes = 0),
        RoutineBlock(id = "m2", days = "Sat", start = "08:00", end = "14:00", what = "at work", where = "office",
            phone = "away", kind = "work", jitterMinutes = 0),
    ))

    @Test fun overnightShiftStaysOneCommitmentAcrossMidnightAndAnAdjacentBlock() {
        val e = engine()
        val life = e.life
        life.records.saveRoutine(shiftRoutine())
        life.replanFrom(fri)
        assertEquals(Availability.FREE, life.liveState(at(fri, 21, 59)).availability, "no shift yet")
        val start = life.liveState(at(fri, 22, 0))
        assertEquals(Availability.BUSY_AWAY, start.availability)
        assertEquals("night shift", start.activity)
        assertEquals(at(sat, 2, 0), start.until)
        for ((h, m) in listOf(0 to 1, 1 to 59)) {
            val tail = life.liveState(at(sat, h, m))
            assertEquals(Availability.BUSY_AWAY, tail.availability, "Sat $h:$m")
            assertEquals("night shift", tail.activity, "same commitment identity")
            assertEquals(at(sat, 2, 0), tail.until)
        }
        val commute = life.liveState(at(sat, 2, 0))
        assertEquals(Availability.BUSY_NEARBY, commute.availability, "end is exclusive, the adjacent block starts")
        assertEquals("commute home", commute.activity)
        assertEquals(at(sat, 3, 0), commute.until)
        val asleep = life.liveState(at(sat, 3, 0))
        assertEquals(Availability.ASLEEP, asleep.availability)
        assertEquals("asleep", asleep.activity)
        assertEquals(at(sat, 10, 0), asleep.until)
        assertEquals(Availability.FREE, life.liveState(at(sat, 10, 0)).availability)
        assertEquals(Availability.FREE, life.liveState(at(sun, 3, 0)).availability,
            "Saturday's 03:00 sleep must not be advanced to Sunday")
        assertEquals(Availability.BUSY_AWAY, life.liveState(at(sun, 22, 0)).availability)
        val mondayTail = life.liveState(at(mon, 0, 1))
        assertEquals(Availability.BUSY_AWAY, mondayTail.availability)
        assertEquals("night shift", mondayTail.activity)
        assertEquals(at(mon, 2, 0), mondayTail.until)
        assertEquals(Availability.FREE, life.liveState(at(mon, 2, 0)).availability)
        assertTrue(life.ensureDay(mon).blocks.any { it.what == "night shift" && it.start == at(mon, 0, 0) },
            "Monday carries Sunday's tail: ${life.ensureDay(mon).blocks.map { it.what to it.start }}")
    }

    @Test fun miraStudiesAndWorksOnlyOnHerOwnDaysWithNoInventedCommuteOrSundayJob() {
        val e = engine()
        val life = e.life
        life.records.saveRoutine(miraRoutine())
        life.replanFrom(wed)
        val study = life.liveState(at(wed, 10, 30))
        assertEquals(Availability.BUSY_NEARBY, study.availability)
        assertEquals("studying", study.activity)
        assertEquals(at(wed, 12, 0), study.until)
        val work = life.liveState(at(sat, 9, 0))
        assertEquals(Availability.BUSY_AWAY, work.availability)
        assertEquals("at work", work.activity)
        assertEquals(at(sat, 14, 0), work.until)
        assertTrue(life.ensureDay(sat).blocks.none { it.kind == "commute" },
            "no fabricated commute: ${life.ensureDay(sat).blocks.map { it.what }}")
        assertEquals(Availability.FREE, life.liveState(at(sat, 14, 0)).availability, "end is exclusive")
        assertEquals(Availability.FREE, life.liveState(at(sun, 9, 0)).availability, "no phantom job on Sunday")
    }

    @Test fun theFallbackReadsTheSameRoutineBlockAtExactTimes() {
        val shift = shiftRoutine()
        val mira = miraRoutine()
        val cases = listOf(
            shift to listOf(at(fri, 21, 59), at(fri, 22, 0), at(sat, 0, 1), at(sat, 1, 59), at(sat, 2, 0),
                at(sat, 3, 0), at(sat, 10, 0), at(sun, 22, 0), at(mon, 0, 1), at(mon, 2, 0)),
            mira to listOf(at(wed, 10, 30), at(sat, 9, 0), at(sat, 14, 0), at(sun, 9, 0)),
        )
        for ((routine, points) in cases) {
            val e = engine()
            val life = e.life
            life.records.saveRoutine(routine)
            life.replanFrom(fri)
            val name = e.character().name
            // Plans draw events once per day; compare until on days with no event-added block, since the
            // routine-only fallback cannot see a dated event's added block.
            val cleanDays = points.associateWith { t ->
                val d = zc.zoned(t).toLocalDate()
                life.ensureDay(d)
                life.records.events(d.toString()).orEmpty().isEmpty()
            }
            for (t in points) {
                val live = life.liveState(t)
                val fallback = assertNotNull(routineState(routine, zc.zoned(t), name), "fallback at $t")
                assertEquals(live.availability, fallback.availability, "availability at $t")
                assertEquals(live.activity, fallback.activity, "activity at $t")
                if (cleanDays.getValue(t)) assertEquals(live.until, fallback.until, "until at $t")
            }
        }
    }

    @Test fun equalEndpointsInvalidTimesAndOverlapsAreNamedAndChangeNothing() {
        val e = engine()
        val life = e.life
        life.records.saveRoutine(miraRoutine())
        val before = life.records.routine()
        val seedBefore = e.character().schedule
        val group = life.usualHours().first()
        // ED-03: equal endpoints are rejected by name.
        val equal = life.setUsualHours(group.copy(wake = "07:30", sleep = "07:30"))
        assertIs<HoursResult.Invalid>(equal)
        assertTrue("same time" in equal.reason, equal.reason)
        // ED-04: an unreadable local time is rejected by name, not silently replaced by the seed.
        val invalid = life.setUsualHours(group.copy(wake = "25:99"))
        assertIs<HoursResult.Invalid>(invalid)
        assertTrue("07:30" in invalid.reason, invalid.reason)
        // Work start equal to its end is rejected too.
        val equalWork = life.setUsualHours(group.copy(workDays = "Mon,Wed", workStart = "10:00", workEnd = "10:00"))
        assertIs<HoursResult.Invalid>(equalWork)
        assertEquals(before, life.records.routine())
        assertEquals(seedBefore, e.character().schedule)
        assertTrue(e.evolution.history().isEmpty(), "a refused edit leaves no history")
        // ED-01/ED-02: adjacency is valid; a one-minute overlap is refused and names the block.
        val a = RoutineBlock(id = "a", days = "Sat", start = "01:00", end = "02:00", what = "early shift",
            phone = "nearby", kind = "work", jitterMinutes = 0)
        val adjacent = RoutineBlock(id = "b", days = "Sat", start = "02:00", end = "03:00", what = "block B",
            phone = "nearby", kind = "work", jitterMinutes = 0)
        assertNull(RoutineCheck.clash(listOf(a), adjacent), "intervals include start, exclude end")
        val overlap = adjacent.copy(start = "01:59")
        assertEquals("early shift", RoutineCheck.clash(listOf(a), overlap))
        // An overnight block is compared against the next morning's block too.
        val overnight = RoutineBlock(id = "o", days = "Fri", start = "22:00", end = "02:00", what = "night shift",
            phone = "away", kind = "work", jitterMinutes = 0)
        val nextMorning = RoutineBlock(days = "Sat", start = "01:00", end = "03:00", what = "cleaning",
            phone = "nearby", kind = "work", jitterMinutes = 0)
        assertEquals("night shift", RoutineCheck.clash(listOf(overnight), nextMorning))
        assertEquals("Start and end can't be the same time.", RoutineCheck.timeProblem("02:00", "02:00"))
    }

    @Test fun nightOwlShiftThatWouldRunIntoAFixedBlockIsRefusedWithItsName() {
        val e = engine()
        val life = e.life
        val routine = Routine(listOf(
            RoutineBlock(days = LifeEngine.ALL_DAYS, start = "23:45", end = "07:30", what = "asleep",
                phone = "asleep", kind = "sleep", jitterMinutes = 0),
            RoutineBlock(days = "Fri", start = "08:00", end = "09:00", what = "choir practice", phone = "nearby",
                kind = "evening", jitterMinutes = 0),
        ))
        life.records.saveRoutine(routine)
        val tags = repoBehaviour().tags.tags
        val changes = applyTagSets(e.character(), listOf("night owl"), emptyList(), tags)
        assertEquals(120, changes.sleepShift, "night owl moves the hours two hours later")
        val plan = assertNotNull(life.tagRoutinePlan(changes))
        assertEquals("choir practice", plan.clash, "the shifted sleep runs into the fixed Friday block")
        assertNull(plan.routine, "nothing about the hours changes on a clash")
        assertEquals(e.character().schedule, plan.seed, "the seed is unchanged")
        assertTrue(plan.lines.any { "choir practice" in it }, plan.lines.toString())
        assertEquals(routine, life.records.routine())
    }

    @Test fun aNewCardSeedsOnlySleepAndTheLegacySleepConventionIsTranslatedOnce() {
        val e = engine()
        val life = e.life
        val seeded = LifeEngine.defaultRoutine(SimpleSchedule())
        assertEquals(1, seeded.blocks.size, "a new card seeds only sleep")
        assertEquals("asleep", seeded.blocks.single().what)
        assertEquals("23:45", seeded.blocks.single().start)
        assertEquals("07:30", seeded.blocks.single().end)
        assertTrue(SimpleSchedule().workDays.isBlank(), "the defaults no longer imply a weekday job")
        // An old routine saved under the old after-midnight sleep convention moves its days once, keeping its times.
        val legacy = Routine(listOf(RoutineBlock(days = "Sat,Sun", start = "00:45", end = "09:30", what = "asleep",
            phone = "asleep", kind = "sleep", jitterMinutes = 0)))
        life.records.saveRoutine(legacy)
        assertTrue(e.migrateData(), "the one-time translation reports a change")
        val translated = life.records.routine()!!.blocks.single()
        assertEquals(setOf(java.time.DayOfWeek.SUNDAY, java.time.DayOfWeek.MONDAY), RoutineCheck.daysOf(translated.days),
            "the label moves forward one day, preserving the night it meant")
        assertEquals("00:45", translated.start)
        assertFalse(e.migrateData(), "the marker stops it running twice")
        assertEquals(translated, life.records.routine()!!.blocks.single())
        // New blocks carry persistent IDs; legacy blocks keep the content-derived key for their old links.
        val withIds = WeekRoutine.ensureIds(Routine(listOf(
            RoutineBlock(id = "blk_2", days = "Mon", start = "09:00", end = "10:00", what = "standup"),
            RoutineBlock(days = "Mon", start = "10:00", end = "11:00", what = "focus"),
        )))
        assertEquals(listOf("blk_2", "blk_3"), withIds.blocks.map { it.id })
        assertEquals("id:blk_2", WeekRoutine.key(withIds.blocks.first()))
        assertEquals("Mon|10:00-11:00|focus",
            WeekRoutine.key(RoutineBlock(days = "Mon", start = "10:00", end = "11:00", what = "focus")))
    }

    @Test fun replanningADateReconsidersItsCrossingNeighbourAndKeepsEvents() {
        val e = engine()
        val life = e.life
        life.records.saveRoutine(shiftRoutine())
        life.replanFrom(fri)
        val mondayBefore = life.ensureDay(mon)
        val eventsBefore = life.records.events(mon.toString()).orEmpty()
        assertTrue(mondayBefore.blocks.any { it.what == "night shift" }, "Monday starts with Sunday's tail")
        // Removing Sunday's shift and replanning from Sunday removes the tail from Monday too.
        life.records.saveRoutine(Routine(shiftRoutine().blocks.filterNot { it.id == "s4" }))
        life.replanFrom(sun)
        val mondayAfter = life.ensureDay(mon)
        assertTrue(mondayAfter.blocks.none { it.what == "night shift" }, "the stale tail is gone")
        assertEquals(eventsBefore, life.records.events(mon.toString()).orEmpty(), "Monday's events are kept")
        assertEquals(Availability.FREE, life.liveState(at(mon, 0, 1)).availability)
    }
}
