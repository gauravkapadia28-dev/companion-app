package com.companionapp.core

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.test.runTest
import java.time.LocalDate
import java.time.LocalTime
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Repair F-02 and Codex recovery checks: forcedness is durable through interruption, caps, retry and restart. */
class ForcedRecoveryTest {
    private val zone = FixedClock(0)
    private fun at(h: Int, m: Int = 0): Long = zone.at(LocalDate.of(2026, 12, 12), LocalTime.of(h, m))
    private val readJson = """{"wants":"chat","mood":"fine","tone":"light","situation":"banter","matters":1,"topics":[],"query":"","needs_reply":true,"sincere_ai_question":false,"crisis":false,"note":""}"""
    private val readNoReply = readJson.replace("\"needs_reply\":true", "\"needs_reply\":false")
    private val settings = UserSettings(pacing = false, slipOneIn = 0.0, outreach = false, web = false, evolution = false, dailyCapUsd = 5.0)
    private fun isRead(msgs: List<ChatMessage>) = msgs.first().content.contains("You read the newest")

    private fun engine(
        client: OpenRouterClient, store: Store = InMemoryStore(), clock: FixedClock = FixedClock(at(20)),
        seed: Int = 7, st: UserSettings = settings,
    ): CompanionEngine {
        val b = repoBehaviour()
        return CompanionEngine(store, Router(client, store, { b }, { st }, clock), { b }, { st }, clock, Random(seed))
            .also { it.saveCharacter(CharacterCard(name = "Asha", userName = "G", city = "Pune", stage = "middle")) }
    }

    @Test fun cancellationKeepsForceAndResumedForcedTurnNeverQuietAcks() = runTest {
        for (seed in 1..4) {
            val clock = FixedClock(at(20))
            var cancelled = true
            var composes = 0
            val client = FakeClient { _, msgs ->
                when {
                    isRead(msgs) -> if (cancelled) throw CancellationException("job replaced") else readNoReply
                    else -> {
                        composes++
                        if (composes == 1) """{"move":"none"}""" else """{"move":"reply","bubbles":["here now"]}"""
                    }
                }
            }
            val e = engine(client, clock = clock, seed = seed)
            clock.time = e.receiveUserMessage("ok")
            assertNotNull(e.replyNow())
            try { e.runDueExchange() } catch (_: CancellationException) {}
            assertNotNull(e.dueAt(), "due time is restored on cancellation")
            assertEquals("1", e.store.get(CompanionEngine.KEY_FORCE), "force stays durable across cancellation")
            assertTrue(e.forcedTurnPending())
            assertNull(e.store.get(CompanionEngine.KEY_PENDING_TURN), "cancellation is not a stuck in-progress turn")

            cancelled = false
            clock.time = maxOf(clock.time, e.dueAt()!!)
            val out = e.runDueExchange() as ExchangeOutcome.Replied
            assertEquals(listOf("here now"), out.messages.map { it.text }, "the resumed forced turn rejects silence (seed $seed)")
            val d = assertNotNull(e.decisionFor(out.messages.first().exchangeId!!))
            assertTrue(d.forced && !d.quietAck, "resumed turn is still forced and never a quiet ack")
            assertNull(e.store.get(CompanionEngine.KEY_FORCE))
        }
    }

    @Test fun capDeferredForcedTurnRemainsForcedAndDoesNotLoop() = runTest {
        val store = InMemoryStore()
        val clock = FixedClock(at(20))
        val st = settings.copy(dailyCapUsd = 0.5)
        store.addCost(CostEntry(at = clock.now(), job = "compose", model = "m", provider = null, promptTokens = 0,
            completionTokens = 0, cachedTokens = 0, costUsd = 0.5, latencyMs = 1, ok = true))
        var composes = 0
        val client = FakeClient { _, msgs ->
            if (isRead(msgs)) readJson else {
                composes++
                if (composes == 1) """{"move":"none"}""" else """{"move":"reply","bubbles":["here now"]}"""
            }
        }
        val e = engine(client, store, clock, st = st)
        e.receiveUserMessage("hey")
        e.replyNow()
        val capped = e.runDueExchange()
        assertTrue(capped is ExchangeOutcome.Failed)
        assertEquals(clock.nextCapResetAt(), capped.nextDueAt, "the cap defers to midnight, never a tight retry loop")
        assertEquals("1", e.store.get(CompanionEngine.KEY_FORCE), "forcedness survives cap deferral")
        assertTrue(e.forcedTurnPending())
        clock.time = assertNotNull(capped.nextDueAt)
        val out = e.runDueExchange()
        assertTrue(out is ExchangeOutcome.Replied,
            "the deferred run at midnight should answer; got $out, due=${e.dueAt()}, costs=${store.recentCosts(10)}")
        val replied = out as ExchangeOutcome.Replied
        assertEquals(listOf("here now"), replied.messages.map { it.text })
        assertTrue(e.decisionFor(replied.messages.first().exchangeId!!)!!.forced, "the deferred forced run stays forced")
    }

    @Test fun tryAgainAfterAFailedForcedTurnCannotQuietAck() = runTest {
        val clock = FixedClock(at(20))
        var open = false
        var composes = 0
        val client = FakeClient { _, msgs ->
            if (isRead(msgs)) readNoReply else {
                composes++
                when {
                    !open -> """{"move":"reply","bubbles":[""]}"""
                    composes == 3 -> """{"move":"none"}"""
                    else -> """{"move":"reply","bubbles":["here now"]}"""
                }
            }
        }
        val e = engine(client)
        clock.time = e.receiveUserMessage("hey")
        e.replyNow()
        val failed = e.runDueExchange()
        assertTrue(failed is ExchangeOutcome.Failed, "an always-empty forced turn ends in a recoverable failure")
        val notice = e.store.recentMessages(10).last { it.kind == Message.KIND_NOTICE }
        assertTrue(e.canTryAgain(notice))
        assertEquals("1", e.store.get(CompanionEngine.KEY_FORCE), "force is kept for Try again")

        open = true
        e.store.put(CompanionEngine.KEY_DUE, clock.now().toString())
        val again = e.runDueExchange() as ExchangeOutcome.Replied
        assertEquals(listOf("here now"), again.messages.map { it.text }, "Try again answers in words, never a quiet ack")
        val d = assertNotNull(e.decisionFor(again.messages.first().exchangeId!!))
        assertTrue(d.forced && !d.quietAck)
    }

    @Test fun orphanForceIsIgnoredAndACompletedForcedTurnDoesNotForceTheNextMessage() = runTest {
        val clock = FixedClock(at(20))
        val client = FakeClient { _, msgs -> if (isRead(msgs)) readJson else """{"move":"reply","bubbles":["hi"]}""" }
        val e = engine(client, clock = clock)
        clock.time = e.receiveUserMessage("hello")
        e.store.put(CompanionEngine.KEY_FORCE, "1")
        e.store.put(CompanionEngine.KEY_FORCE_TURN, "m:999999")
        e.store.put(CompanionEngine.KEY_DUE, clock.now().toString())
        val orphan = e.runDueExchange() as ExchangeOutcome.Replied
        val d1 = assertNotNull(e.decisionFor(orphan.messages.first().exchangeId!!))
        assertFalse(d1.forced, "an orphan force with no matching turn is ignored")
        assertNull(e.store.get(CompanionEngine.KEY_FORCE))

        clock.time = orphan.messages.maxOf { it.deliverAt } + 60_000
        e.receiveUserMessage("second")
        e.replyNow()
        val forced = e.runDueExchange() as ExchangeOutcome.Replied
        assertTrue(e.decisionFor(forced.messages.first().exchangeId!!)!!.forced)
        assertNull(e.store.get(CompanionEngine.KEY_FORCE))
        clock.time = forced.messages.maxOf { it.deliverAt } + 60_000
        e.receiveUserMessage("unrelated")
        val next = e.runDueExchange() as ExchangeOutcome.Replied
        assertFalse(e.decisionFor(next.messages.first().exchangeId!!)!!.forced, "force applied once to its intended turn")
    }

    @Test fun processDeathMidExchangeRecoversDurablyAndAnswersOnceStillForced() = runTest {
        val store = InMemoryStore()
        val clock = FixedClock(at(20))
        val dying = FakeClient { _, _ -> throw Error("simulated process death") }
        val first = engine(dying, store, clock)
        first.receiveUserMessage("you there?")
        first.replyNow()
        try { first.runDueExchange() } catch (_: Error) {}
        // Abrupt death leaves the pending-turn marker and forcedness, with no due time yet.
        assertNotNull(store.get(CompanionEngine.KEY_PENDING_TURN))
        assertEquals("1", store.get(CompanionEngine.KEY_FORCE))
        assertNull(store.get(CompanionEngine.KEY_DUE))

        val working = FakeClient { _, msgs ->
            if (isRead(msgs)) readJson else """{"move":"reply","bubbles":["here now"]}"""
        }
        val restarted = engine(working, store, clock)
        val recovered = assertNotNull(restarted.recoverPendingWork())
        assertEquals(clock.now(), recovered, "an interrupted unanswered turn is due now")
        assertNull(store.get(CompanionEngine.KEY_PENDING_TURN))
        clock.time = maxOf(clock.time, recovered)
        val out = restarted.runDueExchange() as ExchangeOutcome.Replied
        assertEquals(listOf("here now"), out.messages.map { it.text })
        assertTrue(restarted.decisionFor(out.messages.first().exchangeId!!)!!.forced, "the recovered turn is still forced")
        assertNull(store.get(CompanionEngine.KEY_FORCE))
        assertTrue(restarted.runDueExchange() is ExchangeOutcome.Nothing, "no duplicate second run")
        assertEquals(1, store.recentMessages(50).count { it.role == Role.COMPANION && it.kind == Message.KIND_TEXT })
    }

    @Test fun interruptedMultiBubbleWriteCannotCommitHalfAReply() = runTest {
        val backing = InMemoryStore()
        val clock = FixedClock(at(20))
        val client = FakeClient { _, msgs ->
            if (isRead(msgs)) readJson else """{"move":"reply","bubbles":["one","two"]}"""
        }
        class InterruptedWrite : Error()
        val interrupted = object : Store by backing {
            var writes = 0
            override fun addMessage(m: Message): Long {
                if (m.role == Role.COMPANION && ++writes == 2) throw InterruptedWrite()
                return backing.addMessage(m)
            }
        }
        val first = engine(client, interrupted, clock)
        first.receiveUserMessage("hey")
        first.replyNow()
        kotlin.test.assertFailsWith<InterruptedWrite> { first.runDueExchange() }
        assertTrue(backing.recentMessages(20).none { it.role == Role.COMPANION })
        val resumed = engine(client, backing, clock)
        assertEquals(clock.now(), resumed.recoverPendingWork())
        val out = resumed.runDueExchange() as ExchangeOutcome.Replied
        assertEquals(listOf("one", "two"), out.messages.map { it.text })
        assertNull(resumed.recoverPendingWork())
        assertFalse(resumed.forcedTurnPending())
    }

    @Test fun recoveryOfAPersistedReplyCommitsCompletionWithoutDuplicatingSideEffects() = runTest {
        val store = InMemoryStore()
        val clock = FixedClock(at(20))
        val client = FakeClient { _, msgs -> if (isRead(msgs)) readJson else """{"move":"reply","bubbles":["here now"]}""" }
        val e = engine(client, store, clock)
        clock.time = e.receiveUserMessage("hey")
        val userId = store.recentMessages(10).last { it.role == Role.USER }.id
        e.replyNow()
        val out = e.runDueExchange() as ExchangeOutcome.Replied
        val exchangeId = out.messages.first().exchangeId!!
        // Simulate death after bubbles were persisted but before lastAnswered/force/pending were committed.
        store.put(CompanionEngine.KEY_LAST_ANSWERED, null)
        store.put(CompanionEngine.KEY_FORCE, "1")
        store.put(CompanionEngine.KEY_FORCE_TURN, "m:$userId")
        store.put(CompanionEngine.KEY_PENDING_TURN, "$exchangeId|${clock.now()}|$userId|")
        val before = Triple(
            store.recentMessages(50).size,
            store.memories().size to e.loops.all().size,
            store.recentCosts(100).size to store.get("image.request"),
        )
        val frictionBefore = e.life.frictionNow(clock.now())
        val restarted = engine(FakeClient { _, _ -> error("recovery must not call a model") }, store, clock)
        assertNull(restarted.recoverPendingWork(), "a persisted reply needs no new schedule")
        assertEquals(userId.toString(), store.get(CompanionEngine.KEY_LAST_ANSWERED))
        assertNull(store.get(CompanionEngine.KEY_PENDING_TURN))
        assertNull(store.get(CompanionEngine.KEY_FORCE))
        assertEquals(before.first, store.recentMessages(50).size, "no duplicate reply bubble")
        assertEquals(before.second.first, store.memories().size, "no duplicate memory side effect")
        assertEquals(before.second.second, restarted.loops.all().size, "no duplicate loop side effect")
        assertEquals(frictionBefore, restarted.life.frictionNow(clock.now()), "fixture state unchanged")
        assertEquals(before.third.first, store.recentCosts(100).size, "no duplicate charge")
        assertEquals(before.third.second, store.get("image.request"), "no duplicate picture request")
        assertTrue(restarted.runDueExchange() is ExchangeOutcome.Nothing)
    }

    @Test fun cancellationKeepsTheReactionCueForAReactionOnlyForcedTurn() = runTest {
        val store = InMemoryStore()
        val clock = FixedClock(at(20))
        var cancelled = true
        val client = FakeClient { _, msgs ->
            when {
                isRead(msgs) -> if (cancelled) throw CancellationException("job replaced") else readNoReply
                else -> """{"move":"reply","bubbles":["here now"]}"""
            }
        }
        val e = engine(client, store, clock)
        val theirs = store.addMessage(Message(role = Role.COMPANION, text = "ok", createdAt = clock.now() - 1_000,
            deliverAt = clock.now() - 1_000))
        e.reactAsUser(theirs, "😂")
        assertNotNull(e.dueAt(), "a reaction set a due time")
        assertNotNull(e.replyNow())
        try { e.runDueExchange() } catch (_: CancellationException) {}
        assertEquals("$theirs|😂", store.get(CompanionEngine.KEY_REACTION_CUE), "the cue is not consumed before success")
        assertEquals("1", store.get(CompanionEngine.KEY_FORCE))
        cancelled = false
        clock.time = maxOf(clock.time, assertNotNull(e.dueAt()))
        val out = e.runDueExchange() as ExchangeOutcome.Replied
        assertEquals(listOf("here now"), out.messages.map { it.text }, "the reaction-only forced turn answers in words")
        assertTrue(e.decisionFor(out.messages.first().exchangeId!!)!!.forced)
        assertNull(store.get(CompanionEngine.KEY_REACTION_CUE), "cue consumed once on success")
        assertNull(store.get(CompanionEngine.KEY_FORCE))
    }

    @Test fun forcedTurnDeliversImmediatelyAndNormalPacingResumesNextTurn() = runTest {
        val paced = settings.copy(pacing = true)
        val clock = FixedClock(at(20))
        val client = FakeClient { _, msgs ->
            if (isRead(msgs)) readJson else """{"move":"reply","bubbles":["first bubble","second bubble"]}"""
        }
        val e = engine(client, clock = clock, st = paced)
        val pacedDue = e.receiveUserMessage("are you there?")
        assertTrue(pacedDue > clock.now(), "an ordinary turn is paced")
        e.replyNow()
        val out = e.runDueExchange() as ExchangeOutcome.Replied
        assertTrue(out.messages.size >= 2)
        for (m in out.messages) {
            assertEquals(clock.now(), m.deliverAt, "forced bubbles have no artificial wait")
            assertEquals(0L, m.typingMs, "no artificial typing delay on a forced turn")
            assertTrue(m.visibleAt(clock.now()), "the first written bubble is visible at completion")
        }
        assertEquals(clock.now(), out.lastDeliverAt)

        // Normal timing resumes on the next (unforced) turn.
        clock.time = out.lastDeliverAt + 60_000
        val nextDue = e.receiveUserMessage("one more thing")
        assertTrue(nextDue > clock.now(), "the next turn is paced normally again")
        clock.time = nextDue
        val next = e.runDueExchange() as ExchangeOutcome.Replied
        assertTrue(next.lastDeliverAt > nextDue, "the ordinary turn uses read/typing pacing again")
        assertTrue(next.messages.any { it.typingMs > 0 }, "typing delay is back on the next turn")
    }
}
