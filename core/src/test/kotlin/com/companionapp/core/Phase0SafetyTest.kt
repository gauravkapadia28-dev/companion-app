package com.companionapp.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Phase 0 safety gate: cost accounting, background permission, settings defaults, undo and picture toggles. */
class Phase0SafetyTest {
    private fun cost(at: Long, job: String, costUsd: Double) = CostEntry(
        at = at,
        job = job,
        model = "test/model",
        provider = "test",
        promptTokens = 10,
        completionTokens = 10,
        cachedTokens = 0,
        costUsd = costUsd,
        latencyMs = 5,
        ok = true,
    )

    @Test fun costSinceForJobIgnoresLimitAndOtherJobs() {
        val store = InMemoryStore()
        val todayStart = 1_800_000_000_000L
        val yesterday = todayStart - 24 * 60 * 60 * 1000L
        repeat(200) { store.addCost(cost(todayStart + it, "compose", 0.001)) }
        repeat(50) { store.addCost(cost(todayStart + it, "image_gen", 0.02)) }
        repeat(5) { store.addCost(cost(yesterday + it, "image_gen", 0.02)) }
        assertEquals(1.00, store.costSinceForJob(todayStart, "image_gen"), 1e-6)
    }

    @Test fun disableBackgroundRevokesAndPersists() {
        val store = InMemoryStore()
        Entry.enableBackground(store, 4L)
        assertTrue(Entry.backgroundAllowed(store, 4L))
        Entry.disableBackground(store)
        assertFalse(Entry.backgroundAllowed(store, 4L))
    }

    @Test fun legacyUserSettingsDefaultsLinkPreviewsFalse() {
        val settings = lenientJson.decodeFromString(UserSettings.serializer(), "{}")
        assertFalse(settings.linkPreviews)
        assertNull(settings.spontaneousImagesEnabled)
    }

    @Test fun undoingPreservesUnrelatedLinkPreviewsChange() {
        val before = UserSettings(readReceipts = true, linkPreviews = false)
        val after = before.copy(readReceipts = false)
        val later = after.copy(linkPreviews = true)
        val undone = later.undoing(before, after)
        assertTrue(undone.readReceipts)
        assertTrue(undone.linkPreviews)
    }

    @Test fun spontaneousImagesEnabledFallsBackToRequestedAndCanBeDisabledSeparately() {
        val base = ImageGenConfig(enabled = false)
        val fallback = UserSettings(imagesEnabled = true, spontaneousImagesEnabled = null)
        assertTrue(PictureSettings.spontaneousEnabled(fallback, base))

        val separate = UserSettings(imagesEnabled = true, spontaneousImagesEnabled = false)
        assertTrue(PictureSettings.config(separate, base).enabled)
        assertFalse(PictureSettings.spontaneousEnabled(separate, base))
    }
}
