package com.companionapp.core

import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/** B03.1: identity and revision survive moves, repeated labels and a fresh engine over the same store. */
class B03IdentityTest {
    private fun engine(store: InMemoryStore): CompanionEngine {
        val behaviour = repoBehaviour()
        val settings = UserSettings(slipOneIn = 0.0, pacing = false, outreach = false, web = false)
        val clock = FixedClock(0)
        return CompanionEngine(
            store,
            Router(FakeClient { _, _ -> "{}" }, store, { behaviour }, { settings }, clock),
            { behaviour }, { settings }, clock, Random(11),
        )
    }

    @Test fun supplementalMoveAndFieldRenameKeepTheExactEntryAcrossReopen() {
        val store = InMemoryStore()
        val original = CharacterCard(
            name = "Mira",
            additionalDetails = mapOf(
                "Keepsakes" to listOf(
                    SupplementalDetail("ad1", "same words", version = 2),
                    SupplementalDetail("ad2", "same words", version = 0),
                ),
                "Life Story" to listOf(SupplementalDetail("ad3", "unrelated")),
            ),
        )
        val engine = engine(store)
        assertTrue(engine.saveCharacter(original))

        val moved = SupplementalDetails.move(original, "Keepsakes", "Scrapbook", "ad1")
        assertEquals(3, moved.additionalDetails.getValue("Scrapbook").single { it.id == "ad1" }.version)
        assertEquals(0, moved.additionalDetails.getValue("Keepsakes").single { it.id == "ad2" }.version)
        assertEquals("Scrapbook" to moved.additionalDetails.getValue("Scrapbook").single { it.id == "ad1" },
            SupplementalDetails.find(moved, "ad1"))
        assertFailsWith<IllegalArgumentException> {
            SupplementalDetails.move(moved, "Life Story", "Scrapbook", "ad1")
        }

        val renamed = SupplementalDetails.renameTopic(moved, "Scrapbook", "Things she saves")
        assertFailsWith<IllegalArgumentException> {
            SupplementalDetails.renameTopic(renamed, "Things she saves", "Life Story")
        }
        assertTrue(engine.saveCharacter(renamed))

        val reopened = engine(store).character()
        assertTrue(reopened.additionalDetails.isEmpty(), "saved legacy details auto-migrate")
        assertTrue(reopened.profileFields.map { it.id }.containsAll(
            listOf("pf_supp_Keepsakes", "pf_supp_Life Story", "pf_supp_Things she saves"),
        ))
        val entries = reopened.profileEntries.associateBy { it.id }
        val movedEntry = entries.getValue("supp_Things she saves_ad1")
        assertEquals("same words", movedEntry.text)
        assertEquals(3, movedEntry.version)
        assertEquals("pf_supp_Things she saves", movedEntry.fieldId)
        assertEquals("same words", entries.getValue("supp_Keepsakes_ad2").text)
        assertEquals(0, entries.getValue("supp_Keepsakes_ad2").version)
        assertEquals("unrelated", entries.getValue("supp_Life Story_ad3").text)
        assertTrue(ProfileDetails.unfiled(reopened).isEmpty(), "migrated entries stay filed under their topic fields")
    }

    @Test fun repeatedWeekLabelsAreEditedAndMovedOnlyByIdAndSurviveReopen() {
        val store = InMemoryStore()
        val plan = WeekPlan(activities = listOf(
            WeekActivity("act_1", WeekKinds.JOB, "Bookshop", label = "Oak Leaf"),
            WeekActivity("act_2", WeekKinds.JOB, "Bookshop", label = "Campus"),
        ))
        val renamed = WeekEdit.rename(plan, "act_1", "Bookshop", "Oak Leaf renamed")
        assertEquals(1, renamed.activity("act_1")!!.version)
        assertEquals(0, renamed.activity("act_2")!!.version)
        assertEquals("Campus", renamed.activity("act_2")!!.label)

        val reordered = WeekEdit.moveUp(renamed, "act_2")
        assertEquals(listOf("act_2", "act_1"), reordered.activities.map { it.id })
        val withCustom = WeekEdit.addCustom(reordered, "act_1", "note", "Copper key")
        val editedCustom = WeekEdit.setCustom(withCustom, "act_1", "act_1_w1", "Pressed leaf")
        assertEquals(1, editedCustom.activity("act_1")!!.custom.single().version)
        assertEquals(3, editedCustom.activity("act_1")!!.version)
        assertEquals(0, editedCustom.activity("act_2")!!.version)

        val engine = engine(store)
        assertTrue(engine.saveCharacter(CharacterCard(name = "Mira", week = editedCustom)))
        val reopened = engine(store).character().week!!
        assertEquals(editedCustom, reopened)
        assertEquals(listOf("act_2", "act_1"), reopened.activities.map { it.id })
        assertEquals("Pressed leaf", reopened.activity("act_1")!!.custom.single().text)
        assertEquals("Campus", reopened.activity("act_2")!!.label)
    }

    @Test fun removedActivityCustomAndSideIdsAreNotReissued() {
        var plan = WeekPlan()
        plan = WeekEdit.addActivity(plan, WeekKinds.JOB, "One").first
        plan = WeekEdit.addActivity(plan, WeekKinds.JOB, "Two").first
        val removed = WeekEdit.removalPreview(plan, "act_2").plan
        plan = WeekEdit.addActivity(removed, WeekKinds.JOB, "Three").first
        assertEquals("act_3", plan.activities.last().id)

        plan = WeekEdit.addCustom(plan, "act_1", "note", "one")
        plan = WeekEdit.addCustom(plan, "act_1", "note", "two")
        plan = WeekEdit.removeCustom(plan, "act_1", "act_1_w2")
        plan = WeekEdit.addCustom(plan, "act_1", "note", "three")
        assertEquals("act_1_w3", plan.activity("act_1")!!.custom.last().id)

        fun side(id: String) = WeekSideDef(id, "group", id, id)
        var sides = WeekEdit.addSide(WeekPlan(), side("one"))
        sides = WeekEdit.addSide(sides, side("two"))
        sides = WeekEdit.removeSide(sides, "side_2")
        sides = WeekEdit.addSide(sides, side("three"))
        assertEquals("side_3", sides.also.last().instanceId)
    }

    @Test fun duplicateActivityIdentitiesAreRefusedBeforeImport() {
        val duplicate = WeekPlan(activities = listOf(
            WeekActivity("act_1", WeekKinds.JOB, "One"),
            WeekActivity("act_1", WeekKinds.JOB, "Two"),
        ))
        assertEquals(listOf("act_1"), WeekEdit.duplicateActivityIds(duplicate))
        val behaviour = repoBehaviour()
        val preview = CardImport.preview(
            CardExport.toV2(CharacterCard(name = "Mira", week = duplicate),
                options = behaviour.options, weekContent = behaviour.weekContent),
            behaviour.tags.tags,
        )
        assertFalse(preview.usable)
        assertTrue(preview.error.orEmpty().contains("activity"), preview.error)
        assertNotNull(preview.error)
    }
}
