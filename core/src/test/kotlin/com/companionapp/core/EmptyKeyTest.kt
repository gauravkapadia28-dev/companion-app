package com.companionapp.core

import kotlinx.coroutines.test.runTest
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class EmptyKeyTest {
    private val okBody =
        """{"id":"x","model":"test/model","provider":"Mock","choices":[{"message":{"role":"assistant","content":"ok"}}],"usage":{"prompt_tokens":1,"completion_tokens":1,"cost":0.0}}"""

    @Test fun blankAndWhitespaceKeysNeverReachTransport() = runTest {
        val server = MockWebServer()
        server.start()
        try {
            val base = server.url("/api/v1").toString().trimEnd('/')
            for (bad in listOf(null, "", "   ", "\t\n")) {
                val client = OpenRouterClient({ bad }, base)
                assertFailsWith<LlmException> {
                    client.chat("test/model", listOf(ChatMessage("user", "hi")), 8, 0.0, ProviderPolicy(), null)
                }
                assertFailsWith<LlmException> {
                    client.embed("test/model", listOf("hi"), ProviderPolicy())
                }
                assertFailsWith<LlmException> {
                    client.generateImage("test/image", "a quiet street")
                }
                val web = DeepSeekWeb({ bad }, base)
                assertFailsWith<WebException> {
                    web.search("railway maps", 3)
                }
                assertEquals(0, server.requestCount, "blank key $bad must not reach transport")
            }
        } finally {
            server.shutdown()
        }
    }

    @Test fun nonblankKeyMakesOneChatCall() = runTest {
        val server = MockWebServer()
        server.enqueue(MockResponse().setBody(okBody))
        server.start()
        try {
            val base = server.url("/api/v1").toString().trimEnd('/')
            val client = OpenRouterClient({ "sk-fictional-test-token" }, base)
            val result = client.chat("test/model", listOf(ChatMessage("user", "hi")), 8, 0.0, ProviderPolicy(), null)
            assertEquals(1, server.requestCount)
            val req = server.takeRequest()
            assertTrue(req.path!!.endsWith("/chat/completions"))
            assertEquals("Bearer sk-fictional-test-token", req.getHeader("Authorization"))
            assertEquals("ok", result.text)
        } finally {
            server.shutdown()
        }
    }
}
