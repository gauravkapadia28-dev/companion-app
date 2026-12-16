package com.companion2.module

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class GateTest {

    private val store = InMemoryModuleStore()

    private fun gate(now: () -> Long) = AdultGate(store.gateStorage, now)

    private val hour = 60L * 60 * 1000
    private val day = 24 * hour

    @Test
    fun singleConfirmationOpensImmediately() {
        var now = 1000L
        val g = gate { now }
        assertFalse(g.isOpen())
        g.confirmAdult()
        assertTrue(g.isOpen())
    }

    @Test
    fun secondConfirmationIsHarmless() {
        var now = 1000L
        val g = gate { now }
        g.confirmAdult()
        now += hour
        g.confirmAdult()
        assertTrue(g.isOpen())
    }

    @Test
    fun unlockDelegatesToSingleConfirmation() {
        var now = 1000L
        val g = gate { now }
        assertTrue(g.unlock())
        assertTrue(g.isOpen())
    }

    @Test
    fun openLapsesAfterThirtyDays() {
        var now = 0L
        val g = gate { now }
        g.confirmAdult()
        assertTrue(g.isOpen(AdultGate.OPEN_FOR_MS))
        assertFalse(g.isOpen(AdultGate.OPEN_FOR_MS + 1))
    }

    @Test
    fun lapseIsPersisted() {
        var now = 0L
        val g = gate { now }
        g.confirmAdult()
        assertFalse(g.isOpen(AdultGate.OPEN_FOR_MS + 1))
        assertEquals(
            (AdultGate.OPEN_FOR_MS + 1).toString(),
            store.gateStorage.get(AdultGate.KEY_LAPSED_AT)
        )
    }

    @Test
    fun afterLapseRequiresFreshConfirmation() {
        var now = 0L
        val g = gate { now }
        g.confirmAdult()
        now = AdultGate.OPEN_FOR_MS + 1
        assertFalse(g.isOpen())
        // Still closed on repeated checks: no stored state may re-open it.
        assertFalse(g.isOpen())
        g.confirmAdult()
        assertTrue(g.isOpen())
    }

    @Test
    fun lockClearsEverything() {
        var now = 0L
        val g = gate { now }
        g.confirmAdult()
        assertTrue(g.isOpen())
        g.lock()
        assertFalse(g.isOpen())
        assertNull(store.gateStorage.get(AdultGate.KEY_CONFIRMED_AT))
        assertNull(store.gateStorage.get(AdultGate.KEY_LAPSED_AT))
    }

    @Test
    fun requireOpenExplainsItself() {
        val g = gate { 0L }
        try {
            g.requireOpen()
            assertTrue(false, "should have thrown")
        } catch (e: IllegalStateException) {
            assertTrue(e.message!!.contains("locked"))
        }
        assertNull(store.gateStorage.get(AdultGate.KEY_CONFIRMED_AT))
    }

    @Test
    fun migrationClearsOldRitualState() {
        val storage = PersistentGateStorage()
        storage.put(AdultGate.KEY_FIRST_CONFIRMED, "1000")
        storage.put(AdultGate.KEY_UNLOCKED_AT, "1000")
        val g = AdultGate(storage) { 1000L }
        assertNull(storage.get(AdultGate.KEY_FIRST_CONFIRMED))
        assertNull(storage.get(AdultGate.KEY_UNLOCKED_AT))
        assertFalse(g.isOpen())
        g.confirmAdult()
        assertTrue(g.isOpen())
    }

    @Test
    fun restartPreservesOpenState() {
        val storage = PersistentGateStorage()
        var now = 0L
        AdultGate(storage) { now }.confirmAdult()
        val restarted = AdultGate(storage) { now }
        assertTrue(restarted.isOpen())
    }

    @Test
    fun restartPreservesLapsedStateAndRequiresFreshConfirmation() {
        val storage = PersistentGateStorage()
        var now = 0L
        val first = AdultGate(storage) { now }
        first.confirmAdult()
        now = AdultGate.OPEN_FOR_MS + 1
        assertFalse(first.isOpen())
        val restarted = AdultGate(storage) { now }
        assertFalse(restarted.isOpen())
        restarted.confirmAdult()
        assertTrue(restarted.isOpen())
    }
}

/**
 * A fake-persistent [GateStorage] that survives across [AdultGate] instances within a test, so
 * restart/lapse regressions are actually catchable (the in-memory module store resets on every
 * construction).
 */
internal class PersistentGateStorage : GateStorage {
    private val kv = mutableMapOf<String, String>()

    @Synchronized override fun get(key: String): String? = kv[key]
    @Synchronized override fun put(key: String, value: String?) {
        if (value == null) kv.remove(key) else kv[key] = value
    }
}