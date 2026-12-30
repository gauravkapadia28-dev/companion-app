package com.companionapp.core

import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class SharedWireTest {
    private val hello = listOf(ChatMessage("user", "hello"))

    private class MemorySafe(vararg keys: Pair<String, String>) : KeySafe {
        val keys = mutableMapOf(*keys)
        var roles: String? = null
        override fun read(keyId: String) = keys[keyId]
        override fun write(keyId: String, key: String?): Boolean {
            if (key == null) keys.remove(keyId) else keys[keyId] = key
            return true
        }
        override fun readRoles() = roles
        override fun writeRoles(json: String?): Boolean { roles = json; return true }
    }

    private class Sent(val host: String, val path: String, val key: String?, val body: String)

    private class Rig(val safe: MemorySafe) {
        val store = InMemoryStore()
        val roles = ProviderRoles(safe, store)
        val sent = CopyOnWriteArrayList<Sent>()
        val server = MockWebServer()
        val settings = UserSettings(dailyCapUsd = 5.0)
        lateinit var router: Router
    }

    private fun rig(safe: MemorySafe, block: suspend Rig.() -> Unit) = runBlocking {
        val r = Rig(safe)
        r.server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val body = request.body.readUtf8()
                r.sent += Sent(request.requestUrl!!.host, request.path!!, request.getHeader("Authorization")?.removePrefix("Bearer "), body)
                return MockResponse().setBody(when {
                    request.path!!.endsWith("/key") -> """{"data":{"label":"k"}}"""
                    request.path!!.endsWith("/embeddings") -> """{"data":[{"embedding":[0.1]}],"usage":{"cost":0.001}}"""
                    else -> """{"id":"g","model":"m","choices":[{"message":{"content":"{\"options\":[\"tea\"]}"}}],"usage":{"cost":0.001}}"""
                })
            }
        }
        r.server.start()
        try {
            val clock = FixedClock(1_800_000_000_000L)
            val b = repoBehaviour()
            r.router = Router(OpenRouterClient({ null }, r.server.url("/api/v1").toString().trimEnd('/')), r.store, { b }, { r.settings }, clock, r.roles)
            r.block()
        } finally { r.server.shutdown() }
    }

    @Test fun sharedKeyComposeAndHelpRecordEachPurpose() = rig(MemorySafe("openrouter" to "sk-shared")) {
        router.call("compose", hello)
        router.call("field_suggest", hello)
        assertEquals(listOf("sk-shared", "sk-shared"), sent.map { it.key })
        assertTrue(sent.all { it.host == server.hostName })
        assertEquals(listOf("/api/v1/chat/completions", "/api/v1/chat/completions"), sent.map { it.path })
        val log = store.recentCosts(5).reversed()
        assertEquals(listOf("chat", "help"), log.map { it.purpose })
        assertEquals(ProviderRole.CHAT, JobRoles.roleOf("compose"))
        assertEquals(ProviderRole.HELP, JobRoles.roleOf("field_suggest"))
    }

    @Test fun fieldSuggestSendsDecodedFinalMessageWithPurposeHostCredentialAndPrivacy() = rig(MemorySafe("openrouter" to "sk-shared")) {
        router.call("field_suggest", hello)
        val sentOne = sent.single()
        assertEquals(server.hostName, sentOne.host)
        assertEquals("sk-shared", sentOne.key)
        val body = lenientJson.parseToJsonElement(sentOne.body).jsonObject
        val messages = body["messages"]!!.jsonArray
        val finalMessage = messages.last().jsonObject
        assertEquals("user", finalMessage["role"]!!.jsonPrimitive.content)
        assertEquals("hello", finalMessage["content"]!!.jsonPrimitive.content)
        val provider = body["provider"] as JsonObject
        assertEquals("true", provider["zdr"]!!.jsonPrimitive.content)
        assertEquals("\"deny\"", provider["data_collection"]!!.toString())
        val log = store.recentCosts(5)
        assertEquals(listOf("help"), log.map { it.purpose })
        assertEquals("openrouter", log.single().service)
        assertEquals(roles.assignment(ProviderRole.HELP)!!.keyId, log.single().keyId)
        assertTrue("sk-shared" !in log.single().toString())
    }

    @Test fun deepSeekFetchSendsDecodedBodyWithIndependentSearchCredential() = runBlocking {
        val server = MockWebServer()
        server.enqueue(MockResponse().setBody("""{"title":"T","content":"c"}"""))
        server.start()
        try {
            val safe = MemorySafe("openrouter" to "sk-shared", ProviderRoles.SEARCH_KEY to "sk-search")
            val roles = ProviderRoles(safe, InMemoryStore())
            val saved = roles.savedKeys().single { it.id == ProviderRoles.SEARCH_KEY }
            assertEquals("sk-search", safe.read(saved.id))
            assertEquals("sk-shared", safe.read(ProviderRoles.FIRST_KEY))
            val searchKey = { safe.read(ProviderRoles.SEARCH_KEY) }
            val web = DeepSeekWeb(searchKey, server.url("/v1/tools").toString().trimEnd('/'))
            val page = web.fetch("https://a.example/1")
            assertEquals("T", page!!.title)
            val req = server.takeRequest()
            assertEquals("Bearer sk-search", req.getHeader("Authorization"))
            assertEquals("/v1/tools/fetch", req.path)
            val body = lenientJson.parseToJsonElement(req.body.readUtf8()).jsonObject
            assertEquals("https://a.example/1", body["url"]!!.jsonPrimitive.content)
            assertEquals(listOf("sk-search"), listOf(req.getHeader("Authorization")?.removePrefix("Bearer ")))
        } finally { server.shutdown() }
    }

    @Test fun deepSeekFetchDeniedWhenNoSearchKey() = runBlocking {
        val server = MockWebServer()
        server.start()
        try {
            val safe = MemorySafe("openrouter" to "sk-shared")
            val web = DeepSeekWeb({ safe.read(ProviderRoles.SEARCH_KEY) }, server.url("/v1/tools").toString().trimEnd('/'))
            val e = assertFailsWith<WebException> { web.fetch("https://a.example/1") }
            assertTrue("DeepSeek key" in (e.message ?: ""))
            assertEquals(0, server.requestCount)
        } finally { server.shutdown() }
    }
}
