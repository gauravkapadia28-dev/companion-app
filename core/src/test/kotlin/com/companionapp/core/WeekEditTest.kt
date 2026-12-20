package com.companionapp.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

/** Round 4, A3.1: choosing, starters, siblings and type changes, all by persistent activity id. */
class WeekEditTest {
    private val b = repoBehaviour()
    private val content = b.weekContent
    private val all = b.options

    private fun option(questionId: String, id: String): WeekOption =
        content.optionsFor(questionId, all).first { it.id == id }

    private fun starter(id: String): WeekStarter = content.starter(id)!!

    @Test fun searchAndBrowseGiveTheSameResultAndArchitectureNeverMakesAnArchitect() {
        val result = WeekSearch.search(content, all, "architecture")
        assertEquals("week_study_subject_architecture", result.first!!.option.id, "Study → Architecture comes first")
        assertEquals("study", result.first!!.option.kind)
        assertTrue(result.hits.any { it.path == "Paid work \u2192 Architect" },
            "the same word offers Paid work → Architect separately: ${result.hits.map { it.path }}")
        val browse = content.optionsFor("study_subject", all).first { it.id == "week_study_subject_architecture" }
        assertEquals(browse.meaning, result.first!!.option.meaning, "search and browse give the same choice")

        val chosen = WeekSearch.choose(WeekPlan(), result.first!!.option, content, all)
        val a = chosen.plan.activities.single()
        assertEquals("study", a.kind)
        assertEquals(1, a.choices.size, "no architect job, hours, studio, enrollment level or feelings inferred")
        assertEquals("week_study_subject_architecture", a.choices.single().id)
        assertEquals("Architecture", a.title)

        val architect = result.hits.first { it.path == "Paid work \u2192 Architect" }
        val job = WeekSearch.choose(WeekPlan(), architect.option, content, all).plan.activities.single()
        assertEquals("job", job.kind)
        assertEquals("Architect", job.title)
        assertEquals(all.getValue("work").byId("work_architect")!!.text, job.choices.single().meaning)

        val school = WeekSearch.search(content, all, "school")
        assertEquals("work_teacher", school.first!!.option.id)
        assertEquals("job", school.first!!.option.kind, "school teacher means paid work")
        assertEquals("Paid work", school.first!!.path.substringBefore(" \u2192"))
    }

    @Test fun theArchitectureStarterCreatesOrAttachesInOneActionAndNeverDuplicates() {
        val arch = starter("week_starter_architecture")
        val created = WeekEdit.useStarter(WeekPlan(), arch, content)
        assertTrue(created.created)
        assertFalse(created.offerExisting)
        val a = created.plan.activities.single()
        assertEquals(listOf("week_study_subject_architecture", "week_study_takes_models_generic"), a.choices.map { it.id })
        assertEquals("Is studying architecture.", a.choices.first().meaning)
        assertTrue(WeekEdit.starterChecked(created.plan, arch), "the row stays checked when returning")
        assertTrue(a.choices.none { c -> "grade" in c.meaning.lowercase() || "anxiety" in c.meaning.lowercase() })

        // Never a duplicate automatically: the same row offers the existing activity instead.
        val again = WeekEdit.useStarter(created.plan, arch, content)
        assertTrue(again.offerExisting)
        assertEquals(created.activityId, again.activityId)
        assertEquals(created.plan, again.plan)

        // Add the detail there: a study with the subject only gets the model task bound to the same activity.
        val subjectOnly = WeekEdit.choose(WeekPlan(), option("study_subject", "week_study_subject_architecture"), content)
        val offered = WeekEdit.useStarter(subjectOnly.plan, arch, content)
        assertTrue(offered.offerExisting)
        val attached = WeekEdit.addStarterTo(subjectOnly.plan, offered.activityId, arch, content)
        val updated = attached.activities.single()
        assertEquals(2, updated.choices.size)
        assertEquals(subjectOnly.activityId, updated.id, "the subject keeps its own instance")
        assertTrue(updated.choices.any { it.id == "week_study_takes_models_generic" && "model" in it.meaning.lowercase() })

        val separate = WeekEdit.addStarterSeparate(subjectOnly.plan, arch, content)
        assertEquals(2, separate.plan.activities.size)
        assertNotEquals(separate.activityId, subjectOnly.activityId)
    }
}