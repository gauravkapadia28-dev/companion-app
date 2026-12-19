package com.companionapp.core

import java.time.LocalDate
import java.time.LocalTime
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Round 4, A1.2: unresolved work in a restored database is offered as Review pending message. */
class EntryReviewTest {
    private val now = FixedClock(0).at(LocalDate.of(2026, 12, 14), LocalTime.of(10, 0))
    private fun engine(store: InMemoryStore): CompanionEngine {
        val b = repoBehaviour()
        val clock = FixedClock(now)
        val router = Router(FakeClient { _, _ -> error("no provider call in this test") }, store, { b }, { UserSettings() }, clock)
        return CompanionEngine(store, router, { b }, { UserSettings() }, clock, Random(1))
    }

    @Test fun aRestoredUnansweredMessageIsMarkedForReviewAndNeverReplayedAutomatically() {
        val store = InMemoryStore()
        val e = engine(store)
        e.saveCharacter(CharacterCard(name = "Mira"))
        e.receiveUserMessage("are you there?")
        assertTrue(e.unresolvedWork())
        Entry.markReviewPending(store)
        assertTrue(e.reviewPending())
        // Startup after a restore does not call recoverPendingWork for this database; the marker stays.
        assertNotNull(store.get(CompanionEngine.KEY_DUE))
        assertTrue(e.reviewPending())
    }

    @Test fun retryResolvesTheInterruptedTurnAndClearsTheReviewMarker() {
        val store = InMemoryStore()
        val e = engine(store)
        e.saveCharacter(CharacterCard(name = "Mira"))
        e.receiveUserMessage("are you there?")
        val turn = store.addMessage(Message(role = Role.USER, text = "one more", createdAt = now))
        store.put(CompanionEngine.KEY_PENDING_TURN, PendingTurn(7L, now, turn, null).encode())
        Entry.markReviewPending(store)
        val due = e.retryPendingReview()
        assertEquals(now, due, "the interrupted turn is due again now")
        assertFalse(e.reviewPending())
        assertNull(store.get(CompanionEngine.KEY_PENDING_TURN))
        assertEquals(now.toString(), store.get(CompanionEngine.KEY_DUE))
    }

    @Test fun discardClearsEverythingSoNoProviderWorkReplays() {
        val store = InMemoryStore()
        val e = engine(store)
        e.saveCharacter(CharacterCard(name = "Mira"))
        e.receiveUserMessage("are you there?")
        store.put(CompanionEngine.KEY_FORCE, "1")
        store.put(CompanionEngine.KEY_FORCE_TURN, "any")
        store.put(CompanionEngine.KEY_DUE, now.toString())
        Entry.markReviewPending(store)
        e.discardPendingReview()
        assertFalse(e.reviewPending())
        assertNull(store.get(CompanionEngine.KEY_DUE))
        assertNull(store.get(CompanionEngine.KEY_FORCE))
        assertNull(store.get(CompanionEngine.KEY_PENDING_TURN))
        assertFalse(e.unresolvedWork(), "the discarded message is not offered again on the next restart")
        assertNull(e.recoverPendingWork(), "recovery now sees an empty turn")
        assertNull(store.get(CompanionEngine.KEY_DUE), "and schedules nothing")
    }
}
