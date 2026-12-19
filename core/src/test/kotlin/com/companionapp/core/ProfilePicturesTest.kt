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

    @Test fun referencesCarryTheKeptPortraitOnlyAndNeverABrokenOne() {
        val bytes = byteArrayOf(1, 2, 3)
        assertEquals(emptyList(), ProfilePictures.references(0, "main.jpg") { bytes },
            "the main portrait has no reference: its own take becomes the reference for the rest")
        assertEquals(listOf("data:image/jpeg;base64,AQID"), ProfilePictures.references(1, "main.jpg") { bytes })
        assertEquals(listOf("data:image/jpeg;base64,AQID"), ProfilePictures.references(3, "main.jpg") { bytes })
        assertEquals(emptyList(), ProfilePictures.references(1, "gone.jpg") { null }, "a file that can't be read is left out")
        assertEquals(emptyList(), ProfilePictures.references(2, "empty.jpg") { ByteArray(0) }, "and so is an empty one")
        assertEquals(emptyList(), ProfilePictures.references(2, null) { bytes }, "nothing kept yet, nothing sent")
    }

    @Test fun theGeneratedDescriptionGroundsTheProfilePrompt() {
        val out = ProfilePictures.prompt("Tall.", ProfilePictures.SCENES.first(), "29", listOf("Asha"),
            description = "Asha has brown eyes. She bakes bread on Sundays.")
        assertTrue(out is ImageSanitiser.Outcome.Ok)
        val prompt = (out as ImageSanitiser.Outcome.Ok).prompt
        assertTrue("Description: brown eyes" in prompt, prompt)
        assertFalse("bakes bread" in prompt, prompt)
        assertFalse("Asha" in prompt, prompt)
    }

    @Test fun namesAreReplacedWithThePerson() {
        val out = ProfilePictures.prompt("Asha's usual look, tall.", ProfilePictures.SCENES.first(), "29", listOf("Asha"))
        assertTrue(out is ImageSanitiser.Outcome.Ok)
        val prompt = (out as ImageSanitiser.Outcome.Ok).prompt
        assertFalse("Asha" in prompt, prompt)
        assertTrue("the person's usual look" in prompt, prompt)
    }
}
