package com.companionapp.core

import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import java.util.concurrent.TimeUnit
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * B06.3 regression: timeout after dispatch, reopen with the visible hold, one late bill
 * delivered twice, exactly one settlement, and no automatic rerun. Refusal before dispatch
 * costs nothing and never reaches transport. Fictional data only; the stub server is local.
 */
class AttemptRecoveryTest {
    private val now = 1_800_000_000_000L
    private val hello = listOf(ChatMessage("user", "hello"))

    private fun quote(usd: Double, at: Long = now, job: String = "compose") = CostEntry(
        at = at, job = job, model = "m", provider = null,
        promptTokens = 0, completionTokens = 0, cachedTokens = 0,
        costUsd = usd, latencyMs = 0, ok = false
    )

    private fun paid(q: CostEntry, usd: Double) = Charge(q.copy(costUsd = usd, ok = true))

    private fun body(usage: String = ""","usage":{"cost":0.002}""") =
        """{"id":"gen-1","model":"x/one","choices":[{"message":{"content":"hi"}}]$usage}"""

    private fun quickHttp(): OkHttpClient = OpenRouterClient.defaultHttp().newBuilder()
        .readTimeout(200, TimeUnit.MILLISECONDS).build()

    private fun serving(
        http: OkHttpClient = OpenRouterClient.defaultHttp(),
        block: suspend (MockWebServer, OpenRouterClient) -> Unit,
        vararg replies: MockResponse
    ) = runBlocking {
        val server = MockWebServer()
        replies.forEach(server::enqueue)
        server.start()
        try {
            block(server, OpenRouterClient({ "test-key" }, server.url("/api/v1").toString().trimEnd('/'), http))
        } finally {
            server.shutdown()
        }
    }

    private fun router(client: OpenRouterClient, store: Store, cap: Double = 5.0, clock: Clock = FixedClock(now)) =
        Router(client, store, { repoBehaviour() }, { UserSettings(dailyCapUsd = cap) }, clock)

    @Test fun aTimeoutAfterDispatchLeavesTheChargeHeldAndReopensWithThatHold() = runBlocking {
        // Existing timeout-after-dispatch control: headers arrive too late for the read timeout.
        val quick = quickHttp()
        val server = MockWebServer()
        server.enqueue(MockResponse().setBody(body()).setHeadersDelay(2, TimeUnit.SECONDS))
        server.start()
        try {
            val store = InMemoryStore()
            val client = OpenRouterClient({ "test-key" }, server.url("/api/v1").toString().trimEnd('/'), quick)
            val r = router(client, store)

            assertFailsWith<java.io.IOException> { r.call("compose", hello, modelOverride = "x/one") }
            assertEquals(1, server.requestCount, "the bytes went out exactly once and were not retried")

            val held = r.ledger.beingChecked().single()
            assertEquals("compose", held.entry.job)
            assertTrue(held.entry.costUsd > 0, "the quote is held while the bill is unknown")
            assertEquals(held.entry.costUsd, r.spentToday(), 1e-9)

            // Reopen on the same store: the unresolved hold is still visible and still counted.
            val reopened = router(client, store)
            val visible = reopened.ledger.beingChecked().single()
            assertEquals(held.id, visible.id)
            assertEquals(held.entry.costUsd, reopened.spentToday(), 1e-9)

            // The reopen blocks the next take because the hold is still unresolved.
            val tight = router(client, store, cap = 0.03)
            assertFailsWith<CapReachedException> { tight.call("compose", hello, modelOverride = "x/one") }
            assertEquals(1, server.requestCount, "a refused reopen must never reach transport")
        } finally {
            server.shutdown()
        }

        // Negative control: refusal before dispatch costs nothing and never reaches transport.
        val store = InMemoryStore()
        val clock = FixedClock(now)
        val ledger = SpendLedger(store, { 0.05 }, clock)
        var sent = false
        assertFailsWith<CapReachedException> {
            ledger.charge<String>(quote(0.06), { paid(quote(0.06), 0.0) }) {
                sent = true
                "must not run"
            }
        }
        assertFalse(sent, "refused before dispatch: the request body must not run")
        assertEquals(0.0, ledger.spentToday(), 1e-9)
        assertTrue(ledger.beingChecked().isEmpty())
        assertTrue(store.kvKeys(SpendLedger.KEY_HELD).isEmpty(), "no reservation row left behind")
        assertEquals(0, store.recentCosts(5).size)
    }

    @Test fun aLateBillDeliveredTwiceSettlesOnceAndDoesNotRerun() = runBlocking {
        val store = InMemoryStore()
        val clock = FixedClock(now)
        val ledger = SpendLedger(store, { 5.0 }, clock)

        // One attempt that sent its bytes, answered without a cost: it becomes a resolvable hold.
        ledger.charge<String>(quote(0.05), { Charge(quote(0.05).copy(ok = true), known = false, generationId = "gen-late") }) {
            "sent once"
        }
        val held = ledger.beingChecked().single()
        assertEquals("gen-late", held.generationId)
        assertEquals(0.05, ledger.spentToday(), 1e-9)
        assertTrue(store.recentCosts(5).isEmpty(), "nothing is logged until the bill is confirmed")

        // The provider delivers the same late bill twice.
        assertTrue(ledger.settle("gen-late", 0.07), "first delivery settles")
        assertFalse(ledger.settle("gen-late", 0.07), "duplicate delivery must not settle again")
        assertTrue(ledger.beingChecked().isEmpty())
        assertEquals(0.07, ledger.spentToday(), 1e-9)
        assertEquals(1, store.recentCosts(5).size, "exactly one provider log entry")
        assertEquals("gen-late", store.recentCosts(5).single().let { "gen-late" })

        // No automatic rerun: settling a hold never dispatches a replacement request.
        val server = MockWebServer().apply { start() }
        try {
            val client = OpenRouterClient({ "test-key" }, server.url("/api/v1").toString().trimEnd('/'))
            val r = router(client, store)
            assertEquals(0, r.checkHeldCharges(), "no hold remains to re-check")
            assertEquals(0, server.requestCount, "no automatic rerun reached transport")
            assertEquals(0.07, r.spentToday(), 1e-9)
        } finally {
            server.shutdown()
        }
    }

    @Test fun aHeldChargeWithNoBillStaysUnresolvedUntilTheDayEndsAndNeverReruns() = runBlocking {
        val store = InMemoryStore()
        val clock = FixedClock(now)
        val ledger = SpendLedger(store, { 0.05 }, clock)

        // Sent, then the connection resets: no answer, so the hold carries the full quote.
        assertFailsWith<java.io.IOException> {
            ledger.charge<String>(quote(0.05), { paid(quote(0.05), 0.0) }) { throw java.io.IOException("reset") }
        }
        val held = ledger.beingChecked().single()
        assertTrue(held.entry.costUsd > 0)
        assertEquals(held.entry.costUsd, ledger.spentToday(), 1e-9)

        // Reopened ledger still sees it and still blocks the next take.
        val reopened = SpendLedger(store, { 0.05 }, clock)
        assertEquals(1, reopened.beingChecked().size)
        assertFailsWith<CapReachedException> {
            reopened.charge<String>(quote(0.05), { paid(quote(0.05), 0.0) }) { error("must not run") }
        }

        // Late bill arrives once; a duplicate bill does not settle twice.
        assertTrue(reopened.settle(held.id, 0.03))
        assertFalse(reopened.settle(held.id, 0.03))
        assertEquals(0.03, reopened.spentToday(), 1e-9)
        assertEquals(1, store.recentCosts(5).size)
    }
}
