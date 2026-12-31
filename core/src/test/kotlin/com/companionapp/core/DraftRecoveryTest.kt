package com.companionapp.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class DraftRecoveryTest {
    @Test
    fun falseSaveKeepsWholeDraftThenRealActivationRecoversIt() {
        val store = InMemoryStore()
        val fictionalDraft = FirstRun.State(
            step = FirstRun.STEP_HOURS,
            card = CharacterCard(
                name = "Mira Vale",
                userName = "Rowan",
                relationship = "close friend",
                voice = VoiceProfile(
                    usualWordsMin = 5,
                    usualWordsMax = 18,
                    maxBubbles = 4,
                    casing = "lowercase",
                    laugh = "hehe",
                    emoji = "🫶",
                    emojiRate = 0.35,
                    petPhrases = "fictional nickname",
                    endsWithFullStop = true,
                    notes = "draft voice notes"
                ),
                schedule = SimpleSchedule(
                    wake = "08:30",
                    sleep = "23:45",
                    workDays = "Mon,Tue,Wed,Thu,Fri",
                    workStart = "09:15",
                    workEnd = "17:15",
                    workPhone = "nearby"
                )
            )
        )
        FirstRun.write(store, fictionalDraft)

        assertFalse(FirstRun.finish(store, { false }, fictionalDraft.card))
        assertNull(store.get(CompanionEngine.KEY_CHARACTER))
        assertEquals(fictionalDraft, FirstRun.read(store))

        val engine = CompanionEngine(
            store = store,
            router = Router(
                client = FakeClient { _, _ -> error("offline test") },
                store = store,
                behaviour = { repoBehaviour() },
                settings = { UserSettings() },
                clock = FixedClock(0)
            ),
            behaviour = { repoBehaviour() },
            settings = { UserSettings() },
            clock = FixedClock(0)
        )

        assertTrue(FirstRun.finish(store, { engine.saveCharacter(it) }, fictionalDraft.card))
        assertNotNull(store.get(CompanionEngine.KEY_CHARACTER))
        assertEquals(fictionalDraft.card, engine.character())
        assertNull(FirstRun.read(store).let { if (it == FirstRun.State()) null else it })
    }
}
