package com.companionapp.core

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/** B03.5: Undo preserves later independent work and reports later writes to the same field. */
class B03UndoTest {
    private fun engine(): CompanionEngine {
        val clock = FixedClock(0)
        val b = repoBehaviour()
        val settings = UserSettings(slipOneIn = 0.0, pacing = false, outreach = false, web = false)
        val client = FakeClient { _, _ -> """{"effects":[]}""" }
        val store = InMemoryStore()
        val e = CompanionEngine(store, Router(client, store, { b }, { settings }, clock),
            { b }, { settings }, clock, Random(5))
        e.saveCharacter(CharacterCard(name = "Mira", city = "York", work = "Teacher"))
        return e
    }

    @Test fun newerIndependentAndConflictingEditsSurviveUndo() {
        val independent = engine()
        val first = assertNotNull(independent.evolution.saveStudioEdit(independent.character().copy(city = "Bath")))
        assertNotNull(independent.evolution.saveStudioEdit(independent.character().copy(work = "Writer")))

        val independentResult = independent.evolution.undoWithResult(first)
        assertTrue(independentResult.undone)
        assertEquals(emptySet(), independentResult.skippedFields)
        assertEquals("York", independent.character().city)
        assertEquals("Writer", independent.character().work, "the newer independent field is not rolled back")

        val conflicting = engine()
        val conflictChange = assertNotNull(conflicting.evolution.saveStudioEdit(conflicting.character().copy(city = "Bath")))
        assertNotNull(conflicting.evolution.saveStudioEdit(conflicting.character().copy(city = "Leeds")))

        val conflictResult = conflicting.evolution.undoWithResult(conflictChange)
        assertTrue(conflictResult.undone)
        assertEquals(setOf("city"), conflictResult.skippedFields)
        assertEquals("Leeds", conflicting.character().city, "the conflicting newer value is preserved")
    }

    @Test fun awayAndBackEditIsAConflictEvenWhenItsValueMatches() {
        val e = engine()
        val first = assertNotNull(e.evolution.saveStudioEdit(e.character().copy(city = "Bath")))
        assertNotNull(e.evolution.saveStudioEdit(e.character().copy(city = "Leeds")))
        assertNotNull(e.evolution.saveStudioEdit(e.character().copy(city = "Bath")))
        assertEquals("Bath", e.character().city)

        val result = e.evolution.undoWithResult(first)

        assertTrue(result.undone)
        assertEquals(setOf("city"), result.skippedFields,
            "the later away-and-back writes must not be mistaken for an unchanged field")
        assertEquals("Bath", e.character().city, "the later away-and-back edit survives Undo")
    }

    @Test fun transactionEditAlsoDetectsAwayAndBack() {
        val e = engine()
        val first = assertNotNull(e.evolution.saveCardAndRoutine(e.character().copy(city = "Bath"), null))
        assertNotNull(e.evolution.saveCardAndRoutine(e.character().copy(city = "Leeds"), null))
        assertNotNull(e.evolution.saveCardAndRoutine(e.character().copy(city = "Bath"), null))

        val result = e.evolution.undoWithResult(first.id)

        assertTrue(result.undone)
        assertEquals(setOf("city"), result.skippedFields)
        assertEquals("Bath", e.character().city)
    }

    @Test fun olderPatchWithoutVersionsKeepsValueBasedUndo() {
        val before = JsonObject(mapOf("city" to JsonPrimitive("York")))
        val after = JsonObject(mapOf("city" to JsonPrimitive("Bath")))
        val patch = CardPatch.between(before, after)
        val decoded = lenientJson.decodeFromString(CardPatch.serializer(),
            lenientJson.encodeToString(CardPatch.serializer(), patch))

        assertTrue(decoded.afterVersions.isEmpty())
        assertEquals(before, decoded.restore(after).first)
    }
}
