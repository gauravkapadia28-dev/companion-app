package com.companionapp.core

import kotlinx.coroutines.test.runTest
import java.io.File
import java.time.LocalDate
import java.time.LocalTime
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Step B1: a field's text written from its picked options, with the joined texts standing in when no model answers. */
class FieldFromPicksTest {
    private val dir = listOf(File("../behaviour"), File("behaviour")).first { it.exists() }

    private fun engine(client: OpenRouterClient, settings: UserSettings = UserSettings(), store: InMemoryStore = InMemoryStore(),
                       clock: FixedClock = FixedClock(0)): CompanionEngine {
        val b = repoBehaviour()
        return CompanionEngine(store, Router(client, store, { b }, { settings }, clock), { b }, { settings }, clock, Random(7))
    }

    private val picks = mapOf("work" to listOf("work_baker"))

    @Test fun picksAreWrittenIntoOneOrTwoSentences() = runTest {
        val client = FakeClient { _, _ -> "  They bake at a small café kitchen.  " }
        val e = engine(client)
        val draft = CharacterCard(name = "Asha", userName = "G", picks = picks)
        val out = e.writeFromPicks(draft, "work")
        assertEquals("They bake at a small café kitchen.", out)
        assertEquals("field_from_picks", e.store.recentCosts(10).single().job)
        val sent = client.calls.single().second
        val user = sent.last().content
        val text = e.behaviour().options.getValue("work").byId("work_baker")!!.text
        assertTrue(text in user, "the picked option's text is in the request:\n$user")
        assertTrue("FIELD: work" in user)
        assertTrue("THE CARD\n" in user)
        assertFalse("{{" in sent.first().content, "the system prompt is filled in")
    }

    @Test fun withoutAModelTheJoinedTextStandsIn() = runTest {
        val ids = listOf("work_baker")
        val expected = OptionFit.text(repoBehaviour().options.getValue("work"), ids)
        val draft = CharacterCard(name = "Asha", picks = picks)
        val failing = engine(FakeClient { _, _ -> throw LlmException("down", 503) })
        assertEquals(expected, failing.writeFromPicks(draft, "work"))
        // A cap reached is not an error the button shows: the joined texts stand in.
        val store = InMemoryStore()
        val clock = FixedClock(FixedClock(0).at(LocalDate.of(2027, 1, 4), LocalTime.of(10, 0)))
        store.addCost(CostEntry(at = clock.now(), job = "compose", model = "m", provider = null, promptTokens = 0,
            completionTokens = 0, cachedTokens = 0, costUsd = 0.02, latencyMs = 1, ok = true))
        val capped = engine(FakeClient { _, _ -> "unused" }, settings = UserSettings(dailyCapUsd = 0.01), store = store, clock = clock)
        assertEquals(expected, capped.writeFromPicks(draft, "work"))
    }

    @Test fun fencedRepliesAreUnwrapped() = runTest {
        val e = engine(FakeClient { _, _ -> "```text\nThey bake at a small café kitchen.\n```" })
        assertEquals("They bake at a small café kitchen.", e.writeFromPicks(CharacterCard(picks = picks), "work"))
    }

    @Test fun noPicksGivesAnEmptyString() = runTest {
        val e = engine(FakeClient { _, _ -> "They bake at a small café kitchen." })
        assertEquals("", e.writeFromPicks(CharacterCard(name = "Asha"), "work"))
    }

    @Test fun unknownFieldGivesAnEmptyString() = runTest {
        val e = engine(FakeClient { _, _ -> "They bake at a small café kitchen." })
        val draft = CharacterCard(name = "Asha", picks = mapOf("nonsense" to listOf("work_baker")))
        assertEquals("", e.writeFromPicks(draft, "nonsense"))
    }

    @Test fun oldReleasesStillLoad() {
        val b = Behaviour.load { path ->
            if (path == "prompts/field_from_picks_system.txt") null
            else File(dir, path).takeIf { it.exists() }?.readText()
        }
        assertEquals(Behaviour.OPTIONAL_PROMPTS.getValue("field_from_picks_system"), b.prompt("field_from_picks_system"))
        assertFalse("field_from_picks_system" in Behaviour.PROMPTS, "it stays optional so older releases load")
    }
}
