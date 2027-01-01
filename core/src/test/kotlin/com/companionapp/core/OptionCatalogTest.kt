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
            assertEquals(emptyList(), OptionValidator.problems(file, field, allIds, allowedSets = emptySet()), f.name)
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
        // Round 4, A4: a legacy far edge is only a ranking hint; it never hides or disables a value.
        assertTrue("a_long" in ids, "a legacy far edge no longer hides an option")
        assertEquals("a_formal", ids.first(), "near a pick, so it comes first")
        assertTrue(ids.indexOf("a_long") > ids.indexOf("a_formal"), "far-adjacent options rank last")
        assertFalse("a_grey" in ids, "too young")
        assertFalse("a_partner" in ids, "not a partner")
        assertFalse("a_needs" in ids, "needs a pick that isn't there")
        assertTrue("a_needs" in OptionFit.fitting(file, setOf("a_formal")).map { it.id })
        assertTrue("a_grey" in OptionFit.fitting(file, emptySet(), age = 40).map { it.id })
        assertTrue("a_partner" in OptionFit.fitting(file, emptySet(), relationshipKind = "Partner").map { it.id })
        // Both tap orders stay available (the hint is resolved in both directions).
        assertTrue("a_short" in OptionFit.fitting(file, setOf("a_long")).map { it.id })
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

    /**
     * Round 4, A4: only true exclusive states block, in both tap orders. A legacy far edge is a ranking
     * hint and never hides a value; the approved compatible pairs stay available.
     */
    @Test fun approvedExclusionsBlockInBothDirectionsAndLegacyFarEdgesDoNotHide() {
        val b = repoBehaviour()
        val options = b.options
        fun fileOf(id: String) = options.values.firstOrNull { f -> f.options.any { it.id == id } }
        val exclusive = listOf(
            "home_lives_alone_only" to "home_with_partner",
            "home_lives_alone_only" to "home_with_young_kids_only",
            "home_lives_alone" to "home_with_partner",
            "family_siblings_only" to "family_siblings_one",
            "family_siblings_only" to "family_siblings_three",
            "home_pets_none" to "home_pets_dog",
            "home_pets_none" to "home_pets_cats",
            "home_pets_none" to "home_pets_fish",
            "home_pets_none" to "home_pets_turtle",
            "home_with_parents" to "family_parents_died",
            "biography_relationship_none" to "biography_relationship_long",
            "family_close_estranged" to "family_close_daily",
        )
        for ((a, other) in exclusive) {
            val fa = fileOf(a) ?: error("$a is missing from the catalogues")
            val fb = fileOf(other) ?: error("$other is missing from the catalogues")
            assertTrue(OptionRules.exclusive(a, other, options, b.optionRules), "$a and $other are exclusive")
            assertTrue(OptionRules.exclusive(other, a, options, b.optionRules), "exclusion works in reverse too")
            assertFalse(a in OptionFit.fitting(fa, setOf(other), allOptions = options, crossRules = b.optionRules).map { it.id },
                "$a is offered with $other picked")
            assertFalse(other in OptionFit.fitting(fb, setOf(a), allOptions = options, crossRules = b.optionRules).map { it.id },
                "$other is offered with $a picked")
            assertTrue(OptionFit.conflicts(fb, setOf(a), allOptions = options, crossRules = b.optionRules).any { it.option.id == other },
                "$other is explained as blocked when $a is picked")
        }
        val offered = listOf(
            "work_setup_night_shifts" to "work_setup_nine_to_five",
            "work_setup_night_shifts" to "home_with_young_kids_only",
            "work_seniority_retired" to "work_seniority_early",
            "work_seniority_retired" to "work_job_college_student",
            "home_how_long_new" to "home_how_long_years",
            "family_big_joint" to "home_lives_alone_only",
            "work_feel_love" to "work_feel_leaving",
            "work_feel_love" to "work_feel_stuck",
            "friend_touch_voice_notes" to "friend_touch_monthly",
            "home_inside_spare" to "home_inside_plants",
            "home_pets_none" to "home_pets_street_dogs",
            "values_matters_honesty" to "values_matters_status",
            "appearance_hair_short_dark" to "appearance_hair_long_curly",
        )
        for ((a, other) in offered) {
            val fa = fileOf(a) ?: error("$a is missing from the catalogues")
            val fb = fileOf(other) ?: error("$other is missing from the catalogues")
            assertTrue(a in OptionFit.fitting(fa, setOf(other), allOptions = options, crossRules = b.optionRules).map { it.id },
                "$a stays offered with $other picked")
            assertTrue(other in OptionFit.fitting(fb, setOf(a), allOptions = options, crossRules = b.optionRules).map { it.id },
                "$other stays offered with $a picked")
        }
        assertEquals("They live with their parents.", options.getValue("home").byId("home_with_parents")!!.text)
        assertEquals("They live with their two young kids.", options.getValue("home").byId("home_with_young_kids")!!.text)
        assertEquals(25, options.getValue("home").byId("home_with_young_kids")!!.whenRule.ageMin)
        assertEquals("They work night shifts.", options.getValue("work").byId("work_setup_night_shifts")!!.text)
        assertTrue(options.getValue("work").byId("work_setup_night_shifts")!!.sets.isEmpty(),
            "dead option-level sets are retired (F-10); schedules move only through tags")
        // Round 4, A-D2: the old combined id keeps its authored still-studying legacy meaning; the new
        // college-student split id carries the college assertion for new profiles.
        assertEquals("They're still studying.", options.getValue("work").byId("work_job_student")!!.text)
        assertTrue(options.getValue("work").byId("work_job_student")!!.legacy)
        assertEquals("They're a college student.", options.getValue("work").byId("work_job_college_student")!!.text)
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

    /** B1: the arbitrary single/two-pick limits the owner objected to are gone where choices coexist. */
    @Test fun noArbitraryPickLimitsRemainWhereChoicesCoexist() {
        val options = repoBehaviour().options
        fun max(field: String, part: String) = options.getValue(field).part(part)!!.max
        for (part in listOf("job", "field", "workplace", "seniority", "feeling", "commute", "side")) {
            assertEquals(0, max("work", part), "work.$part")
        }
        for (part in listOf("first_impression", "stress", "habits", "contradictions", "care")) {
            assertEquals(0, max("personality", part), "personality.$part")
        }
        for (part in listOf("matters", "wont", "money", "ambition", "duty", "outlook")) {
            assertEquals(0, max("values", part), "values.$part")
        }
        assertEquals(0, max("appearance", "face"), "face: multiple can be true")
        assertEquals(0, max("appearance", "eyes"), "eyes: multiple can be true")
        for (part in listOf("siblings", "extended", "obligations", "tension")) {
            assertEquals(0, max("family", part), "family.$part")
        }
        assertEquals(0, max("friends", "kinds"), "circle kinds are multi-pick")
        // Round 4, A4: only the overall circle size is single; best friends, touch, dynamic and changes are multi.
        assertEquals(1, max("friends", "circle"), "the current overall circle size stays singular")
        for (part in listOf("best", "touch", "dynamic", "changed")) {
            assertEquals(0, max("friends", part), "friends.$part")
        }
        for (part in options.getValue("interests").parts.map { it.id }) assertEquals(0, max("interests", part), "interests.$part")
        for (part in options.getValue("biography").parts.map { it.id }) assertEquals(0, max("biography", part), "biography.$part")

        val stress = options.getValue("personality")
        val many = stress.options.filter { it.part == "stress" }.take(8).map { it.id }.toSet()
        assertTrue(OptionFit.roomIn(stress, "stress", many), "stress takes as many compatible picks as wanted")
        val biography = options.getValue("biography")
        val bioMany = biography.options.filter { it.part == "grew_up" }.take(15).map { it.id }.toSet()
        assertTrue(OptionFit.roomIn(biography, "grew_up", bioMany))
    }

    /** B3: Work is asked once, with any-age student options and no required follow-up. */
    @Test fun workIsAskedOnceWithAnyAgeStudentOptionsAndNoRequiredFollowUp() {
        val work = repoBehaviour().options.getValue("work")
        val job = work.part("job")!!
        assertEquals("What fills their week?", job.label)
        assertEquals(0, job.min, "min is advisory and never a hard gate")
        assertTrue(work.parts.all { it.min == 0 }, "no Work part requires a second answer")
        assertEquals(setOf("setup"), OptionCatalog.hiddenParts("work"), "hours live on Routine and hours")
        assertTrue(work.part("field")!!.label.contains("optional"))

        val student = work.byId("work_job_college_student")!!
        assertEquals(null, student.whenRule.ageMax, "no student age cap (J3)")
        val offeredAt34 = OptionFit.fitting(work, emptySet(), age = 34, relationshipKind = "close friend")
        // Round 4, A-D2: the split choices are offered; the old combined ids stay legacy-only.
        assertTrue("work_job_college_student" in offeredAt34.map { it.id }, "a 34-year-old sees college options")
        assertTrue("work_job_weekend_work" in offeredAt34.map { it.id })
        assertTrue("work_job_weekend_tutor_only" in offeredAt34.map { it.id })
        assertTrue(listOf("work_job_student", "work_job_student_weekends", "work_job_weekend_tutor")
            .none { it in offeredAt34.map { o -> o.id } }, "obsolete combined wordings are never offered afresh")
        assertTrue(work.options.any { "care" in it.aka || "caregiver" in it.aka }, "care offered")
        assertTrue(work.options.any { "unemployed" in it.aka || "job hunting" in it.aka }, "looking for work offered")
        assertTrue(work.options.any { "career break" in it.aka || "gap year" in it.aka }, "time off offered")
        for (id in listOf("work_seniority_intern", "work_seniority_fresh_graduate", "work_seniority_apprentice")) {
            assertEquals(null, work.byId(id)!!.whenRule.ageMax, id)
        }
        assertTrue(OptionCatalog.searchLabel("work") == "Search work ideas")
        assertTrue("college" in OptionCatalog.searchHint("work"))
    }

    /** B4: quality additions across the catalogues (positive stress, per-interest depth, biography, home). */
    @Test fun catalogueQualityAdditionsArePresent() {
        val options = repoBehaviour().options
        val stress = options.getValue("personality")
        val positive = listOf("personality_stress_stays_calm", "personality_stress_rises", "personality_stress_asks_help",
            "personality_stress_small_steps", "personality_stress_keeps_light")
        for (id in positive) assertTrue(stress.byId(id) != null, "missing positive stress option $id")
        val mixed = setOf("personality_stress_shuts_down", "personality_stress_stays_calm")
        assertTrue(OptionFit.text(stress, mixed.toList()).contains("Under stress"), "difficult and positive combine")

        val interests = options.getValue("interests")
        // Round 4, A4/A-D2: the 32 authored specifics stay as separately visible details; the 30 authored
        // legacy depth meanings are restored for old profiles only and never offered afresh.
        assertEquals("Specific details", interests.part("depth")!!.label)
        val legacyDepth = interests.byId("interests_depth_deep")
        assertTrue(legacyDepth != null && legacyDepth.legacy, "the authored legacy depth meaning resolves for old profiles")
        assertEquals("When they get into something, they go deep.", legacyDepth.text)
        assertTrue(interests.options.none { it.id.startsWith(OptionInterest.LEGACY_PREFIX) },
            "no generated per-interest depth options are created on load")
        val depth = interests.options.filter { it.part == "depth" && !it.legacy }
        assertEquals(32, depth.size)
        assertEquals(30, interests.options.count { it.part == "depth" && it.legacy }, "30 authored legacy depth ids")
        assertTrue(depth.all { it.whenRule.needsAny.isNotEmpty() }, "every specific detail attaches to a picked interest")
        val guitar = OptionFit.fitting(interests, setOf("interests_music_guitar"), allOptions = options).map { it.id }
        assertTrue("interests_depth_guitar_weekly" in guitar, "picking guitar offers its own depth")
        val cricket = OptionFit.fitting(interests, setOf("interests_moving_cricket"), allOptions = options).map { it.id }
        assertTrue("interests_depth_cricket_weekends" in cricket)
        assertFalse("interests_depth_guitar_weekly" in cricket, "another interest's depth isn't offered")

        val bio = options.getValue("biography")
        val consequence = bio.options.filter { it.id.startsWith("biography_setback_") || it.id.startsWith("biography_proud_") }
            .count { "still" in it.text || "now " in it.text }
        assertTrue(consequence >= 10, "biography additions carry present consequences")
        assertTrue(bio.byId("biography_setback_retake_year") != null)

        val home = options.getValue("home")
        assertTrue(home.options.size >= 205)
        assertTrue(home.byId("home_pets_fish") != null && home.byId("home_inside_music_corner") != null)
    }

    /** B5: search matches label, aka and text; wording is per field. */
    @Test fun searchMatchesLabelAkaAndText() {
        val work = repoBehaviour().options.getValue("work")
        val accountant = work.byId("work_job_accountant")!!
        assertTrue(OptionFit.matches(accountant, "CA"), "aka matches")
        assertTrue(OptionFit.matches(accountant, "chartered"), "label matches")
        assertTrue(OptionFit.matches(accountant, "finance"), "text maps to finance")
        assertFalse(OptionFit.matches(accountant, "guitar"))
        assertTrue(OptionFit.matches(accountant, "  "), "blank matches everything")
        assertEquals("Search look ideas", OptionCatalog.searchLabel("appearance"))
        assertEquals("Search life ideas", OptionCatalog.searchLabel("biography"))
        assertTrue(OptionCatalog.searchLabel("interests").startsWith("Search interests ideas"))
    }

    /** B8: unknown pick ids survive a store round-trip unchanged and remain recoverable. */
    @Test fun unknownPickIdsSurviveAStoreRoundTrip() {
        val store = InMemoryStore()
        val b = repoBehaviour()
        val settings = UserSettings()
        val client = FakeClient { _, _ -> "" }
        fun newEngine() = CompanionEngine(store, Router(client, store, { b }, { settings }, FixedClock(0)),
            { b }, { settings }, FixedClock(0), kotlin.random.Random(5))
        val picks = mapOf(
            "work" to listOf("work_baker", "work_from_a_future_catalogue_427", "work_removed_id"),
            "appearance" to listOf("appearance_old_look_that_went_away", "appearance_hair_short_dark"),
        )
        val card = CharacterCard(name = "Mira", work = "college student and weekend tutor",
            appearance = "short dark hair", picks = picks)
        assertTrue(newEngine().saveCharacter(card))
        val loaded = newEngine().character()
        assertEquals(picks, loaded.picks, "every pick id, known or unknown, is kept exactly")
        assertEquals("college student and weekend tutor", loaded.work, "prose is kept too")
        val text = OptionFit.text(b.options.getValue("work"), picks.getValue("work"))
        assertTrue(text.isNotBlank(), "known picks still produce text")
        assertFalse("future_catalogue" in text, "unknown ids are skipped in text, never dropped from picks")
        assertEquals(picks, store.get(CompanionEngine.KEY_CHARACTER)?.let {
            lenientJson.decodeFromString(CharacterCard.serializer(), it).picks
        })
    }

    @Test fun narrowedChecksMatchFullRulesIncludingBothFarDirections() {
        val b = repoBehaviour()
        val all = b.options
        val items = all.values.flatMap { it.options }
        val selected = OptionRules.possibleBlockers(items, all, b.optionRules)
        val expected = selected.flatMap { a ->
            selected.filter { other -> a.id < other.id && OptionRules.exclusive(a.id, other.id, all, b.optionRules) }
                .map { a.id to it.id }
        }
        assertTrue(expected.isNotEmpty())
        assertEquals(expected, OptionFit.pickedConflicts(items.map { it.id }.toSet(), all, b.optionRules))

        val source = items.first().copy(id = "source", far = listOf("out"))
        val targets = listOf(source.copy(id = "out", far = emptyList()),
            source.copy(id = "in", far = listOf("source")), source.copy(id = "other", far = emptyList()))
        val files = mapOf("a" to OptionFile("a", options = listOf(source)), "b" to OptionFile("b", options = targets))
        val hints = OptionRules.FarHints(listOf(source), files)
        assertEquals(listOf(true, true, false), targets.map { hints.matches(it) })
        assertFalse(OptionRules.FarHints(emptyList(), files).matches(targets.first()))
    }

    @Test fun wholeFormWith150PicksOpensWithin500ms() {
        val all = repoBehaviour().options
        val ids = all.getValue("interests").options.take(150).map { it.id }
        val card = CharacterCard(picks = mapOf("interests" to ids))
        val picked = ids.toSet()
        assertEquals(150, picked.size)
        val fields = listOf("work", "appearance", "personality", "values", "interests",
            "biography", "home", "family", "friends")
        val started = System.nanoTime()
        for (field in fields) {
            val file = all.getValue(field)
            // Exercise even the unshared workload so the core bound is independent of Compose reuse.
            Facts.contradictions(card, all)
            val visit = PickerVisit.start(file, all, card.picks, null, "")
            visit.withNewEligible(file, all, card.picks, null, "")
            OptionFit.conflicts(file, picked, allOptions = all)
        }
        val elapsed = (System.nanoTime() - started) / 1_000_000
        println("Whole form: ${elapsed}ms")
        assertTrue(elapsed < 500, "Whole form took ${elapsed}ms")
    }

    @Test fun largePickConflictCheckCompletesWithinFiveSeconds() {
        val options = repoBehaviour().options
        val picks = options.getValue("interests").options.take(150).map { it.id }.toSet()
        assertEquals(150, picks.size)
        val started = System.nanoTime()
        OptionFit.pickedConflicts(picks, options)
        OptionFit.fitting(options.getValue("interests"), picks, allOptions = options)
        val card = CharacterCard(picks = mapOf("interests" to picks.toList()))
        repeat(50) { Facts.contradictions(card, options) }
        val elapsedMs = (System.nanoTime() - started) / 1_000_000
        assertTrue(elapsedMs < 5_000, "150-pick conflict, fitting and repeated fact checks took ${elapsedMs}ms")
    }
}
