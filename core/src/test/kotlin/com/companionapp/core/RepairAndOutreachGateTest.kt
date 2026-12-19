package com.companionapp.core

import kotlinx.coroutines.test.runTest
import java.time.LocalDate
import java.time.LocalTime
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Round 3, D3 (repair vs brush-off) and D8 (friction-aware outreach gate). */
class RepairAndOutreachGateTest {
    private val zone = FixedClock(0)
    private val at = zone.at(LocalDate.of(2026, 12, 12), LocalTime.of(20, 0))

    private fun readJson(repair: String) =
        """{"wants":"chat","mood":"fine","tone":"light","situation":"banter","matters":1,"topics":[],"query":"","needs_reply":true,"sincere_ai_question":false,"crisis":false,"note":"","repair_quality":"$repair"}"""

    private fun engine(
        client: OpenRouterClient, settings: UserSettings = UserSettings(pacing = false, slipOneIn = 0.0, outreach = false, web = false),
        store: InMemoryStore = InMemoryStore(),
    ): Triple<CompanionEngine, FixedClock, InMemoryStore> {
        val clock = FixedClock(at)
        val b = repoBehaviour()
        val e = CompanionEngine(store, Router(client, store, { b }, { settings }, clock), { b }, { settings }, clock, Random(7))
        e.saveCharacter(CharacterCard(name = "Mira", userName = "Alex", city = "Pune", stage = "middle",
            work = "college student", samples = "[banter] lol no way"))
        return Triple(e, clock, store)
    }

    @Test fun aBrushOffNeverCountsAsAFullRepairAndSentMessagesDifferFromASincereRepair() = runTest {
        var repair = "full"
        val prompts = mutableListOf<String>()
        val client = FakeClient { _, msgs ->
            val system = msgs.first().content
            val all = msgs.joinToString("\n") { it.content }
            if (system.contains("You read the newest")) readJson(repair)
            else {
                prompts += all
                if ("brushed past" in all) """{"move":"reply","bubbles":["ha ok"]}"""
                else """{"move":"reply","bubbles":["thank you for saying that"]}"""
            }
        }
        val (e, clock, _) = engine(client)
        e.life.applyFriction(1, "they laughed at my plans", "none", emptyList(), clock.now())

        // The read model labels it a full repair, but the words are a brush-off.
        clock.time = maxOf(clock.time, e.receiveUserMessage("whatever, get over it, sorry lol"))
        val brush = e.runDueExchange() as ExchangeOutcome.Replied
        assertNotNull(e.life.frictionNow(clock.now()), "a brush-off cannot clear friction as a full repair")
        assertTrue(e.store.memories().none { "We had a bit of friction because" in it.text },
            "no making-up memory is written for a brush-off")
        assertTrue(prompts.last().contains("brushed past what hurt"), "the reply is told it still stings")
        assertEquals(listOf("ha ok"), brush.messages.map { it.text })

        // A sincere apology clears the mild hurt and writes the making-up memory.
        clock.time += 3_600_000L
        clock.time = maxOf(clock.time, e.receiveUserMessage("I'm really sorry, I shouldn't have laughed at your plans, that was unfair"))
        val repairOut = e.runDueExchange() as ExchangeOutcome.Replied
        assertNull(e.life.frictionNow(clock.now()), "a sincere full repair clears the mild hurt")
        assertTrue(e.store.memories().any { "We had a bit of friction because" in it.text })
        assertEquals(listOf("thank you for saying that"), repairOut.messages.map { it.text })
        assertTrue(brush.messages.map { it.text } != repairOut.messages.map { it.text },
            "the sent messages themselves differ between brush-off and repair")
    }

    @Test fun frictionDurationsStayEditableAndTheMaxCapHolds() {
        val settings = UserSettings(pacing = false, slipOneIn = 0.0, outreach = false, web = false,
            frictionMildHours = 1.0, frictionMaxHours = 8.0)
        val (e, clock, _) = engine(FakeClient { _, _ -> readJson("none") }, settings = settings)
        e.life.applyFriction(1, "a small hurt", "none", emptyList(), clock.now())
        assertNotNull(e.life.frictionNow(clock.now()))
        clock.time += 2 * 3_600_000L
        assertNull(e.life.frictionNow(clock.time), "the user-edited mild duration (1 hour) is honoured")
        e.life.applyFriction(2, "a real hurt", "none", emptyList(), clock.time)
        assertNotNull(e.life.frictionNow(clock.time))
        clock.time += 8 * 3_600_000L + 1_000
        assertNull(e.life.frictionNow(clock.time), "the user-edited cap (8 hours) holds")
    }

    @Test fun noAffectionateOutreachGoesOutWhileFrictionIsActive() = runTest {
        val settings = UserSettings(pacing = false, slipOneIn = 0.0, outreach = true, web = false)
        val (e, clock, _) = engine(FakeClient { _, _ -> readJson("none") }, settings = settings)
        e.life.applyFriction(1, "they laughed at my plans", "none", emptyList(), clock.now())
        fun opening(id: String) = Opening(id, e.life.dateOf(clock.now()).toString(), clock.now(), clock.now() + 3_600_000L,
            "affection", "thinking of you", "because I thought of you", listOf("hey you"), 0.7, clock.now() - 60_000L, "pending")
        e.outreach.saveOpening(opening("aff"))
        val gate = e.outreach.gate(e.outreach.openings().first { it.id == "aff" }, clock.now())
        assertNotNull(gate, "an initiating/affectionate opening is blocked while friction is active")
        assertTrue("sore" in gate || "friction" in gate, "with a plain reason: $gate")
        val report = e.outreach.deliverDue(background = true)
        assertTrue(report.sent.isEmpty())
        assertEquals("dropped", e.outreach.openings().first { it.id == "aff" }.status)
        e.life.records.saveFriction(null)
        val next = e.outreach.gate(opening("aff2"), clock.now())
        assertNotEquals("things are still sore between you", next)
    }
}
