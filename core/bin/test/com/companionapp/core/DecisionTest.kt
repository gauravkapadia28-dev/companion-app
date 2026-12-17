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

class DecisionTest {
    private val decision = ExchangeDecision(
        exchangeId = 123L, at = 123L, availability = Availability.FREE.name,
        topics = listOf("work"), move = "reply",
    )

    private fun client(needsReply: Boolean = true) = FakeClient { _, messages ->
        if (messages.first().content.contains("You read the newest"))
            """{"wants":"chat","mood":"fine","tone":"light","situation":"banter","matters":1,"topics":["interview"],"query":"","needs_reply":$needsReply,"sincere_ai_question":false,"crisis":false,"note":""}"""
        else """{"move":"reply","bubbles":["hey, tell me more"]}"""
    }

    private fun engine(
        client: OpenRouterClient, settings: UserSettings = UserSettings(), seed: Int = 7,
    ): Pair<CompanionEngine, FixedClock> {
        val store = InMemoryStore()
        val clock = FixedClock(0)
        clock.time = clock.at(LocalDate.of(2026, 12, 12), LocalTime.of(20, 0))
        val b = repoBehaviour()
        val router = Router(client, store, { b }, { settings }, clock)
        val e = CompanionEngine(store, router, { b }, { settings }, clock, Random(seed))
        e.saveCharacter(CharacterCard(name = "Asha", userName = "G", city = "Pune", stage = "middle",
            samples = "[banter] lol no way\n[comfort] ugh that's rough, come here\nhaha ok fine"))
        return e to clock
    }

    private suspend fun replyExchangeId(e: CompanionEngine): Long {
        val out = assertIs<ExchangeOutcome.Replied>(e.runDueExchange())
        return assertNotNull(out.messages.first().exchangeId)
    }

    @Test fun ordinaryExchangeStoresDecisionForReply() = runTest {
        val (e, clock) = engine(client())
        clock.time = e.receiveUserMessage("guess what happened")
        val availability = e.liveState(clock.now()).availability.name

        val recorded = assertNotNull(e.decisionFor(replyExchangeId(e)))

        assertEquals(availability, recorded.availability)
        assertEquals(listOf("interview"), recorded.topics)
        assertEquals("reply", recorded.move)
        assertFalse(recorded.forced)
    }

    @Test fun getReplyStoresForcedDecision() = runTest {
        val (e, clock) = engine(client())
        val due = e.receiveUserMessage("you there?")
        assertEquals(ExchangeOutcome.NotYet(due), e.runDueExchange())
        assertEquals(clock.now(), e.replyNow())

        val recorded = assertNotNull(e.decisionFor(replyExchangeId(e)))

        assertTrue(recorded.forced)
        assertNull(e.store.get(CompanionEngine.KEY_FORCE))
    }

    @Test fun dueFollowUpIsRecordedAndSentToCompose() = runTest {
        val client = client()
        val (e, clock) = engine(client, settings = UserSettings(pacing = false))
        val loop = e.loops.add("user", "job interview", "event", "tomorrow 3pm", 4, emptyList(), clock.now())
        clock.time = loop.followUps.first().at
        e.receiveUserMessage("hey")

        val recorded = assertNotNull(e.decisionFor(replyExchangeId(e)))

        assertEquals(loop.id, recorded.followUpLoopId)
        assertTrue(recorded.followUpLine.isNotBlank())
        val compose = client.calls.map { it.second }.single {
            it.first().content.startsWith("You are writing as Asha")
        }
        assertTrue(compose.any { recorded.followUpLine in it.content })
    }

    @Test fun crisisDecisionSuppressesFollowUpReactionsAndShaping() = runTest {
        val (e, clock) = engine(client())
        val loop = e.loops.add("user", "job interview", "event", "tomorrow 3pm", 4, emptyList(), clock.now())
        clock.time = loop.followUps.first().at
        assertNotNull(e.loops.dueFollowUp(clock.now(), listOf("interview")))
        // The read reply says crisis=false, so the message itself must trigger the rule.
        assertEquals(clock.now(), e.receiveUserMessage("i want to die"))

        val recorded = assertNotNull(e.decisionFor(replyExchangeId(e)))

        assertTrue(recorded.crisis)
        assertNull(recorded.followUpLoopId)
        assertFalse(recorded.canReact)
        assertTrue(recorded.shapingIds.isEmpty())
    }

    @Test fun quietAcknowledgementStoresDecisionWithoutAReply() = runTest {
        val client = client(needsReply = false)
        // With pacing off, the quiet-ack check uses the first draw from Random(1), below 0.5.
        val (e, clock) = engine(client, settings = UserSettings(pacing = false), seed = 1)
        clock.time = e.receiveUserMessage("ok")

        val out = assertIs<ExchangeOutcome.Replied>(e.runDueExchange())

        assertTrue(out.messages.isEmpty())
        assertTrue(client.calls.single().second.first().content.contains("You read the newest"))
        // There is no reply bubble to look up; a quiet ack uses the notice time as its exchange ID.
        val recorded = assertNotNull(e.decisionFor(clock.now()))
        assertFalse(recorded.needsReply)
        assertTrue(recorded.quietAck)
    }

    @Test fun chatWipeRemovesDecisionFromRealExchange() = runTest {
        val (e, clock) = engine(client())
        clock.time = e.receiveUserMessage("guess what happened")
        val exchangeId = replyExchangeId(e)
        assertNotNull(e.decisionFor(exchangeId))

        DataWiper.wipe(e.store, DataWiper.CHAT)

        assertNull(e.decisionFor(exchangeId))
    }

    @Test fun decisionRoundTripsWithInputsAndScheduledOutput() {
        val recorded = decision.copy(
            forced = true, canReact = true, followUpLoopId = "loop-456", followUpIndex = 1,
            followUpLine = "Ask how the interview went.", replyTo = 2, reacted = true,
        )
        val json = lenientJson.encodeToString(ExchangeDecision.serializer(), recorded)
        assertEquals(recorded, lenientJson.decodeFromString(ExchangeDecision.serializer(), json))
    }

    @Test fun chatWipeRemovesDecisionsAndRecalls() {
        val store = InMemoryStore()
        val decisionKey = "exchange.decision.${decision.exchangeId}"
        val recallKey = "recall.${decision.exchangeId}"
        store.put(decisionKey, lenientJson.encodeToString(ExchangeDecision.serializer(), decision))
        store.put(recallKey, """["An old conversation"]""")
        store.put(CompanionEngine.KEY_CHARACTER, "{}")

        DataWiper.wipe(store, DataWiper.CHAT)

        assertNull(store.get(decisionKey))
        assertNull(store.get(recallKey))
        assertEquals("{}", store.get(CompanionEngine.KEY_CHARACTER))
    }

    @Test fun displayUsesWordsRatherThanCountsOrIds() {
        val lines = DecisionText.lines(decision.copy(
            shapingIds = listOf("event-123", "event-456"), frictionCause = "the plans changed without warning",
        ))
        assertTrue("Its past came into it: two shaped events." in lines)
        assertTrue("Something still bothered it: the plans changed without warning" in lines)
        assertFalse(lines.any { it.any(Char::isDigit) })
    }

    @Test fun displayDistinguishesQuietAcknowledgementFromAForcedReply() {
        val forced = decision.copy(forced = true, availability = Availability.ASLEEP.name)
        assertEquals(listOf(
            "You tapped Get Reply, so it answered at once.",
            "It was asleep and woke up to answer.",
        ), DecisionText.lines(forced))
        assertEquals(
            listOf("It didn't need to reply; seeing it was enough."),
            DecisionText.lines(forced.copy(needsReply = false, quietAck = true, move = "")),
        )
    }

    @Test fun displayDistinguishesScheduledReactionFromPermission() {
        val allowed = decision.copy(canReact = true)
        assertEquals(listOf("A reaction was allowed this time."), DecisionText.lines(allowed))
        assertEquals(listOf("It reacted with an emoji."), DecisionText.lines(allowed.copy(reacted = true)))
    }
}
