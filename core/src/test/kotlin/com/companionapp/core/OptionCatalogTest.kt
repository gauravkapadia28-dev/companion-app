package com.companionapp.core

import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Round 2, items 2, 3 and 7: option catalogues load, check out and fit together. */
class OptionCatalogTest {
    private val dir = listOf(File("../behaviour"), File("behaviour")).first { it.exists() }

    @Test fun everyRepoCatalogueLoadsAndPassesTheValidator() {
        val files = File(dir, "settings").listFiles { f -> f.name.startsWith("options_") }.orEmpty()
        assertTrue(files.isNotEmpty())
        val b = repoBehaviour()
        val allIds = b.options.values.flatMap { f -> f.options.map { it.id } }.toSet()
        for (f in files) {
            val field = f.name.removePrefix("options_").removeSuffix(".json")
            assertTrue(field in OptionCatalog.FIELDS, "${f.name} isn't a known field")
            val file = b.options[field] ?: error("${f.name} didn't load")
            assertEquals(emptyList(), OptionValidator.problems(file, field, allIds), f.name)
            assertTrue(UpdateSignature.ALLOWED_PATH.matches(OptionCatalog.path(field)), "the update server carries ${f.name}")
        }
    }

    @Test fun aMissingOrBrokenCatalogueIsJustAbsent() {
        val m = OptionCatalog.load { p -> if (p == "settings/options_work.json") "{ not json" else null }
        assertTrue(m.isEmpty())
        val wrongField = OptionCatalog.load { p -> if (p == "settings/options_work.json") """{"field":"home"}""" else null }
        assertTrue(wrongField.isEmpty())
    }

    private val file = OptionFile("appearance", parts = listOf(OptionPart("hair", "Hair", max = 2), OptionPart("style", "Style")),
        options = listOf(
            OptionItem("a_short", "hair", "Short hair", "Short hair.", far = listOf("a_long")),
            OptionItem("a_long", "hair", "Long hair", "Long hair."),
            OptionItem("a_grey", "hair", "Going grey", "Greying.", whenRule = OptionWhen(ageMin = 35)),
            OptionItem("a_formal", "style", "Formal", "Dresses formally.", near = listOf("a_short")),
            OptionItem("a_partner", "style", "Dresses up for you", "Dresses up for dates.", whenRule = OptionWhen(relationshipKinds = listOf("partner"))),
            OptionItem("a_needs", "style", "Matching ties", "Matching ties.", whenRule = OptionWhen(needsAny = listOf("a_formal"))),
        ))

    @Test fun contradictionsAgeKindAndNeedsAreRespected() {
        val ids = OptionFit.fitting(file, setOf("a_short"), age = 29, relationshipKind = "friend").map { it.id }
        assertFalse("a_long" in ids, "contradicts a pick")
        assertFalse("a_grey" in ids, "too young")
        assertFalse("a_partner" in ids, "not a partner")
        assertFalse("a_needs" in ids, "needs a pick that isn't there")
        assertEquals("a_formal", ids.first(), "near a pick, so it comes first")
        assertTrue("a_needs" in OptionFit.fitting(file, setOf("a_formal")).map { it.id })
        assertTrue("a_grey" in OptionFit.fitting(file, emptySet(), age = 40).map { it.id })
        assertTrue("a_partner" in OptionFit.fitting(file, emptySet(), relationshipKind = "Partner").map { it.id })
        // Contradiction works both ways round.
        assertFalse("a_short" in OptionFit.fitting(file, setOf("a_long")).map { it.id })
    }

    @Test fun textFollowsThePartOrderAndRoomIsChecked() {
        assertEquals("Short hair. Dresses formally.", OptionFit.text(file, listOf("a_formal", "a_short", "nope")))
        assertTrue(OptionFit.roomIn(file, "hair", setOf("a_short")))
        assertFalse(OptionFit.roomIn(file, "hair", setOf("a_short", "a_grey")))
        assertFalse(OptionFit.roomIn(file, "style", setOf("a_formal")))
    }

    @Test fun theValidatorCatchesTheUsualMistakes() {
        val bad = OptionFile("work", status = OptionFile.STATUS_COMPLETE, parts = listOf(OptionPart("job", "Job")),
            options = listOf(
                OptionItem("w_one", "job", "Night nurse", "x", near = listOf("ghost")),
                OptionItem("w_one", "job", "Night nurse", "y"),
                OptionItem("W-Two", "nope", "A label that is far too long to fit on one small chip", ""),
                OptionItem("w_three", "job", "Teen tutor", "Tutors.", whenRule = OptionWhen(ageMin = 16)),
                OptionItem("w_four", "job", "Nurse at night", "z"),
            ))
        val p = OptionValidator.problems(bad, "work").joinToString("\n")
        for (expect in listOf("appears twice", "unknown 'ghost'", "unknown part", "label must be", "text must be",
                "uses 'teen'", "under 18", "share a label", "too alike", "needs 20", "lowercase")) {
            assertTrue(expect in p, "expected '$expect' in:\n$p")
        }
    }
}
