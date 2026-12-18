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
            tags = "night owl", profileText = "This old draft should stay out of the prompt.")

        assertEquals("I make a point of listening first.", e.profileDraft.draft(card, ProfileLength.ONE, ProfileVoice.FIRST))
        assertEquals("profile_draft", e.store.recentCosts(10).single().job)
        val messages = client.calls.single().second
        val system = messages.first().content
        assertTrue("Riya" in system && "Arjun" in system)
        val user = messages.last().content
        assertTrue("Personality: ${card.personality}" in user)
        assertTrue("Personality tags: night owl" in user)
        assertTrue(effect in user)
        assertTrue("\nLENGTH: 1 paragraph(s), 90 to 140 words in all\n" in user)
        assertTrue("\nVOICE: first person, as Riya describing themselves\n" in user)
        assertFalse(card.profileText in user)
    }

    @Test fun editingAFieldTheProfileWasDraftedFromMarksItOutOfDate() = runTest {
        val e = engine(FakeClient { _, _ -> "She listens before speaking." })
        val card = CharacterCard(name = "Riya", userName = "Arjun", personality = "Listens before speaking.", interests = "Baking")
        val text = e.profileDraft.draft(card, ProfileLength.ONE, ProfileVoice.THIRD)!!
        val drafted = card.copy(profileText = text, profileSource = e.profileDraft.sourceHash(card))
        assertFalse(e.profileOutOfDate(drafted), "a fresh draft is up to date")
        assertFalse(e.profileOutOfDate(drafted.copy(profileText = "Edited by hand.")), "the profile text is not a source")
        assertFalse(e.profileOutOfDate(drafted.copy(schedule = SimpleSchedule(wake = "06:00", sleep = "22:30"))),
            "the routine is not a source")
        assertTrue(e.profileOutOfDate(drafted.copy(interests = "Baking, climbing")), "Interests is a source")
        assertTrue(e.profileOutOfDate(drafted.copy(userName = "Someone else")), "the name it is written for is a source")
    }

    @Test fun aBlankHashReadsAsUpToDateAndAnOldHashDoesNot() {
        val e = engine()
        val card = CharacterCard(name = "Riya", interests = "Baking")
        assertFalse(e.profileOutOfDate(card))
        assertTrue(e.profileOutOfDate(card.copy(profileSource = "stale")))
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

    @Test fun profileNeverGoesIntoCardText() {
        val e = engine()
        val card = CharacterCard(name = "Riya", profileText = "She listens before speaking.")
        assertFalse(card.profileText in e.cardTextFor(card))
        assertFalse("Profile:" in e.cardTextFor(card))
    }

    @Test fun profileRoundTripsAndOldCardsKeepTheDefaults() {
        val e = engine()
        val card = CharacterCard(name = "Riya", profileText = "First paragraph.\n\nSecond paragraph.")
        e.saveCharacter(card)
        assertEquals(card, e.character())

        e.store.put(CompanionEngine.KEY_CHARACTER, """{"name":"Riya"}""")
        val old = e.character()
        assertEquals("Riya", old.name)
        assertEquals("", old.profileText)
    }

    @Test fun deletingCharacterRecordLeavesNoProfile() {
        val e = engine()
        e.saveCharacter(CharacterCard(name = "Riya", profileText = "Her profile."))
        e.store.put(CompanionEngine.KEY_CHARACTER, null)
        assertFalse(e.hasCharacter())
        assertEquals("", e.character().profileText)
    }
}
