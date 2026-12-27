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
import com.companionapp.core.NoteScope
import com.companionapp.core.PictureMoments
import com.companionapp.core.PictureSettings
import com.companionapp.core.PictureTakes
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
        // A-D1: a blank send returns 0 and is never scheduled.
        if (dueAt <= 0L) return
        // A1: nothing is scheduled while the readiness boundary holds; the due time is preserved in the
        // store and resumes once verified recovery has reconciled the pending work.
        if (!app.readiness().allowsWork) return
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
        if (!app.readiness().allowsWork) return
        val delayMs = (deadline - app.clock.now()).coerceAtLeast(0) + 50
        deleteJob?.cancel()
        deleteJob = app.scope.launch {
            delay(delayMs)
            if (!app.readiness().allowsWork) return@launch
            // The usual delete path runs when the hold ends; memory capture follows it, as for an edit.
            if (app.engine.commitDueDeletes()) app.memoryScheduler.schedule()
        }
    }

    companion object {
        const val WORK_NAME = "exchange"

        /** Runs a due exchange, then waits for its bubbles to land and notifies if the app is closed. */
        suspend fun runAndDeliver(app: CompanionApp): ExchangeOutcome {
            // A1: re-checked immediately before dispatch; a worker launched earlier exits quietly (no busy
            // retry loop, no fabricated rows) when the readiness boundary moved underneath it.
            if (!app.readiness().allowsWork) return ExchangeOutcome.Nothing
            // A held delete whose deadline has passed goes through before anything is read.
            app.engine.commitDueDeletes()
            val out = app.engine.runDueExchange()
            // It may have agreed, moved or cancelled a reminder.
            OutreachAlarm.schedule(app)
            // The conversation moved on, so the quiet-time capture moves with it.
            if (out !is ExchangeOutcome.NotYet) app.memoryScheduler.schedule()
            when (out) {
                is ExchangeOutcome.NotYet -> app.scheduler.schedule(out.dueAt)
                is ExchangeOutcome.Replied -> {
                    app.noteReply(true)
                    out.nextDueAt?.let { app.scheduler.schedule(it) }
                    deliver(app, out.messages)
                    // A picture the owner asked for follows the reply, on the app's scope like other follow-up work.
                    app.scope.launch { askedPicture(app, out) }
                }
                is ExchangeOutcome.Failed -> {
                    if (out.byBehaviour) app.noteReply(false)
                    out.nextDueAt?.let { app.scheduler.schedule(it) }
                }
                is ExchangeOutcome.ReviewChanges, ExchangeOutcome.Nothing -> Unit
            }
            return out
        }

        /** What it says once the day's ten asked pictures are used up, before making one more. */
        const val ASK_TEXT = "That's ten pictures already today. Want another one?"

        /**
         * A picture the owner asked for (round 2, step B8): runs after a reply is delivered, reading the engine's
         * image.request marker (cleared when set) or a pending question from the day's ten. Makes the picture from
         * its current life and adds it right after the reply; after the day's ten asked pictures it offers one first
         * and waits for a clear yes. A crisis reply is never followed by a picture.
         */
        suspend fun askedPicture(app: CompanionApp, out: ExchangeOutcome.Replied) {
            val engine = app.engine
            val store = app.store
            // A1: the image job is provider work too — nothing is dispatched while readiness is blocked.
            if (!app.readiness().allowsWork) return
            val now = app.clock.now()
            val today = engine.life.dateOf(now).toString()
            val pendingAsk = engine.pictureMoments.pendingAskToday(today)
            val requested = store.get("image.request") != null
            if (!requested && !pendingAsk) return
            if (requested) store.put("image.request", null)
            val userText = store.recentMessages(40).lastOrNull { it.role == Role.USER }?.text.orEmpty()
            val cfg = PictureSettings.config(app.settings(), app.behaviour.models.images)
            val maker = engine.imageMaker
            // A crisis reply is never followed by a picture, and a retried exchange never makes a second one.
            val decision = out.messages.firstOrNull()?.exchangeId?.let { engine.decisionFor(it) }
            val plan = engine.pictureMoments.afterReply(
                enabled = cfg.enabled,
                stopped = maker.stop() != null,
                askedToday = maker.sentToday(true),
                askAfter = cfg.askAfterPerDay,
                pendingAsk = pendingAsk,
                requested = requested,
                userMessage = userText,
                crisis = decision?.crisis == true,
                replay = decision?.replay == true,
            )
            when (plan) {
                PictureMoments.Plan.MAKE -> {
                    val reply = out.messages.lastOrNull()
                    val workingId = "chat_" + (reply?.id ?: now)
                    val picture = engine.pictureMoments.make(workingId, scene = askedScene(app, now), asked = true)
                    val takes = PictureTakes.load(store, workingId)
                    if (picture.usable.isNotEmpty() && takes.isNotEmpty()) {
                        // An empty caption: the picture is its own message, right after the reply.
                        val sent = store.transaction {
                            engine.sendPicture("", exchangeId = reply?.exchangeId).also {
                                PictureTakes.save(store, it.id.toString(), takes)
                                PictureTakes.clear(store, workingId)
                            }
                        }
                        deliver(app, listOf(sent))
                    } else {
                        engine.pictureMoments.failureNotice(picture)?.let { notice ->
                            store.addMessage(Message(role = Role.SYSTEM, text = notice, createdAt = now,
                                kind = Message.KIND_NOTICE))
                        }
                    }
                    // R-08: an unknown or over-limit cost stops further pictures and shows the warning with the picture.
                    picture.stopNotice?.let { notice ->
                        store.addMessage(Message(role = Role.SYSTEM, text = notice, createdAt = now,
                            kind = Message.KIND_NOTICE))
                    }
                    store.put("image.ask_pending", null)
                }
                PictureMoments.Plan.ASK_FIRST -> {
                    val typing = engine.timing.typingMs(ASK_TEXT, app.settings().wordsPerMinute)
                    val m = Message(role = Role.COMPANION, text = ASK_TEXT, createdAt = now, deliverAt = now + typing,
                        typingMs = typing, kind = Message.KIND_TEXT)
                    val saved = m.copy(id = store.addMessage(m))
                    store.put("image.ask_pending", today)
                    deliver(app, listOf(saved))
                }
                PictureMoments.Plan.OFF, PictureMoments.Plan.STOPPED,
                PictureMoments.Plan.AT_LIMIT, PictureMoments.Plan.NONE ->
                    store.put("image.ask_pending", null)
            }
        }

        /** The scene for an asked-for picture: where it is and what it is doing now, never anything from the chat. */
        private fun askedScene(app: CompanionApp, now: Long): String =
            app.engine.pictureMoments.sceneFor(now, runCatching { app.engine.life.liveState(now) }.getOrNull()?.activity)

        /**
         * Tries the waiting exchange again, after a failed reply.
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
                                       teachVoice: Boolean = true, reviewed: List<Message>? = null,
                                       scope: NoteScope? = null): ExchangeOutcome? {
            if (!app.readiness().allowsWork) return ExchangeOutcome.Nothing
            val out = app.engine.retry(messageId, note, teachVoice, reviewed, scope) ?: return null
            // It may have agreed, moved or cancelled a reminder.
            OutreachAlarm.schedule(app)
            if (out !is ExchangeOutcome.NotYet) app.memoryScheduler.schedule()
            when (out) {
                is ExchangeOutcome.NotYet -> app.scheduler.schedule(out.dueAt)
                is ExchangeOutcome.Replied -> {
                    app.noteReply(true)
                    out.nextDueAt?.let { app.scheduler.schedule(it) }
                    deliver(app, out.messages)
                    app.scope.launch { askedPicture(app, out) }
                }
                is ExchangeOutcome.Failed -> {
                    if (out.byBehaviour) app.noteReply(false)
                    out.nextDueAt?.let { app.scheduler.schedule(it) }
                }
                is ExchangeOutcome.ReviewChanges, ExchangeOutcome.Nothing -> Unit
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
        // Work without the app open needs an explicit opt-in for this installation generation (A1.2), and
        // A1: while readiness is blocked the worker exits without retrying (never a busy loop).
        if (!app.initialized || !app.backgroundAllowed() || !app.readiness().allowsWork) return Result.success()
        return app.backgroundJobs.runWorker {
            ExchangeScheduler.runAndDeliver(app)
            Result.success()
        }
    }
}
