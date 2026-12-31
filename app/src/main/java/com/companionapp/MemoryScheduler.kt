package com.companionapp

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.companionapp.core.LifeEngine
import com.companionapp.core.Scout
import java.util.concurrent.TimeUnit

/**
 * Schedules the two memory jobs: capturing a conversation once it has been quiet for a while,
 * and the nightly pass (summaries and curation). Both need the network and run with the app closed.
 */
class MemoryScheduler(private val app: CompanionApp) {
    fun schedule() {
        // Capture, nightly and catch-up are background provider work: only with an explicit opt-in.
        // A1: nothing is scheduled while the readiness boundary holds.
        if (!app.backgroundAllowed() || !app.readiness().allowsWork) return
        val now = app.clock.now()
        val wm = WorkManager.getInstance(app)
        val net = Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()
        app.engine.memory.captureDueAt(now)?.let { due ->
            wm.enqueueUniqueWork(CAPTURE, ExistingWorkPolicy.REPLACE,
                OneTimeWorkRequestBuilder<CaptureWorker>()
                    .setInitialDelay((due - now).coerceAtLeast(0), TimeUnit.MILLISECONDS)
                    .setConstraints(net).build())
        }
        val nightly = app.engine.memory.nightlyDueAt(now)
        wm.enqueueUniqueWork(NIGHTLY, ExistingWorkPolicy.REPLACE,
            OneTimeWorkRequestBuilder<NightlyWorker>()
                .setInitialDelay((nightly - now).coerceAtLeast(0), TimeUnit.MILLISECONDS)
                .setConstraints(net).build())
        // If last night's life pass didn't happen (phone off, no network), catch up once it's morning.
        val hour = app.clock.zoned(now).hour
        if (!app.engine.life.nightlyDone(now) && hour >= 4) {
            if (app.engine.life.catchUpDue(now)) wm.enqueueUniqueWork(LIFE_CATCH_UP, ExistingWorkPolicy.KEEP,
                OneTimeWorkRequestBuilder<LifeWorker>().setConstraints(net).build())
        } else {
            // Its day is planned, so the messages it might send first can be planned too.
            OutreachAlarm.catchUp(app)
        }
        OutreachAlarm.scheduleMidday(app)
    }

    companion object {
        const val CAPTURE = "memory-capture"
        const val NIGHTLY = "memory-nightly"
        const val LIFE_CATCH_UP = "life-catch-up"
    }
}

class CaptureWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val app = applicationContext as CompanionApp
        if (!app.backgroundAllowed() || !app.readiness().allowsWork) return Result.success()
        return app.backgroundJobs.runWorker {
            val ok = runCatching { app.engine.memory.capture() }.isSuccess
            // Reschedule either way; a failed capture is simply tried again later.
            if (!ok) app.store.put(LAST_ERROR, "capture failed at ${app.clock.now()}")
            app.memoryScheduler.schedule()
            Result.success()
        }
    }

    companion object { const val LAST_ERROR = "memory.last_error" }
}

class NightlyWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val app = applicationContext as CompanionApp
        if (!app.backgroundAllowed() || !app.readiness().allowsWork) return Result.success()
        return app.backgroundJobs.runWorker {
            // A newer behaviour release, if there is one, before the night's work.
            runCatching { app.checkBehaviour() }
            // Then the model pool's daily check (round 2 item 5): which pool models are up, zero-retention and under the
            // price ceiling today. It never throws, and does nothing when the pool is off or was checked within a day.
            runCatching { app.router.refreshPoolIfDue() }
            val report = app.engine.memory.nightly()
            app.store.put(LAST_NIGHTLY, "${app.clock.now()}|${report.summaries}|${report.curated}|${report.errors.joinToString("; ")}")
            // Its life comes after memory, so yesterday's diary can use yesterday's summary.
            runLife(app)
            // Then a look around the web for its own interests, every couple of days.
            runScout(app)
            // Then how it changes: closeness, shared history, due changes, the weekly review and the monthly check.
            runEvolution(app)
            // Then what it might text you first today, with its day and its finds in view.
            runOutreachPlan(app, midday = false)
            runCatching { app.engine.pictureMoments.tidyOldTakes(app.clock.now(), add = { app.engine.companionImages.add(it) }) }
            app.memoryScheduler.schedule()
            Result.success()
        }
    }

    companion object { const val LAST_NIGHTLY = "memory.last_nightly" }
}

/** Plans its day, writes yesterday's diary, and moves its storylines on. */
suspend fun runLife(app: CompanionApp) {
    val r = runCatching { app.engine.life.nightly() }
    app.store.put(LifeEngine.KEY_LAST, "${app.clock.now()}|${r.getOrNull()?.steps?.joinToString("; ").orEmpty()}|" +
        (r.exceptionOrNull()?.message ?: r.getOrNull()?.errors?.joinToString("; ").orEmpty()))
}

/** Lets it look up its own interests (only when due, unless [force]), and checks this year's festival dates once. */
suspend fun runScout(app: CompanionApp, force: Boolean = false): String {
    val scout = app.engine.scout
    if (!scout.available()) return "Web is off, or there's no DeepSeek key yet."
    if (!force && !scout.due()) return "Not due yet."
    val r = runCatching { scout.run() }
    val year = app.engine.life.dateOf(app.clock.now()).year
    val fest = runCatching { scout.checkFestivals(year) }.getOrNull()
    val line = r.fold(
        { "searched ${it.searched}, opened ${it.fetched}, kept ${it.kept}" +
            (if (it.blocked.isNotEmpty()) "; held back ${it.blocked.joinToString(", ")}" else "") },
        { "failed: ${it.message}" },
    ) + (fest?.takeIf { it != "already checked" }?.let { "; festival dates: $it" } ?: "")
    app.store.put(Scout.KEY_LAST, "${app.clock.now()}|$line")
    return line
}

/** Closeness for yesterday, shared history, approved changes whose day has come, and the weekly and monthly checks when due. */
suspend fun runEvolution(app: CompanionApp): String {
    if (!app.engine.settings().evolution) return "Change over time is off."
    val r = runCatching { app.engine.evolution.daily() }
    return r.fold({ it.lines.joinToString("; ") }, { "failed: ${it.message}" })
}

class LifeWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val app = applicationContext as CompanionApp
        if (!app.backgroundAllowed() || !app.readiness().allowsWork) return Result.success()
        return app.backgroundJobs.runWorker {
            runLife(app)
            if (!app.engine.outreach.plannedToday()) runOutreachPlan(app, midday = false)
            Result.success()
        }
    }
}
