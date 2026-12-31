package com.companionapp.core

import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** An unsent message keeps its text, photo, quote and place through anything but a send that worked. */
class ChatDraftTest {
    private val backing = InMemoryStore()
    private var failAt: String? = null
    private val store = object : Store by backing {
        override fun addMessage(m: Message): Long =
            if (failAt == "message") throw IllegalStateException("disk full") else backing.addMessage(m)
        override fun put(key: String, value: String?) {
            if (failAt == "draft" && key == ComposerState.KEY_DRAFT) throw IllegalStateException("disk full")
            backing.put(key, value)
        }
    }
    private val clock = FixedClock(1_800_000_000_000L)
    private val b = repoBehaviour()
    private val settings = UserSettings()
    private val e = CompanionEngine(store, Router(FakeClient { _, _ -> error("no call") }, store, { b }, { settings }, clock),
        { b }, { settings }, clock).also { it.saveCharacter(CharacterCard(name = "Mina", userName = "Alex")) }

    private fun theirs(text: String, at: Long = clock.now()): Message =
        Message(role = Role.COMPANION, text = text, createdAt = at, deliverAt = at).let { it.copy(id = backing.addMessage(it)) }

    private fun reopened() = ComposerState(ChatDraft.read(store))
    private fun send(c: ComposerState, photo: Boolean = true) = e.sendDraft(c) { photo }

    private fun full(quoted: Message) = ComposerState().also {
        it.type("about this ")
        it.attachPhoto("a.jpg")
        it.quote(quoted)
        it.readingAt(quoted.id, 42)
        ChatDraft.write(store, it.draft())
    }

    @Test fun aRestartBringsBackEverythingTogether() {
        val m = theirs("nine works")
        val saved = full(m).draft()
        assertEquals(ChatDraft("about this ", "a.jpg", m.id, null, m.id, 42), saved)
        assertEquals(saved, reopened().draft())
    }

    @Test fun aDraftSavedBeforeTheRestExistedStillLoads() {
        store.put(ComposerState.KEY_DRAFT, "half typed")
        assertEquals(ChatDraft("half typed"), ChatDraft.read(store))
        store.put(ChatDraft.KEY_REST, "not json")
        assertEquals("half typed", ChatDraft.read(store).text)
    }

    @Test fun anotherPersonNeverGetsTheDraft() {
        LinkState.ensurePerson(store)
        full(theirs("hi"))
        LinkState.replaceForNewPerson(store)
        assertTrue(ChatDraft.read(store).isEmpty)
        assertNull(store.get(ChatDraft.KEY_REST))
    }

    @Test fun sendingUsesUpTheWholeDraftAndKeepsThePlace() {
        val m = theirs("nine works")
        val c = full(m)
        assertIs<DraftSend.Sent>(send(c))
        val sent = backing.recentMessages(1).single()
        assertEquals("about this", sent.text)
        assertEquals("a.jpg", e.imagePath(sent.id))
        assertEquals(m.id, e.reactions.replyTo(sent.id), "a photo keeps its quote")
        assertEquals(ChatDraft(anchorId = m.id, anchorOffset = 42), ChatDraft.read(store))
        assertEquals(DraftSend.Nothing, send(c), "a second tap sends nothing")
    }

    @Test fun aFailedInsertKeepsEverything() {
        val m = theirs("nine works")
        for (step in listOf("message", "draft")) {
            val c = full(m)
            failAt = step
            assertIs<DraftSend.NotSaved>(send(c))
            failAt = null
            assertEquals(1, backing.recentMessages(10).size, step)
            assertNull(e.dueAt(), step)
            assertEquals("about this ", ChatDraft.read(store).text, step)
            assertEquals(ChatDraft("about this", "a.jpg", m.id, null, m.id, 42), c.draft(), step)
        }
        assertIs<DraftSend.Sent>(send(reopened()))
    }

    @Test fun newerTypingIsNeitherSentNorCleared() {
        val c = ComposerState()
        c.type("first")
        val ticket = assertNotNull(c.consume())
        c.type("second")
        c.putBack(ticket)
        assertEquals("first\nsecond", c.text)
        assertNotNull(c.consume(), "and it can be sent again")
    }

    @Test fun anEditedOriginalIsMarkedAndItsPreviewIsFresh() = runTest {
        val m = theirs("nine works")
        full(m)
        assertEquals(false, assertIs<DraftQuote.Here>(e.draftQuote(m.id, null)).edited)
        clock.time += 1000
        assertTrue(e.editMessage(m.id, "ten works"))
        val d = ChatDraft.read(store)
        val quote = assertIs<DraftQuote.Here>(e.draftQuote(d.quotedId, d.quotedRevision))
        assertTrue(quote.edited)
        assertEquals("ten works", quote.message.text)
        assertIs<DraftSend.Sent>(send(reopened()))
    }

    @Test fun aDeletedOriginalKeepsTheDraftUntilTheyChoose() = runTest {
        val m = theirs("nine works")
        full(m)
        e.holdDelete(m.id)
        assertEquals(DraftSend.QuoteGone, send(reopened()))
        e.undoDelete(m.id)
        assertIs<DraftQuote.Here>(e.draftQuote(m.id, null))
        assertTrue(e.deleteMessage(m.id))
        val c = reopened()
        assertEquals(DraftSend.QuoteGone, send(c))
        assertEquals("about this ", c.text)
        c.quote(null)
        assertIs<DraftSend.Sent>(send(c))
        assertNull(e.reactions.replyTo(backing.recentMessages(1).single().id))
    }

    @Test fun aMissingPhotoIsNeverSentOrDropped() {
        val c = full(theirs("hi"))
        assertEquals(DraftSend.PhotoMissing, send(c, photo = false))
        assertEquals("a.jpg", ChatDraft.read(store).photoPath)
        c.attachPhoto(null)
        assertIs<DraftSend.Sent>(send(c, photo = false))
    }

    @Test fun aMissingPhotoCanBeReplacedAfterRestartWithoutLosingTheQuote() {
        val m = theirs("nine works")
        val originalCount = backing.recentMessages(Int.MAX_VALUE).size
        val saved = full(m).draft()

        // Leave the chat and come back through the combined-draft resume path.
        val blocked = ComposerState(ChatDraft.resume(store, 1L, clock.now()))
        assertEquals(DraftSend.PhotoMissing, send(blocked, photo = false))
        assertEquals(originalCount, backing.recentMessages(Int.MAX_VALUE).size, "a missing photo sends nothing")
        assertEquals(saved, ChatDraft.read(store))

        val c = reopened()
        c.attachPhoto("b.jpg")
        ChatDraft.write(store, c.draft())
        val ready = ComposerState(ChatDraft.resume(store, 1L, clock.now()))
        assertIs<DraftSend.Sent>(send(ready))
        assertEquals(originalCount + 1, backing.recentMessages(Int.MAX_VALUE).size, "sent exactly once")
        val sent = backing.recentMessages(1).single()
        assertEquals("about this", sent.text)
        assertEquals("b.jpg", e.imagePath(sent.id))
        assertEquals(m.id, e.reactions.replyTo(sent.id))
        assertTrue(ChatDraft.read(store).isEmpty)
        assertEquals(DraftSend.Nothing, send(ready), "a second tap sends nothing")
    }

    @Test fun aQuotedOriginalIsFoundThoughItIsNotLoaded() {
        val old = theirs("the very first", clock.now() - 1_000_000)
        repeat(50) { theirs("m$it", clock.now() - 1000 + it) }
        val loaded = assertNotNull(ChatHistory.loadedToShow(store, old.id, 20))
        assertTrue(store.recentMessages(loaded).any { it.id == old.id })
        assertEquals(20, ChatHistory.loadedToShow(store, backing.recentMessages(1).single().id, 20), "no more than needed")
        assertNull(ChatHistory.loadedToShow(store, 9999, 20))
        assertEquals("the very first", ChatHistory.quoteText(store, old.id))
        store.deleteMessage(old.id, clock.now())
        assertNull(ChatHistory.loadedToShow(store, old.id, 20))
        assertEquals("Message deleted", ChatHistory.quoteText(store, old.id))
        assertEquals("Original unavailable", ChatHistory.quoteText(store, 9999))
    }

    @Test fun aDraftOpensWhereItWasLeftAndOtherwiseTheFirstUnread() {
        assertEquals(5L, ChatDraft(text = "hm", anchorId = 5).openAt(firstUnread = 9))
        assertEquals(9L, ChatDraft(anchorId = 5).openAt(firstUnread = 9))
        assertEquals(5L, ChatDraft(anchorId = 5).openAt(firstUnread = null))
        assertEquals(9L, ChatDraft(text = "hm").openAt(firstUnread = 9))
        assertNull(ChatDraft(text = "hm").openAt(null))
    }

    @Test fun distantQuoteOver500MessagesReachesTranscriptAndRespectsForgottenExclusion() {
        val old = theirs("Take the 8:10 train from platform four", clock.now() - 2_000_000)
        repeat(500) { theirs("filler $it", clock.now() - 1_000_000 + it) }
        val latest = theirs("Remind me which train?", clock.now())
        e.reactions.setReplyTo(latest.id, old.id)
        val recentWindow = backing.recentMessages(20)
        val transcript = e.transcript(e.character(), recentWindow)
        assertTrue(transcript.contains("8:10 train"), "distant quote must survive in model transcript: $transcript")
        // Forgetting the time omits the quoted original from outbound transcript evidence.
        store.put("memory.exclusion.7", """{"id":7,"kind":"TIME","about":"train","subject":["train"],"values":["490"],"at":${clock.now()}}""")
        val filtered = e.transcript(e.character(), recentWindow)
        assertFalse(filtered.contains("8:10 train"), "forgotten detail in distant quote must be omitted: $filtered")
    }
}
