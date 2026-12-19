package com.companionapp.core

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class BackgroundJobsTest {
    @Test fun restoreWaitsForWorkerAndAppCleanupAndRejectsStaleJobs() = runTest {
        val jobs = BackgroundJobs(StandardTestDispatcher(testScheduler))
        val events = mutableListOf<String>()
        val ready = CompletableDeferred<Unit>()
        jobs.scope.launch {
            try { awaitCancellation() } finally { events += "app stopped" }
        }
        val worker = launch {
            jobs.runWorker {
                ready.complete(Unit)
                try { awaitCancellation() } finally {
                    withContext(NonCancellable) { delay(100); events += "worker stopped" }
                }
            }
        }
        ready.await()
        jobs.stopForRestore {
            assertTrue("app stopped" in events && "worker stopped" in events)
            events += "swap"
        }
        worker.join()
        assertFalse(jobs.scope.isActive)
        assertFailsWith<CancellationException> { jobs.runWorker { events += "late write" } }
        assertEquals("swap", events.last())
    }

    @Test fun failedSwapLeavesSchedulingUsableAndAllowsAnotherRestore() = runTest {
        val jobs = BackgroundJobs(StandardTestDispatcher(testScheduler))
        val old = jobs.scope
        assertFailsWith<IllegalStateException> { jobs.stopForRestore { error("rename failed") } }
        assertFalse(old.isActive)
        assertEquals("resumed", jobs.runWorker { "resumed" })
        jobs.stopForRestore {}
        assertFalse(jobs.scope.isActive)
    }

    @Test fun cancellationFromWorkManagerStopsItsAppJob() = runTest {
        val jobs = BackgroundJobs(StandardTestDispatcher(testScheduler))
        val started = CompletableDeferred<Unit>()
        val stopped = CompletableDeferred<Unit>()
        val worker = launch {
            jobs.runWorker {
                started.complete(Unit)
                try { awaitCancellation() } finally { stopped.complete(Unit) }
            }
        }
        started.await()
        worker.cancel()
        stopped.await()
        assertTrue(jobs.scope.isActive)
        jobs.stopForRestore {}
    }
}
