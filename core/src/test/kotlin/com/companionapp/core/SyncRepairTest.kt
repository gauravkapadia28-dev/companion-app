package com.companionapp.core

import kotlinx.coroutines.test.runTest
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer
import java.io.File
import java.time.LocalDate
import java.time.LocalTime
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Repair F-09, F-15, F-17: eligible release choice, ignored-cached-release safety, catalogue validation and rollback. */
class SyncRepairTest {
    private val repoDir = listOf(File("../behaviour"), File("behaviour")).first { it.exists() }
    private fun repoFiles(): Map<String, String> = repoDir.walkTopDown().filter { it.isFile }
        .associate { it.relativeTo(repoDir).path.replace(File.separatorChar, '/') to it.readText() }
    private val bundled = repoFiles()
    private val v0 = bundled.getValue("VERSION").trim().toInt()

    private class FakeSource(
        private val tags: List<String>,
        private val files: Map<String, Map<String, String>>,
        private val revokedTags: Set<String> = emptySet(),
        private val minBuild: Map<String, Int> = emptyMap(),
    ) : BehaviourSource {
        override suspend fun tags(): List<String> = tags
        override suspend fun files(tag: String): Map<String, String> = files.getValue(tag)
        override suspend fun revoked(): Set<String> = revokedTags
        override suspend fun minAppBuild(tag: String): Int? = minBuild[tag]
    }

    private fun release(version: Int, minApp: Int? = null, change: (MutableMap<String, String>) -> Unit = {}): Map<String, String> {
        val f = repoFiles().toMutableMap()
        f["VERSION"] = "$version\n"
        f["prompts/compose_system.txt"] = f.getValue("prompts/compose_system.txt") + "\n(v$version)"
        if (minApp != null) f["MIN_APP_BUILD"] = "$minApp\n" else f.remove("MIN_APP_BUILD")
        change(f)
        return f
    }

    private fun sync(src: BehaviourSource, appBuild: Int = 200, store: Store = InMemoryStore()) =
        BehaviourSync(store, { bundled[it] }, FixedClock(0), appBuild) { src }

    @Test fun newestCompatibleReleaseIsChosenAndIncompatibleNewestNeverBlocksOrMarksBad() = runTest {
        val v25 = "behaviour-v${v0 + 1}"
        val v26 = "behaviour-v${v0 + 2}"
        val f25 = release(v0 + 1)
        // v26 needs a newer app via both the source hint and its own MIN_APP_BUILD file.
        val f26 = release(v0 + 2, minApp = 999)
        val src = FakeSource(listOf(v26, v25), mapOf(v25 to f25, v26 to f26), minBuild = mapOf(v25 to 100, v26 to 999))
        val s = sync(src, appBuild = 200)
        assertEquals("Switched to $v25.", s.check())
        assertTrue(s.current().prompt("compose_system").endsWith("(v${v0 + 1})"))
        assertFalse(v26 in s.state().bad, "an incompatible newer release is not marked bad")

        // Both compatible: the newer one wins.
        val both = sync(FakeSource(listOf(v25, v26), mapOf(v25 to f25, v26 to release(v0 + 2, minApp = 150))), appBuild = 300)
        assertEquals("Switched to $v26.", both.check())

        // Both incompatible: nothing switches, no bad marks, clear waiting message.
        val none = sync(FakeSource(listOf(v25, v26), mapOf(v25 to f25, v26 to f26),
            minBuild = mapOf(v25 to 500, v26 to 999)), appBuild = 10)
        val line = none.check()
        assertTrue("needs app build" in line, line)
        assertNull(none.state().active)
        assertTrue(none.state().bad.isEmpty())
    }

    @Test fun equalVersionCachedReleaseIsIgnoredAndNeverPenalised() = runTest {
        val store = InMemoryStore()
        val cached = release(v0) { it["prompts/compose_system.txt"] = it.getValue("prompts/compose_system.txt") + "\n(cached$v0)" }
        val FILES = MapSerializer(String.serializer(), String.serializer())
        store.putRecord(BehaviourSync.K_RELEASE, "behaviour-v$v0", lenientJson.encodeToString(FILES, cached))
        store.put(BehaviourSync.KEY_STATE, lenientJson.encodeToString(SyncState.serializer(),
            SyncState(active = "behaviour-v$v0", switchedAt = 100L, failuresSinceSwitch = 0)))
        val s = BehaviourSync(store, { bundled[it] }, FixedClock(1000L), 200) { null }
        assertFalse("(cached$v0)" in s.current().prompt("compose_system"), "bundled copy wins over an equal cached release")
        repeat(4) { assertNull(s.noteOutcome(false), "an ignored equal-version cached release is never penalised") }
        val st = s.state()
        assertFalse("behaviour-v$v0" in st.bad)
        assertEquals(0, st.failuresSinceSwitch)
    }

    @Test fun syncRefusesMalformedWrongFieldInvalidSetsOrUnverifiedCatalogueReleases() = runTest {
        val v25 = "behaviour-v${v0 + 1}"
        fun srcWith(change: (MutableMap<String, String>) -> Unit) =
            FakeSource(listOf(v25), mapOf(v25 to release(v0 + 1, change = change)))

        val malformed = sync(srcWith { it["settings/options_work.json"] = "{ not json" })
        assertTrue("options_work.json doesn't parse" in malformed.check(), malformed.state().lastResult)
        assertTrue(v25 in malformed.state().bad)
        assertNull(malformed.state().active)

        val wrongField = sync(srcWith { it["settings/options_work.json"] = """{"field":"home"}""" })
        assertTrue("has field 'home'" in wrongField.check(), wrongField.state().lastResult)

        val invalid = sync(srcWith { f ->
            f["settings/options_work.json"] = f.getValue("settings/options_work.json")
                .replaceFirst(Regex("""\"text\":\s*\"[^\"]*\""""), "\"text\": \"\"")
        })
        assertTrue("is invalid" in invalid.check(), invalid.state().lastResult)

        val sets = sync(srcWith { f ->
            f["settings/options_work.json"] = f.getValue("settings/options_work.json")
                .replaceFirst(Regex("\"id\":\\s+\"work_baker\","), "\"id\": \"work_baker\", \"sets\": {\"sleepShift\": \"6\"},")
        })
        assertTrue("sets unknown 'sleepShift'" in sets.check(), sets.state().lastResult)

        val fallback = sync(srcWith { f ->
            f["settings/models.json"] = f.getValue("settings/models.json")
                .replaceFirst("\"decide\": {", "\"decide\": { \"nonZdrFallback\": \"paid/any-model\",")
        })
        assertTrue("non-zero-retention" in fallback.check(), fallback.state().lastResult)

        // Documented compatibility policy: an absent optional catalogue file is allowed for older releases.
        val missing = sync(srcWith { it.remove("settings/options_friends.json") })
        assertEquals("Switched to $v25.", missing.check())
        // A valid release still switches.
        val valid = sync(FakeSource(listOf(v25), mapOf(v25 to release(v0 + 1))))
        assertEquals("Switched to $v25.", valid.check())
    }

    @Test fun attributableReplyFailuresRollBackButNetworkAuthCapAndOutageDoNot() = runTest {
        assertTrue(isBehaviourFailure(LlmException("empty", OpenRouterClient.EMPTY_REPLY)))
        assertTrue(isBehaviourFailure(LlmException("bad prompt", 400)))
        assertTrue(isBehaviourFailure(LlmException("model missing", 404)))
        assertFalse(isBehaviourFailure(java.io.IOException("network down")))
        assertFalse(isBehaviourFailure(LlmException("bad key", 401)))
        assertFalse(isBehaviourFailure(LlmException("out of credit", 402)))
        assertFalse(isBehaviourFailure(CapReachedException(1.0, 1.0)))
        assertFalse(isBehaviourFailure(kotlinx.coroutines.CancellationException("cancelled")))
        assertFalse(isBehaviourFailure(LlmException("no zero-retention provider", 404, "No endpoints")))
        assertFalse(isBehaviourFailure(LlmException("provider down", 503)))

        val readJson = """{"wants":"chat","mood":"fine","tone":"light","situation":"chat","matters":1,"topics":["life"],"query":"life","needs_reply":true,"sincere_ai_question":false,"crisis":false,"note":""}"""
        val at = FixedClock(0).at(LocalDate.of(2026, 12, 12), LocalTime.of(20, 0))
        val v25 = "behaviour-v${v0 + 1}"
        val settings = UserSettings(pacing = false, slipOneIn = 0.0, outreach = false, web = false, evolution = false, dailyCapUsd = 5.0)

        fun failingClient(fail: () -> Throwable) = object : OpenRouterClient({ "k" }) {
            override suspend fun chat(model: String, messages: List<ChatMessage>, maxTokens: Int, temperature: Double,
                                      policy: ProviderPolicy, reasoning: kotlinx.serialization.json.JsonObject?): LlmResult {
                if (messages.first().content.contains("You read the newest"))
                    return LlmResult(readJson, model, "P", 10, 5, 0, 0.0001, 5)
                throw fail()
            }
            override suspend fun embed(model: String, inputs: List<String>, policy: ProviderPolicy) =
                EmbedResult(inputs.map { FloatArray(4) }, model, "P", 1, 0.0, 1)
        }

        // Three attributable empty-reply failures after a switch roll the release back.
        val store1 = InMemoryStore()
        val clock1 = FixedClock(at)
        val sync1 = BehaviourSync(store1, { bundled[it] }, clock1, 200) { FakeSource(listOf(v25), mapOf(v25 to release(v0 + 1))) }
        assertEquals("Switched to $v25.", sync1.check())
        val engine1 = CompanionEngine(store1, Router(failingClient { LlmException("empty", OpenRouterClient.EMPTY_REPLY) },
            store1, { sync1.current() }, { settings }, clock1), { sync1.current() }, { settings }, clock1, Random(7))
        engine1.saveCharacter(CharacterCard(name = "Asha", userName = "G", stage = "middle"))
        repeat(3) { i ->
            clock1.time += 1_000
            engine1.receiveUserMessage("hello $i")
            val out = engine1.runDueExchange()
            assertTrue(out is ExchangeOutcome.Failed, "expected a failed exchange, got $out")
            assertTrue(out.byBehaviour, "an empty reply is attributable to the behaviour/model")
            sync1.noteOutcome(false)
        }
        assertTrue(v25 in sync1.state().bad)
        assertNull(sync1.state().active)
        assertEquals("$v0", sync1.current().version, "rollback restores the bundled behaviour")

        // Network IO failures after a switch never count toward rollback.
        val store2 = InMemoryStore()
        val clock2 = FixedClock(at)
        val sync2 = BehaviourSync(store2, { bundled[it] }, clock2, 200) { FakeSource(listOf(v25), mapOf(v25 to release(v0 + 1))) }
        assertEquals("Switched to $v25.", sync2.check())
        val engine2 = CompanionEngine(store2, Router(failingClient { java.io.IOException("network down") },
            store2, { sync2.current() }, { settings }, clock2), { sync2.current() }, { settings }, clock2, Random(7))
        engine2.saveCharacter(CharacterCard(name = "Asha", userName = "G", stage = "middle"))
        repeat(3) { i ->
            clock2.time += 1_000
            engine2.receiveUserMessage("hi $i")
            val out = engine2.runDueExchange()
            assertTrue(out is ExchangeOutcome.Failed)
            assertFalse(out.byBehaviour, "network IO is not attributable to behaviour")
            if (out.byBehaviour) sync2.noteOutcome(false)
        }
        assertEquals(0, sync2.state().failuresSinceSwitch)
        assertEquals(v25, sync2.state().active)
        assertEquals("${v0 + 1}", sync2.current().version)
    }
}
