package com.companionapp.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/** Repair F-07, F-08, F-10, F-11, F-18: conflicts, per-interest depth, retired sets, work follow-ups, search and caps. */
class OptionQualityRepairTest {
    private val options = repoBehaviour().options
    private val allIds = options.values.flatMap { f -> f.options.map { it.id } }.toSet()

    @Test fun resolvingCrossFieldConflictsTouchesOnlyTheBlockingField() {
        val skills = listOf("interests_making_knitting", "interests_making_welding")
        val night = "work_setup_night_shifts"
        val picks = mapOf("work" to listOf(night), "interests" to skills)
        val removed = OptionFit.togglePick(picks, night, options)
        assertTrue(removed.getValue("work").isEmpty())
        assertEquals(skills, removed["interests"])
        assertEquals(picks, OptionFit.togglePick(removed, night, options))
    }

    @Test fun changingOrRemovingAnInterestCannotLeaveItsOldFrequencyInTheProfile() {
        // Round 4, A4: frequency is explicit per interest; changing it affects only that interest.
        val skill = "interests_music_guitar"
        val picks = mapOf("interests" to listOf("unknown", skill, "interests_depth_birdwatching_dawn"))
        val weekly = OptionFit.setFrequency(picks, emptyMap(), skill, OptionInterest.WEEKLY, options)
        assertTrue(skill in weekly.picks.getValue("interests"))
        assertEquals(OptionInterest.WEEKLY, weekly.frequency[skill])
        val changed = OptionFit.setFrequency(weekly.picks, weekly.frequency, skill, OptionInterest.MOST_DAYS, options)
        assertEquals(OptionInterest.MOST_DAYS, changed.frequency[skill])
        assertEquals(setOf(skill), changed.frequency.keys, "only one frequency per interest")
        val baking = OptionFit.setFrequency(changed.picks, changed.frequency, "interests_making_baking", OptionInterest.OCCASIONALLY, options)
        assertEquals(OptionInterest.MOST_DAYS, baking.frequency[skill], "another interest's frequency is independent")
        assertEquals(OptionInterest.OCCASIONALLY, baking.frequency["interests_making_baking"])
        // An old generated depth id is replaced by the new explicit frequency, never kept alongside.
        val old = mapOf("interests" to listOf(skill, "interests_depth_auto_music_guitar_sometimes"))
        val replaced = OptionFit.setFrequency(old, emptyMap(), skill, OptionInterest.WEEKLY, options)
        assertTrue("interests_depth_auto_music_guitar_sometimes" !in replaced.picks.getValue("interests"))
        assertEquals(OptionInterest.WEEKLY, replaced.frequency[skill])
        // Deselect removes the interest, its frequency and its generated ids; Undo restores the whole edit.
        val removed = OptionFit.removeInterest(baking.picks, baking.frequency, skill, options)
        assertTrue(skill !in removed.picks.getValue("interests"))
        assertTrue(skill !in removed.frequency)
        assertEquals(OptionInterest.MOST_DAYS, baking.frequency[skill], "the previous frequency stays for Undo")
        assertTrue("interests_depth_birdwatching_dawn" in removed.picks.getValue("interests"),
            "an authored specific detail is not a frequency variant; remove-together handles it separately")
        assertEquals(emptyList(), OptionValidator.problems(options.getValue("interests"), "interests", allIds, allowedSets = emptySet()))
    }

    @Test fun legacyInterestDepthResolvesWithItsOldMeaning() {
        val interests = options.getValue("interests")
        val old = "interests_depth_auto_music_guitar_sometimes"
        val item = OptionInterest.legacyItem(old, interests)
        assertNotNull(item, "the old generated id still resolves")
        assertTrue("often" in item.text.lowercase(), "the old sometimes wording said often: ${item.text}")
        assertEquals(OptionInterest.OFTEN_LEGACY, OptionInterest.frequencyFromLegacy(listOf(old), "interests_music_guitar", interests))
        assertEquals("Often (legacy)", OptionInterest.label(OptionInterest.OFTEN_LEGACY))
        val text = OptionFit.text(interests, listOf("interests_music_guitar", old), all = options)
        assertTrue(item.text.trim() in text, "an old generated pick is not silently dropped from prose")
        assertFalse("now and then" in text, "old sometimes is never reinterpreted as Occasionally")
        assertTrue(interests.options.count { it.part != "depth" } >= 300)
        // The 32 authored specifics still load and attach to their interests; 30 authored legacy depth
        // meanings from the historical source resolve for old profiles only (A-D2).
        assertEquals(32, interests.options.count { it.part == "depth" && !it.legacy })
        assertEquals(30, interests.options.count { it.part == "depth" && it.legacy })
        val pair = OptionFit.fitting(interests, setOf("interests_outdoors_birdwatching"), allOptions = options)
            .filter { it.part == "depth" }
        assertTrue(pair.any { it.id == "interests_depth_birdwatching_dawn" })
        assertTrue("interests_depth_birdwatching_dawn" !in OptionFit.fitting(interests, setOf("interests_music_guitar"), allOptions = options).map { it.id })
    }

    @Test fun conflictsAreExplainedInBothDirectionsAndReCheckAfterRemoval() {
        val home = options.getValue("home")
        val blockedForward = OptionFit.conflicts(home, setOf("home_lives_alone_only"), allOptions = options)
            .firstOrNull { it.option.id == "home_with_partner" }
        assertNotNull(blockedForward, "home_with_partner is listed as conflicting, not silently missing")
        assertEquals(listOf("home_lives_alone_only"), blockedForward.blocking)
        assertFalse("home_with_partner" in OptionFit.fitting(home, setOf("home_lives_alone_only"), allOptions = options).map { it.id })
        val blockedReverse = OptionFit.conflicts(home, setOf("home_with_partner"), allOptions = options)
            .firstOrNull { it.option.id == "home_lives_alone_only" }
        assertNotNull(blockedReverse, "conflict works both ways round")
        assertTrue("home_with_partner" in blockedReverse.blocking)
        // Round 4, A4: night shifts and young kids are an approved compatible pair, never a warning.
        val compatible = OptionFit.conflicts(home, setOf("work_setup_night_shifts"), allOptions = options)
            .firstOrNull { it.option.id == "home_with_young_kids_only" }
        assertEquals(null, compatible, "approved compatible pairs carry no warning")
        assertTrue("home_with_young_kids_only" in OptionFit.fitting(home, setOf("work_setup_night_shifts"), allOptions = options).map { it.id })
        // Removing the blocking pick makes the option offerable again (no silent rewrite happened before).
        assertTrue("home_with_partner" in OptionFit.fitting(home, emptySet(), allOptions = options).map { it.id })
        // A stored/imported exclusive pair is detectable for an explicit warning; a compatible pair is not.
        val stored = OptionFit.pickedConflicts(setOf("home_lives_alone_only", "home_with_partner"), options)
        assertTrue(stored.any { setOf(it.first, it.second) == setOf("home_lives_alone_only", "home_with_partner") })
        assertTrue(OptionFit.pickedConflicts(setOf("family_big_joint", "home_lives_alone_only"), options).isEmpty())
        assertTrue(OptionFit.reviewPairs(setOf("home_inside_spare", "home_inside_plants"), options).isEmpty())
    }

    @Test fun workFollowUpIsConditionalAndDeadOptionSetsAreRetired() {
        val work = options.getValue("work")
        val fieldIds = work.options.filter { it.part == "field" }.map { it.id }.toSet()
        assertTrue(work.options.filter { it.part == "job" }.none { o -> o.near.any { it in fieldIds } },
            "no job option promotes an industry follow-up")
        assertEquals(setOf("setup"), OptionCatalog.hiddenParts("work"))
        assertEquals(setOf("setup"), OptionCatalog.hiddenParts("work", work, emptySet(), ""),
            "industry stays optional when nothing covers it")
        assertEquals(setOf("setup", "field"), OptionCatalog.hiddenParts("work", work, setOf("work_job_accountant"), ""),
            "a chosen role covers the industry follow-up")
        assertEquals(setOf("setup", "field"), OptionCatalog.hiddenParts("work", work, emptySet(), "They work as a chef."),
            "prose already covering their work covers the industry follow-up")
        val afterJob = OptionFit.fitting(work, setOf("work_job_accountant"), allOptions = mapOf("work" to work))
        assertTrue(afterJob.any { it.part == "workplace" } && afterJob.any { it.part == "seniority" },
            "relevant missing details are still offered")
        // F-10: dead option sets are retired from the data and rejected by the validator.
        assertTrue(work.options.all { it.sets.isEmpty() }, "no option sets remain")
        assertEquals(emptyList(), OptionValidator.problems(work, "work", allIds, allowedSets = emptySet()))
        // F-11: the single routine-hours step adapts its labels for students and non-workers.
        val student = WorkHoursCopy.forCard(CharacterCard(picks = mapOf("work" to listOf("work_job_student"))))
        assertTrue("College" in student.daysLabel, student.daysLabel)
        assertTrue("study" in student.note.lowercase())
        val nonWorker = WorkHoursCopy.forCard(CharacterCard())
        assertTrue("Work or study" in nonWorker.daysLabel, nonWorker.daysLabel)
        val worker = WorkHoursCopy.forCard(CharacterCard(work = "They work as an accountant."))
        assertEquals("Work days", worker.daysLabel)
    }

    @Test fun multiwordSearchIsOrderIndependentAndMatchesHyphenatedLabels() {
        val work = options.getValue("work")
        val night = work.byId("work_setup_night_shifts")!!
        assertTrue(OptionFit.matches(night, "night shifts"))
        assertTrue(OptionFit.matches(night, "shifts night"), "word order does not matter")
        assertTrue(OptionFit.matches(work.byId("work_job_accountant")!!, "CA"), "aka still matches")
        val hyphen = OptionItem("x", "p", "Night-shift worker", "They work nights.")
        assertTrue(OptionFit.matches(hyphen, "night shifts"), "hyphenated labels match multi-word queries")
        assertFalse(OptionFit.matches(night, "guitar"))
        assertTrue(OptionFit.matches(night, "   "), "blank matches everything")
    }

    @Test fun omittedPicksReportsShortSummaryOmissionsAndAppearanceCapsAreRemoved() {
        val bio = options.getValue("biography")
        val ids = listOf("biography_setback_retake_year")
        val omitted = OptionFit.omittedPicks(bio, ids, "They study at college.")
        assertEquals(1, omitted.size, "a short summary that leaves the pick out is reported")
        assertEquals("biography_setback_retake_year", omitted.single().id)
        assertTrue(OptionFit.omittedPicks(bio, ids, "Repeated a college year; now asks for help early.").isEmpty(),
            "a summary that carries the fact is not flagged")
        val appearance = options.getValue("appearance")
        for (id in listOf("detail", "style", "accessories")) {
            assertEquals(0, appearance.part(id)!!.max, "$id is combinable without an artificial cap")
        }
        assertEquals(1, appearance.part("hair_length")!!.max, "genuine exclusive choice keeps max 1")
    }
}
