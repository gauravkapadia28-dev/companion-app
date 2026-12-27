package com.companionapp.core

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ProviderRolesTest {
    private val hello = listOf(ChatMessage("user", "hello"))
    private val or = ProviderServices.OPENROUTER
    private val both = ProviderRole.entries.toSet()
    private val chatOnly = setOf(ProviderRole.CHAT)
    private val helpOnly = setOf(ProviderRole.HELP)

    private class MemorySafe(vararg keys: Pair<String, String>) : KeySafe {
        val keys = mutableMapOf(*keys)
        var roles: String? = null
        var failKeys = false
        var failRoles = false
        override fun read(keyId: String) = keys[keyId]
        override fun write(keyId: String, key: String?): Boolean {
            if (failKeys && key != null) return false
            if (key == null) keys.remove(keyId) else keys[keyId] = key
            return true
        }
        override fun readRoles() = roles
        override fun writeRoles(json: String?): Boolean { if (failRoles) return false; roles = json; return true }
    }

    private class Sent(val host: String, val path: String, val key: String?, val body: String)

    private class Rig(val safe: MemorySafe) {
        val store = InMemoryStore()
        val roles = ProviderRoles(safe, store)
        val sent = CopyOnWriteArrayList<Sent>()
        val server = MockWebServer()
        val settings = UserSettings(dailyCapUsd = 5.0)
        lateinit var router: Router
        lateinit var engine: CompanionEngine
    }

    private fun rig(safe: MemorySafe, block: suspend Rig.() -> Unit) = runBlocking {
        val r = Rig(safe)
        r.server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                r.sent += Sent(request.requestUrl!!.host, request.path!!, request.getHeader("Authorization")?.removePrefix("Bearer "), request.body.readUtf8())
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
            r.engine = CompanionEngine(r.store, r.router, { b }, { r.settings }, clock)
            r.block()
        } finally { r.server.shutdown() }
    }

    @Test fun everyJobHasExactlyOneRole() {
        val jobs = repoBehaviour().models.jobs.keys
        assertEquals(emptySet(), JobRoles.CHAT intersect JobRoles.HELP)
        assertEquals(emptySet(), jobs - JobRoles.CHAT - JobRoles.HELP, "a job without a role")
        assertEquals(emptySet(), JobRoles.CHAT + JobRoles.HELP - jobs, "a role for a job that doesn't exist")
    }

    @Test fun servicesThatCannotBeUsedSayWhy() {
        assertNull(or.problem(ProviderUse.CHAT))
        assertNull(or.problem(ProviderUse.HELP))
        assertNull(ProviderServices.DEEPSEEK.problem(ProviderUse.SEARCH))
        for (use in listOf(ProviderUse.CHAT, ProviderUse.HELP)) for (s in listOf(ProviderServices.DEEPSEEK, ProviderServices.REFUSELESS))
            assertTrue(!s.problem(use).isNullOrBlank())
        val keeps = or.copy(zeroRetention = false)
        assertTrue("may keep" in keeps.problem(ProviderUse.CHAT)!!)
    }

    @Test fun theKeyAlreadyOnThePhoneFillsBothRolesAndTheSearchKeyFillsNeither() {
        val old = ProviderRoles(MemorySafe("openrouter" to "sk-old", "deepseek" to "sk-ds"), InMemoryStore())
        assertEquals("sk-old", old.credential(ProviderRole.CHAT).key)
        assertEquals("sk-old", old.credential(ProviderRole.HELP).key)
        assertFalse(old.assign(ProviderRole.CHAT, "deepseek"))
        assertEquals(setOf("openrouter", "deepseek"), old.savedKeys().map { it.service }.toSet())
        assertFalse(ProviderRoles(MemorySafe("deepseek" to "sk-ds"), InMemoryStore()).ready(ProviderRole.CHAT))
    }

    @Test fun separateKeysGoToTheirOwnJobsAndAreRecorded() = rig(MemorySafe()) {
        assertTrue(roles.saveAndUse(or, "sk-chat", chatOnly))
        assertTrue(roles.saveAndUse(or, "sk-help", helpOnly))
        router.call("compose", hello)
        router.call("field_suggest", hello)
        router.embed(listOf("x"))
        assertEquals(listOf("sk-chat", "sk-help", "sk-chat"), sent.map { it.key })
        assertTrue(sent.all { it.host == server.hostName })
        assertEquals(listOf("/api/v1/chat/completions", "/api/v1/chat/completions", "/api/v1/embeddings"), sent.map { it.path })
        assertTrue(sent.all { """"zdr":true""" in it.body && """"data_collection":"deny"""" in it.body })
        val log = store.recentCosts(5).reversed()
        assertEquals(listOf("chat", "help", "chat"), log.map { it.purpose })
        assertEquals(listOf(ProviderRole.CHAT, ProviderRole.HELP, ProviderRole.CHAT).map { roles.assignment(it)!!.keyId }, log.map { it.keyId })
        assertTrue(log.all { it.service == "openrouter" && "sk-" !in it.toString() })
    }

    @Test fun oneSharedKeyStillRecordsEachPurpose() = rig(MemorySafe("openrouter" to "sk-one")) {
        router.call("compose", hello)
        router.call("fill_rest", hello)
        assertEquals(listOf("sk-one", "sk-one"), sent.map { it.key })
        assertEquals(listOf("chat", "help"), store.recentCosts(5).reversed().map { it.purpose })
    }

    @Test fun aRoleWithNothingAssignedMakesNoCallAndSaysSo() = rig(MemorySafe("openrouter" to "sk-one")) {
        assertTrue(roles.clear(ProviderRole.HELP))
        val e = assertFailsWith<NoProviderException> { router.call("profile_draft", hello) }
        assertEquals(ProviderRole.HELP, e.role)
        assertTrue("In-app help" in e.message!!)
        assertFailsWith<NoProviderException> { engine.suggestField(CharacterCard(name = "Mina"), "interests") }
        assertTrue(sent.isEmpty())
        assertTrue(store.recentCosts(5).isEmpty() && router.ledger.beingChecked().isEmpty())
        router.call("compose", hello)
        roles.clear(ProviderRole.CHAT)
        roles.saveAndUse(or, "sk-help", helpOnly)
        assertFailsWith<NoProviderException> { router.call("compose", hello) }
        assertFailsWith<NoProviderException> { router.embed(listOf("x")) }
        assertFailsWith<NoProviderException> { router.endpointsOf("x/y") }
        assertEquals(emptyList(), router.refreshPoolIfDue())
        assertEquals(1, sent.size)
        assertNull(store.get(PoolKeeper.KEY_LAST), "a missing key says nothing about the models")
    }

    @Test fun aSwitchPartWayStopsTheTaskInsteadOfMovingItToTheNewKey() = rig(MemorySafe("openrouter" to "sk-old")) {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                sent += Sent("", "", request.getHeader("Authorization")?.removePrefix("Bearer "), "")
                roles.saveAndUse(or, "sk-new", chatOnly)
                return MockResponse().setResponseCode(503)
            }
        }
        assertFailsWith<NoProviderException> { router.call("compose", hello) }
        assertEquals(listOf<String?>("sk-old"), sent.map { it.key })
    }

    @Test fun changingOneRoleLeavesTheOtherAndOnlyChatMovesItsVersion() {
        val store = InMemoryStore()
        val safe = MemorySafe("openrouter" to "sk-old")
        val roles = ProviderRoles(safe, store)
        assertEquals(0L, ProviderRoles.chatVersion(store))
        assertTrue(roles.saveAndUse(or, "sk-help", helpOnly))
        assertEquals(0L, ProviderRoles.chatVersion(store))
        assertEquals("sk-old", roles.credential(ProviderRole.CHAT).key)
        assertTrue(roles.assign(ProviderRole.CHAT, roles.assignment(ProviderRole.HELP)!!.keyId))
        assertEquals("1", store.get("roles.chat_version"))
        assertTrue(roles.assign(ProviderRole.CHAT, "openrouter"))
        assertEquals(2L, ProviderRoles.chatVersion(store), "going back is still a change")
        assertTrue(roles.assign(ProviderRole.CHAT, "openrouter"))
        assertEquals(2L, ProviderRoles.chatVersion(store))
        val reopened = ProviderRoles(safe, store)
        assertEquals("sk-help", reopened.credential(ProviderRole.HELP).key)
        assertEquals("sk-old", reopened.credential(ProviderRole.CHAT).key)
    }

    @Test fun removingASharedKeyClearsBothRolesAndItsIdIsNotReused() {
        val roles = ProviderRoles(MemorySafe(), InMemoryStore())
        roles.saveAndUse(or, "sk-one", both)
        val id = roles.assignment(ProviderRole.CHAT)!!.keyId
        assertEquals(ProviderRole.entries.toList(), roles.usesOf(id))
        assertTrue(roles.removeKey(id))
        assertFalse(roles.ready(ProviderRole.CHAT) || roles.ready(ProviderRole.HELP))
        roles.saveAndUse(or, "sk-two", both)
        assertNotEquals(id, roles.assignment(ProviderRole.CHAT)!!.keyId)
        assertFalse("sk-" in roles.credential(ProviderRole.CHAT).toString())
    }

    @Test fun aFailedSaveOrSwitchKeepsTheOldKey() = runBlocking {
        for (fail in listOf<(MemorySafe) -> Unit>({ it.failKeys = true }, { it.failRoles = true })) {
            val safe = MemorySafe("openrouter" to "sk-old")
            val roles = ProviderRoles(safe, InMemoryStore())
            fail(safe)
            val out = roles.promotion(both, replace = true) { KeyCheck.KeyOk(null, null, null) }.attempt("sk-new")
            assertIs<KeyPromotion.Outcome.SaveFailed>(out)
            assertEquals("sk-old", roles.credential(ProviderRole.CHAT).key)
            assertEquals("sk-old", ProviderRoles(safe, InMemoryStore()).credential(ProviderRole.HELP).key)
            assertEquals(setOf("sk-old"), safe.keys.values.toSet())
        }
    }

    @Test fun replacingUsesTheNewKeyForBothRolesAndDropsTheOldOne() = rig(MemorySafe("openrouter" to "sk-old")) {
        val out = roles.promotion(both, replace = true) { router.checkCandidate(it) }.attempt("sk-new")
        assertIs<KeyPromotion.Outcome.Promoted>(out)
        assertTrue(sent.isNotEmpty() && sent.all { it.key == "sk-new" })
        assertEquals("check", store.recentCosts(5).single().purpose)
        assertEquals("sk-new", roles.credential(ProviderRole.HELP).key)
        assertEquals(listOf("sk-new"), safe.keys.values.toList())
    }

    @Test fun cancellingOrFinishingLateChangesNothing() = runBlocking {
        val safe = MemorySafe("openrouter" to "sk-old")
        val store = InMemoryStore()
        val roles = ProviderRoles(safe, store)
        val gate = CompletableDeferred<KeyCheck>()
        val chat = roles.promotion(chatOnly) { gate.await() }

        val cancelled = launch { chat.attempt("sk-cancelled") }
        yield(); cancelled.cancel(); cancelled.join()
        assertEquals("sk-old", roles.credential(ProviderRole.CHAT).key)

        val left = chat.begin("sk-left")
        val leaving = async { chat.complete(left) }
        yield(); chat.abandon(left)
        val late = chat.begin("sk-late")
        val lateResult = async { chat.complete(late) }
        yield()
        // Another screen changed Chat while this check was still running.
        roles.clear(ProviderRole.CHAT)
        gate.complete(KeyCheck.KeyOk(null, null, null))
        assertFalse(leaving.await() is KeyPromotion.Outcome.Promoted)
        assertIs<KeyPromotion.Outcome.Stale>(lateResult.await())
        assertNull(roles.assignment(ProviderRole.CHAT))
        assertEquals("sk-old", roles.credential(ProviderRole.HELP).key)
        assertEquals(setOf("sk-old"), safe.keys.values.toSet())
    }
}
