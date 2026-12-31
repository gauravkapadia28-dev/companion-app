package com.companionapp.core

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/** Offline coverage for saving a changed voice message limit and undoing that saved card edit. */
class SavedVoiceHistoryTest {
    private fun engineFor(store: InMemoryStore): CompanionEngine {
        val clock = FixedClock(0)
        val b = repoBehaviour()
        val settings = UserSettings(slipOneIn = 0.0, pacing = false, outreach = false, web = false)
        val client = FakeClient { _, _ -> """{"effects":[]}""" }
        return CompanionEngine(
            store,
            Router(client, store, { b }, { settings }, clock),
            { b },
            { settings },
            clock,
            Random(5),
        )
    }

    private fun seedEngine(): CompanionEngine {
        val store = InMemoryStore()
        val engine = engineFor(store)
        engine.saveCharacter(
            CharacterCard(
                name = "Nora Vale",
                city = "Port Meridian",
                work = "Cartographer",
                voice = VoiceProfile(
                    usualWordsMin = 4,
                    usualWordsMax = 19,
                    maxBubbles = 5,
                    casing = "lowercase",
                    laugh = "hehe",
                    emoji = "compass",
                    emojiRate = 0.35,
                    petPhrases = "lost in the margins",
                    endsWithFullStop = true,
                    notes = "fictional voice profile",
                ),
                schedule = SimpleSchedule(
                    wake = "06:40",
                    sleep = "23:10",
                    workDays = "Mon,Tue,Wed,Thu,Fri",
                    workStart = "08:15",
                    workEnd = "16:45",
                    workPhone = "away",
                ),
            ),
        )
        return engine
    }

    private fun assertOnlyMaxBubblesChanged(before: CharacterCard, after: CharacterCard, expected: Int) {
        assertEquals(expected, after.voice.maxBubbles)
        assertEquals(before.copy(voice = before.voice.copy(maxBubbles = expected)), after)
    }

    @Test
    fun directCardWritePersistsAcrossReopenAndUndoRestoresOriginal() {
        val seed = seedEngine()
        val store = InMemoryStore()

        // Reuse the seeded values by extracting the card from the seeded engine's store.
        val original = seed.character()
        assertEquals(5, original.voice.maxBubbles)
        assertEquals(19, original.voice.usualWordsMax)
        assertEquals("lowercase", original.voice.casing)
        assertEquals("06:40", original.schedule.wake)
        assertEquals("away", original.schedule.workPhone)

        val first = engineFor(store)
        first.saveCharacter(original)
        val savedBeforeEdit = first.character()
        assertEquals(original, savedBeforeEdit)

        val changedVoice = savedBeforeEdit.voice.copy(maxBubbles = 2)
        val changed = savedBeforeEdit.copy(voice = changedVoice)
        val changeSet = assertNotNull(
            first.evolution.saveCardAndRoutine(changed, null, "", "How they text"),
            "direct card write must create a change set",
        )

        assertOnlyMaxBubblesChanged(savedBeforeEdit, first.character(), 2)

        val reopened = engineFor(store)
        val afterReopen = reopened.character()
        assertOnlyMaxBubblesChanged(savedBeforeEdit, afterReopen, 2)
        assertEquals(savedBeforeEdit.schedule, afterReopen.schedule)

        val undoResult = reopened.evolution.undoWithResult(changeSet.id)
        assertTrue(undoResult.undone, "saved direct card edit must be undoable")
        assertEquals(savedBeforeEdit, reopened.character())

        val reopenedAgain = engineFor(store)
        assertEquals(savedBeforeEdit, reopenedAgain.character())
        assertEquals(5, reopenedAgain.character().voice.maxBubbles)
    }
}
