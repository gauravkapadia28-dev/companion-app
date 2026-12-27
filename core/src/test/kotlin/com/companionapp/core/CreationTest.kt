package com.companionapp.core

import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

class CreationTest {
    private val blank = FirstRun.State().card

    private fun reopen(state: FirstRun.State): Entry.Destination {
        val store = InMemoryStore()
        FirstRun.write(store, state)
        return Entry.decideFor(store, hasKey = false, restoreMarker = false, hasStoredCard = false, cardUnreadable = false)
    }

    private fun engine(store: InMemoryStore, client: FakeClient = FakeClient { _, _ -> "" }): CompanionEngine {
        val b = repoBehaviour()
        val clock = FixedClock(0)
        return CompanionEngine(store, Router(client, store, { b }, { UserSettings() }, clock), { b }, { UserSettings() }, clock, Random(1))
    }

    @Test fun aBioWithoutANameSurvivesReopening() {
        val typed = Creation.start().let { it.copy(card = it.card.copy(biography = "Grew up in Pune.")) }
        val d = assertIs<Entry.Destination.Draft>(reopen(typed))
        assertEquals("Grew up in Pune.", d.state.card.biography)
        assertEquals("", d.state.card.name)
        assertEquals(Entry.Topic.BASICS, d.topic)
    }

    @Test fun everyTopicReopensByNameEvenWhenAnotherSharesItsOldStep() {
        for (topic in Entry.Topic.entries) {
            val s = Creation.openTopic(Creation.openTopics(Creation.start(blank.copy(city = "Pune"))), topic)
            val d = assertIs<Entry.Destination.Draft>(reopen(s))
            assertEquals(topic, d.topic)
            assertEquals(s, d.state, "the way back is saved too")
        }
    }

    @Test fun anOldSavedDraftKeepsItsValuesAndStep() {
        val store = InMemoryStore()
        store.put(FirstRun.KEY, """{"step":5,"card":{"name":"Mira","relationship":"","relationshipKind":"close friend"}}""")
        val r = FirstRun.readDraft(store)
        assertTrue(r.real)
        assertEquals("close friend", r.state.card.relationshipKind)
        assertEquals(Entry.Topic.LIFE_SO_FAR, Creation.topic(r.state))
        assertEquals(Entry.Topic.LOOKS, Creation.topic(Creation.back(r.state)!!))
        val noTopic = FirstRun.State(step = FirstRun.STEP_KEY, card = blank.copy(name = "Mira"))
        assertEquals(Creation.start(noTopic.card), Creation.resume(noTopic))
    }

    @Test fun anUntouchedDraftIsNotADraft() {
        for (topic in Entry.Topic.entries) {
            val opened = Creation.openTopic(Creation.start(), topic)
            assertFalse(FirstRun.isRealDraft(opened))
            assertNull(assertIs<Entry.Destination.Welcome>(reopen(opened)).draft)
        }
        val old = FirstRun.State(step = 4, card = blank.copy(relationshipKind = "close friend"))
        assertFalse(FirstRun.isRealDraft(old), "close friend was already picked in untouched older drafts")
        assertTrue(FirstRun.isRealDraft(Creation.start(blank.copy(relationshipKind = "close friend"))), "here the user picked it")
    }

    @Test fun nextFollowsTheGuidedOrderThenOffersTheRest() {
        var s = Creation.start()
        val seen = mutableListOf(Creation.topic(s))
        while (!Creation.atTopics(s)) { s = Creation.next(s); if (!Creation.atTopics(s)) seen += Creation.topic(s) }
        assertEquals<List<Entry.Topic?>>(Creation.GUIDED, seen)
        assertEquals(Entry.Topic.entries.toSet(), (Creation.GUIDED + Creation.OPTIONAL).toSet())
        assertFalse(Creation.onSideTrip(s))
        val friends = Creation.openTopic(s, Entry.Topic.FRIENDS)
        assertTrue(Creation.atTopics(Creation.next(friends)), "an optional topic returns to the choice")
        repeat(Creation.GUIDED.size) { s = Creation.back(s)!! }
        assertEquals(Entry.Topic.BASICS, Creation.topic(s))
        assertNull(Creation.back(s), "Back from the first topic leaves creation")
    }

    @Test fun startingWithoutANameReturnsToTheCaller() {
        val looks = Creation.next(Creation.next(Creation.start()))
        val friends = Creation.openTopic(Creation.openTopics(looks), Entry.Topic.FRIENDS)
        val name = Creation.askForName(friends)
        assertEquals(Entry.Topic.BASICS, Creation.topic(name))
        assertEquals(name, Creation.askForName(name), "asking again stays on the name")
        assertEquals(friends, Creation.back(name))
        assertEquals(friends, Creation.next(name))
        assertTrue(Creation.atTopics(Creation.back(friends)!!))
        assertEquals(looks, Creation.back(Creation.back(friends)!!))
        assertEquals(Creation.start(), Creation.askForName(Creation.start()))
    }

    @Test fun aNameAloneReachesChatOnceWithNoCall() {
        val store = InMemoryStore()
        val client = FakeClient { _, _ -> "" }
        val e = engine(store, client)
        val card = blank.copy(name = "Mina")
        FirstRun.write(store, Creation.start(card))
        var saves = 0
        val save = { c: CharacterCard -> saves++; e.saveCharacter(c) }
        assertTrue(FirstRun.finish(store, save, card))
        assertTrue(FirstRun.finish(store, save, card))
        assertEquals(1, saves, "Start chatting twice makes one companion")
        assertEquals("Mina", e.character().name)
        assertEquals("", e.character().relationshipKind)
        assertTrue(client.calls.isEmpty())
        assertTrue(store.recentMessages(10).isEmpty())
    }
}
