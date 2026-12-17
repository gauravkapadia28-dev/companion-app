package com.companionapp.core

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import java.time.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.CancellationException

class EvolutionUndoTest {
    private fun card(vararg fields: Pair<String, String>) =
        JsonObject(fields.toMap().mapValues { JsonPrimitive(it.value) })

    @Test
    fun undoRestoresOnlyUnchangedFieldsFromThePatch() {
        val before = card("city" to "York", "work" to "", "name" to "Ada")
        val after = card("city" to "Bath", "work" to "Teacher", "name" to "Ada")
        val patch = CardPatch.between(before, after)
        val change = ChangeSet("cs", 1L, "Edit", "studio", cardPatch = patch)
        val saved = lenientJson.encodeToString(ChangeSet.serializer(), change)
        val loaded = lenientJson.decodeFromString(ChangeSet.serializer(), saved)
        assertNull(loaded.cardBefore)
        assertEquals(setOf("city", "work"), loaded.cardPatch?.fields)

        val current = card("city" to "Leeds", "work" to "Teacher", "name" to "Jo")
        val (restored, skipped) = checkNotNull(loaded.cardPatch).restore(current)
        assertEquals(card("city" to "Leeds", "work" to "", "name" to "Jo"), restored)
        assertEquals(setOf("city"), skipped)
    }

    @Test
    fun legacyStudioRecordRestoresOnlyNamedFieldsThatDiffer() {
        val before = card("city" to "York", "work" to "Teacher", "name" to "Ada")
        val current = card("city" to "Bath", "work" to "Teacher", "name" to "Jo")
        val old = """{"id":"cs","at":1,"title":"Studio edit","source":"studio","cardBefore":"${before.toString().replace("\"", "\\\"")}","lines":["city changed","work changed"]}"""
        val change = lenientJson.decodeFromString(ChangeSet.serializer(), old)
        assertNull(change.cardPatch)

        val patch = legacyCardPatch(before, current, change.lines, null)
        assertEquals(setOf("city"), patch.fields)
        assertEquals(card("city" to "York", "work" to "Teacher", "name" to "Jo"), patch.restore(current).first)
    }

    @Test
    fun legacySnapshotWithoutFieldInfoCanStillBeUndone() {
        val before = card("city" to "York", "name" to "Ada")
        val current = card("city" to "Bath", "name" to "Ada")
        val patch = legacyCardPatch(before, current, emptyList(), null)
        assertEquals(setOf("city"), patch.fields)
        assertEquals(before to emptySet<String>(), patch.restore(current))
    }

    @Test
    fun legacyTransactionLogPreservesLaterEditsAndReportsConflicts() {
        val before = card("city" to "York", "work" to "Teacher", "name" to "Ada")
        val current = card("city" to "Leeds", "work" to "Writer", "name" to "Jo", "pronouns" to "they")
        val patch = legacyCardPatch(before, current, listOf("city: Bath", "work: Writer"), null)

        assertEquals(setOf("city", "work"), patch.fields)
        val (restored, skipped) = patch.restore(current)
        assertEquals(card("city" to "Leeds", "work" to "Teacher", "name" to "Jo", "pronouns" to "they"), restored)
        assertEquals(setOf("city"), skipped)
    }

    @Test
    fun truncatedLegacyLogStillNarrowsUndoToTheNamedField() {
        val value = "x".repeat(250)
        val before = card("work" to "Teacher", "name" to "Ada")
        val current = card("work" to value, "name" to "Jo")
        val patch = legacyCardPatch(before, current, listOf("work: $value".take(200)), null)

        assertEquals(setOf("work"), patch.fields)
        assertEquals(card("work" to "Teacher", "name" to "Jo") to emptySet<String>(), patch.restore(current))
    }

    @Test
    fun legacyProposalWithRecordedEditsDetectsConflicts() {
        val before = card("city" to "York", "name" to "Ada")
        val current = card("city" to "Leeds", "name" to "Jo")
        val patch = legacyCardPatch(before, current, emptyList(), mapOf("city" to "Bath"))
        assertEquals(current to setOf("city"), patch.restore(current))
    }

    @Test
    fun onlyPendingSmallOrDueApprovedProposalsAreEligible() {
        val day = LocalDate.parse("2026-03-17")
        val small = Proposal("pr", "small", "other", "Edit", "", createdAt = 1L)
        val big = small.copy(size = "big")
        assertTrue(small.eligibleOn(day))
        assertFalse(big.eligibleOn(day))
        assertFalse(big.copy(status = "approved", startsOn = day.plusDays(1).toString()).eligibleOn(day))
        assertFalse(big.copy(status = "approved", startsOn = "not a date").eligibleOn(day))
        assertTrue(big.copy(status = "approved", startsOn = day.toString()).eligibleOn(day))
        assertTrue(big.copy(status = "approved").eligibleOn(day))
        for (status in listOf("applied", "declined", "undone")) {
            assertFalse(small.copy(status = status).eligibleOn(day))
        }
        assertFalse(small.copy(changeId = "cs").eligibleOn(day))
    }

    @Test
    fun proposalFailureDoesNotStopLaterItemsButCancellationPropagates() {
        val applied = listOf("first", "broken", "last").mapNotNull { id ->
            tryProposal {
                check(id != "broken")
                id
            }
        }
        assertEquals(listOf("first", "last"), applied)
        assertFailsWith<CancellationException> { tryProposal { throw CancellationException("cancelled") } }
    }

    @Test
    fun undoNeverWritesOverACardThatCantBeRead() {
        val store = InMemoryStore()
        val clock = FixedClock(FixedClock(0).at(LocalDate.of(2026, 12, 12), java.time.LocalTime.of(20, 0)))
        val b = repoBehaviour()
        val s = UserSettings()
        val e = CompanionEngine(store, Router(FakeClient { _, _ -> "{}" }, store, { b }, { s }, clock), { b }, { s }, clock, kotlin.random.Random(7))
        val unreadable = """{"name": "Asha", "voice": "not an object""""
        store.put(CompanionEngine.KEY_CHARACTER, unreadable)
        // An edit that cleared personality: its "after" equals the blank card's default, so a restore onto the blank
        // that character() hands out would otherwise go through and write a near-blank card over Asha.
        val patch = CardPatch(card("personality" to "Warm"), card("personality" to ""))
        store.putRecord(Evolution.K_CHANGE, "cs1", lenientJson.encodeToString(ChangeSet.serializer(),
            ChangeSet("cs1", 5, "Studio edit", "studio", lines = listOf("personality changed"), cardPatch = patch)))
        val result = e.evolution.undoWithResult("cs1")
        assertEquals(unreadable, store.get(CompanionEngine.KEY_CHARACTER), "the unreadable card is left exactly as it was")
        assertEquals(setOf("personality"), result.skippedFields)
        assertTrue(e.storedCardUnreadable())
    }
}
