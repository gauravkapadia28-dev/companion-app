package com.companion2.module

/**
 * Storage for the gate's module-level control state (confirmations, unlock marker).
 * Deliberately separate from [ModuleStore]: gate state is not variant data, so it never
 * takes a variantId and lives in its own namespace (own table in the persistent store).
 */
interface GateStorage {
    fun get(key: String): String?
    fun put(key: String, value: String?)
}

class InMemoryGateStorage : GateStorage {
    private val kv = mutableMapOf<String, String>()

    @Synchronized override fun get(key: String): String? = kv[key]
    @Synchronized override fun put(key: String, value: String?) {
        if (value == null) kv.remove(key) else kv[key] = value
    }
}

/**
 * The gate every session passes through. The module stays locked until the person using the phone
 * has confirmed once that they are an adult and want it unlocked; no snapshot is read and no model
 * call is made while it is locked. The confirmation lives in the module's own store, not the app's.
 *
 * A single confirmation opens the gate immediately and keeps it open for thirty days. After that
 * the gate lapses and a fresh confirmation is required; no stored state can re-open it without one.
 */
class AdultGate(private val store: GateStorage, private val clock: () -> Long) {

    init {
        // Migration from the removed two-confirmation ritual: stale state must never count as a
        // current confirmation, so clear the legacy keys on construction.
        store.put(KEY_FIRST_CONFIRMED, null)
        store.put(KEY_UNLOCKED_AT, null)
    }

    /**
     * Records the single adult confirmation and opens the gate in the same call. Calling it again
     * is harmless: it simply refreshes the confirmation timestamp.
     */
    fun confirmAdult(at: Long = clock()) {
        store.put(KEY_CONFIRMED_AT, at.toString())
        store.put(KEY_LAPSED_AT, null)
    }

    /**
     * Legacy entry point kept for callers that still call [unlock] after [confirmAdult]. It now has
     * the same semantics as [confirmAdult]: a single confirmation opens the gate. Always returns
     * true.
     */
    fun unlock(at: Long = clock()): Boolean {
        confirmAdult(at)
        return true
    }

    fun lock() {
        store.put(KEY_CONFIRMED_AT, null)
        store.put(KEY_FIRST_CONFIRMED, null)
        store.put(KEY_UNLOCKED_AT, null)
        store.put(KEY_LAPSED_AT, null)
    }

    fun isOpen(at: Long = clock()): Boolean {
        if (store.get(KEY_LAPSED_AT) != null) return false
        val confirmedAt = store.get(KEY_CONFIRMED_AT)?.toLongOrNull() ?: return false
        if (at - confirmedAt > OPEN_FOR_MS) {
            // Persist the lapse so a backward clock jump cannot reopen the gate
            // (docs/integration-test-plan.md: backward jumps must not unlock anything).
            store.put(KEY_LAPSED_AT, at.toString())
            return false
        }
        return true
    }

    fun requireOpen(at: Long = clock()) {
        check(isOpen(at)) { "the module is locked; confirm you are an adult and unlock it first" }
    }

    companion object {
        /** The unlock lapses after thirty days and asks for a fresh confirmation. */
        const val OPEN_FOR_MS = 30L * 24 * 60 * 60 * 1000
        const val KEY_CONFIRMED_AT = "gate.confirmedAt"
        /** Legacy key from the removed two-confirmation ritual; cleared on construction. */
        const val KEY_FIRST_CONFIRMED = "gate.firstConfirmedAt"
        /** Legacy key from the removed two-confirmation ritual; cleared on construction. */
        const val KEY_UNLOCKED_AT = "gate.unlockedAt"
        const val KEY_LAPSED_AT = "gate.lapsedAt"
    }
}