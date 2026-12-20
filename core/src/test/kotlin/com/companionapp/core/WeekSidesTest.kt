package com.companionapp.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Round 4, A3: "Anything else they do regularly?", Other week details and the routine link store. */
class WeekSidesTest {
    private val b = repoBehaviour()
    private val content = b.weekContent
    private val all = b.options

    @Test fun theThirtySidesKeepTheirWordingAreExclusiveAndPromoteOnce() {
        val yoga = content.sideDef("work_side_yoga_classes")!!
        val driving = content.sideDef("work_side_driving")!!
        val none = content.sideDef(Weeks.SIDE_NONE)!!
        var plan = WeekEdit.addSide(WeekPlan(), yoga)
        assertEquals(1, plan.also.size)
        // Round 4, A-D2: the reviewed week.tsv label now says the full stored assertion before selection.
        assertEquals("Teaches a few yoga classes to neighbours", plan.also.single().label)
        assertEquals("They teach a few neighbour classes on the side.", plan.also.single().meaning)

        val withNone = WeekEdit.addSide(plan, none)
        assertEquals(listOf(Weeks.SIDE_NONE), withNone.also.map { it.id }, "Nothing else regularly is exclusive")
        val withDriving = WeekEdit.addSide(withNone, driving)
        assertEquals(listOf("work_side_driving"), withDriving.also.map { it.id }, "another choice clears Nothing else")
        assertEquals(withDriving, WeekEdit.addSide(withDriving, driving), "never two identical side entries")
        assertTrue(WeekEdit.sideRepresented(withDriving, driving))
        assertFalse(WeekEdit.sideRepresented(withDriving, yoga))

        val promoted = WeekEdit.promoteSide(plan, plan.also.single().instanceId, WeekKinds.VOLUNTEER, content)
        assertTrue(promoted.also.isEmpty(), "the item leaves the list when it becomes an activity")
        val activity = promoted.activities.single()
        assertEquals("volunteer", activity.kind)
        assertEquals("Teaches a few yoga classes to neighbours", activity.title, "original wording is kept")
        assertEquals("work_side_yoga_classes", activity.choices.single().id, "the same detail identity")
        assertEquals("They teach a few neighbour classes on the side.", activity.choices.single().meaning)
        assertTrue(WeekEdit.sideRepresented(promoted, yoga), "never suggested twice")
        assertEquals(promoted, WeekEdit.addSide(promoted, yoga), "no duplicate assertion is created")
        assertEquals(plan, WeekEdit.undo(plan), "Undo covers a promotion")
    }

    @Test fun otherWeekDetailsCanBeAssignedOrRemoved() {
        val work = all.getValue("work")
        val workplace = work.byId("work_workplace_college")!!
        val picks = listOf(WeekLegacy.JOB_STUDENT_WEEKENDS, WeekLegacy.JOB_COLLEGE_TUTOR, workplace.id)
        val plan = WeekLegacy.project(picks, content, all)
        val detail = plan.unassigned.single { workplace.text in it.text }
        assertEquals("Other week details", detail.question)
        val firstJob = plan.activities.first { it.kind == "job" }
        val assigned = WeekEdit.assignDetail(plan, detail.id, firstJob.id, "job_where", content)
        assertTrue(assigned.unassigned.none { it.id == detail.id })
        val updated = assigned.activities.first { it.id == firstJob.id }
        assertTrue(updated.choices.any { c -> c.meaning == workplace.text && c.questionId == "job_where" })
        assertEquals(plan.unassigned.size - 1, assigned.unassigned.size)
        val removed = WeekEdit.removeDetail(plan, detail.id)
        assertTrue(removed.unassigned.none { it.id == detail.id })
        assertEquals(plan.activities.size, assigned.activities.size, "assigning a detail never creates or merges an activity")
    }

    @Test fun routineLinksLiveBesideTheCardAndRoundTrip() {
        val store = InMemoryStore()
        assertTrue(WeekLinks.read(store).links.isEmpty())
        val block = RoutineBlock(days = "Sat", start = "08:00", end = "14:00", what = "Café shift", kind = "work", phone = "away")
        val links = WeekLinks.read(store).link("act_1", WeekRoutine.key(block))
        WeekLinks.write(store, links)
        assertEquals(links, WeekLinks.read(store))
        assertEquals(listOf("act_1"), WeekLinks.read(store).links.map { it.activityId })
        assertTrue(WeekLinks.read(store).withoutActivity("act_1").links.isEmpty())
        val routine = Routine(listOf(block))
        assertEquals(1, WeekRoutine.refs("act_1", routine, links).size)
        assertEquals(emptyList(), WeekRoutine.refs("act_2", routine, links))
    }
}