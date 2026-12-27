package com.companionapp.core

import kotlin.test.*

class IntegrationDraftTest {
    private val mina = CharacterCard(name = "Mina", relationship = "")

    @Test fun bothTopicFormatsAndLegacyStepsResumeWithoutChangingTheCard() {
        val store = InMemoryStore()
        for ((path, topic) in listOf(
            "" to Entry.Topic.PERSONALITY,
            """"topicId":"VALUES","trail":["TOPICS"],""" to Entry.Topic.VALUES,
            """"screen":"topic","topic":"INTERESTS","field":"interests",""" to Entry.Topic.INTERESTS,
        )) {
            val raw = """{${path}"step":4,"card":{"name":"Mina","relationship":""}}"""
            store.put(FirstRun.KEY, raw)
            repeat(2) {
                val state = FirstRun.readDraft(store).state
                assertEquals(topic, FirstRun.place(state).topic)
                assertEquals(topic, Creation.topic(state))
                assertEquals(mina, state.card)
                assertEquals(raw, store.get(FirstRun.KEY))
            }
        }
    }

    @Test fun unfinishedDetailSurvivesCreationWithoutPublishingIt() {
        val store = InMemoryStore()
        val edit = DetailEdit("interests", text = "a".repeat(241), tags = "coast", tagFocus = true)
        val state = FirstRun.State(screen = "topic", topic = "INTERESTS", detail = edit)
        FirstRun.write(store, state)
        val read = FirstRun.readDraft(store)
        assertTrue(read.real)
        assertTrue(FirstRun.hasContent(read.state))
        assertEquals(edit, read.state.detail)
        assertFalse(edit.valid)
        assertTrue(edit.copy(text = "a".repeat(240)).valid)
        assertFalse(edit.copy(text = "a", tags = "b".repeat(121)).valid)
        assertTrue(read.state.card.additionalDetails.isEmpty())
    }

    @Test fun privateDetailReopensWithItsOwnerAndDiscardRetiresIt() {
        val store = InMemoryStore()
        fun session(owner: String) = ProfileEditSession(store, owner, mina, { 1L }, { 0 })
        val edit = DetailEdit("interests", "old", "Sea glass", "coast", true)
        val first = session("first")
        first.openTopic("INTERESTS")
        first.editDetail(edit)
        first.leave()
        val second = session("second")
        assertNull(second.draft.detail)
        second.leave()
        val again = session("first")
        assertEquals(edit, again.draft.detail)
        assertEquals("INTERESTS", again.draft.topicId)
        assertTrue(again.retire(mina))
        first.editDetail(edit)
        again.leave()
        assertNull(WhoDraftStore.read(store, "first"))
        assertFalse(store.get(WhoDraftStore.key("first")).orEmpty().contains("Sea glass"))
    }

    @Test fun combinedChatDraftImportsLegacyPointersOnceAndHonoursOwner() {
        val store = InMemoryStore()
        val id = store.addMessage(Message(role = Role.COMPANION, text = "hi", createdAt = 1, deliverAt = 1))
        store.put(ComposerState.KEY_DRAFT, "unsent")
        ReplyDraft.save(store, 3, null, id)
        PhotoDraft.save(store, 3, "test.jpg")
        repeat(2) { assertEquals(ChatDraft("unsent", "test.jpg", id), ChatDraft.resume(store, 3, 2)) }
        assertNull(store.get(ReplyDraft.KEY))
        assertNull(store.get(PhotoDraft.KEY))
        LinkState.replaceForNewPerson(store)
        assertTrue(ChatDraft.resume(store, 3, 2).isEmpty)
        PhotoDraft.save(store, 3, "old.jpg")
        assertNull(ChatDraft.resume(store, 4, 2).photoPath)
    }
}
