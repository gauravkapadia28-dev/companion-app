package com.companionapp.core

import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.withTimeoutOrNull

/** All jobs that may outlive the current screen share one lifetime, including WorkManager jobs. */
class BackgroundJobs(private val dispatcher: CoroutineDispatcher = Dispatchers.Default) {
    private val restoreLock = Mutex()
    @Volatile var scope = CoroutineScope(SupervisorJob() + dispatcher)
        private set

    /** WorkManager cancellation must also propagate to the job owned by the app. */
    suspend fun <T> runWorker(block: suspend () -> T): T {
        val work = scope.async { block() }
        return try { work.await() } finally { work.cancel() }
    }

    /** A successful swap requires a process restart. Never reuse the old scope on the new data. */
    suspend fun stopForRestore(swap: () -> Unit) {
        check(restoreLock.tryLock()) { "A restore is already running." }
        try {
            val old = scope.coroutineContext[Job]!!
            check(withTimeoutOrNull(30_000) { old.cancelAndJoin(); true } == true) {
                "Background work is still stopping. No files were replaced."
            }
            swap()
        } catch (failure: Throwable) {
            scope = CoroutineScope(SupervisorJob() + dispatcher)
            restoreLock.unlock()
            throw failure
        }
    }
}
