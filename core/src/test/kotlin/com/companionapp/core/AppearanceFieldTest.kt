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

    /** Audit fix C-1: the appearance catalogue renamed its look_ ids to appearance_; saved picks still resolve. */
    @Test fun oldLookPickIdsStillResolveAfterTheRename() {
        val store = InMemoryStore()
        val clock = FixedClock(0)
        val b = repoBehaviour()
        val s = UserSettings()
        val e = CompanionEngine(store, Router(FakeClient { _, _ -> "{}" }, store, { b }, { s }, clock),
            { b }, { s }, clock, kotlin.random.Random(7))
        store.put(CompanionEngine.KEY_CHARACTER,
            """{"name":"Asha","age":"29","picks":{"appearance":["look_height_tall","look_skin_fair"],"work":["work_baker"]}}""")
        val c = e.character()
        assertEquals(listOf("appearance_height_tall", "appearance_skin_fair"), c.picks["appearance"],
            "a pick saved under an old look_ id reads as its appearance_ id")
        assertEquals(listOf("work_baker"), c.picks["work"], "other picks are left alone")
        val line = AppearanceSheet.line(c, b.options)
        assertTrue("Tall. Fair skin that burns in the sun." == line, "the old picks still build the sheet: $line")
        assertEquals("appearance_height_tall", CardMigration.currentPickId("look_height_tall"))
        assertEquals("work_baker", CardMigration.currentPickId("work_baker"))
        // A card exported before the rename brings its picks the same way.
        val v2 = """{"spec":"chara_card_v2","spec_version":"2.0","data":{"name":"Asha","extensions":{"companion_app":{"name":"Asha","picks":{"appearance":["look_skin_fair"]}}}}}"""
        assertEquals(listOf("appearance_skin_fair"), CardExport.fromV2(v2, b.tags.tags).picks["appearance"])
    }
}
