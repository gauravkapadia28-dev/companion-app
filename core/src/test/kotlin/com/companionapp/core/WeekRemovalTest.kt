package com.companionapp.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/** Round 4, A3: removing a card and its hours, the deliberately empty week, and past periods. */
class WeekRemovalTest {
    private val b = repoBehaviour()
    private val content = b.weekContent
    private val all = b.options

    private fun option(questionId: String, id: String): WeekOption =
        content.optionsFor(questionId, all).first { it.id == id }

    private fun starter(id: String): WeekStarter = content.starter(id)!!

    private fun routineFor(activityId: String): Pair<Routine, WeekLinks> {
        val block = RoutineBlock(days = "Sat", start = "08:00", end = "14:00", what = "Café shift", kind = "work", phone = "away")
        val sleep = RoutineBlock(days = "Mon,Tue,Wed,Thu,Fri,Sat,Sun", start = "23:30", end = "07:00", what = "Sleep")
        return Routine(listOf(block, sleep)) to WeekLinks().link(activityId, WeekRoutine.key(block))
    }

    @Test fun removingACardShowsAffectedBlocksAndNeedsAnExplicitChoice() {
        var plan = WeekEdit.useStarter(WeekPlan(), starter("week_starter_architecture"), content).plan
        val cafePlan = WeekEdit.useStarter(plan, starter("week_starter_cafe"), content)
        plan = cafePlan.plan
        val cafeId = cafePlan.activityId
        assertEquals(cafeId, plan.activities[1].id)
        val (routine, links) = routineFor(cafeId)
        val schoolProse = "Architecture and a cafe."
        val before = plan

        val removal = WeekEdit.removalPreview(plan, cafeId, links, routine)
        assertEquals(1, removal.blocks.size)
        assertTrue("Café shift" in removal.blocks.single().label)
        assertTrue(removal.lines.any { "Café shift" in it })
        assertEquals(before, plan, "the preview changes nothing; Cancel changes nothing")
        assertEquals(2, routine.blocks.size, "the routine is untouched until confirmed")

        // Confirmed: take the attached block with the activity.
        val removed = WeekEdit.applyRemoval(removal, links, routine, removeBlocks = true)
        assertEquals(listOf("Sleep"), removed.routine!!.blocks.map { it.what })
        assertTrue(removed.links.links.isEmpty())
        assertTrue(removed.week.activities.none { it.id == cafeId })
        assertEquals(1, removed.week.activities.size, "college stays")

        // Or keep the block detached under an edited neutral label.
        val detached = WeekEdit.applyRemoval(removal, links, routine, removeBlocks = false, neutralLabel = "Busy")
        val kept = detached.routine!!.blocks.first()
        assertEquals("Busy", kept.what)
        assertEquals("", kept.kind)
        assertEquals("Sat", kept.days)
        assertEquals("08:00", kept.start)
        assertEquals("14:00", kept.end)
        assertEquals(2, detached.routine!!.blocks.size)
        assertTrue(detached.links.links.isEmpty())
        // Undo restores the card group exactly.
        assertEquals(before, WeekEdit.undo(before))
        assertEquals(schoolProse, "Architecture and a cafe.")
    }

    @Test fun removingTheFinalItemSavesADeliberatelyEmptyWeekWithNoReplay() {
        val legacy = CharacterCard(name = "Mira", work = "She studied for a while.",
            picks = mapOf("work" to listOf(WeekLegacy.JOB_STUDENT)))
        val withWeek = WeekLegacy.prepareForSave(legacy, content, all)
        assertEquals(1, withWeek.week!!.activities.size)
        val emptied = withWeek.copy(week = withWeek.week!!.copy(activities = emptyList()))
        val saved = WeekLegacy.prepareForSave(emptied, content, all)
        assertNotNull(saved.week, "present with zero activities means deliberately empty")
        assertTrue(saved.week!!.activities.isEmpty())
        assertEquals(emptyList(), saved.picks["work"].orEmpty(), "removed facts are not republished through old picks")
        assertEquals(listOf(WeekLegacy.JOB_STUDENT), saved.week!!.legacy.map { it.id }, "evidence stays internal")
        assertEquals(saved, WeekLegacy.prepareForSave(saved, content, all))
        assertTrue(WeekLegacy.preview(saved, content, all).activities.isEmpty(), "no replay of legacy picks")
        assertTrue(WeekFacts.facts(saved, content, all).isEmpty(), "no implicit unemployment or invented facts")
        assertEquals("She studied for a while.", saved.work, "independent prose is kept")
        val back = CardExport.fromV2(CardExport.toV2(saved))
        assertNotNull(back.week)
        assertTrue(back.week!!.activities.isEmpty())
    }

    @Test fun anOlderJobMovedToPastStopsControllingAvailabilityAndStaysEditable() {
        val plan0 = WeekPlan(activities = listOf(
            WeekActivity("act_1", "job", "Baker", choices = listOf(WeekChoice("act_1_c1", "work_baker", "job_role", "What do they do?", "Baker", "They run the early shift at a neighbourhood bakery."))),
            WeekActivity("act_2", "job", "Nurse", choices = listOf(WeekChoice("act_2_c1", "work_nurse", "job_role", "What do they do?", "Nurse", "They are a nurse on a busy hospital ward."))),
        ))
        val plan = WeekEdit.markPast(plan0, "act_1", "Worked at the bakery until last year")
        assertEquals(listOf("act_2"), WeekFacts.available(plan).map { it.id }, "a past job does not keep controlling availability")
        val facts = WeekFacts.facts(CharacterCard(week = plan), content, all)
        val past = facts.first { it.activityId == "act_1" }
        assertTrue(past.past)
        assertTrue(past.lines.any { "Past: Worked at the bakery until last year" in it })
        assertTrue(past.lines.any { "does not set current availability" in it })
        assertEquals(listOf("work_nurse"), WeekLegacy.exportProjection(plan), "a past job is not republished")
        assertEquals(plan0, WeekEdit.unmarkPast(plan, "act_1"), "the past note can be undone or edited")
    }
}