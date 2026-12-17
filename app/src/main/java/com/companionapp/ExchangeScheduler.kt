package com.companionapp

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.companionapp.core.CompanionEngine
import com.companionapp.core.ExchangeOutcome
import com.companionapp.core.Message
import com.companionapp.core.Role
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.concurrent.TimeUnit

/**
 * Runs the exchange when it is due. While the app is open a coroutine waits for the exact moment;
 * WorkManager is the backstop that also runs it when the app is closed.
 */
class ExchangeScheduler(private val app: CompanionApp) {
    private var inApp: Job? = null
    private var deleteJob: Job? = null

    fun schedule(dueAt: Long) {
        val delayMs = (dueAt - app.clock.now()).coerceAtLeast(0)
        val req = OneTimeWorkRequestBuilder<ExchangeWorker>()
            .setInitialDelay(delayMs, TimeUnit.MILLISECONDS)
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .build()
        WorkManager.getInstance(app).enqueueUniqueWork(WORK_NAME, ExistingWorkPolicy.REPLACE, req)

        // Only the waiting job is replaced. Once the wait ends, the exchange runs in its own job that a later
        // schedule() never cancels; the Mutex in the engine keeps two exchanges from overlapping.
        inApp?.cancel()
        inApp = app.scope.launch {
            delay(delayMs)
            app.scope.launch { runAndDeliver(app) }
        }
    }

    /** Commits a held delete when its deadline passes; call it right after the engine's holdDelete(). */
    fun scheduleDeleteCommit(deadline: Long) {
        val delayMs = (deadline - app.clock.now()).coerceAtLeast(0) + 50
        deleteJob?.cancel()
        deleteJob = app.scope.launch {
            delay(delayMs)
            // The usual delete path runs when the hold ends; memory capture follows it, as for an edit.
            if (app.engine.commitDueDeletes()) app.memoryScheduler.schedule()
        }
    }

    companion object {
        const val WORK_NAME = "exchange"

        /** Runs a due exchange, then waits for its bubbles to land and notifies if the app is closed. */
        suspend fun runAndDeliver(app: CompanionApp): ExchangeOutcome {
            // A held delete whose deadline has passed goes through before anything is read.
            app.engine.commitDueDeletes()
            val out = app.engine.runDueExchange()
            // The conversation moved on, so the quiet-time capture moves with it.
            if (out !is ExchangeOutcome.NotYet) app.memoryScheduler.schedule()
            when (out) {
                is ExchangeOutcome.NotYet -> app.scheduler.schedule(out.dueAt)
                is ExchangeOutcome.Replied -> {
                    app.noteReply(true)
                    out.nextDueAt?.let { app.scheduler.schedule(it) }
                    deliver(app, out.messages)
                }
                is ExchangeOutcome.Failed -> {
                    if (out.byBehaviour) app.noteReply(false)
                    out.nextDueAt?.let { app.scheduler.schedule(it) }
                }
                ExchangeOutcome.Nothing -> Unit
            }
            return out
        }

        /**
         * Tries the waiting exchange again: a failed retry keeps the engine's retry marker and note, so running
         * the same exchange again answers once and counts nothing twice.
         */
        suspend fun runAgain(app: CompanionApp): ExchangeOutcome {
            app.engine.store.put(CompanionEngine.KEY_DUE, app.clock.now().toString())
            return runAndDeliver(app)
        }

        /**
         * Runs a retry the chat asked for. Its outcome is reported like a due exchange's: a reply that came
         * back (even a retry that ends in move "none") counts as a success for the behaviour rollback check.
         * Notice the engine returns null when the reply can't be retried and Nothing when there is nothing
         * to answer again.
         */
        suspend fun runRetryAndDeliver(app: CompanionApp, messageId: Long, note: String = "",
                                       teachVoice: Boolean = true): ExchangeOutcome? {
            val out = app.engine.retry(messageId, note, teachVoice) ?: return null
            if (out !is ExchangeOutcome.NotYet) app.memoryScheduler.schedule()
            when (out) {
                is ExchangeOutcome.NotYet -> app.scheduler.schedule(out.dueAt)
                is ExchangeOutcome.Replied -> {
                    app.noteReply(true)
                    out.nextDueAt?.let { app.scheduler.schedule(it) }
                    deliver(app, out.messages)
                }
                is ExchangeOutcome.Failed -> {
                    if (out.byBehaviour) app.noteReply(false)
                    out.nextDueAt?.let { app.scheduler.schedule(it) }
                }
                ExchangeOutcome.Nothing -> Unit
            }
            return out
        }

        private suspend fun deliver(app: CompanionApp, messages: List<Message>) {
            val limit = app.clock.now() + 8 * 60_000L
            for (m in messages.sortedBy { it.deliverAt }) {
                val wait = (minOf(m.deliverAt, limit) - app.clock.now()).coerceAtLeast(0)
                delay(wait)
                // Skip bubbles that were dropped because you interrupted.
                val still = app.store.recentMessages(40).any { it.id == m.id && it.role == Role.COMPANION }
                if (still && !app.isForeground()) Notifier.show(app, m)
            }
        }
    }
}

class ExchangeWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val app = applicationContext as CompanionApp
        ExchangeScheduler.runAndDeliver(app)
        return Result.success()
    }
}
