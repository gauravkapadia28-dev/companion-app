package com.companionapp.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ReactionsTest {
    private val store = InMemoryStore()
    private val reactions = Reactions(store)

    @Test fun onePerSidePerMessage() {
        reactions.set(1, Role.USER, "😂", 100)
        reactions.set(1, Role.COMPANION, "❤️", 200)
        reactions.set(1, Role.USER, "🔥", 300)
        val on = reactions.on(1, 1_000)
        assertEquals(2, on.size, "one per side")
        assertEquals("🔥", on.first { it.role == "user" }.emoji, "the second set replaces the first")
        assertEquals("❤️", on.first { it.role == "companion" }.emoji)
    }

    @Test fun remove() {
        reactions.set(1, Role.USER, "😂", 100)
        reactions.remove(1, Role.USER)
        assertTrue(reactions.on(1, 1_000).isEmpty())
    }

    @Test fun onHidesFuture() {
        reactions.set(1, Role.COMPANION, "😂", 100)
        assertTrue(reactions.on(1, 50).isEmpty(), "not yet happened")
        assertEquals(1, reactions.on(1, 100).size, "visible at its time")
    }

    @Test fun deleteForCascades() {
        reactions.set(1, Role.USER, "😂", 100)
        reactions.set(2, Role.COMPANION, "❤️", 100)
        reactions.set(3, Role.USER, "🔥", 100)
        reactions.setReplyTo(1, 2)
        reactions.setReplyTo(2, 3)
        reactions.setReplyTo(3, 1)
        reactions.deleteFor(listOf(1, 2))
        assertTrue(reactions.on(1, 1_000).isEmpty())
        assertTrue(reactions.on(2, 1_000).isEmpty())
        assertEquals(1, reactions.on(3, 1_000).size, "3 is untouched")
        assertNull(reactions.replyTo(1), "source deleted")
        assertNull(reactions.replyTo(2), "source deleted")
        assertNull(reactions.replyTo(3), "target deleted")
    }

    @Test fun singleEmojiTakesAFlagAFamilyOrASkinToneAndRefusesTwoOrText() {
        assertTrue(isSingleEmoji("🇮🇳"), "a flag is one emoji")
        assertTrue(isSingleEmoji("👨‍👩‍👧‍👦"), "a family is one emoji")
        assertTrue(isSingleEmoji("👍🏽"), "a skin-tone emoji is one")
        assertTrue(isSingleEmoji("❤️"), "a heart with its variation selector is one")
        assertTrue(isSingleEmoji(" 😂 "), "spaces around it are fine")
        assertTrue(isSingleEmoji("1\uFE0F\u20E3"), "a keycap is one emoji")
        assertTrue(isSingleEmoji("\u00A9\uFE0F"), "a symbol shown as an emoji is one")
        assertTrue(isSingleEmoji("\u2194\uFE0F"), "an arrow shown as an emoji is one")
        kotlin.test.assertFalse(isSingleEmoji("12"), "plain digits are not an emoji")
        assertFalse(isSingleEmoji("😭😭"), "two emoji are refused")
        assertFalse(isSingleEmoji("🇮🇳🇮🇳"), "two flags are two emoji")
        assertFalse(isSingleEmoji("hello"), "plain text is refused")
        assertFalse(isSingleEmoji("a"), "a single letter is not an emoji")
        assertFalse(isSingleEmoji(""))
        assertFalse(isSingleEmoji("   "))
    }
}
