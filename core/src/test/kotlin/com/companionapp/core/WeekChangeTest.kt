package com.companionapp.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

/** Round 4, A3.1: siblings, identical titles and move up, all by persistent activity id. */
class WeekChangeTest {
    private val b = repoBehaviour()
    private val content = b.weekContent
    private val all = b.options

    private fun option(questionId: String, id: String): WeekOption =
        content.optionsFor(questionId, all).first { it.id == id }

    private fun starter(id: String): WeekStarter = content.starter(id)!!

    @Test fun addingCafeShiftsWhileStudyingKeepsStudyDetailAndOrderAndSetsNoClockTime() {
        val plan0 = WeekEdit.useStarter(WeekPlan(), starter("week_starter_architecture"), content).plan
        val studyBefore = plan0.activities.single()
        val cafe = WeekEdit.useStarter(plan0, starter("week_starter_cafe"), content)
        val plan = cafe.plan
        assertEquals(2, plan.activities.size)
        assertEquals(studyBefore, plan.activities[0], "all study detail and order stay unchanged")
        val job = plan.activities[1]
        assertEquals("job", job.kind)
        assertEquals("Café work", job.title)
        assertEquals(listOf("week_job_role_cafe_shift", "week_job_takes_opens_cafe"), job.choices.map { it.id })
        assertTrue(job.choices.none { Regex("\\d{1,2}:\\d{2}").containsMatchIn(it.meaning) }, "no automatic start time")
        assertEquals(emptyList(), WeekRoutine.refs(job.id, null, WeekLinks()), "hours live outside the week")
        val moved = WeekEdit.moveUp(plan, job.id)
        assertEquals(listOf(job.id, studyBefore.id), moved.activities.map { it.id })
        assertEquals(plan.activities.toSet(), moved.activities.toSet())
        assertEquals(WeekFacts.lines(CharacterCard(week = plan), content, all).toSet(),
            WeekFacts.lines(CharacterCard(week = moved), content, all).toSet(), "changing the order is not a new job")
        assertEquals("Architecture", WeekEdit.leadSummary(plan).substringBefore(" \u00b7"),
            "the first activity is only the lead for summaries")
    }

    @Test fun addingTheSameCafeTwiceOffersExistingOrSeparateAndNeverSilentlyMerges() {
        val cafe = starter("week_starter_cafe")
        val first = WeekEdit.useStarter(WeekPlan(), cafe, content)
        val second = WeekEdit.useStarter(first.plan, cafe, content)
        assertTrue(second.offerExisting)
        assertEquals(first.activityId, second.activityId)
        assertEquals(first.plan, second.plan)

        val separate = WeekEdit.addStarterSeparate(first.plan, cafe, content)
        assertEquals(2, separate.plan.activities.size, "identical titles are two activities, not one")
        assertEquals(listOf("Café work", "Café work"), separate.plan.activities.map { it.title })
        assertNotEquals(separate.plan.activities[0].id, separate.plan.activities[1].id)
        val instances = separate.plan.activities.flatMap { a -> a.choices.map { it.instanceId } }
        assertEquals(instances.size, instances.distinct().size,
            "the same catalogue choice carries a local instance association in each activity")
        val labelled = WeekEdit.rename(separate.plan, separate.activityId, "Café work", "Evenings")
        assertEquals(listOf("", "Evenings"), labelled.activities.map { it.label }, "an optional distinguishing label")

        val chooseAgain = WeekEdit.choose(first.plan, option("job_role", "week_job_role_cafe_shift"), content)
        assertTrue(chooseAgain.offerExisting, "never silently merge two sets of commitments")
        assertEquals(first.plan, chooseAgain.plan)
        val removed = labelled.copy(activities = labelled.activities.filterNot { it.id == labelled.activities[0].id })
        assertEquals(1, removed.activities.size, "removing one leaves its sibling")
    }
}