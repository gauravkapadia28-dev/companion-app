package com.companionapp.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class HistoryTextTest {
    @Test fun oldFieldNamesReadInTheirNewPlaces() {
        assertEquals("Things they don't do", HistoryText.fieldLabel("neverList"))
        assertEquals("Things they don't do", HistoryText.fieldLabel("neverDo"))
        assertEquals("Words they never use", HistoryText.fieldLabel("neverWords"))
        assertEquals("Life so far", HistoryText.fieldLabel("biography"))
        assertEquals("Talks like", HistoryText.fieldLabel("relationshipKind"))
        assertEquals("something else", HistoryText.fieldLabel("something else"))
    }

    @Test fun historyLinesUseThePlainNames() {
        assertEquals("Things they don't do: babe never talk about my ex", HistoryText.line("neverList: babe\nnever talk about my ex"))
        assertEquals("Things they don't do changed", HistoryText.line("neverList changed"))
        assertEquals("Life so far: Grew up in Nashik.", HistoryText.line("biography: Grew up in Nashik."))
        assertEquals("Woke early.", HistoryText.line("Woke early."))
    }

    @Test fun knockOnEffectTargetsInPlainWords() {
        assertEquals("Their routine", HistoryText.effectTarget("routine"))
        assertEquals("Something in their past", HistoryText.effectTarget("shaping"))
        assertEquals("A sample message", HistoryText.effectTarget("sample"))
        assertEquals("Something to follow up", HistoryText.effectTarget("loop"))
        assertEquals("Their profile", HistoryText.effectTarget("profile"))
    }

    @Test fun whereAChangeCameFrom() {
        assertEquals("you", HistoryText.sourceLabel("studio"))
        assertEquals("Describe a change", HistoryText.sourceLabel("shaping"))
        assertEquals("the weekly review", HistoryText.sourceLabel("evolution"))
    }

    @Test fun whatUndoKept() {
        assertNull(HistoryText.skippedNote(emptySet()))
        assertEquals("Kept Things they don't do, because this field has changed shape.", HistoryText.skippedNote(setOf("neverList")))
        assertEquals("Kept City, Work, because these fields have changed shape.", HistoryText.skippedNote(setOf("work", "city")))
    }
}
