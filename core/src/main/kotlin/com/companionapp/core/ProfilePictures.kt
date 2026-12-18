package com.companionapp.core

/**
 * The profile picture set (round 2, step B7): the four fixed scenes and one pure bit of prompt-making, so
 * the screen stays thin. Every prompt goes through [ImageSanitiser] (the age gate, the refuse list and the
 * names), and the looks come from the appearance sheet only — never chat text, the user's name or memories.
 */
object ProfilePictures {
    val SCENES = listOf(
        "Main portrait: sitting or standing somewhere they like, looking relaxed and natural.",
        "A different setting: the same person somewhere else in their day, natural light.",
        "A candid moment: caught mid-laugh or mid-thought, unposed.",
        "Full-length: the same person standing, head to shoes, relaxed.",
    )

    /** The prompt for one picture, or the refusal reason. */
    fun prompt(sheet: String, scene: String, age: String, names: List<String>): ImageSanitiser.Outcome =
        ImageSanitiser.clean(ImagePrompt.build(sheet, scene), age, names)
}
