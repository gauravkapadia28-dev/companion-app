package com.companionapp.core

import kotlinx.coroutines.CancellationException

/**
 * Round 4, A-D3 (D7): validates a candidate key before it replaces the working one.
 *
 * The candidate is checked with an explicit probe (see `Router.checkCandidate`) and only promoted when
 * it is the latest matching attempt, its check succeeded, and the durable save reported success. A
 * failed, offline, cancelled, stale or abandoned attempt leaves the working key and the unsent composer
 * exactly as they were. The coordinator keeps no secret in saved state, reports or logs: an [Attempt]
 * prints only its number, and no outcome carries the candidate.
 */
class KeyPromotion(
    private val check: suspend (String) -> KeyCheck,
    /** Durable write of the active key; succeeds only once the value is persisted. */
    private val write: (String?) -> Boolean,
    /** Reads the currently working key, restored if a promotion write fails. */
    private val read: () -> String? = { null },
    /** What the check would replace. If it changes during a check, that check no longer promotes. */
    private val current: () -> Any? = { null },
) {
    /** One validation attempt. Deliberately not a data class: its default text never shows the candidate. */
    class Attempt internal constructor(val id: Long, internal val candidate: String, internal val replaces: Any? = null) {
        override fun toString(): String = "KeyAttempt#$id"
        override fun equals(other: Any?): Boolean = other is Attempt && other.id == id
        override fun hashCode(): Int = id.hashCode()
    }

    sealed interface Outcome {
        /** The candidate verified and was durably saved; it is now the working key. */
        data class Promoted(val attempt: Attempt, val check: KeyCheck) : Outcome
        /** The check refused the candidate (bad key, no credit, offline, unsure, no key); nothing changed. */
        data class Refused(val attempt: Attempt, val check: KeyCheck) : Outcome
        /** A newer attempt superseded this one before promotion; nothing changed. */
        data class Stale(val attempt: Attempt, val check: KeyCheck) : Outcome
        /** The candidate verified, but the durable save failed; the previous key was restored/kept. */
        data class SaveFailed(val attempt: Attempt, val check: KeyCheck) : Outcome
        /** The attempt was abandoned before completion; nothing changed. */
        data class Abandoned(val attempt: Attempt) : Outcome
    }

    private val lock = Any()
    private var latestId = 0L
    private val abandonedIds = mutableSetOf<Long>()

    /** Starts a new attempt; it becomes the only one allowed to promote from now on. */
    fun begin(candidate: String): Attempt {
        val trimmed = candidate.trim()
        val id = synchronized(lock) { ++latestId }
        return Attempt(id, trimmed, current())
    }

    /** Marks [attempt] abandoned (the owner cancelled or left): a late completion promotes nothing. */
    fun abandon(attempt: Attempt) {
        synchronized(lock) { if (attempt.id == latestId) abandonedIds += attempt.id }
    }

    /** Begins and completes one candidate check. Convenience for the keys screen and first-run key step. */
    suspend fun attempt(candidate: String): Outcome = complete(begin(candidate))

    /**
     * Runs the check for [attempt] and promotes only when it is still the latest live attempt, the
     * check returned [KeyCheck.KeyOk], and the durable write succeeded. Cancellation propagates after
     * leaving the working key untouched; it never promotes.
     */
    suspend fun complete(attempt: Attempt): Outcome {
        if (synchronized(lock) { attempt.id in abandonedIds }) return Outcome.Abandoned(attempt)
        val result = try {
            check(attempt.candidate)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // A check that threw is unsure, never a promotion; the message never includes the candidate.
            KeyCheck.Unsure("The key check couldn't finish (${e.message ?: "no reason given"}).")
        }
        return synchronized(lock) {
            if (attempt.id in abandonedIds) return@synchronized Outcome.Abandoned(attempt)
            if (attempt.id != latestId || attempt.replaces != current()) return@synchronized Outcome.Stale(attempt, result)
            if (result !is KeyCheck.KeyOk) return@synchronized Outcome.Refused(attempt, result)
            val previous = runCatching { read() }.getOrNull()
            val saved = try {
                write(attempt.candidate)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                false
            }
            if (!saved) {
                // A failed write never leaves the candidate active; put the working key back if needed.
                runCatching { write(previous) }
                Outcome.SaveFailed(attempt, result)
            } else {
                Outcome.Promoted(attempt, result)
            }
        }
    }
}
