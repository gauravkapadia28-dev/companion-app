package com.companionapp.core

/**
 * Round 3 repair (F-04, R-05): the single picture-prompt builder shared by chat pictures, the profile
 * picture set and the direct profile prompt helper. Looks come from the appearance sheet, the description
 * only from safe visual clauses of the editable profile text (never biography, contact details or names),
 * then a minimal scene and the style. Age, contact scrubbing, name removal and the word budget are applied
 * inside [ImageSanitiser] and [ImagePrompt].
 */
object PicturePrompt {
    /** The prompt for one picture of [card], or why it was refused. [people] are the cast names to remove. */
    fun forCard(
        card: CharacterCard,
        options: Map<String, OptionFile>,
        scene: String,
        people: List<String> = emptyList(),
        keptConflicts: Set<String> = emptySet(),
    ): ImageSanitiser.Outcome {
        val sheet = AppearanceSheet.line(card, options, keptConflicts)
        val names = (listOf(card.name, card.userName, card.city) + people)
            .map { it.trim() }.filter { it.isNotEmpty() }
        return build(sheet, scene, card.age, names, card.profileText)
    }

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
