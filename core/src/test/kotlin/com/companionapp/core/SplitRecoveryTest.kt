package com.companionapp.core

import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/** Two fictional Leelas, joined in either order, then a split interrupted by a failed save. */
class SplitRecoveryTest {
    private val clock = FixedClock(1_800_000_000_000L)
    private var next = 100
    private val ids = PeopleIds({ "$it${next++}" }, { "pe${next++}" })

    private class FailingEntries(val backing: InMemoryStore = InMemoryStore()) : Store by backing {
        var fail = false
        override fun put(key: String, value: String?) {
            if (fail && key == CompanionEngine.KEY_CHARACTER) error("Card write failed")
            backing.put(key, value)
        }
    }

    private fun engine(store: Store = InMemoryStore()): CompanionEngine {
        val b = repoBehaviour()
        val s = UserSettings(slipOneIn = 0.0, pacing = false, outreach = false, web = false)
        return CompanionEngine(store, Router(FakeClient { _, _ -> error("no calls") }, store, { b }, { s }, clock), { b }, { s }, clock, Random(5))
    }

    private fun person(target: String) = ProfileLink(LinkKind.PERSON, target)

    private fun twoLeelas(): PeopleBook {
        var card = ProfileDetails.addField(CharacterCard(name = "Mina"), "pf1", "Keepsakes")
        card = ProfileDetails.add(card, "pe1", "Train tickets in a blue tin.", fieldId = "pf1")
        return PeopleBook(ProfileDetails.link(card, "pe1", person("c1")),
            cast = listOf(CastMember("c1", "Leela", "cousin"), CastMember("c2", "Leela", "colleague")))
    }

    private fun joined(book: PeopleBook, x: String, y: String, name: String = "Leela") =
        assertIs<JoinResult.Joined>(People.join(book, x, y, name, ids))

    private fun entry(b: PeopleBook, id: String) = assertNotNull(ProfileDetails.entry(b.card, id))

    @Test fun splitIsInterruptedThenRetriedForBothJoinOrders() {
        for ((first, second) in listOf("c1" to "c2", "c2" to "c1")) {
            val store = FailingEntries()
            val e = engine(store)
            val start = twoLeelas()
            e.saveCharacter(start.card)
            start.cast.forEach(e.life.records::saveCast)

            var joinId = ""
            e.evolution.editPeople("Join") { b ->
                val result = People.join(b, first, second, "Leela", e.evolution.peopleIds())
                result as JoinResult.Joined
                joinId = result.id
                result.book
            }
            e.evolution.editPeople("Seat") { b ->
                b.copy(card = ProfileDetails.link(
                    ProfileDetails.add(b.card, "pe3", "Prefers the window seat."), "pe3", person(joinId)))
            }
            e.evolution.editPeople("Note") { b ->
                b.copy(card = ProfileDetails.link(
                    ProfileDetails.add(b.card, "pe4", "Said maybe Saturday."), "pe4", person(joinId)))
            }

            val before = e.evolution.peopleBook()
            store.fail = true
            assertFailsWith<IllegalStateException> {
                e.evolution.editPeople("Split") { People.separate(it, joinId, e.evolution.peopleIds()) }
            }
            assertEquals(before, e.evolution.peopleBook())
            store.fail = false

            assertIs<Evolution.PeopleSave.Saved>(
                e.evolution.editPeople("Split") { People.separate(it, joinId, e.evolution.peopleIds()) })

            val split = e.evolution.peopleBook()
            assertEquals(2, e.life.records.people().size)
            assertEquals(listOf(person("c1")), entry(split, "pe1").links)
            assertEquals(listOf(ApartPair("c1", "c2")), split.apart)

            // Both ambiguous notes wait in Unfiled.
            assertEquals(2, split.card.profileEntries.count { it.attributionPending })
            assertEquals(setOf("pe3", "pe4"), split.card.profileEntries
                .filter { it.attributionPending }.map { it.id }.toSet())
            assertTrue(split.card.profileEntries.filter { it.attributionPending }.all { it.fieldId.isEmpty() })
            assertEquals(0, ProfileReplies.facts(split.card).count { "window" in it.text || "Saturday" in it.text })

            // Assign the window seat to the colleague; the Saturday note stays Unfiled.
            val settled = People.assign(split, "pe3", "c2")
            e.evolution.editPeople("Assign") { settled }
            val after = e.evolution.peopleBook()
            assertEquals(listOf(person("c2")), entry(after, "pe3").links)
            assertFalse(entry(after, "pe3").attributionPending)
            assertEquals(1, after.card.profileEntries.count { it.attributionPending })
            val waiting = entry(after, "pe4")
            assertEquals("", waiting.fieldId)
            assertEquals(setOf("c1", "c2"), People.pendingChoices(after, waiting).map { it.id }.toSet())
            assertFalse(ProfileReplies.facts(after.card).any { "Saturday" in it.text })

            // Assign one new fact to the cousin.
            val added = People.assign(after, "pe4", "c1")
            e.evolution.editPeople("Assign note") { added }
            val done = e.evolution.peopleBook()
            assertEquals(listOf(person("c1")), entry(done, "pe4").links)
            assertFalse(entry(done, "pe4").attributionPending)
            assertEquals(0, done.card.profileEntries.count { it.attributionPending })
            assertEquals(2, e.life.records.people().size)
        }
    }
}
