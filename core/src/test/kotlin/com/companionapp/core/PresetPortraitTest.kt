package com.companionapp.core

import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** P2-43: starter presets stay adult, valid and sanitiser-safe, and preview portraits work before the global switch. */
class PresetPortraitTest {
    private val start = 1_800_000_000_000L
    private val models = listOf("meta/muse-image-2", "black-forest-labs/flux-3-1-image")
    private val listed = listOf(EndpointInfo("P", null, null, 0, 1.0, perImageUsd = 0.01))

    private fun maker(
        store: Store = InMemoryStore(),
        clock: FixedClock = FixedClock(start),
        c: ImageGenConfig = ImageGenConfig(enabled = false, models = models),
        prices: suspend (String) -> List<EndpointInfo> = { listed },
        cost: (String) -> Double? = { 0.01 },
        endpointCalls: IntArray = IntArray(1),
        made: MutableList<String> = mutableListOf(),
    ) = ImageMaker(store, clock, { c }, { model, _, _ ->
        made += model
        ImageResult(byteArrayOf(1, 2, 3), model, "P", cost(model), "gen-$model", 5)
    }, { null }, endpoints = { model ->
        endpointCalls[0]++
        prices(model)
    })

    @Test fun allFourteenExamplePresetsPassAdultLimitHeightAndSanitiserChecks() {
        assertEquals(14, ExamplePresets.ALL.size)
        val options = repoBehaviour().options
        for (preset in ExamplePresets.ALL) {
            val card = preset.card
            assertTrue(card.age.toInt() >= 21, "${preset.id} must be an adult, age was '${card.age}'")
            assertTrue(Measurements.isValidHeightCm(card.heightCm), "${preset.id} height was ${card.heightCm}")
            assertNull(ProfileLimits.over(card), "${preset.id} is over a profile limit")
            val outcome = PicturePrompt.build(
                AppearanceSheet.line(card, options),
                "Head-and-shoulders natural portrait",
                card.age,
                listOf(card.name, card.city),
            )
            assertIs<ImageSanitiser.Outcome.Ok>(outcome, "${preset.id} portrait prompt was refused")
        }
    }

    @Test fun makeSinglePreviewRunsBothModelsEvenWhenGlobalEnabledFalseAndRespectsStopAndPriceCap() = runTest {
        val settings = UserSettings(imagesEnabled = false)
        val base = ImageGenConfig(enabled = false, models = models)
        val cfg = PictureSettings.config(settings, base)
        assertFalse(cfg.enabled, "global picture making is off")
        val store = InMemoryStore()
        val endpointCalls = intArrayOf(0)
        val made = mutableListOf<String>()
        val maker = maker(store = store, c = cfg, endpointCalls = endpointCalls, made = made)
        val prompt = ImageSanitiser.clean(
            "A photo of one adult. Looks: An ordinary-looking adult. Scene: Head-and-shoulders natural portrait. " +
                "Style: Candid phone photo, natural light, realistic.",
            "29",
        ).let { assertIs<ImageSanitiser.Outcome.Ok>(it).prompt }

        assertNull(maker.cachedPriceUsd(models[0]))
        assertEquals(0, endpointCalls[0], "cachedPriceUsd made zero network calls")

        val picture = maker.makeSinglePreview(prompt, models)
        assertEquals(models, made, "both configured models run even though enabled is false")
        assertEquals(2, picture.usable.size)
        assertNull(picture.notTried)
        assertNull(picture.stopNotice)
        assertEquals(0.01, maker.cachedPriceUsd(models[0]))
        assertEquals(0.01, maker.cachedPriceUsd(models[1]))
        assertEquals(2, endpointCalls[0], "cachedPriceUsd added no network calls once prices were cached")
        assertFalse(settings.imagesEnabled!!, "UserSettings.imagesEnabled stays false")
        assertFalse(PictureSettings.config(settings, base).enabled, "global config stays disabled")
        val ordinary = maker.make(prompt)
        assertTrue(ordinary.takes.isEmpty())
        assertEquals("Picture making is off.", ordinary.notTried)

        val stopStore = InMemoryStore()
        val stopMade = mutableListOf<String>()
        val overCap = maker(store = stopStore, c = cfg, cost = { 0.07 }, made = stopMade)
        val stopped = overCap.makeSinglePreview(prompt, models)
        assertEquals(listOf(models[0]), stopMade, "the next take is not made after an over-cap cost")
        assertNotNull(stopStore.get(ImageMaker.KEY_STOP), "the hard stop is stored under KEY_STOP")
        assertNotNull(overCap.stop())
        assertTrue("0.07" in stopped.stopNotice!!, stopped.stopNotice)
        assertEquals(1, stopped.usable.size)
        val afterStop = overCap.makeSinglePreview(prompt, models)
        assertTrue(afterStop.takes.isEmpty())
        assertEquals(stopped.stopNotice, afterStop.notTried)

        val priceCappedMade = mutableListOf<String>()
        val dear = maker(c = cfg, prices = { model ->
            if (model.startsWith("meta")) listOf(EndpointInfo("P", null, null, 0, 1.0, perImageUsd = 0.08)) else listed
        }, made = priceCappedMade)
        val priceCapped = dear.makeSinglePreview(prompt, models)
        assertEquals(listOf(models[1]), priceCappedMade, "a listed price over the $0.05 cap is not called")
        assertEquals(1, priceCapped.usable.size)
        assertNull(dear.stop(), "a listed over-limit price is skipped, not the hard stop")

        assertIs<ImageSanitiser.Outcome.Refused>(ImageSanitiser.clean(prompt, "17"))
        assertIs<ImageSanitiser.Outcome.Refused>(ImageSanitiser.clean(prompt, "16"))
        assertIs<ImageSanitiser.Outcome.Ok>(ImageSanitiser.clean(prompt, "21"))
    }
}
