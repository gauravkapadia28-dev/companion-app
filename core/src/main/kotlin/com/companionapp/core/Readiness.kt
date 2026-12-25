package com.companionapp.core

/**
 * Round 4, A1: one readiness decision derived from the current storage and restore state. Recovery is a
 * hard generation boundary: while a hard state ([StoreUnverified], [CorruptCard], [UnsupportedVersion]
 * or [PendingReview])
 * holds, no pending turn may be recovered or mutated, no work may be scheduled or executed, and nothing
 * may dispatch to a provider. A key check explicitly requested during healthy setup is unaffected; this
 * only gates work and dispatch.
 *
 * The states are distinguished on purpose:
 *  - [StoreUnverified]: an interrupted/unverifiable restore still holds the store quarantined (or this
 *    engine belongs to an older store generation). The live store is never opened to test readiness.
 *  - [CorruptCard]: a card is persisted but cannot be decoded. Nothing may silently deserialize it into
 *    a default person and nothing may write over it.
 *  - [UnsupportedVersion]: the card's explicit data version is newer or malformed. The saved bytes stay
 *    untouched and the reason remains available for recovery.
 *  - [MigrationFailed]: a supported conversion failed. Ordinary work stays held until a deliberate retry.
 *  - [PendingReview]: restored data with unresolved provider work. Only an explicit Review retry or
 *    discard may proceed; nothing replays automatically.
 *  - [AbsentSetup]: no saved person and no real draft. The established blank-companion path for a fresh
 *    install stays as it is (nothing is corrupt or pending); routing sends the owner to Welcome/Draft.
 *  - [Ready]: a readable person; normal scheduling and dispatch.
 */
sealed interface Readiness {
    data object StoreUnverified : Readiness
    data object CorruptCard : Readiness
    data class UnsupportedVersion(val reason: CardMigration.UnsupportedReason, val marker: String?) : Readiness
    data class MigrationFailed(val reason: String) : Readiness
    data object PendingReview : Readiness
    data object AbsentSetup : Readiness
    data object Ready : Readiness

    /**
     * The hard generation boundary (A1): a corrupt persisted card, a quarantined/unverified store and a
     * pending review block recovering or mutating a pending turn, scheduling, executing and dispatch.
     * [AbsentSetup] keeps the established blank-companion path for a fresh install (no person yet,
     * nothing corrupt, quarantined or pending), and [Ready] is a readable person. The states are always
     * distinguished so routing and the recovery UI can tell them apart.
     */
    val allowsWork: Boolean get() = this == Ready || this == AbsentSetup

    companion object {
        /**
         * A monotonic store generation bumped whenever the live store is replaced (a committed restore or
         * a reset). Work captured against an older generation is dropped instead of running on new data.
         */
        const val KEY_STORE_GENERATION = "readiness.store_generation"

        fun storeGeneration(store: Store): Long = store.get(KEY_STORE_GENERATION)?.toLongOrNull() ?: 0L

        /** The restore boundary: everything started against the old generation is now late. */
        fun bumpStoreGeneration(store: Store): Long {
            val next = storeGeneration(store) + 1
            store.put(KEY_STORE_GENERATION, next.toString())
            return next
        }

        /** The one decision from current storage and restore state. Order is fixed and total. */
        fun decide(
            restoreBlocked: Boolean,
            hasStoredCard: Boolean,
            cardUnreadable: Boolean,
            reviewPending: Boolean,
            unsupported: UnsupportedVersion? = null,
            migrationFailed: MigrationFailed? = null,
        ): Readiness = when {
            restoreBlocked -> StoreUnverified
            hasStoredCard && cardUnreadable -> CorruptCard
            migrationFailed != null -> migrationFailed
            unsupported != null -> unsupported
            reviewPending -> PendingReview
            hasStoredCard -> Ready
            else -> AbsentSetup
        }
    }
}