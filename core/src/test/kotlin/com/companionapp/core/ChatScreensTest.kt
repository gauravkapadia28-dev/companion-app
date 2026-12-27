package com.companionapp.core

import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ChatScreensTest {
    private val store = InMemoryStore()
    private val clock = FixedClock(FixedClock(0).at(LocalDate.of(2026, 12, 12), LocalTime.of(20, 0)))
    private val b = repoBehaviour()
    private val engine = CompanionEngine(store, Router(FakeClient { _, _ -> "{}" }, store, { b }, { UserSettings() }, clock), { b }, { UserSettings() }, clock, Random(3))
        .also { it.saveCharacter(CharacterCard(name = "Mina", userName = "Alex", city = "Pune")) }

    private fun memory(text: String) = store.addMemory(Memory(text = text, about = "commute", createdAt = clock.now()))

    @Test fun aRequestToForgetTypedInChatFindsTheMemory() {
        val train = memory("They take the 8:10 train to work")
        memory("Their sister is called Meera")
        val asked = ForgetRequest.find("Forget what time my train leaves", store.memories())!!
        assertEquals(listOf(train), asked.memories.map { it.id })
        assertEquals(DetailKind.TIME, asked.kind)
        assertNotNull(ForgetRequest.find("Can you please forget about my train?", store.memories()))
    }

    @Test fun ordinaryUseOfTheWordIsNotARequest() {
        memory("They take the 8:10 train to work")
        for (text in listOf("Don't forget my train", "I forgot my train pass", "forget it", "Never forget that train ride",
            "I can't forget the train journey", "Forget the pizza"))
            assertNull(ForgetRequest.find(text, store.memories()), text)
    }

    @Test fun aDraftWithAForgottenDetailIsHeldUntilLearningIsAllowed() {
        val id = memory("They take the 8:10 train to work")
        val detail = engine.memory.details.detailsOf(store.memory(id)!!).single { it.kind == DetailKind.TIME }
        val exclusion = engine.memory.details.forget(id, detail)!!
        assertTrue(ForgottenDraft.states(store, "my train is at 8:10"))
        assertFalse(ForgottenDraft.states(store, "my piano lesson is at 8:10"))
        engine.memory.details.letLearnAgain(exclusion)
        assertFalse(ForgottenDraft.states(store, "I still take the 8:10 train"))
    }

    @Test fun aQuoteWithAnExcludedWordShowsViewOriginal() {
        val card = CharacterCard(neverWords = "sweetheart")
        assertEquals("View original", QuoteText.preview(card, "Good luck, sweetheart!"))
        assertEquals("Good luck!", QuoteText.preview(card, "Good luck!"))
    }

    @Test fun preferencesSayWhenTheyEnd() {
        val delhi = ZoneId.of("Asia/Kolkata")
        val until = ZonedDateTime.of(2026, 12, 13, 0, 0, 0, 0, delhi).toInstant().toEpochMilli()
        val p = VoicePreference("p1", "Less joking", until, delhi.id)
        assertEquals("Until midnight in Kolkata", PreferenceText.ends(p))
        assertEquals("From now on", PreferenceText.ends(VoicePreference("note:x", "x")))
        assertEquals("Until midnight in Kolkata", PreferenceText.label(NoteScope.TODAY, delhi))
        assertEquals("This reply only", PreferenceText.label(NoteScope.THIS_REPLY, delhi))
    }

    @Test fun theRetryPreviewSaysWhatHappensToEachReminder() {
        fun line(state: String, stops: Boolean) = RetryText.reminder(
            RetryReminder(Reminder("r", about = "practise", state = state), stops), "9 pm")
        assertTrue("will be cancelled" in line(Reminder.SET, true))
        assertTrue("stays as it is" in line(Reminder.SET, false))
        assertTrue("won't bring it back" in line(Reminder.CANCELLED, false))
        assertTrue("Already sent" in line(Reminder.SENT, false))
    }

    @Test fun newMessagesBelowAKeptPlaceAreCounted() {
        fun m(id: Long) = Message(id = id, role = Role.COMPANION, text = "x", createdAt = 0)
        assertEquals(2 to 4L, ChatText.newBelow(listOf(m(1), m(2), m(3), m(4), m(5)), 4L))
        assertEquals(0 to null, ChatText.newBelow(listOf(m(1)), null))
        assertEquals("New message ↓", ChatText.newMessages(1))
        assertEquals("3 new messages ↓", ChatText.newMessages(3))
    }

    @Test fun aTagOfferChangesNothingUntilItIsAccepted() {
        val tag = engine.behaviour().tags.tags.first { "textsFirst" in it.sets }
        val value = tag.sets.getValue("textsFirst").content
        val card = engine.character().copy(tags = tag.label, textsFirst = if (value == "often") "rarely" else "often")
        val offer = engine.tagOffers(card, emptySet()).single()
        assertEquals(tag.label, offer.tag)
        assertTrue(offer.lines.any { "Texts first" in it })
        assertEquals(card, FirstRun.planTags(engine, card, card, TagOffers.accepted(card, emptySet(), engine.tagVocab), emptyList()).card)
        val accepted = TagOffers.accepted(card, setOf(tag.label), engine.tagVocab)
        assertEquals(value, engine.planTagPick(card, card, accepted, emptyList()).card.textsFirst)
        assertTrue(engine.tagOffers(card, setOf(tag.label)).isEmpty())
    }

    @Test fun typingNeverCallMeCoalescesLikeAnyOtherField() {
        val a = CharacterCard(name = "Mina")
        assertTrue(CreationText.textOnly(a, a.copy(neverCallMe = "sweetheart")))
        assertTrue(CreationText.textOnly(a, a.copy(neverWords = "babe")))
        assertFalse(CreationText.textOnly(a, a.copy(neverCallMe = "x", neverWords = "y")))
        assertFalse(CreationText.textOnly(a, a.copy(replyPace = "slow")))
    }

    @Test fun anUnfinishedMemoryEditAndRetryNoteAreKept() {
        MemoryEditDraft.write(store, 7, MemoryEditDraft("half typed", 4, pinned = true, neverForget = false, base = "was"))
        assertEquals("half typed", MemoryEditDraft.read(store, 7, "was")?.text)
        assertNull(MemoryEditDraft.read(store, 7, "changed since"))
        MemoryEditDraft.write(store, 7, null)
        assertNull(MemoryEditDraft.read(store, 7, "was"))
        engine.keepRetryNote(3, "shorter", false)
        assertEquals("shorter", engine.retryDraft(3)?.note)
        assertFalse(engine.retryDraft(3)!!.teachVoice)
    }
}
