package com.companionapp.core

import kotlinx.coroutines.test.runTest
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/** B03.3: publication, History and private-copy retirement share one transaction and one retry identity. */
class B03PublishTest {
    private fun engine(store: Store = InMemoryStore()): CompanionEngine {
        val clock = FixedClock(0)
        val b = repoBehaviour()
        val settings = UserSettings(slipOneIn = 0.0, pacing = false, outreach = false, web = false)
        val client = FakeClient { _, _ -> """{"effects":[]}""" }
        val e = CompanionEngine(store, Router(client, store, { b }, { settings }, clock), { b }, { settings }, clock, Random(5))
        e.saveCharacter(CharacterCard(name = "Mira", relationship = "close friend", pronouns = "she/her"))
        return e
    }

    private suspend fun draft(e: CompanionEngine, value: String = "flatmates") =
        assertNotNull(e.evolution.draftFromEdits(mapOf("relationship" to value), "Edited in Who they are"))

    private fun seedPrivate(store: Store) {
        store.put(WhoDraftStore.key("person-1"), "private draft")
        PickerNavigation.write(store, PickerNavigation(field = "relationship", query = "flat"))
    }

    private fun assertPrivatePresent(store: Store, message: String = "private copy remains") {
        assertEquals("private draft", store.get(WhoDraftStore.key("person-1")), message)
        assertEquals("flat", PickerNavigation.read(store, "relationship").query, message)
    }

    private fun assertPrivateCleared(store: Store) {
        assertTrue(store.kvKeys(WhoDraftStore.KEY_PREFIX).isEmpty())
        assertTrue(store.kvKeys(PickerNavigation.KEY_PREFIX).isEmpty())
    }

    private fun retire(store: Store) {
        WhoDraftStore.clearAll(store)
        PickerNavigation.clearAll(store)
    }

    @Test fun failureAfterHistoryRollsBackAndEditedDraftCanRetry() = runTest {
        val store = InMemoryStore()
        val e = engine(store)
        val before = e.character()
        val d = draft(e)
        seedPrivate(store)
        var failRetirement = true

        val failed = runCatching {
            e.evolution.applyDraft(d.id) {
                retire(store)
                if (failRetirement) throw IllegalStateException("private write failed")
            }
        }

        assertTrue(failed.isFailure)
        assertEquals(before, e.character(), "the card write rolls back")
        assertTrue(e.evolution.history().isEmpty(), "the History write rolls back too")
        assertEquals("open", e.evolution.draft(d.id)?.status, "the draft remains available")
        assertPrivatePresent(store, "private-copy writes roll back with publication")

        failRetirement = false
        val revised = assertNotNull(e.evolution.editDraftField(d.id, "relationship", "neighbours"))
        assertEquals("neighbours", revised.edits["relationship"])
        val change = assertNotNull(e.evolution.applyDraft(d.id) { retire(store) })
        assertEquals("neighbours", e.character().relationship)
        assertEquals(listOf(change.id), e.evolution.history().map { it.id })
        assertEquals("applied", e.evolution.draft(d.id)?.status)
        assertEquals(change.id, e.evolution.draft(d.id)?.changeId)
        assertPrivateCleared(store)

        assertEquals(change, e.evolution.applyDraft(d.id) { retire(store) },
            "an exact retry returns the original History entry")
        assertEquals(1, e.evolution.history().size)
    }

    @Test fun lostAcknowledgementRetriesTheOriginalChangeOnce() = runTest {
        val backing = InMemoryStore()
        val store = LostAckStore(backing)
        val e = engine(store)
        val d = draft(e)
        seedPrivate(store)
        store.loseAck = true

        val failed = runCatching { e.evolution.applyDraft(d.id) { retire(store) } }
        assertTrue(failed.isFailure, "the caller loses the success response")
        val committed = assertNotNull(e.evolution.history().singleOrNull())
        assertEquals("flatmates", e.character().relationship)
        assertEquals("applied", e.evolution.draft(d.id)?.status)
        assertPrivateCleared(store)

        val retry = assertNotNull(e.evolution.applyDraft(d.id) { retire(store) })
        assertEquals(committed.id, retry.id)
        assertEquals(1, e.evolution.history().size, "retry does not publish a second change")
        assertEquals("flatmates", e.character().relationship)
    }

    @Test fun failedDropLeavesTheDraftAndPrivateCopyRecoverable() = runTest {
        val store = InMemoryStore()
        val e = engine(store)
        val before = e.character()
        val d = draft(e)
        seedPrivate(store)
        var failRetirement = true

        val failed = runCatching {
            e.evolution.dropDraft(d.id) {
                retire(store)
                if (failRetirement) throw IllegalStateException("discard failed")
            }
        }

        assertTrue(failed.isFailure)
        assertEquals("open", e.evolution.draft(d.id)?.status)
        assertPrivatePresent(store)
        assertEquals(before, e.character())
        assertTrue(e.evolution.history().isEmpty())

        failRetirement = false
        e.evolution.dropDraft(d.id) { retire(store) }
        assertEquals("dropped", e.evolution.draft(d.id)?.status)
        assertPrivateCleared(store)
        assertEquals(before, e.character())
        assertTrue(e.evolution.history().isEmpty())
    }

    /** Throws after the outer transaction commits, simulating a lost response without rolling back. */
    private class LostAckStore(private val backing: InMemoryStore) : Store by backing {
        var loseAck = false
        private var depth = 0

        override fun <T> transaction(block: () -> T): T {
            val outer = depth++ == 0
            try {
                val result = backing.transaction(block)
                if (outer && loseAck) {
                    loseAck = false
                    throw IllegalStateException("lost acknowledgement")
                }
                return result
            } finally {
                depth--
            }
        }
    }
}
