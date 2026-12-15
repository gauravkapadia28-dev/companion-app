package com.companionapp.core

import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class LoopsTest {
    private val zone = ZoneId.of("Asia/Kolkata")
    private val clock = FixedClock(0L, zone)
    private val store = InMemoryStore()
    private val rnd = Random(7)
    private val cfg = LoopsConfig()
    private val loops = Loops(store, clock, { cfg }, rnd)

    private fun at(y: Int, m: Int, d: Int, h: Int = 12, min: Int = 0): Long =
        LocalDate.of(y, m, d).atTime(LocalTime.of(h, min)).atZone(zone).toInstant().toEpochMilli()

    private fun dateOf(ms: Long): LocalDate = LocalDate.from(clock.zoned(ms))

    // ---- DueParser ----

    @Test fun tomorrow3pm() {
        clock.time = at(2026, 12, 15, 10)
        val (due, cert) = DueParser.parse("tomorrow 3pm", clock.now(), clock)
        assertEquals("fixed", cert)
        assertEquals(at(2026, 12, 16, 15), due)
    }

    @Test fun friday() {
        clock.time = at(2026, 12, 15, 10) // Tuesday
        val (due, cert) = DueParser.parse("friday", clock.now(), clock)
        assertEquals("fixed", cert)
        assertEquals(at(2026, 12, 18, 12), due)
    }

    @Test fun nextFriday() {
        clock.time = at(2026, 12, 15, 10) // Tuesday
        val (due, cert) = DueParser.parse("next friday", clock.now(), clock)
        assertEquals("fixed", cert)
        assertEquals(at(2026, 12, 25, 12), due)
    }

    @Test fun twentyDec() {
        clock.time = at(2026, 12, 15, 10)
        val (due, cert) = DueParser.parse("20 dec", clock.now(), clock)
        assertEquals("fixed", cert)
        assertEquals(at(2026, 12, 20, 12), due)
    }

    @Test fun isoDate() {
        clock.time = at(2026, 12, 15, 10)
        val (due, cert) = DueParser.parse("2026-12-20", clock.now(), clock)
        assertEquals("fixed", cert)
        assertEquals(at(2026, 12, 20, 12), due)
    }

    @Test fun tonight() {
        clock.time = at(2026, 12, 15, 10)
        val (due, cert) = DueParser.parse("tonight", clock.now(), clock)
        assertEquals("fixed", cert)
        assertEquals(at(2026, 12, 15, 20), due)
    }

    @Test fun thisWeekend() {
        clock.time = at(2026, 12, 15, 10) // Tuesday
        val (due, cert) = DueParser.parse("this weekend", clock.now(), clock)
        assertEquals("fixed", cert)
        assertEquals(at(2026, 12, 19, 12), due)
    }

    @Test fun nextWeek() {
        clock.time = at(2026, 12, 15, 10)
        val (due, cert) = DueParser.parse("next week", clock.now(), clock)
        assertEquals("likely", cert)
        assertEquals(at(2026, 12, 22, 12), due)
    }

    @Test fun endOfMonth() {
        clock.time = at(2026, 12, 15, 10)
        val (due, cert) = DueParser.parse("end of the month", clock.now(), clock)
        assertEquals("likely", cert)
        assertEquals(at(2026, 12, 31, 18), due)
    }

    @Test fun nonsense() {
        clock.time = at(2026, 12, 15, 10)
        val (due, cert) = DueParser.parse("nonsense", clock.now(), clock)
        assertNull(due)
        assertEquals("vague", cert)
    }

    // ---- Loops ----

    @Test fun addSchedulesBeforeAndAfterForImportantFixedEvent() {
        clock.time = at(2026, 12, 15, 10)
        val l = loops.add("user", "dentist appointment", "event", "2026-12-20 3pm", 4, emptyList(), clock.now())
        assertEquals("fixed", l.certainty)
        assertEquals(at(2026, 12, 20, 15), l.dueAt)
        val kinds = l.followUps.map { it.kind }
        assertTrue("before" in kinds)
        assertTrue("after" in kinds)
        val before = l.followUps.first { it.kind == "before" }
        assertEquals(at(2026, 12, 20, 9), before.at)
        val after = l.followUps.first { it.kind == "after" }
        assertTrue(after.at > l.dueAt!!)
    }

    @Test fun decisionGetsMaxChecks() {
        clock.time = at(2026, 12, 15, 10)
        val l = loops.add("user", "whether to take the job", "decision", "", 3, emptyList(), clock.now())
        assertEquals(cfg.maxChecks, l.followUps.size)
        assertTrue(l.followUps.all { it.kind == "check" })
    }

    @Test fun vagueGetsOneCheckInRange() {
        clock.time = at(2026, 12, 15, 10)
        val l = loops.add("user", "something about the move", "event", "sometime soon", 3, emptyList(), clock.now())
        assertNull(l.dueAt)
        assertEquals("vague", l.certainty)
        assertEquals(1, l.followUps.size)
        val f = l.followUps.single()
        assertEquals("check", f.kind)
        val days = (f.at - clock.now()) / 86_400_000.0
        assertTrue(days >= 5.0 - 0.01 && days <= 10.0 + 0.01)
    }

    @Test fun duplicateWhatReturnsExisting() {
        clock.time = at(2026, 12, 15, 10)
        val a = loops.add("user", "Dentist Appointment", "event", "2026-12-20", 3, emptyList(), clock.now())
        val b = loops.add("user", "  dentist appointment ", "event", "2026-12-21", 3, emptyList(), clock.now())
        assertEquals(a.id, b.id)
        assertEquals(1, loops.open("user").size)
    }

    @Test fun maxOpenPerOwnerLapsesOldestLowImportance() {
        clock.time = at(2026, 12, 15, 10)
        val small = LoopsConfig(maxOpenPerOwner = 2)
        val l = Loops(store, clock, { small }, rnd)
        val first = l.add("user", "low one", "event", "2026-12-20", 1, emptyList(), clock.now())
        clock.advance(1000)
        val second = l.add("user", "high one", "event", "2026-12-21", 5, emptyList(), clock.now())
        clock.advance(1000)
        l.add("user", "third one", "event", "2026-12-22", 3, emptyList(), clock.now())
        val open = l.open("user")
        assertEquals(2, open.size)
        assertTrue(open.none { it.id == first.id })
        assertTrue(open.any { it.id == second.id })
        assertEquals("lapsed", l.get(first.id)?.state)
    }

    @Test fun dueFollowUpPrefersTopicMatchAndRespectsWindow() {
        clock.time = at(2026, 12, 15, 10)
        val a = loops.add("user", "dentist appointment", "event", "2026-12-20 3pm", 3, emptyList(), clock.now())
        val b = loops.add("user", "job interview", "event", "2026-12-20 3pm", 5, emptyList(), clock.now())
        val due = a.dueAt!!
        val afterA = a.followUps.first { it.kind == "after" }.at
        val afterB = b.followUps.first { it.kind == "after" }.at
        val now = maxOf(afterA, afterB)
        val pick = loops.dueFollowUp(now, listOf("dentist"))
        assertNotNull(pick)
        assertEquals(a.id, pick.first.id)
        // outside window
        val late = now + (cfg.windowHours * 3_600_000L).toLong() + 1
        assertNull(loops.dueFollowUp(late, listOf("dentist")))
    }

    @Test fun mutedLoopsAreNeverDue() {
        clock.time = at(2026, 12, 15, 10)
        val l = loops.add("user", "dentist appointment", "event", "2026-12-20 3pm", 3, emptyList(), clock.now())
        loops.update(l.id, "muted", null, null, clock.now())
        val after = l.followUps.first { it.kind == "after" }.at
        assertNull(loops.dueFollowUp(after, listOf("dentist")))
    }

    @Test fun updateMovedRebuildsFollowUps() {
        clock.time = at(2026, 12, 15, 10)
        val l = loops.add("user", "dentist appointment", "event", "2026-12-20 3pm", 4, emptyList(), clock.now())
        val moved = loops.update(l.id, "moved", "2026-12-25 10am", null, clock.now())!!
        assertEquals(at(2026, 12, 25, 10), moved.dueAt)
        assertEquals("2026-12-25 10am", moved.dueText)
        assertTrue(moved.followUps.any { it.kind == "after" && it.at > moved.dueAt!! })
    }

    @Test fun cancelledCloses() {
        clock.time = at(2026, 12, 15, 10)
        val l = loops.add("user", "dentist appointment", "event", "2026-12-20 3pm", 3, emptyList(), clock.now())
        val c = loops.update(l.id, "cancelled", null, "no longer needed", clock.now())!!
        assertEquals("cancelled", c.state)
        assertEquals(clock.now(), c.closedAt)
        assertEquals("no longer needed", c.outcome)
    }

    @Test fun lapseAfterLapseAfterDays() {
        clock.time = at(2026, 12, 15, 10)
        val l = loops.add("user", "dentist appointment", "event", "2026-12-20 3pm", 3, emptyList(), clock.now())
        val due = l.dueAt!!
        val after = l.followUps.first { it.kind == "after" }.at
        val window = (cfg.windowHours * 3_600_000L).toLong()
        val lapseMs = (cfg.lapseAfterDays * 86_400_000L).toLong()
        loops.lapse(due + 3 * 86_400_000L)
        assertEquals("open", loops.get(l.id)?.state)
        val now = maxOf(due + lapseMs, after + window) + 1
        loops.lapse(now)
        assertEquals("lapsed", loops.get(l.id)?.state)
    }

    @Test fun deleteForMessagesDeletesOnlyFullySourced() {
        clock.time = at(2026, 12, 15, 10)
        val a = loops.add("user", "one", "event", "2026-12-20", 3, listOf(1L, 2L), clock.now())
        val b = loops.add("user", "two", "event", "2026-12-21", 3, listOf(1L, 3L), clock.now())
        val c = loops.add("user", "three", "event", "2026-12-22", 3, emptyList(), clock.now())
        loops.deleteForMessages(listOf(1L, 2L))
        assertNull(loops.get(a.id))
        assertNotNull(loops.get(b.id))
        assertNotNull(loops.get(c.id))
    }

    @Test fun lineWordingForUserAndCompanion() {
        clock.time = at(2026, 12, 15, 10)
        val userLoop = loops.add("user", "dentist appointment", "event", "2026-12-20 3pm", 4, emptyList(), clock.now())
        val before = userLoop.followUps.first { it.kind == "before" }
        val after = userLoop.followUps.first { it.kind == "after" }
        val userBefore = loops.line(userLoop, before, clock.now())
        assertTrue(userBefore.contains("Today is their dentist appointment"))
        val userAfter = loops.line(userLoop, after, clock.now())
        assertTrue(userAfter.contains("Their dentist appointment was"))

        val compLoop = loops.add("companion", "dentist appointment", "event", "2026-12-20 3pm", 4, emptyList(), clock.now())
        val compBefore = compLoop.followUps.first { it.kind == "before" }
        val compAfter = compLoop.followUps.first { it.kind == "after" }
        assertTrue(loops.line(compLoop, compBefore, clock.now()).contains("Your dentist appointment is today"))
        assertTrue(loops.line(compLoop, compAfter, clock.now()).contains("You haven't told them how your dentist appointment went"))
    }
}
