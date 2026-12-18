package com.companionapp.core

import kotlinx.coroutines.test.runTest
import java.io.File
import java.time.LocalDate
import java.time.LocalTime
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Phase 7: behaviour sync, the router's fallbacks and turn-taking, export, wellbeing, deleting data, replay and the simulated week. */
class FinishTest {
    private val zc = FixedClock(0)
    private val day = LocalDate.of(2026, 12, 14)
    private fun at(d: LocalDate, h: Int, m: Int = 0) = zc.at(d, LocalTime.of(h, m))

    private val repoDir = listOf(File("../behaviour"), File("behaviour")).first { it.exists() }
    private fun repoFiles(): Map<String, String> = repoDir.walkTopDown().filter { it.isFile }
        .associate { it.relativeTo(repoDir).path.replace(File.separatorChar, '/') to it.readText() }

    private class FakeSource(val releases: MutableMap<String, Map<String, String>>) : BehaviourSource {
        var downloads = 0
        override suspend fun tags() = releases.keys.toList()
        override suspend fun files(tag: String): Map<String, String> { downloads++; return releases.getValue(tag) }
    }

    /** The version the app carries; releases in these tests are numbered from it. */
    private val v0 = repoFiles().getValue("VERSION").trim().toInt()

    private fun release(version: Int, change: (MutableMap<String, String>) -> Unit = {}): Map<String, String> =
        repoFiles().toMutableMap().also { it["VERSION"] = "$version\n"; it["prompts/compose_system.txt"] += "\n(v$version)"; change(it) }

    private val readJson = """{"wants":"chat","mood":"fine","tone":"light","situation":"banter","matters":1,"topics":[],"query":"","needs_reply":true,"sincere_ai_question":false,"crisis":false,"note":""}"""

    // ---- sync ----

    @Test fun syncSwitchesToNewerReleaseAndSkipsBroken() = runTest {
        val store = InMemoryStore()
        val clock = FixedClock(at(day, 9))
        val bundled = repoFiles()
        val src = FakeSource(mutableMapOf("behaviour-v${v0}" to release(v0), "v-other" to release(106)))
        val sync = BehaviourSync(store, { bundled[it] }, clock) { src }
        // The app already carries v0, so nothing to do.
        assertTrue(sync.check().startsWith("Up to date"))
        assertEquals(repoBehaviour().version, sync.current().version)

        src.releases["behaviour-v${v0 + 1}"] = release(v0 + 1)
        assertEquals("Switched to behaviour-v${v0 + 1}.", sync.check())
        assertEquals("${v0 + 1}", sync.current().version)
        assertTrue(sync.current().prompt("compose_system").endsWith("(v${v0 + 1})"))
        assertEquals("release behaviour-v${v0 + 1}", sync.describe())

        // A release missing a prompt is skipped and remembered as bad.
        src.releases["behaviour-v${v0 + 2}"] = release(v0 + 2) { it.remove("prompts/compose_system.txt") }
        assertTrue(sync.check().startsWith("Skipped behaviour-v${v0 + 2}"))
        assertTrue("behaviour-v${v0 + 2}" in sync.state().bad)
        assertEquals("${v0 + 1}", sync.current().version)
        val before = src.downloads
        sync.check()
        assertEquals(before, src.downloads, "a bad release isn't downloaded again")

        // A release whose VERSION doesn't match its tag is skipped too.
        src.releases["behaviour-v${v0 + 3}"] = release(v0 + 3) { it["VERSION"] = "13" }
        assertTrue(sync.check().contains("VERSION"))
    }

    @Test fun syncRollsBackAfterRepeatedFailures() = runTest {
        val store = InMemoryStore()
        val clock = FixedClock(at(day, 9))
        val bundled = repoFiles()
        val src = FakeSource(mutableMapOf("behaviour-v${v0}" to release(v0)))
        val sync = BehaviourSync(store, { bundled[it] }, clock) { src }
        sync.check()
        src.releases["behaviour-v${v0 + 1}"] = release(v0 + 1)
        sync.check()
        assertEquals("${v0 + 1}", sync.current().version)
        assertNull(sync.noteOutcome(false))
        assertNull(sync.noteOutcome(true), "a success resets the count")
        assertNull(sync.noteOutcome(false)); assertNull(sync.noteOutcome(false))
        val r = sync.noteOutcome(false)
        assertNotNull(r); assertTrue(r.startsWith("Rolled back from behaviour-v${v0 + 1}"))
        assertEquals("${v0}", sync.current().version)
        assertTrue(sync.check().startsWith("Up to date"), "the newer release isn't taken again")
        // A manual roll back goes to the app's own copy.
        sync.rollBack()
        assertEquals(repoBehaviour().version, sync.current().version)
        // No token: nothing happens.
        val none = BehaviourSync(InMemoryStore(), { bundled[it] }, clock) { null }
        assertTrue(none.check().startsWith("No GitHub token"))
    }

    @Test fun syncIgnoresFailuresLongAfterSwitch() = runTest {
        val clock = FixedClock(at(day, 9))
        val bundled = repoFiles()
        val sync = BehaviourSync(InMemoryStore(), { bundled[it] }, clock) { FakeSource(mutableMapOf("behaviour-v${v0}" to release(v0))) }
        sync.check()
        clock.advance(49 * 3_600_000L)
        repeat(5) { assertNull(sync.noteOutcome(false)) }
        assertEquals("${v0}", sync.current().version)
    }

    // ---- router ----

    private fun router(client: OpenRouterClient, settings: UserSettings, store: Store = InMemoryStore(), clock: Clock = FixedClock(at(day, 9))) =
        Router(client, store, { repoBehaviour() }, { settings }, clock)

    @Test fun routerFallsThroughAndFlagsMissingPrivateProviders() = runTest {
        val store = InMemoryStore()
        val tried = mutableListOf<String>()
        val client = object : OpenRouterClient({ "k" }) {
            override suspend fun chat(model: String, messages: List<ChatMessage>, maxTokens: Int, temperature: Double,
                                      policy: ProviderPolicy, reasoning: kotlinx.serialization.json.JsonObject?): LlmResult {
                tried += model
                assertTrue(policy.zdr); assertEquals("deny", policy.dataCollection)
                if (model == "a/first") throw LlmException("not found", 404, """{"error":{"message":"No endpoints found matching your data policy"}}""")
                if (model == "b/second") throw LlmException("busy", 503)
                return LlmResult("ok", model, "P", 1, 1, 0, 0.0, 1)
            }
        }
        val b = repoBehaviour()
        val base = b.models.jobs.getValue("compose")
        val withChain = Behaviour(b.version, b.prompts, b.models.copy(jobs = b.models.jobs + ("compose" to base.copy(model = "a/first",
            fallback = "b/second", fallbacks = listOf("c/third"))), defaultCycle = emptyMap()), b.timing, b.voice, b.guardrails,
            b.memory, b.life, b.outreach, b.scout, b.evolution, b.testing, b.loops, b.shaping, b.tags)
        val r = Router(client, store, { withChain }, { UserSettings() }, FixedClock(at(day, 9)))
        assertEquals(listOf("a/first", "b/second", "c/third"), r.chain("compose"))
        assertEquals("c/third", r.call("compose", listOf(ChatMessage("user", "hi"))).model)
        assertEquals(listOf("a/first", "b/second", "c/third"), tried)
        assertEquals(listOf("a/first"), r.privacyWarnings())
        assertEquals(listOf("x/only"), r.chain("compose", "x/only"))
    }

    @Test fun routerTakesTurns() = runTest {
        val client = FakeClient { _, _ -> "ok" }
        val clock = FixedClock(at(day, 9))
        val perCall = router(client, UserSettings(cycleModels = mapOf("compose" to listOf("m/one", "m/two")), cycleEach = "call"), clock = clock)
        val picks = (1..4).map { perCall.call("compose", listOf(ChatMessage("user", "x"))).model }
        assertEquals(listOf("m/one", "m/two", "m/one", "m/two"), picks)

        val perDay = router(client, UserSettings(cycleModels = mapOf("compose" to listOf("m/one", "m/two"))), clock = clock)
        val today = perDay.cyclePick("compose")
        assertEquals(today, perDay.cyclePick("compose"), "the same model all day")
        clock.advance(86_400_000L)
        assertTrue(perDay.cyclePick("compose") != today, "the other model tomorrow")
        // The job's own fallback stays behind the pick.
        assertEquals(repoBehaviour().models.jobs.getValue("compose").fallback, perDay.chain("compose").last())
    }

    @Test fun defaultCycleIsUsedWhenNoUserCycle() {
        val client = FakeClient { _, _ -> "ok" }
        val clock = FixedClock(at(day, 9))
        val b = repoBehaviour()
        val withDefault = Behaviour(b.version, b.prompts, b.models.copy(defaultCycle = mapOf("compose" to listOf("d/one", "d/two"))),
            b.timing, b.voice, b.guardrails, b.memory, b.life, b.outreach, b.scout, b.evolution, b.testing, b.loops, b.shaping, b.tags)
        val r = Router(client, InMemoryStore(), { withDefault }, { UserSettings() }, clock)
        val first = r.cyclePick("compose")
        assertTrue(first == "d/one" || first == "d/two", "picks from the behaviour's default cycle")
        assertEquals(first, r.cyclePick("compose"), "the same model all day")
        clock.advance(86_400_000L)
        assertTrue(r.cyclePick("compose") != first, "the other default model tomorrow")

        // A user cycle always wins.
        val user = Router(client, InMemoryStore(), { withDefault },
            { UserSettings(cycleModels = mapOf("compose" to listOf("u/one", "u/two"))) }, clock)
        val pick = user.cyclePick("compose")
        assertTrue(pick == "u/one" || pick == "u/two", "the user's list is used")
        assertTrue(user.chain("compose").none { it.startsWith("d/") })
    }

    // ---- export, wellbeing, deleting ----

    @Test fun cardRoundTripsThroughV2() {
        val card = CharacterCard(name = "Riya", userName = "Arjun", city = "Pune", work = "designer", interests = "baking",
            voice = VoiceProfile(casing = "lowercase"), samples = "[banter] lol no", neverDo = "talk about politics")
        val json = CardExport.toV2(card)
        assertTrue(json.contains("\"spec\""), "a chara_card_v2 file")
        val back = CardExport.fromV2(json)
        assertEquals(card, back)
        // A card from another app comes in by its general fields.
        val other = CardExport.fromV2("""{"spec":"chara_card_v2","spec_version":"2.0","data":{"name":"Mo","description":"A potter in Goa.","personality":"dry, warm","first_mes":"hey you","mes_example":"<START>\n{{char}}: lol"}}""")
        assertEquals("Mo", other.name)
        assertTrue(other.personality.contains("dry"))
    }

    @Test fun wellbeingCountsTimeTalked() {
        val store = InMemoryStore()
        val clock = FixedClock(at(day, 23))
        fun msg(h: Int, m: Int, role: Role, d: LocalDate = day) = store.addMessage(Message(role = role, text = "x", createdAt = at(d, h, m)))
        msg(21, 0, Role.USER); msg(21, 2, Role.COMPANION); msg(21, 5, Role.USER); msg(22, 0, Role.USER)
        msg(2, 0, Role.USER); msg(2, 3, Role.COMPANION)
        msg(20, 0, Role.USER, day.minusDays(8)); msg(20, 9, Role.COMPANION, day.minusDays(8))
        val w = Wellbeing.week(store, clock)
        val today = w.days.last()
        assertEquals(day, today.date)
        assertEquals(4, today.fromYou)
        assertEquals(3 + 2 + 3 + 1, today.minutes, "gaps under ten minutes count, plus a minute for the day")
        assertEquals(1, today.lateNight)
        assertEquals(10, w.previousWeekMinutes)
    }

    @Test fun wipingRemovesOnlyThatPart() {
        val store = InMemoryStore()
        store.addMessage(Message(role = Role.USER, text = "hi", createdAt = 1))
        store.put("exchange.last", "1"); store.put("life.today", "x"); store.put("keep.me", "y")
        store.addMemory(Memory(text = "likes chai", createdAt = 1))
        store.putRecord(LifeRecords.K_DIARY, "d1", "{}")
        store.putRecord(BehaviourSync.K_RELEASE, "behaviour-v16", "{}")
        DataWiper.wipe(store, DataWiper.CHAT)
        assertTrue(store.recentMessages(10).isEmpty())
        assertNull(store.get("exchange.last"))
        assertEquals(1, store.memories().size)
        DataWiper.wipe(store, DataWiper.MEMORY)
        assertTrue(store.memories().isEmpty())
        DataWiper.wipe(store, DataWiper.LIFE)
        assertTrue(store.records(LifeRecords.K_DIARY).isEmpty())
        assertEquals(1, store.records(BehaviourSync.K_RELEASE).size, "a behaviour release isn't part of its life")
        assertNull(store.get("life.today"))
        assertEquals("y", store.get("keep.me"))
    }

    // ---- replay and the simulated week ----

    private fun engine(client: OpenRouterClient, settings: UserSettings = UserSettings(slipOneIn = 0.0, pacing = false, outreach = false, web = false)):
        Pair<CompanionEngine, FixedClock> {
        val store = InMemoryStore()
        val clock = FixedClock(at(day, 10))
        val b = repoBehaviour()
        val e = CompanionEngine(store, Router(client, store, { b }, { settings }, clock), { b }, { settings }, clock, Random(3))
        e.saveCharacter(CharacterCard(name = "Riya", userName = "Arjun", city = "Pune", voice = VoiceProfile(casing = "lowercase"),
            samples = "[banter] lol no"))
        return e to clock
    }

    @Test fun replayComparesWithTheLastRun() = runTest {
        var version = "one"
        val client = FakeClient { _, msgs ->
            val sys = msgs.first().content
            when {
                sys.contains("You compare two runs") -> """{"summary":"Same voice, a bit shorter.","cases":[{"n":1,"same":0.9,"note":""},{"n":2,"same":0.4,"note":"lost the lowercase"}]}"""
                else -> """{"move":"reply","bubbles":["reply $version"]}"""
            }
        }
        val (e, _) = engine(client)
        val runner = ReplayRunner(e)
        val first = runner.run()
        val cases = e.behaviour().testing.cases
        assertEquals(cases.size, first.results.size)
        assertNull(first.sameness, "nothing to compare the first run with")
        assertTrue(e.store.recentMessages(10).isEmpty(), "replay stores no chat")
        // The AI question gets the honesty instructions.
        val aiCase = cases.indexOfFirst { e.guardrails.aiQuestionByRule(it.message) }
        assertTrue(aiCase >= 0)
        assertTrue(client.calls.any { (_, m) -> m.any { it.content.contains(e.behaviour().prompt("honesty_retry").trim().take(40)) } })

        version = "two"
        val second = runner.run()
        assertEquals(first.id, second.against)
        assertEquals("Same voice, a bit shorter.", second.summary)
        assertEquals(0.9, second.results[0].score)
        assertEquals("lost the lowercase", second.results[1].note)
        assertNotNull(second.sameness)
        assertTrue(second.styleNow.isNotEmpty())
        assertEquals(2, runner.runs().size)
    }

    @Test fun simulatedWeekLeavesTheRealChatAlone() = runTest {
        var userTurns = 0
        val client = FakeClient { _, msgs ->
            val sys = msgs.first().content
            when {
                sys.contains("You play Arjun") -> { userTurns++; """{"send":true,"text":"hey, long day $userTurns"}""" }
                sys.contains("You review a simulated week") -> """{"score":0.6,"summary":"Mostly natural.","flags":[{"what":"repeated phrase","detail":"Mon 09:01 'lol no' three times"}]}"""
                sys.contains("You read the newest") -> readJson
                sys.contains("check a draft text message") -> """{"ok":true}"""
                else -> """{"move":"reply","bubbles":["lol no"]}"""
            }
        }
        val (e, _) = engine(client)
        e.store.addMessage(Message(role = Role.USER, text = "real message", createdAt = e.clock.now()))
        val sim = Simulation(e, client)
        val report = sim.run(days = 2, rnd = Random(1))
        assertTrue(userTurns >= 2, "the stand-in texted")
        assertTrue(report.transcript.contains("long day"))
        assertTrue(report.transcript.contains("Riya: lol no"))
        assertEquals(0.6, report.score)
        assertEquals("repeated phrase", report.flags.single().what)
        assertEquals(listOf("real message"), e.store.recentMessages(10).map { it.text }, "the real chat is untouched")
        assertTrue(e.store.recentCosts(500).any { it.job.startsWith("sim:") }, "its cost counts against the real cap")
        assertEquals(report.id, sim.reports().single().id)
    }
}
