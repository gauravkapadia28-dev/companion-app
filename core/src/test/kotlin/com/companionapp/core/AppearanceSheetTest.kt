package com.companionapp.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Step B5: the appearance sheet every picture prompt starts with: typed text plus the picked looks, never names. */
class AppearanceSheetTest {
    private val file = OptionFile("appearance", parts = listOf(OptionPart("hair", "Hair"), OptionPart("detail", "Details", max = 3)),
        options = listOf(
            OptionItem("look_hair_short_dark", "hair", "Short dark hair", "Short dark hair."),
            OptionItem("look_detail_round", "detail", "Round glasses", "Round glasses."),
        ))

    @Test fun typedTextStandsAlone() {
        val card = CharacterCard(appearance = "  Tall,\n   short  dark hair  ")
        assertEquals("Tall, short dark hair.", AppearanceSheet.line(card))
        assertEquals("Tall, short dark hair.", AppearanceSheet.line(card, mapOf("appearance" to file)))
    }

    @Test fun picksFillInWhenThereIsNoText() {
        val card = CharacterCard(picks = mapOf("appearance" to listOf("look_detail_round", "look_hair_short_dark")))
        val options = mapOf("appearance" to file)
        assertEquals(OptionFit.text(file, card.picks.getValue("appearance")), AppearanceSheet.line(card, options))
        assertEquals("Short dark hair. Round glasses.", AppearanceSheet.line(card, options))
    }

    @Test fun pickPhrasesAlreadyInTheTextAreNotRepeated() {
        val card = CharacterCard(appearance = "Tall, short dark hair",
            picks = mapOf("appearance" to listOf("look_hair_short_dark", "look_detail_round")))
        assertEquals("Tall, short dark hair. Round glasses.", AppearanceSheet.line(card, mapOf("appearance" to file)))
    }

    @Test fun emptyFallsBackToThePlainLine() {
        val options = mapOf("appearance" to file)
        assertEquals(AppearanceSheet.FALLBACK, AppearanceSheet.line(CharacterCard()))
        assertEquals(AppearanceSheet.FALLBACK, AppearanceSheet.line(CharacterCard(appearance = "   "), options))
        assertEquals(AppearanceSheet.FALLBACK,
            AppearanceSheet.line(CharacterCard(picks = mapOf("appearance" to listOf("nothing_here"))), options),
            "picks that aren't in the catalogue add nothing")
    }

    @Test fun namesNeverAppear() {
        // The sheet does not parse or edit text: a name in the typed text is left for the sanitiser to replace.
        val card = CharacterCard(appearance = "G says they look like their mother", userName = "G")
        assertEquals("G says they look like their mother.", AppearanceSheet.line(card))
        assertTrue(AppearanceSheet.line(card).contains("G"))
    }

    @Test fun theLineIsCappedAtThreeHundredCharactersAtAWord() {
        val long = (1..80).joinToString(" ") { "word$it" }
        val line = AppearanceSheet.line(CharacterCard(appearance = long))
        assertTrue(line.length <= AppearanceSheet.MAX_CHARS, "capped: ${line.length}")
        assertTrue(line.endsWith("."))
        assertFalse(line.contains("  "), "one line of words")
        assertTrue(line.startsWith("word1 word2"), line.take(40))
    }

    private val heightFile = OptionFile(
        "appearance",
        parts = listOf(OptionPart("height", "Height"), OptionPart("hair", "Hair")),
        options = listOf(
            OptionItem("appearance_height_tall", "height", "Tall", "Legacy height wording."),
            OptionItem("look_hair_short_dark", "hair", "Short dark hair", "Short dark hair."),
        ),
    )

    @Test fun appearanceSheetUsesHeightCmAndSuppressesLegacyHeightPick() {
        val card = CharacterCard(
            heightCm = 180,
            picks = mapOf("appearance" to listOf("appearance_height_tall", "look_hair_short_dark")),
        )
        val line = AppearanceSheet.line(card, mapOf("appearance" to heightFile))
        assertTrue(line.contains(Measurements.describeForPrompt(180)), line)
        assertTrue(line.contains("Short dark hair."), line)
        assertFalse(line.contains("Legacy height wording"), line)
    }

    @Test fun appearanceSheetKeepsLegacyHeightPickWhenHeightCmIsNull() {
        val card = CharacterCard(
            picks = mapOf("appearance" to listOf("appearance_height_tall")),
        )
        val line = AppearanceSheet.line(card, mapOf("appearance" to heightFile))
        assertTrue(line.contains("Legacy height wording."), line)
        assertFalse(line.contains("cm tall"), line)
        assertEquals("Legacy height wording.", line)
    }

    @Test fun appearanceHeightPartIsHiddenFromCatalogAndSearchUnlessAlreadyPicked() {
        assertTrue("height" in OptionCatalog.hiddenParts("appearance", heightFile))
        assertTrue(
            OptionSearch.results(heightFile, emptyMap(), null, "close friend", "tall").isEmpty(),
            "height options are hidden from search unless already picked",
        )
        val hits = OptionSearch.results(
            heightFile,
            mapOf("appearance" to listOf("appearance_height_tall")),
            null,
            "close friend",
            "tall",
        )
        assertEquals(listOf("appearance_height_tall"), hits.map { it.option.id })
    }
}
