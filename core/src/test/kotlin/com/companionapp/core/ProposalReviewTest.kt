package com.companionapp.core

import kotlinx.coroutines.runBlocking
import java.time.LocalDate
import java.time.LocalTime
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Big changes wait for a yes, start on the agreed day, and stop when the life they were made for has changed. */
class ProposalReviewTest {
    private val asked = LocalDate.of(2026, 12, 14)
    private val fri = LocalDate.of(2027, 1, 15)
    private val mon = LocalDate.of(2027, 1, 18)
    private val clock = FixedClock(0).also { it.time = it.at(asked, LocalTime.of(9, 0)) }
    private fun now(d: LocalDate, h: Int = 9) { clock.time = clock.at(d, LocalTime.of(h, 0)) }
    private val client = FakeClient { _, _ -> """{"small":[],"big":[{"title":"Manages Oak Leaf Books","why":"She has ordered the stock for months.",
        "category":"work","starts_on":"$mon","edits":{"work":"Manages Oak Leaf Books."},"story":"getting ready to manage Oak Leaf Books",
        "place":{"place":"Pune","start":"2027-01-19","end":"2027-01-21","reason":"training"}}]}""" }

    private fun engine(): CompanionEngine {
        val store = InMemoryStore()
        val b = repoBehaviour().let { Behaviour(it.version, it.prompts, it.models, it.timing, it.voice, it.guardrails, it.memory,
            it.life.copy(events = emptyList(), illness = it.life.illness.copy(perYear = 0.0)), it.outreach, it.scout, it.evolution, it.testing,
            it.loops, it.shaping, it.tags, it.stance, it.feelings, it.options, it.weekContent) }
        val settings = UserSettings(slipOneIn = 0.0, bigChangesPerYear = 365.0)
        val e = CompanionEngine(store, Router(client, store, { b }, { settings }, clock), { b }, { settings }, clock)
        e.saveCharacter(CharacterCard(name = "Mina", userName = "Alex", city = "Delhi", work = "Works at Oak Leaf Books.",
            week = WeekPlan(listOf(WeekActivity("act_1", WeekKinds.STUDY, "Accounting"), WeekActivity("act_2", WeekKinds.JOB, "Oak Leaf Books")))))
        e.life.applySchedule(Routine(listOf(
            RoutineBlock(id = "blk_1", days = LifeEngine.ALL_DAYS, start = "23:30", end = "07:30", what = "asleep", kind = "sleep", phone = "asleep"),
            RoutineBlock(id = "blk_2", days = "Fri", start = "17:00", end = "21:00", what = "Oak Leaf Books", kind = "work", phone = "away"))),
            WeekLinks(listOf(WeekRoutineLink("act_2", "id:blk_2"))))
        runBlocking { e.evolution.review() }
        return e
    }
    private fun CompanionEngine.proposal() = evolution.proposals().single()
    private fun CompanionEngine.save(change: (Timetable) -> TimetableResult): ChangeSet {
        val t = life.timetable()
        val r = change(t)
        return assertNotNull(evolution.saveTimetable(t, assertNotNull(r.after, r.problem), lines = r.lines))
    }
    private fun CompanionEngine.leave() = save { TimetableEdit.end(it, "act_2", fri, fri) }

    @Test fun leavingTheJobHoldsAnApprovedPromotionAndStopsItsPreparations() {
        val e = engine()
        assertTrue(e.evolution.approve(e.proposal().id))
        val story = e.life.records.storylines().single()
        e.life.records.saveStory(story.copy(stage = 1, steps = listOf(StoryStep(asked.toString(), 1, "She learned the till."))))
        e.loops.syncStories(e.life.records.storylines())
        e.outreach.saveOpening(Opening("o1", mon.toString(), clock.at(mon, LocalTime.NOON), clock.at(mon, LocalTime.of(20, 0)), "news",
            "ready to manage Oak Leaf Books", "her news", listOf("guess who manages the shop now"), 1.0, clock.now()))
        now(fri, 22)
        val left = e.leave()

        val p = e.proposal()
        assertEquals("review", p.status)
        assertEquals("Oak Leaf Books ends on Fri 15 Jan. This was to start on Mon 18 Jan.", p.reviewReason)
        assertFalse(e.life.records.storylines().single().active)
        assertTrue(e.loops.open().isEmpty())
        assertTrue(e.outreach.pending().isEmpty())
        assertEquals("1 needs review", TheirPage.bigChanges(e))
        now(mon)
        assertEquals(0, e.evolution.catchUp())
        assertEquals("Works at Oak Leaf Books.", e.character().work)
        assertFalse(e.evolution.approve(p.id))
        assertFalse(e.evolution.reconsider(p.id))

        // Taking the change back takes the hold back with it, and the agreed day still counts.
        assertTrue(e.evolution.undo(left.id))
        assertEquals("approved", e.proposal().status)
        assertTrue(e.life.records.storylines().single().active)
        assertEquals(1, e.loops.open().size)
        assertEquals(1, e.evolution.catchUp())
        assertEquals("Manages Oak Leaf Books.", e.character().work)
    }

    @Test fun aNewerJobOrOtherHoursHoldItToo() {
        val newer = engine()
        val t = newer.life.timetable()
        newer.evolution.saveTimetable(t, t.copy(week = t.week.copy(activities = t.week.activities + WeekActivity("act_3", WeekKinds.JOB, "City Museum"))))
        assertEquals("City Museum is a newer job. This was to start on Mon 18 Jan.", newer.proposal().reviewReason)

        val hours = engine()
        hours.save { x -> TimetableEdit.changeFrom(x, "blk_2", fri, x.block("blk_2")!!.copy(start = "14:00")) }
        assertEquals("review", hours.proposal().status)

        val words = engine()
        words.evolution.saveStudioEdit(words.character().copy(work = "Works at a museum."))
        assertEquals("review", words.proposal().status)
        words.evolution.saveStudioEdit(words.character().copy(work = "Works at Oak Leaf Books."))
        assertTrue(words.evolution.reconsider(words.proposal().id))
        assertEquals("pending", words.proposal().status, "it waits for a yes again")
    }

    @Test fun anythingElseThatChangesLeavesItAlone() {
        val e = engine()
        assertTrue(e.evolution.approve(e.proposal().id))
        e.save { TimetableEdit.changeOne(it, OccurrenceChange("blk_2", fri.toString(), skipped = true)) }
        e.evolution.saveStudioEdit(e.character().copy(interests = "crosswords"))
        assertEquals("approved", e.proposal().status)
    }

    @Test fun anAgreedChangeKeepsItsDayWhenThePhoneWasOff() {
        val e = engine()
        assertTrue(e.evolution.approve(e.proposal().id))
        now(mon.minusDays(1))
        assertEquals(0, e.evolution.catchUp())
        now(mon.plusDays(3))
        val calls = client.calls.size
        assertEquals(1, e.evolution.catchUp())
        assertEquals(calls, client.calls.size, "catching up calls nobody")
        assertEquals(0, e.evolution.catchUp())
        assertEquals("Manages Oak Leaf Books.", e.character().work)
        assertEquals(mon.toString(), e.proposal().startsOn)
        assertTrue(e.evolution.history().first().lines.any { it == "Agreed for $mon" })
    }

    @Test fun aPassedDateNeedsANewOneBeforeAYes() {
        val e = engine()
        val id = e.proposal().id
        now(mon)
        assertNull(e.evolution.offeredStart(e.proposal()), "its own day is still in time")
        val late = mon.plusDays(3)
        now(late)
        assertFalse(e.evolution.approve(id))
        assertEquals("pending", e.proposal().status)
        assertTrue(e.life.records.storylines().isEmpty(), "nothing is prepared without a yes")
        assertEquals(0, e.evolution.catchUp())
        assertFalse(e.evolution.approve(id, late.minusDays(1)))
        val offered = assertNotNull(e.evolution.offeredStart(e.proposal()))
        assertEquals(late.plusDays(21), offered)
        assertTrue(e.evolution.approve(id, offered))
        assertEquals("approved" to offered.toString(), e.proposal().let { it.status to it.startsOn })
        assertEquals(offered.plusDays(1).toString() to offered.plusDays(3).toString(), e.proposal().place?.let { it.start to it.end })
        assertEquals("Works at Oak Leaf Books.", e.character().work)
    }

    @Test fun aNoToOneThatNeedsReviewCanBeTakenBack() {
        val e = engine()
        now(fri, 22)
        e.leave()
        val id = e.proposal().id
        e.evolution.decline(id)
        assertEquals("declined", e.proposal().status)
        assertTrue(e.evolution.undoDecision(id))
        assertEquals("review", e.proposal().status)
    }

    @Test fun oneSavedBeforeThisStillLoadsAndApplies() {
        val e = engine()
        val old = lenientJson.decodeFromString(Proposal.serializer(),
            """{"id":"old","size":"big","category":"work","title":"New role","why":"","startsOn":"$mon","edits":{"work":"New role."},"status":"approved","createdAt":1}""")
        assertNull(old.basis)
        e.evolution.saveProposal(old)
        now(fri, 22)
        e.leave()
        now(mon)
        assertEquals(1, e.evolution.catchUp())
        assertEquals("New role.", e.character().work)
    }
}
