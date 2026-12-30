package com.companionapp.core

import kotlinx.coroutines.test.runTest
import okhttp3.mockwebserver.MockWebServer
import kotlin.test.Test
import kotlin.test.assertEquals

class EstimateTest {
    @Test
    fun previewEstimateDependsOnSampleAndRecipientsWithoutSideEffects() = runTest {
        val server = MockWebServer()
        server.start()
        try {
            val store = InMemoryStore()
            val clock = FixedClock(1_234_567L)
            val behaviour = repoBehaviour()
            val settings = UserSettings(dailyCapUsd = 10.0)
            val client = OpenRouterClient({ "sk-test" }, server.url("/api/v1").toString().trimEnd('/'))
            val router = Router(client, store, { behaviour }, { settings }, clock)

            val chatBefore = store.messagesAfter(0)
            val costsBefore = store.recentCosts(100)
            val one = router.estimatePreview("a short sample", 1)
            val two = router.estimatePreview("a short sample", 2)
            val longer = router.estimatePreview("a much longer sample with more characters", 1)

            assertEquals(0, server.requestCount)
            assertEquals(costsBefore, store.recentCosts(100))
            assertEquals(0.0, store.costSince(0L))
            assertEquals(chatBefore, store.messagesAfter(0))
            assertEquals(2 * one, two, 1e-12)
            assert(longer > one)
            assertEquals(0.0, router.estimatePreview("anything", 0))
        } finally {
            server.shutdown()
        }
    }
}
