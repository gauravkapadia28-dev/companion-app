package com.companionapp.core

import com.companionapp.core.SuggestionPreview.preview
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class SuggestionPreviewTest {
    @Test
    fun previewRespectsSelectionBoundariesAndValidation() {
        val original = "x foo foo y"

        assertEquals(
            "x barfoo y",
            preview(original, 2, 6, "bar", original)
        )
        assertEquals(
            "x foo bar y",
            preview(original, 6, 9, "bar", original)
        )
        assertNull(preview(original, 2, 6, "   ", original))
        assertNull(preview(original, 2, 6, "bar", "x foo bar y"))
        assertNull(preview(original, -1, 3, "bar", original))
        assertNull(preview(original, 2, 99, "bar", original))

        val emoji = "a😀b"
        assertNull(preview(emoji, 1, 2, "bar", emoji))
        assertNull(preview(emoji, 2, 3, "bar", emoji))

        assertEquals(
            "x barfoo y",
            preview(original, 6, 2, "bar", original)
        )
    }

    @Test
    fun previewHandlesStaleAndUnsafeRangesButAppliesValidEdits() {
        assertNull(preview("abcde", 1, 3, "XY", "abcXe"))
        assertNull(preview("abc", -1, 2, "X", "abc"))
        assertNull(preview("abc", 1, 1, "X", "abc"))
        assertNull(preview("abc", 1, 4, "X", "abc"))
        assertNull(preview("abc", 0, 1, "   ", "abc"))
        assertNull(preview("a\uD83D\uDE00b", 2, 3, "X", "a\uD83D\uDE00b"))
        assertEquals("aXYde", preview("abcde", 1, 3, "XY", "abcde"))
        assertEquals("aXYde", preview("abcde", 3, 1, "XY", "abcde"))
        assertEquals("aZc", preview("abc", 1, 2, "Z", "abc"))
    }
}
