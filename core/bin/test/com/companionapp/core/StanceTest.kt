package com.companionapp.core

import kotlinx.coroutines.test.runTest
import java.time.LocalDate
import java.time.LocalTime
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class StanceTest {
    private val news = StanceFacts("news", "light", 1, "middle", Availability.FREE.name, 12, false, false)

    @Test fun repoTableCoversReaderLabels() {
        val b = repoBehaviour()
        val cfg = b.stance
        val ids = cfg.stances.map { it.id }
        assertTrue(ids.size >= 8)
        assertEquals(ids.size, ids.toSet().size)
        val ruleIds = cfg.rules.map { it.id }
        assertEquals(ruleIds.size, ruleIds.toSet().size)
        assertTrue(cfg.rules.all { it.stance in ids })

        val situations = listOf("banter", "news", "plans", "question", "comfort", "venting",
            "affection", "goodnight", "greeting", "logistics", "photo", "other")
        for (situation in situations) {
            assertTrue(cfg.rules.any { situation in it.situation }, "No specific rule for $situation")
            assertEquals("comfort", StancePicker.pick(cfg, news.copy(situation = situation, tone = "heavy", hour = 1), emptyList(), 0))
        }
        for (rule in cfg.rules.filter { it.stance == "banter" }) {
            assertTrue(rule.situation.isNotEmpty() && "venting" !in rule.situation)
            assertTrue(rule.tone.isNotEmpty() && "heavy" !in rule.tone)
        }
    }

    @Test fun filtersAllFactsAndWrapsTheHourWindow() {
        val cfg = StanceConfig(rules = listOf(StanceRule(
            "night", "wind_down", situation = listOf("news"), tone = listOf("light"),
            mattersMin = 1, mattersMax = 2, stage = listOf("middle"),
            availability = listOf(Availability.FREE.name), hourFrom = 23, hourTo = 5,
            needsFollowUp = true, friction = false,
        )))
        val match = news.copy(hour = 0, followUp = true)
        fun pick(f: StanceFacts) = StancePicker.pick(cfg, f, emptyList(), 42)
        assertEquals("wind_down", pick(match.copy(hour = 23)))
        assertEquals("wind_down", pick(match))
        assertEquals("wind_down", pick(match.copy(hour = 5, matters = 2)))
        for (f in listOf(match.copy(hour = 22), match.copy(hour = 6),
            match.copy(situation = "plans"), match.copy(tone = "normal"),
            match.copy(matters = 0), match.copy(matters = 3), match.copy(stage = "early"),
            match.copy(availability = Availability.ASLEEP.name),
            match.copy(followUp = false), match.copy(friction = true))) {
            assertNull(pick(f), f.toString())
        }
        assertNull(StancePicker.pick(cfg.copy(enabled = false), match, emptyList(), 42))
    }

    @Test fun topNUsesEachStancesMaxScoreAndBreaksTiesByRuleOrder() {
        val cfg = StanceConfig(topN = 1, rules = listOf(
            StanceRule("a1", "a", weight = 0.8),
            StanceRule("b", "b"),
            StanceRule("a2", "a", weight = 0.8),
            StanceRule("c", "c"),
        ))
        assertEquals("b", StancePicker.pick(cfg, news, emptyList(), 0))
        val picks = (0L until 200L).map { StancePicker.pick(cfg.copy(topN = 2), news, emptyList(), it) }.toSet()
        assertEquals(setOf("b", "c"), picks)
    }

    @Test fun seededNewsPicksAreRepeatableButVaryAcrossSeeds() {
        val cfg = repoBehaviour().stance
        fun pick(seed: Long) = StancePicker.pick(cfg, news, emptyList(), seed)
        assertNotNull(pick(42))
        assertEquals(pick(42), pick(42))
        assertEquals(setOf("celebrate", "curious"), (0L until 200L).map { pick(it) }.toSet())
    }

    @Test fun repeatPenaltyUsesOnlyTheLastTwoEntries() {
        val cfg = StanceConfig(topN = 1, rules = listOf(
            StanceRule("cheer", "celebrate"),
            StanceRule("ask", "curious", weight = 0.8),
        ))
        assertEquals("celebrate", StancePicker.pick(cfg, news, emptyList(), 0))
        assertEquals("curious", StancePicker.pick(cfg, news, listOf("celebrate", "celebrate"), 0))
        assertEquals("celebrate", StancePicker.pick(cfg, news, listOf("celebrate", "comfort", "warm_short"), 0))
    }

    private suspend fun exchange(
        crisis: Boolean = false, aiQuestion: Boolean = false, needsReply: Boolean = true, matters: Int = 1,
    ): Pair<ExchangeDecision, String> {
        val b = repoBehaviour()
        val store = InMemoryStore()
        val settings = UserSettings(pacing = false, slipOneIn = 0.0, outreach = false, web = false)
        val clock = FixedClock(0)
        clock.time = clock.at(LocalDate.of(2026, 12, 12), LocalTime.of(12, 0))
        val client = FakeClient { _, messages ->
            if (messages.first().content.startsWith("You read the newest")) {
                """{"situation":"news","tone":"light","matters":$matters,"needs_reply":$needsReply,"crisis":$crisis,"sincere_ai_question":$aiQuestion}"""
            } else {
                """{"move":"reply","bubbles":["${if (aiQuestion) b.guardrails.honestFallback else "I'm glad you told me"}"]}"""
            }
        }
        val router = Router(client, store, { b }, { settings }, clock)
        val rnd = if (needsReply) Random(7) else object : Random() {
            override fun nextBits(bitCount: Int): Int = 0
        }
        val engine = CompanionEngine(store, router, { b }, { settings }, clock, rnd)
        engine.saveCharacter(CharacterCard(name = "Asha", userName = "G", stage = "middle"))
        engine.receiveUserMessage("I have something to tell you")
        assertIs<ExchangeOutcome.Replied>(engine.runDueExchange())
        val decision = assertNotNull(engine.decisionFor(clock.now()))
        assertEquals(listOf(decision.stance),
            lenientJson.decodeFromString<List<String>>(assertNotNull(store.get("exchange.stances"))))
        val system = client.calls.map { it.second.first().content }.firstOrNull { it.startsWith("You are writing as Asha") }
        if (!needsReply) {
            assertNull(system, "A quiet acknowledgment should not call the writer")
            return decision to ""
        }
        return decision to assertNotNull(system)
    }

    @Test fun ordinaryExchangeStoresStanceAndSendsTheFilledCard() = runTest {
        val (decision, system) = exchange()
        assertTrue(decision.stance in setOf("celebrate", "curious"))
        val card = repoBehaviour().stance.stances.single { it.id == decision.stance }.card
        assertTrue("How to answer this time: ${fill(card, mapOf("user" to "G", "name" to "Asha"))}" in system)
        assertTrue(DecisionText.lines(decision).any { it.startsWith("Its approach: ") })
    }

    @Test fun quietAcknowledgmentStoresNoStance() = runTest {
        val (decision, _) = exchange(needsReply = false)
        assertTrue(decision.quietAck)
        assertEquals("", decision.stance)
        assertFalse(DecisionText.lines(decision).any { it.startsWith("Its approach: ") })
    }

    @Test fun outOfRangeReaderMattersDoesNotSkipTheStance() = runTest {
        for (matters in listOf(-1, 6)) {
            val (decision, system) = exchange(matters = matters)
            assertTrue(decision.stance.isNotBlank(), "Reader returned matters=$matters")
            assertTrue("How to answer this time:" in system)
        }
    }

    @Test fun crisisExchangeHasNoStanceOrCard() = runTest {
        val (decision, system) = exchange(crisis = true)
        assertTrue(decision.crisis)
        assertEquals("", decision.stance)
        assertFalse("How to answer this time:" in system)
    }

    @Test fun aiQuestionHasNoStanceOrCard() = runTest {
        val (decision, system) = exchange(aiQuestion = true)
        assertTrue(decision.aiQuestion)
        assertEquals("", decision.stance)
        assertFalse("How to answer this time:" in system)
    }
}
