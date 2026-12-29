package com.companionapp.core

import com.companionapp.core.SuggestionPreview.listPreview
import com.companionapp.core.SuggestionPreview.preview
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class SuggestionPreviewTest {
    @Test fun insertUsesUtf16CaretAndRejectsStaleOrSplitText() {
        val text = "A😀B"
        fun at(offset: Int) = SuggestionPreview.insert(text, offset, "!", text)
        assertEquals("!A😀B", at(0))
        assertEquals("A!😀B", at(1))
        assertNull(at(2))
        assertEquals("A😀!B", at(3))
        assertEquals("A😀B!", at(4))
        assertNull(at(5))
        assertNull(SuggestionPreview.insert(text, 3, "!", "A😀xB"))
        assertEquals("A😀x!B", SuggestionPreview.insert("A😀xB", 4, "!", "A😀xB"))
    }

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

    @Test
    fun listPreviewReplacesAndAppends() {
        val value = " a , ,a\t,  a  "
        assertEquals(" a , ,second\t,  a  ", listPreview(value, 1, " second "))
        assertNull(listPreview(value, -1, "second"))
        assertNull(listPreview(value, 3, "second"))
        assertEquals("x", listPreview(" \t ", null, " x "))
        assertEquals(" a, x", listPreview(" a,  ", null, " x "))
        assertEquals("a,b \t, x", listPreview("a,b \t", null, " x "))
        assertNull(listPreview("a", null, "x,y"))
        assertNull(listPreview("a", null, "   "))
    }

    @Test
    fun listPreviewAppendsAndRejectsInvalidIdeas() {
        assertEquals("alpha, beta, gamma", listPreview("alpha, beta", null, " gamma "))
        assertEquals("gamma", listPreview("   ", null, " gamma "))
        assertEquals("alpha, gamma", listPreview("alpha,   ", null, "gamma"))
        assertNull(listPreview("alpha", null, "   "))
        assertNull(listPreview("alpha", null, "gamma, delta"))
    }
}
