package com.companionapp.core

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import java.util.concurrent.TimeUnit
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/** Repair F-16 and the Codex real-timeout check: the decision step is bounded, aborts its HTTP call and logs failures. */
class DecisionTimeoutTest {
    private val messages = listOf(
        ChatMessage("system", "You help choose which profile facts a companion should keep in mind."),
        ChatMessage("user", "TOPIC CATEGORIES: study"),
    )
    private val replyBody = """{"model":"m","provider":"P","choices":[{"message":{"role":"assistant","content":"{\"include\":[],\"exclude\":[],\"reasons\":[]}"}}],"usage":{"prompt_tokens":1,"completion_tokens":1,"cost":0.0}}"""

    private fun withFallback(b: Behaviour, model: String): Behaviour {
        val models = b.models.copy(jobs = b.models.jobs +
            ("decide" to b.models.jobs.getValue("decide").copy(nonZdrFallback = model)))
        return Behaviour(b.version, b.prompts, models, b.timing, b.voice, b.guardrails, b.memory, b.life,
            b.outreach, b.scout, b.evolution, b.testing, b.loops, b.shaping, b.tags, b.stance, b.feelings, b.options)
    }

    @Test fun realTimeoutAbortsDelayedHttpAndNeverFallsBackOrDoubleCharges() = runBlocking {
        val server = MockWebServer()
        server.enqueue(MockResponse().setBody(replyBody).setBodyDelay(3, TimeUnit.SECONDS))
        server.enqueue(MockResponse().setBody(replyBody))
        server.start()
        try {
            val client = OpenRouterClient({ "test-key" }, server.url("/api/v1").toString().trimEnd('/'))
            val store = InMemoryStore()
            val b = withFallback(repoBehaviour(), "free/allowlisted-once")
            var eligibilityChecks = 0
            val router = Router(client, store, { b }, { UserSettings(dailyCapUsd = 5.0) }, FixedClock(1_800_000_000_000L)) {
                eligibilityChecks++
                true
            }
            router.decisionBudgetMs = 350
            router.maxDecisionTries = 3
            val started = System.nanoTime()
            val error = runCatching { router.callDecision(messages) }.exceptionOrNull()
            val elapsedMs = (System.nanoTime() - started) / 1_000_000
            assertNotNull(error, "the timed-out decision step reports unavailability to the local fallback")
            assertTrue(elapsedMs < 2_000, "decision timeout is bounded in real time, took ${elapsedMs}ms")
            assertEquals(1, server.requestCount, "no retry/fallback request after the timeout")
            assertEquals(0, eligibilityChecks, "a timeout never tries the non-ZDR fallback")
            assertTrue(store.recentCosts(20).none { it.job == "decide_non_zdr" }, "no fallback charge")
            assertEquals(0.0, store.recentCosts(20).sumOf { it.costUsd }, 1e-9, "no duplicate charge after timeout")
            delay(500)
            assertEquals(1, server.requestCount, "the aborted HTTP call is not left running to retry later")
        } finally {
            server.shutdown()
        }
    }

    @Test fun parentCancellationAbortsTheDecisionHttpCallAndPropagates() = runBlocking {
        val server = MockWebServer()
        server.enqueue(MockResponse().setBody(replyBody).setBodyDelay(4, TimeUnit.SECONDS))
        server.start()
        try {
            val client = OpenRouterClient({ "test-key" }, server.url("/api/v1").toString().trimEnd('/'))
            val store = InMemoryStore()
            val b = repoBehaviour()
            val router = Router(client, store, { b }, { UserSettings(dailyCapUsd = 5.0) }, FixedClock(1_800_000_000_000L))
            router.decisionBudgetMs = 5_000
            val job = launch(Dispatchers.Default) { router.callDecision(messages) }
            delay(120)
            val started = System.nanoTime()
            job.cancelAndJoin()
            val elapsedMs = (System.nanoTime() - started) / 1_000_000
            assertTrue(job.isCancelled, "parent cancellation propagates")
            assertTrue(elapsedMs < 1_500, "cancelled decision call stops promptly, took ${elapsedMs}ms")
            assertEquals(0.0, store.recentCosts(20).sumOf { it.costUsd }, 1e-9)
        } finally {
            server.shutdown()
        }
    }

    @Test fun decisionTriesAreBoundedAndFailedNonZdrFallbackIsLoggedWithoutPayload() = runTest {
        val b = withFallback(repoBehaviour(), "free/allowlisted-once")
        val zdrCalls = mutableListOf<String>()
        val client = object : OpenRouterClient({ "k" }) {
            override suspend fun chat(model: String, messages: List<ChatMessage>, maxTokens: Int, temperature: Double,
                                      policy: ProviderPolicy, reasoning: kotlinx.serialization.json.JsonObject?): LlmResult {
                zdrCalls += model
                throw LlmException("no zero-retention decision model", 404)
            }
            override suspend fun chatNonZdr(model: String, messages: List<ChatMessage>, maxTokens: Int, temperature: Double): LlmResult =
                throw LlmException("fallback provider down", 503)
            override suspend fun embed(model: String, inputs: List<String>, policy: ProviderPolicy) = EmbedResult(inputs.map { FloatArray(4) }, model, "P", 1, 0.0, 1)
        }
        val store = InMemoryStore()
        val router = Router(client, store, { b }, { UserSettings(dailyCapUsd = 5.0) }, FixedClock(1_800_000_000_000L)) { true }
        router.maxDecisionTries = 3
        val error = runCatching { router.callDecision(messages) }.exceptionOrNull()
        assertNotNull(error)
        assertEquals(3, zdrCalls.size, "the decision chain retries are bounded")
        val failed = store.recentCosts(20).filter { it.job == "decide_non_zdr" && !it.ok }
        assertEquals(1, failed.size, "the failed non-ZDR fallback is cost-logged")
        assertFalse("TOPIC CATEGORIES" in (failed.single().error ?: ""), "failed attempts log no payload")
        assertTrue("fallback provider down" in (failed.single().error ?: ""))
        assertEquals(3, store.recentCosts(20).count { it.job == "decide" }, "each failed ZDR attempt is logged")
    }
}
