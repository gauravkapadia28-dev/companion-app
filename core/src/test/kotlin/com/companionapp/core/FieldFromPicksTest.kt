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

    private fun manyBiographyPicks(minEarlier: Int = 20): Pair<OptionFile, List<String>> {
        val file = repoBehaviour().options.getValue("biography")
        val order = file.parts.map { it.id }
        val sorted = file.options.sortedBy { order.indexOf(it.part).let { i -> if (i < 0) Int.MAX_VALUE else i } }
        val lastPart = file.parts.last().id
        val lastPick = sorted.last { it.part == lastPart }
        val earlier = sorted.filter { it.part != lastPart }.take(minEarlier).map { it.id }
        return file to (earlier + lastPick.id)
    }

    @Test fun everyPickIncludingTheLastSectionReachesDraftingAndTheFallback() = runTest {
        val (file, ids) = manyBiographyPicks()
        assertTrue(ids.size >= 20)
        val draft = CharacterCard(name = "Asha", picks = mapOf("biography" to ids))
        val expectedFallback = OptionFit.text(file, ids)
        val lastText = file.byId(ids.last())!!.text
        assertTrue(lastText in expectedFallback, "the last section's pick is in the plain fallback")
        val failing = engine(FakeClient { _, _ -> throw LlmException("down", 503) })
        val fallback = failing.writeFromPicks(draft, "biography")
        assertEquals(expectedFallback, fallback, "offline fallback lists every pick")
        for (id in ids) assertTrue(file.byId(id)!!.text in fallback, "missing ${file.byId(id)!!.label} from fallback")

        // Drafting: more than 12 picks take more than one bounded call, and every pick reaches a prompt.
        var n = 0
        val client = FakeClient { _, _ -> "Batch ${++n}." }
        val e = engine(client)
        val out = e.writeFromPicks(draft, "biography")
        assertTrue(client.calls.size >= 2, "20+ picks need bounded batches, got ${client.calls.size}")
        val prompts = client.calls.map { it.second.last().content }
        assertTrue(prompts.sumOf { p -> p.lines().count { it.startsWith("- ") } } == ids.size,
            "every pick, including the last section's, reaches a drafting prompt exactly once")
        assertTrue(prompts.any { lastText in it }, "the last section's pick reaches a request")
        assertEquals((1..client.calls.size).joinToString(" ") { "Batch $it." }, out, "batches merge deterministically")
    }

    @Test fun eachBatchStaysWithinTheProcessingBound() = runTest {
        val (file, ids) = manyBiographyPicks(30)
        val draft = CharacterCard(name = "Asha", picks = mapOf("biography" to ids))
        val client = FakeClient { _, _ -> "ok" }
        val e = engine(client)
        e.writeFromPicks(draft, "biography")
        assertTrue(client.calls.size == 3, "41 picks take 3 bounded batches (12+12+12+5 -> 4), got ${client.calls.size}")
        for (call in client.calls) {
            val lines = call.second.last().content.lines().count { it.startsWith("- ") }
            assertTrue(lines in 1..12, "each request stays within 12 picks, got $lines")
        }
    }

    @Test fun aFailedBatchFallsBackToItsOwnPicksOnly() = runTest {
        val (file, ids) = manyBiographyPicks(20)
        val draft = CharacterCard(name = "Asha", picks = mapOf("biography" to ids))
        var n = 0
        val client = FakeClient { _, _ -> n++; if (n == 2) throw java.io.IOException("down") else "First batch." }
        val out = engine(client).writeFromPicks(draft, "biography")
        assertTrue(out.startsWith("First batch."), out.take(80))
        val order = file.parts.map { it.id }
        val secondBatch = ids.sortedBy { id -> order.indexOf(file.byId(id)!!.part) }.drop(12)
        for (id in secondBatch) assertTrue(file.byId(id)!!.text in out, "the failed batch lists its picks instead")
    }

    @Test fun aCapStopsFurtherBatchesAndKeepsEveryPick() = runTest {
        val (file, ids) = manyBiographyPicks(20)
        val draft = CharacterCard(name = "Asha", picks = mapOf("biography" to ids))
        val store = InMemoryStore()
        val clock = FixedClock(FixedClock(0).at(LocalDate.of(2027, 1, 4), LocalTime.of(10, 0)))
        store.addCost(CostEntry(at = clock.now(), job = "compose", model = "m", provider = null, promptTokens = 0,
            completionTokens = 0, cachedTokens = 0, costUsd = 0.02, latencyMs = 1, ok = true))
        val client = FakeClient { _, _ -> "unused" }
        val capped = engine(client, settings = UserSettings(dailyCapUsd = 0.01), store = store, clock = clock)
        assertEquals(OptionFit.text(file, ids), capped.writeFromPicks(draft, "biography"))
        assertEquals(0, client.calls.size, "no call is made once the cap is reached")
    }

    @Test fun fieldFromPicksSurfacesCapReachedNoticeWhileKeepingFallbackText() = runTest {
        val store = InMemoryStore()
        val clock = FixedClock(FixedClock(0).at(LocalDate.of(2027, 1, 4), LocalTime.of(10, 0)))
        store.addCost(CostEntry(at = clock.now(), job = "compose", model = "m", provider = null, promptTokens = 0,
            completionTokens = 0, cachedTokens = 0, costUsd = 0.02, latencyMs = 1, ok = true))
        val client = FakeClient { _, _ -> "unused" }
        val capped = engine(client, settings = UserSettings(dailyCapUsd = 0.01), store = store, clock = clock)
        val draft = CharacterCard(name = "Asha", picks = picks)
        val expected = OptionFit.text(repoBehaviour().options.getValue("work"), listOf("work_baker"))
        val result = capped.writeFromPicksResult(draft, "work")
        assertTrue(result.usedFallback, "the fallback text was used")
        assertEquals(expected, result.text, "every pick stays in the fallback text")
        assertEquals(SuggestErrors.capMessage(0.01), result.notice, "the cap notice is surfaced")
        assertTrue(client.calls.isEmpty(), "no model call is made once the cap is reached")
    }
}
