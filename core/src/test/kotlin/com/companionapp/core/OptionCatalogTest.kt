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

    /** Step B2: every pair from the spec's "cross-file far links that matter most" exists and hides the other. */
    @Test fun theMustExistOptionsAndFarLinksHold() {
        val options = repoBehaviour().options
        val pairs = listOf(
            "home_with_parents" to "family_parents_died",
            "home_lives_alone" to "home_with_partner",
            "home_lives_alone" to "home_with_young_kids",
            "work_setup_night_shifts" to "work_setup_nine_to_five",
            "work_setup_night_shifts" to "home_with_young_kids",
            "work_seniority_retired" to "work_seniority_early",
            "work_seniority_retired" to "work_job_student",
            "family_siblings_only" to "family_siblings_one",
            "family_siblings_only" to "family_siblings_three",
            "home_pets_none" to "home_pets_dog",
            "home_pets_none" to "home_pets_cats",
            "home_how_long_new" to "home_how_long_years",
            "biography_relationship_none" to "biography_relationship_long",
            "biography_relationship_none" to "biography_relationship_divorced",
            "family_close_estranged" to "family_close_daily",
            "work_side_none" to "work_side_business",
            "interests_depth_deep" to "interests_depth_dabbler",
            "family_big_joint" to "home_lives_alone",
            "work_feel_love" to "work_feel_leaving",
            "appearance_hair_short_dark" to "appearance_hair_long_curly",
            "appearance_hair_short_dark" to "appearance_hair_shaved",
            "appearance_hair_long_curly" to "appearance_hair_shaved",
        )
        fun fileOf(id: String) = options.values.firstOrNull { f -> f.options.any { it.id == id } }
        for ((a, b) in pairs) {
            val fa = fileOf(a) ?: error("$a is missing from the catalogues")
            val fb = fileOf(b) ?: error("$b is missing from the catalogues")
            assertFalse(a in OptionFit.fitting(fa, setOf(b), allOptions = options).map { it.id }, "$a is offered with $b picked")
            assertFalse(b in OptionFit.fitting(fb, setOf(a), allOptions = options).map { it.id }, "$b is offered with $a picked")
        }
        assertEquals("They live with their parents.", options.getValue("home").byId("home_with_parents")!!.text)
        assertEquals("They live with their two young kids.", options.getValue("home").byId("home_with_young_kids")!!.text)
        assertEquals(25, options.getValue("home").byId("home_with_young_kids")!!.whenRule.ageMin)
        assertEquals("They work night shifts.", options.getValue("work").byId("work_setup_night_shifts")!!.text)
        assertEquals("6", options.getValue("work").byId("work_setup_night_shifts")!!.sets["sleepShift"])
        assertEquals("They're still studying.", options.getValue("work").byId("work_job_student")!!.text)
    }

    /** Audit fix C-1: the appearance catalogue names its ids after its field, and no build word sits in Height. */
    @Test fun appearanceIdsArePrefixedWithTheFieldAndHeightStaysAboutHeight() {
        val appearance = repoBehaviour().options.getValue("appearance")
        val stragglers = appearance.options.map { it.id }.filter { !it.startsWith("appearance_") }
        assertEquals(emptyList(), stragglers, "every appearance option id starts with appearance_")
        assertTrue(appearance.options.none { it.id.startsWith("look_") }, "no look_ id is left")
        val height = appearance.options.filter { it.part == "height" }
        assertFalse(height.any { it.label == "Willowy" || it.label == "Fine-boned" }, "no build words in the height part")
        assertEquals(22, height.size, "the height part keeps its options")
    }

    /** Step B2: every catalogue is complete and every part is up to its floor (appearance 22, the rest 30). */
    @Test fun everyCompletePartHasItsFloor() {
        val options = repoBehaviour().options
        assertEquals(OptionCatalog.FIELDS.toSet(), options.keys, "all nine catalogues are present")
        for ((field, f) in options) {
            assertEquals(OptionFile.STATUS_COMPLETE, f.status, "$field is complete")
            val floor = if (field == "appearance") 22 else 30
            val short = f.parts.mapNotNull { p ->
                val n = f.options.count { it.part == p.id }
                if (n < floor) "${p.id} has $n" else null
            }
            assertEquals(emptyList(), short, "$field has parts under their floor of $floor: $short")
        }
    }
}
