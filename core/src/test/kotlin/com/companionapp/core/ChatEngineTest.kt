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

/** Step 11: reactions that prompt a reply, delete with Undo, and quoting an older message. */
class ChatEngineTest {
    private val day = LocalDate.of(2027, 1, 4) // a Monday
    private val readJson = """{"wants":"chat","mood":"fine","tone":"light","situation":"banter","matters":1,"topics":[],"query":"","needs_reply":true,"sincere_ai_question":false,"crisis":false,"note":""}"""
    private fun readFor(needsReply: Boolean) = readJson.replace("\"needs_reply\":true", "\"needs_reply\":$needsReply")

    private fun engine(client: OpenRouterClient, clock: FixedClock): CompanionEngine {
        val store = InMemoryStore()
        val b = repoBehaviour()
        val settings = UserSettings(pacing = false, slipOneIn = 0.0, outreach = false, web = false)
        return CompanionEngine(store, Router(client, store, { b }, { settings }, clock), { b }, { settings }, clock, Random(7))
            .also { it.saveCharacter(CharacterCard(name = "Asha", userName = "G", city = "Pune")) }
    }

    private fun startClock() = FixedClock(FixedClock(0).at(day, LocalTime.of(10, 0)))

    /** One ordinary exchange, so there is a delivered companion bubble to react to. */
    private suspend fun firstExchange(e: CompanionEngine, clock: FixedClock): Message {
        clock.time = maxOf(clock.time, e.receiveUserMessage("made it home"))
        val out = e.runDueExchange() as ExchangeOutcome.Replied
        clock.time = maxOf(clock.time, out.lastDeliverAt)
        return out.messages.last()
    }

    @Test fun aReactionGetsAReplyFromTheCueAndIsNeverStoredAsAMessage() = runTest {
        val prompts = mutableListOf<String>()
        val client = FakeClient { _, msgs ->
            val sys = msgs.first().content
            if (sys.contains("You read the newest")) readJson
            else {
                prompts += msgs.last().content
                """{"move":"reply","bubbles":["aw thanks"]}"""
            }
        }
        val clock = startClock()
        val e = engine(client, clock)
        val target = firstExchange(e, clock)

        e.reactAsUser(target.id, "❤")
        assertEquals(clock.now(), e.dueAt(), "a reaction schedules an exchange the way a message does")
        val out = e.runDueExchange()
        assertTrue(out is ExchangeOutcome.Replied)
        val bubbles = (out as ExchangeOutcome.Replied).messages.map { it.text }
        assertTrue(bubbles.any { it.contains("aw thanks") }, "the reaction got a reply: $bubbles")
        val cue = prompts.single { "reacted" in it }
        assertTrue("G reacted ❤ to your message #" in cue, "the cue names the message: $cue")
        assertTrue("reaction alone often needs no reply" in cue)
        assertTrue(e.store.recentMessages(50).none { it.role == Role.USER && "❤" in it.text }, "a cue, never a message")
    }

    @Test fun readingFromTheNotificationMarksOnlyTheirMessagesAsSeen() = runTest {
        val client = FakeClient { _, msgs ->
            if (msgs.first().content.contains("You read the newest")) readJson
            else """{"move":"reply","bubbles":["made it"]}"""
        }
        val clock = startClock()
        val e = engine(client, clock)
        val theirs = firstExchange(e, clock)
        val unread = e.receiveUserMessage("one more thing")
        val before = clock.now()
        assertNull(e.store.message(theirs.id)?.seenAt)
        assertNull(e.store.message(unread)?.seenAt)
        clock.time += 60_000
        e.markSeenByUser(listOf(theirs.id, unread, theirs.id))
        assertEquals(clock.now(), e.store.message(theirs.id)?.seenAt, "their message records when you read it")
        assertNull(e.store.message(unread)?.seenAt, "your own message is never marked by your reading")
        // A second read keeps the first time.
        clock.time += 60_000
        e.markSeenByUser(listOf(theirs.id))
        assertTrue(e.store.message(theirs.id)?.seenAt == clock.now() - 60_000 && before < clock.now())
    }

    @Test fun theFirstUnreadFromThemOpensTheChatAtTheOldestUnreadOne() = runTest {
        val client = FakeClient { _, msgs ->
            if (msgs.first().content.contains("You read the newest")) readJson
            else """{"move":"reply","bubbles":["made it","and one more"]}"""
        }
        val clock = startClock()
        val e = engine(client, clock)
        assertNull(e.firstUnreadFromThem())
        val first = firstExchange(e, clock)
        val oldest = e.store.recentMessages(10).first { it.role == Role.COMPANION }
        assertEquals(oldest.id, e.firstUnreadFromThem(), "the oldest unread message of theirs comes first")
        assertTrue(first.id >= oldest.id)
        e.markSeenByUser(listOf(oldest.id))
        val next = e.firstUnreadFromThem()
        assertNotNull(next)
        assertTrue(next > oldest.id, "after reading one, the next unread takes its place")
        e.markSeenByUser(e.store.recentMessages(20).map { it.id })
        assertNull(e.firstUnreadFromThem(), "nothing unread once you have read them all")
    }

    @Test fun aSecondReactionReplacesTheFirstAndTakingItBackCancelsTheWait() = runTest {
        val prompts = mutableListOf<String>()
        val client = FakeClient { _, msgs ->
            val sys = msgs.first().content
            if (sys.contains("You read the newest")) readJson
            else {
                prompts += msgs.last().content
                """{"move":"reply","bubbles":["ha whatever"]}"""
            }
        }
        val clock = startClock()
        val e = engine(client, clock)
        val target = firstExchange(e, clock)

        // Taken back before the exchange runs: nothing is waiting, so nothing happens.
        e.reactAsUser(target.id, "❤")
        assertEquals(clock.now(), e.dueAt())
        e.reactAsUser(target.id, null)
        assertNull(e.dueAt(), "taking it back cancels the wait when nothing else is waiting")
        assertTrue(e.runDueExchange() is ExchangeOutcome.Nothing, "no exchange runs for a reaction taken back in time")
        assertTrue(prompts.none { "reacted" in it }, "nothing went to the model")

        // A second reaction before the exchange runs replaces the first.
        e.reactAsUser(target.id, "❤")
        e.reactAsUser(target.id, "😂")
        val out = e.runDueExchange() as ExchangeOutcome.Replied
        assertTrue(out.messages.isNotEmpty())
        val cue = prompts.single { "reacted" in it }
        assertTrue("reacted 😂" in cue, "the second reaction is the one answered: $cue")
        assertFalse("reacted ❤" in cue, "the first was replaced")
    }

    @Test fun aReactionGetsAReplyAboutHalfTheTimeOverASimulatedWeekAndNeverTwice() = runTest {
        val client = FakeClient { _, msgs ->
            val sys = msgs.first().content
            val user = msgs.last().content
            when {
                // A reaction often needs no reply: the reader says so, and the coin decides.
                sys.contains("You read the newest") -> if ("reacted" in user) readFor(needsReply = false) else readJson
                else -> """{"move":"reply","bubbles":["cute"]}"""
            }
        }
        val clock = startClock()
        val e = engine(client, clock)
        var target = firstExchange(e, clock)
        var replied = 0
        var total = 0
        for (d in 0 until 7) for (s in 0 until 3) {
            e.reactAsUser(target.id, "❤")
            clock.time = maxOf(clock.time, e.dueAt() ?: clock.time)
            val out = e.runDueExchange()
            total++
            when {
                out is ExchangeOutcome.Replied && out.messages.isNotEmpty() -> {
                    replied++
                    target = out.messages.last()
                    clock.time = maxOf(clock.time, out.lastDeliverAt)
                }
                out is ExchangeOutcome.Replied -> Unit // a quiet acknowledgment: seen, no reply
                else -> throw AssertionError("unexpected outcome for a reaction: $out")
            }
            // The reaction was answered once: nothing else is waiting until the next reaction.
            assertTrue(e.runDueExchange() is ExchangeOutcome.Nothing, "never two replies to one reaction")
        }
        assertEquals(21, total)
        assertTrue(replied in 6..15, "about half of $total reactions got a reply: $replied")
    }

    @Test fun aRetriedReplyArrivesStraightAwayWithoutATypingDelay() = runTest {
        val client = FakeClient { _, msgs ->
            if (msgs.first().content.contains("You read the newest")) readJson
            else """{"move":"reply","bubbles":["here's the warmer one"]}"""
        }
        val store = InMemoryStore()
        val b = repoBehaviour()
        // Pacing on, as in the app: a normal reply waits to be read and typed, a retry does not.
        val settings = UserSettings(pacing = true, slipOneIn = 0.0, outreach = false, web = false)
        val clock = startClock()
        val e = CompanionEngine(store, Router(client, store, { b }, { settings }, clock), { b }, { settings }, clock, Random(7))
            .also { it.saveCharacter(CharacterCard(name = "Asha", userName = "G", city = "Pune")) }
        val msg = firstExchange(e, clock)
        clock.time = msg.deliverAt + 60_000
        val at = clock.now()
        val out = e.retry(msg.id, note = "warmer", teachVoice = true) as ExchangeOutcome.Replied
        assertEquals(listOf("here's the warmer one"), out.messages.map { it.text })
        assertTrue(out.messages.all { it.deliverAt <= at + 1_000L },
            "the retried reply arrives without a wait: ${out.messages.map { it.deliverAt - at }} ms after the tap")
    }

    @Test fun aReplyToAReactedMessageCarriesItsQuote() = runTest {
        val prompts = mutableListOf<String>()
        val client = FakeClient { _, msgs ->
            if (msgs.first().content.contains("You read the newest")) readJson
            else {
                val user = msgs.last().content
                prompts += user
                // Numbered chat: #1 is their message, #2 is the bubble they reacted to; the reply is about #2.
                """{"move":"reply","bubbles":["haha fair"],"reply_to":2}"""
            }
        }
        val clock = startClock()
        val e = engine(client, clock)
        val target = firstExchange(e, clock)
        e.reactAsUser(target.id, "😂")
        assertTrue(prompts.isNotEmpty())
        clock.time = maxOf(clock.time, e.dueAt() ?: clock.time)
        val out = e.runDueExchange() as ExchangeOutcome.Replied
        val reply = out.messages.first()
        assertTrue(prompts.any { "reacted 😂" in it }, "the reaction cue reached the model")
        assertEquals(target.id, e.reactions.replyTo(reply.id), "the reply quotes the message they reacted to")
        assertEquals(2, e.decisionFor(reply.exchangeId!!)?.replyTo)
    }

    @Test fun aReplyAboutAnOlderMessageCarriesTheRightReplyTo() = runTest {
        val client = FakeClient { _, msgs ->
            val sys = msgs.first().content
            when {
                sys.contains("You read the newest") -> readJson
                // The reply is about the first of the two things they said, not the newest.
                else -> """{"move":"reply","bubbles":["about the tickets"],"reply_to":1}"""
            }
        }
        val clock = startClock()
        val e = engine(client, clock)
        e.receiveUserMessage("did you book the tickets?")
        val tickets = e.store.recentMessages(10).last { it.role == Role.USER }.id
        clock.time += 60_000
        e.receiveUserMessage("also I got the job")
        clock.time = maxOf(clock.time, e.dueAt() ?: clock.time)
        val out = e.runDueExchange() as ExchangeOutcome.Replied
        val bubble = out.messages.single()
        assertEquals(tickets, e.reactions.replyTo(bubble.id), "the quote points at the message the reply is about")
    }

    @Test fun undoAfterDeleteKeepsTheMessageAndItsMemoriesAndTheDeleteCommitsAfterTheHold() = runTest {
        val client = FakeClient { _, msgs ->
            if (msgs.first().content.contains("You read the newest")) readJson
            else """{"move":"reply","bubbles":["I booked them on Tuesday"]}"""
        }
        val clock = startClock()
        val e = engine(client, clock)
        val msg = firstExchange(e, clock)
        val mem = e.store.addMemory(Memory(text = "I booked the tickets on Tuesday", sourceIds = listOf(msg.id), createdAt = clock.now()))
        assertNotNull(e.store.memory(mem))

        val deadline = e.holdDelete(msg.id)
        assertEquals(clock.now() + CompanionEngine.DELETE_HOLD_MS, deadline)
        assertEquals(msg.id to deadline, e.pendingDelete(), "the chat hides the message while it is held")
        assertNull(e.store.message(msg.id)!!.deletedAt, "held, not gone yet")

        // Taken back before the deadline: the message and what it remembers stay.
        assertTrue(e.undoDelete(msg.id))
        assertNull(e.pendingDelete())
        assertFalse(e.commitDueDeletes(), "nothing is waiting to be deleted")
        assertNull(e.store.message(msg.id)!!.deletedAt)
        assertNotNull(e.store.memory(mem), "its memory stays too")

        // Held again and left alone: the delete commits once the deadline passes.
        val again = e.holdDelete(msg.id)
        clock.time = again - 1
        assertFalse(e.commitDueDeletes(), "not yet: the hold is still running")
        assertNull(e.store.message(msg.id)!!.deletedAt)
        clock.time = again
        assertTrue(e.commitDueDeletes(), "the deadline passed, so the usual delete path runs")
        assertNotNull(e.store.message(msg.id)!!.deletedAt, "the message is deleted")
        assertNull(e.store.memory(mem), "and its memory goes with it")
        assertNull(e.pendingDelete())

        // A crisis message is never held for deletion at all.
        val crisis = e.store.addMessage(Message(role = Role.COMPANION, text = "call 14416", createdAt = clock.now(), kind = Message.KIND_CRISIS))
        assertEquals(0L, e.holdDelete(crisis), "a crisis message can't be deleted")
        assertNull(e.pendingDelete())
    }

    @Test fun aHeldDeleteNeverReachesAReplyEvenInsideItsUndoWindow() = runTest {
        val prompts = mutableListOf<String>()
        val client = FakeClient { _, msgs ->
            prompts += msgs.joinToString("\n") { it.content }
            if (msgs.first().content.contains("You read the newest")) readJson
            else """{"move":"reply","bubbles":["sure"]}"""
        }
        val clock = startClock()
        val e = engine(client, clock)
        firstExchange(e, clock)
        clock.time = maxOf(clock.time, e.receiveUserMessage("my secret is pineapple"))
        val secret = e.store.recentMessages(50).last { it.text == "my secret is pineapple" }
        clock.time = maxOf(clock.time, e.receiveUserMessage("anyway, how was lunch"))
        e.holdDelete(secret.id)
        prompts.clear()
        e.runDueExchange()
        assertTrue(prompts.none { "pineapple" in it }, "the held message never reaches the model")
        assertNotNull(e.store.message(secret.id)!!.deletedAt, "the exchange commits the held delete first")
        assertNull(e.pendingDelete())
        assertFalse(e.undoDelete(secret.id), "too late to take it back once the reply has been written")
    }

    @Test fun theFirstOpenAfterTheUpdateCountsOlderMessagesAsRead() = runTest {
        val client = FakeClient { _, msgs ->
            if (msgs.first().content.contains("You read the newest")) readJson
            else """{"move":"reply","bubbles":["made it"]}"""
        }
        val clock = startClock()
        val e = engine(client, clock)
        // Messages from before this version: nothing recorded whether they were read.
        firstExchange(e, clock)
        assertNull(e.firstUnreadFromThem(), "the first open after the update starts at the bottom")
        assertTrue(e.store.recentMessages(10).filter { it.role == Role.COMPANION }.all { it.seenAt != null })
        // From then on, a new message of theirs is unread until you read it.
        clock.time = maxOf(clock.time, e.receiveUserMessage("you there?"))
        val out = e.runDueExchange() as ExchangeOutcome.Replied
        clock.time = maxOf(clock.time, out.lastDeliverAt)
        assertEquals(out.messages.first().id, e.firstUnreadFromThem())
    }

    @Test fun aReactionOnAMessageThatHasGoneSinceIsNotAnswered() = runTest {
        val prompts = mutableListOf<String>()
        val client = FakeClient { _, msgs ->
            prompts += msgs.joinToString("\n") { it.content }
            if (msgs.first().content.contains("You read the newest")) readJson
            else """{"move":"reply","bubbles":["aw"]}"""
        }
        val clock = startClock()
        val e = engine(client, clock)
        val target = firstExchange(e, clock)
        e.reactAsUser(target.id, "❤")
        e.deleteMessage(target.id)
        prompts.clear()
        assertTrue(e.runDueExchange() is ExchangeOutcome.Nothing, "nothing is left to answer")
        assertTrue(prompts.none { "reacted" in it })
    }

    @Test fun aPictureRequestSetsTheRequestMarker() = runTest {
        val askedJson = readJson.replace("\"crisis\":false", "\"crisis\":false,\"picture\":true")
        val client = FakeClient { _, msgs ->
            if (msgs.first().content.contains("You read the newest")) askedJson
            else """{"move":"reply","bubbles":["one sec"]}"""
        }
        val clock = startClock()
        val e = engine(client, clock)
        e.receiveUserMessage("send me a selfie")
        assertTrue(e.runDueExchange() is ExchangeOutcome.Replied)
        assertEquals(clock.now().toString(), e.store.get("image.request"), "a picture request leaves the marker")
        // A read that isn't asking for a picture leaves nothing behind.
        val plain = FakeClient { _, msgs ->
            if (msgs.first().content.contains("You read the newest")) readJson
            else """{"move":"reply","bubbles":["ok"]}"""
        }
        val e2 = engine(plain, startClock())
        e2.receiveUserMessage("made it home")
        assertTrue(e2.runDueExchange() is ExchangeOutcome.Replied)
        assertNull(e2.store.get("image.request"))
    }

    @Test fun aFailedExchangeLeavesNoPictureRequest() = runTest {
        val askedJson = readJson.replace("\"crisis\":false", "\"crisis\":false,\"picture\":true")
        val client = FakeClient { _, msgs ->
            if (msgs.first().content.contains("You read the newest")) askedJson
            else throw LlmException("the model is down", 503)
        }
        val clock = startClock()
        val e = engine(client, clock)
        e.receiveUserMessage("send me a selfie")
        assertTrue(e.runDueExchange() is ExchangeOutcome.Failed, "the reply never went out")
        assertNull(e.store.get("image.request"), "a reply that failed leaves no picture request behind")
    }

    @Test fun aQuietAcknowledgmentLeavesNoPictureRequest() = runTest {
        val askedJson = readFor(needsReply = false).replace("\"crisis\":false", "\"crisis\":false,\"picture\":true")
        val client = FakeClient { _, msgs ->
            if (msgs.first().content.contains("You read the newest")) askedJson
            else """{"move":"reply","bubbles":["mm"]}"""
        }
        var quiet = 0
        for (seed in 1..12) {
            val store = InMemoryStore()
            val clock = startClock()
            val b = repoBehaviour()
            val settings = UserSettings(pacing = false, slipOneIn = 0.0, outreach = false, web = false)
            val e = CompanionEngine(store, Router(client, store, { b }, { settings }, clock), { b }, { settings }, clock, Random(seed))
                .also { it.saveCharacter(CharacterCard(name = "Asha", userName = "G", city = "Pune")) }
            e.receiveUserMessage("ok")
            val out = e.runDueExchange()
            if (out is ExchangeOutcome.Replied && out.messages.isEmpty()) {
                quiet++
                assertNull(e.store.get("image.request"), "a quiet acknowledgment leaves no picture request behind")
            }
        }
        assertTrue(quiet > 0, "some seeds give a quiet acknowledgment")
    }
}
