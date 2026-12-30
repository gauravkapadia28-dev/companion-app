package com.companionapp.core

import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class TwoRecipientsTest {
    @Test
    fun previewSendsOnlyExactSampleToTwoRecipients() = runTest {
        val server = MockWebServer()
        server.enqueue(MockResponse().setBody(reply("first plain reply")))
        server.enqueue(MockResponse().setBody(reply("second plain reply")))
        server.start()
        try {
            val store = InMemoryStore()
            val clock = FixedClock(1_234_567L)
            val behaviour = repoBehaviour()
            val settings = UserSettings(replyModel = "override/should-not-be-used")
            val client = OpenRouterClient({ "sk-test" }, server.url("/api/v1").toString().trimEnd('/'))
            val router = Router(client, store, { behaviour }, { settings }, clock)
            val engine = CompanionEngine(store, router, { behaviour }, { settings }, clock)

            val privateMarker = "PRIVATE_CARD_MEMORY_HISTORY_TIME_MARKER"
            val sample = "exact user sample\nwith spacing"
            val before = store.messagesAfter(0)
            val models = listOf("recipient/one", "recipient/two")

            val results = models.map { model -> async { engine.preview(sample, model) } }.awaitAll()

            assertEquals(listOf("first plain reply"), results[0])
            assertEquals(listOf("second plain reply"), results[1])
            assertEquals(before, store.messagesAfter(0))
            assertEquals(2, server.requestCount)

            val requests = CopyOnWriteArrayList<String>()
            repeat(2) { requests.add(server.takeRequest().body.readUtf8()) }
            val capturedModels = requests.map { Json.parseToJsonElement(it).jsonObject["model"]!!.jsonPrimitive.content }
            assertEquals(models.toSet(), capturedModels.toSet())
            assertTrue(requests.all { privateMarker !in it })
            requests.forEach { body ->
                val messages = Json.parseToJsonElement(body).jsonObject["messages"]!!.jsonArray
                assertEquals(1, messages.size)
                val message = messages.single().jsonObject
                assertEquals("user", message["role"]!!.jsonPrimitive.content)
                assertEquals(sample, message["content"]!!.jsonPrimitive.content)
                assertFalse(message.containsKey("image_url"))
            }
        } finally {
            server.shutdown()
        }
    }

    private fun reply(text: String): String =
        """{"model":"mock/model","choices":[{"message":{"role":"assistant","content":"$text"}}]}"""
}
