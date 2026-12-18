package com.companionapp.core

import kotlinx.coroutines.test.runTest
import java.time.LocalDate
import java.time.LocalTime
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Retry rewinds one reply and answers again once, without counting anything a second time. Built ahead of step 11. */
class RetryTest {
    private val zoneClock = FixedClock(0)
    private fun at(h: Int, m: Int = 0): Long = zoneClock.at(LocalDate.of(2026, 12, 12), LocalTime.of(h, m))

    private val readJson = """{"wants":"chat","mood":"fine","tone":"light","situation":"banter","matters":1,"topics":[],"query":"",""" +
        """"needs_reply":true,"sincere_ai_question":false,"crisis":false,"note":"","friction":1,"friction_cause":"you forgot my call",""" +
        """"new_loops":[{"what":"job interview","kind":"event","when":"tomorrow 3pm","importance":4}]}"""

    private class Script {
        var reply = """{"move":"reply","bubbles":["one","two","three"]}"""
        var crisis = false
        var picture = false
        /** Turns picture making on in the phone's settings, as the person would in Settings > Pictures. */
        var imagesOn = false
        var loop = "job interview"
        /** Every reply prompt sent to the model, in order, for the tests that check what the reply was told. */
        val prompts = mutableListOf<String>()
    }

    private fun setup(script: Script): Triple<CompanionEngine, FixedClock, FakeClient> {
        val client = FakeClient { _, msgs ->
            if (msgs.first().content.contains("You read the newest")) {
                var read = readJson.replace("job interview", script.loop)
                if (script.crisis) read = read.replace("\"crisis\":false", "\"crisis\":true")
                if (script.picture) read = read.replace("\"crisis\":", "\"picture\":true,\"crisis\":")
                read
            } else {
                script.prompts += msgs.joinToString("\n") { it.content }
                script.reply
            }
        }
        val store = InMemoryStore()
        val clock = FixedClock(at(20))
        val b = repoBehaviour()
        val settings = UserSettings(slipOneIn = 0.0, imagesEnabled = if (script.imagesOn) true else null)
        val e = CompanionEngine(store, Router(client, store, { b }, { settings }, clock), { b }, { settings }, clock, Random(7))
        e.saveCharacter(CharacterCard(name = "Asha", userName = "G", city = "Pune", stage = "middle"))
        return Triple(e, clock, client)
    }

    private suspend fun exchange(e: CompanionEngine, clock: FixedClock, text: String): ExchangeOutcome.Replied {
        clock.time = maxOf(clock.time, e.receiveUserMessage(text))
        val out = e.runDueExchange() as ExchangeOutcome.Replied
        clock.time = (out.messages.maxOfOrNull { it.deliverAt } ?: clock.time) + 1
        return out
    }

    @Test fun retryingTheMiddleBubbleRewindsTheWholeReplyAndCountsNothingTwice() = runTest {
        val script = Script()
        val (e, clock, client) = setup(script)
        exchange(e, clock, "hey")
        val second = exchange(e, clock, "you forgot to call me, and my interview is tomorrow")
        // A later message of theirs goes too, because retry discards everything after the reply.
        val laterId = e.receiveUserMessage("hello??").also { clock.time = it }.let {
            e.store.recentMessages(5).last { m -> m.role == Role.USER }.id
        }
        e.store.put(CompanionEngine.KEY_DUE, null)

        val loopsBefore = e.loops.open().size
        val frictionBefore = e.life.frictionNow(clock.now())?.level
        val memoriesBefore = e.store.memoriesIncludingPending().map { it.id to it.strength }
        val middle = second.messages[1]
        val plan = assertNotNull(e.retryPlan(middle.id))
        assertEquals(second.messages.map { it.id } + laterId, plan.map { it.id })

        val readsBefore = client.calls.count { it.second.first().content.contains("You read the newest") }
        script.reply = """{"move":"reply","bubbles":["sorry!! tell me about the interview"]}"""
        val out = e.retry(middle.id, note = "less chirpy", teachVoice = true) as ExchangeOutcome.Replied
        assertEquals(listOf("sorry!! tell me about the interview"), out.messages.map { it.text })
        assertEquals(1, client.calls.count { it.second.first().content.contains("You read the newest") } - readsBefore,
            "answers once")
        assertTrue(client.calls.last().second.joinToString { it.content }.contains("less chirpy"), "note reaches the new answer")

        // Discarded: all three bubbles and the later message.
        second.messages.forEach { assertNotNull(e.store.message(it.id)?.deletedAt) }
        assertNotNull(e.store.message(laterId)?.deletedAt)
        // Nothing counted twice.
        assertEquals(loopsBefore, e.loops.open().size)
        assertEquals(frictionBefore, e.life.frictionNow(clock.now())?.level)
        assertEquals(memoriesBefore, e.store.memoriesIncludingPending().map { it.id to it.strength })
        // Discarded bubbles are not style edits; the note is kept once.
        assertTrue(e.store.kvKeys("voice.message_edit.").isEmpty())
        assertEquals("[\"less chirpy\"]", e.store.get("voice.retry_notes"))
        assertNull(e.store.get(CompanionEngine.KEY_RETRY))
        val decision = assertNotNull(e.decisionFor(out.messages.first().exchangeId!!))
        assertTrue(decision.replay)
        assertTrue(!decision.quietAck)

        // A new message after the retry counts as usual.
        script.loop = "dentist on friday"
        exchange(e, clock, "it went well actually")
        assertEquals(loopsBefore + 1, e.loops.open().size)
    }

    @Test fun retryIsRefusedAcrossACrisis() = runTest {
        val script = Script()
        val (e, clock, _) = setup(script)
        val first = exchange(e, clock, "hey")
        script.crisis = true
        val crisisReply = exchange(e, clock, "i can't do this anymore")
        assertNull(e.retryPlan(first.messages[0].id), "rewinding past a crisis exchange")
        assertNull(e.retryPlan(crisisReply.messages[0].id), "the crisis reply itself")
        assertNull(e.retry(first.messages[0].id))
        assertNull(e.store.message(first.messages[0].id)?.deletedAt)
    }

    @Test fun theNoteIsNotTaughtWhenUntickedAndItsOwnReactionsGo() = runTest {
        val script = Script()
        val (e, clock, _) = setup(script)
        val reply = exchange(e, clock, "hey")
        val userId = e.store.recentMessages(10).first { it.role == Role.USER }.id
        e.reactions.set(userId, Role.COMPANION, "❤", clock.now())
        e.retry(reply.messages[0].id, note = "shorter", teachVoice = false)
        assertNull(e.store.get("voice.retry_notes"))
        assertTrue(e.reactions.on(userId, clock.now()).none { it.role == "companion" })
    }

    @Test fun aRetriedPictureReplyNeverAsksForAnotherPicture() = runTest {
        val script = Script()
        script.picture = true
        script.imagesOn = true
        val (e, clock, _) = setup(script)
        val first = exchange(e, clock, "send me a picture")
        assertNotNull(e.store.get("image.request"), "the first reply asks for its picture")
        assertTrue(script.prompts.any { "A picture of you is going out just after this reply" in it },
            "and its reply was told a picture is coming")
        // The app's askedPicture has taken the marker; the picture has gone out and been paid for once.
        e.store.put("image.request", null)
        script.prompts.clear()

        val again = e.retry(first.messages[0].id, note = "again", teachVoice = false) as ExchangeOutcome.Replied
        assertTrue(again.messages.isNotEmpty(), "the reply is answered again")
        assertNull(e.store.get("image.request"), "a retry of the same message never asks for a second picture")
        assertTrue(script.prompts.none { "A picture of you is going out" in it }, "and the new reply never promises one")
    }

    @Test fun aCrisisReplyNeverAsksForAPictureAndEndsAPendingAsk() = runTest {
        val script = Script()
        script.crisis = true
        script.picture = true
        script.imagesOn = true
        val (e, clock, _) = setup(script)
        e.store.put("image.ask_pending", e.life.dateOf(clock.now()).toString())
        exchange(e, clock, "ok i can't do this anymore")
        assertNull(e.store.get("image.request"), "a crisis reply never asks for a picture")
        assertNull(e.store.get("image.ask_pending"), "a pending ask ends in a crisis")
        assertTrue(script.prompts.none { "A picture of you is going out" in it }, "and the reply never promises one")
    }
}
