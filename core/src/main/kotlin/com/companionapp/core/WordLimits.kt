package com.companionapp.core

/**
 * The person's firm limits: what it must never call them ([CharacterCard.neverCallMe]) and words it must never
 * use at all ([CharacterCard.neverWords]). A form of address is cut out and the rest of the message stays.
 * A name they don't want to be called may still appear inside a quotation; an excluded word may not.
 */
object WordLimits {
    private const val BEFORE = "(?<![\\p{L}\\p{N}])"
    private const val AFTER = "(?![\\p{L}\\p{N}'’])"
    private const val GREETING = "(?:good luck|good morning|good night|thank you|hey|hi|hello|morning|night|bye|aww?|ok|okay|yes|no|thanks|sorry)"
    private const val PAUSE = "(?=\\s*(?:[^\\p{L}\\p{N}\\s\"“]|$))"
    private val quotation = Regex("\"[^\"]*\"|“[^”]*”")
    private val sentenceBreak = Regex("(?<=[.!?…])\\s+")

    private fun items(list: String) = list.lines().map { it.trim() }.filter { it.isNotEmpty() }

    /** [text] with [card]'s limits applied: unchanged when none is touched, empty when nothing is left to say. */
    fun apply(card: CharacterCard, text: String): String {
        val call = items(card.neverCallMe)
        val use = items(card.neverWords)
        var out = text
        for (word in call + use) out = withoutAddress(out, word)
        val sentences = out.split(sentenceBreak)
        val kept = sentences.filterNot { s ->
            use.any { s.contains(it, ignoreCase = true) } || call.any { calls(s.replace(quotation, "\"\""), it) }
        }
        if (kept.size != sentences.size) out = kept.joinToString(" ")
        if (out == text) return text
        out = out.trim()
        if (out.none { it.isLetterOrDigit() }) return ""
        return if (text.trimStart().firstOrNull()?.isUpperCase() == true) out.replaceFirstChar { it.uppercaseChar() } else out
    }

    /** True when [sentence] is nothing but the name, or says they are one. */
    private fun calls(sentence: String, word: String): Boolean {
        val w = BEFORE + Regex.escape(word) + AFTER
        return Regex("^[^\\p{L}\\p{N}]*(?:my\\s+)?$w[^\\p{L}\\p{N}]*$", RegexOption.IGNORE_CASE).containsMatchIn(sentence) ||
            Regex("\\b(?:you['’]?re|you are|ur)\\s+(?:(?:such\\s+)?a\\s+|my\\s+)?$w", RegexOption.IGNORE_CASE).containsMatchIn(sentence)
    }

    private fun withoutAddress(text: String, word: String): String {
        val w = "(?:my\\s+)?" + BEFORE + Regex.escape(word) + AFTER
        val rules = listOf(
            "\\s*,\\s*$w$PAUSE" to "",
            "(^|[.!?…]\\s+|\n)((?:$GREETING\\s+)?)$w\\s*,\\s*" to "$1$2",
            "(?<![\\p{L}])($GREETING|you|ya)\\s+$w$PAUSE" to "$1",
        )
        var out = text
        for ((pattern, replacement) in rules) {
            val quoted = quotation.findAll(out).map { it.range }.toList()
            val regex = Regex(pattern, RegexOption.IGNORE_CASE)
            val now = out
            out = regex.replace(now) { m ->
                if (quoted.any { m.range.first in it }) m.value
                else replacement.replace("$1", m.groupValues.getOrElse(1) { "" })
                    .replace("$2", m.groupValues.getOrElse(2) { "" })
            }
        }
        return out
    }
}
