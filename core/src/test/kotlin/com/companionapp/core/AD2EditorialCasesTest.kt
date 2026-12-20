package com.companionapp.core

import java.io.File
import java.time.LocalDate
import java.time.LocalTime
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/**
 * Round 4, A-D2: the editorial cases, old search aliases, 0/150-pick controls and the zero-provider
 * guarantee for the week editor's local catalogue, search and selection.
 */
class AD2EditorialCasesTest {
    private val b = repoBehaviour()
    private val options = b.options
    private val content = b.weekContent
    private val dir = listOf(File("../docs/round-4/repairs/editorial"), File("docs/round-4/repairs/editorial")).first { it.exists() }

    private fun tsv(name: String): List<Map<String, String>> {
        val lines = File(dir, name).readLines(Charsets.UTF_8).filter { it.isNotBlank() }
        val head = lines.first().split('\t')
        return lines.drop(1).map { line -> head.zip(line.split('\t')).toMap() }
    }

    private val cases by lazy { tsv("cases.tsv") }
    private val weekRows by lazy { tsv("week.tsv") }
    private val catalogueRows by lazy { tsv("catalogue.tsv") }

    private fun option(questionId: String, id: String): WeekOption =
        content.optionsFor(questionId, options).first { it.id == id }

    private fun starter(id: String): WeekStarter = content.starter(id)!!

    private val splitOldJobs = setOf(
        WeekLegacy.JOB_STUDENT, WeekLegacy.JOB_STUDENT_WEEKENDS, WeekLegacy.JOB_COLLEGE_TUTOR,
        WeekLegacy.JOB_GRADUATE_STUDENT, WeekLegacy.JOB_WEEKEND_TUTOR, WeekLegacy.JOB_CAREGIVER,
        WeekLegacy.JOB_BETWEEN_JOBS, WeekLegacy.JOB_VOLUNTEER,
    )

    @Test fun weekContentAppliesReviewedSideLabelsQualifiersAndSplitChoices() {
        val sideRows = weekRows.filter { it["row_type"] == "old_side" && it["action"] in listOf("SHOW_FULL", "LABEL") }
        assertEquals(16, sideRows.size)
        for (r in sideRows) {
            val id = r.getValue("stable_id")
            val def = content.sideDef(id) ?: error("missing side $id")
            val m = Regex("Label:\\s*(.+?);\\s*Assertion:\\s*(.+)$").find(r.getValue("proposed_display").trim()) ?: error(r.getValue("proposed_display"))
            assertEquals(m.groupValues[1].trim(), def.label, "$id reviewed side label")
            assertEquals(m.groupValues[2].trim(), def.meaning, "$id stored assertion unchanged")
            assertTrue(def.qualify, "$id shows its stored assertion before selection")
            val catalogueOld = catalogueRows.firstOrNull { it["stable_id"] == id }
            if (catalogueOld != null && catalogueOld["original_label"] != def.label)
                assertTrue(def.aka.any { it.equals(catalogueOld["original_label"], true) }, "$id keeps the old label as a search alias")
        }
        val splitChoices = mapOf(
            "week_study_takes_models" to ("week_study_takes_models_generic" to "Rebuilds models before reviews."),
            "week_study_takes_placements" to ("week_study_takes_placements_new" to "Completes clinical placements."),
            "week_study_takes_reading" to ("week_study_takes_reading_new" to "Does the seminar reading."),
            "week_ind_busy_deliveries" to ("week_ind_busy_deliveries_new" to "Makes deliveries."),
            "week_care_help_school_runs" to ("week_care_help_school_runs_new" to "Does the school run."),
            "week_search_aim_returning" to ("week_search_aim_looking_after_break" to "Is looking for work after a break."),
            "week_home_falls_repairs" to ("week_home_falls_repairs_new" to "Handles the repairs."),
            "week_home_falls_school_runs" to ("week_home_falls_school_runs_new" to "Does the school run."),
        )
        for ((oldId, pair) in splitChoices) {
            val (newId, meaning) = pair
            val old = content.choiceDef(oldId) ?: error("missing old choice $oldId")
            assertTrue(old.legacy, "$oldId is legacy-only")
            val fresh = content.choiceDef(newId) ?: error("missing new choice $newId")
            assertFalse(fresh.legacy, "$newId is the visible choice")
            assertEquals(meaning, fresh.meaning, "$newId meaning")
            val offered = content.optionsFor(fresh.question, options).map { it.id }
            assertTrue(newId in offered, "$newId is offered")
            assertFalse(oldId in offered, "$oldId is never offered afresh")
        }
        val betweenOld = content.choiceDef("work_job_between_jobs")!!
        assertTrue(betweenOld.legacy)
        val betweenNew = content.choiceDef("work_job_between_jobs_only")!!
        assertEquals("They're between jobs.", betweenNew.meaning)
        assertTrue("work_job_between_jobs_only" in content.optionsFor("break_what", options).map { it.id })
        assertFalse("work_job_between_jobs" in content.optionsFor("break_what", options).map { it.id })
        assertEquals(listOf("week_study_subject_architecture", "week_study_takes_models_generic"),
            starter("week_starter_architecture").choices.map { it.id })
        assertEquals(listOf("week_search_aim_looking_after_break", "week_search_how_interviews"),
            starter("week_starter_interview_practice").choices.map { it.id })
    }

    @Test fun editorialCasesForOldJobsAndSidesMatchTheirSavedMeanings() {
        for (row in cases.filter { it.getValue("case_id").startsWith("week:old_job:") }) {
            val id = row.getValue("case_id").removePrefix("week:old_job:")
            val input = row.getValue("input")
            val project = WeekLegacy.project(listOf(id), content, options)
            if (id in splitOldJobs) {
                val allMeanings = project.activities.flatMap { a -> a.choices.map { it.meaning } }
                val unassigned = project.unassigned.joinToString(" ") { it.text }
                when (id) {
                    WeekLegacy.JOB_STUDENT -> {
                        assertEquals(listOf("study"), project.activities.map { it.kind })
                        assertTrue("They're still studying." in allMeanings, "old student stays still studying")
                        assertFalse(allMeanings.any { "college" in it.lowercase() }, "still studying never silently becomes college")
                    }
                    WeekLegacy.JOB_STUDENT_WEEKENDS -> {
                        assertTrue("They study during the week." in allMeanings)
                        assertTrue("They work weekends." in allMeanings)
                        assertTrue("They study during the week and work weekends." in unassigned, "legacy combined assertion preserved")
                        val jobMeanings = project.activities.first { it.kind == "job" }.choices.map { it.meaning }
                        assertFalse(jobMeanings.any { "study" in it.lowercase() }, "study is never duplicated in the job")
                    }
                    WeekLegacy.JOB_COLLEGE_TUTOR -> {
                        assertTrue("They tutor schoolkids." in allMeanings)
                        val jobMeanings = project.activities.first { it.kind == "job" }.choices.map { it.meaning }
                        assertFalse(jobMeanings.any { "college" in it.lowercase() }, "college phrase never attached to tutoring")
                        assertTrue("They tutor schoolkids alongside their own college course." in unassigned)
                    }
                    WeekLegacy.JOB_GRADUATE_STUDENT -> {
                        assertEquals(listOf("study"), project.activities.map { it.kind })
                        assertTrue("They're doing postgraduate study." in allMeanings)
                        assertFalse(allMeanings.any { "teach" in it.lowercase() }, "new postgraduate selection claims no teaching")
                        assertTrue("teach" in unassigned.lowercase(), "legacy teaching detail is separately removable")
                    }
                    WeekLegacy.JOB_WEEKEND_TUTOR -> {
                        assertTrue("They tutor on weekends." in allMeanings)
                        val jobMeanings = project.activities.first { it.kind == "job" }.choices.map { it.meaning }
                        assertFalse(jobMeanings.any { "study" in it.lowercase() }, "weekday study is not duplicated in tutoring")
                    }
                    WeekLegacy.JOB_CAREGIVER -> {
                        assertTrue("They have a regular caring responsibility." in allMeanings)
                        assertTrue("They look after a parent or relative at home." in unassigned)
                    }
                    WeekLegacy.JOB_BETWEEN_JOBS -> {
                        assertTrue("They're between jobs." in allMeanings)
                        assertFalse(WeekFacts.lines(CharacterCard(picks = mapOf("work" to listOf(id))), content, options)
                            .any { "figuring out" in it }, "no active-search claim reaches facts")
                    }
                    WeekLegacy.JOB_VOLUNTEER -> {
                        assertTrue("They volunteer regularly." in allMeanings)
                        assertTrue("Works the rest of the week." in allMeanings, "old work assertion stays separate")
                    }
                }
            } else {
                val meanings = project.activities.flatMap { a -> a.choices.map { it.meaning } }
                assertTrue(input in meanings, "$id keeps its stored meaning: $meanings")
            }
        }
        for (row in cases.filter { it.getValue("case_id").startsWith("week:old_side:") }) {
            val id = row.getValue("case_id").removePrefix("week:old_side:")
            val def = content.sideDef(id) ?: error("missing side $id")
            val visible = row.getValue("expected_visible_text")
            if (id == Weeks.SIDE_NONE) {
                // Unresolved editorial case: exact new side ID/legacy handling needs owner review; left intact.
                assertEquals("Work is work; nothing on the side.", def.meaning)
            } else if (visible.startsWith("Label:")) {
                val m = Regex("Label:\\s*(.+?);\\s*Assertion:\\s*(.+)$").find(visible)!!
                assertEquals(m.groupValues[1].trim(), def.label, "$id label")
                assertEquals(m.groupValues[2].trim(), def.meaning, "$id meaning")
            } else {
                val plain = visible.removePrefix("REVIEW: ").trim()
                assertEquals(plain, def.meaning, "$id wording preserved")
            }
        }
    }

    @Test fun editorialCasesForWeekChoicesLegacyAndControls() {
        val splitChoices = mapOf(
            "week_study_takes_models" to "week_study_takes_models_generic",
            "week_study_takes_placements" to "week_study_takes_placements_new",
            "week_study_takes_reading" to "week_study_takes_reading_new",
            "week_ind_busy_deliveries" to "week_ind_busy_deliveries_new",
            "week_care_help_school_runs" to "week_care_help_school_runs_new",
            "week_search_aim_returning" to "week_search_aim_looking_after_break",
            "week_home_falls_repairs" to "week_home_falls_repairs_new",
            "week_home_falls_school_runs" to "week_home_falls_school_runs_new",
        )
        for (row in cases.filter { it.getValue("case_id").startsWith("week:week_choice:") }) {
            val id = row.getValue("case_id").removePrefix("week:week_choice:")
            val visible = row.getValue("expected_visible_text")
            val input = row.getValue("input")
            if (id in splitChoices) {
                val newId = splitChoices.getValue(id)
                val fresh = content.choiceDef(newId) ?: error("missing $newId")
                assertEquals(visible, fresh.meaning, "$newId saves the reviewed wording")
                assertTrue(content.choiceDef(id)?.legacy == true, "$id is legacy-only")
            } else if (id == "work_job_between_jobs") {
                assertEquals("They're between jobs.", content.choiceDef("work_job_between_jobs_only")!!.meaning)
                assertTrue(content.choiceDef(id)!!.legacy)
            } else if (visible.startsWith("REVIEW:")) {
                val parts = input.split(" / ")
                val stored = if (parts.size > 1) parts[1] else parts[0]
                assertEquals(stored, content.choiceDef(id)?.meaning, "$id REVIEW wording unchanged")
            } else {
                assertEquals(input, content.choiceDef(id)?.meaning, "$id keeps its stored meaning")
            }
        }
        for (row in cases.filter { it.getValue("case_id").startsWith("catalogue:legacy:") }) {
            val id = row.getValue("case_id").removePrefix("catalogue:legacy:")
            val parts = row.getValue("input").split(" / ", limit = 2)
            val item = OptionRules.find(id, options) ?: error("missing legacy $id")
            assertTrue(item.legacy, "$id legacy")
            assertEquals(parts[0].trim(), item.label, "$id label")
            assertEquals(parts[1].trim(), item.text, "$id assertion")
        }
        for (row in cases.filter { it.getValue("case_id").startsWith("catalogue:legacy-combined:") }) {
            val id = row.getValue("case_id").removePrefix("catalogue:legacy-combined:")
            val parts = row.getValue("input").split(" / ", limit = 2)
            val item = OptionRules.find(id, options) ?: error("missing $id")
            assertEquals(parts[0].trim(), item.label, "$id label unchanged")
            assertEquals(parts[1].trim(), item.text, "$id assertion unchanged")
        }
        for (row in cases.filter { it.getValue("case_id").startsWith("catalogue:control:") }) {
            val id = row.getValue("case_id").removePrefix("catalogue:control:")
            val parts = row.getValue("input").split(" / ", limit = 2)
            val item = OptionRules.find(id, options) ?: error("missing $id")
            assertEquals(parts[0].trim(), item.label, "$id control label")
            assertEquals(parts[1].trim(), item.text, "$id control assertion")
        }
        // Planning gap: the existing looking-for-work id reaches search with its original meaning.
        val looking = cases.first { it.getValue("case_id") == "week:planning_gap:work_job_looking_for_work" }
        val hits = WeekSearch.search(content, options, "job hunting").hits
        assertTrue(hits.any { it.option.id == WeekLegacy.JOB_LOOKING_FOR_WORK && it.option.meaning == looking.getValue("input") },
            "looking for work is reachable: ${hits.map { it.option.id }}")
        // Mechanic remains a REVIEW planning gap with its original assertion preserved.
        assertEquals("They fix cars at a roadside garage.", options.getValue("work").byId("work_job_mechanic")!!.text)
        // Persona job seeker uses the corrected after-break aim label.
        assertEquals("looking for work after a break", content.choiceDef("week_search_aim_looking_after_break")!!.label)
    }

    @Test fun oldSearchAliasesAndWeekSearchPathsStayAvailable() {
        // Old labels of relabelled catalogue options remain search aliases in the profile picker.
        val relabelled = catalogueRows.filter { it["action"] in listOf("LABEL", "SHOW_FULL") && it.getValue("proposed_label").trim() != it.getValue("original_label").trim() }
        for (r in relabelled) {
            val id = r.getValue("stable_id")
            val file = options.values.firstOrNull { f -> f.byId(id) != null } ?: error("missing $id")
            val item = file.byId(id)!!
            val old = r.getValue("original_label").trim()
            assertTrue(item.aka.any { it.equals(old, ignoreCase = true) }, "$id keeps old label '$old' as a search alias")
            val picks = if (item.whenRule.needsAny.isEmpty()) emptyMap() else mapOf(file.field to item.whenRule.needsAny)
            val hits = OptionSearch.results(file, picks, null, "close friend", old)
            assertTrue(hits.any { it.option.id == id }, "searching '$old' still finds $id")
        }
        val work = options.getValue("work")
        val legacyOld = OptionSearch.results(work, emptyMap(), null, "close friend", "Still studying")
        assertTrue(legacyOld.none { it.option.id == "work_job_student" }, "legacy combined wordings stay hidden until selected")
        assertTrue(OptionSearch.results(work, mapOf("work" to listOf("work_job_student")), null, "close friend", "Still studying")
            .any { it.option.id == "work_job_student" }, "a selected legacy pick stays visible")

        val search = { q: String -> WeekSearch.search(content, options, q).hits }
        val ids = { q: String -> search(q).map { it.option.id } }
        assertEquals("work_job_college_student", ids("college").first(), "college leads the new distinct choice")
        assertTrue("work_job_student" !in ids("college"), "the old combined id is never offered as a new result")
        assertEquals("week_job_where_home", ids("WFH").first(), "WFH leads Works from home")
        assertTrue("week_study_where_online" in ids("WFH"), "studying online has its own WFH alias path")
        assertEquals("week_job_where_home", search("home").first().option.id, "home leads Works from home before online study")
        assertTrue("week_study_where_online" in ids("home"))
        assertTrue(WeekSearch.search(content, options, "home").entrances.any { it.kind == "home" })
        assertEquals("work_side_used_books", ids("books").first())
        assertTrue("week_vol_where_library" in ids("books"), "library volunteering is linked by the books query")
        // "bookkeeping" itself is reachable directly; "books" never reaches it as an exact/prefix alias.
        val bookkeeping = search("bookkeeping").firstOrNull { it.option.id == "work_side_partner_books" }
        assertNotNull(bookkeeping, "bookkeeping reaches partner books")
        assertTrue(bookkeeping.rank <= 4, "bookkeeping is an alias match, got rank ${bookkeeping.rank}")
        val booksPartner = search("books").firstOrNull { it.option.id == "work_side_partner_books" }
        assertTrue(booksPartner == null || booksPartner.rank >= 3,
            "books only reaches partner books through its 'keeps the books' alias, never as an exact bookkeeping prefix")
        assertTrue(WeekSearch.normalise("Books") != WeekSearch.normalise("Bookkeeping"))
        assertEquals("work_job_tutor_only", ids("tutor").first { it.startsWith("work_job_tutor") })
        assertTrue("work_side_tuition" in ids("tutor"))
        assertEquals("work_nurse", ids("nurse").first())
        assertTrue("week_study_takes_placements_new" in ids("nurse"), "clinical placement is an alternate path")
        assertEquals("work_side_driving", ids("driving").first())
        assertTrue("work_job_auto_driver" in ids("driving"))
        assertEquals("week_study_kind_entrance_exams", ids("exams").first())
        assertEquals("work_job_between_jobs_only", ids("break").first())
        assertEquals("work_teacher", ids("school").first())
        assertTrue(ids("school").any { it == "week_care_help_school_runs_new" || it == "week_home_falls_school_runs_new" })
        assertTrue(ids("school").none { it == "week_care_help_school_runs" || it == "week_home_falls_school_runs" },
            "old grammar-duplicate ids stay legacy-only")
    }

    @Test fun zeroAnd150PickControlsMakeNoProviderCallOnOpenSearchSelect() {
        val calls = intArrayOf(0)
        fun engine(card: CharacterCard): CompanionEngine {
            val store = InMemoryStore()
            val clock = FixedClock(0)
            val s = UserSettings(slipOneIn = 0.0, evolution = false)
            val client = FakeClient { _, _ -> calls[0]++; throw IllegalStateException("provider called") }
            return CompanionEngine(store, Router(client, store, { b }, { s }, clock), { b }, { s }, clock, Random(3))
                .also { it.saveCharacter(card) }
        }
        val zero = CharacterCard(name = "Mira", userName = "Alex", city = "Pune")
        val spread = options.keys.flatMap { field ->
            options.getValue(field).options.filter { !it.legacy && it.whenRule.needsAny.isEmpty() }.take(17).map { field to it.id }
        }.take(150).groupBy({ it.first }, { it.second })
        assertEquals(150, spread.values.sumOf { it.size })
        val many = CharacterCard(name = "Mira", userName = "Alex", city = "Pune", picks = spread)
        for (card in listOf(zero, many)) {
            val e = engine(card)
            // Open, search and select are all local: no provider call, no failure.
            val preview = WeekLegacy.preview(e.character(), content, options)
            assertNotNull(preview)
            val result = WeekSearch.search(content, options, "college")
            assertTrue(result.hits.isNotEmpty())
            val chosen = WeekSearch.choose(preview, result.first!!.option, content, options)
            assertNotNull(chosen.plan)
            val custom = WeekEdit.addCustom(chosen.plan, chosen.plan.activities.firstOrNull()?.id ?: "act_x", "notes", "In my own words", content)
            assertNotNull(custom)
            // Open/edit paths and facts stay local for both 0 and 150 picks.
            assertNotNull(Facts.resolveAll(e.character(), options, content))
            val saved = WeekLegacy.prepareForSave(e.character(), content, options)
            assertNotNull(WeekFacts.lines(saved, content, options))
            assertNotNull(OptionFit.fitting(options.getValue("work"), card.picks["work"].orEmpty().toSet(), allOptions = options))
        }
        assertEquals(0, calls[0], "open, search and select never call a provider")
    }
}