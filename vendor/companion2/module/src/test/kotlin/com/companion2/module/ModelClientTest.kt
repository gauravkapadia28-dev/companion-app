package com.companion2.module

import kotlinx.coroutines.test.runTest
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ModelClientTest {

    @Test
    fun parsesAReplyAndReadsItsOwnSpend() = runTest {
        val server = MockWebServer()
        server.enqueue(MockResponse().setBody("""
            {"choices":[{"message":{"role":"assistant","content":"hello again"}}],
             "usage":{"prompt_tokens":20,"completion_tokens":8,"cost":0.000123}}
        """.trimIndent()))
        server.start()
        val client = OpenRouterClient({ "k" }, baseUrl = server.url("/v1").toString())
        val reply = client.complete("deepseek-flash", "sys", listOf("hi"), 100, 0.5)
        assertEquals("hello again", reply.text)
        assertEquals(20, reply.promptTokens)
        assertEquals(8, reply.completionTokens)
        assertEquals(0.000123, reply.costUsd, 1e-12)
        val req = server.takeRequest()
        assertEquals("/v1/chat/completions", req.path)
        assertTrue(req.getHeader("Authorization")!!.startsWith("Bearer "))
        assertTrue(req.body.readUtf8().contains("\"model\":\"deepseek-flash\""))
        server.shutdown()
    }

    @Test
    fun requestUsesOpenRouterBaseUrlAndBearerHeader() = runTest {
        val server = MockWebServer()
        server.enqueue(MockResponse().setBody("""
            {"choices":[{"message":{"content":"ok"}}],
             "usage":{"prompt_tokens":1,"completion_tokens":1,"cost":0.0}}
        """.trimIndent()))
        server.start()
        val client = OpenRouterClient({ "secret" }, baseUrl = server.url("/api/v1").toString())
        client.complete("some-model", "sys", listOf("hi"), 10, 0.5)
        val req = server.takeRequest()
        assertEquals(server.hostName, req.requestUrl!!.host)
        assertEquals("/api/v1/chat/completions", req.path)
        assertEquals("Bearer secret", req.getHeader("Authorization"))
        assertTrue(req.body.readUtf8().contains("\"model\":\"some-model\""))
        server.shutdown()
    }

    @Test
    fun missingUsageCostIsTheUnknownMarker() = runTest {
        val server = MockWebServer()
        server.enqueue(MockResponse().setBody("""
            {"choices":[{"message":{"content":"hi"}}],
             "usage":{"prompt_tokens":1,"completion_tokens":1}}
        """.trimIndent()))
        server.start()
        val client = OpenRouterClient({ "k" }, baseUrl = server.url("/v1").toString())
        val reply = client.complete("m", "sys", listOf("hi"), 10, 0.5)
        assertEquals(-1.0, reply.costUsd, 0.0)
        server.shutdown()
    }

    @Test
    fun anErrorCarriesTheStatusAndAClassifiedReason() = runTest {
        val server = MockWebServer()
        server.enqueue(MockResponse().setResponseCode(401).setBody("{\"error\":{\"code\":\"invalid_api_key\",\"message\":\"bad key\"}}"))
        server.start()
        val client = OpenRouterClient({ "k" }, baseUrl = server.url("/v1").toString())
        val e = runCatching { client.complete("m", "sys", listOf("hi"), 100, 0.5) }.exceptionOrNull()
        assertTrue(e is ModelException && e.status == 401)
        assertEquals("invalid_api_key", (e as ModelException).reason)
        server.shutdown()
    }

    @Test
    fun errorHygieneKeepsBodiesOutOfExceptions() = runTest {
        val huge = "x".repeat(50_000)
        val body = """{"error":{"code":"invalid_request_error","message":"prompt was: SECRET_PROMPT session-123 variant-9 $huge"}}"""
        val server = MockWebServer()
        server.enqueue(MockResponse().setResponseCode(400).setBody(body))
        server.start()
        val client = OpenRouterClient({ "k" }, baseUrl = server.url("/v1").toString())
        val e = runCatching { client.complete("m", "sys", listOf("SECRET_PROMPT"), 100, 0.5) }.exceptionOrNull()
        assertTrue(e is ModelException)
        val me = e as ModelException
        assertEquals(400, me.status)
        assertTrue(me.reason!!.length <= 120)
        assertFalse(me.message!!.contains("SECRET_PROMPT"))
        assertFalse(me.message!!.contains("session-123"))
        assertFalse(me.message!!.contains("variant-9"))
        assertTrue(me.debugBody == null)
        server.shutdown()
    }

    @Test
    fun debugBodyIsOnlyCapturedWhenExplicitlyEnabled() = runTest {
        val body = "{\"error\":{\"code\":\"bad\",\"message\":\"detail\"}}"
        val server = MockWebServer()
        server.enqueue(MockResponse().setResponseCode(400).setBody(body))
        server.start()
        val client = OpenRouterClient({ "k" }, baseUrl = server.url("/v1").toString(), captureDebugBodies = true)
        val e = runCatching { client.complete("m", "sys", listOf("hi"), 100, 0.5) }.exceptionOrNull()
        assertTrue(e is ModelException)
        assertEquals(body, (e as ModelException).debugBody)
        server.shutdown()
    }

    @Test
    fun noKeyFailsBeforeAnyCall() = runTest {
        val client = OpenRouterClient({ null })
        val e = runCatching { client.complete("m", "sys", listOf("hi"), 100, 0.5) }.exceptionOrNull()
        assertTrue(e is ModelException && e.message!!.contains("No module key"))
    }

    @Test
    fun mainSourcesUseOnlyOpenRouterAndOneModelClientImplementation() {
        val mainDir = findMainSourceDir()
        val forbidden = listOf(
            "api.deepseek.com",
            "api.openai.com",
            "api.anthropic.com",
            "api.moonshot.cn",
            "dashscope",
            "generativelanguage",
        )
        val files = mainDir.walkTopDown().filter { it.isFile && it.extension == "kt" }.toList()
        assertTrue(files.isNotEmpty(), "expected main Kotlin sources under $mainDir")
        for (file in files) {
            val text = file.readText()
            for (needle in forbidden) {
                assertFalse(text.contains(needle), "forbidden vendor-direct endpoint '$needle' in ${file.path}")
            }
        }
        // A ModelClient IMPLEMENTATION ends its (balanced) primary constructor with `: ModelClient`.
        // A constructor PARAMETER of type ModelClient (SessionManager) must not match.
        val implRegex = Regex("""class\s+(\w+)\s*\((?:[^()]|\([^()]*\))*\)\s*:\s*ModelClient\b""")
        val impls = files.flatMap { file ->
            implRegex.findAll(file.readText()).map { it.groupValues[1] }.toList()
        }.toSet()
        assertEquals(setOf("OpenRouterClient"), impls)
    }

    private fun findMainSourceDir(): File {
        var dir: File? = File(System.getProperty("user.dir")).absoluteFile
        while (dir != null) {
            val direct = File(dir, "src/main/kotlin")
            if (direct.isDirectory) return direct
            val nested = File(dir, "module/src/main/kotlin")
            if (nested.isDirectory) return nested
            dir = dir.parentFile
        }
        error("could not locate src/main/kotlin from ${System.getProperty("user.dir")}")
    }
}