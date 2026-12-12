package com.companionapp

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import java.util.concurrent.TimeUnit

/**
 * Schedules the two memory jobs: capturing a conversation once it has been quiet for a while,
 * and the nightly pass (summaries and curation). Both need the network and run with the app closed.
 */
class MemoryScheduler(private val app: CompanionApp) {
    fun schedule() {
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
    }

    companion object {
        const val CAPTURE = "memory-capture"
        const val NIGHTLY = "memory-nightly"
    }
}

class CaptureWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val app = applicationContext as CompanionApp
        val ok = runCatching { app.engine.memory.capture() }.isSuccess
        // Reschedule either way; a failed capture is simply tried again later.
        if (!ok) app.store.put(LAST_ERROR, "capture failed at ${app.clock.now()}")
        app.memoryScheduler.schedule()
        return Result.success()
    }

    companion object { const val LAST_ERROR = "memory.last_error" }
}

class NightlyWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val app = applicationContext as CompanionApp
        val report = app.engine.memory.nightly()
        app.store.put(LAST_NIGHTLY, "${app.clock.now()}|${report.summaries}|${report.curated}|${report.errors.joinToString("; ")}")
        app.memoryScheduler.schedule()
        return Result.success()
    }

    companion object { const val LAST_NIGHTLY = "memory.last_nightly" }
}
