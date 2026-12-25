package com.companionapp.core

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.fail

class OpenRouterAuditTest {
    private fun clientReturning(body: String): OpenRouterClient {
        val http = OkHttpClient.Builder().addInterceptor { chain ->
            Response.Builder()
                .request(chain.request())
                .protocol(Protocol.HTTP_1_1)
                .code(200)
                .message("OK")
                .body(body.toResponseBody())
                .build()
        }.build()
        return OpenRouterClient({ "test-key" }, http = http)
    }

    @Test
    fun malformedChoicesAndMessagesRaiseLlmException() = runBlocking {
        for (body in listOf("""{"choices":{}}""", """{"choices":[{"message":[]}]}""", """{"choices":[{"message":{"content":{}}}]}""")) {
            val error = assertFailsWith<LlmException> {
                clientReturning(body).chat("test", emptyList(), 16, 0.0, ProviderPolicy(), null)
            }
            assertEquals(200, error.status)
        }
    }

    @Test
    fun malformedEmbeddingValuesRaiseLlmException() = runBlocking {
        val body = """{"data":[{"embedding":[{}]}]}"""
        val error = assertFailsWith<LlmException> {
            clientReturning(body).embed("test", listOf("test"), ProviderPolicy())
        }
        assertEquals(200, error.status)
    }

    /** Runs these admission tests through the ledger, with the log and the day supplied by each test. */
    private class CallBudget(spent: (Long) -> Double, cap: () -> Double, today: () -> Long, record: (CostEntry) -> Unit) {
        private val store = object : Store by InMemoryStore() {
            override fun costSince(at: Long) = spent(at)
            override fun addCost(c: CostEntry) = record(c)
        }
        private val at = today
        private val ledger = SpendLedger(store, cap, Clock(), today)
        suspend fun <T : Any> charge(estimate: Double, entry: (T) -> CostEntry, request: suspend () -> T): T = ledger.charge(
            CostEntry(at = at(), job = "test", model = "test", provider = null, promptTokens = 0, completionTokens = 0,
                cachedTokens = 0, costUsd = estimate, latencyMs = 0, ok = false),
            { Charge(entry(it)) }, request)
    }

    private fun cost(usd: Double) = CostEntry(at = 0L, job = "test", model = "test", provider = null,
        promptTokens = 0, completionTokens = 0, cachedTokens = 0, costUsd = usd, latencyMs = 0L, ok = true)

    @Test
    fun concurrentAdmissionCountsReservationsAndThenActualCost() = runBlocking {
        var spent = 0.0
        val budget = CallBudget({ spent }, { 1.0 }, { 0L }) { spent += it.costUsd }
        val entered = CompletableDeferred<Unit>()
        val finish = CompletableDeferred<Unit>()
        val first = async(Dispatchers.Default) {
            budget.charge(0.6, entry = ::cost) {
                entered.complete(Unit)
                finish.await()
                0.25
            }
        }

        try {
            entered.await()
            assertFailsWith<CapReachedException> {
                budget.charge(0.6, entry = ::cost) {
                    fail("The second request must not run while the first holds its reservation")
                }
            }
        } finally {
            finish.complete(Unit)
        }

        assertEquals(0.25, first.await())
        budget.charge(0.6, entry = ::cost) { 0.5 }
        assertEquals(0.75, spent)
        assertFailsWith<CapReachedException> {
            budget.charge(0.3, entry = ::cost) { fail("Actual spend must count toward admission") }
        }
        Unit
    }

    @Test
    fun failedRequestReleasesReservation() = runBlocking {
        var spent = 0.0
        val budget = CallBudget({ spent }, { 1.0 }, { 0L }) { spent += it.costUsd }
        assertFailsWith<LlmException> {
            budget.charge(0.75, entry = ::cost) { throw LlmException("test failure") }
        }
        assertEquals(0.0, spent)
        assertEquals(0.5, budget.charge(0.75, entry = ::cost) { 0.5 })
    }

    @Test
    fun failedCostWriteStillCountsActualChargeForToday() = runBlocking {
        var day = 0L
        var spent = 0.0
        var failRecording = true
        val budget = CallBudget({ spent }, { 1.0 }, { day }) {
            check(!failRecording) { "Cost log is unavailable" }
            spent += it.costUsd
        }

        assertFailsWith<IllegalStateException> {
            budget.charge(0.25, entry = ::cost) { 0.7 }
        }
        failRecording = false
        assertFailsWith<CapReachedException> {
            budget.charge(0.4, entry = ::cost) { fail("The unrecorded actual charge must count") }
        }
        assertEquals(0.1, budget.charge(0.2, entry = ::cost) { 0.1 })

        day = 86_400_000L
        spent = 0.0
        assertEquals(0.25, budget.charge(0.8, entry = { cost(it).copy(at = day) }) { 0.25 })
    }
}
