package com.companionapp.core

import java.time.LocalDate
import java.time.LocalTime
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Round 1 step 20, part 2: tag picks set values, move the usual hours and say what they did in plain words. */
class TagApplyTest {
    private val zc = FixedClock(0)
    private val start = LocalDate.of(2027, 1, 4) // a Monday
    private fun at(h: Int, m: Int = 0): Long = zc.at(start, LocalTime.of(h, m))

    private fun engine(card: CharacterCard = CharacterCard(name = "Riya", age = "29", city = "Pune", stage = "middle")):
        Pair<CompanionEngine, FixedClock> {
        val store = InMemoryStore()
        val clock = FixedClock(at(6))
        val b = repoBehaviour()
        val settings = UserSettings(slipOneIn = 0.0)
        val client = FakeClient { _, _ -> """{"options":["a"]}""" }
        val e = CompanionEngine(store, Router(client, store, { b }, { settings }, clock), { b }, { settings }, clock, Random(11))
        e.saveCharacter(card)
        return e to clock
    }

    private fun tags(): List<Tag> = repoBehaviour().tags.tags
    private fun tagWith(key: String, value: String): Tag = tags().first { it.sets[key]?.content == value }

    @Test fun aTagPickSaysWhatItSetsInPlainWords() {
        val (e, _) = engine()
        val quick = tagWith("replyPace", "quick")
        val base = e.character()
        val plan = e.planTagPick(base, base.copy(tags = quick.label), listOf(quick.label), emptyList())
        assertEquals("quick", plan.card.replyPace)
        assertTrue(plan.hasImplied)
        assertTrue("Reply pace: Steady \u2192 Quick (set by ${quick.label})" in plan.lines, "lines: ${plan.lines}")
        assertEquals(quick.label, TagText.tagSetting(plan.card, "replyPace", tags()))
        assertTrue(TagText.setsLine(quick).contains("reply pace Quick"), TagText.setsLine(quick))
        // A tag that sets nothing says nothing.
        assertEquals("", TagText.setsLine(Tag("x", "just a tag")))
        // Removing a tag changes nothing and says so.
        val removed = e.planTagPick(base, base.copy(tags = ""), emptyList(), listOf(quick.label))
        assertEquals(base.tags, removed.card.tags)
        assertTrue(!removed.hasImplied)
    }

    @Test fun theEmojiShareReadsAsAPlainShare() {
        assertEquals("never", TagText.shareText(0.0))
        assertEquals("about 1 in 4 messages", TagText.shareText(0.25))
        assertEquals("about 1 in 10 messages", TagText.shareText(0.1))
    }

    @Test fun nightOwlPlansTheRoutineLaterWithoutWritingYet() {
        val (e, _) = engine()
        val life = e.life
        life.records.saveRoutine(Routine(listOf(
            RoutineBlock(days = "Mon,Tue,Wed,Thu,Fri", start = "23:30", end = "07:15", what = "asleep", kind = "sleep", jitterMinutes = 0),
            RoutineBlock(days = "Mon,Tue,Wed,Thu,Fri", start = "07:15", end = "08:15", what = "getting ready", kind = "morning", jitterMinutes = 0),
            RoutineBlock(days = "Mon,Tue,Wed,Thu,Fri", start = "09:30", end = "18:30", what = "at work", kind = "work", jitterMinutes = 0),
        )))
        val before = e.character()
        val plan = e.planTagPick(before, before.copy(tags = "night owl"), listOf("night owl"), emptyList())
        val routine = assertNotNull(plan.routine, "the plan carries the routine the tag moves")
        assertEquals("01:30", routine.blocks.first { it.kind == "sleep" }.start)
        assertEquals("09:15", routine.blocks.first { it.kind == "sleep" }.end)
        assertTrue(plan.lines.any { it.startsWith("Usual hours (Mon,Tue,Wed,Thu,Fri): wakes 7:15 \u2192 9:15") }, "lines: ${plan.lines}")
        // Nothing has been written yet.
        assertEquals("23:30", life.records.routine()!!.blocks.first { it.kind == "sleep" }.start)
        assertEquals(before, e.character())
    }

    @Test fun phoneAwayEveningPutsTheEveningBlocksAway() {
        val (e, _) = engine()
        val life = e.life
        life.records.saveRoutine(Routine(listOf(
            RoutineBlock(days = "Mon,Tue,Wed,Thu,Fri", start = "23:30", end = "07:15", what = "asleep", kind = "sleep", phone = "asleep"),
            RoutineBlock(days = "Mon,Tue,Wed,Thu,Fri", start = "21:00", end = "22:30", what = "reading", kind = "evening", phone = "nearby"),
            RoutineBlock(days = "Mon,Tue,Wed,Thu,Fri", start = "12:00", end = "13:00", what = "lunch", kind = "meal", phone = "nearby"),
        )))
        val before = e.character()
        val plan = e.planTagPick(before, before.copy(tags = "screen-free evenings"), listOf("screen-free evenings"), emptyList())
        val routine = assertNotNull(plan.routine)
        assertEquals("away", routine.blocks.first { it.what == "reading" }.phone)
        assertEquals("nearby", routine.blocks.first { it.what == "lunch" }.phone)
        assertEquals("asleep", routine.blocks.first { it.kind == "sleep" }.phone)
        assertTrue(plan.lines.any { it.contains("phone away in the evenings") }, "lines: ${plan.lines}")
    }

    @Test fun aShiftThatWouldRunIntoWorkIsLeftAlone() {
        val (e, _) = engine()
        val life = e.life
        life.records.saveRoutine(Routine(listOf(
            RoutineBlock(days = "Mon,Tue,Wed,Thu,Fri", start = "23:30", end = "07:15", what = "asleep", kind = "sleep"),
            RoutineBlock(days = "Mon,Tue,Wed,Thu,Fri", start = "08:30", end = "18:30", what = "at work", kind = "work"),
        )))
        val before = e.character()
        val plan = e.planTagPick(before, before.copy(tags = "night owl"), listOf("night owl"), emptyList())
        assertEquals("at work", plan.clash)
        assertNull(plan.routine, "nothing about the hours moves on a clash")
        assertEquals(before.schedule, plan.card.schedule, "the seed stays as it was")
        assertTrue(plan.lines.any { it.contains("left as they are") }, "lines: ${plan.lines}")
    }
}
