package com.companionapp.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Round 4, A2.2: tag provenance sequences; removal restores only when no later manual edit intervened. */
class TagEffectSequenceTest {
    private val tags = repoBehaviour().tags.tags
    private val quick = tags.first { it.sets["replyPace"]?.content == "quick" }
    private val slow = tags.first { it.sets["replyPace"]?.content == "slow" }
    private val base = CharacterCard(name = "Mira") // replyPace defaults to steady, tags empty

    @Test fun manualEditAfterTagsKeepsTheManualValueThroughBothRemovals() {
        // steady -> quick tag -> slow tag -> manual patchy -> remove quick -> remove slow
        val step1 = applyTagSets(base.copy(tags = quick.label), listOf(quick.label), emptyList(), tags)
        assertEquals("quick", step1.card.replyPace)
        assertTrue("Reply pace \u00b7 Steady \u2192 Quick" in step1.effectLines, "concrete preview: ${step1.effectLines}")
        val step2 = applyTagSets(step1.card.copy(tags = "${quick.label}, ${slow.label}"), listOf(slow.label), emptyList(), tags, step1.ledger)
        assertEquals("slow", step2.card.replyPace)
        val manual = step2.card.copy(replyPace = "patchy")
        val step3 = applyTagSets(manual.copy(tags = slow.label), emptyList(), listOf(quick.label), tags, step2.ledger)
        assertEquals("patchy", step3.card.replyPace, "a later manual edit is never reset by a tag removal")
        assertTrue(step3.note.contains("edited after the tag"), "explains why: ${step3.note}")
        val step4 = applyTagSets(step3.card.copy(tags = ""), emptyList(), listOf(slow.label), tags, step3.ledger)
        assertEquals("patchy", step4.card.replyPace)
    }

    @Test fun withoutAManualEditRemovingTheWinnerRestoresThePreviousApplicableValue() {
        // steady -> quick tag -> slow tag -> remove slow => quick; then remove quick => steady
        val step1 = applyTagSets(base.copy(tags = quick.label), listOf(quick.label), emptyList(), tags)
        val step2 = applyTagSets(step1.card.copy(tags = "${quick.label}, ${slow.label}"), listOf(slow.label), emptyList(), tags, step1.ledger)
        assertEquals("slow", step2.card.replyPace)
        val step3 = applyTagSets(step2.card.copy(tags = quick.label), emptyList(), listOf(slow.label), tags, step2.ledger)
        assertEquals("quick", step3.card.replyPace)
        assertEquals(quick.label, step3.setBy["replyPace"], "the remaining tag is named as the source")
        assertTrue(step3.effectLines.any { it.startsWith("Reply pace") }, "preview shows the restore: ${step3.effectLines}")
        val step4 = applyTagSets(step3.card.copy(tags = ""), emptyList(), listOf(quick.label), tags, step3.ledger)
        assertEquals("steady", step4.card.replyPace, "with no tag left the owner's baseline returns")
        assertTrue(step4.setBy.isEmpty())
    }

    @Test fun removingANonWinningTagNeverResetsTheActiveWinner() {
        val step1 = applyTagSets(base.copy(tags = quick.label), listOf(quick.label), emptyList(), tags)
        val step2 = applyTagSets(step1.card.copy(tags = "${quick.label}, ${slow.label}"), listOf(slow.label), emptyList(), tags, step1.ledger)
        assertEquals("slow", step2.card.replyPace)
        val step3 = applyTagSets(step2.card.copy(tags = slow.label), emptyList(), listOf(quick.label), tags, step2.ledger)
        assertEquals("slow", step3.card.replyPace, "the winning tag still sets the pace")
        assertEquals(slow.label, step3.setBy["replyPace"])
        assertTrue(step3.effectLines.isEmpty())
    }

    @Test fun provenanceIsKeptBesideTheCardAndSurvivesAStoreRoundTrip() {
        val store = InMemoryStore()
        val step1 = applyTagSets(base.copy(tags = quick.label), listOf(quick.label), emptyList(), tags)
        TagEffects.write(store, step1.ledger)
        val loaded = TagEffects.read(store)
        assertEquals(step1.ledger, loaded)
        assertEquals("quick", loaded.keys["replyPace"]?.current)
        assertEquals("steady", loaded.keys["replyPace"]?.baseline)
        assertEquals(quick.label, loaded.keys["replyPace"]?.applied?.single()?.tag)
        // The committed card itself carries no ledger field; provenance lives only in the store key.
        val encoded = lenientJson.encodeToString(CharacterCard.serializer(), step1.card)
        assertFalse("replyPace\"" in encoded && "TagLedger" in encoded)
        assertFalse("tagLedger" in encoded)
    }
}
