package com.companionapp.core

import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertIs

/** Relinks real outing participants and reads the same fictional store back. */
class OutingLinksTest {
    private val clock = FixedClock(1_800_000_000_000L)
    private var next = 100
    private val ids = PeopleIds({ "$it${next++}" }, { "pe${next++}" })

    private fun engine(store: Store): CompanionEngine {
        val b = repoBehaviour()
        val s = UserSettings(slipOneIn = 0.0, pacing = false, outreach = false, web = false)
        return CompanionEngine(store, Router(FakeClient { _, _ -> error("no calls") }, store, { b }, { s }, clock), { b }, { s }, clock, Random(5))
    }

    private fun there(e: CompanionEngine, eventId: String): List<String> =
        People.namesOn(e.evolution.peopleBook(), LinkKind.EVENT, eventId, e.shaping.get(eventId)!!.people)

    @Test fun relinkingOneOutingGuestKeepsTheEventOtherGuestNotesAndOneLinkEach() {
        val store = InMemoryStore()
        val event = ShapingEvent(
            id = "se-outing",
            title = "Fictional pottery outing",
            whenText = "Last September",
            people = listOf("Ari", "Bex"),
            processed = "mostly at peace",
            processedNotes = "I felt steadier after talking it through.",
            createdAt = clock.now(),
            updatedAt = clock.now(),
        )
        val first = engine(store)
        listOf(
            CastMember("c1", "Ari"),
            CastMember("c2", "Bex"),
            CastMember("c3", "Cleo"),
        ).forEach(first.life.records::saveCast)
        first.evolution.saveShapingEvent(event)
        first.evolution.editPeople("Link Ari") { People.link(it, PersonLink("pl-ari", LinkKind.EVENT, event.id, "c1", "Ari")) }
        first.evolution.editPeople("Link Bex") { People.link(it, PersonLink("pl-bex", LinkKind.EVENT, event.id, "c2", "Bex")) }

        assertEquals(event.id, first.shaping.all().single().id)
        assertEquals(listOf("Ari", "Bex"), there(first, event.id))

        val relinked = first.evolution.editPeople("Correct to Cleo") { People.relink(it, "pl-ari", "c3") }
        assertIs<Evolution.PeopleSave.Saved>(relinked)

        val second = engine(store)
        val saved = assertNotNull(second.shaping.get(event.id))
        assertEquals(event.id, saved.id)
        assertEquals(listOf("Cleo", "Bex"), there(second, event.id))
        assertEquals("mostly at peace", saved.processed)
        assertEquals("I felt steadier after talking it through.", saved.processedNotes)

        val links = second.evolution.peopleBook().links.filter { it.kind == LinkKind.EVENT && it.targetId == event.id }
        assertEquals(2, links.size)
        assertEquals(setOf("pl-ari", "pl-bex"), links.map { it.id }.toSet())
        assertEquals("c3", links.single { it.id == "pl-ari" }.personId)
        assertEquals("c2", links.single { it.id == "pl-bex" }.personId)
    }
}
