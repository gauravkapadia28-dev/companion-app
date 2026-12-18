package com.companionapp.core

/**
 * The appearance sheet (round 2, steps B5 to B8): the stable trait line every picture prompt starts with.
 * It is the typed "How they look" text with the picked appearance options folded in, so the pictures keep
 * the same person as the options change; it never parses names — the sanitiser removes those later.
 */
object AppearanceSheet {
    const val FALLBACK = "An ordinary-looking adult."
    const val MAX_CHARS = 300

    /** The stable trait line every image prompt starts with: their look text, with picked options folded in. */
    fun line(card: CharacterCard, options: Map<String, OptionFile> = emptyMap()): String {
        val typed = card.appearance.trim().replace(Regex("\\s+"), " ")
        val file = options["appearance"]
        val ids = card.picks["appearance"].orEmpty()
        val phrases = if (file != null && ids.isNotEmpty()) {
            OptionFit.text(file, ids).split(". ").map { it.trim().trimEnd('.') }.filter { it.isNotEmpty() }
        } else emptyList()
        val parts = mutableListOf<String>()
        if (typed.isNotBlank()) parts += typed.trimEnd('.')
        for (phrase in phrases) {
            // A phrase the typed text already says, in any case, is not said twice.
            val already = parts.joinToString(". ").contains(phrase, ignoreCase = true)
            if (!already) parts += phrase
        }
        if (parts.isEmpty()) return FALLBACK
        val joined = parts.joinToString(". ").trimEnd('.') + "."
        if (joined.length <= MAX_CHARS) return joined
        val cut = joined.take(MAX_CHARS).substringBeforeLast(' ').trim().trimEnd('.', ',', ';', ':')
        if (cut.isEmpty()) return joined.take(MAX_CHARS).trim()
        return if (cut.length + 1 <= MAX_CHARS) "$cut." else cut
    }
}
