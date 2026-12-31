package com.companionapp.core

/**
 * What the two of them are to each other, as prompts and exports may state it. A card that doesn't say has
 * no bond here: code that only needs a manner still falls back to close friend, but nothing claims it.
 */
object BondWords {
    val KINDS = listOf("friend", "close friend", "partner")
    private val OPENERS = setOf("we", "i", "he", "she", "they", "it", "you", "our", "my", "their", "his", "her")

    /** The chosen kind, or the answer itself when it is exactly one of [KINDS]; blank when nothing says. */
    fun kind(card: CharacterCard): String = card.relationshipKind.trim()
        .ifBlank { card.relationship.trim().lowercase().takeIf { it in KINDS }.orEmpty() }

    /** Completes "Mina is Alex's …" without inventing a bond or breaking on a whole sentence. */
    fun phrase(card: CharacterCard): String {
        val words = card.relationship.trim().replace(Regex("\\s+"), " ")
        if (words.isEmpty()) return kind(card).ifBlank {
            "texting companion (what the two of them are to each other hasn't been said, so don't name a bond)"
        }
        val first = words.lowercase().takeWhile { it.isLetter() }
        val label = first !in OPENERS && words.none { it in ".!?;" } && words.count { it == ' ' } < 12
        return if (label) words else "texting companion. What the two of them are to each other, as they put it: \"${words.trimEnd('.')}\""
    }

    /** How to talk to them when no kind was chosen, or null when the table by kind and stage applies. */
    fun openRegister(card: CharacterCard): String? = when {
        kind(card).isNotBlank() -> null
        card.relationship.isBlank() -> "What you are to each other hasn't been said. Be warm, easy and interested in them, " +
            "and let familiarity come from what you've actually talked about. Don't assume familiarity, a romance or " +
            "a shared past, and don't use pet names they haven't given you."
        else -> "Take what you are to each other from their own words above. Be warm and easy with them. Don't claim more " +
            "closeness, romance or shared past than they've described or you've built by talking, and don't use pet names they haven't given you."
    }

    /** Older bundled and installed templates use a friendship analogy even for an unspecified bond.
     * Apply this to the template before filling user-authored text. */
    fun composeTemplate(card: CharacterCard, template: String): String =
        if (kind(card).isEmpty()) template.replace("Use it the way a close friend would: naturally,", "Use it naturally,")
        else template

    /** Picks [kind], or clears it when it was already picked. It also fills in an empty or label-only answer. */
    fun pick(card: CharacterCard, kind: String): CharacterCard {
        val labelOnly = card.relationship.isBlank() || card.relationship.trim().lowercase() in KINDS
        val next = if (kind(card).equals(kind, ignoreCase = true)) "" else kind
        return card.copy(relationshipKind = next, relationship = if (labelOnly) next else card.relationship)
    }
}
