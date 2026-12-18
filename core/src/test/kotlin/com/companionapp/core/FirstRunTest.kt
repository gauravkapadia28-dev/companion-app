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
        assertEquals("close friend", back.card.relationshipKind)
    }

    @Test fun aNewCardCarriesTheCurrentDataVersionFromTheStartAndLifeSetupIsNotNeeded() {
        val store = InMemoryStore()
        val e = engine(store)
        val draft = CharacterCard(name = "Asha", city = "Pune", relationship = "", relationshipKind = "partner")
        FirstRun.finish(store, { e.saveCharacter(it) }, draft)
        assertEquals(CardMigration.VERSION.toString(), store.get(CardMigration.KEY_DATA_VERSION))
        assertEquals("Asha", e.character().name)
        assertEquals("partner", e.character().relationshipKind)
        assertFalse(e.migrateData(), "the one-time data move never runs on a card made from scratch")
        assertEquals(CharacterCard(relationship = "", relationshipKind = "close friend"), FirstRun.read(store).card)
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
        val atBasics = FirstRun.State(step = FirstRun.STEP_BASICS)
        val atPhone = FirstRun.State(step = FirstRun.STEP_PHONE)
        // A new install: the steps in order, skipping the key once one is saved.
        assertEquals(FirstRun.STEP_WELCOME, FirstRun.resumeStep(fresh, hasKey = false, hasCharacter = false))
        assertEquals(FirstRun.STEP_BASICS, FirstRun.resumeStep(fresh, hasKey = true, hasCharacter = false))
        assertEquals(FirstRun.STEP_BASICS, FirstRun.resumeStep(atBasics, hasKey = true, hasCharacter = false))
        // A companion exists but the key is missing (restored on a new phone): only the key is asked.
        assertEquals(FirstRun.STEP_KEY, FirstRun.resumeStep(fresh, hasKey = false, hasCharacter = true))
        assertEquals(FirstRun.STEP_KEY, FirstRun.resumeStep(atBasics, hasKey = false, hasCharacter = true))
        // Both there: first run is over, except the phone step after a new companion is saved.
        assertEquals(null, FirstRun.resumeStep(atBasics, hasKey = true, hasCharacter = true))
        assertEquals(FirstRun.STEP_PHONE, FirstRun.resumeStep(atPhone, hasKey = true, hasCharacter = true))
    }
}
