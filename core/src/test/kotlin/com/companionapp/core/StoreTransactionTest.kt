package com.companionapp.core

import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertSame

class StoreTransactionTest {
    @Test
    fun concurrentNextIdsAreUnique() {
        val store: Store = InMemoryStore()
        val workers = 8
        val perWorker = 500
        val pool = Executors.newFixedThreadPool(workers)
        val ready = CountDownLatch(workers)
        val start = CountDownLatch(1)
        try {
            val tasks = List(workers) {
                pool.submit<List<Long>> {
                    ready.countDown()
                    start.await()
                    List(perWorker) { store.nextId("test.next_id") }
                }
            }
            check(ready.await(10, TimeUnit.SECONDS))
            start.countDown()
            val ids = tasks.flatMap { it.get(10, TimeUnit.SECONDS) }
            assertEquals((1L..(workers * perWorker).toLong()).toList(), ids.sorted())
            assertEquals(1L, store.nextId("other.next_id"))
        } finally {
            pool.shutdownNow()
        }
    }

    @Test
    fun failedTransactionRestoresKeysRecordsAndCounters() {
        val store: Store = InMemoryStore()
        store.put("setting", "before")
        store.putRecord("test", "edited", """{"before":true}""")
        store.putRecord("test", "deleted", "{}")
        val before = store.records("test")
        assertEquals(1L, store.nextId("test.next_id"))
        val failure = IllegalStateException("abort")

        val thrown = assertFailsWith<IllegalStateException> {
            store.transaction<Unit> {
                store.put("setting", "after")
                store.put("new", "temporary")
                store.putRecord("test", "edited", """{"after":true}""")
                store.putRecord("test", "deleted", null)
                store.putRecord("other", "new", "{}")
                assertEquals(2L, store.nextId("test.next_id"))
                throw failure
            }
        }

        assertSame(failure, thrown)
        assertEquals("before", store.get("setting"))
        assertNull(store.get("new"))
        assertEquals(before, store.records("test"))
        assertEquals(emptyList(), store.records("other"))
        assertEquals(2L, store.nextId("test.next_id"))
    }

    @Test
    fun delegatedStoreSharesCounterAndTransactionWithBackingStore() {
        val backing = InMemoryStore()
        val store = object : Store by backing {}
        assertEquals(1L, backing.nextId("test.next_id"))
        assertEquals(2L, store.nextId("test.next_id"))

        assertFailsWith<IllegalStateException> {
            store.transaction<Unit> {
                assertEquals(3L, store.nextId("test.next_id"))
                store.put("temporary", "value")
                throw IllegalStateException("abort")
            }
        }

        assertNull(backing.get("temporary"))
        assertEquals(3L, backing.nextId("test.next_id"))
    }

    @Test
    fun caughtNestedFailureStillPreventsCommit() {
        val store: Store = InMemoryStore()
        assertFailsWith<IllegalStateException> {
            store.transaction {
                store.put("outer", "temporary")
                assertFailsWith<IllegalArgumentException> {
                    store.transaction<Unit> {
                        store.put("inner", "temporary")
                        throw IllegalArgumentException("abort")
                    }
                }
            }
        }
        assertNull(store.get("outer"))
        assertNull(store.get("inner"))
        assertEquals("committed", store.transaction {
            store.put("outer", "committed")
            store.get("outer")
        })
        assertEquals("committed", store.get("outer"))
    }
}
