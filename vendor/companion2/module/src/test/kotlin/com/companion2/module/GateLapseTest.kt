package com.companion2.module

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class GateLapseTest {

    @Test
    fun forwardJumpAcrossLapseCloses() {
        val store = InMemoryModuleStore()
        var now = 0L
        val gate = AdultGate(store.gateStorage) { now }
        gate.confirmAdult()
        now += AdultGate.OPEN_FOR_MS - 1
        assertTrue(gate.isOpen(now))
        now += 2 // past the inclusive 30-day window
        assertFalse(gate.isOpen(now))
    }

    @Test
    fun forwardJumpAcrossLapseThenBackwardNeverReopens() {
        val store = InMemoryModuleStore()
        var now = 0L
        val gate = AdultGate(store.gateStorage) { now }
        gate.confirmAdult()
        now += AdultGate.OPEN_FOR_MS + 1
        assertFalse(gate.isOpen(now))
        now -= AdultGate.OPEN_FOR_MS - 1
        assertFalse(gate.isOpen(now))
    }

    @Test
    fun backwardJumpToBeforeConfirmationAfterLapseNeverReopens() {
        val store = InMemoryModuleStore()
        var now = 0L
        val gate = AdultGate(store.gateStorage) { now }
        gate.confirmAdult()
        now = AdultGate.OPEN_FOR_MS + 1
        assertFalse(gate.isOpen(now))
        // A backward clock jump to before the confirmation must not un-lapse the gate.
        now = -1000L
        assertFalse(gate.isOpen(now))
    }

    @Test
    fun closedGateNeverTouchesSnapshotProvider() {
        val store = InMemoryModuleStore()
        val port = FakePort()
        var now = 0L
        val gate = AdultGate(store.gateStorage) { now }
        gate.confirmAdult()
        val manager = SessionManager(
            port = port,
            store = store,
            gate = gate,
            prompts = PromptPack { null },
            model = FakeModel(),
            clock = { now },
            variantId = store.createVariant(label = null, policy = OutboundBoundary.Policy.SEALED, at = 0).variantId
        )
        manager.enter()
        assertEquals(1, port.snapshotCount)
        now += AdultGate.OPEN_FOR_MS + 1
        assertFalse(gate.isOpen(now))
        assertFailsWith<IllegalStateException> { manager.enter() }
        assertEquals(1, port.snapshotCount)
    }
}