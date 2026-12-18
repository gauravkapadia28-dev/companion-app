package com.companionapp.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Round 2, item 7: the card's new How they look field and its picks. */
class AppearanceFieldTest {
    @Test fun aCardSavedBeforeTheFieldStillReads() {
        val old = """{"name":"Asha","age":"29","city":"Pune","biography":"Grew up by the sea."}"""
        val c = lenientJson.decodeFromString(CharacterCard.serializer(), old)
        assertEquals("", c.appearance)
        assertTrue(c.picks.isEmpty())
        assertEquals("Grew up by the sea.", c.biography)
    }

    @Test fun picksAndAppearanceRoundTrip() {
        val c = CharacterCard(name = "Asha", appearance = "Tall, short dark hair, round glasses.",
            picks = mapOf("appearance" to listOf("hair_short_dark", "glasses_round"), "work" to listOf("work_baker")))
        val back = lenientJson.decodeFromString(CharacterCard.serializer(), lenientJson.encodeToString(CharacterCard.serializer(), c))
        assertEquals(c, back)
    }

    @Test fun theContextOnlyChangesWhenTheFieldIsFilled() {
        val c = CharacterCard(name = "Asha", city = "Pune", work = "baker")
        val before = suggestContext(c, emptyList(), emptyList(), emptyList())
        assertFalse("How they look" in before)
        assertFalse("appearance" in SuggestFields.empty(c), "an empty look isn't listed, so older profile hashes stay valid")
        val withLook = suggestContext(c.copy(appearance = "Tall, freckles"), emptyList(), emptyList(), emptyList())
        assertTrue("How they look: Tall, freckles" in withLook)
        assertEquals(before.lines().last(), withLook.lines().last(), "the empty-field list is the same")
    }

    @Test fun suggestFieldsCanReadAndSetIt() {
        val c = SuggestFields.apply(CharacterCard(), "appearance", "Curly hair")
        assertEquals("Curly hair", c.appearance)
        assertEquals("Curly hair", SuggestFields.value(c, "appearance"))
    }

    @Test fun exportCarriesItOnlyWhenSet() {
        assertFalse("Appearance" in CardExport.toV2(CharacterCard(name = "Asha")))
        assertTrue("Appearance: Curly hair" in CardExport.toV2(CharacterCard(name = "Asha", appearance = "Curly hair")))
    }

    @Test fun historyHasAPlainName() {
        assertEquals("How they look", HistoryText.fieldLabel("appearance"))
    }
}
