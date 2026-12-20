package com.companionapp.core

import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/**
 * Round 4, A-D2: the reviewed editorial catalogue and week corrections applied to the bundled data, checked
 * directly against the editorial catalogue and week TSV files. REVIEW rows stay untouched and legacy rows keep
 * their authored wording for old profiles only.
 */
class AD2EditorialTest {
    private val b = repoBehaviour()
    private val options = b.options
    private val content = b.weekContent
    private val dir = listOf(File("../docs/round-4/repairs/editorial"), File("docs/round-4/repairs/editorial")).first { it.exists() }

    private fun tsv(name: String): List<Map<String, String>> {
        val lines = File(dir, name).readLines(Charsets.UTF_8).filter { it.isNotBlank() }
        val head = lines.first().split('\t')
        return lines.drop(1).map { line -> head.zip(line.split('\t')).toMap() }
    }

    private val catalogueRows by lazy { tsv("catalogue.tsv") }
    private val weekRows by lazy { tsv("week.tsv") }
    private val caseRows by lazy { tsv("cases.tsv") }

    @Test fun verifiedLabelAndShowFullRowsAreAppliedAndReviewRowsStayUntouched() {
        val showFull = catalogueRows.filter { it["action"] == "SHOW_FULL" }
        assertEquals(751, showFull.size, "the reviewed SHOW_FULL batch")
        for (r in showFull) {
            val item = OptionRules.find(r.getValue("stable_id"), options) ?: error("missing ${r["stable_id"]}")
            assertTrue(item.qualify, "${r["stable_id"]} shows its stored assertion before selection")
            val expectedLabel = r.getValue("proposed_label").trim().ifBlank { r.getValue("original_label").trim() }
            if (r.getValue("proposed_label").trim() != r.getValue("original_label").trim())
                assertEquals(expectedLabel, item.label, "${r["stable_id"]} label")
            assertEquals(r.getValue("original_assertion"), item.text, "${r["stable_id"]} keeps its stored assertion")
        }
        val labels = catalogueRows.filter { it["action"] == "LABEL" }
        assertEquals(13, labels.size, "the reviewed LABEL batch")
        for (r in labels) {
            val item = OptionRules.find(r.getValue("stable_id"), options) ?: error("missing ${r["stable_id"]}")
            assertEquals(r.getValue("proposed_label").trim(), item.label, "${r["stable_id"]} label")
            assertEquals(r.getValue("original_assertion"), item.text, "${r["stable_id"]} assertion unchanged")
            if (r.getValue("qualifier").isNotBlank()) assertTrue(item.qualify, "${r["stable_id"]} shows the full assertion")
        }
        val review = catalogueRows.filter { it["action"] == "REVIEW" }
        assertEquals(103, review.size)
        for (r in review) {
            val item = OptionRules.find(r.getValue("stable_id"), options) ?: error("missing ${r["stable_id"]}")
            assertEquals(r.getValue("original_label").trim(), item.label, "${r["stable_id"]} REVIEW label untouched")
            assertEquals(r.getValue("original_assertion"), item.text, "${r["stable_id"]} REVIEW assertion untouched")
        }
    }

    @Test fun splitRowsKeepAuthoredLegacyMeaningsAndAddTestedNewIds() {
        val splits = catalogueRows.filter { it["action"] == "SPLIT" }
        assertEquals(8, splits.size)
        for (r in splits) {
            val oldId = r.getValue("stable_id")
            val old = OptionRules.find(oldId, options) ?: error("missing $oldId")
            assertTrue(old.legacy, "$oldId keeps its authored legacy meaning for old profiles")
            if (oldId == "work_job_student") {
                assertEquals("Still studying", old.label, "restored authored legacy label")
                assertEquals("They're still studying.", old.text, "restored authored legacy assertion")
            } else {
                assertEquals(r.getValue("original_label").trim(), old.label, "$oldId legacy label")
                assertEquals(r.getValue("original_assertion"), old.text, "$oldId legacy assertion")
            }
            val newId = r.getValue("new_id").trim()
            val fresh = OptionRules.find(newId, options) ?: error("missing new id $newId")
            assertFalse(fresh.legacy, "$newId is the visible new choice")
            assertEquals(r.getValue("proposed_label").trim(), fresh.label, "$newId label")
            assertEquals(r.getValue("new_assertion").trim(), fresh.text, "$newId assertion")
        }
        val work = options.getValue("work")
        val offered = OptionFit.fitting(work, emptySet(), age = 34, relationshipKind = "close friend").map { it.id }.toSet()
        for (r in splits) {
            assertFalse(r.getValue("stable_id") in offered, "${r["stable_id"]} is never offered afresh")
            assertTrue(r.getValue("new_id").trim() in offered, "${r["new_id"]} is offered")
        }
        assertTrue("still studying" in work.byId("work_job_student")!!.aka)
        assertFalse("still studying" in work.byId("work_job_college_student")!!.aka)
    }

    @Test fun authoredLegacyInterestDepthMeaningsResolveAndStayHidden() {
        val legacy = catalogueRows.filter { it["action"] == "LEGACY" }
        assertEquals(30, legacy.size, "the 30 authored legacy depth ids")
        val interests = options.getValue("interests")
        val offered = OptionFit.fitting(interests, setOf("interests_music_guitar"), allOptions = options).map { it.id }.toSet()
        for (r in legacy) {
            val id = r.getValue("stable_id")
            val item = interests.byId(id) ?: error("missing legacy $id")
            assertTrue(item.legacy, "$id is legacy-only")
            assertEquals(r.getValue("original_label").trim(), item.label, "$id authored label")
            assertEquals(r.getValue("original_assertion"), item.text, "$id authored assertion")
            assertFalse(id in offered, "$id is never offered afresh")
            assertTrue(item.text.trim() in OptionFit.text(interests, listOf(id), all = options), "$id renders for an old pick")
        }
        // Existing generated depth mappings still resolve with their old wording and are never offered.
        val prep = listOf(File("../docs/round-4/prep/A4-interest-depth.tsv"), File("docs/round-4/prep/A4-interest-depth.tsv")).first { it.exists() }
        val lines = prep.readLines(Charsets.UTF_8).filter { it.isNotBlank() }
        val head = lines.first().split('\t')
        var mapped = 0
        for (line in lines.drop(1)) {
            val row = head.zip(line.split('\t')).toMap()
            for (id in row.getValue("legacy_depth_ids").split(';')) {
                val item = OptionInterest.legacyItem(id, interests)
                assertNotNull(item, "$id resolves from the generated mapping")
                assertFalse(id in offered, "$id is not offered afresh")
                mapped++
            }
        }
        assertEquals(900, mapped, "all generated per-interest depth mappings still resolve")
    }

    @Test fun everyLegacyIdSurvivesOldEditUnrelatedFieldExportImport() {
        val legacyIds = options.flatMap { (field, file) -> file.options.filter { it.legacy }.map { field to it } }
        assertEquals(50, legacyIds.size, "all legacy catalogue ids collected")
        for ((field, item) in legacyIds) {
            val card = CharacterCard(name = "Mira", city = "Pune", picks = mapOf(field to listOf(item.id)))
            // Old -> edit an unrelated field -> export -> import.
            val edited = card.copy(city = "Mumbai")
            val back = CardExport.fromV2(CardExport.toV2(edited))
            assertEquals(listOf(item.id), back.picks[field].orEmpty(), "${item.id} survives export/import: field=$field")
            val resolved = OptionRules.find(back.picks[field]!!.single(), options)
            assertNotNull(resolved, "${item.id} still resolves after import")
            assertEquals(item.label, resolved.label, "${item.id} label unchanged")
            assertEquals(item.text, resolved.text, "${item.id} assertion unchanged")
            assertTrue(resolved.legacy, "${item.id} stays legacy")
        }
    }
}