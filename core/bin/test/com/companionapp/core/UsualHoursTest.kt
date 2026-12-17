package com.companionapp.core

import java.time.LocalDate
import java.time.LocalTime
import kotlin.math.abs
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

class UsualHoursTest {
    private val monday = LocalDate.of(2026, 12, 14)
    private val zc = FixedClock(0)
    private fun at(d: LocalDate, h: Int, m: Int = 0) = zc.at(d, LocalTime.of(h, m))

    private fun engine(): CompanionEngine {
        val store = InMemoryStore()
        val clock = FixedClock(at(monday, 21))
        val b = repoBehaviour()
        val settings = UserSettings(slipOneIn = 0.0)
        val router = Router(FakeClient { _, _ -> "{}" }, store, { b }, { settings }, clock)
        val e = CompanionEngine(store, router, { b }, { settings }, clock, Random(3))
        e.saveCharacter(CharacterCard(name = "Riya", userName = "G", city = "Pune", work = "designer"))
        return e
    }

    private fun workdayRoutine() = Routine(listOf(
        RoutineBlock(days = WEEKDAYS, start = "23:30", end = "07:15", what = "asleep", where = "home",
            phone = "asleep", kind = "sleep", jitterMinutes = 0),
        RoutineBlock(days = WEEKDAYS, start = "07:15", end = "08:15", what = "getting ready", where = "home",
            phone = "nearby", kind = "morning", jitterMinutes = 0),
        RoutineBlock(days = WEEKDAYS, start = "08:30", end = "09:15", what = "on the bus", phone = "nearby",
            kind = "commute", jitterMinutes = 0),
        RoutineBlock(days = WEEKDAYS, start = "09:15", end = "18:00", what = "at work", where = "work",
            phone = "nearby", kind = "work", jitterMinutes = 0),
        RoutineBlock(days = WEEKDAYS, start = "19:00", end = "20:00", what = "dinner", where = "home",
            phone = "free", kind = "meal", jitterMinutes = 0),
    ))

    @Test fun changingSleepMovesTonightsSleepBlockAndNothingElse() {
        val e = engine()
        val life = e.life
        life.records.saveRoutine(workdayRoutine())
        val before = life.ensureDay(monday)
        val sleepBefore = before.blocks.last { it.kind == "sleep" }
        assertEquals(at(monday, 23, 30), sleepBefore.start)
        val group = life.usualHours().single()
        assertEquals("07:15", group.wake)
        assertEquals("23:30", group.sleep)
        assertEquals(HoursResult.Ok, life.setUsualHours(group.copy(sleep = "22:45")))
        assertEquals("22:45", life.records.routine()!!.blocks.first { it.kind == "sleep" }.start)
        // Tonight's plan was remade: its sleep moved, and no other real block did (the gap filler just got shorter).
        val after = life.ensureDay(monday)
        assertEquals(at(monday, 22, 45), after.blocks.last { it.kind == "sleep" }.start)
        fun real(plan: DayPlan) = plan.blocks.filter { it.kind != "sleep" && it.what != "free time at home" }
        assertEquals(real(before), real(after))
        assertEquals("22:45", e.character().schedule.sleep, "the seed follows the main group")
    }

    @Test fun weekdayAndWeekendSleepGiveTwoGroupsAndEachEditsAlone() {
        val e = engine()
        val life = e.life
        val weekendSleep = RoutineBlock(days = "Sat,Sun", start = "00:45", end = "09:30", what = "asleep",
            where = "home", phone = "asleep", kind = "sleep", jitterMinutes = 0)
        life.records.saveRoutine(Routine(workdayRoutine().blocks + weekendSleep))
        val groups = life.usualHours()
        assertEquals(2, groups.size)
        val weekday = groups.first { it.days == WEEKDAYS }
        val weekend = groups.first { it.days == "Sat,Sun" }
        assertEquals("07:15", weekday.wake)
        assertEquals("23:30", weekday.sleep)
        assertEquals(WEEKDAYS, weekday.workDays)
        assertEquals("09:15", weekday.workStart)
        assertEquals("18:00", weekday.workEnd)
        assertEquals("09:30", weekend.wake)
        assertEquals("00:45", weekend.sleep)
        assertEquals("", weekend.workDays)
        // Editing the weekend group changes the weekend sleep and nothing else.
        assertEquals(HoursResult.Ok, life.setUsualHours(weekend.copy(wake = "10:30")))
        var sleep = life.records.routine()!!.blocks.filter { it.kind == "sleep" }
        assertEquals("10:30", sleep.first { it.days == "Sat,Sun" }.end)
        assertEquals("07:15", sleep.first { it.days == WEEKDAYS }.end)
        // Editing the weekday group moves its own sleep and its morning block, trimmed to fit at the 08:30 bus.
        assertEquals(HoursResult.Ok, life.setUsualHours(weekday.copy(wake = "08:00")))
        val blocks = life.records.routine()!!.blocks
        sleep = blocks.filter { it.kind == "sleep" }
        assertEquals("08:00", sleep.first { it.days == WEEKDAYS }.end)
        assertEquals("10:30", sleep.first { it.days == "Sat,Sun" }.end, "the weekend group is left alone")
        val morning = blocks.first { it.kind == "morning" }
        assertEquals("08:00", morning.start)
        assertEquals("08:30", morning.end, "trimmed to the bus")
    }

    @Test fun aRoutineWithNoSleepBlockGainsOne() {
        val e = engine()
        val life = e.life
        life.records.saveRoutine(Routine(listOf(
            RoutineBlock(days = WEEKDAYS, start = "07:15", end = "08:15", what = "getting ready", phone = "nearby",
                kind = "morning", jitterMinutes = 0),
            RoutineBlock(days = WEEKDAYS, start = "09:15", end = "18:00", what = "at work", where = "work",
                phone = "nearby", kind = "work", jitterMinutes = 0),
        )))
        val group = life.usualHours().single()
        assertEquals("07:30", group.wake, "the seed's hours stand in")
        assertEquals("23:45", group.sleep)
        assertEquals(WEEKDAYS, group.workDays)
        assertEquals("09:15", group.workStart)
        assertEquals("18:00", group.workEnd)
        assertEquals(HoursResult.Ok, life.setUsualHours(group.copy(wake = "06:45", sleep = "22:30")))
        val sleep = life.records.routine()!!.blocks.filter { it.kind == "sleep" }
        assertEquals(1, sleep.size, "the writer adds the missing sleep block")
        assertEquals("22:30", sleep.single().start)
        assertEquals("06:45", sleep.single().end)
        assertEquals(LifeEngine.ALL_DAYS, sleep.single().days)
        assertEquals("asleep", sleep.single().phone)
    }

    @Test fun aBlankKindBlockWhosePhoneIsAsleepIsTheSleepBlock() {
        val e = engine()
        val life = e.life
        life.records.saveRoutine(Routine(listOf(
            RoutineBlock(days = WEEKDAYS, start = "23:20", end = "07:05", what = "in bed", phone = "asleep",
                kind = "", jitterMinutes = 0),
            RoutineBlock(days = WEEKDAYS, start = "09:15", end = "18:00", what = "at work", phone = "nearby",
                kind = "work", jitterMinutes = 0),
        )))
        val group = life.usualHours().single()
        assertEquals("07:05", group.wake)
        assertEquals("23:20", group.sleep)
        assertEquals(HoursResult.Ok, life.setUsualHours(group.copy(sleep = "22:50")))
        val blocks = life.records.routine()!!.blocks
        assertEquals(2, blocks.size, "updated in place, not added")
        assertEquals("22:50", blocks.first { it.kind == "sleep" }.start)
    }

    @Test fun anEditThatWouldOverlapWorkIsRefusedAndChangesNothing() {
        val e = engine()
        val life = e.life
        life.records.saveRoutine(workdayRoutine())
        val routineBefore = life.records.routine()
        val seedBefore = e.character().schedule
        val group = life.usualHours().single()
        val result = life.setUsualHours(group.copy(wake = "09:30"))
        assertIs<HoursResult.Clash>(result)
        assertEquals("at work", result.what, "the clash names the block it runs into")
        assertEquals(routineBefore, life.records.routine())
        assertEquals(seedBefore, e.character().schedule)
        assertTrue(e.evolution.history().isEmpty(), "a refused edit leaves no history")
    }

    @Test fun aSleepPastMidnightThatRunsIntoWorkIsRefusedWithNoMorningBlock() {
        val e = engine()
        val life = e.life
        // No morning block, so only the sleep block itself can catch the clash with work.
        life.records.saveRoutine(Routine(workdayRoutine().blocks.filter { it.kind != "morning" }))
        val routineBefore = life.records.routine()
        val group = life.usualHours().single()
        val result = life.setUsualHours(group.copy(wake = "09:45"))
        assertIs<HoursResult.Clash>(result)
        assertEquals(routineBefore, life.records.routine())
    }

    @Test fun anEarlierWakeTrimsTheMorningBlockToFit() {
        val e = engine()
        val life = e.life
        life.records.saveRoutine(workdayRoutine())
        val group = life.usualHours().single()
        assertEquals(HoursResult.Ok, life.setUsualHours(group.copy(wake = "08:20")))
        val blocks = life.records.routine()!!.blocks
        assertEquals("08:20", blocks.first { it.kind == "sleep" }.end)
        val morning = blocks.first { it.kind == "morning" }
        assertEquals("08:20", morning.start)
        assertEquals("08:30", morning.end)
    }

    @Test fun undoRestoresTheRoutineAndTheSeed() {
        val e = engine()
        val life = e.life
        life.records.saveRoutine(workdayRoutine())
        val routineBefore = life.records.routine()
        val seedBefore = e.character().schedule
        val group = life.usualHours().single()
        assertEquals(HoursResult.Ok, life.setUsualHours(group.copy(wake = "06:45", sleep = "22:30")))
        assertNotEquals(routineBefore, life.records.routine())
        assertEquals("06:45", e.character().schedule.wake)
        val change = e.evolution.history().first()
        assertEquals("Usual hours", change.title)
        assertTrue(change.lines.any { it.contains("wakes 06:45") })
        assertTrue(e.evolution.undo(change.id))
        assertEquals(routineBefore, life.records.routine())
        assertEquals(seedBefore, e.character().schedule)
        assertEquals("07:15", life.usualHours().single().wake)
    }

    @Test fun theSeedAloneReportsTheNewHoursUntilThereIsARoutine() {
        val e = engine()
        val life = e.life
        assertFalse(life.hasOwnRoutine())
        // No routine yet: the seed is the hours, so it is still up at 22:30 (asleep from 23:45).
        assertEquals(Availability.FREE, life.liveState(at(monday, 22, 30)).availability)
        val group = life.usualHours().single()
        assertEquals("07:30", group.wake)
        assertEquals("23:45", group.sleep)
        assertEquals(HoursResult.Ok, life.setUsualHours(group.copy(wake = "06:00", sleep = "22:00")))
        assertFalse(life.hasOwnRoutine(), "no routine yet: the seed is edited only")
        assertEquals("22:00", e.character().schedule.sleep)
        assertEquals("06:00", e.character().schedule.wake)
        assertEquals(Availability.ASLEEP, life.liveState(at(monday, 22, 30)).availability)
        val sleep = life.ensureDay(monday).blocks.last { it.kind == "sleep" }
        assertTrue(abs(sleep.start - at(monday, 22, 0)) <= 20 * 60_000L, "tonight's sleep follows the new seed")
    }

    private companion object { const val WEEKDAYS = "Mon,Tue,Wed,Thu,Fri" }
}
