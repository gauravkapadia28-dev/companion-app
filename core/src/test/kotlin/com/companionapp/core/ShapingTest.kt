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

class ShapingTest {
    private val zoneClock = FixedClock(0)
    private fun at(h: Int, m: Int = 0): Long =
        zoneClock.at(LocalDate.of(2026, 12, 12), LocalTime.of(h, m))

    private val readJson = """{"wants":"chat","mood":"fine","tone":"light","situation":"banter","matters":1,"topics":[],"query":"","needs_reply":true,"sincere_ai_question":false,"crisis":false,"note":""}"""

    private fun engine(client: OpenRouterClient, store: Store = InMemoryStore(), settings: UserSettings = UserSettings(),
                       shaping: ShapingConfig? = null): Pair<CompanionEngine, FixedClock> {
        val clock = FixedClock(at(20))
        val base = repoBehaviour()
        val b = if (shaping == null) base else Behaviour(base.version, base.prompts, base.models, base.timing, base.voice,
            base.guardrails, base.memory, base.life, base.outreach, base.scout, base.evolution, base.testing, base.loops, shaping, base.tags)
        val router = Router(client, store, { b }, { settings }, clock)
        val e = CompanionEngine(store, router, { b }, { settings }, clock, Random(7))
        e.saveCharacter(CharacterCard(name = "Asha", userName = "G", city = "Pune", stage = "middle",
            samples = "[banter] lol no way\n[comfort] ugh that's rough, come here\nhaha ok fine"))
        return e to clock
    }

    private fun event(id: String = "se1", triggers: List<String> = listOf("band"), showsUp: String = "sometimes",
                      effectNow: String = "you go quiet when someone mentions a band") = ShapingEvent(
        id = id, title = "the band that fell apart", whenText = "years ago", whatHappened = "we broke up before the tour",
        processed = "working through it", effectNow = effectNow, triggers = triggers, showsUp = showsUp,
        createdAt = 1000, updatedAt = 1000)

    @Test fun roundTripSaveGetDelete() {
        val store = InMemoryStore()
        val se = ShapingEvents(store) { ShapingConfig() }
        val e = event()
        se.save(e)
        assertEquals(e, se.get(e.id))
        assertEquals(listOf(e), se.all())
        se.delete(e.id)
        assertNull(se.get(e.id))
        assertTrue(se.all().isEmpty())
    }

    @Test fun matchesWordPhraseAndNotShortWord() {
        val se = ShapingEvents(InMemoryStore()) { ShapingConfig() }
        val word = event(triggers = listOf("band"))
        assertTrue(se.matches(word, listOf("band"), ""))
        assertTrue(se.matches(word, emptyList(), "we saw a band last night"))
        assertFalse(se.matches(word, listOf("food"), "we ate dinner"))

        val phrase = event(triggers = listOf("the old band"))
        assertTrue(se.matches(phrase, emptyList(), "remember the old band days"))
        assertTrue(se.matches(phrase, emptyList(), "the band was old"), "all the words, any order")
        assertFalse(se.matches(phrase, emptyList(), "the band was great"), "one word of a phrase isn't enough")

        val short = event(triggers = listOf("go"))
        assertFalse(se.matches(short, listOf("go"), "go"), "short words don't match")
    }

    @Test fun surfacesIsDeterministicAndRateMatchesConfig() {
        val cfg = ShapingConfig(rarely = 0.15, sometimes = 0.4, often = 0.75)
        val se = ShapingEvents(InMemoryStore()) { cfg }
        val e = event()
        assertEquals(se.surfaces(e, 42), se.surfaces(e, 42), "same seed gives same answer")
        for ((showsUp, rate) in listOf("rarely" to cfg.rarely, "sometimes" to cfg.sometimes, "often" to cfg.often)) {
            val ev = event(showsUp = showsUp)
            var n = 0
            for (seed in 0..1999) if (se.surfaces(ev, seed.toLong())) n++
            val observed = n / 2000.0
            assertTrue(kotlin.math.abs(observed - rate) <= 0.05, "$showsUp: expected ~$rate, got $observed")
        }
    }

    @Test fun effectLinesAppearInComposeAndDisappearAfterDelete() = runTest {
        val client = FakeClient { _, msgs ->
            if (msgs.first().content.contains("You read the newest")) readJson
            else """{"move":"reply","bubbles":["ok so the band thing"]}"""
        }
        val (e, clock) = engine(client, shaping = ShapingConfig(often = 1.0))
        val se = ShapingEvents(e.store) { repoBehaviour().shaping }
        val ev = event()
        se.save(ev)
        clock.time = e.receiveUserMessage("the band thing came up")
        e.runDueExchange()
        val compose = client.calls.last().second
        assertTrue(compose.any { it.content.contains(ev.effectNow) }, "effect line is in the compose prompt")

        se.delete(ev.id)
        client.calls.clear()
        clock.time = e.receiveUserMessage("the band thing again")
        e.runDueExchange()
        val compose2 = client.calls.last().second
        assertFalse(compose2.any { it.content.contains(ev.effectNow) }, "effect line gone after delete")
    }

    @Test fun toldStoryMarksSharedWithUser() = runTest {
        val client = FakeClient { _, msgs ->
            if (msgs.first().content.contains("You read the newest"))
                readJson.replace("\"topics\":[]", "\"topics\":[\"band\"]")
            else """{"move":"reply","bubbles":["ok so the band thing"],"told_story":true}"""
        }
        val (e, clock) = engine(client, shaping = ShapingConfig(often = 1.0))
        val se = ShapingEvents(e.store) { repoBehaviour().shaping }
        val ev = event(triggers = listOf("band"), showsUp = "often")
        se.save(ev)
        clock.time = e.receiveUserMessage("tell me about the band")
        e.runDueExchange()
        val after = se.get(ev.id)
        assertNotNull(after)
        assertTrue(after.sharedWithUser, "told_story marks the event shared")
    }

    @Test fun suggestParsesThreeOptions() = runTest {
        val client = FakeClient { _, _ ->
            """{"options":["one","two","three","four"]}"""
        }
        val (e, _) = engine(client)
        val assist = ShapingAssist(e)
        val options = assist.suggest(event(), "title")
        assertEquals(listOf("one", "two", "three"), options)
    }
}
