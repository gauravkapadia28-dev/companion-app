package com.companionapp.core

import kotlinx.coroutines.test.runTest
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Round 4, A1: the recovery probes. Probe P1 recreates the audit reproduction with counting fake text
 * and image providers: a corrupt persisted card plus a pending forced turn must produce zero dispatches
 * and no fabricated rows across two boots, a direct worker run and due timers; restoring valid same-store
 * data proves exactly one recovery path; a different-store restore never transfers pending work across
 * people. The Android worker/alarm wiring itself is compile-checked (device runs are a later lane).
 */
class ReadinessProbeTest {
    private val baseNow = 1_800_000_000_000L

    private val settings = UserSettings(pacing = false, slipOneIn = 0.0, outreach = false, web = false, evolution = false, dailyCapUsd = 5.0)

    /** Counting fake text and image providers: every dispatch to either is recorded. */
    private class CountingClient : OpenRouterClient({ "k" }) {
        val textCalls = mutableListOf<String>()
        val imageCalls = mutableListOf<String>()
        val allCalls: Int get() = textCalls.size + imageCalls.size

        override suspend fun chat(
            model: String, messages: List<ChatMessage>, maxTokens: Int, temperature: Double,
            policy: ProviderPolicy, reasoning: kotlinx.serialization.json.JsonObject?,
        ): LlmResult {
            textCalls += model
            val isRead = messages.firstOrNull()?.content?.contains("You read the newest") == true
            val text = if (isRead) {
                """{"wants":"chat","mood":"fine","tone":"light","situation":"banter","matters":1,"topics":[],"query":"","needs_reply":true,"sincere_ai_question":false,"crisis":false,"note":""}"""
            } else {
                """{"move":"reply","bubbles":["here now"]}"""
            }
            return LlmResult(text, model, "TestProvider", 100, 20, 0, 0.0001, 5)
        }

        override suspend fun generateImage(
            model: String, prompt: String, references: List<String>, resolution: String?,
            quality: String?, maxUsdPerImage: Double?,
        ): ImageResult {
            imageCalls += prompt
            return ImageResult(byteArrayOf(1), model, "TestProvider", null, "g", 3)
        }
    }

    private fun engine(client: OpenRouterClient, store: Store, clock: FixedClock): CompanionEngine {
        val b = repoBehaviour()
        return CompanionEngine(store, Router(client, store, { b }, { settings }, clock), { b }, { settings }, clock, Random(7))
    }

    private fun healthy(engine: CompanionEngine) {
        engine.saveCharacter(CharacterCard(name = "Asha", userName = "G", city = "Pune", stage = "middle"))
    }

    private fun corruptCard(store: Store) {
        store.put(CompanionEngine.KEY_CHARACTER, "{broken-card")
    }

    /** The worker's body invoked directly: the gated due run plus due timers, exactly what a worker does. */
    private suspend fun bootWork(engine: CompanionEngine) {
        val recovered = engine.recoverPendingWork()
        engine.runDueExchange()
        if (recovered != null) engine.runDueExchange()
    }

    @Test fun readinessDistinguishesAllFiveStates() {
        val store = InMemoryStore()
        val clock = FixedClock(baseNow)
        val e = engine(CountingClient(), store, clock)
        // No person and no draft: absent setup. This keeps the established blank-companion path for a
        // fresh install; the hard boundary is corrupt, quarantined or pending-review.
        assertEquals(Readiness.AbsentSetup, e.readiness())
        assertTrue(e.readiness().allowsWork)
        healthy(e)
        assertEquals(Readiness.Ready, e.readiness())
        assertTrue(e.readiness().allowsWork)
        corruptCard(store)
        assertEquals(Readiness.CorruptCard, e.readiness())
        assertFalse(e.readiness().allowsWork)
        // Pending review ranks below a corrupt card and above a readable person.
        Entry.markReviewPending(store)
        assertEquals(Readiness.CorruptCard, e.readiness())
        store.put(CompanionEngine.KEY_CHARACTER, lenientJson.encodeToString(CharacterCard.serializer(), CharacterCard(name = "Asha")))
        assertEquals(Readiness.PendingReview, e.readiness())
        assertFalse(e.readiness().allowsWork, "restored unresolved work never replays without an explicit review")
        Entry.clearReviewPending(store)
        assertEquals(Readiness.Ready, e.readiness())
        // A store generation bump (restore boundary) blocks a late engine from the old generation.
        Readiness.bumpStoreGeneration(store)
        assertEquals(Readiness.StoreUnverified, e.readiness())
        assertFalse(e.readiness().allowsWork)
    }

    @Test fun p1CorruptCardWithPendingForcedTurnDispatchesNothingUntilValidDataReturns() = runTest {
        val store = InMemoryStore()
        val clock = FixedClock(baseNow)
        val client = CountingClient()
        val e = engine(client, store, clock)
        healthy(e)
        // A pending forced turn is in flight when the card is corrupted underneath it.
        clock.time = e.receiveUserMessage("are you there?")
        assertNotNull(e.replyNow(), "the forced turn is due now")
        // Simulate the durable mid-exchange marker process death would leave behind.
        val userId = store.recentMessages(10).last { it.role == Role.USER }.id
        store.put(CompanionEngine.KEY_PENDING_TURN, "999|${clock.now()}|$userId|")
        val messagesBefore = store.recentMessages(50).size
        val costsBefore = store.recentCosts(50).size
        corruptCard(store)
        assertEquals(Readiness.CorruptCard, e.readiness())
        assertFalse(e.readiness().allowsWork, "backgroundAllowed alone is insufficient when the card is corrupt")

        // Boot twice: each boot runs recovery plus the worker body and the due timers directly.
        repeat(2) {
            val bootClient = CountingClient()
            val boot = engine(bootClient, store, FixedClock(baseNow))
            bootWork(boot)
            assertEquals(0, bootClient.allCalls, "zero dispatches on boot ${it + 1}")
        }
        // The due timers keep firing while blocked: still zero dispatches and zero fabricated rows.
        val blockedClient = CountingClient()
        val blocked = engine(blockedClient, store, FixedClock(baseNow))
        repeat(3) { blocked.runDueExchange() }
        assertEquals(0, blockedClient.allCalls, "due timers dispatch nothing while blocked")
        assertEquals(messagesBefore, store.recentMessages(50).size, "no fabricated rows while blocked")
        assertEquals(costsBefore, store.recentCosts(50).size, "no provider spend while blocked")
        // The pending turn, force state and evidence are preserved exactly.
        assertNotNull(store.get(CompanionEngine.KEY_PENDING_TURN), "the pending turn survives while blocked")
        assertEquals("1", store.get(CompanionEngine.KEY_FORCE), "force state survives while blocked")

        // Restore valid same-store data (a restore replaces the stored card bytes outright; saveCharacter
        // rightly refuses to write over a card it cannot read): exactly one recovery path follows.
        store.put(
            CompanionEngine.KEY_CHARACTER,
            lenientJson.encodeToString(CharacterCard.serializer(), CharacterCard(name = "Asha", userName = "G", city = "Pune", stage = "middle")),
        )
        val restoredClient = CountingClient()
        val restored = engine(restoredClient, store, FixedClock(baseNow + 1))
        assertEquals(Readiness.Ready, restored.readiness())
        val due = assertNotNull(restored.recoverPendingWork(), "the interrupted turn is recovered once")
        assertNull(store.get(CompanionEngine.KEY_PENDING_TURN))
        (restored.clock as FixedClock).time = maxOf(restored.clock.now(), due)
        val out = restored.runDueExchange()
        assertTrue(out is ExchangeOutcome.Replied, "the recovered turn answers exactly once: $out")
        assertEquals(
            1, store.recentMessages(50).count { it.role == Role.COMPANION && it.deletedAt == null },
            "one reply, never a duplicate",
        )
        // A second boot after recovery runs nothing again.
        val afterClient = CountingClient()
        val after = engine(afterClient, store, FixedClock(baseNow + 2))
        bootWork(after)
        assertEquals(0, afterClient.allCalls, "no replay after the one recovery path")
    }

    @Test fun aDifferentStoreRestoreNeverTransfersPendingWorkAcrossPeople() = runTest {
        // Person one's store holds a pending forced turn.
        val storeOne = InMemoryStore()
        val one = engine(CountingClient(), storeOne, FixedClock(baseNow))
        healthy(one)
        one.receiveUserMessage("from person one")
        one.replyNow()
        corruptCard(storeOne)

        // Person two's store is restored over the app (a different-store restore).
        val storeTwo = InMemoryStore()
        val two = engine(CountingClient(), storeTwo, FixedClock(baseNow))
        two.saveCharacter(CharacterCard(name = "Bela", userName = "G", stage = "middle"))
        storeTwo.addMessage(Message(role = Role.USER, text = "unresolved from the restored copy", createdAt = baseNow))
        storeTwo.put(CompanionEngine.KEY_DUE, baseNow.toString())
        // The restore boundary: the old store generation is superseded and unresolved work waits for review.
        Readiness.bumpStoreGeneration(storeTwo)
        Entry.markReviewPending(storeTwo)
        two.adoptStoreGeneration()

        assertEquals(Readiness.PendingReview, two.readiness())
        assertNull(two.recoverPendingWork(), "nothing replays across people without an explicit review")
        val before = storeTwo.recentMessages(50).size
        two.runDueExchange()
        assertEquals(before, storeTwo.recentMessages(50).size, "no rows are fabricated for the restored person")
        assertNull(storeOne.get(CompanionEngine.KEY_LAST_ANSWERED), "person one's pending work is untouched")
        assertEquals(0, storeTwo.recentCosts(50).size)

        // The explicit review resolves the restored person's turn once; person one's work never crosses.
        assertNotNull(two.retryPendingReview(), "the explicit review is the one recovery path")
        assertEquals(Readiness.Ready, two.readiness())
        assertNull(storeOne.get(CompanionEngine.KEY_LAST_ANSWERED), "person one's work stays in person one's store")
    }

    @Test fun aStaleGenerationDropsLateWorkInsteadOfRunningOnNewData() = runTest {
        val store = InMemoryStore()
        val client = CountingClient()
        val e = engine(client, store, FixedClock(baseNow))
        healthy(e)
        e.receiveUserMessage("hey")
        e.replyNow()
        // A restore replaces the store generation while this engine (and its callbacks) are still live.
        Readiness.bumpStoreGeneration(store)
        assertFalse(e.generationIsCurrent())
        assertNull(e.recoverPendingWork(), "a late callback from the old generation drops")
        assertEquals(ExchangeOutcome.Nothing, e.runDueExchange())
        assertEquals(0, client.allCalls)
        assertEquals("1", store.get(CompanionEngine.KEY_FORCE), "the evidence is preserved, not consumed")
    }
}