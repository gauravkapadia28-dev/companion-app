package com.companionapp.core

import com.companionapp.core.SpendLedger.Companion.safeReason
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Offline regression: persisted costs and held failures must not leak arbitrary error text or credential markers. */
class SafeCostsTest {
    private val now = 1_800_000_000_000L
    private val fakeMarkers = listOf(
        "sk-FAKE-1234567890",
        "Bearer sk-FAKE-abcdef",
        "Authorization: Basic ZmFrZTpmYWtl",
        "password=hunter2",
    )

    private fun quote(job: String = "compose", purpose: String = "chat") = CostEntry(
        at = now,
        job = job,
        model = "openai/gpt-fictional",
        provider = "openrouter",
        promptTokens = 0,
        completionTokens = 0,
        cachedTokens = 0,
        costUsd = 0.04,
        latencyMs = 0,
        ok = false,
        purpose = purpose,
        service = "openrouter",
        keyId = "key-7",
    )

    /** LlmException.status is final, so the status is passed to the constructor instead of overridden. */
    private fun refused(message: String) = LlmException(message, status = 401)

    /** Fake transport that throws a refused error whose private message carries credential markers. */
    private class RefusingTransport(private val failure: () -> LlmException) {
        suspend fun <T : Any> call(): T = throw failure()
    }

    @Test fun refusedFailureMessageIsNotPersistedButIdentityAndChargeAreKept() = runBlocking {
        val store = InMemoryStore()
        val ledger = SpendLedger(store, { 5.0 }, FixedClock(now))
        val transport = RefusingTransport {
            refused("refused because \"${fakeMarkers.joinToString(" ")}\"")
        }
        val q = quote()

        assertFailsWith<LlmException> {
            ledger.charge<String>(q, { error("must not run") }) { transport.call() }
        }

        assertEquals(0.0, ledger.spentToday(), 1e-9, "a refused call costs nothing")
        assertTrue(ledger.beingChecked().isEmpty(), "a refused call is not held")
        val logged = store.recentCosts(10).single()
        assertEquals("openai/gpt-fictional", logged.model)
        assertEquals("chat", logged.purpose)
        assertEquals("key-7", logged.keyId)
        assertEquals("openrouter", logged.service)
        assertEquals(0.0, logged.costUsd, 1e-9)
        assertEquals(false, logged.ok)
        assertEquals(SpendLedger.REFUSED, logged.error)
        fakeMarkers.forEach { marker ->
            assertNull(
                generatedSequenceOf(logged).firstOrNull { it.contains(marker) },
                "credential marker leaked into persisted cost: $marker",
            )
        }
    }

    @Test fun heldUnansweredFailureCarriesOnlyTheStableReason() = runBlocking {
        val store = InMemoryStore()
        val ledger = SpendLedger(store, { 5.0 }, FixedClock(now))
        val q = quote()
        val boom = IllegalStateException("transport blew up: ${fakeMarkers.first()}")

        assertFailsWith<IllegalStateException> {
            ledger.charge<String>(q, { error("must not run") }) { throw boom }
        }

        val held = ledger.beingChecked().single()
        assertEquals(SpendLedger.NO_ANSWER, held.entry.error)
        assertEquals("openai/gpt-fictional", held.entry.model)
        assertEquals("chat", held.entry.purpose)
        assertEquals("key-7", held.entry.keyId)
        assertEquals(q.costUsd, held.entry.costUsd, 1e-9)
        assertTrue(held.entry.error?.contains("sk-") != true)
        fakeMarkers.forEach { marker ->
            assertNull(
                generatedSequenceOf(held.entry).firstOrNull { it.contains(marker) },
                "credential marker leaked into held charge: $marker",
            )
        }
    }

    @Test fun successfulChargeStillRecordsItsRealCost() = runBlocking {
        val store = InMemoryStore()
        val ledger = SpendLedger(store, { 5.0 }, FixedClock(now))
        val q = quote(job = "compose", purpose = "chat")
        val charge = Charge(q.copy(costUsd = 0.012, ok = true))

        val result = ledger.charge(q, { charge }) { "ok" }

        assertEquals("ok", result)
        assertEquals(0.012, ledger.spentToday(), 1e-9)
        val logged = store.recentCosts(10).single()
        assertEquals(0.012, logged.costUsd, 1e-9)
        assertEquals("openai/gpt-fictional", logged.model)
        assertEquals("chat", logged.purpose)
        assertNull(logged.error)
        assertTrue(ledger.beingChecked().isEmpty(), "a charged call is not held")
    }

    @Test fun safeReasonNeverEchoesTheMessage() {
        val cases = listOf(
            refused("private ${fakeMarkers.first()}"),
            LlmException("server ${fakeMarkers[1]}", status = 503),
            IllegalStateException("boom ${fakeMarkers[2]}"),
            kotlinx.coroutines.CancellationException("cancel ${fakeMarkers[3]}"),
        )
        cases.forEach { e ->
            val reason = safeReason(e)
            assertTrue(reason.isNotBlank(), "reason should not be blank")
            fakeMarkers.forEach { marker ->
                assertTrue(!reason.contains(marker), "reason leaked $marker")
            }
            assertTrue(!reason.contains(e.message.orEmpty()), "reason echoed the exception message")
        }
        assertEquals(SpendLedger.REFUSED, safeReason(refused("x")))
        assertEquals(SpendLedger.FAILED, safeReason(IllegalStateException("x")))
        assertEquals(SpendLedger.CANCELLED, safeReason(kotlinx.coroutines.CancellationException("x")))
    }

    @Test fun poolStateReasonNeverPersistsRawProviderErrorsOrSecrets() = runBlocking {
        val store = InMemoryStore()
        val keeper = PoolKeeper(
            store = store,
            clock = FixedClock(now),
            pool = { ModelPool(enabled = true, models = listOf(PoolModel("m/a"), PoolModel("m/b"))) },
            endpoints = { emptyList() },
            probe = { model ->
                if (model == "m/a") throw LlmException("bad key ${fakeMarkers.first()} private bio", status = 401)
                else throw LlmException("boom ${fakeMarkers[1]} private diary", status = 500)
            },
        )
        keeper.refresh(force = true)
        val reasons = listOfNotNull(keeper.state("m/a")?.reason, keeper.state("m/b")?.reason)
        assertEquals(2, reasons.size)
        reasons.forEach { reason ->
            fakeMarkers.forEach { marker -> assertTrue(!reason.contains(marker), "pool reason leaked $marker: $reason") }
            assertTrue(!reason.contains("private"), "pool reason leaked private text: $reason")
        }
    }

    private fun generatedSequenceOf(entry: CostEntry) = sequenceOf(
        entry.error.orEmpty(),
        entry.job,
        entry.model,
        entry.provider.orEmpty(),
        entry.purpose,
        entry.service,
        entry.keyId.orEmpty(),
    )
}
