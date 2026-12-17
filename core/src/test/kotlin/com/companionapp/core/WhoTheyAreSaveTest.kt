package com.companionapp.core

import kotlinx.coroutines.test.runTest
import java.time.LocalDate
import java.time.LocalTime
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/** Round 1 step 20: a Who they are save can carry a whole card and the routine a tag moves, as one change. */
class WhoTheyAreSaveTest {
    private val zc = FixedClock(0)
    private val day = LocalDate.of(2026, 12, 14)
    private fun at(h: Int, m: Int = 0): Long = zc.at(day, LocalTime.of(h, m))

    private fun engine(): Pair<CompanionEngine, FixedClock> {
        val store = InMemoryStore()
        val clock = FixedClock(at(10))
        val b = repoBehaviour()
        val settings = UserSettings(slipOneIn = 0.0, pacing = false, outreach = false, web = false)
        val client = FakeClient { _, _ -> """{"effects":[]}""" }
        val e = CompanionEngine(store, Router(client, store, { b }, { settings }, clock), { b }, { settings }, clock, Random(5))
        e.saveCharacter(CharacterCard(name = "Riya", userName = "Arjun", city = "Pune", work = "designer", stage = "middle"))
        return e to clock
    }

    private fun weekdayRoutine() = Routine(listOf(
        RoutineBlock(days = "Mon,Tue,Wed,Thu,Fri", start = "23:30", end = "07:15", what = "asleep", kind = "sleep"),
        RoutineBlock(days = "Mon,Tue,Wed,Thu,Fri", start = "09:30", end = "18:30", what = "at work", kind = "work"),
    ))

    @Test fun aDraftWithTheWholeCardAndRoutineAppliesAndUndoesBoth() = runTest {
        val (e, _) = engine()
        val life = e.life
        life.records.saveRoutine(weekdayRoutine())
        val routineBefore = life.records.routine()
        val before = e.character()
        val after = before.copy(tags = "night owl", replyPace = "quick")
        val moved = Routine(routineBefore!!.blocks.map {
            if (it.kind == "sleep") it.copy(start = "01:30", end = "09:15") else it
        })
        val draft = assertNotNull(e.evolution.draftFromEdits(
            mapOf("tags" to after.tags), "Edited in Who they are", cardAfter = after, routineAfter = moved,
            extraLines = listOf("Reply pace: steady \u2192 quick (set by Night owl)"),
        ))
        assertTrue(draft.effects.isEmpty())

        val change = assertNotNull(e.evolution.applyDraft(draft.id))
        assertEquals("quick", e.character().replyPace, "a value outside the editable list still lands")
        assertEquals("night owl", e.character().tags)
        assertEquals("01:30", life.records.routine()!!.blocks.first { it.kind == "sleep" }.start)
        assertTrue(change.lines.any { it.contains("Reply pace") }, "the tag's line is kept in History: ${change.lines}")

        assertTrue(e.evolution.undo(change.id), "Undo from History reverses the save")
        assertEquals(before, e.character(), "the whole card is back")
        assertEquals(routineBefore, life.records.routine(), "including the routine change")
    }

    @Test fun saveCardAndRoutineRecordsOneEntryAndUndoesBoth() {
        val (e, _) = engine()
        val life = e.life
        life.records.saveRoutine(weekdayRoutine())
        val routineBefore = life.records.routine()
        val before = e.character()
        val after = before.copy(tags = "night owl", replyPace = "quick")
        val moved = Routine(routineBefore!!.blocks.map {
            if (it.kind == "sleep") it.copy(start = "01:30", end = "09:15") else it
        })
        val change = assertNotNull(e.evolution.saveCardAndRoutine(after, moved, "Usual hours moved two hours later"))
        assertEquals("quick", e.character().replyPace)
        assertEquals(listOf(change.id), e.evolution.history().map { it.id }, "one History entry")
        assertEquals("01:30", life.records.routine()!!.blocks.first { it.kind == "sleep" }.start)
        assertTrue(e.evolution.undo(change.id))
        assertEquals(before, e.character())
        assertEquals(routineBefore, life.records.routine())
    }

    @Test fun fillTheRestAppliesOnlyTheNamedField() {
        val c = CharacterCard(name = "Riya", interests = "")
        val filled = SuggestFields.apply(c, "interests", "bouldering")
        assertEquals("bouldering", filled.interests)
        assertEquals("Riya", filled.name)
        assertEquals(c, SuggestFields.apply(c, "notAField", "x"), "an unknown field changes nothing")
        assertTrue("interests" !in SuggestFields.empty(filled))
    }
}
