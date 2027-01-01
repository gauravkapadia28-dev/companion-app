package com.companionapp.core

import kotlinx.coroutines.test.runTest
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Round 4, A4: the eight non-work catalogues are worth using. Central selection rules, per-interest
 * frequency replacing generated depth, the 11 narrow splits, approved exceptions/exclusions, the
 * qualifying lines and atomic catalogue fallback validation, checked against the Mistral appendices.
 */
class OptionDetailsTest {
    private val behaviour = repoBehaviour()
    private val options = behaviour.options
    private val crossRules = behaviour.optionRules
    private val prep = listOf(File("../docs/round-4/prep"), File("docs/round-4/prep")).first { it.exists() }

    private fun tsv(name: String): List<Map<String, String>> {
        val lines = File(prep, name).readLines(Charsets.UTF_8).filter { it.isNotBlank() }
        val head = lines.first().split('\t')
        return lines.drop(1).map { line -> head.zip(line.split('\t')).toMap() }
    }

    private fun meaningRows(): List<Map<String, String>> =
        listOf("appearance", "personality", "values", "interests", "biography", "home", "family", "friends")
            .flatMap { tsv("A4-meaning-$it.tsv") }

    private fun fileOf(id: String): OptionFile? = options.values.firstOrNull { f -> f.byId(id) != null }

    @Test fun cataloguesLoadWithoutGeneratedDepthAndPassTheValidator() {
        val allIds = options.values.flatMap { f -> f.options.map { it.id } }.toSet()
        for ((field, file) in options) {
            assertEquals(emptyList(), OptionValidator.problems(file, field, allIds, allowedSets = emptySet()), field)
        }
        val interests = options.getValue("interests")
        assertTrue(interests.options.none { it.id.startsWith(OptionInterest.LEGACY_PREFIX) },
            "the 900 generated depth options are no longer created on load")
        assertEquals(300, interests.options.count { it.part != "depth" })
        assertEquals(32, interests.options.count { it.part == "depth" && !it.legacy }, "the 32 authored specifics stay")
        assertEquals(30, interests.options.count { it.part == "depth" && it.legacy }, "30 authored legacy depth ids")
    }

    @Test fun legacyDepthIdsResolveWithOldMeaningForEveryBaseInterest() {
        val interests = options.getValue("interests")
        val rows = tsv("A4-interest-depth.tsv")
        assertEquals(300, rows.size)
        for (row in rows) {
            val base = row.getValue("base_id")
            val baseOption = interests.byId(base)
            assertNotNull(baseOption, "$base is in the catalogue")
            assertEquals(OptionInterest.legacyIds(base), row.getValue("legacy_depth_ids").split(';'),
                "exact legacy depth ids for $base")
            for (id in OptionInterest.legacyIds(base)) {
                val item = OptionInterest.legacyItem(id, interests)
                assertNotNull(item, "$id resolves for an imported profile")
                assertEquals(base, OptionInterest.parseLegacy(id, interests)!!.first)
                assertTrue(item.label.length <= OptionValidator.LABEL_MAX && item.text.length <= OptionValidator.TEXT_MAX)
            }
            val sometimes = OptionInterest.legacyItem(OptionInterest.legacyId(base, "sometimes"), interests)!!
            assertTrue(sometimes.text.endsWith("They do it often."), "the old sometimes wording says often: ${sometimes.text}")
            assertTrue(sometimes.label.endsWith(" often"), "the old label keeps often: ${sometimes.label}")
            assertFalse(OptionInterest.frequencyFromLegacy(listOf(sometimes.id), base, interests) == OptionInterest.OCCASIONALLY,
                "old sometimes is never reinterpreted as Occasionally")
            assertEquals(OptionInterest.OFTEN_LEGACY,
                OptionInterest.frequencyFromLegacy(listOf(OptionInterest.legacyId(base, "sometimes")), base, interests))
            assertEquals(OptionInterest.WEEKLY,
                OptionInterest.frequencyFromLegacy(listOf(OptionInterest.legacyId(base, "weekly")), base, interests))
            assertEquals(OptionInterest.MOST_DAYS,
                OptionInterest.frequencyFromLegacy(listOf(OptionInterest.legacyId(base, "daily")), base, interests))
            // No invented preference for a base interest that has none.
            assertEquals(OptionInterest.UNSPECIFIED, OptionFit.frequencyOf(emptyMap(), emptyMap(), base, options))
        }
    }

    @Test fun frequencyChangeAndDeselectTouchOnlyThatInterestAndKeepSpecificDetails() {
        val interests = options.getValue("interests")
        val guitar = "interests_music_guitar"
        val baking = "interests_making_baking"
        val dawn = "interests_depth_birdwatching_dawn"
        val base = mapOf("interests" to listOf(guitar, baking, dawn))
        val weekly = OptionFit.setFrequency(base, emptyMap(), guitar, OptionInterest.WEEKLY, options)
        val mostDays = OptionFit.setFrequency(weekly.picks, weekly.frequency, guitar, OptionInterest.MOST_DAYS, options)
        assertEquals(OptionInterest.MOST_DAYS, mostDays.frequency[guitar], "Weekly -> Most days replaces")
        assertEquals(1, mostDays.frequency.keys.count { it == guitar })
        val both = OptionFit.setFrequency(mostDays.picks, mostDays.frequency, baking, OptionInterest.OCCASIONALLY, options)
        assertEquals(OptionInterest.MOST_DAYS, both.frequency[guitar], "another interest's frequency is independent")
        assertEquals(OptionInterest.OCCASIONALLY, both.frequency[baking])
        val text = OptionFit.text(interests, both.picks.getValue("interests"), all = options, frequency = both.frequency)
        assertTrue("do it most days" in text, "guitar frequency sentence is rendered: $text")
        assertTrue("now and then" in text, "baking frequency sentence is rendered: $text")
        assertTrue(dawn in both.picks.getValue("interests"), "a named legacy detail coexists with Weekly")
        assertTrue(interests.byId(dawn)!!.text.trim() in text)
        // Deselect removes the interest, its frequency and its generated ids; Undo restores both linked.
        val removed = OptionFit.removeInterest(both.picks, both.frequency, guitar, options)
        assertTrue(guitar !in removed.picks.getValue("interests"))
        assertTrue(guitar !in removed.frequency)
        assertEquals(OptionInterest.OCCASIONALLY, removed.frequency[baking], "another interest stays as it was")
        assertEquals(OptionInterest.MOST_DAYS, both.frequency[guitar], "the previous frequency is kept for Undo")
        val old = mapOf("interests" to listOf(guitar, OptionInterest.legacyId(guitar, "sometimes")))
        val edited = OptionFit.setFrequency(old, emptyMap(), guitar, OptionInterest.OCCASIONALLY, options)
        assertTrue(OptionInterest.legacyId(guitar, "sometimes") !in edited.picks.getValue("interests"),
            "editing frequency replaces the old generated id")
        assertEquals(OptionInterest.OCCASIONALLY, edited.frequency[guitar])
    }

    @Test fun narrowSplitsKeepOldAssertionsAndOfferExtraDetailSeparately() {
        val splits = meaningRows().filter { it["status"] == "SPLIT" }
        assertEquals(11, splits.map { it.getValue("id") }.distinct().size, "the 11 approved splits")
        for (row in splits) {
            val oldId = row.getValue("id")
            val primary = oldId + "_only"
            val file = fileOf(oldId) ?: error("$oldId is missing")
            val old = file.byId(oldId) ?: error("$oldId is missing")
            assertTrue(old.legacy, "$oldId keeps its old combined meaning for old profiles")
            assertEquals(row.getValue("old_text"), old.text, "$oldId keeps its original assertion")
            val narrow = file.byId(primary) ?: error("$primary is missing")
            assertFalse(narrow.legacy, "$primary is the visible narrow choice")
            assertEquals(row.getValue("new_primary_label"), narrow.label, "$primary label")
            val extra = row.getValue("extra_assertion")
            val details = file.options.filter { it.whenRule.needsAny == listOf(primary) }
            val omit = oldId == "family_parents_strict"
            if (omit) {
                assertTrue(details.isEmpty(), "the strict parents judgement is omitted from new choices")
                assertFalse("turned out fine" in narrow.text.lowercase())
            } else {
                val detail = details.singleOrNull() ?: error("one optional detail for $primary")
                assertEquals(extra, detail.label, "detail label for $primary")
                fun stems(s: String) = s.lowercase().replace(Regex("[^a-z ]"), "").split(" ")
                    .filter { it.length > 3 }.map { it.trimEnd('s') }
                assertTrue(stems(extra).any { it in stems(detail.text) }, "detail carries its assertion: $extra / ${detail.text}")
                assertTrue(detail.text.isNotBlank() && detail.text != narrow.text)
            }
            // Selecting the narrow choice never automatically asserts the optional detail.
            val picked = OptionFit.togglePick(emptyMap(), primary, options)
            assertEquals(listOf(primary), picked.getValue(file.field))
            if (!omit) {
                val detail = details.single()
                assertFalse(detail.id in picked.getValue(file.field), "detail is not automatic")
                assertTrue(detail.id in OptionFit.fitting(file, setOf(primary), allOptions = options).map { it.id },
                    "detail is offered once the narrow choice is picked")
                val withDetail = picked + (file.field to picked.getValue(file.field) + detail.id)
                assertEquals(listOf(primary), OptionFit.togglePick(withDetail, detail.id, options).getValue(file.field),
                    "detail is separately removable")
            }
            // The old combined wording is not offered unless it is already selected.
            assertFalse(oldId in OptionFit.fitting(file, emptySet(), allOptions = options).map { it.id })
            val hits = OptionSearch.results(file, emptyMap(), null, "close friend", old.label)
            assertTrue(hits.none { it.option.id == oldId }, "$oldId is hidden from search until selected")
            assertTrue(OptionSearch.results(file, mapOf(file.field to listOf(oldId)), null, "close friend", old.label)
                .any { it.option.id == oldId }, "$oldId stays visible in search when selected")
            if (oldId == "home_lives_alone") {
                assertTrue(OptionRules.exclusive("home_lives_alone_only", "home_with_partner", options))
            }
        }
    }

    @Test fun approvedPairsFollowTheCentralRulesInBothDirections() {
        val rows = tsv("A4-conflicts.tsv")
        assertEquals(89, rows.size, "the appendix covers 89 unique far pairs")
        val counts = rows.groupingBy { it.getValue("classification") }.eachCount()
        assertEquals(11, counts["COMPATIBLE"], "approved compatible pairs")
        assertEquals(27, counts["EXCLUSIVE"], "true exclusive pairs")
        assertEquals(1, counts["REVIEW"], "the one review pair")
        assertEquals(48, counts["DEFAULT"], "optional Do both apply? pairs")
        assertEquals(2, counts["NONE"], "removed bogus far edges with no relationship")
        for (row in rows) {
            val a = row.getValue("id_a")
            val b = row.getValue("id_b")
            val expected = OptionRules.Verdict.valueOf(row.getValue("classification"))
            assertEquals(expected, OptionRules.verdict(a, b, options, crossRules), "verdict for $a + $b")
            assertEquals(expected, OptionRules.verdict(b, a, options, crossRules), "verdict is resolved in both directions")
            val fa = fileOf(a) ?: error("$a is missing")
            val fb = fileOf(b) ?: error("$b is missing")
            val aLegacy = fa.byId(a)?.legacy == true
            val bLegacy = fb.byId(b)?.legacy == true
            val aOffered = a in OptionFit.fitting(fa, setOf(b), allOptions = options, crossRules = crossRules).map { it.id }
            val bOffered = b in OptionFit.fitting(fb, setOf(a), allOptions = options, crossRules = crossRules).map { it.id }
            when (expected) {
                OptionRules.Verdict.EXCLUSIVE -> {
                    assertFalse(aOffered, "$a is blocked with $b picked")
                    assertFalse(bOffered, "$b is blocked with $a picked")
                }
                else -> {
                    // A legacy combined wording is never offered afresh; its narrow form takes its place.
                    if (!aLegacy) assertTrue(aOffered, "$a stays offered with $b picked")
                    if (!bLegacy) assertTrue(bOffered, "$b stays offered with $a picked")
                }
            }
            if (expected != OptionRules.Verdict.EXCLUSIVE) {
                assertTrue(OptionFit.conflicts(fa, setOf(b), allOptions = options, crossRules = crossRules)
                    .none { it.option.id == a })
                assertTrue(OptionFit.conflicts(fb, setOf(a), allOptions = options, crossRules = crossRules)
                    .none { it.option.id == b })
            }
            if (expected == OptionRules.Verdict.COMPATIBLE) {
                assertTrue(OptionFit.pickedConflicts(setOf(a, b), options, crossRules).isEmpty())
                assertTrue(OptionFit.reviewPairs(setOf(a, b), options, crossRules).isEmpty(), "no warning or prompt for $a + $b")
            }
            if (expected == OptionRules.Verdict.DEFAULT || expected == OptionRules.Verdict.REVIEW) {
                assertTrue(OptionFit.reviewPairs(setOf(a, b), options, crossRules).any { setOf(it.first, it.second) == setOf(a, b) },
                    "optional Do both apply? prompt for $a + $b")
            }
        }
    }

    @Test fun everyRevealCandidateShowsItsFullAssertionAndSplitsDoNot() {
        val reveal = meaningRows().filter { it["status"] == "REVEAL" }.map { it.getValue("id") }.distinct()
        assertEquals(198, reveal.size, "unique REVEAL candidate ids")
        for (id in reveal) {
            val o = OptionRules.find(id, options) ?: error("$id is missing")
            assertTrue(o.qualify, "$id shows a qualifying line before the tap commits")
        }
        val splitIds = meaningRows().filter { it["status"] == "SPLIT" }.map { it.getValue("id") }.toSet()
        for (id in splitIds) {
            val item = fileOf(id)!!.byId(id)!!
            // Round 4, A-D2: legacy-combined rows the editorial table marks SHOW_FULL now show their stored
            // wording before selection; the non-legacy splits remain plain narrow choices.
            if (!item.legacy) assertEquals(false, item.qualify, "$id is split, not a hidden-assertion candidate")
        }
    }

    @Test fun styleOrderCapsFoldedGroupsAndAdditionsFollowTheBrief() {
        val appearance = options.getValue("appearance")
        assertEquals(listOf("hair_colour", "hair_length", "hair_texture", "hairstyle", "face", "eyes", "eyebrows",
            "style", "detail", "accessories", "colours", "carry", "build", "height", "skin_tone", "facial_hair"),
            appearance.parts.map { it.id }, "hair, face and eyes first; style and details next")
        for (part in listOf("height", "skin_tone", "hair_length")) assertEquals(1, appearance.part(part)!!.max, part)
        for (part in listOf("build", "eyebrows", "hair_texture", "hairstyle", "colours", "carry")) {
            assertEquals(0, appearance.part(part)!!.max, "$part allows multiple compatible choices")
        }
        assertTrue(appearance.part("facial_hair")!!.folded, "facial hair is under More details")
        assertFalse("facial_hair" in OptionRules.defaultParts(appearance, emptySet()).map { it.id },
            "a woman sees no beard question by default; nothing infers identity from names or pronouns")
        assertTrue("facial_hair" in OptionRules.defaultParts(appearance, setOf("appearance_facial_moustache")).map { it.id },
            "an imported moustache surfaces its group")
        assertEquals(false, appearance.byId("appearance_facial_moustache")!!.legacy, "imported moustache remains editable")
        assertTrue(OptionSearch.results(appearance, emptyMap(), null, "close friend", "beard").any { it.option.part == "facial_hair" },
            "searching beard reveals that section")
        val coexist = listOf("appearance_hairstyle_fringe", "appearance_hairstyle_curls_out", "appearance_hair_colour_bleached_ends",
            "appearance_hair_colour_silver_streak", "appearance_carry_quick_stride")
        for (id in coexist) {
            assertNotNull(appearance.byId(id), "$id exists")
            assertEquals(0, appearance.part(appearance.byId(id)!!.part)!!.max, "$id's group is multi-select")
        }
        assertTrue(OptionFit.pickedConflicts(coexist.toSet(), options).isEmpty(), "fringe, curls, roots, streaks and a stride coexist")

        val personality = options.getValue("personality")
        assertEquals(listOf("first_impression", "care", "stress", "habits", "contradictions", "best"),
            personality.parts.map { it.id }, "first impression -> care -> stress -> habits -> contradictions -> best")
        val stress = personality.options.filter { it.part == "stress" }
        assertEquals(listOf("personality_stress_makes_a_plan", "personality_stress_calls_a_friend", "personality_stress_walks",
            "personality_stress_asks_help", "personality_stress_small_steps", "personality_stress_quiet",
            "personality_stress_talks_fast", "personality_stress_overplans"), stress.take(8).map { it.id },
            "the first stress row mixes the approved choices")
        assertEquals(setOf("Regains balance", "Reaches out", "Withdraws", "Gets reactive"),
            stress.mapNotNull { it.group }.toSet(), "stress responses are grouped under the four headings")

        val values = options.getValue("values")
        val newValueLabels = setOf("Turns down overtime for family", "Saves for a career break",
            "Helps without lending money", "Won't take credit for others' work")
        for (label in newValueLabels) assertTrue(values.options.any { it.label == label }, "missing value choice: $label")
    }

    @Test fun lifeSoFarHomeFamilyAndFriendsFollowTheBrief() {
        val biography = options.getValue("biography")
        assertEquals(listOf("grew_up", "school", "first_job", "turning", "proud", "relationship", "setback"),
            biography.parts.map { it.id }, "biography groups in the approved order; Loss and setbacks last")
        assertTrue(biography.part("setback")!!.folded, "Loss and setbacks stays folded")
        assertEquals("Changes of direction", biography.part("turning")!!.label)
        assertTrue(biography.options.none { it.part == "moved" }, "a move belongs to Changes of direction")
        assertFalse("setback" in OptionRules.defaultParts(biography, emptySet()).map { it.id })
        for (label in listOf("Places they grew up", "Things they learned", "First responsibilities", "Changes of direction",
            "Small wins", "Relationships", "Loss and setbacks")) {
            assertTrue(biography.parts.any { it.label == label }, "missing biography group $label")
        }
        val early = setOf("Helped at the family shop after class", "Saved up for their first laptop",
            "Taught themselves to cook", "Changed courses after the first year", "Moved home to help",
            "Made a close friend on the commute", "Got their first paid tutoring student", "Built furniture they still use")
        for (label in early) assertTrue(biography.options.any { it.label == label }, "missing early life choice: $label")
        assertEquals(22, biography.byId("biography_moved_city_22")!!.whenRule.ageMin, "a move at 22 is ineligible before 22")
        assertTrue("biography_moved_city_22" !in OptionFit.fitting(biography, emptySet(), age = 20).map { it.id },
            "hide a move at 22 for a known age of 20")
        assertTrue("biography_moved_city_22" in OptionFit.fitting(biography, emptySet(), age = 22).map { it.id })
        assertTrue(biography.byId("biography_first_job_tutor")!!.legacy, "duplicate tutoring id stays only for old profiles")
        assertNotNull(OptionRules.find("biography_first_job_tutor", options), "either tutoring id still resolves on import")
        val visibleTutoring = OptionFit.fitting(biography, emptySet(), age = null).map { it.id }
            .filter { it in setOf("biography_first_job_tuition", "biography_first_job_tutor") }
        assertEquals(listOf("biography_first_job_tuition"), visibleTutoring, "duplicate tutoring ids show as one choice")

        val home = options.getValue("home")
        assertEquals(listOf("place", "with", "neighbourhood", "how_long", "inside", "pets"), home.parts.map { it.id })
        assertEquals(1, home.part("place")!!.max)
        assertEquals(0, home.part("with")!!.max)
        assertEquals(0, home.part("neighbourhood")!!.max)
        assertEquals(1, home.part("how_long")!!.max)
        assertEquals(0, home.part("inside")!!.max)
        assertEquals(0, home.part("pets")!!.max)
        assertTrue(OptionRules.exclusive("home_lives_alone_only", "home_with_younger_brother", options))
        val catHouse = setOf("home_with_parents", "home_with_younger_brother", "home_pets_cats")
        assertTrue(OptionFit.pickedConflicts(catHouse, options).isEmpty(), "parents plus younger brother works; a cat adds no human")
        assertTrue("live with" !in home.byId("home_pets_cats")!!.text.lowercase())

        val family = options.getValue("family")
        assertEquals(listOf("parents", "siblings", "extended", "close", "role", "obligations", "tension"),
            family.parts.map { it.id }, "people -> closeness -> roles -> obligations -> tensions")
        for (part in listOf("parents", "close", "role")) assertEquals(0, family.part(part)!!.max, "family.$part")
        assertTrue(family.options.any { it.label == "Chosen family" })
        val noContact = family.options.first { it.label == "No contact" }
        assertFalse("weekly call" in noContact.text.lowercase() || "calls" in noContact.text.lowercase(),
            "No contact never triggers invented weekly calls")
        val peaceAndFixes = OptionFit.fitting(family, setOf("family_role_peace"), allOptions = options).map { it.id }
        assertTrue("family_role_elder" in peaceAndFixes, "peacemaker and eldest can both be true")
        assertTrue("family_close_no_contact" in peaceAndFixes, "roles and contact choices coexist")

        val friends = options.getValue("friends")
        assertEquals(listOf("circle", "best", "kinds", "touch", "dynamic", "changed"), friends.parts.map { it.id })
        assertEquals(1, friends.part("circle")!!.max, "one current overall circle size")
        for (part in listOf("best", "touch", "dynamic", "changed")) assertEquals(0, friends.part(part)!!.max, "friends.$part")
        val touch = OptionFit.fitting(friends, setOf("friend_touch_weekly_meet"), allOptions = options).map { it.id }
        assertTrue("friend_touch_daily_group" in touch, "a monthly meet-up and a daily group chat coexist")
        assertTrue(OptionFit.pickedConflicts(setOf("friend_touch_weekly_meet", "friend_touch_daily_group"), options).isEmpty())
    }

    @Test fun preferNotToSayIsLocalNeverErasesHistoryAndExportsKeepSelections() {
        assertEquals(true, "family" in SuggestFields.empty(CharacterCard(name = "Mira")),
            "an unanswered topic is a completion reminder by default")
        val optedOut = CharacterCard(name = "Mira", preferNotToSay = listOf("family"))
        assertFalse("family" in SuggestFields.empty(optedOut), "Prefer not to say suppresses the reminder and fill suggestion")
        val existing = CharacterCard(name = "Mira", family = "Parents in Nagpur", preferNotToSay = listOf("family"))
        assertEquals("Parents in Nagpur", existing.family, "declining to add detail never deletes what is already there")
        assertFalse("Prefer not to say" in existing.family)
        val card = CharacterCard(
            name = "Mira",
            picks = mapOf(
                "interests" to listOf("interests_music_guitar"),
                "family" to listOf("family_close_no_contact"),
                "home" to listOf("home_lives_alone"),
            ),
            interestFrequency = mapOf("interests_music_guitar" to OptionInterest.WEEKLY),
            preferNotToSay = listOf("friends"),
        )
        val exported = CardExport.toV2(card)
        assertFalse("Prefer not to say" in exported.substringBefore("\"extensions\""),
            "the editor's privacy preference is never presented as the character's attitude")
        val back = CardExport.fromV2(exported)
        assertEquals(card.picks, back.picks, "selected-only picks survive export/re-import")
        assertEquals(card.interestFrequency, back.interestFrequency)
        assertEquals(card.preferNotToSay, back.preferNotToSay)
        // An old profile's generated depth id and combined wording are kept, never silently dropped.
        val legacyCard = CharacterCard(
            name = "Old profile",
            picks = mapOf(
                "interests" to listOf("interests_music_guitar", "interests_depth_auto_music_guitar_sometimes"),
                "home" to listOf("home_lives_alone"),
            ),
        )
        val legacyBack = CardExport.fromV2(CardExport.toV2(legacyCard))
        assertEquals(legacyCard.picks, legacyBack.picks)
        assertEquals("Lives alone", PickerActions.labelOf("home_lives_alone", options))
        assertTrue(OptionInterest.legacyItem("interests_depth_auto_music_guitar_sometimes", options.getValue("interests")) != null)
    }

    @Test fun syncValidatesTheAtomicActiveCatalogueSetWithBundledFallback() = runTest {
        val dir = listOf(File("../behaviour"), File("behaviour")).first { it.exists() }
        val bundled = dir.walkTopDown().filter { it.isFile }
            .associate { it.relativeTo(dir).path.replace(File.separatorChar, '/') to it.readText() }
        val v0 = bundled.getValue("VERSION").trim().toInt()
        val sync = BehaviourSync(InMemoryStore(), { bundled[it] }, FixedClock(0)) { null }
        val tag = "behaviour-v${v0 + 1}"
        fun release(change: (MutableMap<String, String>) -> Unit): MutableMap<String, String> {
            val f = bundled.toMutableMap()
            f["VERSION"] = "${v0 + 1}\n"
            change(f)
            return f
        }
        // A newly delivered partial catalogue: the omitted file falls back to the bundled copy and validates.
        val partial = release { it.remove("settings/options_home.json") }
        assertNull(sync.validate(partial, tag), "omitted optional catalogue uses the bundled fallback")
        // A reference valid only in the discarded old file must not pass: the candidate family file drops
        // family_parents_died (also stripped from its own references), while the bundled home fallback still
        // refers to it. The active set is candidate files plus bundled fallbacks.
        val broken = release { f ->
            f.remove("settings/options_home.json")
            val fam = lenientJson.decodeFromString(OptionFile.serializer(), f.getValue("settings/options_family.json"))
            val stripped = fam.copy(options = fam.options.filterNot { it.id == "family_parents_died" }.map { o ->
                o.copy(far = o.far.filter { it != "family_parents_died" }, near = o.near.filter { it != "family_parents_died" },
                    whenRule = o.whenRule.copy(needsAny = o.whenRule.needsAny.filter { it != "family_parents_died" }))
            })
            f["settings/options_family.json"] = lenientJson.encodeToString(OptionFile.serializer(), stripped)
        }
        val why = sync.validate(broken, tag)
        assertTrue(why != null && "is invalid" in why, "an old-file-only reference must not pass: $why")

        // A cached partial release runs with the bundled fallback, and rollback returns to the app's own copy.
        val store = InMemoryStore()
        val files = MapSerializer(String.serializer(), String.serializer())
        store.putRecord(BehaviourSync.K_RELEASE, tag, lenientJson.encodeToString(files, partial))
        store.put(BehaviourSync.KEY_STATE, lenientJson.encodeToString(SyncState.serializer(),
            SyncState(active = tag, switchedAt = 1L)))
        val running = BehaviourSync(store, { bundled[it] }, FixedClock(10L)) { null }
        assertEquals(bundled.getValue("settings/options_home.json").let { OptionCatalog.load { p -> if (p == "settings/options_home.json") it else null } }
                .getValue("home").options.map { o -> o.id },
            running.current().options.getValue("home").options.map { o -> o.id },
            "the cached partial release uses the bundled home catalogue")
        assertTrue("Rolled back" in running.rollBack("test"))
        assertNull(running.state().active)
        assertEquals(Behaviour.load { bundled[it] }.options.getValue("home").options.map { o -> o.id },
            running.current().options.getValue("home").options.map { o -> o.id })
    }
}
