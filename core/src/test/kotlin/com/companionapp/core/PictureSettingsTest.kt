package com.companionapp.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Step B6: the pictures switch and the per-image limit, and the settings row's one-line summary. */
class PictureSettingsTest {
    @Test fun theSwitchIsTheOnlyThingThatTurnsPicturesOn() {
        assertFalse(PictureSettings.config(UserSettings(), ImageGenConfig(enabled = false)).enabled)
        assertTrue(PictureSettings.config(UserSettings(imagesEnabled = true), ImageGenConfig(enabled = false)).enabled)
        assertTrue(PictureSettings.config(UserSettings(), ImageGenConfig(enabled = true)).enabled,
            "null settings use the behaviour's block (the default path)")
        assertFalse(PictureSettings.config(UserSettings(imagesEnabled = false), ImageGenConfig(enabled = true)).enabled,
            "the phone's off wins over the behaviour's block")
    }

    @Test fun thePerImageLimitCanOnlyGoDown() {
        val base = ImageGenConfig(maxUsdPerImage = 0.05)
        assertEquals(0.02, PictureSettings.config(UserSettings(imagesMaxUsdPerImage = 0.02), base).maxUsdPerImage)
        assertEquals(0.05, PictureSettings.config(UserSettings(imagesMaxUsdPerImage = 0.09), base).maxUsdPerImage)
        assertEquals(0.05, PictureSettings.config(UserSettings(), base).maxUsdPerImage)
        assertEquals(0.005, PictureSettings.config(UserSettings(imagesMaxUsdPerImage = 0.001), base).maxUsdPerImage)
        // Only the switch and the limit move; everything else in the block stays as it shipped.
        val c = PictureSettings.config(UserSettings(imagesEnabled = true, imagesMaxUsdPerImage = 0.02), base)
        assertEquals(base.models, c.models)
        assertEquals(base.resolution, c.resolution)
        assertEquals(base.quality, c.quality)
        assertEquals(base.perDayMin, c.perDayMin)
        assertEquals(base.perDayMax, c.perDayMax)
        assertEquals(base.takes, c.takes)
        assertEquals(base.askAfterPerDay, c.askAfterPerDay)
    }

    @Test fun theSetCostEstimateUsesTakesPricesAndTheLimit() {
        val cfg = ImageGenConfig(takes = 2, maxUsdPerImage = 0.05)
        assertEquals("about $0.08", PictureSettings.estimateSetUsd(cfg, 4, listOf(0.01, 0.01)))
        assertEquals("up to $0.24", PictureSettings.estimateSetUsd(cfg, 4, listOf(0.01, null)))
        assertEquals("up to $0.40", PictureSettings.estimateSetUsd(cfg, 4, listOf(null, null)))
        assertEquals("about $0.24", PictureSettings.estimateSetUsd(cfg, 4, listOf(0.10, 0.01)),
            "a listed price over the limit is capped at the limit")
    }

    @Test fun summarySaysOffOrOnWithTodaysNumbers() {
        assertEquals("Off", PictureSettings.summary(false, 3, 0.06))
        assertEquals("Off", PictureSettings.summary(false, 0, 0.0))
        assertEquals("On · 2 today · $0.02", PictureSettings.summary(true, 2, 0.02))
        assertEquals("On · 0 today · $0.00", PictureSettings.summary(true, 0, 0.0))
    }
}
