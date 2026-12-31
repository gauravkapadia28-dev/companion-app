package com.companionapp.core

import kotlinx.coroutines.test.runTest
import okhttp3.mockwebserver.MockWebServer
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class PreviewRefusalTest {
    @Test
    fun previewIsRefusedBeforeTransportWhenAllowanceIsTooSmall() = runTest {
        val server = MockWebServer()
        server.start()
        try {
            val store = InMemoryStore()
            val clock = FixedClock(1_234_567L)
            val behaviour = repoBehaviour()
            // Positive allowance, deliberately too small to admit the preview's estimated charge.
            val settings = UserSettings(
                replyModel = "override/should-not-be-used",
                dailyCapUsd = 0.000001,
            )
            val client = OpenRouterClient({ "sk-test" }, server.url("/api/v1").toString().trimEnd('/'))
            val router = Router(client, store, { behaviour }, { settings }, clock)
            val engine = CompanionEngine(store, router, { behaviour }, { settings }, clock)

            val sample = "exact user sample\nwith spacing"
            val model = "recipient/one"
            val chatBefore = store.messagesAfter(0)
            val costsBefore = store.recentCosts(100)
            val settingsBefore = settings

            assertFailsWith<CapReachedException> {
                engine.preview(sample, model)
            }

            // Failure happened before transport: no calls at all.
            assertEquals(0, server.requestCount)

            // No cost was recorded and no spending occurred.
            assertEquals(costsBefore, store.recentCosts(100))
            assertEquals(0.0, store.costSince(0L))

            // Settings and Chat are unchanged.
            assertEquals(settingsBefore, settings)
            assertEquals(chatBefore, store.messagesAfter(0))
        } finally {
            server.shutdown()
        }
    }
}
