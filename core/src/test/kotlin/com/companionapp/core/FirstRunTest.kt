package com.companionapp.core

import java.time.LocalDate
import java.time.LocalTime
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class FirstRunTest {
    private val clock = FixedClock(0).at(LocalDate.of(2026, 12, 14), LocalTime.of(10, 0))

    private fun engine(store: InMemoryStore): CompanionEngine {
        val b = repoBehaviour()
        val router = Router(FakeClient { _, _ -> "" }, store, { b }, { UserSettings() }, FixedClock(clock))
        return CompanionEngine(store, router, { b }, { UserSettings() }, FixedClock(clock), Random(1))
    }

    @Test fun interestChoicesSurviveCreationRetryWithoutReplacingProseOrUnknownIds() {
        val store = InMemoryStore()
        val options = listOf("tea", "cycling").map { OptionItem(it, "activity", it, it) }
        val catalog = mapOf("interests" to OptionFile("interests", options = options))
        val original = FirstRun.State().card.copy(name = "Mina", interests = "Finch",
            picks = mapOf("interests" to listOf("legacy", "tea")))
        val added = OptionFit.togglePick(original.picks, "cycling", catalog)
        val changed = original.copy(picks = OptionFit.togglePick(added, "tea", catalog))
        val expected = original.copy(picks = mapOf("interests" to listOf("legacy", "cycling")))
        FirstRun.write(store, FirstRun.State(card = changed, screen = FirstRun.SCREEN_TOPIC,
            topic = Entry.Topic.INTERESTS.name, field = "interests"))
        val reopened = FirstRun.read(store)
        assertEquals(Entry.Topic.INTERESTS, FirstRun.place(reopened).topic)
        assertEquals("interests", reopened.field)
        assertEquals(expected, reopened.card)
        assertFalse(FirstRun.finish(store, { false }, reopened.card))
        assertEquals(reopened, FirstRun.read(store))
        val e = engine(store)
        assertTrue(FirstRun.finish(store, { e.saveCharacter(it) }, reopened.card))
        assertEquals(expected, engine(store).character())
    }

    @Test fun typedNameAndExplicitNewFieldStayDistinctAcrossRestart() {
        val store = InMemoryStore()
        for (create in listOf(false, true)) {
            val edit = DetailEdit("", text = "Finch", filing = DetailFiling(query = "Meadow", create = create))
            FirstRun.write(store, FirstRun.State(screen = FirstRun.SCREEN_TOPICS, detail = edit))
            val restored = FirstRun.read(store)
            val filing = assertNotNull(restored.detail?.filing)
            assertEquals(create, filing.resolved(restored.card))
            if (create) {
                val next = ProfileDetails.addFromDraft(store, restored.card, assertNotNull(restored.detail), clock)
                assertEquals("Meadow", next.profileFields.single().label)
                assertEquals(next.profileFields.single().id, next.profileEntries.single().fieldId)
            }
        }
    }

    @Test fun customDetailResumesBeforeActivationAndUsesOnlyTheSelectedFieldId() {
        val store = InMemoryStore()
        val e = engine(store)
        val card = FirstRun.State().card.copy(name = "Mina", profileFields = listOf(
            ProfileField("a", "Work"), ProfileField("b", "Work")))
        val edit = DetailEdit("", text = "Long account\n".repeat(100) + "unfinished",
            tags = "rail trips, train journeys, rail trips",
            filing = DetailFiling(note = "Keep this", query = "Work", fieldId = "b"))
        FirstRun.write(store, FirstRun.State(card = card, screen = FirstRun.SCREEN_TOPICS, detail = edit))
        val reopened = FirstRun.readDraft(store).state
        assertEquals(FirstRun.SCREEN_TOPICS, FirstRun.place(reopened).screen)
        assertEquals(edit, reopened.detail)
        assertFalse(e.hasCharacter())
        val next = ProfileDetails.addFromDraft(store, reopened.card, assertNotNull(reopened.detail), clock)
        assertEquals(card.profileFields, next.profileFields)
        val saved = next.profileEntries.single()
        assertEquals("b", saved.fieldId)
        assertEquals(edit.text, saved.text)
        assertEquals("Keep this", saved.note)
        assertEquals(listOf("rail trips", "train journeys"), saved.tags)
        val last = ProfileDetails.addFromDraft(store, next, DetailEdit("", text = "Sketch", filing = DetailFiling()), clock)
        FirstRun.write(store, reopened.copy(card = last, detail = null))
        assertFalse(e.hasCharacter())
        assertTrue(FirstRun.finish(store, { e.saveCharacter(it) }, FirstRun.read(store).card))
        assertEquals(last.profileEntries, e.character().profileEntries)
        assertEquals("Sketch", ProfileDetails.unfiled(e.character()).single().text)
    }

    @Test fun stepsGoForwardAndBackAndSkipPhoneSetupWhenTextingFirstIsOff() {
        assertEquals(1, FirstRun.characterStepNumber(FirstRun.STEP_BASICS))
        assertEquals(5, FirstRun.characterStepNumber(FirstRun.STEP_HOURS))
        assertEquals(0, FirstRun.characterStepNumber(FirstRun.STEP_KEY))
        assertFalse(FirstRun.canGoNext(FirstRun.STEP_BASICS, CharacterCard()))
        assertTrue(FirstRun.canGoNext(FirstRun.STEP_BASICS, CharacterCard(name = "Asha")))
        assertTrue(FirstRun.canGoNext(FirstRun.STEP_PERSONALITY, CharacterCard()))
        assertEquals(FirstRun.STEP_PHONE, FirstRun.next(FirstRun.STEP_HOW_TEXT, outreachOn = true))
        assertEquals(FirstRun.STEP_HOW_TEXT, FirstRun.next(FirstRun.STEP_HOW_TEXT, outreachOn = false))
        assertEquals(FirstRun.STEP_HOW_TEXT, FirstRun.back(FirstRun.STEP_PHONE, outreachOn = false))
        assertEquals(FirstRun.STEP_HOW_TEXT, FirstRun.back(FirstRun.STEP_PHONE, outreachOn = true))
        assertEquals(FirstRun.STEP_HOURS, FirstRun.back(FirstRun.STEP_HOW_TEXT, outreachOn = true))
    }

    @Test fun leavingAndComingBackResumesTheSameStepWithWhatWasTyped() {
        val store = InMemoryStore()
        FirstRun.write(store, FirstRun.State(step = FirstRun.STEP_STORY, card = FirstRun.State().card.copy(name = "Asha", city = "Pune")))
        val back = FirstRun.read(store)
        assertEquals(FirstRun.STEP_STORY, back.step)
        assertEquals("Asha", back.card.name)
        assertEquals("Pune", back.card.city)
        assertEquals("", back.card.relationship, "a fresh card keeps its own words empty")
        assertEquals("", back.card.relationshipKind, "no relationship starts selected")
    }

    @Test fun aNewCardCarriesTheCurrentDataVersionFromTheStartAndLifeSetupIsNotNeeded() {
        val store = InMemoryStore()
        val e = engine(store)
        val draft = CharacterCard(name = "Asha", city = "Pune", relationship = "", relationshipKind = "partner")
        assertTrue(FirstRun.finish(store, { e.saveCharacter(it) }, draft))
        assertEquals(CardMigration.VERSION.toString(), store.get(CardMigration.KEY_DATA_VERSION))
        assertEquals("Asha", e.character().name)
        assertEquals("partner", e.character().relationshipKind)
        assertFalse(e.migrateData(), "the one-time data move never runs on a card made from scratch")
        assertEquals(CharacterCard(relationship = ""), FirstRun.read(store).card)
    }

    @Test fun aNightOwlTagShiftsTheSeedHoursInFirstRun() {
        val store = InMemoryStore()
        val e = engine(store)
        val before = CharacterCard(relationship = "", relationshipKind = "close friend")
        val after = before.copy(tags = "night owl")
        val picked = FirstRun.pickTags(e, before, after, added = listOf("night owl"), removed = emptyList())
        assertNotNull(picked)
        fun minutes(t: String) = t.split(":").let { it[0].toInt() * 60 + it[1].toInt() }
        val shift = (minutes(picked.schedule.sleep) - minutes(before.schedule.sleep) + 1440) % 1440
        assertTrue(shift in 1..300, "night owl moves the usual hours later by $shift minutes")
        assertEquals("night owl", picked.tags)
    }

    @Test fun looksStepSitsBetweenBasicsAndPersonality() {
        assertEquals(FirstRun.STEP_LOOKS, FirstRun.next(FirstRun.STEP_BASICS, true))
        assertEquals(2, FirstRun.characterStepNumber(FirstRun.STEP_LOOKS))
        assertEquals(FirstRun.STEP_LOOKS, FirstRun.back(FirstRun.STEP_PERSONALITY, true))
        // The chain of five character steps ends at Their hours as "5 of 5".
        var step = FirstRun.STEP_BASICS
        assertEquals(listOf(1, 2, 3, 4, 5), (0..4).map { i ->
            if (i > 0) step = FirstRun.next(step, true)
            FirstRun.characterStepNumber(step)
        })
        assertEquals(FirstRun.STEP_HOURS, step)
        assertEquals("5 of 5", "${FirstRun.characterStepNumber(step)} of ${FirstRun.CHARACTER_STEPS}")
    }

    @Test fun anExistingCompanionIsNeverBuiltAgainInFirstRun() {
        val fresh = FirstRun.State()
        val atBasics = FirstRun.State(step = FirstRun.STEP_BASICS, card = CharacterCard(name = "Asha", relationship = ""))
        val atPhone = FirstRun.State(step = FirstRun.STEP_PHONE)
        // A new install opens Welcome with or without a key: a saved key never skips Welcome (A1.1).
        assertEquals(FirstRun.STEP_WELCOME, FirstRun.resumeStep(fresh, hasKey = false, hasCharacter = false))
        assertEquals(FirstRun.STEP_WELCOME, FirstRun.resumeStep(fresh, hasKey = true, hasCharacter = false))
        assertEquals(FirstRun.STEP_BASICS, FirstRun.resumeStep(atBasics, hasKey = true, hasCharacter = false))
        assertEquals(FirstRun.STEP_BASICS, FirstRun.resumeStep(atBasics, hasKey = false, hasCharacter = false))
        // A companion exists with or without the key: it opens Chat, never creation again.
        assertEquals(null, FirstRun.resumeStep(fresh, hasKey = false, hasCharacter = true))
        assertEquals(null, FirstRun.resumeStep(atBasics, hasKey = false, hasCharacter = true))
        assertEquals(null, FirstRun.resumeStep(atBasics, hasKey = true, hasCharacter = true))
        // Unfinished phone setup is no longer a first-run route; it lives in the settings row.
        assertEquals(null, FirstRun.resumeStep(atPhone, hasKey = true, hasCharacter = true))
    }

    @Test fun anOldBlankKeyStepIsNotARealDraftButTypedTextIs() {
        val store = InMemoryStore()
        // An old blank key step: present, not corrupt, but not a real draft and never offered as Continue.
        FirstRun.write(store, FirstRun.State(step = FirstRun.STEP_KEY))
        val blank = FirstRun.readDraft(store)
        assertTrue(blank.present)
        assertFalse(blank.corrupt)
        assertFalse(blank.real)
        // Typed text on the same step is a real draft.
        FirstRun.write(store, FirstRun.State(step = FirstRun.STEP_KEY, card = FirstRun.State().card.copy(name = "Asha")))
        assertTrue(FirstRun.readDraft(store).real)
        // A corrupt draft stays distinguishable from an absent one and is never silently read as blank.
        store.put(FirstRun.KEY, "{not json")
        val corrupt = FirstRun.readDraft(store)
        assertTrue(corrupt.present && corrupt.corrupt && !corrupt.real)
        assertEquals("{not json", store.get(FirstRun.KEY), "the corrupt draft is preserved until explicit replacement")
        val typed = FirstRun.State().card.copy(city = "Pune")
        // Old saved steps map to their topics so drafts keep resuming in place (A1.1).
        assertEquals(FirstRun.STEP_WELCOME, FirstRun.resumeStep(FirstRun.State(FirstRun.STEP_KEY), hasKey = false, hasCharacter = false))
        assertEquals(FirstRun.STEP_BASICS, FirstRun.resumeStep(
            FirstRun.State(FirstRun.STEP_KEY, FirstRun.State().card.copy(name = "Asha")), hasKey = false, hasCharacter = false))
        assertEquals(FirstRun.STEP_STORY, FirstRun.resumeStep(FirstRun.State(FirstRun.STEP_STORY, typed), hasKey = true, hasCharacter = false))
        assertEquals(FirstRun.STEP_HOW_TEXT, FirstRun.resumeStep(FirstRun.State(FirstRun.STEP_HOW_TEXT, typed), hasKey = false, hasCharacter = false))
    }

    @Test fun aRefusedSaveRollsBackTheCardTheVersionAndTheDraftTogether() {
        val store = InMemoryStore()
        val draft = FirstRun.State(step = FirstRun.STEP_BASICS, card = FirstRun.State().card.copy(name = "Asha"))
        FirstRun.write(store, draft)
        val rawBefore = store.get(FirstRun.KEY)
        assertNotNull(rawBefore)
        val finished = FirstRun.finish(store, { false }, draft.card)
        assertFalse(finished)
        assertEquals(rawBefore, store.get(FirstRun.KEY), "the draft survives a refused save byte-for-byte")
        assertEquals(null, store.get(CardMigration.KEY_DATA_VERSION), "the version marker rolls back too")
        assertEquals(null, store.get(CompanionEngine.KEY_CHARACTER), "no card is written")
    }

    @Test fun aBlankOrWhitespaceNameNeverCommits() {
        val store = InMemoryStore()
        FirstRun.write(store, FirstRun.State(step = FirstRun.STEP_BASICS))
        var saves = 0
        assertFalse(FirstRun.finish(store, { saves++; true }, CharacterCard(name = "   ")))
        assertEquals(0, saves)
        assertNotNull(store.get(FirstRun.KEY))
        assertEquals(null, store.get(CardMigration.KEY_DATA_VERSION))
    }

    @Test fun finishCommitsTheCardTheVersionAndDraftRetirementInOneStep() {
        val store = InMemoryStore()
        val e = engine(store)
        FirstRun.write(store, FirstRun.State(step = FirstRun.STEP_BASICS, card = CharacterCard(name = "Asha")))
        assertTrue(FirstRun.finish(store, { e.saveCharacter(it) }, CharacterCard(name = "Asha")))
        assertEquals(CardMigration.VERSION.toString(), store.get(CardMigration.KEY_DATA_VERSION))
        assertEquals("Asha", e.character().name)
        assertEquals(null, store.get(FirstRun.KEY), "the draft is retired in the same commit")
        assertEquals(0, store.recentMessages(10).size, "no greeting or provider work is staged by finish")
    }
}
