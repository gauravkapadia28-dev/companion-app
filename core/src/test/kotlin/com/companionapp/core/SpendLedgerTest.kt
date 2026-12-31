package com.companionapp.core

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class SpendLedgerTest {
    private val now = 1_800_000_000_000L
    private val hello = listOf(ChatMessage("user", "hello"))
    private fun quote(usd: Double, at: Long = now, job: String = "compose") = CostEntry(at = at, job = job, model = "m", provider = null,
        promptTokens = 0, completionTokens = 0, cachedTokens = 0, costUsd = usd, latencyMs = 0, ok = false)
    private fun paid(q: CostEntry, usd: Double) = Charge(q.copy(costUsd = usd, ok = true))
    private fun body(usage: String = ""","usage":{"cost":0.002}""", content: String = "hi") =
        """{"id":"gen-1","model":"x/one","choices":[{"message":{"content":"$content"}}]$usage}"""

    private fun serving(vararg replies: MockResponse, http: OkHttpClient = OpenRouterClient.defaultHttp(),
                        block: suspend (MockWebServer, OpenRouterClient) -> Unit) = runBlocking {
        val server = MockWebServer()
        replies.forEach(server::enqueue)
        server.start()
        try { block(server, OpenRouterClient({ "test-key" }, server.url("/api/v1").toString().trimEnd('/'), http)) }
        finally { server.shutdown() }
    }

    private fun router(client: OpenRouterClient, store: Store, cap: Double = 5.0, clock: Clock = FixedClock(now)) =
        Router(client, store, { repoBehaviour() }, { UserSettings(dailyCapUsd = cap) }, clock)

    @Test fun twoRequestsRacingForOneAllowanceSendOnlyOne() = runBlocking {
        repeat(20) {
            val ledger = SpendLedger(InMemoryStore(), { 0.05 }, FixedClock(now))
            val sent = AtomicInteger()
            val outcomes = (1..2).map {
                async(Dispatchers.Default) {
                    runCatching { ledger.charge<String>(quote(0.04), { paid(quote(0.04), 0.04) }) { sent.incrementAndGet(); "ok" } }
                }
            }.awaitAll()
            assertEquals(1, sent.get())
            assertTrue(outcomes.single { it.isFailure }.exceptionOrNull() is CapReachedException)
        }
    }

    @Test fun theSpareReservationIsReleasedButTheNextTakeMustStillFit() = runBlocking {
        val ledger = SpendLedger(InMemoryStore(), { 0.05 }, FixedClock(now))
        ledger.charge<String>(quote(0.05), { paid(quote(0.05), 0.01) }) { "ok" }
        assertEquals(0.01, ledger.spentToday(), 1e-9)
        assertFailsWith<CapReachedException> { ledger.charge<String>(quote(0.05), { paid(quote(0.05), 0.05) }) { error("must not run") } }
        Unit
    }

    @Test fun theReservationIsSavedBeforeTheRequestAndSurvivesARestart() = runBlocking {
        val store = InMemoryStore()
        val clock = FixedClock(now)
        val started = CompletableDeferred<Unit>()
        val job = launch {
            SpendLedger(store, { 0.05 }, clock).charge<String>(quote(0.04), { paid(quote(0.04), 0.01) }) {
                started.complete(Unit); kotlinx.coroutines.awaitCancellation()
            }
        }
        started.await()
        // A new process on the same store sees the interrupted request.
        val reopened = SpendLedger(store, { 0.05 }, clock)
        assertEquals(0.04, reopened.spentToday(), 1e-9)
        assertEquals(1, reopened.beingChecked().size)
        assertFailsWith<CapReachedException> { reopened.charge<String>(quote(0.02), { paid(quote(0.02), 0.0) }) { error("must not run") } }
        job.cancelAndJoin()
    }

    @Test fun aLateBillSettlesOnce() = runBlocking {
        val store = InMemoryStore()
        val ledger = SpendLedger(store, { 5.0 }, FixedClock(now))
        ledger.charge<String>(quote(0.05), { Charge(quote(0.05).copy(ok = true), known = false, generationId = "gen-9") }) { "ok" }
        assertEquals(0.05, ledger.spentToday(), 1e-9)
        assertTrue(store.recentCosts(5).isEmpty())
        assertTrue(ledger.settle("gen-9", 0.07))
        assertFalse(ledger.settle("gen-9", 0.07))
        assertEquals(0.07, ledger.spentToday(), 1e-9)
        assertEquals(1, store.recentCosts(5).size)
    }

    @Test fun aFailedLogWriteStillCountsAndIsWrittenLater() = runBlocking {
        val backing = InMemoryStore()
        var failing = true
        val store = object : Store by backing {
            override fun addCost(c: CostEntry) { if (failing) error("disk full"); backing.addCost(c) }
        }
        val ledger = SpendLedger(store, { 0.05 }, FixedClock(now))
        assertFailsWith<IllegalStateException> { ledger.charge<String>(quote(0.04), { paid(quote(0.04), 0.03) }) { "ok" } }
        assertEquals(0.03, ledger.spentToday(), 1e-9)
        assertFailsWith<CapReachedException> { ledger.charge<String>(quote(0.03), { paid(quote(0.03), 0.0) }) { error("must not run") } }
        assertEquals(0.04, SpendLedger(store, { 0.05 }, FixedClock(now)).spentToday(), 1e-9, "a restart falls back to the reservation")
        failing = false
        ledger.charge<String>(quote(0.01), { paid(quote(0.01), 0.01) }) { "ok" }
        assertEquals(0.04, ledger.spentToday(), 1e-9)
        assertEquals(2, backing.recentCosts(5).size)
    }

    @Test fun anUnconfirmedChargeStopsCountingWhenItsDayEnds() = runBlocking {
        val store = InMemoryStore()
        val clock = FixedClock(now)
        val ledger = SpendLedger(store, { 0.05 }, clock)
        assertFailsWith<java.io.IOException> { ledger.charge<String>(quote(0.05), { paid(quote(0.05), 0.0) }) { throw java.io.IOException("reset") } }
        assertEquals(1, ledger.beingChecked().size)
        clock.time = now + 86_400_000L
        assertEquals(0.0, ledger.spentToday(), 1e-9)
        ledger.charge<String>(quote(0.05, clock.time), { paid(quote(0.05, clock.time), 0.01) }) { "ok" }
        assertTrue(store.kvKeys(SpendLedger.KEY_HELD).isEmpty())
        assertEquals(SpendLedger.NEVER_CONFIRMED, store.recentCosts(5).single { !it.ok }.error)
    }

    @Test fun settleRejectsHeldChargeAfterDayRolloverBeforeSweep() = runBlocking {
        val store = InMemoryStore()
        val clock = FixedClock(now)
        val ledger = SpendLedger(store, { 0.05 }, clock)
        assertFailsWith<java.io.IOException> {
            ledger.charge<String>(quote(0.05), { paid(quote(0.05), 0.0) }) { throw java.io.IOException("reset") }
        }
        val heldId = ledger.beingChecked().single().id
        clock.time = now + 86_400_000L
        assertFalse(ledger.settle(heldId, 0.02), "held charge from prior day cannot settle after rollover")
        assertEquals(1, store.kvKeys(SpendLedger.KEY_HELD).size, "unswept held charge stays in store until sweep")
    }

    @Test fun aRequestThatTimesOutAfterSendingIsHeldButOneThatNeverConnectedIsNot() {
        val quick = OpenRouterClient.defaultHttp().newBuilder().readTimeout(200, TimeUnit.MILLISECONDS).build()
        serving(MockResponse().setBody(body()).setHeadersDelay(2, TimeUnit.SECONDS), http = quick) { server, client ->
            val store = InMemoryStore()
            val r = router(client, store)
            assertFailsWith<java.io.IOException> { r.call("compose", hello, modelOverride = "x/one") }
            assertEquals(1, server.requestCount)
            val held = r.ledger.beingChecked().single()
            assertEquals("compose", held.entry.job)
            assertEquals(held.entry.costUsd, r.spentToday(), 1e-9)
            assertTrue(held.entry.costUsd > 0)
        }
        val gone = MockWebServer().apply { start() }
        val url = gone.url("/api/v1").toString().trimEnd('/')
        gone.shutdown()
        runBlocking {
            val r = router(OpenRouterClient({ "test-key" }, url), InMemoryStore())
            assertFailsWith<java.io.IOException> { r.call("compose", hello, modelOverride = "x/one") }
            assertTrue(r.ledger.beingChecked().isEmpty())
            assertEquals(0.0, r.spentToday(), 1e-9)
        }
    }

    @Test fun aBilledReplyThatCannotBeUsedIsLoggedAtItsRealCost() =
        serving(MockResponse().setBody(body(content = ""))) { _, client ->
            val store = InMemoryStore()
            val r = router(client, store)
            assertFailsWith<LlmException> { r.call("compose", hello, modelOverride = "x/one") }
            val entry = store.recentCosts(5).single()
            assertEquals(0.002, entry.costUsd, 1e-9)
            assertFalse(entry.ok)
            assertTrue(r.ledger.beingChecked().isEmpty())
        }

    @Test fun aReplyWithoutItsCostIsHeldUntilTheProviderConfirms() =
        serving(MockResponse().setBody(body(usage = "")), MockResponse().setBody("""{"data":{"total_cost":0.004}}""")) { _, client ->
            val store = InMemoryStore()
            val r = router(client, store)
            r.call("compose", hello, modelOverride = "x/one")
            assertEquals("gen-1", r.ledger.beingChecked().single().generationId)
            assertEquals(1, r.checkHeldCharges())
            assertEquals(0.004, r.spentToday(), 1e-9)
            assertEquals(0, r.checkHeldCharges())
        }

    @Test fun aRefusedModelRequestCostsNothingAndEachRetryIsItsOwnAttempt() =
        serving(MockResponse().setResponseCode(400).setBody("""{"error":{"message":"reasoning is mandatory"}}"""),
            MockResponse().setBody(body())) { server, client ->
            val store = InMemoryStore()
            router(client, store).call("compose", hello, modelOverride = "x/one")
            assertEquals(2, server.requestCount)
            assertEquals(listOf(true, false), store.recentCosts(5).map { it.ok })
            assertEquals(0.002, store.costSince(0), 1e-9)
        }

    @Test fun webLookupsReserveFromTheSameAllowance() = runBlocking {
        val store = InMemoryStore()
        val clock = FixedClock(now)
        val settings = UserSettings(dailyCapUsd = 0.001, web = true)
        val e = CompanionEngine(store, Router(FakeClient { _, _ -> "{}" }, store, { repoBehaviour() }, { settings }, clock),
            { repoBehaviour() }, { settings }, clock)
        val sent = AtomicInteger()
        val gate = CompletableDeferred<Unit>()
        val web = object : WebSearch {
            override val name = "fake-search"
            override val pricePerRequest = 0.00075
            override suspend fun search(query: String, count: Int): List<WebResult> {
                sent.incrementAndGet(); gate.await()
                return listOf(WebResult("t", "https://a.example", "", "", null, null, null, 2.0, 1))
            }
            override suspend fun fetch(url: String): WebPage? = error("no allowance is left")
        }
        e.web = { web }
        val first = async { e.scout.search("films", 3) }
        while (sent.get() == 0) kotlinx.coroutines.yield()
        assertNull(e.scout.search("books", 3), "the money is already reserved")
        gate.complete(Unit)
        assertEquals(1, first.await()?.size)
        assertNull(e.scout.fetch("https://a.example"))
        assertEquals(1, sent.get())
        assertEquals(1, e.scout.usedToday(), "a refused lookup doesn't use up the day's count")
        assertEquals(0.00075, e.router.spentToday(), 1e-9)
    }
}
