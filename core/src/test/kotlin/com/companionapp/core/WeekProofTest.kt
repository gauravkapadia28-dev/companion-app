package com.companionapp.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Round 4, A3 proof fixtures: classification, retired, prose, unsupported ids, age, starters and edits. */
class WeekProofTest {
    private val b = repoBehaviour()
    private val content = b.weekContent
    private val all = b.options

    private fun option(questionId: String, id: String): WeekOption =
        content.optionsFor(questionId, all).first { it.id == id }

    private fun starter(id: String): WeekStarter = content.starter(id)!!

    @Test fun everyOldJobIdClassifiesByTheMappingAndCataloguePartNotByPrefix() {
        val work = all.getValue("work")
        for (id in listOf("work_teacher", "work_baker", "work_architect", "work_job_software_dev")) {
            val a = WeekLegacy.project(listOf(id), content, all).activities.single()
            assertEquals("job", a.kind, id)
            assertEquals(work.byId(id)!!.label, a.title, id)
            assertEquals(id, a.choices.single().id)
            assertEquals(work.byId(id)!!.text, a.choices.single().meaning)
        }
        assertEquals(listOf("study"), WeekLegacy.project(listOf(WeekLegacy.JOB_STUDENT), content, all).activities.map { it.kind })
        val volunteer = WeekLegacy.project(listOf(WeekLegacy.JOB_VOLUNTEER), content, all)
        assertEquals(listOf("volunteer", "job"), volunteer.activities.map { it.kind },
            "the old volunteer pick also asserts work; a new volunteer selection stands alone")
        val graduate = WeekLegacy.project(listOf(WeekLegacy.JOB_GRADUATE_STUDENT), content, all)
        assertEquals(listOf("study"), graduate.activities.map { it.kind },
            "a new postgraduate selection makes no teaching job claim")
        assertTrue(graduate.activities[0].choices.any { it.id == "work_job_postgraduate_only" })
        assertTrue(graduate.unassigned.any { "teach" in it.text.lowercase() },
            "old postgraduate teaching stays a separately removable legacy detail")
        val fresh = WeekEdit.choose(WeekPlan(), option("study_kind", "week_study_kind_postgraduate"), content)
        assertEquals(1, fresh.plan.activities.size)
        assertTrue(fresh.plan.activities.single().choices.none { "teach" in it.meaning.lowercase() },
            "a new postgraduate selection makes no teaching claim")
        val weekend = WeekLegacy.project(listOf(WeekLegacy.JOB_WEEKEND_TUTOR), content, all)
        assertEquals(2, weekend.activities.size, "old timing is preserved where stated")
        assertTrue(weekend.activities.any { it.choices.any { c -> "weekend" in c.meaning.lowercase() } })
    }

    @Test fun retiredPlusStudyingIsAnOrdinaryCombinationAndRetiredIsNotCurrentEmployment() {
        val p = WeekLegacy.project(listOf(WeekLegacy.SENIORITY_RETIRED, WeekLegacy.JOB_STUDENT), content, all)
        assertEquals(listOf("break", "study"), p.activities.map { it.kind })
        val retired = p.activities.first()
        assertEquals("Retired", retired.title)
        assertEquals("Has retired from a previous line of work.", retired.choices.single().meaning)
        assertTrue(p.activities.none { a -> a.kind == "job" && a.choices.any { "retire" in it.id } })
        assertEquals(1, WeekLegacy.project(listOf(WeekLegacy.SENIORITY_RETIRED), content, all).activities.size)
    }

    @Test fun proseAloneNeverAssertsARoleAndNoAnswerStaysLegacy() {
        val prose = CharacterCard(name = "Mira", work = "I teach at a college")
        assertTrue(WeekLegacy.preview(prose, content, all).isEmpty, "never assert a role from a keyword")
        assertEquals(prose, WeekLegacy.prepareForSave(prose, content, all), "no picks, no typed week: saving changes nothing")
        assertTrue(WeekFacts.facts(prose, content, all).isEmpty())
        val empty = CharacterCard(name = "Mira")
        assertEquals(empty, WeekLegacy.prepareForSave(empty, content, all))
        assertNull(WeekLegacy.prepareForSave(empty, content, all).week, "an unanswered week stays legacy, not deliberately empty")
    }

    @Test fun unsupportedIdsAreKeptInUnassignedAndArchivedButNeverBecomeFacts() {
        val unknown = "work_from_a_future_catalogue_427"
        val card = CharacterCard(name = "Mira", picks = mapOf("work" to listOf(unknown)))
        val preview = WeekLegacy.project(listOf(unknown), content, all)
        assertEquals(unknown, preview.unassigned.single().source)
        val saved = WeekLegacy.prepareForSave(card, content, all)
        assertTrue(saved.week!!.isNotEmpty, "present with details means the save is real")
        assertEquals(listOf(unknown), saved.week!!.legacy.map { it.id })
        assertEquals(unknown, saved.week!!.unassigned.single().source, "an imported choice never disappears")
        assertFalse(WeekFacts.lines(saved, content, all).any { unknown in it })
        val plan = WeekPlan(activities = listOf(WeekActivity("act_1", "job", "Something new",
            choices = listOf(WeekChoice("act_1_c1", "week_future_role", "job_role", "What do they do?", "Pastry lead", "Runs the pastry section.")))))
        val synced = WeekLegacy.syncMeanings(plan, content, all).activities.single().choices.single()
        assertEquals("Pastry lead", synced.label)
        assertEquals("Runs the pastry section.", synced.meaning, "selected text stays when a future bundle lacks the id")
    }

    @Test fun a48YearOldStudentIsNeverBlockedOrTreatedDifferently() {
        val result = WeekEdit.choose(WeekPlan(), option("study_subject", "week_study_subject_architecture"), content)
        assertFalse(result.offerExisting)
        assertEquals("study", result.plan.activities.single().kind)
        val hit = WeekSearch.search(content, all, "college").hits.first()
        assertEquals("work_job_college_student", hit.option.id, "the distinct college-student choice leads")
        val chosen = WeekSearch.choose(WeekPlan(), hit.option, content, all)
        assertTrue(chosen.plan.activities.single().choices.any { it.id == "work_job_college_student" },
            "no age rule gates college study at 48")
    }
}