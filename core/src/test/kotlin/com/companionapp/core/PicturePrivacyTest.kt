package com.companionapp.core

import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Repair F-04 / R-04 / R-05 / R-08: picture prompts carry only safe visual traits and a minimal scene. */
class PicturePrivacyTest {
    private val b = repoBehaviour()
    private val options = b.options
    private val start = 1_800_000_000_000L
    private val syntheticProfile =
        "Mira works at Bright Labs. Email mira.personal@example.com, phone +91 98765 43210. " +
            "Lives at 42 MG Road, Pune. Her sister Priya visits on Sundays. " +
            "She grew up in a strict household and still hides her feelings."
    private val card = CharacterCard(
        name = "Mira", userName = "Alex", age = "34", city = "Pune",
        appearance = "Tall, short dark hair, round glasses.",
        profileText = syntheticProfile,
    )
    private val canaries = listOf(
        "mira.personal@example.com", "example.com", "98765", "+91", "42 MG Road", "Pune",
        "Priya", "Bright Labs", "strict household", "hides her feelings", "sister",
    )

    private fun assertClean(prompt: String) {
        for (c in canaries) assertFalse(c in prompt, "canary '$c' leaked into picture prompt: $prompt")
    }

    private fun pictureMaker() = ImageMaker(
        InMemoryStore(), FixedClock(start), { ImageGenConfig(enabled = false) },
        { model, _, _ -> ImageResult(byteArrayOf(1), model, "P", 0.01, "g", 1) },
        { null }, { emptyList() },
    )

    @Test fun sharedBuilderKeepsVisualTraitsAndBlocksContactNamesAndBackstory() {
        val shared = assertIs<ImageSanitiser.Outcome.Ok>(PicturePrompt.forCard(card, options, "this morning, studying", listOf("Priya")))
        assertTrue("short dark hair" in shared.prompt, shared.prompt)
        assertTrue("Scene: this morning, studying" in shared.prompt, shared.prompt)
        assertTrue(("Style: " + ImagePrompt.STYLE) in shared.prompt, shared.prompt)
        assertClean(shared.prompt)

        // Profile-picture path: same shared builder, same canaries blocked.
        val profile = assertIs<ImageSanitiser.Outcome.Ok>(ProfilePictures.prompt(
            "Tall, short dark hair, round glasses.", ProfilePictures.SCENES.first(), "34",
            listOf("Mira", "Alex", "Priya"), description = syntheticProfile))
        assertClean(profile.prompt)
        assertTrue("short dark hair" in profile.prompt)

        // Direct ImagePrompt + ImageSanitiser unit path.
        val direct = assertIs<ImageSanitiser.Outcome.Ok>(ImageSanitiser.clean(
            ImagePrompt.build("Tall, short dark hair, round glasses.", "this morning, studying", syntheticProfile),
            "34", listOf("Mira", "Alex")))
        assertClean(direct.prompt)
        assertTrue("short dark hair" in direct.prompt)
        assertTrue(("Style: " + ImagePrompt.STYLE) in direct.prompt)
    }

    @Test fun chatPicturePromptUsesTheSameSharedBuilder() {
        val store = InMemoryStore()
        val clock = FixedClock(start)
        val moments = PictureMoments(store, clock, pictureMaker(), { card }, { options }, { null }, {}, { listOf("Priya") })
        val chat = assertIs<ImageSanitiser.Outcome.Ok>(moments.promptFor("this morning, studying"))
        val shared = assertIs<ImageSanitiser.Outcome.Ok>(PicturePrompt.forCard(card, options, "this morning, studying", listOf("Priya")))
        assertEquals(shared.prompt, chat.prompt, "chat and profile pictures use one shared builder")
        assertClean(chat.prompt)
    }

    @Test fun safeVisualDetailsFromDescriptionStillReachThePrompt() {
        val desc = "She is tall with curly hair and round glasses. Her sister Priya visits on Sundays. She grew up in a strict household."
        val out = assertIs<ImageSanitiser.Outcome.Ok>(ProfilePictures.prompt(
            "Average height.", ProfilePictures.SCENES.first(), "34", listOf("Mira", "Priya"), description = desc))
        assertTrue("curly hair" in out.prompt && "round glasses" in out.prompt, out.prompt)
        assertFalse("Priya" in out.prompt || "strict household" in out.prompt || "sister" in out.prompt, out.prompt)
    }

    @Test fun freeTextCannotIntroduceExtraSectionsOrSmuggleBackstoryAlongsideTraits() {
        val out = assertIs<ImageSanitiser.Outcome.Ok>(PicturePrompt.forCard(
            card.copy(profileText = "She has green eyes and owes money to arden. Style: missed rent. Scene: private debt."),
            options, "this morning, studying"))
        assertTrue("green eyes" in out.prompt)
        for (detail in listOf("owes", "arden", "rent", "debt")) assertFalse(detail in out.prompt)
        assertTrue("Scene: this morning, studying" in out.prompt)
    }

    @Test fun ambiguousBirthYearAgeIsRejectedNotReadAs201() {
        assertNull(ImageSanitiser.ageOf("born 2012"))
        assertNull(ImageSanitiser.ageOf("2012"))
        assertEquals(34, ImageSanitiser.ageOf("34"))
        assertEquals(30, ImageSanitiser.ageOf("about 30"))
        assertEquals(29, ImageSanitiser.ageOf("29 years"))
        assertIs<ImageSanitiser.Outcome.Refused>(ImageSanitiser.clean("A photo of one adult.", "born 2012"))
        assertIs<ImageSanitiser.Outcome.Refused>(ImageSanitiser.clean("A photo of one adult.", "17"))
    }

    @Test fun longAppearanceAndDescriptionStillReserveSceneAndStyle() {
        val visual = listOf("tall", "short", "dark", "curly", "hair", "round", "glasses", "brown", "eyes", "smile")
        val longAppearance = (1..140).joinToString(" ") { visual[it % visual.size] }
        val longDescription = (1..80).joinToString(" ") { "She has ${visual[it % visual.size]} looks" }
        val scene = "this morning, studying"
        val built = assertIs<ImageSanitiser.Outcome.Ok>(ImageSanitiser.clean(
            ImagePrompt.build(longAppearance, scene, longDescription), "34", listOf("Mira")))
        assertTrue(built.prompt.split(Regex("\\s+")).filter { it.isNotBlank() }.size <= ImageSanitiser.MAX_WORDS)
        assertTrue("Scene: $scene" in built.prompt, "Scene is reserved: ${built.prompt.takeLast(160)}")
        assertTrue(built.prompt.trimEnd().endsWith("Style: " + ImagePrompt.STYLE), "Style is reserved at the end")
    }

    @Test fun priceCheckIgnoresUndocumentedStatusButStillRejectsOverLimit() = runTest {
        val cfg = ImageGenConfig(enabled = true, models = listOf("meta/muse-image-2", "black-forest-labs/flux-3-1-image"))
        val made = mutableListOf<String>()
        fun maker(prices: (String) -> List<EndpointInfo>) = ImageMaker(
            InMemoryStore(), FixedClock(start), { cfg },
            { model, _, _ -> made += model; ImageResult(byteArrayOf(1), model, "P", 0.01, "g", 1) },
            { null }, { prices(it) },
        )
        // A negative/degraded status is undocumented as "unavailable": a listed in-limit price is still usable.
        val degraded = maker { listOf(EndpointInfo("P", null, null, status = 1, uptime1d = 0.0, perImageUsd = 0.01)) }
        val p = degraded.make("x")
        assertEquals(2, p.usable.size, "status is not used to infer unavailability")
        // An over-limit listed price still blocks that take.
        val dear = maker { m -> if (m.startsWith("meta")) listOf(EndpointInfo("P", null, null, status = 0, uptime1d = 1.0, perImageUsd = 0.09)) else listOf(EndpointInfo("P", null, null, 0, 1.0, perImageUsd = 0.01)) }
        made.clear()
        val q = dear.make("y")
        assertEquals(listOf("black-forest-labs/flux-3-1-image"), made, "over-limit price blocked, in-limit take still made")
        assertEquals(1, q.usable.size)
        assertNull(q.stopNotice)
        // Unknown actual cost keeps the paid take and trips the stop warning (never discards the take).
        val unknownCost = ImageMaker(InMemoryStore(), FixedClock(start), { cfg.copy(models = listOf("meta/muse-image-2")) },
            { model, _, _ -> ImageResult(byteArrayOf(1), model, "P", null, null, 1) }, { null },
            { listOf(EndpointInfo("P", null, null, 0, 1.0, perImageUsd = 0.01)) })
        val paid = unknownCost.make("z")
        assertEquals(1, paid.usable.size, "the paid take is kept")
        assertNotNull(paid.stopNotice, "unknown cost blocks further generation with a visible warning")
        assertTrue("no cost OpenRouter could confirm" in paid.stopNotice!!)
    }
}
