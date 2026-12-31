package com.companionapp.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull

class BioPassageRegressionTest {
    @Test
    fun bookmarkFindsTrimmedWordAfterEmojiAndTabAcrossShiftedOffsetsAndRemoval() {
        val document = "😀\t  target  tail"
        val handle = assertNotNull(BioPassages.selected(document, 3, 13))
        assertEquals(PassageState.Found(5, 11), BioPassages.resolve(document, handle))

        val prefixed = "🚀$document"
        assertEquals(PassageState.Found(7, 13), BioPassages.resolve(prefixed, handle))

        assertEquals(
            PassageState.Gone,
            BioPassages.resolve(prefixed.replace("target", ""), handle),
        )
    }

    @Test
    fun bookmarkRequiresBothOverlapsThenMovesToUniqueHit() {
        val handle = assertNotNull(BioPassages.selected("canary", 1, 4))
        assertEquals(
            PassageState.Ambiguous(listOf(PassageState.Found(1, 4), PassageState.Found(3, 6))),
            BioPassages.resolve("banana", handle)
        )
        assertEquals(
            PassageState.Found(4, 7),
            BioPassages.resolve("bandana", handle)
        )
        assertEquals(
            PassageState.Gone,
            BioPassages.resolve("bandit", handle)
        )
    }

    @Test
    fun explicitSecondXIsInvalidatedByEitherDeletion() {
        val copy = "a b c d e f X g h i j k l"
        val original = "$copy $copy"
        val handle = assertNotNull(BioPassages.selected(original, 38, 39))

        assertEquals(PassageState.Found(38, 39), BioPassages.resolve(original, handle))
        assertEquals(
            PassageState.Ambiguous(listOf(PassageState.Found(12, 13))),
            BioPassages.resolve(copy, handle)
        )
        assertEquals(PassageState.Gone, BioPassages.resolve("", handle))
    }
}
