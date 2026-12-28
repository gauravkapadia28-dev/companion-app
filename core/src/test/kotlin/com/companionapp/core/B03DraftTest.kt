package com.companionapp.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** B03.2: private draft writes and recovery never confuse visible words with durable or conflicting values. */
class B03DraftTest {
    @Test fun failedPrivateWriteRetriesWithoutAnotherSubmitAndKeepsPartialCopyDistinct() {
        val attempts = mutableListOf<String>()
        var durable = "old draft"
        var fail = true
        val visible = "We're flatmates"
        val writer = DraftWriter<String>({ value ->
            attempts += value
            if (fail) {
                durable = value.take(5)
                throw IllegalStateException("disk full")
            }
            durable = value
        }, maxDelayMs = 1_000)
        try {
            writer.submit(visible, typing = false)
            // A flush after a fast failure would already retry the retained snapshot.
            assertTrue(writer.awaitWrites(1, timeoutMs = 10_000))
            assertEquals(listOf(visible), attempts)
            assertEquals("We're", durable, "the shorter durable copy is distinguishable from the visible input")
            assertEquals("We're flatmates", visible, "the open editor still owns the full visible input")
            assertTrue(durable != visible)
            assertNotNull(writer.lastError)

            fail = false
            writer.flush()
            assertEquals(listOf(visible, visible), attempts)
            assertEquals(visible, durable)
            assertNull(writer.lastError)
        } finally {
            writer.close()
        }
    }

    @Test fun independentSavedEditIsCarriedIntoTheRecoveredDraft() {
        val base = CharacterCard(name = "Mira", pronouns = "she/her", relationship = "close friend")
        val owner = EditingDraft("person-1", base)
        owner.set(base.copy(relationship = "flatmates"))
        val snapshot = owner.snapshot(savedAt = 123)
        val savedElsewhere = base.copy(pronouns = "they/them")
        val reopened = EditingDraft("person-1", savedElsewhere)

        assertTrue(reopened.restore(snapshot))
        assertEquals("they/them", reopened.card.pronouns)
        assertEquals("flatmates", reopened.card.relationship)
        assertEquals(savedElsewhere, reopened.base)
        assertTrue(reopened.dirty)
        assertTrue(reopened.restoreConflicts.isEmpty())
        assertTrue(reopened.revision > snapshot.revision)
    }

    @Test fun missingDefaultFieldsDoNotBecomeFalseConflicts() {
        val snapshot = WhoDraft(
            personKey = "person-1", visitId = "visit-1", revision = 4,
            base = """{"name":"Mira","relationship":"close friend"}""",
            card = """{"name":"Mira","relationship":"flatmates","city":"Pune"}""",
        )
        val current = CharacterCard(name = "Mira", pronouns = "they/them", relationship = "neighbours")
        val reopened = EditingDraft("person-1", current)

        assertFalse(reopened.restore(snapshot))
        assertEquals(setOf("relationship"), reopened.restoreConflicts)
    }

    @Test fun overlappingSavedEditIsReportedAndNeverOverwritten() {
        val base = CharacterCard(name = "Mira", pronouns = "she/her", relationship = "close friend")
        val owner = EditingDraft("person-1", base)
        owner.set(base.copy(relationship = "flatmates", city = "Pune"))
        val snapshot = owner.snapshot()
        val savedElsewhere = base.copy(pronouns = "they/them", relationship = "neighbours")
        val reopened = EditingDraft("person-1", savedElsewhere)

        assertFalse(reopened.restore(snapshot))
        assertEquals(setOf("relationship"), reopened.restoreConflicts)
        assertEquals("flatmates", reopened.card.relationship, "the proposed words remain visible for review")
        assertEquals("they/them", reopened.card.pronouns, "independent saved edits are carried forward")
        assertEquals("Pune", reopened.card.city)
        assertEquals(savedElsewhere, reopened.base)

        assertTrue(reopened.keepSaved(setOf("relationship")))
        assertEquals("neighbours", reopened.card.relationship)
        assertEquals("they/them", reopened.card.pronouns)
        assertEquals("Pune", reopened.card.city, "independent private edits remain")
        assertTrue(reopened.restoreConflicts.isEmpty())
    }
}
