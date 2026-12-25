package com.companionapp.core

import kotlinx.coroutines.test.runTest
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** B03.4: cancellation closes only its own visit and cannot be undone by a late write. */
class B03CancelTest {
    private fun snapshot(person: String, visit: String, revision: Long, relationship: String = "flatmates") = WhoDraft(
        personKey = person, visitId = visit, revision = revision,
        card = EditingDraft.cardJson(CharacterCard(name = "Mira", relationship = relationship)),
        base = EditingDraft.cardJson(CharacterCard(name = "Mira", relationship = "close friend")),
    )

    private fun engine(store: Store): CompanionEngine {
        val clock = FixedClock(0)
        val b = repoBehaviour()
        val settings = UserSettings(slipOneIn = 0.0, pacing = false, outreach = false, web = false)
        val client = FakeClient { _, _ -> """{"effects":[]}""" }
        val e = CompanionEngine(store, Router(client, store, { b }, { settings }, clock), { b }, { settings }, clock, Random(5))
        e.saveCharacter(CharacterCard(name = "Mira", relationship = "close friend"))
        return e
    }

    @Test fun closedVisitRejectsLateWriteAndAllowsOnlyExplicitNewVisit() {
        val store = InMemoryStore()
        val old = snapshot("person-1", "visit-old", 1)
        assertTrue(WhoDraftStore.write(store, old))
        assertTrue(WhoDraftStore.close(store, old))
        assertNull(WhoDraftStore.read(store, "person-1"))

        assertFalse(WhoDraftStore.write(store, old), "a queued old snapshot cannot recreate the draft")
        val writer = DraftWriter<WhoDraft>({ snap -> WhoDraftStore.write(store, snap) })
        try {
            writer.submit(old, typing = false)
            writer.flush()
        } finally {
            writer.close()
        }
        assertNull(WhoDraftStore.read(store, "person-1"), "the real writer cannot revive a closed visit")
        assertFalse(WhoDraftStore.start(store, old), "the closed visit cannot reopen itself")
        val new = snapshot("person-1", "visit-new", 1, "neighbours")
        assertTrue(WhoDraftStore.start(store, new), "a deliberate new visit replaces the tombstone")
        assertTrue(WhoDraftStore.write(store, new.copy(revision = 2)))
        assertFalse(WhoDraftStore.write(store, old))
        assertEquals("visit-new", WhoDraftStore.read(store, "person-1")?.visitId)
        assertEquals(2, WhoDraftStore.read(store, "person-1")?.revision)
    }

    @Test fun closeByVisitPreservesUnrelatedDraftAndRejectsChangedRevision() {
        val store = InMemoryStore()
        val first = snapshot("person-1", "visit-1", 3)
        val second = snapshot("person-2", "visit-2", 7, "neighbours")
        assertTrue(WhoDraftStore.write(store, first))
        assertTrue(WhoDraftStore.write(store, second))

        assertFalse(WhoDraftStore.closeByVisit(store, "visit-1", 2), "a changed input needs a fresh comparison")
        assertNotNull(WhoDraftStore.read(store, "person-1"))
        assertNotNull(WhoDraftStore.read(store, "person-2"))
        assertTrue(WhoDraftStore.closeByVisit(store, "visit-1", 3))
        assertNull(WhoDraftStore.read(store, "person-1"))
        assertEquals(second, WhoDraftStore.read(store, "person-2"), "unrelated work stays intact")
        assertFalse(WhoDraftStore.write(store, first))
        assertTrue(WhoDraftStore.closeByVisit(store, "visit-1", 3), "retirement is idempotent for the closed visit")
        assertFalse(WhoDraftStore.closeByVisit(store, "missing", 1))
    }

    @Test fun dropLinkedReviewIsAtomicAndScoped() = runTest {
        val store = InMemoryStore()
        val e = engine(store)
        val before = e.character()
        val owner = EditingDraft("person-1", before, visitId = "visit-1")
        owner.set(before.copy(relationship = "flatmates"))
        val privateDraft = owner.snapshot()
        assertTrue(WhoDraftStore.write(store, privateDraft))
        val unrelated = snapshot("person-2", "visit-2", 7, "neighbours")
        assertTrue(WhoDraftStore.write(store, unrelated))
        val review = assertNotNull(e.evolution.draftFromEdits(
            mapOf("relationship" to "flatmates"), editId = "visit-1", editRevision = privateDraft.revision,
        ))
        val dependent = assertNotNull(e.evolution.draftFromEdits(
            mapOf("relationship" to "neighbours"), editId = "visit-1", editRevision = privateDraft.revision,
        ))
        val unrelatedReview = assertNotNull(e.evolution.draftFromEdits(
            mapOf("relationship" to "neighbours"), editId = "visit-2", editRevision = 7,
        ))

        val failed = runCatching {
            e.evolution.dropDraft(review.id) {
                check(WhoDraftStore.closeByVisit(store, "visit-1", privateDraft.revision + 1))
            }
        }
        assertTrue(failed.isFailure)
        assertEquals("open", e.evolution.draft(review.id)?.status, "failed discard is rolled back")
        assertEquals("open", e.evolution.draft(dependent.id)?.status)
        assertEquals("open", e.evolution.draft(unrelatedReview.id)?.status)
        assertNotNull(WhoDraftStore.read(store, "person-1"), "the original private draft remains recoverable")

        e.evolution.dropDraft(review.id) {
            check(WhoDraftStore.closeByVisit(store, "visit-1", privateDraft.revision))
        }
        assertEquals("dropped", e.evolution.draft(review.id)?.status)
        assertEquals("dropped", e.evolution.draft(dependent.id)?.status, "dependent reviews close with the edit")
        assertEquals("open", e.evolution.draft(unrelatedReview.id)?.status, "another visit's review stays open")
        assertNull(WhoDraftStore.read(store, "person-1"))
        assertEquals(unrelated, WhoDraftStore.read(store, "person-2"))
        assertEquals(before, e.character())
        assertTrue(e.evolution.history().isEmpty(), "Cancel publishes no History entry")
        assertFalse(WhoDraftStore.write(store, privateDraft), "a late write cannot revive the cancelled edit")
    }

    @Test fun appliedRetryDoesNotClearNewerVisit() = runTest {
        val store = InMemoryStore()
        val e = engine(store)
        val before = e.character()
        val owner = EditingDraft("person-1", before, visitId = "visit-1")
        owner.set(before.copy(relationship = "flatmates"))
        val privateDraft = owner.snapshot()
        assertTrue(WhoDraftStore.write(store, privateDraft))
        val review = assertNotNull(e.evolution.draftFromEdits(
            mapOf("relationship" to "flatmates"), editId = "visit-1", editRevision = privateDraft.revision,
        ))
        val change = assertNotNull(e.evolution.applyDraft(review.id) {
            check(WhoDraftStore.closeByVisit(store, "visit-1", privateDraft.revision))
        })
        val newer = snapshot("person-1", "visit-new", 1, "neighbours")
        assertTrue(WhoDraftStore.start(store, newer))

        val retry = assertNotNull(e.evolution.applyDraft(review.id) {
            check(WhoDraftStore.closeByVisit(store, "visit-1", privateDraft.revision))
        })

        assertEquals(change.id, retry.id)
        assertEquals(1, e.evolution.history().size)
        assertEquals("visit-new", WhoDraftStore.read(store, "person-1")?.visitId,
            "replay reads the old outcome without touching the new edit")
    }

    @Test fun staleReviewCannotBePersisted() = runTest {
        val store = InMemoryStore()
        val e = engine(store)
        val before = e.character()

        val result = e.evolution.draftFromEdits(mapOf("relationship" to "flatmates"), isCurrent = { false })

        assertNull(result)
        assertTrue(e.evolution.drafts().isEmpty(), "a stale completion creates no dependent review")
        assertEquals(before, e.character())
        assertTrue(e.evolution.history().isEmpty())
    }
}
