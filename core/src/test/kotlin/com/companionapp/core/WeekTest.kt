package com.companionapp.core

import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Round 4, A3: their week made of activities, the legacy projection and the proof fixtures in the brief. */
class WeekTest {
    private val b = repoBehaviour()
    private val content = b.weekContent
    private val all = b.options

    private fun engine(store: InMemoryStore = InMemoryStore()): CompanionEngine {
        val clock = FixedClock(0)
        val s = UserSettings()
        return CompanionEngine(store, Router(FakeClient { _, _ -> "" }, store, { b }, { s }, clock), { b }, { s }, clock, Random(1))
    }

    private fun option(questionId: String, id: String): WeekOption =
        content.optionsFor(questionId, all).first { it.id == id }

    private fun saveAndReload(card: CharacterCard): Pair<CompanionEngine, CharacterCard> {
        val store = InMemoryStore()
        val e1 = engine(store)
        val prepared = WeekLegacy.prepareForSave(card, content, all)
        assertTrue(e1.saveCharacter(prepared))
        val e2 = engine(store)
        return e2 to e2.character()
    }

    @Test fun persistAndReimportOneStudyAndTwoJobsEachWithADifferentFeeling() {
        val study = WeekEdit.choose(WeekPlan(), option("study_subject", "week_study_subject_architecture"), content)
        var plan = WeekEdit.addChoice(study.plan, study.activityId, option("study_feeling", "week_study_feeling_loves_studio"), content)
        val job1 = WeekEdit.choose(plan, option("job_role", "work_baker"), content)
        plan = WeekEdit.addChoice(job1.plan, job1.activityId, option("job_feeling", "week_job_feeling_leaving"), content)
        val job2 = WeekEdit.choose(plan, option("job_role", "week_job_role_cafe_shift"), content)
        plan = WeekEdit.addChoice(job2.plan, job2.activityId, option("job_feeling", "week_job_feeling_regulars"), content)
        assertEquals(3, plan.activities.size)

        val (_, reloaded) = saveAndReload(CharacterCard(name = "Mira", work = "Study, a bakery and a cafe.", week = plan))
        assertNotNull(reloaded.week, "the typed week is saved")
        assertEquals(3, reloaded.week!!.activities.size)
        val feelings = reloaded.week!!.activities.map { a -> a.choices.single { it.questionId.endsWith("_feeling") }.id }
        assertEquals(listOf("week_study_feeling_loves_studio", "week_job_feeling_leaving", "week_job_feeling_regulars"), feelings)
        assertEquals("Study, a bakery and a cafe.", reloaded.work, "prose is kept as the owner wrote it")
        assertEquals(listOf("work_baker"), reloaded.picks["work"].orEmpty(),
            "the old work picks hold only the accurate projection of the typed week")

        val withArchive = reloaded.copy(week = reloaded.week!!.copy(legacy = listOf(WeekLegacyPick("work_job_volunteer", "old"))))
        val back = CardExport.fromV2(CardExport.toV2(withArchive))
        assertEquals(reloaded.week!!.activities, back.week!!.activities, "imported choices never disappear")
        assertTrue(back.week!!.legacy.isEmpty(), "the archive is stripped from a portable export")
        assertFalse("work_job_volunteer" in back.picks["work"].orEmpty(), "removed facts are not republished through old picks")
        assertEquals(reloaded.week!!.activities, WeekLegacy.prepareForSave(back, content, all).week!!.activities)
    }

    @Test fun theWorkedMigrationKeepsAmbiguousDetailsUnassignedAndIsStableAcrossSaves() {
        val work = all.getValue("work")
        val workplace = work.byId("work_workplace_college")!!
        val feeling = work.options.first { it.part == "feeling" && it.id == "work_feel_leaving" }
        val picks = listOf(WeekLegacy.JOB_STUDENT_WEEKENDS, WeekLegacy.JOB_COLLEGE_TUTOR, workplace.id, feeling.id)
        val preview = WeekLegacy.project(picks, content, all)
        assertEquals(4, preview.activities.size, "two studies and two jobs from two combined picks")
        assertEquals(listOf("study", "job", "study", "job"), preview.activities.map { it.kind })
        assertTrue(preview.activities.none { a -> a.choices.any { it.id == feeling.id } },
            "career feelings are never attached to the first role")
        assertTrue(preview.activities.none { a -> a.choices.any { it.id == workplace.id } },
            "a city college workplace has two owners, so it is not attached to either")
        assertTrue(preview.unassigned.any { workplace.text in it.text }, "leaves Other week details for Assign or Remove")
        assertTrue(preview.unassigned.any { feeling.text in it.text })
        assertEquals(preview, WeekLegacy.project(picks, content, all), "repeatable preview keys on recomposition")

        val card = CharacterCard(name = "Mira", picks = mapOf("work" to picks))
        assertNull(card.week, "reading old data writes nothing on launch")
        val saved = WeekLegacy.prepareForSave(card, content, all)
        assertNotNull(saved.week)
        assertEquals(listOf("act_1", "act_2", "act_3", "act_4"), saved.week!!.activities.map { it.id })
        assertEquals(picks, saved.week!!.legacy.map { it.id }, "original ids are archived as evidence")
        // Round 4, A-D2: the combined picks are never republished; their split projections are (the college
        // study keeps the accurate legacy college projection plus the new weekend-work and tutoring ids).
        assertEquals(listOf("work_job_weekend_work", WeekLegacy.JOB_STUDENT, "work_job_tutor_only"),
            saved.picks["work"].orEmpty())
        assertTrue(saved.picks["work"].orEmpty().none { it in setOf(WeekLegacy.JOB_STUDENT_WEEKENDS, WeekLegacy.JOB_COLLEGE_TUTOR) })
        val second = WeekLegacy.prepareForSave(saved, content, all)
        assertEquals(saved, second, "a second save without changes yields the same facts and the same ids")
        assertEquals(saved.week!!.activities, WeekLegacy.preview(second, content, all).activities,
            "once typed data exists the old projection is ignored")
        assertTrue(WeekFacts.lines(second, content, all).none { workplace.text in it },
            "the archive and unassigned details are excluded from derived facts")
    }
}