package com.companionapp.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue

/** Round 4, A1.1: one readiness result for Root, resume and a restored stack; A1.2 permission decisions. */
class EntryTest {
    private fun decide(
        store: Store = InMemoryStore(),
        hasKey: Boolean = false,
        restoreMarker: Boolean = false,
        hasCard: Boolean = false,
        unreadable: Boolean = false,
    ) = Entry.decideFor(store, hasKey, restoreMarker, hasCard, unreadable)

    @Test fun emptyInstallOpensWelcomeWithOrWithoutAKey() {
        for (key in listOf(false, true)) {
            val w = assertIs<Entry.Destination.Welcome>(decide(hasKey = key))
            assertEquals(null, w.continueTopic)
            assertFalse(w.corrupt)
            assertEquals(key, w.hasKey)
        }
    }

    @Test fun aDraftResumesItsOwnTopicWithOrWithoutAKey() {
        for (step in listOf(FirstRun.STEP_BASICS, FirstRun.STEP_HOURS)) {
            for (key in listOf(false, true)) {
                val store = InMemoryStore()
                FirstRun.write(store, FirstRun.State(step = step, card = FirstRun.State().card.copy(name = "Mira")))
                val d = assertIs<Entry.Destination.Draft>(decide(store, hasKey = key))
                assertEquals(if (step == FirstRun.STEP_BASICS) Entry.Topic.BASICS else Entry.Topic.ROUTINE, d.topic)
                assertEquals("Mira", d.state.card.name)
            }
        }
    }

    @Test fun oldSavedStepsMapToWelcomeTopicsAndChat() {
        val expected = mapOf(
            FirstRun.STEP_WELCOME to null,
            FirstRun.STEP_KEY to null,
            FirstRun.STEP_BASICS to Entry.Topic.BASICS,
            FirstRun.STEP_LOOKS to Entry.Topic.LOOKS,
            FirstRun.STEP_PERSONALITY to Entry.Topic.PERSONALITY,
            FirstRun.STEP_STORY to Entry.Topic.LIFE_SO_FAR,
            FirstRun.STEP_HOURS to Entry.Topic.ROUTINE,
            FirstRun.STEP_HOW_TEXT to Entry.Topic.HOW_THEY_TEXT,
        )
        for ((step, topic) in expected) {
            val store = InMemoryStore()
            FirstRun.write(store, FirstRun.State(step = step, card = FirstRun.State().card.copy(name = "Mira")))
            val d = decide(store)
            if (topic == null) assertIs<Entry.Destination.Welcome>(d)
            else assertEquals(topic, assertIs<Entry.Destination.Draft>(d).topic, "step $step")
        }
        val store = InMemoryStore()
        FirstRun.write(store, FirstRun.State(step = FirstRun.STEP_PHONE))
        assertIs<Entry.Destination.Chat>(decide(store, hasCard = true))
    }

    @Test fun validPersonOpensChatWithOrWithoutAKey() {
        for (key in listOf(false, true)) {
            val c = assertIs<Entry.Destination.Chat>(decide(hasKey = key, hasCard = true))
            assertEquals(key, c.hasKey)
        }
    }

    @Test fun unreadablePersonOpensRecoveryNeverCreateOverIt() {
        for (key in listOf(false, true)) {
            val u = assertIs<Entry.Destination.Unreadable>(decide(hasKey = key, hasCard = true, unreadable = true))
            assertEquals(key, u.hasKey)
        }
    }

    @Test fun unsupportedStoredMarkerOpensRecoveryInsteadOfChat() {
        val store = InMemoryStore()
        store.put(CompanionEngine.KEY_CHARACTER, """{"name":"Mira"}""")
        store.put(CardMigration.KEY_DATA_VERSION, "99")
        val d = Entry.decideFor(store, hasKey = false, restoreMarker = false, hasStoredCard = true, cardUnreadable = false)
        assertIs<Entry.Destination.Recovery>(d, "an incompatible save must never open ordinary Chat")
    }

    @Test fun failedMigrationOpensRecoveryButRestoreReviewStaysOnTheReviewPath() {
        val store = InMemoryStore()
        FirstRun.write(store, FirstRun.State(step = FirstRun.STEP_BASICS, card = FirstRun.State().card.copy(name = "Mira")))
        val failed = Entry.decideFor(store, hasKey = false, restoreMarker = false, hasStoredCard = true,
            cardUnreadable = false, readiness = Readiness.MigrationFailed("disk full"))
        assertIs<Entry.Destination.Recovery>(failed)
        val review = Entry.decideFor(store, hasKey = false, restoreMarker = false, hasStoredCard = true,
            cardUnreadable = false, readiness = Readiness.PendingReview)
        assertIs<Entry.Destination.Chat>(review, "the existing Chat review card remains the explicit recovery path")
        val restored = Entry.decideFor(store, hasKey = false, restoreMarker = true, hasStoredCard = true,
            cardUnreadable = false, readiness = Readiness.PendingReview)
        assertIs<Entry.Destination.Recovery>(restored, "an interrupted restore still outranks review")
    }

    @Test fun restoreMarkerWinsOverEverythingElse() {
        val store = InMemoryStore()
        FirstRun.write(store, FirstRun.State(step = FirstRun.STEP_BASICS))
        assertIs<Entry.Destination.Recovery>(decide(store, hasKey = true, restoreMarker = true, hasCard = true, unreadable = true))
    }

    @Test fun corruptDraftIsRecoverableAndNotOfferedAsContinue() {
        val store = InMemoryStore()
        store.put(FirstRun.KEY, "{broken")
        val w = assertIs<Entry.Destination.Welcome>(decide(store, hasKey = true))
        assertTrue(w.corrupt)
        assertEquals("{broken", store.get(FirstRun.KEY), "nothing discards the corrupt draft implicitly")
    }

    @Test fun blankOldKeyDraftDoesNotOfferContinue() {
        val store = InMemoryStore()
        FirstRun.write(store, FirstRun.State(step = FirstRun.STEP_KEY))
        val w = assertIs<Entry.Destination.Welcome>(decide(store))
        assertFalse(w.corrupt)
        assertEquals(null, w.draft)
    }

    @Test fun savedStackMustMatchPersonAndInstallationGeneration() {
        assertTrue(Entry.stackIsCurrent(savedGeneration = 2, currentGeneration = 2))
        assertFalse(Entry.stackIsCurrent(savedGeneration = 1, currentGeneration = 2))
        assertFalse(Entry.stackIsCurrent(savedGeneration = null, currentGeneration = 2))
        assertTrue(Entry.stackMatchesPerson("mira", "mira"))
        assertFalse(Entry.stackMatchesPerson("old", "mira"))
        assertFalse(Entry.stackMatchesPerson(null, "mira"))
    }

    @Test fun backgroundPermissionFollowsTheInstallationGeneration() {
        val store = InMemoryStore()
        val gen = 3L
        assertFalse(Entry.backgroundAllowed(store, gen), "no opt-in by default")
        Entry.enableBackground(store, gen)
        assertTrue(Entry.backgroundAllowed(store, gen))
        assertFalse(Entry.backgroundAllowed(store, gen + 1), "a newer generation is not covered by an old opt-in")
        Entry.onRestoredInstallation(store)
        assertFalse(Entry.backgroundAllowed(store, gen))
    }

    @Test fun legacyMigrationKeepsExistingPermissionsButNotNewInstalls() {
        val existing = InMemoryStore()
        Entry.migrateLegacyBackground(existing, generation = 1, legacyAllowed = true)
        assertTrue(Entry.backgroundAllowed(existing, 1))
        val fresh = InMemoryStore()
        Entry.migrateLegacyBackground(fresh, generation = 1, legacyAllowed = false)
        assertFalse(Entry.backgroundAllowed(fresh, 1))
        Entry.migrateLegacyBackground(existing, generation = 1, legacyAllowed = true)
        assertTrue(Entry.backgroundAllowed(existing, 1))
    }
}
