package com.companionapp.core

import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Focused regression: a selected long reply model can refresh, then become unavailable. */
class PoolLossTest {
    private val startingTime = 1_800_000_000_000L
    private val longReplyModel =
        "openrouter/companionapp/deepseek-v4-flash-2026-01-very-long-model-identifier-for-settings-selection"

    @Test fun forcedRefreshSuccessThenNoEligibleEndpointsKeepsSelectionAndReadsBackState() = runTest {
        val store = InMemoryStore()
        val clock = FixedClock(startingTime)
        val settings = UserSettings(replyModel = longReplyModel)
        assertEquals(longReplyModel, settings.replyModel)

        val pool = ModelPool(
            enabled = true,
            models = listOf(PoolModel(id = longReplyModel, score = 40.0)),
        )

        var endpointsAvailable = true
        val keeper = PoolKeeper(
            store = store,
            clock = clock,
            pool = { pool },
            endpoints = {
                if (endpointsAvailable) {
                    listOf(EndpointInfo("Cheap", 0.05, 0.20, 0, 1.0))
                } else {
                    emptyList()
                }
            },
            probe = { id ->
                if (endpointsAvailable) {
                    LlmResult("ok", id, "Cheap", 1, 1, 0, 0.0, 1)
                } else {
                    throw LlmException("No endpoints found matching your data policy", 404)
                }
            },
        )

        val first = keeper.refresh(force = true)
        assertEquals(1, first.size)
        assertTrue(first.single().ok, "the selected long model should initially be available")
        val firstState = keeper.state(longReplyModel)
        assertTrue(firstState?.ok == true, "the successful state should be stored under the exact model ID")

        endpointsAvailable = false
        clock.advance(60_000L)

        val second = keeper.refresh(force = true)
        assertEquals(1, second.size)
        assertFalse(second.single().ok, "the same model should become unavailable when no eligible endpoint remains")
        val stored = keeper.state(longReplyModel)
        assertEquals(second.single(), stored, "state should be read back for the exact selected model ID")
        assertEquals(longReplyModel, settings.replyModel, "selection must remain unchanged")
    }
}
