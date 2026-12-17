package com.companionapp.core

import java.time.LocalDate
import java.time.LocalTime
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Round 1 step 19: the one-line live summaries on their page. */
class TheirPageTest {
    private val zc = FixedClock(0)
    private val day = LocalDate.of(2026, 12, 12)
    private fun at(h: Int, m: Int = 0): Long = zc.at(day, LocalTime.of(h, m))

    private fun engine(card: CharacterCard = CharacterCard(name = "Riya", age = "29", city = "Pune", stage = "middle")): Pair<CompanionEngine, FixedClock> {
        val clock = FixedClock(at(20))
        val b = repoBehaviour()
        val client = FakeClient { _, _ -> "{}" }
        val store = InMemoryStore()
        val settings = UserSettings(slipOneIn = 0.0)
        val e = CompanionEngine(store, Router(client, store, { b }, { settings }, clock), { b }, { settings }, clock, Random(7))
        e.saveCharacter(card)
        return e to clock
    }

    @Test fun theLifeRowsReadWhatIsThere() {
        val (e, clock) = engine()
        assertEquals("Nothing going on", TheirPage.storylines(e))
        assertEquals("Nothing yet", TheirPage.theirPast(e))
        assertEquals("Nothing yet", TheirPage.remembers(e))
        assertEquals("No entries yet", TheirPage.diary(e, clock.time))

        e.life.records.saveCast(CastMember(id = "c1", name = "Maya", relation = "sister"))
        assertEquals("1 person", TheirPage.people(e))
        e.life.records.saveCast(CastMember(id = "c2", name = "Arjun", relation = "oldest friend"))
        assertEquals("2 people", TheirPage.people(e))

        e.life.records.saveStory(Storyline(id = "s1", title = "New job", nextStepOn = "2026-12-20"))
        assertEquals("1 going on", TheirPage.storylines(e))

        val now = clock.time
        e.store.addMemory(Memory(text = "G has a sister Maya", importance = 6, createdAt = now, pinned = true))
        e.store.addMemory(Memory(text = "G likes tea", importance = 3, createdAt = now))
        assertEquals("2 things, 1 pinned", TheirPage.remembers(e))

        e.life.records.saveDiary(DiaryEntry(date = "2026-12-11", text = "A slow Friday."))
        assertEquals("Last entry this morning", TheirPage.diary(e, now))

        // Places: home city, then away until a day later this week.
        assertEquals("Pune", TheirPage.places(e, now))
        e.life.records.savePlace(LocationPeriod(id = "p1", place = "Goa", start = "2026-12-11", end = "2026-12-14"))
        assertEquals("Away in Goa until Monday", TheirPage.places(e, now), "the 14th is the Monday coming")
    }

    @Test fun followUpsCountOpenOnesAndTheirsDueToday() {
        val (e, clock) = engine()
        assertEquals("Nothing open", TheirPage.followUps(e, clock.time))
        e.loops.save(OpenLoop(id = "l1", owner = "user", what = "call the plumber", dueAt = at(18), createdAt = at(9), updatedAt = at(9)))
        e.loops.save(OpenLoop(id = "l2", owner = "companion", what = "the interview", createdAt = at(9), updatedAt = at(9)))
        e.loops.save(OpenLoop(id = "l3", owner = "user", what = "done already", state = "done", createdAt = at(9), updatedAt = at(9)))
        assertEquals("2 open, 1 due today", TheirPage.followUps(e, clock.time))
    }

    @Test fun theUsualHoursLineNamesWakeAndSleep() {
        val (e, _) = engine()
        assertEquals("Up at 7:30, asleep by 23:45", TheirPage.routineAndHours(e))
        e.life.records.saveRoutine(Routine(listOf(
            RoutineBlock(days = "Mon,Tue,Wed,Thu,Fri", start = "23:30", end = "07:15", what = "asleep", kind = "sleep"),
            RoutineBlock(days = "Mon,Tue,Wed,Thu,Fri", start = "09:30", end = "18:30", what = "at work", kind = "work"),
        )))
        assertEquals("Up at 7:15, asleep by 23:30", TheirPage.routineAndHours(e))
    }

    @Test fun profileReadsUpToDateUntilAFieldItWasDraftedFromChanges() {
        val (e, _) = engine()
        assertEquals("Up to date", TheirPage.profile(e), "a blank hash reads Up to date")
        val base = e.character()
        e.saveCharacter(base.copy(profileText = "Riya is a designer in Pune.", profileSource = e.profileDraft.sourceHash(base)))
        assertEquals("Up to date", TheirPage.profile(e))
        e.saveCharacter(e.character().copy(interests = "bouldering and street food"))
        assertEquals("Out of date", TheirPage.profile(e), "editing Interests marks the profile out of date")
    }

    @Test fun howTheyTextFeelingsAndHistoryReadPlainly() {
        val (e, clock) = engine()
        assertEquals("normal casing, few emoji", TheirPage.howTheyText(e))
        e.saveCharacter(e.character().copy(voice = e.character().voice.copy(casing = "lowercase", emojiRate = 0.08)))
        assertEquals("lowercase, few emoji", TheirPage.howTheyText(e))
        assertTrue(TheirPage.feelings(e, clock.time) in setOf("upbeat", "steady", "flat"))
        assertTrue(TheirPage.rightNow(e, clock.time).contains("feeling "))
        assertEquals("No changes yet", TheirPage.history(e, clock.time))
        assertEquals("Riya, 29 \u00b7 Pune", TheirPage.whoTheyAre(e))

        e.saveCharacter(e.character().copy(city = "Goa"))
        e.evolution.recordStudioEdit(e.character(), e.character().copy(city = "Pune"))
        val twoDays = 2 * 86_400_000L
        assertEquals("Last change 2 days ago", TheirPage.history(e, clock.time + twoDays))
    }

    @Test fun bigChangesAndTheReadyDraftAreCounted() {
        val (e, _) = engine()
        assertEquals("Nothing waiting", TheirPage.bigChanges(e))
        assertEquals(0, TheirPage.bigChangesWaiting(e))
        assertEquals("Change something in your own words", TheirPage.describeChange(e))
        assertTrue(!TheirPage.changeReady(e))
        e.evolution.saveDraft(ShapingDraft(id = "sd1", request = "She's a baker now", summary = "", edits = emptyMap(),
            effects = emptyList(), createdAt = 5L))
        assertEquals("A change is ready to apply", TheirPage.describeChange(e))
        assertTrue(TheirPage.changeReady(e))
    }

    @Test fun themOnTheirMindIsOnlyThereWhileTheyAreHurt() {
        val (e, clock) = engine()
        assertNull(TheirPage.stillOnTheirMind(e, clock.time))
        assertEquals("2 minutes ago", TheirPage.ago(clock.time + 120_000L, clock.time))
        assertEquals("yesterday", TheirPage.ago(clock.time + 30 * 3_600_000L, clock.time))
    }
}
