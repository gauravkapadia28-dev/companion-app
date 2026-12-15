package com.companionapp.core

import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ProfileTest {
    private fun engine(client: OpenRouterClient = FakeClient { _, _ -> "ok" }): CompanionEngine {
        val store = InMemoryStore()
        val clock = FixedClock(0)
        val b = repoBehaviour()
        val settings = UserSettings()
        return CompanionEngine(store, Router(client, store, { b }, { settings }, clock), { b }, { settings }, clock)
    }

    @Test fun draftUsesTheEditedCardWithoutItsPreviousProfile() = runTest {
        val client = FakeClient { _, _ -> "I make a point of listening first." }
        val e = engine(client)
        val effect = "Keeps a torch beside the door."
        e.shaping.save(ShapingEvent(id = "power_cut", title = "A power cut", effectNow = effect, createdAt = 1, updatedAt = 1))
        val card = CharacterCard(name = "Riya", userName = "Arjun", personality = "Listens before speaking.",
            tags = "night owl", profileText = "This old draft should stay out of the prompt.", profileInReplies = true)

        assertEquals("I make a point of listening first.", e.profileDraft.draft(card, ProfileLength.ONE, ProfileVoice.FIRST))
        assertEquals("profile_draft", e.store.recentCosts(10).single().job)
        val messages = client.calls.single().second
        val system = messages.first().content
        assertTrue("Riya" in system && "Arjun" in system)
        val user = messages.last().content
        assertTrue("Personality: ${card.personality}" in user)
        assertTrue("\nTAGS: night owl\n" in user)
        assertTrue(effect in user)
        assertTrue("\nLENGTH: 1 paragraph(s), 90 to 140 words in all\n" in user)
        assertTrue("\nVOICE: first person, as Riya describing themselves\n" in user)
        assertFalse(card.profileText in user)
    }

    @Test fun cleanStripsWrappersAndLimitsParagraphs() {
        val raw = "  ```text\r\nProfile:\r\n“First paragraph.\r\n\r\n\r\nSecond paragraph.\r\n \r\nThird paragraph.”\r\n```  "
        assertEquals("First paragraph.", ProfileDraft.clean(raw, ProfileLength.SHORT))
        assertEquals("First paragraph.\n\nSecond paragraph.\n\nThird paragraph.", ProfileDraft.clean(raw, ProfileLength.THREE))
        assertEquals("Just prose.", ProfileDraft.clean("**Profile**\n\"Just prose.\"", ProfileLength.ONE))
    }

    @Test fun cleanPreservesQuotationsInTheProse() {
        val prose = "“Quiet” is how they describe her. At home she’s “the loud one.”"
        assertEquals(prose, ProfileDraft.clean(prose, ProfileLength.ONE))
        assertEquals("‘I listen first.’", ProfileDraft.clean("“‘I listen first.’”", ProfileLength.ONE))
    }

    @Test fun failedDraftReturnsNull() = runTest {
        val e = engine(FakeClient { _, _ -> error("offline") })
        assertNull(e.profileDraft.draft(CharacterCard(name = "Riya"), ProfileLength.ONE, ProfileVoice.THIRD))
    }

    @Test fun profileOnlyGoesIntoCardTextWhenEnabled() {
        val e = engine()
        val card = CharacterCard(name = "Riya", profileText = "She listens before speaking.")
        assertFalse(card.profileText in e.cardTextFor(card))
        assertTrue("Profile: ${card.profileText}" in e.cardTextFor(card.copy(profileInReplies = true)))
        assertFalse("Profile:" in e.cardTextFor(card.copy(profileInReplies = true, profileText = " ")))
    }

    @Test fun profileRoundTripsAndOldCardsKeepTheDefaults() {
        val e = engine()
        val card = CharacterCard(name = "Riya", profileText = "First paragraph.\n\nSecond paragraph.", profileInReplies = true)
        e.saveCharacter(card)
        assertEquals(card, e.character())

        e.store.put(CompanionEngine.KEY_CHARACTER, """{"name":"Riya"}""")
        val old = e.character()
        assertEquals("Riya", old.name)
        assertEquals("", old.profileText)
        assertFalse(old.profileInReplies)
    }

    @Test fun deletingCharacterRecordLeavesNoProfile() {
        val e = engine()
        e.saveCharacter(CharacterCard(name = "Riya", profileText = "Her profile.", profileInReplies = true))
        e.store.put(CompanionEngine.KEY_CHARACTER, null)
        assertFalse(e.hasCharacter())
        assertEquals("", e.character().profileText)
        assertFalse(e.character().profileInReplies)
    }
}
