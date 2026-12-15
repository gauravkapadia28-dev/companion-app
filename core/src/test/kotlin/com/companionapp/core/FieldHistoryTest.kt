package com.companionapp.core

import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class FieldHistoryTest {
    private val store = InMemoryStore()
    private val clock = FixedClock(0)
    private val behaviour = repoBehaviour()
    private val settings = UserSettings()
    private val router = Router(FakeClient { _, _ -> error("Field history does not need a model") },
        store, { behaviour }, { settings }, clock)
    private val engine = CompanionEngine(store, router, { behaviour }, { settings }, clock, Random(5))
    private val evolution = engine.evolution

    init {
        engine.saveCharacter(CharacterCard(name = "Riya", personality = "Quiet", city = "Pune", work = "Designer"))
    }

    private fun edit(at: Long, update: (CharacterCard) -> CharacterCard): String {
        clock.time = at
        val before = engine.character()
        val after = update(before)
        engine.saveCharacter(after)
        evolution.recordStudioEdit(before, after)
        return evolution.history().first().id
    }

    @Test fun studioEditsListEarlierValuesNewestFirstWithTimes() {
        edit(1_000L) { it.copy(personality = "Curious") }
        edit(2_000L) { it.copy(personality = "Bold") }

        assertEquals(listOf(FieldValue("Curious", 2_000L, "studio"), FieldValue("Quiet", 1_000L, "studio")),
            evolution.fieldHistory("personality"))
    }

    @Test fun skipsUndoneBlankAndCurrentValuesDeduplicatesAndRespectsLimit() {
        edit(1_000L) { it.copy(personality = " ") }
        edit(2_000L) { it.copy(personality = "Curious") }
        edit(3_000L) { it.copy(personality = " Quiet ") }
        edit(4_000L) { it.copy(personality = " Bold ") }
        edit(5_000L) { it.copy(personality = "Curious") }
        edit(6_000L) { it.copy(personality = "Bold") }
        val firstUndone = edit(7_000L) { it.copy(personality = "Restless") }
        val secondUndone = edit(8_000L) { it.copy(personality = "Playful") }
        assertTrue(evolution.undo(secondUndone))
        assertTrue(evolution.undo(firstUndone))

        val expected = listOf(FieldValue("Curious", 6_000L, "studio"), FieldValue(" Quiet ", 4_000L, "studio"))
        assertEquals(expected, evolution.fieldHistory("personality"))
        assertEquals(expected.take(1), evolution.fieldHistory("personality", limit = 1))
        assertTrue(evolution.fieldHistory("personality", limit = 0).isEmpty())
        assertTrue(evolution.fieldHistory("unknown").isEmpty())
    }

    @Test fun allFieldsAgreeWithSingleFieldHistoryAndOmitUntouchedFields() {
        edit(1_000L) { it.copy(city = "Mumbai", personality = "Curious") }
        edit(2_000L) { it.copy(city = "Delhi", personality = "Bold") }

        val all = evolution.fieldHistoryAll()
        assertEquals(setOf("city", "personality"), all.keys)
        assertEquals(evolution.fieldHistory("city"), all["city"])
        assertEquals(evolution.fieldHistory("personality"), all["personality"])
    }

    @Test fun wipingLifeRemovesFieldHistory() {
        edit(1_000L) { it.copy(personality = "Curious") }
        assertTrue(evolution.fieldHistoryAll().isNotEmpty())

        DataWiper.wipe(store, DataWiper.LIFE)

        assertTrue(evolution.fieldHistory("personality").isEmpty())
        assertTrue(evolution.fieldHistoryAll().isEmpty())
    }
}
