package com.companionapp.core

/** What one picture leaves out or changes. It goes into that request only and is never saved to the card. */
data class PictureChoices(val leaveOut: Set<String> = emptySet(), val outfit: String = "", val change: String = "")

/**
 * Round 3 repair (F-04, R-05): the single picture-prompt builder shared by chat pictures, the profile
 * picture set and the direct profile prompt helper. Looks come from the appearance sheet, the description
 * only from safe visual clauses of the editable profile text (never biography, contact details or names),
 * then a minimal scene and the style. Age, contact scrubbing, name removal and the word budget are applied
 * inside [ImageSanitiser] and [ImagePrompt].
 */
object PicturePrompt {
    /** The saved details a picture can include or leave out, one per line of the appearance sheet. */
    fun details(card: CharacterCard, options: Map<String, OptionFile>, keptConflicts: Set<String> = emptySet()): List<String> =
        AppearanceSheet.line(card, options, keptConflicts).takeIf { it != AppearanceSheet.FALLBACK }.orEmpty()
            .split(Regex("""(?<=[.!?;])\s+""")).map { it.trim().trimEnd('.', ';') }.filter { it.isNotEmpty() }

    /** The prompt for one picture of [card], or why it was refused. [people] are the cast names to remove. */
    fun forCard(
        card: CharacterCard,
        options: Map<String, OptionFile>,
        scene: String,
        people: List<String> = emptyList(),
        keptConflicts: Set<String> = emptySet(),
        choices: PictureChoices = PictureChoices(),
    ): ImageSanitiser.Outcome {
        val usual = choices == PictureChoices()
        val sheet = if (usual) AppearanceSheet.line(card, options, keptConflicts) else chosen(details(card, options, keptConflicts), choices)
        val names = (listOf(card.name, card.userName, card.city) + people)
            .map { it.trim() }.filter { it.isNotEmpty() }
        // The generated description could bring back what was just left out or changed, so it stays behind.
        return build(sheet, scene, card.age, names, if (usual) card.profileText else "")
    }

    private val CLOTHES = Regex(
        """(?i)\b(wears?|wearing|dressed|clothes|outfit|uniform|shirts?|t-shirts?|tees?|tops?|blouse|dress|dresses|skirt|shorts|jeans|trousers|jacket|coat|hoodie|sweater|suit|kurta|sari|saree|salwar)\b""",
    )

    /** This picture's clothes and changes come first, so the word limit never cuts them. */
    private fun chosen(details: List<String>, choices: PictureChoices): String {
        val outfit = choices.outfit.trim().trimEnd('.')
        val kept = details.filter { it !in choices.leaveOut && (outfit.isEmpty() || !CLOTHES.containsMatchIn(it)) }
        val wearing = if (outfit.isEmpty() || outfit.startsWith("wear", ignoreCase = true)) outfit else "Wearing $outfit"
        return (listOf(wearing, choices.change.trim().trimEnd('.')) + kept).filter { it.isNotEmpty() }
            .joinToString(". ").let { if (it.isEmpty()) AppearanceSheet.FALLBACK else "$it." }
    }

    /** Clears one-off picture choices once at least one take in the run was kept; preserves them on pre-keep failure. */
    fun clearAfterRun(choices: PictureChoices, keptAny: Boolean): PictureChoices =
        if (keptAny) PictureChoices() else choices

    /** The prompt from explicit parts, through the same sanitiser. */
    fun build(
        sheet: String,
        scene: String,
        age: String,
        names: List<String>,
        description: String = "",
    ): ImageSanitiser.Outcome =
        ImageSanitiser.clean(ImagePrompt.build(sheet, scene, description), age, names)
}
