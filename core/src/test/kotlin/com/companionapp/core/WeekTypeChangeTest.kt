package com.companionapp.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/** Round 4, A3.1: changing one activity's type shows what stays, what to reassign and linked hours. */
class WeekTypeChangeTest {
    private val b = repoBehaviour()
    private val content = b.weekContent
    private val all = b.options

    private fun option(questionId: String, id: String): WeekOption =
        content.optionsFor(questionId, all).first { it.id == id }

    private fun starter(id: String): WeekStarter = content.starter(id)!!

    @Test fun changeCafeToFreelanceShowsConsequencesAndUndoRestoresTheGroup() {
        var plan = WeekEdit.useStarter(WeekPlan(), starter("week_starter_architecture"), content).plan
        val cafe = WeekEdit.useStarter(plan, starter("week_starter_cafe"), content)
        plan = cafe.plan
        val jobId = cafe.activityId
        plan = WeekEdit.addChoice(plan, jobId, option("job_feeling", "week_job_feeling_regulars"), content)
        plan = WeekEdit.addChoice(plan, jobId, option("job_where", "work_workplace_cafe"), content)
        plan = WeekEdit.addCustom(plan, jobId, "job_takes", "Saturday mornings, the same faces", content)
        plan = WeekEdit.setNarrative(plan, jobId, "Opens up before the rush.")
        val block = RoutineBlock(days = "Sat", start = "08:00", end = "14:00", what = "Café shift", kind = "work", phone = "away")
        val routine = Routine(listOf(block, RoutineBlock(days = "Mon,Tue,Wed,Thu,Fri,Sat,Sun", start = "23:30", end = "07:00", what = "Sleep")))
        val links = WeekLinks().link(jobId, WeekRoutine.key(block))
        val studyBefore = plan.activities[0]
        val before = plan
        val prose = "She works at a café on Saturdays."

        val change = WeekEdit.changeType(plan, jobId, "independent", content, links, routine, prose)
        val changed = change.plan.activities.first { it.id == jobId }
        assertEquals(jobId, changed.id, "the id is kept on confirmed conversion")
        assertEquals("independent", changed.kind)
        assertTrue(change.stays.any { it.questionId == "ind_feeling" }, "the feeling is a compatible fact")
        assertTrue(change.stays.any { it.questionId == "ind_where" }, "the place stays where it is compatible")
        assertTrue(change.reassign.any { it.id == "week_job_role_cafe_shift" })
        assertTrue(change.reassign.any { it.id == "week_job_takes_opens_cafe" })
        assertEquals(1, change.linkedHours.size)
        assertTrue("Café shift" in change.linkedHours.single().label)
        assertNotNull(change.proseNote, "contradictory prose is shown beside the change")
        assertTrue("never rewritten" in change.proseNote!!)
        assertTrue(change.lines.any { it.startsWith("Stays:") })
        assertTrue(change.lines.any { it.startsWith("To reassign:") })
        assertTrue(change.lines.any { it.startsWith("Linked hours:") })
        assertEquals(studyBefore, change.plan.activities[0], "other activities are not touched")
        assertTrue(changed.custom.any { "Saturday mornings" in it.text }, "free text stays unless removed")
        assertEquals("Opens up before the rush.", changed.narrative, "saved narrative stays")
        assertTrue(change.plan.unassigned.any { "Unlocks the café and gets it ready to serve." == it.text },
            "details to reassign wait in Other week details")
        assertEquals(before, WeekEdit.undo(before), "undo restores the whole group")

        val renamed = WeekEdit.rename(change.plan, jobId, "Freelance catering")
        assertEquals(jobId, renamed.activities.first { it.id == jobId }.id, "renaming keeps the activity id")
        val card = CharacterCard(name = "Mira", work = prose, week = renamed)
        assertEquals(prose, WeekLegacy.prepareForSave(card, content, all).work, "prose is never overwritten")
        assertEquals(studyBefore, renamed.activities[0])
    }
}