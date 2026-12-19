package com.companionapp.core

import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Round 3, D8: loops and storyline loops never ask the same thing twice. */
class LoopsDedupeTest {
    private val clock = FixedClock(0L, ZoneId.of("Asia/Kolkata"))
    private val store = InMemoryStore()
    private val loops = Loops(store, clock, { LoopsConfig() }, Random(7))
    private val day = LocalDate.of(2026, 12, 15)

    private fun at(d: LocalDate = day, h: Int = 10) = clock.at(d, LocalTime.of(h, 0))

    @Test fun aStorylineLoopAndAChatLoopAboutTheSameThingAskOnlyOnce() {
        clock.time = at()
        val story = Storyline(id = "s1", title = "pottery class", nextStepOn = "2026-12-17",
            steps = listOf(StoryStep("2026-12-15", 0, "Joined the waiting list")))
        val chat = loops.add("user", "pottery class", "event", "today", 4, emptyList(), clock.now())
        loops.syncStories(listOf(story))
        assertTrue(loops.all().size >= 2, "both records stay distinct")

        // Put both follow-ups due at the same moment.
        val due = at(LocalDate.of(2026, 12, 17), 18) + 60_000L
        for (l in loops.all()) {
            loops.save(l.copy(followUps = listOf(FollowUp(at = due, kind = "check", id = "f-${l.id}"))))
        }
        val other = loops.add("user", "dentist appointment", "event", "", 3, emptyList(), due)
        loops.save(other.copy(followUps = listOf(FollowUp(at = due, kind = "check", id = "f-other"))))
        clock.time = due
        val first = assertNotNull(loops.dueFollowUp(due, listOf("pottery")), "one follow-up is due")
        loops.markDone(first.first.id, first.second, "in_reply", due, first.first.followUps[first.second])

        // The similar loop is not asked again.
        val second = loops.dueFollowUp(due + 60_000L, listOf("pottery"))
        assertTrue(second == null || second.first.what.contains("dentist"),
            "the duplicate storyline/chat loop is skipped after the first ask: $second")
        // A different loop still asks normally.
        clock.time = due + 2 * 60_000L
        val third = assertNotNull(loops.dueFollowUp(due + 2 * 60_000L, listOf("pottery")), "an unrelated loop still asks")
        assertTrue(third.first.what.contains("dentist"))
    }
}
