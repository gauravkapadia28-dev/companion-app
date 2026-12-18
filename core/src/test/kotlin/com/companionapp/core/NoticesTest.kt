package com.companionapp.core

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

/** Round 1 step 18: chat notices with actions (Try again on a failed reply, Change cap on the cap notice). */
class NoticesTest {
    private val zoneClock = FixedClock(0)
    private fun at(h: Int, m: Int = 0): Long = zoneClock.at(LocalDate.of(2026, 12, 12), LocalTime.of(h, m))

    private val readJson = """{"wants":"chat","mood":"fine","tone":"light","situation":"banter","matters":1,"topics":[],"query":"","needs_reply":true,"sincere_ai_question":false,"crisis":false,"note":""}"""
    private val replyJson = """{"move":"reply","bubbles":["ok then"]}"""

    private fun engine(cap: Double = 5.0, fail: () -> Boolean = { false }): Pair<CompanionEngine, FixedClock> {
        val client = FakeClient { _, msgs ->
            if (fail()) throw LlmException("the service is down", 503)
            if (msgs.first().content.contains("You read the newest")) readJson else replyJson
        }
        val store = InMemoryStore()
        val clock = FixedClock(at(20))
        val b = repoBehaviour()
        val settings = UserSettings(slipOneIn = 0.0, pacing = false, dailyCapUsd = cap)
        val e = CompanionEngine(store, Router(client, store, { b }, { settings }, clock), { b }, { settings }, clock, Random(7))
        e.saveCharacter(CharacterCard(name = "Asha", userName = "G", city = "Pune", stage = "middle"))
        return e to clock
    }

    @Test fun noticesReadTheirKindAndPlainLine() {
        val failed = Message(role = Role.SYSTEM, createdAt = 0L, kind = Message.KIND_NOTICE,
            text = "Couldn't get a reply: the service is down. Send another message to try again.")
        assertEquals(NoticeKind.FAILED_REPLY, Notices.kind(failed))
        assertEquals("Couldn't get a reply.", Notices.title(failed))
        assertEquals("the service is down. Send another message to try again.", Notices.detail(failed))
        assertEquals("Try again", Notices.actionLabel(failed))

        val cap = Message(role = Role.SYSTEM, createdAt = 0L, kind = Message.KIND_NOTICE,
            text = "Daily spending cap reached (\$2.00). It will answer once the cap resets at midnight or you raise it in Settings.")
        assertEquals(NoticeKind.CAP_REACHED, Notices.kind(cap))
        assertEquals(2.0, Notices.capAmount(cap))
        assertEquals("Today's cap of \$2.00 is reached. Replies pause until midnight.", Notices.title(cap))
        assertEquals("", Notices.detail(cap), "the cap notice has no technical line behind a tap")
        assertEquals("Change cap", Notices.actionLabel(cap))

        val other = Message(role = Role.SYSTEM, createdAt = 0L, kind = Message.KIND_NOTICE, text = "Something else happened.")
        assertEquals(NoticeKind.OTHER, Notices.kind(other))
        assertNull(Notices.actionLabel(other))
        assertEquals("Something else happened.", Notices.title(other))
    }

    @Test fun aFailedReplyOffersTryAgainUntilTheReplyArrives() = runTest {
        var fail = true
        val (e, clock) = engine { fail }
        clock.time = maxOf(clock.time, e.receiveUserMessage("hey"))
        assertTrue(e.runDueExchange() is ExchangeOutcome.Failed)

        val notice = e.store.recentMessages(10).last { it.kind == Message.KIND_NOTICE }
        assertEquals(NoticeKind.FAILED_REPLY, Notices.kind(notice))
        assertTrue(e.canTryAgain(notice), "a failed reply that nobody has answered yet offers Try again")

        // Try again sets the due time to now and runs the same exchange; nothing is sent again.
        fail = false
        e.store.put(CompanionEngine.KEY_DUE, clock.time.toString())
        assertTrue(e.runDueExchange() is ExchangeOutcome.Replied)
        assertFalse(e.canTryAgain(notice), "the button goes once a reply has landed")
        assertEquals(1, e.store.recentMessages(50).count { it.role == Role.USER }, "nothing was resent")
    }

    @Test fun aNewerFailureTakesOverTryAgain() = runTest {
        val (e, clock) = engine { true }
        clock.time = maxOf(clock.time, e.receiveUserMessage("hey"))
        e.runDueExchange()
        val first = e.store.recentMessages(10).last { it.kind == Message.KIND_NOTICE }

        clock.time = maxOf(clock.time, e.receiveUserMessage("still there?"))
        e.runDueExchange()
        val second = e.store.recentMessages(10).last { it.kind == Message.KIND_NOTICE }
        assertFalse(e.canTryAgain(first), "only the newest failed notice carries the button")
        assertTrue(e.canTryAgain(second))
    }

    @Test fun aCapNoticeWakesWhenTheCapIsRaised() = runTest {
        val (e, clock) = engine(cap = 0.000001)
        clock.time = maxOf(clock.time, e.receiveUserMessage("hey"))
        assertTrue(e.runDueExchange() is ExchangeOutcome.Failed)

        val notice = e.store.recentMessages(10).last { it.kind == Message.KIND_NOTICE }
        assertEquals(NoticeKind.CAP_REACHED, Notices.kind(notice))
        assertEquals(0.0, Notices.capAmount(notice))
        assertEquals("Today's cap of \$0.00 is reached. Replies pause until midnight.", Notices.title(notice))
        assertFalse(e.canTryAgain(notice), "a cap notice never offers Try again")
        val due = e.dueAt()
        assertNotNull(due)
        assertTrue(due > clock.time, "the capped exchange waits for midnight")

        // $3.00 was spent today: a $2.00 cap still can't cover it.
        e.store.addCost(CostEntry(at = clock.time, job = "compose", model = "m", provider = "p", promptTokens = 0,
            completionTokens = 0, cachedTokens = 0, costUsd = 3.0, latencyMs = 1, ok = true))
        assertNull(e.wakeAfterCapRaise(2.0))
        assertNull(e.wakeAfterCapRaise(null))
        assertEquals(due, e.dueAt(), "nothing moves while the cap is still too low")

        // Raising it to $5.00 lets the waiting reply go out now.
        assertEquals(clock.time, e.wakeAfterCapRaise(5.0))
        assertEquals(clock.time, e.dueAt())
    }

    @Test fun aGlanceAtOtherNoticesWakesNothing() = runTest {
        val (e, clock) = engine { true }
        clock.time = maxOf(clock.time, e.receiveUserMessage("hey"))
        e.runDueExchange()
        val notice = e.store.recentMessages(10).last { it.kind == Message.KIND_NOTICE }
        assertEquals(NoticeKind.FAILED_REPLY, Notices.kind(notice))
        assertNull(e.wakeAfterCapRaise(100.0), "raising the cap does nothing for a failed reply")
    }
}
