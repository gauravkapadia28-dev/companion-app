package com.companionapp.core

import java.time.LocalDate
import java.time.LocalTime
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/** What the screens for people, visits, stays and interests do with what was typed. */
class ScreenFormsTest {
    private val fri = LocalDate.of(2026, 12, 18)
    private val clock = FixedClock(0).also { it.time = it.at(fri.minusDays(4), LocalTime.of(9, 0)) }
    private val dinner = RoutineBlock(days = "Fri", start = "19:00", end = "21:00", what = "Dinner", id = "blk_1", jitterMinutes = 0)
    private val table = Timetable(WeekPlan(), Routine(listOf(dinner)), WeekLinks())

    private fun engine(): CompanionEngine {
        val store = InMemoryStore()
        val b = repoBehaviour()
        val settings = UserSettings(slipOneIn = 0.0)
        return CompanionEngine(store, Router(FakeClient { _, _ -> "{}" }, store, { b }, { settings }, clock), { b }, { settings }, clock)
    }

    private fun visit(t: Timetable, d: LocalDate) = t.startingOn(d).single()

    @Test fun thisVisitLeavesTheNextOneAlone() {
        val saturday = fri.plusDays(1)
        val moved = assertNotNull(VisitForm.of(visit(table, fri)).copy(on = saturday.toString()).apply(table, visit(table, fri)).after)
        assertTrue(moved.startingOn(fri).isEmpty())
        assertEquals("19:00", visit(moved, saturday).block.start)
        assertEquals(1, moved.startingOn(fri.plusDays(7)).size)
        // Typing the usual day and times again puts it back.
        val back = VisitForm.of(visit(moved, saturday)).copy(on = fri.toString()).apply(moved, visit(moved, saturday))
        assertEquals(emptyList(), assertNotNull(back.after).changes)
    }

    @Test fun fromNowOnMovesThePatternAndReplacesTheOneOff() {
        val late = assertNotNull(VisitForm.of(visit(table, fri)).copy(start = "20:00").apply(table, visit(table, fri)).after)
        val all = assertNotNull(VisitForm.of(visit(late, fri)).copy(start = "18:00", on = fri.plusDays(1).toString(), future = true)
            .apply(late, visit(late, fri)).after)
        assertEquals("18:00", visit(all, fri.plusDays(1)).block.start)
        assertTrue(all.startingOn(fri.plusDays(7)).isEmpty())
        assertEquals("18:00", visit(all, fri.plusDays(8)).block.start)
        assertEquals("19:00", visit(all, fri.minusDays(7)).block.start)
        assertTrue(all.changes.isEmpty())
    }

    @Test fun aStayKeepsOnlyTheVisitsTicked() {
        val stay = LocationPeriod("p1", "Pune", fri.toString(), fri.plusDays(7).toString())
        val visits = StayPlan.visits(stay, table)
        assertEquals(2, visits.size)
        assertTrue(visits.none { it.keep })
        val kept = StayPlan.apply(stay, table, setOf(visits[0].visit.key))
        assertEquals(listOf(true, false), StayPlan.visits(stay, kept).map { it.keep })
        assertTrue(visit(kept, fri).block.anywhere)
        assertFalse(visit(kept, fri.plusDays(7)).block.anywhere)
        assertEquals(table.changes, StayPlan.apply(stay, kept, emptySet()).changes)
    }

    @Test fun editingAJoinedPersonDoesNotCopyWhatEachBrought() {
        val e = engine()
        e.saveCharacter(CharacterCard(name = "Mina"))
        e.life.records.saveCast(CastMember("c1", "Leela", "cousin", traits = "quiet"))
        e.life.records.saveCast(CastMember("c2", "Leela", "colleague"))
        val ids = e.evolution.peopleIds()
        e.evolution.editPeople("Joined") { (People.join(it, "c1", "c2", "Leela", ids) as JoinResult.Joined).book }
        val form = PersonForm.of(e.evolution.peopleBook(), "c1")
        assertEquals("", form.traits)
        e.evolution.editPeople("Saved") { form.copy(name = "Lee", notes = "likes trains").apply(it, "c1") }
        val person = e.life.records.people().single()
        assertEquals("Lee", person.name)
        assertEquals("quiet", person.traits)
        assertEquals("likes trains", person.notes)
        assertEquals(listOf("cousin", "colleague"), PersonForm.roles(e.evolution.peopleBook(), "c1").map { it.second.label })
    }

    @Test fun undoingADeletedEventBringsItsGuestsBack() {
        val e = engine()
        e.saveCharacter(CharacterCard(name = "Mina"))
        e.life.records.saveCast(CastMember("c1", "Leela"))
        e.evolution.saveShapingEvent(ShapingEvent(id = "se1", title = "Film club"))
        e.evolution.editPeople("Linked") { People.link(it, PersonLink("l1", LinkKind.EVENT, "se1", "c1")) }
        val change = e.evolution.deleteShapingEvent("se1")
        assertTrue(e.life.records.personLinks().isEmpty())
        assertTrue(e.evolution.undoWithResult(change).undone)
        assertEquals("Film club", e.shaping.get("se1")?.title)
        assertEquals(listOf("c1"), e.life.records.personLinks().map { it.personId })
    }

    @Test fun pastAndExcludedWordingStaysOutOfRepliesAndCompanion2() {
        val e = engine()
        e.saveCharacter(CharacterCard(name = "Mina", interests = "Old railway maps, stargazing, baking."))
        val before = e.character()
        var card = assertNotNull(Interests.add(e.store, before, "stargazing"))
        card = assertNotNull(Interests.add(e.store, card, "baking"))
        val (stars, baking) = card.interestEntries.map { it.id }
        card = assertNotNull(Interests.edit(card, stars, "stargazing", "", "", past = true, excluded = false, now = clock.now()))
        card = assertNotNull(Interests.edit(card, baking, "baking", "", "", past = false, excluded = true, now = clock.now()))
        assertNotNull(e.evolution.saveInterests(before, card))
        val now = e.character()

        val full = e.cardTextFor(now)
        assertTrue("Interests: Old railway maps\n" in full + "\n", full)
        val local = e.selectiveContextLocal(now, ReadResult(topics = listOf("stargazing", "baking", "maps"), query = "baking"),
            listOf(Message(role = Role.USER, text = "Been stargazing or baking?", createdAt = clock.now())), emptyList())
        assertFalse(local.candidates.any { it.field == "interests" && ("starg" in it.sentence || "baking" in it.sentence) })
        val sent = LinkSnapshot.build(e.store, { now }, emptyMap(), WeekContent.EMPTY, emptyList(), "p1",
            LinkGrant(id = "g1", person = "p1", installation = 1), java.util.UUID.randomUUID().toString(), 1, clock.now())
        val out = assertIs<LinkSnapshot.BuildResult.Ok>(sent).built.bytes.toString(Charsets.UTF_8)
        assertTrue("Old railway maps" in out)
        assertFalse("stargazing" in out)
        assertFalse("baking" in out)
        // The words as written are still on the card.
        assertEquals("Old railway maps, stargazing, baking.", now.interests)
    }

    @Test fun savingAPersonKeepsWhatChangedElsewhereMeanwhile() {
        val opened = PeopleBook(cast = listOf(CastMember("c1", "Leela", "cousin", traits = "early", notes = "tall")))
        val start = PersonForm.of(opened, "c1")
        val now = People.rename(People.edit(opened, "c1") { it.copy(traits = "always late") }, "c1", "Leela Rao")
        val saved = start.copy(notes = "tall, plays the sitar").apply(now, "c1", start).cast.single()
        assertEquals("always late", saved.traits)
        assertEquals("Leela Rao", saved.name)
        assertEquals("tall, plays the sitar", saved.notes)
    }

    @Test fun undoingOneSettingKeepsALaterOne() {
        val before = UserSettings()
        val after = before.copy(replyModel = "a/b", pacing = false)
        assertEquals(before.copy(dailyCapUsd = 0.2), after.copy(dailyCapUsd = 0.2).undoing(before, after))
        assertEquals("c/d", after.copy(replyModel = "c/d").undoing(before, after).replyModel)
        assertEquals(after, before.undoing(after, before))
    }

    @Test fun movingAOneOffExtraWithFutureFlagIsRejectedWithoutDeletingIt() {
        val extra = assertNotNull(TimetableEdit.addOnce(table, fri,
            RoutineBlock(start = "18:00", end = "20:00", what = "One-off coffee", phone = "away"), null).after)
        val occ = extra.startingOn(fri).first { it.block.what == "One-off coffee" }
        val rejected = VisitForm.of(occ).copy(on = fri.plusDays(1).toString(), future = true).apply(extra, occ)
        assertFalse(rejected.ok)
        assertNotNull(rejected.problem)
        assertTrue(extra.startingOn(fri).any { it.block.what == "One-off coffee" })
    }
}
