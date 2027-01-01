package com.companionapp.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/** Round 4, A3: the bundled week content checked as data, then read as a prospective owner. */
class WeekContentTest {
    private val b = repoBehaviour()
    private val content = b.weekContent
    private val all = b.options

    @Test fun theBundledContentIsValidAsData() {
        assertTrue(content.isUsable, "settings/week_content.json loads")
        assertEquals(emptyList(), WeekContentValidator.problems(content, all))
        assertEquals(listOf("study", "job", "independent", "care", "search", "home", "volunteer", "break"),
            content.entrances.map { it.kind })
        assertEquals(8, content.entrances.size, "eight entrance chips")
        assertEquals(8, content.starters.size)
        assertEquals(30, content.sides.size)
        assertTrue(content.entrances.all { it.label.length <= OptionValidator.LABEL_MAX }, "all eight entrance chips are short")
    }

    @Test fun oldJobAndSideCataloguesAreCoveredAndKeepTheirStoredMeanings() {
        val work = all.getValue("work")
        val jobIds = work.options.filter { it.part == "job" }.map { it.id }.toSet()
        assertEquals(54, jobIds.size, "the working-tree catalogue has 46 job ids plus 8 A-D2 split ids")
        assertEquals(jobIds, WeekLegacy.KNOWN_JOB_IDS, "known job ids are exactly the catalogue's job part")
        assertEquals(11, WeekLegacy.MAPPED_JOB_IDS.size)
        assertEquals(8, WeekLegacy.SPLIT_JOB_IDS.size)
        assertTrue(WeekLegacy.MAPPED_JOB_IDS.all { it in jobIds }, "every mapped id is a real job id")
        assertTrue(WeekLegacy.SPLIT_JOB_IDS.all { it in jobIds }, "every split id is a real job id")

        // Every plain occupation is reachable through "What do they do?"; combined picks stay out of paid work,
        // and the split choices live under their own kinds (only the paid-work ones appear as job roles).
        val roleOptions = content.optionsFor("job_role", all).map { it.id }.toSet()
        val plain = jobIds - WeekLegacy.MAPPED_JOB_IDS - WeekLegacy.SPLIT_JOB_IDS
        assertTrue(roleOptions.containsAll(plain), "the other occupations stay reachable through More")
        assertTrue(WeekLegacy.MAPPED_JOB_IDS.none { it in roleOptions },
            "student, caregiver, between jobs and the rest are not offered as paid work")
        assertTrue(listOf("work_job_college_student", "work_job_postgraduate_only", "work_job_care_only",
            "work_job_between_jobs_only", "work_job_volunteer_only").none { it in roleOptions },
            "only paid-work split choices appear under What do they do?")
        assertEquals("School teacher", content.optionsFor("job_role", all).first { it.id == "work_teacher" }.label)
        assertEquals("They teach history to secondary school classes.",
            content.optionsFor("job_role", all).first { it.id == "work_teacher" }.meaning,
            "School teacher means paid work with its stored meaning")

        // Existing ids keep the catalogue's stored statement, never a rewritten one.
        for (def in content.choiceDefs.filter { it.existing }) {
            val item = all.values.firstNotNullOfOrNull { it.byId(def.id) }
            assertNotNull(item, "${def.id} is an existing catalogue id")
            assertEquals(item.text, def.meaning, "${def.id} keeps its stored meaning")
        }

        val sideCat = work.options.filter { it.part == "side" }
        assertEquals(30, sideCat.size)
        assertEquals(sideCat.map { it.id }.toSet(), content.sides.map { it.id }.toSet(), "all 30 sides are mapped")
        for (s in sideCat) assertEquals(s.text, content.sideDef(s.id)!!.meaning, "${s.id} keeps its stored assertion")
        assertTrue("Weekend driving" in content.sideDef("work_side_driving")!!.aka, "legacy side labels remain search aliases")
        assertEquals("Drives weekend shifts for extra pay", content.sideDef("work_side_driving")!!.label)
        assertEquals("Paid work", content.sideDef("work_side_driving")!!.group)
        assertEquals("No extras", content.sideDef(Weeks.SIDE_NONE)!!.group)
        assertEquals(listOf("Paid work", "Skills", "Food and markets", "Events and people", "Other income", "No extras"),
            content.sideGroups().map { it.first })
        assertTrue(content.isGroupCollapsed("Other income"), "Other income starts collapsed")
    }

    @Test fun theEightEntrancesAskTheirQuestionsInOrder() {
        assertEquals(listOf("study_kind", "study_subject", "study_where", "study_takes", "study_feeling"),
            content.questionsFor("study").map { it.id })
        assertEquals(listOf("job_role", "job_where", "job_takes", "job_feeling"), content.questionsFor("job").map { it.id })
        assertEquals(listOf("ind_offer", "ind_where", "ind_busy", "ind_feeling"),
            content.questionsFor("independent").map { it.id })
        assertEquals(listOf("care_who", "care_help", "care_feeling"), content.questionsFor("care").map { it.id })
        assertEquals(listOf("search_aim", "search_how", "search_feeling"), content.questionsFor("search").map { it.id })
        assertEquals(listOf("home_falls", "home_feel"), content.questionsFor("home").map { it.id })
        assertEquals(listOf("vol_where", "vol_do", "vol_feeling"), content.questionsFor("volunteer").map { it.id })
        assertEquals(listOf("break_what", "break_now", "break_feeling"), content.questionsFor("break").map { it.id })
        // Every question is optional and has options to choose from (catalogue-backed ones use the local catalogue).
        for (kind in WeekKinds.ALL) for (q in content.questionsFor(kind)) {
            assertTrue(content.optionsFor(q.id, all).isNotEmpty(), "${q.id} has options")
        }
        // Study never asks employer, seniority, teaching or promotion; those live under paid work only.
        assertFalse(content.questionsFor("study").any { it.id in setOf("job_field", "job_seniority", "job_commute") })
        assertTrue(content.question("job_seniority")!!.optional, "seniority is only an optional paid-work detail")
    }

    @Test fun everyStarterSelectsExactlyItsPicturedFactsAndOpensTheNamedActivity() {
        val byId = content.starters.associateBy { it.id }
        val architecture = byId.getValue("week_starter_architecture")
        assertEquals("study", architecture.kind)
        assertEquals(listOf("week_study_subject_architecture", "week_study_takes_models_generic"), architecture.choices.map { it.id })
        assertEquals("Study · architecture · rebuilds models before reviews", architecture.detail)
        assertEquals("job", byId.getValue("week_starter_cafe").kind)
        assertEquals("independent", byId.getValue("week_starter_wedding_films").kind)
        assertEquals("care", byId.getValue("week_starter_parent_appointments").kind)
        assertEquals("search", byId.getValue("week_starter_interview_practice").kind)
        assertEquals("volunteer", byId.getValue("week_starter_book_exchange").kind)
        assertEquals("home", byId.getValue("week_starter_meal_budget").kind)
        assertEquals("break", byId.getValue("week_starter_language_retirement").kind)
        // No starter quietly adds a feeling, grade, anxiety or timetable choice.
        assertTrue(content.starters.all { s -> s.choices.none { c -> content.choiceDef(c.id)!!.question.endsWith("_feeling") } })
        assertTrue(content.starters.all { it.row.isNotBlank() && it.label.length <= OptionValidator.LABEL_MAX })
    }

    @Test fun missingOrBrokenWeekContentLeavesTheOldFlowInPlace() {
        assertEquals(WeekContent.EMPTY, WeekContent.load { null })
        assertEquals(WeekContent.EMPTY, WeekContent.load { p -> if (p == WeekContent.PATH) "{ not json" else null })
        assertEquals(WeekContent.EMPTY, WeekContent.load { p -> if (p == WeekContent.PATH) """{"entrances":[]}""" else null })
        assertTrue(repoBehaviour().weekContent.isUsable)
    }

    @Test fun weekContentHasNoRawGroupNamesAndCollapsedFlagWorks() {
        val groups = content.sideGroups().map { it.first }
        assertTrue(groups.none { it.contains("collapsed", ignoreCase = true) },
            "raw collapsed flags should not leak into group names: $groups")
        assertTrue(groups.none { it.contains("Exclusive", ignoreCase = true) },
            "old Exclusive group header should be gone: $groups")
        assertTrue(content.sides.none { it.group.contains("collapsed", ignoreCase = true) })
        assertTrue(content.sides.none { it.group.contains("Exclusive", ignoreCase = true) })
        assertTrue(content.isGroupCollapsed("Other income"), "Other income starts collapsed")
        assertFalse(content.isGroupCollapsed("Paid work"), "Paid work stays open")
    }

    @Test fun weekContentZeroTautologicalNonExistingMeanings() {
        val tautological = content.choiceDefs.filter {
            !it.legacy && !it.existing && it.label.trim().equals(it.meaning.trim(), ignoreCase = true)
        }
        assertTrue(tautological.isEmpty(),
            "non-legacy, non-existing choices must not repeat label as meaning: ${tautological.map { it.id }}")
    }

    @Test fun weekContentDisciplineMismatchFlagsCrossDisciplinePick() {
        val subject = content.choiceDef("week_study_subject_architecture")!!
        val activity = WeekActivity(
            id = "act_architecture",
            kind = WeekKinds.STUDY,
            title = "Architecture",
            choices = listOf(WeekChoice(
                instanceId = "act_architecture_c1",
                id = subject.id,
                questionId = subject.question,
                question = content.question(subject.question)?.label.orEmpty(),
                label = subject.label,
                meaning = subject.meaning,
            )),
        )
        val options = content.optionsFor("study_takes", all)
        val nursing = options.first { it.id == "week_study_takes_placements_new" }
        val architecture = options.first { it.id == "week_study_takes_models_generic" }
        assertTrue(content.disciplineMismatch(activity, nursing),
            "clinical placements are flagged on an architecture activity")
        assertFalse(content.disciplineMismatch(activity, architecture),
            "architecture choices fit an architecture activity")
    }
}