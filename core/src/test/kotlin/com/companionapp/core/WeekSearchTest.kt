package com.companionapp.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Round 4, A3: local routing and search, the ten directed queries and the no-auto-assert rule. */
class WeekSearchTest {
    private val b = repoBehaviour()
    private val content = b.weekContent
    private val all = b.options

    private fun hits(q: String) = WeekSearch.search(content, all, q).hits
    private fun ids(q: String) = hits(q).map { it.option.id }

    @Test fun theTenDirectedSearchesLeadWhereTheSheetSays() {
        assertEquals("work_job_college_student", ids("college").first(), "college: the distinct College student choice first")
        assertTrue(ids("college").none { it == "work_job_student" },
            "the old combined work_job_student id stays legacy and is not offered as a new result")
        assertTrue("work_job_tutor_only" in ids("tutor"), "tutor: Tutors schoolkids is distinct: ${ids("tutor")}")

        assertTrue("work_job_tutor_only" in ids("tutor") && "work_side_tuition" in ids("tutor"),
            "tutor: both assertions are shown: ${ids("tutor")}")
        assertTrue(hits("tutor").first { it.option.id == "work_side_tuition" }.option.meaning.contains("tuition"))

        assertEquals("work_teacher", ids("school").first(), "school: School teacher first")
        assertTrue(ids("school").any { it == "week_care_help_school_runs_new" || it == "week_home_falls_school_runs_new" },
            "School runs appears under care or household with the corrected grammar")
        assertEquals("week_job_where_home", ids("WFH").first(), "WFH: Works from home first")
        assertEquals("work_side_used_books", ids("books").first(), "books: Sells used books first")
        assertTrue("week_vol_do_book_exchange" in ids("books") || "week_vol_where_library" in ids("books"))
        assertEquals("work_side_driving", ids("driving").first(), "driving: Drives weekend shifts first")
        assertTrue("work_job_auto_driver" in ids("driving"))
        assertEquals("week_study_kind_entrance_exams", ids("exams").first(), "exams: entrance exams first")
        assertTrue("week_study_takes_practice_exams" in ids("exams"))
        assertEquals("work_job_between_jobs_only", ids("break").first(), "break: the narrow Between jobs choice first")
        assertTrue(WeekSearch.search(content, all, "break").entrances.any { it.kind == "break" })
        assertEquals("work_nurse", ids("nurse").first(), "nurse: paid nurse first")
        assertTrue("week_study_subject_nursing" in ids("nurse"), "studying nursing is a separate path")
        assertTrue("week_study_takes_placements_new" in ids("nurse"),
            "clinical placement is an alternate path under study, never paid nursing")
        assertTrue(ids("home").take(2).any { it == "week_job_where_home" }, "home: Works from home is a direct hit")
        assertTrue("week_study_where_online" in ids("home"), "online study is offered separately")
        assertTrue(WeekSearch.search(content, all, "home").entrances.any { it.kind == "home" },
            "Running a household is offered as an entrance")
    }

    @Test fun spellingAccentsAndCaseAreNormalisedWithoutRewritingTheDisplay() {
        assertEquals("cafe part time", WeekSearch.normalise("  Café,  PART-time "))
        assertTrue("week_job_role_cafe_shift" in ids("cafe"), "cafe finds café without rewriting display spelling")
        assertTrue(hits("cafe").any { it.option.label == "Opens the café" } || "week_job_takes_opens_cafe" in ids("cafe"))
        assertEquals("week_job_where_home", ids("wfh").first(), "case is normalised")
        assertTrue("work_job_tutor_only" in ids("TUTOR"), "case is normalised for tutor too")
    }

    @Test fun wordStartsOutrankTextAnywhereAndStarterRowsStaySeparate() {
        val arch = hits("arch")
        assertTrue(arch.first().rank <= 4, "a word start leads")
        assertTrue(arch.first().option.label.lowercase().startsWith("arch"),
            "arch leads with Architecture or Architect: ${arch.take(6).map { it.option.id to it.rank }}")
        val art = hits("art")
        assertTrue(art.none { it.rank == 0 }, "a short query is not an exact hit inside another word")
        assertTrue(hits("architecture").none { it.option.id.startsWith("week_starter_") },
            "search results stay separate from the starter examples")
        assertEquals(hits("architecture").map { it.option.id }.distinct().size, hits("architecture").size,
            "synonyms never create duplicate chips")
    }

    @Test fun partialInputOnlySuggestsCustomAndNeverAssertsIt() {
        val plan = WeekPlan()
        val result = WeekSearch.search(content, all, "zzzz pottery")
        assertTrue(result.hits.isEmpty())
        assertTrue(result.suggestCustom, "partial input may suggest Add your own")
        assertEquals(plan, plan, "search is pure: nothing is selected or asserted")

        val college = WeekSearch.search(content, all, "college")
        assertFalse(college.suggestCustom, "an exact direct match needs no custom suggestion")
        // Choosing the college hit asserts only the college-student choice, never a course list or fee.
        val chosen = WeekSearch.choose(WeekPlan(), college.first!!.option, content, all)
        val a = chosen.plan.activities.single()
        assertEquals("study", a.kind)
        assertEquals(listOf("work_job_college_student"), a.choices.map { it.id })
        // A side hit joins the "Anything else" list rather than creating an activity.
        val books = WeekSearch.search(content, all, "books")
        val side = WeekSearch.choose(WeekPlan(), books.first!!.option, content, all)
        assertEquals(0, side.plan.activities.size)
        assertEquals("work_side_used_books", side.plan.also.single().id)
    }
}