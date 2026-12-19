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

/**
 * Round 3, Phase A: reply control. A forced ("Get reply now") turn always ends in a visible reply or a
 * recoverable error, never in silence; the waiting status is clear; races never lose or duplicate messages.
 */
class ReplyControlTest {
    private val zoneClock = FixedClock(0)
    private fun at(h: Int, m: Int = 0): Long =
        zoneClock.at(LocalDate.of(2026, 12, 12), LocalTime.of(h, m)) // a Saturday evening

    private val readJson = """{"wants":"chat","mood":"fine","tone":"light","situation":"banter","matters":1,"topics":[],"query":"","needs_reply":true,"sincere_ai_question":false,"crisis":false,"note":""}"""
    private val readNoReply = readJson.replace("\"needs_reply\":true", "\"needs_reply\":false")

    private fun engine(
        client: OpenRouterClient,
        seed: Int = 7,
        card: CharacterCard = CharacterCard(name = "Asha", userName = "G", city = "Pune", stage = "middle"),
        settings: UserSettings = UserSettings(slipOneIn = 0.0),
    ): Pair<CompanionEngine, FixedClock> {
        val store = InMemoryStore()
        val clock = FixedClock(at(20))
        val b = repoBehaviour()
        val e = CompanionEngine(store, Router(client, store, { b }, { settings }, clock), { b }, { settings }, clock, Random(seed))
        e.saveCharacter(card)
        return e to clock
    }

    private fun isRead(msgs: List<ChatMessage>) = msgs.first().content.contains("You read the newest")

    @Test fun forcedReplyNeverQuietAcksWhenReaderSaysNoReplyNeeded() = runTest {
        val client = FakeClient { _, msgs ->
            if (isRead(msgs)) readNoReply else """{"move":"reply","bubbles":["here now"]}"""
        }
        // Every seed would be a coin flip on an unforced turn; forced never quiets.
        for (seed in 1..12) {
            val (e, _) = engine(client, seed)
            e.receiveUserMessage("ok")
            e.replyNow()
            val out = e.runDueExchange() as ExchangeOutcome.Replied
            assertTrue(out.messages.any { it.kind == Message.KIND_TEXT && it.text.isNotBlank() },
                "forced reply must be visible (seed $seed)")
            val d = assertNotNull(e.decisionFor(out.messages.first().exchangeId!!))
            assertTrue(d.forced)
            assertFalse(d.quietAck, "forced turn never quiet-acks (seed $seed)")
        }
    }

    @Test fun unforcedMoveNoneAndQuietAckStayPossible() = runTest {
        var composes = 0
        val client = FakeClient { _, msgs ->
            if (isRead(msgs)) readJson else { composes++; """{"move":"none"}""" }
        }
        val (e, clock) = engine(client)
        clock.time = maxOf(clock.time, e.receiveUserMessage("haha"))
        val out = e.runDueExchange() as ExchangeOutcome.Replied
        assertTrue(out.messages.isEmpty(), "unforced move none stays silent")
        assertEquals(1, composes, "unforced silence is not re-composed")
    }

    @Test fun forcedMoveNoneIsRecomposedIntoAWrittenReply() = runTest {
        var composes = 0
        val prompts = mutableListOf<String>()
        val client = FakeClient { _, msgs ->
            if (isRead(msgs)) readJson else {
                composes++
                prompts += msgs.last().content
                if (composes == 1) """{"move":"none"}""" else """{"move":"reply","bubbles":["hey, here now"]}"""
            }
        }
        val (e, _) = engine(client)
        e.receiveUserMessage("you there?")
        e.replyNow()
        val out = e.runDueExchange() as ExchangeOutcome.Replied
        assertEquals(listOf("hey, here now"), out.messages.map { it.text })
        assertEquals(2, composes, "one bounded re-compose")
        assertTrue(prompts.last().contains("asked for a reply now"), "the re-compose asks for words")
    }

    @Test fun forcedReactionOnlyIsRecomposedIntoAWrittenReply() = runTest {
        var composes = 0
        val client = FakeClient { _, msgs ->
            if (isRead(msgs)) readJson else {
                composes++
                if (composes == 1) """{"move":"reaction","reaction":"😂","bubbles":[]}"""
                else """{"move":"reply","bubbles":["lol ok here"]}"""
            }
        }
        val (e, _) = engine(client)
        e.receiveUserMessage("guess what")
        e.replyNow()
        val out = e.runDueExchange() as ExchangeOutcome.Replied
        assertTrue(out.messages.any { it.kind == Message.KIND_TEXT && it.text.isNotBlank() },
            "reaction-only is overridden by a written reply")
        assertEquals(2, composes)
    }

    @Test fun forcedReactionOnlyWithFrictionSuppressedEmojiStillReplies() = runTest {
        var composes = 0
        val client = FakeClient { _, msgs ->
            if (isRead(msgs)) readJson else {
                composes++
                if (composes == 1) """{"move":"reaction","reaction":"🙄","bubbles":[]}"""
                else """{"move":"reply","bubbles":["fine, here"]}"""
            }
        }
        val (e, clock) = engine(client)
        e.life.applyFriction(1, "they laughed at my plans", "none", emptyList(), clock.now())
        e.receiveUserMessage("you there?")
        e.replyNow()
        val out = e.runDueExchange() as ExchangeOutcome.Replied
        assertEquals(listOf("fine, here"), out.messages.map { it.text })
        assertEquals(2, composes)
    }

    @Test fun forcedEmptyBubblesAndPolishStrippedAllAreRecomposed() = runTest {
        for (first in listOf("""{"move":"reply","bubbles":[""]}""", """{"move":"reply","bubbles":["don't leave. please stay."]}""")) {
            var composes = 0
            val client = FakeClient { _, msgs ->
                if (isRead(msgs)) readJson else {
                    composes++
                    if (composes == 1) first else """{"move":"reply","bubbles":["still here"]}"""
                }
            }
            val (e, _) = engine(client)
            e.receiveUserMessage("hey")
            e.replyNow()
            val out = e.runDueExchange() as ExchangeOutcome.Replied
            assertEquals(listOf("still here"), out.messages.map { it.text }, "first was '$first'")
            assertEquals(2, composes)
        }
    }

    @Test fun forcedLongReplyReAskThatComesBackEmptyStillReplies() = runTest {
        var composes = 0
        val card = CharacterCard(name = "Asha", userName = "G", city = "Pune", stage = "middle",
            voice = VoiceProfile(usualWordsMax = 3))
        val client = FakeClient { _, msgs ->
            if (isRead(msgs)) readJson else {
                composes++
                when (composes) {
                    1 -> """{"move":"reply","bubbles":["this first draft runs on quite a bit past the usual short limit here"]}"""
                    2 -> """{"move":"reply","bubbles":[]}"""
                    else -> """{"move":"reply","bubbles":["ok short"]}"""
                }
            }
        }
        val (e, _) = engine(client, card = card)
        e.receiveUserMessage("hey")
        e.replyNow()
        val out = e.runDueExchange() as ExchangeOutcome.Replied
        assertEquals(listOf("ok short"), out.messages.map { it.text })
        assertEquals(3, composes, "length re-ask, then the one forced re-compose")
    }

    @Test fun forcedTurnThatStaysEmptyEndsInARecoverableErrorWithTryAgain() = runTest {
        var empty = true
        val client = FakeClient { _, msgs ->
            if (isRead(msgs)) readJson else if (empty) """{"move":"reply","bubbles":[""]}""" else """{"move":"reply","bubbles":["here now"]}"""
        }
        val (e, clock) = engine(client)
        e.receiveUserMessage("hey")
        e.replyNow()
        val out = e.runDueExchange()
        assertTrue(out is ExchangeOutcome.Failed, "never silence: $out")
        val notice = e.store.recentMessages(10).last { it.kind == Message.KIND_NOTICE }
        assertEquals(NoticeKind.FAILED_REPLY, Notices.kind(notice))
        assertTrue(e.canTryAgain(notice), "the failed forced turn is recoverable")
        assertTrue(e.store.recentMessages(50).none { it.role == Role.COMPANION && it.kind == Message.KIND_TEXT })
        // Try again answers the same message once the model returns words.
        empty = false
        e.store.put(CompanionEngine.KEY_DUE, clock.time.toString())
        val again = e.runDueExchange() as ExchangeOutcome.Replied
        assertEquals(listOf("here now"), again.messages.map { it.text })
        assertFalse(e.canTryAgain(notice))
    }

    @Test fun replyNowIsIdempotentAndGenerationShowsAsReplying() = runTest {
        var composes = 0
        lateinit var eRef: CompanionEngine
        val client = FakeClient { _, msgs ->
            if (isRead(msgs)) readJson else {
                composes++
                assertTrue(eRef.replying(), "the in-flight flag is set while generating")
                """{"move":"reply","bubbles":["hey"]}"""
            }
        }
        val (e, clock) = engine(client)
        eRef = e
        val firstDue = e.receiveUserMessage("hi")
        assertTrue(firstDue > clock.now(), "pacing delays an ordinary turn")
        assertFalse(e.replying())
        val a = e.replyNow()
        val b = e.replyNow() // a double tap
        assertEquals(clock.now(), a)
        assertEquals(a, b, "idempotent")
        val out = e.runDueExchange() as ExchangeOutcome.Replied
        assertEquals(1, composes, "only one exchange ran")
        assertTrue(out.messages.isNotEmpty())
        assertFalse(e.replying(), "the flag clears after the exchange")
        assertNull(e.dueAt(), "no second exchange is queued")
        assertTrue(e.runDueExchange() is ExchangeOutcome.Nothing)
        // The next turn keeps normal timing.
        clock.time = out.messages.maxOf { it.deliverAt } + 60_000
        val next = e.receiveUserMessage("again")
        assertTrue(next > clock.now(), "next turn is paced normally, not forced")
    }

    @Test fun messageReceivedDuringQuietAckExchangeKeepsItsDueTime() = runTest {
        var injected = false
        lateinit var eRef: CompanionEngine
        val client = FakeClient { _, msgs ->
            if (isRead(msgs)) {
                if (!injected) {
                    injected = true
                    eRef.receiveUserMessage("one more thing")
                    readNoReply
                } else readJson
            } else """{"move":"reply","bubbles":["mm"]}"""
        }
        var checked = 0
        for (seed in 1..16) {
            injected = false
            val (e, clock) = engine(client, seed)
            eRef = e
            clock.time = maxOf(clock.time, e.receiveUserMessage("ok"))
            val out = e.runDueExchange()
            out as ExchangeOutcome.Replied
            if (out.messages.isEmpty()) {
                checked++
                val due = assertNotNull(e.dueAt(), "the message received mid-exchange is still scheduled (seed $seed)")
                assertTrue(due >= clock.now(), "a real due time was kept")
                // Running at that due time answers the waiting message.
                clock.time = maxOf(clock.time, due)
                val next = e.runDueExchange()
                assertTrue(next is ExchangeOutcome.Replied && next.messages.isNotEmpty(),
                    "the waiting message gets its answer, not silence")
            }
        }
        assertTrue(checked > 0, "at least one seed produced a quiet acknowledgment")
    }

    @Test fun messageReceivedDuringFailedExchangeKeepsItsDueTime() = runTest {
        var injected = false
        lateinit var eRef: CompanionEngine
        val client = FakeClient { _, msgs ->
            if (isRead(msgs)) {
                if (!injected) {
                    injected = true
                    eRef.receiveUserMessage("one more thing")
                }
                readJson
            } else throw java.io.IOException("network down")
        }
        val (e, clock) = engine(client)
        eRef = e
        clock.time = maxOf(clock.time, e.receiveUserMessage("hey"))
        val out = e.runDueExchange()
        assertTrue(out is ExchangeOutcome.Failed)
        assertNotNull(out.nextDueAt, "the failed exchange reports the waiting message's due time")
        assertNotNull(e.dueAt(), "and keeps it scheduled")
        assertFalse(e.replying())
    }

    @Test fun cancellationNeverSurfacesARawError() = runTest {
        val client = FakeClient { _, msgs ->
            if (isRead(msgs)) readJson else throw CancellationException("StandaloneCoroutine was cancelled")
        }
        val (e, clock) = engine(client)
        clock.time = e.receiveUserMessage("hey")
        var thrown = false
        try { e.runDueExchange() } catch (_: CancellationException) { thrown = true }
        assertTrue(thrown)
        assertNotNull(e.dueAt(), "the due time is restored so it runs again")
        assertTrue(e.store.recentMessages(50).none { it.kind == Message.KIND_NOTICE && "cancel" in it.text.lowercase() },
            "no raw cancellation error is shown")
        assertFalse(e.replying())
    }
}
