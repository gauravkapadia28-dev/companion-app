package com.companionapp.core

import java.util.Base64

/**
 * The profile picture set (round 2, step B7): the four fixed scenes and one pure bit of prompt-making, so
 * the screen stays thin. Every prompt goes through [ImageSanitiser] (the age gate, the refuse list and the
 * names), and the looks come from the appearance sheet plus the generated description (round 3, E2) only —
 * never chat text, the user's name or memories.
 */
object ProfilePictures {
    val SCENES = listOf(
        "Main portrait: sitting or standing somewhere they like, looking relaxed and natural.",
        "A different setting: the same person somewhere else in their day, natural light.",
        "A candid moment: caught mid-laugh or mid-thought, unposed.",
        "Full-length: the same person standing, head to shoes, relaxed.",
    )

    /** The prompt for one picture, or the refusal reason. Goes through the shared [PicturePrompt] builder. */
    fun prompt(sheet: String, scene: String, age: String, names: List<String>,
               description: String = ""): ImageSanitiser.Outcome =
        PicturePrompt.build(sheet, scene, age, names, description)

    /**
     * The references for the picture at [index]: none for the main portrait, and at most that kept portrait for
     * the other three. A file that can't be read is left out, so an empty data URL is never sent.
     */
    fun references(index: Int, keptPath: String?, read: (String) -> ByteArray?): List<String> {
        if (index <= 0 || keptPath == null) return emptyList()
        val bytes = read(keptPath)?.takeIf { it.isNotEmpty() } ?: return emptyList()
        return listOf("data:image/jpeg;base64," + Base64.getEncoder().encodeToString(bytes))
    }
}
