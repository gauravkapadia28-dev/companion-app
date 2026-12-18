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

/** Audit finding C-9: a new message after a failed retry must not count the older messages a second time. */
class RetryNewMessageTest {
    private val zoneClock = FixedClock(0)
    private fun at(h: Int, m: Int = 0): Long = zoneClock.at(LocalDate.of(2026, 12, 12), LocalTime.of(h, m))

    private fun readJson(friction: Int, loop: String?) =
        """{"wants":"chat","mood":"fine","tone":"light","situation":"banter","matters":1,"topics":[],"query":"",""" +
            """"needs_reply":true,"sincere_ai_question":false,"crisis":false,"note":"","friction":$friction,""" +
            """"friction_cause":"${if (friction > 0) "you forgot my call" else ""}",""" +
            """"new_loops":[${loop?.let { """{"what":"$it","kind":"event","when":"tomorrow 3pm","importance":4}""" } ?: ""}]}"""

    @Test fun aNewMessageAfterAFailedRetryCountsOnlyTheNewMessage() = runTest {
        var failCompose = false
        val newParts = mutableListOf<String>()
        val client = FakeClient { _, msgs ->
            if (msgs.first().content.contains("You read the newest")) {
                // The read sees only what is under "New from": it finds the hurt only when the old message is there.
                val fresh = msgs.last().content.substringAfter("New from").substringBefore("THINGS STILL OPEN")
                newParts += fresh
                if ("forgot" in fresh) readJson(1, "job interview") else readJson(0, "dinner on friday")
            } else {
                if (failCompose) throw java.io.IOException("network down")
                """{"move":"reply","bubbles":["one"]}"""
            }
        }
        val store = InMemoryStore()
        val clock = FixedClock(at(20))
        val b = repoBehaviour()
        val settings = UserSettings(slipOneIn = 0.0)
        val e = CompanionEngine(store, Router(client, store, { b }, { settings }, clock), { b }, { settings }, clock, Random(7))
        e.saveCharacter(CharacterCard(name = "Asha", userName = "G", city = "Pune", stage = "middle"))

        clock.time = maxOf(clock.time, e.receiveUserMessage("you forgot to call me, and my interview is tomorrow"))
        val first = e.runDueExchange() as ExchangeOutcome.Replied
        clock.time = first.messages.maxOf { it.deliverAt } + 1
        val friction = assertNotNull(e.life.frictionNow(clock.now()))
        val loopsAfterFirst = e.loops.open().map { it.what }

        failCompose = true
        val failed = e.retry(first.messages[0].id, note = "again", teachVoice = false)
        assertTrue(failed is ExchangeOutcome.Failed, "the retry fails: $failed")
        failCompose = false

        clock.time += 60_000
        clock.time = maxOf(clock.time, e.receiveUserMessage("we're on for dinner on friday?"))
        val out = e.runDueExchange()
        assertTrue(out is ExchangeOutcome.Replied, "the old message and the new one are both answered: $out")

        assertEquals(friction.since, e.life.frictionNow(clock.now())?.since, "the hurt is not started again")
        assertEquals(friction.level, e.life.frictionNow(clock.now())?.level)
        assertEquals(loopsAfterFirst + "dinner on friday", e.loops.open().map { it.what }, "the new message's loop counts once")
        assertTrue(newParts.last().contains("dinner") && !newParts.last().contains("forgot"),
            "side effects come from a read of the new message alone")
        assertNull(store.get(CompanionEngine.KEY_RETRY), "the retry is finished")
    }
}
