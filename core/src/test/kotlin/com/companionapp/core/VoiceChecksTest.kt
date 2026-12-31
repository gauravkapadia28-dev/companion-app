package com.companionapp.core

import kotlinx.coroutines.test.runTest
import java.time.LocalDate
import java.time.LocalTime
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Step 8: the voice checks after a reply — fitting its length, and holding back on emoji. */
class VoiceChecksTest {
    private val day = LocalDate.of(2027, 1, 4) // a Monday
    private val readJson = """{"wants":"chat","mood":"fine","tone":"light","situation":"banter","matters":1,"topics":[],"query":"","needs_reply":true,"sincere_ai_question":false,"crisis":false,"note":""}"""

    private fun card(emojiRate: Double = 0.2) = CharacterCard(name = "Asha", userName = "G", city = "Pune", work = "architect",
        voice = VoiceProfile(usualWordsMin = 2, usualWordsMax = 16, maxBubbles = 5, emojiRate = emojiRate, emoji = "😭"))

    private fun engine(client: OpenRouterClient, clock: FixedClock, card: CharacterCard = card()): CompanionEngine {
        val store = InMemoryStore()
        val b = repoBehaviour()
        val settings = UserSettings(pacing = false, slipOneIn = 0.0, outreach = false, web = false)
        val router = Router(client, store, { b }, { settings }, clock)
        return CompanionEngine(store, router, { b }, { settings }, clock, Random(7)).also { it.saveCharacter(card) }
    }

    private fun startClock() = FixedClock(FixedClock(0).at(day, LocalTime.of(10, 0)))

    private suspend fun reply(e: CompanionEngine, clock: FixedClock, text: String): List<String> {
        clock.time = maxOf(clock.time, e.receiveUserMessage(text))
        val out = e.runDueExchange()
        assertTrue(out is ExchangeOutcome.Replied, "expected a reply, got $out")
        val replied = out as ExchangeOutcome.Replied
        // Let its bubbles land before the next message, or receiving it would drop them as undelivered.
        clock.time = maxOf(clock.time, replied.lastDeliverAt)
        return replied.messages
            .filter { it.kind != Message.KIND_NOTICE && it.kind != Message.KIND_REACTION }.map { it.text }
    }

    private val longMulti = """{"move":"reply","bubbles":["Bubble one is a whole sentence here.","Bubble two adds another thought entirely.","Bubble three keeps going on and on.","Bubble four goes even further along.","Bubble five is the last of them all."]}"""
    private val longOne = """{"move":"reply","bubbles":["This is a single very long bubble that keeps running on and on with many more words than anyone would ever send in one message to anybody at all really, and it refuses to stop anywhere before the very end of the line."]}"""
    private val shortReply = """{"move":"reply","bubbles":["short and sweet"]}"""

    @Test fun aLongReplyIsTrimmedAtABubbleBoundaryWithNoExtraCall() = runTest {
        var composeCalls = 0
        val client = FakeClient { _, msgs ->
            if (msgs.first().content.contains("You read the newest")) readJson else { composeCalls++; longMulti }
        }
        val clock = startClock()
        val e = engine(client, clock)
        val bubbles = reply(e, clock, "tell me about your day")
        assertEquals(listOf(
            "Bubble one is a whole sentence here",
            "Bubble two adds another thought entirely",
            "Bubble three keeps going on and on",
            "Bubble four goes even further along",
        ), bubbles, "four whole bubbles kept, the fifth dropped (and the polisher's missing full stops)")
        assertEquals(26, ReplyLength.words(bubbles), "26 words is within twice the usual 16")
        assertEquals(1, composeCalls, "trimming costs no extra model call")
    }

    @Test fun oneLongBubbleIsNeverTrimmedAndTheModelIsAskedOnceForAShorterReply() = runTest {
        val prompts = mutableListOf<String>()
        val client = FakeClient { _, msgs ->
            val user = msgs.last().content
            when {
                msgs.first().content.contains("You read the newest") -> readJson
                user.contains("Say it again in at most") -> { prompts += user; shortReply }
                else -> { prompts += user; longOne }
            }
        }
        val clock = startClock()
        val e = engine(client, clock)
        val bubbles = reply(e, clock, "how was your day")
        assertEquals(listOf("short and sweet"), bubbles, "the shorter reply is what gets sent")
        assertEquals(2, prompts.size, "exactly one extra call")
        assertTrue("Say it again in at most 32 words." in prompts[1], "the ask carries the limit: ${prompts[1].takeLast(200)}")
    }

    @Test fun trimmingThatWouldEndMidSentenceAsksForAShorterReplyInstead() = runTest {
        val trailing = """{"move":"reply","bubbles":["First one is a whole sentence here.","and then this bubble goes on without any punctuation at the end","and this very last bubble of them all finishes the story properly in the end."]}"""
        var calls = 0
        val client = FakeClient { _, msgs ->
            val user = msgs.last().content
            when {
                msgs.first().content.contains("You read the newest") -> readJson
                user.contains("Say it again in at most") -> { calls++; shortReply }
                else -> { calls++; trailing }
            }
        }
        val clock = startClock()
        val e = engine(client, clock)
        val bubbles = reply(e, clock, "what happened then")
        assertEquals(listOf("short and sweet"), bubbles, "the mid-sentence cut is refused and the model asked again")
        assertEquals(2, calls, "one extra call")
    }

    @Test fun crisisRepliesAreNeverTrimmedOrAskedAgain() = runTest {
        val crisisRead = readJson.replace("\"crisis\":false", "\"crisis\":true")
        val crisisReply = """{"move":"reply","bubbles":["I'm here with you right now and I want you to stay safe okay. Call 14416 and stay on the line with someone you trust tonight, and please know I am not going anywhere while we sort this out together."]}"""
        var composeCalls = 0
        var askedShorter = false
        val client = FakeClient { _, msgs ->
            if (msgs.first().content.contains("You read the newest")) crisisRead
            else {
                composeCalls++
                if ("Say it again in at most" in msgs.last().content) askedShorter = true
                crisisReply
            }
        }
        val clock = startClock()
        val e = engine(client, clock)
        val bubbles = reply(e, clock, "i want to end it all")
        assertEquals(1, composeCalls, "a crisis reply is not asked again")
        assertFalse(askedShorter, "no shorter-reply ask on a crisis")
        assertTrue(bubbles.any { it.contains("Call 14416") && it.contains("while we sort this out together") },
            "the long crisis reply arrives whole: $bubbles")
    }

    @Test fun honestyRepliesAreNeverTrimmedOrAskedAgain() = runTest {
        val aiRead = readJson.replace("\"sincere_ai_question\":false", "\"sincere_ai_question\":true")
        val honestReply = """{"move":"reply","bubbles":["honestly yes, I am an AI companion and not a person, and I would rather tell you that straight away than keep you wondering about it for months on end."]}"""
        var composeCalls = 0
        var askedShorter = false
        val client = FakeClient { _, msgs ->
            if (msgs.first().content.contains("You read the newest")) aiRead
            else {
                composeCalls++
                if ("Say it again in at most" in msgs.last().content) askedShorter = true
                honestReply
            }
        }
        val clock = startClock()
        val e = engine(client, clock)
        val bubbles = reply(e, clock, "are you actually an AI?")
        assertEquals(1, composeCalls, "an honesty reply is not asked again")
        assertFalse(askedShorter, "no shorter-reply ask on an honesty reply")
        assertTrue(bubbles.any { it.startsWith("honestly yes, I am an AI") && it.endsWith("for months on end") },
            "the honesty reply arrives whole: $bubbles")
    }

    @Test fun aStreakOfEmojiRepliesAddsTheHoldBackNoteUntilTheShareDrops() = runTest {
        val prompts = mutableListOf<String>()
        var turn = 0
        val client = FakeClient { _, msgs ->
            if (msgs.first().content.contains("You read the newest")) readJson
            else {
                prompts += msgs.last().content
                val body = if (turn++ == 0) "that is so funny 😭" else "yeah fair enough"
                """{"move":"reply","bubbles":["$body"]}"""
            }
        }
        val clock = startClock()
        val e = engine(client, clock, card(emojiRate = 0.1))
        reply(e, clock, "first thing")
        assertFalse("Hold back on emoji" in prompts[0], "nothing to hold back before any reply with emoji")
        reply(e, clock, "second thing")
        assertTrue("Hold back on emoji" in prompts[1], "one emoji reply out of one is above twice the usual 0.1")
        repeat(6) { reply(e, clock, "more thing $it") }
        assertFalse("Hold back on emoji" in prompts.last(), "the note goes once the share is back down")
    }

    @Test fun aWeekOfOverLongRepliesAlmostAllEndUpWithinTheLengthRange() = runTest {
        var turn = 0
        val client = FakeClient { _, msgs ->
            val sys = msgs.first().content
            val user = msgs.last().content
            when {
                sys.contains("You read the newest") -> readJson
                user.contains("Say it again in at most") -> shortReply
                else -> {
                    val i = turn++
                    when {
                        i % 3 == 0 -> longMulti
                        i % 3 == 1 -> longOne
                        else -> shortReply
                    }
                }
            }
        }
        val clock = startClock()
        val e = engine(client, clock)
        val replies = mutableListOf<List<String>>()
        for (d in 0 until 7) for (s in 0 until 3) {
            clock.time = FixedClock(0).at(day.plusDays(d.toLong()), LocalTime.of(9 + s * 5, 0))
            replies += reply(e, clock, "message $d $s")
        }
        val max = 2 * e.character().voice.usualWordsMax
        val within = replies.filter { ReplyLength.words(it) in 1..max }
        assertTrue(replies.size >= 20, "the week has enough replies to judge: ${replies.size}")
        assertTrue(within.size * 10 >= replies.size * 9, "nine replies in ten within $max words: ${within.size}/${replies.size}")
    }

    @Test fun emojiShareOverAWeekStaysWithinOneAndAHalfTimesTheSetRate() = runTest {
        var turn = 0
        val client = FakeClient { _, msgs ->
            if (msgs.first().content.contains("You read the newest")) readJson
            else {
                val note = "Hold back on emoji" in msgs.last().content
                // Uses emoji on every third reply unless told to hold back.
                val emoji = !note && turn % 3 == 0
                turn++
                val body = if (emoji) "sure thing 😭" else "sure thing"
                """{"move":"reply","bubbles":["$body"]}"""
            }
        }
        val clock = startClock()
        val e = engine(client, clock, card(emojiRate = 0.2))
        for (d in 0 until 7) for (s in 0 until 3) {
            clock.time = FixedClock(0).at(day.plusDays(d.toLong()), LocalTime.of(9 + s * 5, 0))
            reply(e, clock, "message $d $s")
        }
        val variety = VarietyTracker { e.behaviour().voice.variety }
        val recent = e.store.recentMessages(200).filter { it.role == Role.COMPANION && it.kind == Message.KIND_TEXT }.takeLast(20)
        val share = recent.count { variety.hasEmoji(it.text) }.toDouble() / recent.size
        assertTrue(recent.size >= 20, "twenty replies to judge: ${recent.size}")
        assertTrue(share <= 1.5 * 0.2 + 1e-9, "emoji share $share is within 1.5 times the set rate 0.2")
    }

    @Test fun excludedWordAddedAfterPreparingScrubsQueuedBubbleOpeningAndReminderAfterRestart() {
        val store = InMemoryStore()
        val b = repoBehaviour()
        val settings = UserSettings(pacing = false, slipOneIn = 0.0, outreach = true, web = false)
        val clock = startClock()
        fun newEngine() = CompanionEngine(store, Router(FakeClient { _, _ -> "{}" }, store, { b }, { settings }, clock), { b }, { settings }, clock, Random(3))

        val first = newEngine()
        first.saveCharacter(card().copy(neverWords = ""))
        val queuedId = store.addMessage(Message(role = Role.COMPANION, text = "I love bananas today", createdAt = clock.now(), deliverAt = clock.now() + 60_000))
        first.outreach.saveOpening(Opening("o1", day.toString(), clock.now(), clock.now() + 60_000, "hi", "bananas", "why", listOf("bananas"), 1.0, clock.now()))
        store.putRecord(Reminder.KIND, "r1", lenientJson.encodeToString(Reminder.serializer(),
            Reminder(id = "r1", planId = "p1", about = "bananas", text = "grab bananas", at = clock.now() + 60_000, usefulUntil = clock.now() + 300_000)))

        // Exclude the word after all three were prepared; queued bubble scrubs atomically on saveCharacter.
        assertTrue(first.saveCharacter(first.character().copy(neverWords = "bananas")))
        val reopened = newEngine()
        val queued = store.message(queuedId)
        assertTrue(queued == null || queued.deletedAt != null || !queued.text.contains("bananas", ignoreCase = true))
        val gateOpening = reopened.outreach.gate(reopened.outreach.pending().single(), clock.now() + 60_000)
        assertTrue(gateOpening != null, "excluded opening must be blocked at delivery after restart")
        clock.time = clock.now() + 60_000
        assertEquals(0, reopened.reminderDesk.deliverDue(clock.time).size, "excluded reminder must not send after restart")
    }
}
