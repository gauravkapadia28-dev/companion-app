package com.companionapp.core

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Round 4, A-D3 (D7): a candidate OpenRouter key is validated without touching the working key or
 * client; only the latest matching attempt promotes after a successful check and durable save.
 * Failed, offline, cancelled, stale and abandoned attempts keep the working key and unsent composer.
 */
class AD3KeyPromotionTest {
    private val keyBody = """{"data":{"label":"k","limit":null,"limit_remaining":null,"usage":0.1,"is_free_tier":false}}"""
    private val okReply = """{"model":"m","provider":"P","choices":[{"message":{"content":"ok"}}],"usage":{"cost":0}}"""

    private val okCheck = KeyCheck.KeyOk(null, null, null)

    private class WorkingKey {
        var value: String? = null
        val writes = mutableListOf<String?>()
        fun write(key: String?): Boolean {
            writes += key
            value = key
            return true
        }
    }

    private fun promotion(working: WorkingKey, check: suspend (String) -> KeyCheck) =
        KeyPromotion(check = check, write = { key -> working.write(key) }, read = { working.value })

    // ---- candidate validation never touches the active key/client ---------------------------------

    @Test fun d7CandidateCheckUsesCandidateOnTheWireOnlyAndLeavesActiveKeyUnchanged() = runTest {
        val server = MockWebServer()
        server.enqueue(MockResponse().setBody(keyBody)) // candidate key endpoint
        server.enqueue(MockResponse().setBody(okReply)) // candidate reply-model probe
        server.enqueue(MockResponse().setBody(keyBody)) // active key endpoint
        server.enqueue(MockResponse().setBody(okReply)) // active reply-model probe
        server.start()
        val activeKey = "sk-or-working"
        val store = InMemoryStore()
        val clock = FixedClock(1_800_000_000_000L)
        val client = OpenRouterClient({ activeKey }, server.url("/api/v1").toString().trimEnd('/'))
        val router = Router(client, store, { repoBehaviour() }, { UserSettings() }, clock)

        val candidate = "sk-or-candidate-1234567890"
        val result = assertIs<KeyCheck.KeyOk>(router.checkCandidate(candidate))
        val first = server.takeRequest()
        val second = server.takeRequest()
        assertEquals("Bearer $candidate", first.getHeader("Authorization"))
        assertEquals("Bearer $candidate", second.getHeader("Authorization"))
        assertEquals("/api/v1/key", first.path)
        assertEquals("/api/v1/chat/completions", second.path)
        assertEquals("sk-or-working", activeKey, "the active key is untouched")
        assertNotNull(result.reply)

        // A normal check still uses the active key.
        assertIs<KeyCheck.KeyOk>(router.checkKey())
        assertEquals("Bearer sk-or-working", server.takeRequest().getHeader("Authorization"))
        assertEquals("Bearer sk-or-working", server.takeRequest().getHeader("Authorization"))

        // A refused candidate writes no secret into the store, cost log, or messages.
        server.enqueue(MockResponse().setResponseCode(401).setBody("""{"error":{"message":"No auth credentials found"}}"""))
        val refused = router.checkCandidate("sk-or-bad-candidate-secret")
        assertIs<KeyCheck.BadKey>(refused)
        val secret = "sk-or-bad-candidate-secret"
        assertFalse(secret in refused.message)
        assertFalse(secret in KeyCheckText.summary(refused))
        for (k in store.kvKeys("")) {
            assertFalse(k.contains(secret), "key name leaked: $k")
            assertFalse((store.get(k) ?: "").contains(secret), "saved value leaked for $k")
        }
        for (c in store.recentCosts(100)) assertFalse((c.error ?: "").contains(secret), "cost error leaked")
        server.shutdown()
        assertEquals("sk-or-working", activeKey)
    }

    // ---- failed / offline / unsure checks keep the working key and unsent composer ---------------

    @Test fun d7FailedOfflineAndUnsureChecksPreserveWorkingKeyAndUnsentComposer() = runBlocking {
        val working = WorkingKey().also { it.value = "sk-or-working" }
        val store = InMemoryStore()
        store.put(ComposerState.KEY_DRAFT, "a half typed message")
        val failures = listOf(
            KeyCheck.BadKey("OpenRouter didn't accept this key."),
            KeyCheck.NoCredit("The key works, but the account has no credit left."),
            KeyCheck.Offline("Couldn't reach OpenRouter."),
            KeyCheck.Unsure("OpenRouter didn't confirm the key just now."),
            KeyCheck.NoKey,
        )
        for (failure in failures) {
            val outcome = promotion(working) { failure }.attempt("new-candidate-key-123")
            assertIs<KeyPromotion.Outcome.Refused>(outcome)
            assertEquals(failure, outcome.check)
        }
        assertEquals("sk-or-working", working.value)
        assertTrue(working.writes.isEmpty(), "no write happens on a failed check")
        assertEquals("a half typed message", store.get(ComposerState.KEY_DRAFT))
        // A check that throws is unsure, never a promotion.
        val thrown = promotion(working) { throw IllegalStateException("network exploded") }.attempt("new-candidate-key-123")
        val unsure = assertIs<KeyPromotion.Outcome.Refused>(thrown)
        assertIs<KeyCheck.Unsure>(unsure.check)
        assertFalse("new-candidate-key-123" in (unsure.check as KeyCheck.Unsure).message)
        assertEquals("sk-or-working", working.value)
        assertEquals("a half typed message", store.get(ComposerState.KEY_DRAFT))
    }

    @Test fun d7SuccessfulVerificationPromotesAfterDurableSave() = runBlocking {
        val working = WorkingKey().also { it.value = "sk-or-working" }
        val outcome = promotion(working) { okCheck }.attempt("  new-candidate-key-123  ")
        val promoted = assertIs<KeyPromotion.Outcome.Promoted>(outcome)
        assertEquals(okCheck, promoted.check)
        assertEquals(listOf<String?>("new-candidate-key-123"), working.writes)
        assertEquals("new-candidate-key-123", working.value)
        // The outcome and attempt never print the candidate.
        assertFalse("new-candidate-key-123" in outcome.toString())
        assertFalse("new-candidate-key-123" in promoted.attempt.toString())
    }


    // ---- latest matching attempt alone promotes ----------------------------------------------------

    @Test fun d7ReversedCompletionsPromoteOnlyTheLatestMatchingAttempt() = runBlocking {
        // Both attempts are in flight. B (latest) completes first; A's later success must be stale.
        val working = WorkingKey().also { it.value = "sk-or-working" }
        val gateA = CompletableDeferred<Unit>()
        val gateB = CompletableDeferred<Unit>()
        val startA = CompletableDeferred<Unit>()
        val startB = CompletableDeferred<Unit>()
        val promotion = promotion(working) { candidate ->
            when (candidate) {
                "new-key-a" -> { startA.complete(Unit); gateA.await(); okCheck }
                "new-key-b" -> { startB.complete(Unit); gateB.await(); okCheck }
                else -> KeyCheck.BadKey("unexpected")
            }
        }
        val jobA = async(start = CoroutineStart.UNDISPATCHED) { promotion.attempt("new-key-a") }
        val jobB = async(start = CoroutineStart.UNDISPATCHED) { promotion.attempt("new-key-b") }
        startA.await(); startB.await()
        gateB.complete(Unit)
        assertIs<KeyPromotion.Outcome.Promoted>(jobB.await())
        assertEquals("new-key-b", working.value)
        gateA.complete(Unit)
        assertIs<KeyPromotion.Outcome.Stale>(jobA.await())
        assertEquals("new-key-b", working.value)
        assertEquals(listOf<String?>("new-key-b"), working.writes)

        // Reversed again: the older attempt finishes first while a newer one is still in flight.
        val working2 = WorkingKey().also { it.value = "sk-or-working" }
        val gateA2 = CompletableDeferred<Unit>()
        val gateB2 = CompletableDeferred<Unit>()
        val startA2 = CompletableDeferred<Unit>()
        val startB2 = CompletableDeferred<Unit>()
        val promotion2 = promotion(working2) { candidate ->
            when (candidate) {
                "new-key-a" -> { startA2.complete(Unit); gateA2.await(); okCheck }
                "new-key-b" -> { startB2.complete(Unit); gateB2.await(); okCheck }
                else -> KeyCheck.BadKey("unexpected")
            }
        }
        val jobA2 = async(start = CoroutineStart.UNDISPATCHED) { promotion2.attempt("new-key-a") }
        val jobB2 = async(start = CoroutineStart.UNDISPATCHED) { promotion2.attempt("new-key-b") }
        startA2.await(); startB2.await()
        gateA2.complete(Unit)
        assertIs<KeyPromotion.Outcome.Stale>(jobA2.await())
        assertEquals("sk-or-working", working2.value)
        assertTrue(working2.writes.isEmpty())
        gateB2.complete(Unit)
        assertIs<KeyPromotion.Outcome.Promoted>(jobB2.await())
        assertEquals("new-key-b", working2.value)
        assertEquals(listOf<String?>("new-key-b"), working2.writes)
    }

    @Test fun d7LatestFailingCandidateNeverPromotesAnEarlierSuccess() = runBlocking {
        val working = WorkingKey().also { it.value = "sk-or-working" }
        val gateA = CompletableDeferred<Unit>()
        val gateB = CompletableDeferred<Unit>()
        val startA = CompletableDeferred<Unit>()
        val startB = CompletableDeferred<Unit>()
        val promotion = promotion(working) { candidate ->
            when (candidate) {
                "new-key-a" -> { startA.complete(Unit); gateA.await(); okCheck }
                "new-key-b" -> { startB.complete(Unit); gateB.await(); KeyCheck.BadKey("refused") }
                else -> KeyCheck.BadKey("unexpected")
            }
        }
        val jobA = async(start = CoroutineStart.UNDISPATCHED) { promotion.attempt("new-key-a") }
        val jobB = async(start = CoroutineStart.UNDISPATCHED) { promotion.attempt("new-key-b") }
        startA.await(); startB.await()
        gateA.complete(Unit)
        assertIs<KeyPromotion.Outcome.Stale>(jobA.await())
        gateB.complete(Unit)
        assertIs<KeyPromotion.Outcome.Refused>(jobB.await())
        assertEquals("sk-or-working", working.value)
        assertTrue(working.writes.isEmpty(), "neither attempt wrote the key")
    }


    // ---- write error, abandon and cancellation -----------------------------------------------------

    @Test fun d7WriteErrorLeavesTheWorkingKeyInPlaceAndRestoresIt() = runBlocking {
        // Write returns false: the previous key is written back and reported.
        val working = WorkingKey().also { it.value = "sk-or-working" }
        val failing = KeyPromotion(
            check = { okCheck },
            write = { key -> if (key == "new-key-write-fails") false else working.write(key) },
            read = { working.value },
        )
        assertIs<KeyPromotion.Outcome.SaveFailed>(failing.attempt("new-key-write-fails"))
        assertEquals("sk-or-working", working.value)
        assertEquals(listOf<String?>("sk-or-working"), working.writes, "the previous working key is restored")

        // Write throws: same preservation, never an uncaught crash or a lost key.
        val throwing = WorkingKey().also { it.value = "sk-or-working" }
        val promotionThrows = KeyPromotion(
            check = { okCheck },
            write = { key ->
                if (key == "new-key-throws") throw IllegalStateException("vault write failed")
                throwing.write(key)
            },
            read = { throwing.value },
        )
        assertIs<KeyPromotion.Outcome.SaveFailed>(promotionThrows.attempt("new-key-throws"))
        assertEquals("sk-or-working", throwing.value)
        assertEquals(listOf<String?>("sk-or-working"), throwing.writes)
    }

    @Test fun d7AbandonedAndCancelledAttemptsPreserveWorkingKey() = runBlocking {
        // Abandoned: a late KeyOk completion promotes nothing.
        val working = WorkingKey().also { it.value = "sk-or-working" }
        val promotion = promotion(working) { okCheck }
        val attempt = promotion.begin("new-key-abandoned")
        promotion.abandon(attempt)
        assertIs<KeyPromotion.Outcome.Abandoned>(promotion.complete(attempt))
        assertEquals("sk-or-working", working.value)
        assertTrue(working.writes.isEmpty())

        // Cancelled: the check coroutine is cancelled while in flight; nothing is written.
        val started = CompletableDeferred<Unit>()
        val never = CompletableDeferred<KeyCheck>()
        val cancelWorking = WorkingKey().also { it.value = "sk-or-working" }
        val cancelPromotion = promotion(cancelWorking) { started.complete(Unit); never.await() }
        var result: KeyPromotion.Outcome? = null
        val job = launch { result = cancelPromotion.attempt("new-key-cancelled") }
        started.await()
        job.cancelAndJoin()
        assertNull(result)
        assertEquals("sk-or-working", cancelWorking.value)
        assertTrue(cancelWorking.writes.isEmpty())
        // A newer attempt after the cancellation still works normally.
        assertIs<KeyPromotion.Outcome.Promoted>(promotion(cancelWorking) { okCheck }.attempt("new-key-after"))
        assertEquals("new-key-after", cancelWorking.value)
    }

}
