package com.companionapp.core

import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledExecutorService
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong

/**
 * Round 4, A2: one ordered writer for a creation draft. Discrete actions persist immediately off the
 * calling thread in order; typing is coalesced to at most [maxDelayMs] (250 ms by default) and flushed
 * before navigation, Save and background. A failed write keeps [lastError] and never pretends the
 * draft is durable; a later submit or flush retries with the newest state.
 */
class DraftWriter<T>(
    private val persist: (T) -> Unit,
    private val maxDelayMs: Long = 250,
    private val scheduler: ScheduledExecutorService =
        Executors.newSingleThreadScheduledExecutor { r -> Thread(r, "companion-draft-writer").apply { isDaemon = true } },
) : AutoCloseable {
    private val lock = Any()
    private var pending: T? = null
    private var pendingSeq = 0L
    private var submittedSeq = 0L
    private var firstPendingAt = 0L
    private var scheduled: ScheduledFuture<*>? = null
    private val counter = AtomicLong(0)

    @Volatile var lastError: Throwable? = null
        private set

    fun writtenCount(): Long = counter.get()

    fun submit(state: T, typing: Boolean) {
        synchronized(lock) {
            pending = state
            pendingSeq = ++submittedSeq
            if (!typing) {
                takePendingLocked()?.let { scheduleWriteLocked(it) }
            } else {
                val now = nowMs()
                if (firstPendingAt == 0L) firstPendingAt = now
                val wait = (firstPendingAt + maxDelayMs - now).coerceAtLeast(0)
                if (scheduled?.isDone != false) {
                    scheduled = scheduler.schedule({ flushPending() }, wait, TimeUnit.MILLISECONDS)
                }
            }
        }
    }

    /** Persists any pending state and waits until every earlier write is durable (or failed). */
    fun flush() {
        val latch = CountDownLatch(1)
        try {
            synchronized(lock) {
                takePendingLocked()?.let { scheduleWriteLocked(it) }
                // Single-thread executor: this no-op runs after every queued write.
                scheduler.execute { latch.countDown() }
            }
            val waited = latch.await(10, TimeUnit.SECONDS)
            if (!waited) lastError = IllegalStateException("The draft couldn't be saved in time.")
        } catch (_: InterruptedException) {
            Thread.currentThread().interrupt()
        } catch (failure: Throwable) {
            lastError = failure
        }
    }

    /** Waits for at least [count] writes to finish; returns false on timeout. */
    fun awaitWrites(count: Long, timeoutMs: Long = 3_000): Boolean {
        val deadline = System.nanoTime() + timeoutMs * 1_000_000
        while (counter.get() < count && System.nanoTime() < deadline) Thread.sleep(2)
        return counter.get() >= count
    }

    private fun nowMs(): Long = System.nanoTime() / 1_000_000

    private class Submission<T>(val state: T, val seq: Long)

    private fun takePendingLocked(): Submission<T>? {
        val s = Submission<T>(pending ?: return null, pendingSeq)
        pending = null
        firstPendingAt = 0
        scheduled?.cancel(false)
        scheduled = null
        return s
    }

    private fun scheduleWriteLocked(submission: Submission<T>) = scheduler.execute { write(submission) }

    private fun flushPending() {
        write(synchronized(lock) { takePendingLocked() } ?: return)
    }

    private fun write(submission: Submission<T>) {
        try {
            persist(submission.state)
            lastError = null
        } catch (failure: Throwable) {
            lastError = failure
            // Keep the failed snapshot available for a later flush without requiring the caller
            // to type or submit it again, unless a newer one was submitted, queued or already written.
            synchronized(lock) {
                if (submission.seq == submittedSeq) {
                    pending = submission.state
                    pendingSeq = submission.seq
                }
            }
        } finally {
            counter.incrementAndGet()
        }
    }

    override fun close() {
        flush()
        scheduler.shutdownNow()
    }
}
