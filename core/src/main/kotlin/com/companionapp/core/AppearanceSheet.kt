package com.companionapp.core

/**
 * The appearance sheet (round 2, steps B5 to B8): the stable trait line every picture prompt starts with.
 * It is the typed "How they look" text with the picked appearance options folded in, so the pictures keep
 * the same person as the options change; it never parses names — the sanitiser removes those later.
 */
object AppearanceSheet {
    const val FALLBACK = "An ordinary-looking adult."
    const val MAX_CHARS = 300

    /**
     * The stable trait line every image prompt starts with: their look text, with picked options folded in.
     * Round 4, A5a: resolved through the same fact reader as every other consumer, so a picked-only look
     * reaches pictures, a stale generated draft is left out, and only appearance facts are ever read.
     */
    fun line(saved: CharacterCard, options: Map<String, OptionFile> = emptyMap(),
             keptConflicts: Set<String> = emptySet()): String {
        val card = ProfileReplies.current(saved)
        val hasCatalogue = options.isNotEmpty()
        val state = if (hasCatalogue) Facts.draftState(card, "appearance", options) else DraftState.NONE
        val typed = if (state == DraftState.NONE) card.appearance.trim().replace(Regex("\\s+"), " ") else ""
        val facts = if (hasCatalogue) Facts.fieldFacts(card, "appearance", options,
            keptConflicts = keptConflicts).filter { it.active } else emptyList()
        // Only approved catalogue picks and local custom details reach a picture; an unknown imported id
        // stays an editable unverified detail in the editor and is never sent as a visual trait.
        val file = options["appearance"]
        val height = card.heightCm
        val known = facts.filter { it.origin == FactOrigin.PICK && !it.sourceId.contains(":pick:custom:") }
            .map { it.sourceId.substringAfterLast(":pick:") }
            .filter { height == null || !Measurements.isLegacyHeightPick(it) }
        val custom = facts.filter { it.origin == FactOrigin.PICK && it.sourceId.contains(":pick:custom:") }
            .flatMap { it.text.split(". ").map { p -> p.trim().trimEnd('.') } }
        val catalogue = if (file != null && known.isNotEmpty()) {
            OptionFit.text(file, known).split(". ").map { it.trim().trimEnd('.') }.filter { it.isNotEmpty() }
        } else emptyList()
        val phrases = catalogue + custom.filter { it.isNotEmpty() }
        val parts = mutableListOf<String>()
        if (height != null) parts += Measurements.describeForPrompt(height)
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
