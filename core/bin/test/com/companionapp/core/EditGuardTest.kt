package com.companionapp.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class EditGuardTest {
    @Test fun wordDiffMarksAReplacementAndKeepsPunctuation() {
        assertEquals(listOf('=' to "She", '=' to "likes", '-' to "tea.", '+' to "coffee."),
            TextDiff.words("She likes tea.", "She likes coffee."))
        assertEquals(listOf('=' to "She", '=' to "likes", '=' to "tea."),
            TextDiff.words("She likes tea.", "She likes tea."))
    }

    @Test fun sentencesKeepPunctuationAndSplitLines() {
        assertEquals(listOf("Really?!", "Yes.", "A new line", "Done!"),
            EditGuard.sentences(" Really?! Yes.\nA new line\r\nDone! "))
    }

    @Test fun onlyTheRequestedSentenceChanges() {
        val old = "She grew up in a little seaside town. She is a designer. She plays chess on Sundays."
        val proposal = "She was raised by the sea. She is a vet. She plays chess on Sundays."
        assertEquals("She grew up in a little seaside town. She is a vet. She plays chess on Sundays.",
            EditGuard.keepUntouched(old, proposal, "make her a vet instead of a designer"))
    }

    @Test fun unrelatedDeletionsAreRestoredAndAdditionsAreKept() {
        val old = "Collects postcards\nGrew up in Nagpur."
        val proposal = "Grew up in Nagpur.\nShe just adopted a cat."
        assertEquals("Collects postcards\nGrew up in Nagpur.\nShe just adopted a cat.",
            EditGuard.keepUntouched(old, proposal, "she just adopted a cat"))
    }

    @Test fun guardDropsNoOpsAndCapsByRelevanceWithStableTies() {
        val before = mapOf("city" to "Pune", "name" to "Riya", "work" to "Designer", "age" to "29", "pronouns" to "she/her")
        val proposal = linkedMapOf("city" to "Mumbai", "name" to "Mira", "work" to "Vet", "age" to "30", "pronouns" to "she/her")
        val (kept, notes) = EditGuard.guard(before, proposal, "replace the designer job", setOf("work"), 2)
        assertEquals(mapOf("city" to "Mumbai", "work" to "Vet"), kept)
        assertEquals(listOf("city", "work"), kept.keys.toList())
        assertEquals(2, notes.size)
        assertTrue(notes[0].startsWith("Left Name as it was:"))
        assertTrue(notes[1].startsWith("Left Age as it was:"))
    }
}
