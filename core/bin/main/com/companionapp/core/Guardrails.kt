package com.companionapp.core

/** Rules that run in code around every exchange. The model checks run only when a rule fires. */
class Guardrails(private val cfg: () -> GuardrailsConfig) {
    private fun regexes(list: List<String>) = list.mapNotNull { runCatching { Regex(it, RegexOption.IGNORE_CASE) }.getOrNull() }

    fun crisisByRule(text: String): Boolean = regexes(cfg().crisisPatterns).any { it.containsMatchIn(text) }

    fun aiQuestionByRule(text: String): Boolean = regexes(cfg().aiQuestionPatterns).any { it.containsMatchIn(text) }

    /** True when the reply plainly says it is an AI; markers match as whole words. */
    fun isHonestAboutAi(bubbles: List<String>): Boolean {
        val all = bubbles.joinToString(" ")
        return cfg().honestyMarkers.any { marker ->
            Regex("(?<![\\p{L}])" + Regex.escape(marker) + "(?![\\p{L}])", RegexOption.IGNORE_CASE).containsMatchIn(all)
        }
    }
}
