package com.companionapp.core

import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Round 5, P2-40: catalogue invariants and the central option rules, including the promoted exclusions. */
class OptionRulesTest {
    @Test fun zeroNeedsAnyInsideSameMaxOnePart() {
        val all = repoBehaviour().options
        assertEquals(OptionCatalog.FIELDS.toSet(), all.keys, "all nine catalogues load")
        val bad = mutableListOf<String>()
        for ((field, file) in all) {
            for (o in file.options) {
                if (file.part(o.part)?.max != 1) continue
                o.whenRule.needsAny.filter { file.byId(it)?.part == o.part }
                    .forEach { bad += "$field: ${o.id} needs $it in max-1 part ${o.part}" }
            }
        }
        assertEquals(emptyList(), bad)
        val synthetic = OptionFile("work", parts = listOf(OptionPart("job", "Job", max = 1)),
            options = listOf(
                OptionItem("w_a", "job", "Job A", "Does job A."),
                OptionItem("w_b", "job", "Job B", "Does job B.", whenRule = OptionWhen(needsAny = listOf("w_a"))),
            ))
        assertTrue(OptionValidator.problems(synthetic, "work").any { "w_b" in it && "same part" in it },
            "needsAny inside a max-1 part is rejected")
    }

    @Test fun zeroAsymmetricFarEdgesAcrossAllCatalogues() {
        val all = repoBehaviour().options
        assertEquals(emptyList(), OptionValidator.asymmetricFar(all))
        // Cross-file edges use the same index, including work -> home.
        val work = OptionFile("work", options = listOf(OptionItem("w_remote", "setup", "Remote", "Works remotely.",
            far = listOf("h_kids"))))
        val home = OptionFile("home", options = listOf(OptionItem("h_kids", "with", "With kids", "Lives with kids.")))
        assertEquals(listOf("w_remote" to "h_kids"), OptionValidator.asymmetricFar(mapOf("work" to work, "home" to home)))
        val mirroredWork = work.copy(options = listOf(OptionItem("w_remote", "setup", "Remote", "Works remotely.",
            far = listOf("h_kids"))))
        val mirroredHome = home.copy(options = listOf(OptionItem("h_kids", "with", "With kids", "Lives with kids.",
            far = listOf("w_remote"))))
        assertEquals(emptyList(), OptionValidator.asymmetricFar(mapOf("work" to mirroredWork, "home" to mirroredHome)))
    }

    @Test fun zeroDuplicateNormalizedOptionTexts() {
        val all = repoBehaviour().options
        val duplicates = mutableListOf<String>()
        for ((field, file) in all) {
            val seen = mutableMapOf<String, String>()
            for (o in file.options) {
                if (o.legacy) continue
                val normalized = o.text.trim().lowercase().trimEnd('.')
                val earlier = seen[normalized]
                if (earlier == null) seen[normalized] = o.id else duplicates += "$field: ${o.id} repeats $earlier"
            }
        }
        assertEquals(emptyList(), duplicates)
        val interests = all.getValue("interests")
        val yoga = interests.byId("interests_depth_yoga_mornings") ?: error("missing interests_depth_yoga_mornings")
        assertFalse(yoga.legacy)
        val yogaText = yoga.text.trim().lowercase().trimEnd('.')
        assertEquals(1, interests.options.count { !it.legacy && it.text.trim().lowercase().trimEnd('.') == yogaText },
            "interests_depth_yoga_mornings keeps a unique assertion")
        assertFalse(yogaText == interests.byId("interests_moving_yoga")!!.text.trim().lowercase().trimEnd('.'))
        val synthetic = OptionFile("interests", parts = listOf(OptionPart("music", "Music", max = 0)),
            options = listOf(
                OptionItem("i_one", "music", "Guitar", "Plays guitar weekly."),
                OptionItem("i_two", "music", "Guitar at home", "  PLAYS guitar weekly  "),
                OptionItem("i_old", "music", "Old guitar", "Plays guitar weekly.", legacy = true),
            ))
        val problems = OptionValidator.problems(synthetic, "interests")
        assertTrue(problems.any { "i_two" in it && "duplicate" in it }, problems.toString())
        assertTrue(problems.none { "i_old" in it && "duplicate" in it }, problems.toString())
    }

    @Test fun crossFileRulesReferenceKnownIds() {
        val behaviour = repoBehaviour()
        val dir = listOf(File("../behaviour"), File("behaviour")).first { it.exists() }
        val parsed = lenientJson.decodeFromString(CrossOptionRules.serializer(),
            File(dir, "settings/option_rules.json").readText(Charsets.UTF_8))
        assertEquals(behaviour.optionRules, parsed, "option_rules.json loads with the behaviour")
        assertTrue(parsed.rules.isNotEmpty(), "cross-file option rules are present")
        val all = behaviour.options
        val itemIds = all.values.flatMap { f -> f.options.map { it.id } }.toSet()
        val partIds = all.values.flatMap { f -> f.parts.map { it.id } }.toSet()
        val tagIds = behaviour.tags.tags.map { it.id }.toSet()
        assertEquals(parsed.rules.size, parsed.rules.map { it.id }.distinct().size, "rule ids are unique")
        for (rule in parsed.rules) {
            assertTrue(rule.type == "excludes" || rule.type == "softens", "rule ${rule.id} type ${rule.type}")
            assertTrue((rule.whenAll + rule.whenAny).isNotEmpty(), "rule ${rule.id} has a condition")
            assertTrue(rule.targets.isNotEmpty(), "rule ${rule.id} has targets")
            for (selector in rule.whenAll + rule.whenAny + rule.targets) {
                when {
                    selector.startsWith("tag:") ->
                        assertTrue(selector.removePrefix("tag:") in tagIds, "rule ${rule.id} unknown $selector")
                    selector.startsWith("id:") ->
                        assertTrue(selector.removePrefix("id:") in itemIds, "rule ${rule.id} unknown $selector")
                    selector.startsWith("part:") ->
                        assertTrue(selector.removePrefix("part:") in partIds, "rule ${rule.id} unknown $selector")
                    else -> assertTrue(selector in itemIds, "rule ${rule.id} unknown $selector")
                }
            }
        }
        val ids = parsed.rules.map { it.id }.toSet()
        for (expected in listOf("home_with_parents_vs_died", "work_auto_driver_vs_remote", "work_wfh_vs_commute",
            "home_pets_allergic_soft", "tag_night_owl_vs_early_work", "tag_hermit_vs_hosts")) {
            assertTrue(expected in ids, "option_rules.json keeps $expected")
        }
    }

    @Test fun baldAndShavedExcludeHairAttrsAndAllHairstyles() {
        val all = repoBehaviour().options
        val appearance = all.getValue("appearance")
        val headwear = setOf("appearance_hairstyle_headband", "appearance_hairstyle_scarf_wrap", "appearance_hairstyle_under_cap")
        val attrs = appearance.options.filter { it.part == "hair_texture" || it.part == "hair_colour" }
        val styles = appearance.options.filter {
            it.part == "hairstyle" && it.id != "appearance_hair_shaved" && it.id !in headwear
        }
        assertTrue(attrs.isNotEmpty() && styles.isNotEmpty())
        for (source in listOf("appearance_hair_length_bald", "appearance_hair_shaved")) {
            for (o in attrs) {
                assertTrue(OptionRules.exclusive(source, o.id, all), "$source excludes hair attribute ${o.id}")
                assertTrue(OptionRules.exclusive(o.id, source, all), "reverse ${o.id} / $source")
            }
            for (o in styles) {
                assertTrue(OptionRules.exclusive(source, o.id, all), "$source excludes hairstyle ${o.id}")
                assertTrue(OptionRules.exclusive(o.id, source, all), "reverse ${o.id} / $source")
            }
            for (id in headwear) {
                assertFalse(OptionRules.exclusive(source, id, all), "headwear can coexist with $source")
            }
        }
    }

    @Test fun shavedExcludesHairLength() {
        val all = repoBehaviour().options
        val appearance = all.getValue("appearance")
        val lengths = appearance.options.filter { it.part == "hair_length" }
        assertTrue(lengths.isNotEmpty())
        for (o in lengths) {
            assertTrue(OptionRules.exclusive("appearance_hair_shaved", o.id, all), "shaved excludes ${o.id}")
            assertTrue(OptionRules.exclusive(o.id, "appearance_hair_shaved", all), "reverse ${o.id} / shaved")
        }
        val picked = setOf("appearance_hair_shaved")
        assertTrue(lengths.none { it.id in OptionFit.fitting(appearance, picked, allOptions = all).map { o -> o.id } },
            "no hair length is offered with shaved picked")
        val conflicts = OptionFit.conflicts(appearance, picked, allOptions = all).map { it.option.id }.toSet()
        assertTrue(lengths.all { it.id in conflicts }, "every hair length is explained as blocked")
    }

    @Test fun shortHairExcludesUpdosAndLongCurly() {
        val all = repoBehaviour().options
        val shortSources = listOf("appearance_hair_length_buzz", "appearance_hair_length_number_two",
            "appearance_hair_length_very_short", "appearance_hair_length_crop", "appearance_hair_length_ears")
        val targets = listOf("appearance_hairstyle_ponytail", "appearance_hairstyle_low_bun",
            "appearance_hairstyle_top_knot", "appearance_hairstyle_daily_braid", "appearance_hairstyle_half_up",
            "appearance_hairstyle_centre_part", "appearance_hair_long_curly")
        for (source in shortSources) for (target in targets) {
            assertTrue(OptionRules.exclusive(source, target, all), "$source excludes $target")
            assertTrue(OptionRules.exclusive(target, source, all), "reverse $target / $source")
        }
        for (long in listOf("appearance_hair_length_long", "appearance_hair_length_shoulder", "appearance_hair_length_waist")) {
            for (target in targets) {
                assertFalse(OptionRules.exclusive(long, target, all), "$long does not exclude $target")
            }
        }
    }

    @Test fun mutexGroupsBlockIncompatibleHairTextureBuildEyesFaceSiblingsCloseness() {
        val all = repoBehaviour().options
        val groups = listOf("hair_base_texture", "build_frame", "eye_colour", "face_shape", "sibling_count", "family_closeness")
        val byGroup = mutableMapOf<String, MutableList<OptionItem>>()
        for (file in all.values) for (o in file.options) for (g in o.mutexGroups) {
            byGroup.getOrPut(g) { mutableListOf() }.add(o)
        }
        for (g in groups) {
            val members = byGroup[g].orEmpty()
            assertTrue(members.size >= 2, "mutex group $g has members")
            for (i in members.indices) for (j in i + 1 until members.size) {
                val a = members[i].id
                val b = members[j].id
                assertTrue(OptionRules.exclusive(a, b, all), "$g blocks $a + $b")
                assertTrue(OptionRules.exclusive(b, a, all), "$g blocks $b + $a")
            }
        }
        val samples = listOf(
            "appearance_hair_texture_coily" to "appearance_hair_texture_wavy",
            "appearance_build_broad" to "appearance_build_slim",
            "appearance_eyes_brown" to "appearance_eyes_green",
            "appearance_face_round" to "appearance_face_sharp",
            "family_siblings_only" to "family_siblings_one",
            "family_close_daily" to "family_close_estranged",
        )
        for ((a, b) in samples) {
            assertTrue(OptionFit.pickedConflicts(setOf(a, b), all).isNotEmpty(), "$a + $b flagged as picked conflict")
        }
        for ((a, b) in listOf(
            "appearance_build_broad" to "appearance_face_round",
            "appearance_eyes_brown" to "appearance_hair_texture_coily",
            "family_siblings_only" to "family_close_daily",
        )) {
            assertFalse(OptionRules.exclusive(a, b, all), "$a and $b stay combinable")
            assertTrue(OptionFit.pickedConflicts(setOf(a, b), all).none { setOf(it.first, it.second) == setOf(a, b) })
        }
    }

    @Test fun homeWithMotherAndFatherExcludeParentsDied() {
        val behaviour = repoBehaviour()
        val all = behaviour.options
        val cross = behaviour.optionRules
        val home = all.getValue("home")
        for (id in listOf("home_with_parents", "home_with_mother", "home_with_father")) {
            assertTrue(OptionRules.exclusive(id, "family_parents_died", all, cross), "$id blocked by parents died")
            assertTrue(OptionRules.exclusive("family_parents_died", id, all, cross), "reverse $id / parents died")
            assertTrue(OptionFit.conflicts(home, setOf("family_parents_died"), allOptions = all, crossRules = cross)
                .any { it.option.id == id }, "$id is explained as blocked")
            assertFalse(id in OptionFit.fitting(home, setOf("family_parents_died"), allOptions = all, crossRules = cross)
                .map { it.id }, "$id is not offered with parents died picked")
        }
        assertFalse(OptionRules.exclusive("home_with_parents", "family_parents_died", all),
            "without cross rules the edge is only a ranking hint")
        assertTrue("home_with_parents" in OptionFit.fitting(home, setOf("family_parents_died"), allOptions = all)
            .map { it.id })
    }

    @Test fun workAutoDriverExcludesRemote() {
        val behaviour = repoBehaviour()
        val all = behaviour.options
        val cross = behaviour.optionRules
        val work = all.getValue("work")
        for (target in listOf("work_setup_remote", "work_commute_wfh")) {
            assertTrue(OptionRules.exclusive("work_job_auto_driver", target, all, cross), "auto driver excludes $target")
            assertTrue(OptionRules.exclusive(target, "work_job_auto_driver", all, cross), "reverse $target / auto driver")
        }
        assertFalse(OptionRules.exclusive("work_job_auto_driver", "work_setup_remote", all),
            "remote exclusion comes from the cross-file rule")
        val blocked = OptionFit.conflicts(work, setOf("work_job_auto_driver"), allOptions = all, crossRules = cross)
            .map { it.option.id }.toSet()
        assertTrue("work_setup_remote" in blocked && "work_commute_wfh" in blocked)
        val offered = OptionFit.fitting(work, setOf("work_job_auto_driver"), allOptions = all, crossRules = cross)
            .map { it.id }
        assertFalse("work_setup_remote" in offered)
        assertFalse("work_commute_wfh" in offered)
    }

    @Test fun pickerActionsReplaceAndAddEnforcesMaxOnePart() {
        val file = OptionFile("work",
            parts = listOf(OptionPart("one", "One", max = 1), OptionPart("many", "Many", max = 0)),
            options = listOf(
                OptionItem("w_first", "one", "First", "Does the first job."),
                OptionItem("w_second", "one", "Second", "Does the second job."),
                OptionItem("w_many_a", "many", "Many A", "Does many A."),
                OptionItem("w_many_b", "many", "Many B", "Does many B."),
            ))
        val all = mapOf("work" to file)
        val before = mapOf("work" to listOf("w_first", "w_many_a"))
        val after = PickerActions.replaceAndAdd(before, "w_second", all)
        assertEquals(listOf("w_many_a", "w_second"), after.getValue("work"),
            "replace and add removes the old max-1 choice and keeps other parts")
        val many = PickerActions.replaceAndAdd(after, "w_many_b", all)
        assertEquals(setOf("w_many_a", "w_many_b", "w_second"), many.getValue("work").toSet())
        val other = OptionFile("home", parts = listOf(OptionPart("with", "With", max = 0)),
            options = listOf(OptionItem("h_parents", "with", "With parents", "Lives with parents."),
                OptionItem("h_kids", "with", "With kids", "Lives with kids.")))
        val family = OptionFile("family", parts = listOf(OptionPart("parents", "Parents", max = 0)),
            options = listOf(OptionItem("f_died", "parents", "Lost both parents", "Lost both parents.")))
        val cross = CrossOptionRules(rules = listOf(OptionRule("rule_parents", "excludes",
            whenAny = listOf("f_died"), targets = listOf("id:h_parents"))))
        val ruled = PickerActions.replaceAndAdd(
            mapOf("home" to listOf("h_kids"), "family" to listOf("f_died")),
            "h_parents", mapOf("home" to other, "family" to family), cross)
        assertTrue("h_parents" in ruled.getValue("home"))
        assertFalse("f_died" in ruled.getValue("family"), "replace and add removes a cross-field blocker")
    }

    @Test fun existingCompatibleAndReviewPairsUnchanged() {
        val behaviour = repoBehaviour()
        val all = behaviour.options
        val cross = behaviour.optionRules
        val compatible = listOf(
            "family_big_joint" to "home_lives_alone",
            "friend_touch_voice_notes" to "friend_touch_monthly",
            "home_inside_spare" to "home_inside_plants",
            "home_pets_none" to "home_pets_street_dogs",
            "values_duty_elder" to "values_matters_freedom",
            "values_matters_adventure" to "values_matters_peace",
            "values_matters_honesty" to "values_matters_status",
            "work_setup_night_shifts" to "home_with_young_kids",
            "work_seniority_retired" to "work_job_student",
            "work_feel_love" to "work_feel_leaving",
            "work_feel_love" to "work_feel_stuck",
        )
        for ((a, b) in compatible) {
            assertEquals(OptionRules.Verdict.COMPATIBLE, OptionRules.verdict(a, b, all, cross), "$a + $b")
            assertEquals(OptionRules.Verdict.COMPATIBLE, OptionRules.verdict(b, a, all, cross), "reverse $a + $b")
            assertTrue(OptionFit.pickedConflicts(setOf(a, b), all, cross).isEmpty(), "no conflict for $a + $b")
            assertTrue(OptionFit.reviewPairs(setOf(a, b), all, cross).isEmpty(), "no prompt for $a + $b")
            assertFalse(OptionRules.asksDoBothApply(a, b, all, cross))
        }
        val reviewA = "family_parents_nearby"
        val reviewB = "family_parents_died"
        assertEquals(OptionRules.Verdict.REVIEW, OptionRules.verdict(reviewA, reviewB, all, cross))
        assertEquals(OptionRules.Verdict.REVIEW, OptionRules.verdict(reviewB, reviewA, all, cross))
        assertTrue(OptionRules.asksDoBothApply(reviewA, reviewB, all, cross))
        assertTrue(OptionFit.pickedConflicts(setOf(reviewA, reviewB), all, cross).isEmpty())
        assertTrue(OptionFit.reviewPairs(setOf(reviewA, reviewB), all, cross)
            .any { setOf(it.first, it.second) == setOf(reviewA, reviewB) })
    }
}
