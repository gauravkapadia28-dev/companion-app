package com.companionapp.core

/** What opening the app does first, shared by the process start-up and the screens. */
object Startup {
    enum class Step {
        /** A restore was interrupted: finish it before touching the live store. */
        RECOVER_RESTORE,
        /** The save can't be opened as it is (unreadable, unsupported or a failed update): change nothing. */
        HOLD,
        /** An older save is updated before anything else, including a pending review. */
        CONVERT,
        /** Restored work waits for the person before anything resumes. */
        REVIEW,
        OPEN,
    }

    fun firstStep(
        readiness: Readiness,
        profile: CardMigration.ProfileDecision,
        reviewPending: Boolean,
        restoreInterrupted: Boolean,
    ): Step = when {
        restoreInterrupted || readiness is Readiness.StoreUnverified -> Step.RECOVER_RESTORE
        readiness is Readiness.CorruptCard || readiness is Readiness.UnsupportedVersion ||
            readiness is Readiness.MigrationFailed -> Step.HOLD
        profile is CardMigration.ProfileDecision.Unreadable ||
            profile is CardMigration.ProfileDecision.Unsupported -> Step.HOLD
        profile is CardMigration.ProfileDecision.Legacy -> Step.CONVERT
        reviewPending || readiness is Readiness.PendingReview -> Step.REVIEW
        else -> Step.OPEN
    }

    /** What became of the open store when an interrupted restore was retried. */
    sealed interface Handover {
        /** The store was, or may have been, closed: only a fresh start may open it again. */
        data object Restart : Handover
        /** Nothing was closed, so the running app can carry on showing recovery. */
        data class KeptOpen(val reason: String) : Handover
    }

    /** Stops background work, closes the store and runs recovery. Waits without blocking the caller's thread. */
    suspend fun handOver(jobs: BackgroundJobs, quiet: () -> Unit, close: () -> Unit, recover: () -> Unit): Handover {
        var closing = false
        return try {
            jobs.stopForRestore {
                quiet()
                closing = true
                close()
                recover()
            }
            Handover.Restart
        } catch (failure: Throwable) {
            if (closing) Handover.Restart
            else Handover.KeptOpen(failure.message ?: "The live store could not be closed for recovery.")
        }
    }
}

/**
 * One process's start-up: updating older data, then the steps that follow it. [afterUpdate] runs exactly once,
 * whether the first attempt succeeded or a later Retry did.
 */
class StartupRun(
    private val engine: CompanionEngine,
    private val store: Store,
    private val restoreInterrupted: () -> Boolean,
    private val onFailure: (Throwable) -> Unit = {},
    private val afterUpdate: () -> Unit,
) {
    /** Set when updating the saved data failed; only [retry] clears it. */
    var migrationProblem: String? = null
        private set
    private var resumed = false

    fun step(): Startup.Step = Startup.firstStep(
        migrationProblem?.let { Readiness.MigrationFailed(it) } ?: engine.readiness(),
        engine.storedProfile(),
        Entry.reviewPending(store),
        restoreInterrupted(),
    )

    fun convert() {
        if (step() == Startup.Step.RECOVER_RESTORE || step() == Startup.Step.HOLD) return
        try {
            engine.translateOldRoutine()
            engine.migrateData()
        } catch (failure: Throwable) {
            migrationProblem = failure.message ?: "The data conversion failed."
            onFailure(failure)
        }
    }

    fun resume() {
        if (resumed || migrationProblem != null || !engine.readiness().allowsWork) return
        afterUpdate()
        resumed = true
    }

    fun retry() {
        migrationProblem = null
        convert()
        resume()
    }
}
