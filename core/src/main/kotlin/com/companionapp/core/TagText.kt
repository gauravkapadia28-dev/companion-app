package com.companionapp.core

import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Plain words for what tags set: the line under a picked tag, the values Check what this changes lists,
 * the tag named under a value on How they text, and the plain share for the emoji slider.
 */
object TagText {
    /** "about 1 in 4 messages" for a share, "never" for none and "every message" for all. */
    fun shareText(rate: Double): String {
        if (rate <= 0.005) return "never"
        if (rate >= 0.995) return "every message"
        val n = (1.0 / rate).roundToInt().coerceAtLeast(2)
        return "about 1 in $n messages"
    }

    private fun cap(s: String) = s.trim().replaceFirstChar { it.uppercaseChar() }

    /** "2 hours later", "90 minutes earlier": how far a sleep shift moves the hours. */
    fun shiftWord(minutes: Int): String {
        val m = abs(minutes)
        val size = if (m % 60 == 0) "${m / 60} hour" + (if (m / 60 == 1) "" else "s") else "$m minutes"
        return if (minutes < 0) "$size earlier" else "$size later"
    }

    /** The plain word for a value of one of the keys a tag sets. */
    fun valueWord(key: String, value: String): String = when (key) {
        "replyPace", "textsFirst", "usualMood" -> cap(value)
        "fixTypos" -> if (value.trim().lowercase() == "off") "Off" else "On"
        "emojiRate" -> shareText(value.toDoubleOrNull() ?: 0.0)
        "usualWordsMax" -> "$value words"
        "sleepShift" -> shiftWord(value.toIntOrNull() ?: 0)
        "phoneAway" -> if (value.trim() == "evening") "Away in the evenings" else "Away on some evenings and commutes"
        else -> value
    }

    private fun word(key: String, v: JsonPrimitive): String = when (key) {
        "emojiRate" -> shareText(v.doubleOrNull ?: 0.0)
        "usualWordsMax" -> valueWord(key, (v.intOrNull ?: 0).toString())
        "sleepShift" -> shiftWord(v.intOrNull ?: 0)
        "phoneAway" -> valueWord(key, v.content.trim())
        else -> valueWord(key, v.content.trim())
    }

    /** "Night owl sets: reply pace Quick; wakes and sleeps 2 hours later." Blank when the tag sets nothing. */
    fun setsLine(tag: Tag): String {
        val parts = SET_ORDER.mapNotNull { key ->
            val v = tag.sets[key] ?: return@mapNotNull null
            when (key) {
                "replyPace" -> "reply pace ${word(key, v)}"
                "textsFirst" -> "texts first ${word(key, v)}"
                "fixTypos" -> "fixes their own typos ${word(key, v)}"
                "usualMood" -> "usual mood ${word(key, v)}"
                "emojiRate" -> "emoji ${word(key, v)}"
                "usualWordsMax" -> "at most ${word(key, v)} a message"
                "sleepShift" -> "wakes and sleeps ${word(key, v)}"
                "phoneAway" -> "phone ${word(key, v).lowercase()}"
                else -> null
            }
        }
        if (parts.isEmpty()) return ""
        return cap(tag.label) + " sets: " + parts.joinToString("; ") + "."
    }

    /** One line per picked tag that sets something: what picking it has set. */
    fun pickedLines(card: CharacterCard, tags: List<Tag>): List<String> {
        val byLabel = tags.associateBy { it.label.trim().lowercase() }
        return card.tags.split(',').map { it.trim() }.filter { it.isNotEmpty() }.distinctBy { it.lowercase() }
            .mapNotNull { byLabel[it.lowercase()] }.map { setsLine(it) }.filter { it.isNotBlank() }
    }

    /**
     * The picked tag that sets [key] on [card], or null. When [ledger] is supplied, attribution reflects accepted
     * provenance only and clears automatically when the user overrides the value or kept the tag without its change.
     */
    fun tagSetting(card: CharacterCard, key: String, tags: List<Tag>, ledger: TagLedger? = null): String? {
        if (ledger != null) {
            val state = ledger.keys[key] ?: return null
            if (TagEffects.value(card, key) != state.current) return null
            return state.applied.lastOrNull()?.tag
        }
        val byLabel = tags.associateBy { it.label.trim().lowercase() }
        var found: String? = null
        for (label in card.tags.split(',').map { it.trim() }.filter { it.isNotEmpty() }) {
            val t = byLabel[label.lowercase()] ?: continue
            if (key in t.sets) found = t.label
        }
        return found
    }

    /**
     * The lines Check what this changes shows for the card fields a tag pick set: "Reply pace: Steady → Quick
     * (set by Night owl)". Only keys in [setBy] are listed, in a fixed order.
     */
    fun valueLines(before: CharacterCard, after: CharacterCard, setBy: Map<String, String>): List<String> =
        SET_ORDER.filter { it in CARD_KEYS && it in setBy }.mapNotNull { key ->
            val old = cardValue(before, key)
            val new = cardValue(after, key)
            if (old == new) return@mapNotNull null
            "${LABELS[key]}: ${valueWord(key, old)} \u2192 ${valueWord(key, new)} (set by ${setBy[key]})"
        }

    private fun cardValue(c: CharacterCard, key: String): String = when (key) {
        "replyPace" -> c.replyPace.ifBlank { "steady" }
        "textsFirst" -> c.textsFirst.ifBlank { "sometimes" }
        "fixTypos" -> c.fixTypos.ifBlank { "on" }
        "usualMood" -> c.usualMood.ifBlank { "even" }
        "emojiRate" -> c.voice.emojiRate.toString()
        "usualWordsMax" -> c.voice.usualWordsMax.toString()
        else -> ""
    }

    /** The keys a tag may set, in the order the check screen lists them. */
    val SET_ORDER = listOf("replyPace", "textsFirst", "fixTypos", "usualMood", "emojiRate", "usualWordsMax", "sleepShift", "phoneAway")
    private val CARD_KEYS = setOf("replyPace", "textsFirst", "fixTypos", "usualMood", "emojiRate", "usualWordsMax")
    private val LABELS = mapOf(
        "replyPace" to "Reply pace", "textsFirst" to "Texts first", "fixTypos" to "Fixes their own typos",
        "usualMood" to "Usual mood", "emojiRate" to "Emoji", "usualWordsMax" to "Usual words per message, most",
    )
}
