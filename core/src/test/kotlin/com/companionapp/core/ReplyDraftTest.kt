package com.companionapp.core

import kotlin.test.*

class ReplyDraftTest {
    private val store = InMemoryStore()
    private val id = store.addMessage(Message(role = Role.COMPANION, text = "Hello", createdAt = 10))

    @Test fun survivesReopenAndDismissalKeepsText() {
        store.put(ComposerState.KEY_DRAFT, "Unsent")
        val owner = ReplyDraft.save(store, 1, null, id)
        assertEquals(id, ReplyDraft.restore(store, 1, 10))
        ReplyDraft.save(store, 1, owner, null)
        assertNull(ReplyDraft.restore(store, 1, 10))
        assertEquals("Unsent", store.get(ComposerState.KEY_DRAFT))
    }

    @Test fun failedDismissalRetainsThePriorSelectionForRetry() {
        val owner = ReplyDraft.save(store, 1, null, id)
        val full = object : Store by store {
            override fun put(key: String, value: String?) {
                if (key == ReplyDraft.KEY) error("full disk")
                store.put(key, value)
            }
        }
        assertFailsWith<IllegalStateException> { ReplyDraft.save(full, 1, owner, null) }
        assertEquals(id, ReplyDraft.restore(store, 1, 10))
        ReplyDraft.save(store, 1, owner, null)
        assertNull(ReplyDraft.restore(store, 1, 10))
    }

    @Test fun cannotCrossRestoreOrSwitch() {
        val owner = ReplyDraft.save(store, 1, null, id)
        assertNull(ReplyDraft.restore(store, 2, 10))
        Readiness.bumpStoreGeneration(store)
        assertNull(ReplyDraft.restore(store, 1, 10))
        ReplyDraft.save(store, 1, owner, id)
        LinkState.replaceForNewPerson(store)
        assertNull(store.get(ReplyDraft.KEY))
        assertFailsWith<IllegalStateException> { ReplyDraft.save(store, 1, owner, id) }
        assertNull(ReplyDraft.restore(store, 1, 10))
    }

    @Test fun unavailableMessagesAreNeverQuoted() {
        val owner = ReplyDraft.save(store, 1, null, id)
        assertNull(ReplyDraft.restore(store, 1, 9))
        store.deleteMessage(id, 11)
        assertNull(ReplyDraft.restore(store, 1, 12))
        ReplyDraft.save(store, 1, owner, 9999)
        assertNull(ReplyDraft.restore(store, 1, 12))
    }
}
