package com.companionapp.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** B04.2: resume where creation stopped, and activate once. Fictional fixtures, no network. */
class B04StartTest {
    private fun draft(state: FirstRun.State): InMemoryStore = InMemoryStore().also { FirstRun.write(it, state) }

    private fun card(name: String = "", bio: String = "") =
        FirstRun.State().card.copy(name = name, biography = bio)

    @Test fun creationSharesFieldRoutesExceptForCity() {
        for (spec in EditorFields.all) {
            val topic = requireNotNull(EditorFields.topicFor(spec.id))
            assertEquals(if (spec.id == "city") Entry.Topic.BASICS else topic,
                EditorFields.creationTopicFor(spec.id), spec.id)
        }
        assertEquals(Entry.Topic.HOME, EditorFields.topicFor("city"))
        for (field in listOf("relationship", "meeting"))
            assertEquals(Entry.Topic.RELATIONSHIP, EditorFields.creationTopicFor(field))
        assertNull(EditorFields.creationTopicFor("unknown"))
    }

    @Test fun genderAloneResumesAndOlderDraftsLeaveItBlank() {
        val state = FirstRun.State(card = card().copy(gender = "Nonbinary"))
        val store = draft(state)
        assertTrue(FirstRun.hasContent(state))
        assertEquals(state, FirstRun.readDraft(store).state)
        assertTrue(FirstRun.readDraft(store).real)
        store.put(FirstRun.KEY, """{"step":2,"card":{"name":"Mina"}}""")
        val legacy = FirstRun.readDraft(store)
        assertTrue(legacy.real)
        assertEquals("Mina", legacy.state.card.name)
        assertEquals("", legacy.state.card.gender)
    }

    @Test fun anUnnamedBioResumesOnCharacter() {
        val store = draft(FirstRun.State(FirstRun.STEP_BASICS, card(bio = "Grew up by the sea."),
            screen = FirstRun.SCREEN_CHARACTER))
        val reading = FirstRun.readDraft(store)
        assertTrue(reading.real)
        assertTrue(FirstRun.hasContent(reading.state))
        assertEquals(FirstRun.Place(FirstRun.SCREEN_CHARACTER, null, ""),
            FirstRun.place(reading.state))
        assertEquals("Grew up by the sea.", reading.state.card.biography)
    }

    @Test fun focusSurvivesReopenAndCanChangeOrClearWithoutChangingTheCard() {
        val state = FirstRun.State(FirstRun.STEP_BASICS, card(bio = "Near the sea"),
            screen = FirstRun.SCREEN_CHARACTER, field = EditorFields.BIO.id)
        val store = draft(state)
        assertEquals(state, FirstRun.readDraft(store).state)
        FirstRun.write(store, FirstRun.read(store).copy(field = EditorFields.NAME.id))
        assertEquals(state.copy(field = EditorFields.NAME.id), FirstRun.readDraft(store).state)
        FirstRun.write(store, FirstRun.read(store).copy(field = ""))
        assertEquals(state.copy(field = ""), FirstRun.readDraft(store).state)
        assertFalse(FirstRun.hasContent(FirstRun.State(field = EditorFields.NAME.id)))
    }

    @Test fun draftWithoutFieldStillRestoresItsOriginalContents() {
        val store = InMemoryStore()
        store.put(FirstRun.KEY, """{"step":2,"card":{"name":"Mina"},"screen":"character"}""")
        val reading = FirstRun.readDraft(store)
        assertFalse(reading.corrupt)
        assertTrue(reading.real)
        assertEquals("", reading.state.field)
        assertEquals("Mina", reading.state.card.name)
        assertEquals(FirstRun.SCREEN_CHARACTER, FirstRun.place(reading.state).screen)
    }

    @Test fun topicsThatShareALegacyStepResumeAsThemselves() {
        val state = FirstRun.State(FirstRun.STEP_PERSONALITY, card(name = "Mina"),
            screen = FirstRun.SCREEN_TOPIC, topic = Entry.Topic.INTERESTS.name)
        val reading = FirstRun.readDraft(draft(state))
        assertEquals(Entry.Topic.INTERESTS, FirstRun.place(reading.state).topic)
        val destination = Entry.decide(false, false, false, reading, hasKey = false)
        assertEquals(Entry.Topic.INTERESTS, (destination as Entry.Destination.Draft).topic)
    }

    @Test fun backFromAGuidedTopicStillReturnsToCharacterAfterRestart() {
        val state = FirstRun.State(FirstRun.STEP_BASICS, card(name = "Mina"), screen = FirstRun.SCREEN_TOPIC,
            topic = Entry.Topic.RELATIONSHIP.name, returnTo = FirstRun.SCREEN_CHARACTER)
        val place = FirstRun.place(FirstRun.readDraft(draft(state)).state)
        assertEquals(Entry.Topic.RELATIONSHIP, place.topic)
        assertEquals(FirstRun.SCREEN_CHARACTER, place.returnTo)
    }

    @Test fun aTopicThatAskedForTheNameIsRememberedOnCharacter() {
        val state = FirstRun.State(FirstRun.STEP_STORY, card(bio = "A story"), screen = FirstRun.SCREEN_CHARACTER,
            topic = Entry.Topic.FRIENDS.name, returnTo = FirstRun.SCREEN_TOPICS)
        val place = FirstRun.place(FirstRun.readDraft(draft(state)).state)
        assertEquals(FirstRun.SCREEN_CHARACTER, place.screen)
        assertEquals(Entry.Topic.FRIENDS, place.topic)
        assertEquals(FirstRun.SCREEN_TOPICS, place.returnTo)
    }

    @Test fun draftsFromBeforeScreensWereSavedStillOpen() {
        val store = InMemoryStore()
        store.put(FirstRun.KEY, """{"step":2,"card":{"name":"Mina"}}""")
        assertEquals(FirstRun.SCREEN_CHARACTER, FirstRun.place(FirstRun.readDraft(store).state).screen)
        store.put(FirstRun.KEY, """{"step":3,"card":{"name":"Mina"}}""")
        val looks = FirstRun.place(FirstRun.readDraft(store).state)
        assertEquals(FirstRun.SCREEN_TOPIC to Entry.Topic.LOOKS, looks.screen to looks.topic)
    }

    @Test fun visitingAScreenWritesNothingWorthResuming() {
        assertFalse(FirstRun.hasContent(FirstRun.State(FirstRun.STEP_BASICS, screen = FirstRun.SCREEN_CHARACTER)))
    }

    @Test fun aDoubleTapPublishesOnce() {
        val store = draft(FirstRun.State(FirstRun.STEP_BASICS, card(name = "Mina")))
        var saves = 0
        val save = { c: CharacterCard ->
            saves++
            store.put(CompanionEngine.KEY_CHARACTER, c.name)
            true
        }
        assertTrue(FirstRun.finish(store, save, card(name = "Mina")))
        assertTrue(FirstRun.finish(store, save, card(name = "Mina")))
        assertEquals(1, saves)
        assertNull(store.get(FirstRun.KEY))
        assertTrue(store.recentMessages(5).isEmpty(), "no greeting")
    }

    @Test fun theGuidedPathEndsAtTheTopicList() {
        val seen = generateSequence(Entry.Topic.RELATIONSHIP) { EditorFields.guidedNext(it) }.toList()
        assertEquals(listOf(Entry.Topic.RELATIONSHIP, Entry.Topic.LOOKS, Entry.Topic.LIFE_SO_FAR,
            Entry.Topic.HOME, Entry.Topic.PERSONALITY), seen)
    }

    @Test fun guidedBackRetracesOneTopicAtATime() {
        assertNull(EditorFields.guidedPrevious(Entry.Topic.RELATIONSHIP))
        assertEquals(Entry.Topic.RELATIONSHIP, EditorFields.guidedPrevious(Entry.Topic.LOOKS))
        assertEquals(Entry.Topic.HOME, EditorFields.guidedPrevious(Entry.Topic.PERSONALITY))
    }

    @Test fun theBioCountNeverTrims() {
        assertNull(EditorFields.bioNote("   "))
        assertEquals("3 of 2,000 words", EditorFields.bioNote(" grew up\n by "))
        val long = List(2003) { "word" }.joinToString(" ")
        assertTrue(EditorFields.bioNote(long)!!.contains("Cut 3 "))
        assertEquals(2003, EditorFields.words(long))
    }

    @Test fun everySharedFieldIsOneTheCardCanReadAndWrite() {
        assertEquals(EditorFields.all.size, EditorFields.all.map { it.id }.toSet().size)
        EditorFields.all.forEach { spec ->
            val written = SuggestFields.apply(CharacterCard(), spec.id, "fictional")
            assertEquals("fictional", SuggestFields.value(written, spec.id), spec.id)
        }
    }
}
