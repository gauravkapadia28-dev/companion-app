package com.companionapp.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Step B7: the four profile scenes and the one prompt they build, through the sanitiser. */
class ProfilePicturesTest {
    @Test fun thePromptIsLooksSceneStyleInThatOrder() {
        val sheet = "Tall, short dark hair."
        val scene = ProfilePictures.SCENES.first()
        val out = ProfilePictures.prompt(sheet, scene, "29", listOf("Asha", "G"))
        assertTrue(out is ImageSanitiser.Outcome.Ok, "a plain adult prompt is accepted")
        val prompt = (out as ImageSanitiser.Outcome.Ok).prompt
        assertEquals(ImagePrompt.build(sheet, scene), prompt)
        assertTrue(prompt.startsWith("A photo of one adult. Looks: $sheet Scene: "), prompt)
        assertTrue(scene in prompt, "the scene is carried")
        assertTrue(("Style: " + ImagePrompt.STYLE) in prompt, "the style line is carried")
        assertTrue(prompt.indexOf("Looks: ") < prompt.indexOf("Scene: ") && prompt.indexOf("Scene: ") < prompt.indexOf("Style: "),
            "looks, then scene, then style")
    }

    @Test fun anUnderageRefusalPassesThrough() {
        val out = ProfilePictures.prompt("Tall.", ProfilePictures.SCENES.first(), "17", emptyList())
        assertTrue(out is ImageSanitiser.Outcome.Refused)
        assertEquals("Their age needs to read as 18 or over before pictures can be made.",
            (out as ImageSanitiser.Outcome.Refused).reason)
    }

    @Test fun scenesAreFourAndDistinct() {
        assertEquals(4, ProfilePictures.SCENES.size)
        assertEquals(4, ProfilePictures.SCENES.toSet().size)
        assertTrue(ProfilePictures.SCENES.all { it.isNotBlank() })
    }

    @Test fun namesAreReplacedWithThePerson() {
        val out = ProfilePictures.prompt("Asha's usual look, tall.", ProfilePictures.SCENES.first(), "29", listOf("Asha"))
        assertTrue(out is ImageSanitiser.Outcome.Ok)
        val prompt = (out as ImageSanitiser.Outcome.Ok).prompt
        assertFalse("Asha" in prompt, prompt)
        assertTrue("the person's usual look" in prompt, prompt)
    }
}
