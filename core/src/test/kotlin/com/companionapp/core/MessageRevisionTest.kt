package com.companionapp.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class MessageRevisionTest {
    @Test
    fun editsKeepFirstTextAndSoftDeletesStayOutOfHistory() {
        for (role in listOf(Role.USER, Role.COMPANION)) {
            val store = InMemoryStore()
            val id = store.addMessage(Message(role = role, text = "first", createdAt = 100L))

            assertEquals("first", store.editMessage(id, "second", 110L)?.text)
            assertEquals("second", store.editMessage(id, "third", 120L)?.text)
            val edited = assertNotNull(store.message(id))
            assertEquals("first", edited.originalText)
            assertEquals(120L, edited.editedAt)
            assertEquals(listOf(edited), store.recentMessages(1))
            assertEquals(listOf(edited), store.messagesAfter(0L))
            assertEquals(listOf(edited), store.messagesBetween(100L, 101L))

            assertEquals(edited, store.deleteMessage(id, 130L))
            val deleted = assertNotNull(store.message(id))
            assertEquals(130L, deleted.deletedAt)
            assertEquals(listOf(deleted), store.messagesByIds(listOf(id, id)))
            assertFalse(deleted.visibleAt(130L))
            assertTrue(store.recentMessages(1).isEmpty())
            assertTrue(store.messagesAfter(0L).isEmpty())
            assertTrue(store.messagesBetween(100L, 101L).isEmpty())
            assertNull(store.editMessage(id, "fourth", 140L))
            assertNull(store.deleteMessage(id, 140L))
        }
    }

    @Test
    fun crisisReactionsAndNoticesCannotBeEditedOrDeleted() {
        val store = InMemoryStore()
        for (role in Role.values()) {
            for (kind in listOf(Message.KIND_CRISIS, Message.KIND_REACTION, Message.KIND_NOTICE)) {
                val id = store.addMessage(Message(role = role, text = "unchanged", createdAt = 100L, kind = kind))
                assertNull(store.editMessage(id, "replacement", 110L))
                assertNull(store.deleteMessage(id, 110L))
                assertEquals("unchanged", store.message(id)?.text)
            }
        }
    }

    @Test
    fun replayUsesRevisedWindowAndRetainsSupportedMemoryWithoutTouchingUserMemory() {
        val store = InMemoryStore()
        val revisions = CaptureRevisions(store)
        val first = store.addMessage(Message(role = Role.USER, text = "Tuesday", createdAt = 100L))
        val second = store.addMessage(Message(role = Role.USER, text = "My train leaves from Leeds", createdAt = 101L))
        revisions.rememberWindow(first, second)
        store.put(MemoryKeeper.KEY_CAPTURED, second.toString())

        val fact = Memory(kind = Memory.KIND_FACT, text = "My train leaves from Leeds", importance = 3,
            strength = 8.0, createdAt = 102L, sourceIds = listOf(second), source = Memory.SOURCE_CHAT)
        val captured = store.addMemory(fact.copy(pinned = true))
        val userId = store.addMemory(fact.copy(text = "My own note", source = Memory.SOURCE_YOU, derivedFrom = listOf(captured)))
        val userMemory = store.memory(userId)

        val before = assertNotNull(store.editMessage(first, "Wednesday", 110L))
        revisions.invalidate(before, deleted = false)

        assertNull(store.memory(captured))
        assertEquals(userMemory, store.memory(userId))
        val replay = revisions.pending(110L)
        assertEquals(listOf("Wednesday", "My train leaves from Leeds"), replay.map { it.text })
        assertTrue(revisions.replacePending(fact.copy(createdAt = 110L), threshold = 0.6))
        revisions.complete(replay)

        assertEquals(setOf(captured, userId), store.memoriesIncludingPending().map { it.id }.toSet())
        assertTrue(assertNotNull(store.memory(captured)).pinned)
        assertEquals(userMemory, store.memory(userId))
        assertNull(revisions.dueAt(110L))
    }

    @Test
    fun invalidReplayEntriesAreClearedWithoutWaitingForAModelCall() {
        val store = InMemoryStore()
        val revisions = CaptureRevisions(store)
        val id = store.addMessage(Message(role = Role.USER, text = "first", createdAt = 100L))
        store.put(MemoryKeeper.KEY_CAPTURED, id.toString())
        val memoryId = store.addMemory(Memory(kind = Memory.KIND_FACT, text = "old fact", importance = 3,
            strength = 8.0, createdAt = 101L, sourceIds = listOf(id), source = Memory.SOURCE_CHAT))
        revisions.invalidate(assertNotNull(store.editMessage(id, "revised", 110L)), deleted = false)
        assertEquals(100L, revisions.dueAt(99L))
        assertTrue(revisions.pending(99L).isEmpty())

        store.updateMessage(assertNotNull(store.message(id)).copy(kind = Message.KIND_CRISIS))
        assertEquals(111L, revisions.dueAt(111L))
        assertTrue(revisions.pending(111L).isEmpty())
        revisions.discardInvalid()

        assertNull(revisions.dueAt(111L))
        assertTrue(store.memoriesIncludingPending().none { it.id == memoryId })
    }

    @Test
    fun deletingTheOnlySourceDropsTheAutomaticMemoryButNotTheUsersNote() {
        val store = InMemoryStore()
        val revisions = CaptureRevisions(store)
        val id = store.addMessage(Message(role = Role.USER, text = "my old plan", createdAt = 100L))
        store.put(MemoryKeeper.KEY_CAPTURED, id.toString())
        val fact = Memory(kind = Memory.KIND_FACT, text = "old plan", importance = 3,
            strength = 8.0, createdAt = 101L, sourceIds = listOf(id), source = Memory.SOURCE_CHAT)
        store.addMemory(fact)
        val noteId = store.addMemory(fact.copy(text = "personal note", source = Memory.SOURCE_YOU))

        revisions.invalidate(assertNotNull(store.deleteMessage(id, 110L)), deleted = true)

        assertEquals(listOf(noteId), store.memoriesIncludingPending().map { it.id })
        assertTrue(revisions.pending(110L).isEmpty())
    }

    @Test
    fun companionEditsOutweighMarksAndReturningToFirstWordingStillTeaches() {
        val store = InMemoryStore()
        val feedback = EditStyleFeedback(store)
        val id = store.addMessage(Message(role = Role.COMPANION, text = "Original phrasing.", createdAt = 100L))
        store.addMessage(Message(role = Role.COMPANION, text = "a marked reply", createdAt = 101L, mark = Message.MARK_NOT_LIKE))

        val original = assertNotNull(store.editMessage(id, "new wording", 110L))
        feedback.record(original, "new wording", EditStyle.NORMAL)
        assertEquals(EditStyle.NORMAL, UserSettings().editsTeachStyle)
        for (strength in listOf(EditStyle.LIGHT, EditStyle.NORMAL, EditStyle.STRONG)) {
            assertTrue(strength.markWeight > 1.0)
            val examples = feedback.examples(strength, 110L)
            assertTrue("weight ${strength.markWeight};" in examples)
            assertTrue("Avoid this style (weight 1)" in examples)
            assertTrue("new wording" in examples)
            assertFalse(original.text in examples)
        }
        assertEquals("", feedback.examples(EditStyle.OFF, 110L))

        val beforeRestore = assertNotNull(store.editMessage(id, original.text, 120L))
        feedback.record(beforeRestore, original.text, EditStyle.NORMAL)
        assertTrue(original.text in feedback.examples(EditStyle.NORMAL, 120L))
        assertFalse(beforeRestore.text in feedback.examples(EditStyle.NORMAL, 120L))

        feedback.record(assertNotNull(store.deleteMessage(id, 130L)), null, EditStyle.NORMAL)
        assertEquals("", feedback.examples(EditStyle.NORMAL, 130L))
    }
}
