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

class InterestsTest {
    private val at10 = FixedClock(0).at(LocalDate.of(2026, 12, 14), LocalTime.of(10, 0))
    private val clock = FixedClock(at10)
    private val page = "Old railway surveys drew every halt and siding along the line. ".repeat(6)
    private val web = FakeWeb(
        results = { q -> listOf(WebResult("Archive", "https://maps.example/${q.hashCode()}", "s", "s", "Maps", null, null, 2.0, 2)) },
        pages = { u -> WebPage(u, "Archive", page) },
    )

    private fun engine(client: OpenRouterClient = FakeClient { _, _ -> "{}" }): CompanionEngine {
        val store = InMemoryStore()
        val b = repoBehaviour()
        val settings = UserSettings(slipOneIn = 0.0, pacing = false)
        val e = CompanionEngine(store, Router(client, store, { b }, { settings }, clock), { b }, { settings }, clock, Random(5))
        e.saveCharacter(CharacterCard(name = "Mina", interests = "old railway maps, stargazing"))
        e.web = { web }
        return e
    }

    private fun CompanionEngine.add(text: String, often: String = ""): String {
        val before = character()
        val after = assertNotNull(Interests.add(store, before, text, often = often))
        assertNotNull(evolution.saveInterests(before, after))
        return after.interestEntries.last().id
    }

    private fun CompanionEngine.edit(change: (CharacterCard) -> CharacterCard?) {
        val before = character()
        assertNotNull(evolution.saveInterests(before, assertNotNull(change(before))))
    }

    @Test fun frequencyIsKeptInTheirOwnWords() {
        val e = engine()
        e.add("Stargazing", often = "Whenever the sky clears")
        assertEquals("Whenever the sky clears", Interests.of(e.character()).single().often)
        assertTrue(Interests.context(e.character()).single().contains("Whenever the sky clears"))
    }

    @Test fun excludingOneLeavesUnrelatedOnesSearchable() {
        val e = engine()
        val maps = e.add("old railway maps")
        e.add("star maps")
        e.edit { Interests.setExcluded(it, maps, true, clock.now()) }
        val card = e.character()
        assertTrue(Interests.blocked(card, "historic railway maps"))
        assertFalse(Interests.blocked(card, "star maps for beginners"))
        assertFalse(Interests.blocked(card, "sourdough starters"))
        assertFalse(Interests.searchSignal(card, card.interests).contains("railway"))
        assertTrue(Interests.searchSignal(card, card.interests).contains("stargazing"))
    }

    private fun duringALookup(change: CompanionEngine.(String) -> Unit) = runTest {
        lateinit var e: CompanionEngine
        var id = ""
        val client = FakeClient { _, msgs ->
            if (msgs.first().content.contains("came across these pages")) """{"finds":[{"n":1,"keep":true,"gist":"Surveyors drew every halt."}]}"""
            else """{"queries":["historic railway maps"]}"""
        }
        e = engine(client)
        id = e.add("old railway maps")
        val results = web.results
        web.results = { q -> e.change(id); results(q) }
        e.scout.run()
        assertEquals(emptyList(), web.fetched, "no page is read for it")
        assertEquals(emptyList(), e.scout.finds())
    }

    @Test fun excludedWhileALookupIsRunning() =
        duringALookup { id -> edit { Interests.setExcluded(it, id, true, clock.now()) } }

    @Test fun excludedAndAllowedAgainDoesNotReviveTheLookup() = duringALookup { id ->
        edit { Interests.setExcluded(it, id, true, clock.now()) }
        edit { Interests.setExcluded(it, id, false, clock.now()) }
    }

    @Test fun movedToThePastWhileALookupIsRunning() =
        duringALookup { id -> edit { Interests.setPast(it, id, true, clock.now()) } }

    @Test fun correctedWhileALookupIsRunning() =
        duringALookup { id -> edit { Interests.correct(it, id, "canal boats", clock.now()) } }

    private fun opening(e: CompanionEngine, id: String, text: String) = e.outreach.saveOpening(
        Opening(id, "2026-12-14", clock.now(), clock.now() + 3_600_000, "share", text, "", listOf(text), 1.0, clock.now()))

    @Test fun unsentMentionsAreWithdrawnAndTheRestStays() {
        val e = engine()
        val maps = e.add("old railway maps")
        opening(e, "o1", "I found that railway route")
        opening(e, "o2", "how did the interview go?")
        e.edit { Interests.setPast(it, maps, true, clock.now()) }
        assertEquals(listOf("o2"), e.outreach.pending().map { it.id })
        assertEquals("old railway maps", Interests.of(e.character(), past = true).single().text)
    }

    @Test fun aDraftWrittenBeforeTheChangeIsStoppedAtDelivery() {
        val e = engine()
        val maps = e.add("old railway maps")
        val written = clock.now()
        e.edit { Interests.setExcluded(it, maps, true, written) }
        opening(e, "o1", "that railway line again")
        val o = e.outreach.pending().single()
        assertEquals(Interests.DROPPED_NOTE, e.outreach.gate(o.copy(createdAt = written), written))
        // She can still talk about it in something written afterwards.
        assertFalse(Interests.withdrawsOpening(e.character(), o.copy(createdAt = written + 1), emptyList()))
    }

    @Test fun deletedWordingStaysOutAndCanBeAddedAgain() {
        val e = engine()
        val maps = e.add("railway maps")
        e.edit { Interests.remove(it, maps, clock.now()) }
        assertTrue(Interests.of(e.character()).isEmpty())
        assertTrue(Interests.blocked(e.character(), "railway maps"))
        e.add("railway maps")
        assertFalse(Interests.blocked(e.character(), "railway maps"))
        assertNull(Interests.setPast(e.character(), maps, true, clock.now()))
    }

    @Test fun undoRestoresOneEntryAndKeepsALaterOne() {
        val e = engine()
        val maps = e.add("railway maps")
        val before = e.character()
        val change = assertNotNull(e.evolution.saveInterests(before, assertNotNull(Interests.setExcluded(before, maps, true, clock.now()))))
        e.add("stargazing")
        e.evolution.undo(change.id)
        assertEquals(listOf(false, false), e.character().interestEntries.map { it.excluded })
    }

    @Test fun entriesStayOnThePhoneAndTravelInTheCardFile() {
        val card = CharacterCard(name = "Mina", interestEntries = listOf(Interest("in1", "railway maps")))
        val own = lenientJson.encodeToString(CharacterCard.serializer(), card)
        val preview = CardImport.preview("""{"data":{"extensions":{"companion_app":$own}}}""")
        assertEquals(card.interestEntries, preview.card?.interestEntries)
        assertTrue("Interests" in preview.sections)
    }
}
