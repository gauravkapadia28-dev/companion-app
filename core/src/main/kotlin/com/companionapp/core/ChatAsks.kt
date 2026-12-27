package com.companionapp.core

/** A request typed in Chat to forget something, matched on the phone so no service decides what it covers. */
data class ForgetRequest(val memories: List<Memory>, val kind: DetailKind?) {
    companion object {
        // Only a request to them: "don't forget", "I forgot" and "I can't forget" don't start this way.
        private val ASK = Regex(
            """(?:^|[.!?\n]\s*)\s*(?:(?:hey|ok|okay)[,\s]+)?(?:(?:please|pls|can you|could you|will you|i want you to)\s+)*(?:forget|stop remembering)\b([^.!?\n]*)""",
            RegexOption.IGNORE_CASE)
        private val filler = ExclusionWords.of("time name place where leave leaves thing anything everything told said ago please")

        fun find(text: String, memories: List<Memory>): ForgetRequest? {
            val rest = ASK.find(text)?.groupValues?.get(1) ?: return null
            val asked = ExclusionWords.of(rest) - filler
            if (asked.isEmpty()) return null
            val scored = memories.map { it to ExclusionWords.of("${it.about} ${it.text}").count { w -> w in asked } }.filter { it.second > 0 }
            val best = scored.maxOfOrNull { it.second } ?: return null
            val kind = when {
                Regex("""\b(time|when)\b""", RegexOption.IGNORE_CASE).containsMatchIn(rest) -> DetailKind.TIME
                Regex("""\bname\b""", RegexOption.IGNORE_CASE).containsMatchIn(rest) -> DetailKind.NAME
                Regex("""\b(where|place)\b""", RegexOption.IGNORE_CASE).containsMatchIn(rest) -> DetailKind.PLACE
                else -> null
            }
            return ForgetRequest(scored.filter { it.second == best }.map { it.first }.take(3), kind)
        }
    }
}

object ForgottenDraft {
    /**
     * Whether what they have typed states something they asked to have forgotten. A detail they have let them
     * learn again doesn't count, or the message that teaches it could never be sent.
     */
    fun states(store: Store, text: String): Boolean {
        if (text.isBlank()) return false
        val rules = Exclusions.all(store).filter { !it.canLearnAgain }.mapNotNull { Exclusions.rule(it, emptySet()) } +
            store.tombstones().map { t -> WholeRule(t.text, t.about) { false } }
        return rules.isNotEmpty() && ExclusionGuard(0, rules, emptyList()).states(text)
    }
}

/** What a quote of an earlier message may show. The message itself stays as it was in Chat. */
object QuoteText {
    const val VIEW_ORIGINAL = "View original"

    fun preview(card: CharacterCard, quoted: String): String {
        val excluded = card.neverWords.lines().map { it.trim() }.filter { it.isNotEmpty() }
        return if (excluded.any { quoted.contains(it, ignoreCase = true) }) VIEW_ORIGINAL else quoted
    }
}
