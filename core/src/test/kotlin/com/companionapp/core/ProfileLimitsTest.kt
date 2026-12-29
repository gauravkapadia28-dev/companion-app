package com.companionapp.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ProfileLimitsTest {
    private fun words(n: Int) = List(n) { "word" }.joinToString(" ")

    @Test fun wordsAreCountedAcrossLinesAndStrayMarks() {
        assertEquals(0, ProfileLimits.count("  \n "))
        assertEquals(5, ProfileLimits.count("We're flatmates —\n and\tstill  friends."))
    }

    @Test fun bioDisplayAndSaveAgreeAfterPastingAndReplacingText() {
        val fits = words(1998) + " —\n near\u00a0home …"
        val card = CharacterCard(name = "Mina", biography = fits)
        assertEquals("2000 of 2,000 words", EditorFields.bioNote(fits))
        assertNull(ProfileLimits.over(card))
        val longer = card.copy(biography = fits.replace("home", "the station"))
        assertTrue(assertNotNull(EditorFields.bioNote(longer.biography)).contains("Cut 1 "))
        assertEquals(1, assertNotNull(ProfileLimits.over(longer, card)).excess)
        assertNull(ProfileLimits.over(card, longer))
    }

    @Test fun theCountSaysHowManyWordsToCut() {
        assertEquals("0 of 50 words", ProfileLimits.line("relationship", ""))
        assertEquals("50 of 50 words", ProfileLimits.line("relationship", words(50)))
        assertEquals("51 of 50 words. Cut 1 word to save.", ProfileLimits.line("relationship", words(51)))
        assertEquals("112 of 100 words. Cut 12 words to save.", ProfileLimits.line("meeting", words(112)))
        assertNull(ProfileLimits.line("home", words(9_000)))
    }

    @Test fun startingToChatIsRefusedOverTheLimitAndKeepsEveryWord() {
        for (card in listOf(CharacterCard(name = "Mina", biography = words(2_001)),
            CharacterCard(name = "Mina", relationship = words(51)), CharacterCard(name = "Mina", meeting = words(101)))) {
            val store = InMemoryStore()
            FirstRun.write(store, Creation.start(card))
            var saves = 0
            assertFalse(FirstRun.finish(store, { saves++; true }, card))
            assertEquals(0, saves)
            assertEquals(card, FirstRun.read(store).card)
        }
        val fits = CharacterCard(name = "Mina", biography = words(2_000))
        assertTrue(FirstRun.finish(InMemoryStore(), { it == fits }, fits))
    }

    @Test fun onlyAChangedAnswerBlocksAProfileSave() {
        val saved = CharacterCard(name = "Mina", biography = words(2_500))
        assertNull(ProfileLimits.over(saved.copy(city = "Pune"), saved))
        val longer = assertNotNull(ProfileLimits.over(saved.copy(biography = words(2_501)), saved))
        assertEquals(501, longer.excess)
        assertEquals(listOf(Entry.Topic.LIFE_SO_FAR, Entry.Topic.BASICS), longer.topics)
        assertNull(ProfileLimits.over(saved.copy(biography = words(10)), saved))
    }

    @Test fun theOpenTopicComesBackAfterARestart() {
        val store = InMemoryStore()
        val saved = CharacterCard(name = "Mina")
        fun open() = ProfileEditSession(store, "p", saved, { 1L }, { 0 })
        val first = open()
        first.openTopic("LOOKS")
        first.leave()
        assertEquals("", open().also { it.leave() }.draft.topicId, "looking at a topic leaves nothing to resume")

        val second = open()
        second.openTopic("RELATIONSHIP")
        second.edit(saved.copy(relationship = "We're flatmates"))
        second.openTopic("HOME")
        val request = assertNotNull(second.beginSave())
        second.openTopic("FAMILY")
        assertTrue(second.finish(request), "moving between topics isn't an edit")
        second.leave()
        val third = open()
        assertEquals("FAMILY", third.draft.topicId)
        assertEquals("We're flatmates", third.draft.card.relationship)
        third.leave()
    }

    @Test fun aPrivateDraftFromBeforeTopicsStillOpens() {
        val old = """{"personKey":"p","visitId":"v","revision":2,"card":"{}","base":"{}"}"""
        assertEquals("", lenientJson.decodeFromString(WhoDraft.serializer(), old).topicId)
    }
}
