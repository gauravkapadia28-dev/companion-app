package com.companionapp.core

import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonObject
import java.io.File
import java.time.LocalDate
import java.time.LocalTime
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Round 4, A-D4 (integration): the missing evidence for the final local regression pass.
 *
 * 1. AD6 ledger L-04 / AD6-12 (prep G4): `MemoryKeeper.capture` records an explicit model correction
 *    (`correct` op) with its own provider delta, and capture/nightly fake-provider calls are counted
 *    separately from normal chat (read/compose).
 * 2. The reviewed catalogue counts and old mappings introduced by A-D2 still hold.
 */
class AD4IntegrationTest {
    private val b = repoBehaviour()
    private val options = b.options
    private val content = b.weekContent
    private val ref = FixedClock(0)
    private fun at(d: LocalDate, h: Int, m: Int = 0): Long = ref.at(d, LocalTime.of(h, m))

    private val day0 = LocalDate.of(2026, 12, 12) // Saturday

    /** Pacing and all optional background services off: one exchange is exactly one read + one compose. */
    private val settings = UserSettings(
        selectiveContext = false, pacing = false, slipOneIn = 0.0, outreach = false, web = false,
        evolution = false, dailyCapUsd = 5.0,
    )

    private companion object {
        const val READ_JSON =
            """{"wants":"chat","mood":"fine","tone":"light","situation":"banter","matters":1,""" +
                """"topics":[],"query":"","needs_reply":true,"sincere_ai_question":false,"picture":false,""" +
                """"crisis":false,"note":""}"""
        const val REPLY_JSON = """{"move":"reply","bubbles":["mm, tuesday works"]}"""
    }

    /**
     * A fake OpenRouter boundary that classifies every chat call from its system prompt and counts
     * embedding calls separately, so capture/nightly deltas can be asserted apart from normal chat.
     */
    private class CountingClient(
        var onCapture: () -> String = { """{"items":[]}""" },
        var onSummary: () -> String = { "We talked about plans." },
        var onCurate: () -> String = { """{"ops":[]}""" },
    ) : OpenRouterClient({ "k" }) {
        val jobs = mutableListOf<String>()
        val prompts = mutableListOf<Pair<String, String>>()
        val embedCalls = mutableListOf<List<String>>()

        override suspend fun chat(
            model: String, messages: List<ChatMessage>, maxTokens: Int, temperature: Double,
            policy: ProviderPolicy, reasoning: JsonObject?,
        ): LlmResult {
            val sys = messages.first().content
            val job = when {
                sys.startsWith("You read the newest") -> "read"
                sys.startsWith("You keep the long-term memory") -> "capture"
                sys.startsWith("You write ") && sys.contains("'s private notes") -> "summary"
                sys.startsWith("You tidy the long-term memory") -> "curate"
                sys.contains("choose which profile facts") -> "decision"
                sys.contains("You are writing as") -> "compose"
                else -> "other"
            }
            jobs += job
            prompts += job to messages.last().content
            val text = when (job) {
                "read" -> READ_JSON
                "compose" -> REPLY_JSON
                "capture" -> onCapture()
                "summary" -> onSummary()
                "curate" -> onCurate()
                else -> "{}"
            }
            return LlmResult(text, model, "TestProvider", 80, 20, 0, 0.0001, 5)
        }

        override suspend fun embed(model: String, inputs: List<String>, policy: ProviderPolicy): EmbedResult {
            embedCalls += inputs
            return EmbedResult(inputs.map { FakeClient.hashVector(it) }, model, "TestProvider",
                inputs.size * 10, 0.000001, 3)
        }

        fun count(job: String) = jobs.count { it == job }

        /** The provider-call accounting used by every delta assertion. */
        fun snapshot(): Map<String, Int> = mapOf(
            "read" to count("read"), "compose" to count("compose"), "decision" to count("decision"),
            "capture" to count("capture"), "summary" to count("summary"), "curate" to count("curate"),
            "embed" to embedCalls.size, "other" to count("other"),
        )
    }

    private fun engine(client: CountingClient, store: Store, clock: FixedClock): CompanionEngine =
        CompanionEngine(store, Router(client, store, { b }, { settings }, clock), { b }, { settings }, clock, Random(5))

    // ---- AD6 ledger L-04 / AD6-12: memory correction capture with its own provider delta ----

    @Test fun memoryCorrectionCaptureRecordsTheCorrectionSeparatelyFromNormalChat() = runTest {
        val store = InMemoryStore()
        val clock = FixedClock(at(day0, 19))
        val client = CountingClient()
        val e = engine(client, store, clock)
        assertTrue(e.saveCharacter(CharacterCard(name = "Asha", userName = "G", city = "Pune")))

        // An existing Monday interview plan memory that the owner corrects in chat.
        val memoryId = store.addMemory(Memory(
            kind = Memory.KIND_PLAN, about = "interview", text = "They have a design interview on Monday",
            importance = 5, strength = 10.0, createdAt = at(day0, 18),
            eventAt = at(LocalDate.of(2026, 12, 14), 0), sourceIds = listOf(0),
        ))

        // Normal chat: one read, one compose and one recall embedding; no capture/summary/curate calls.
        clock.time = maxOf(clock.time, e.receiveUserMessage("Actually it's Tuesday - my design interview moved to Tuesday"))
        assertIs<ExchangeOutcome.Replied>(e.runDueExchange())
        val afterChat = client.snapshot()
        assertEquals(1, afterChat["read"])
        assertEquals(1, afterChat["compose"])
        assertEquals(0, afterChat["decision"], "selective context is off, so no decision model call")
        assertEquals(1, afterChat["embed"], "the recall query is embedded once")
        assertEquals(0, afterChat["capture"], "normal chat never runs capture")
        assertEquals(0, afterChat["summary"], "normal chat never runs summaries")
        assertEquals(0, afterChat["curate"], "normal chat never runs curation")
        val due = assertNotNull(e.memory.captureDueAt(), "the quiet period after chat is now pending")
        assertTrue(due > clock.now(), "capture waits for the quiet window")

        // The capture runs after the quiet window and the model records the correction (L-04).
        val userId = store.recentMessages(20).last { it.role == Role.USER }.id
        val correctionText = "They have a design interview on Tuesday"
        client.onCapture = {
            """{"items":[{"op":"correct","id":$memoryId,"text":"$correctionText",""" +
                """"event_date":"2026-12-15","sources":[$userId]}]}"""
        }
        clock.time += 31 * 60_000L
        val captureAt = clock.now()
        val report = e.memory.capture()
        assertEquals(CaptureReport(updated = 1), report, "the correction is applied as one update")

        // The capture prompt carried the owner's correction and the existing memory by id.
        val capturePrompt = client.prompts.last { it.first == "capture" }.second
        assertTrue("moved to Tuesday" in capturePrompt, capturePrompt)
        assertTrue("#$memoryId " in capturePrompt, capturePrompt)

        // The persisted correction record: new text and date, importance bump, mention and evidence,
        // stronger recall and a fresh embedding; no old wording remains in the stored memory.
        val corrected = assertNotNull(store.memory(memoryId))
        assertEquals(correctionText, corrected.text)
        assertEquals(at(LocalDate.of(2026, 12, 15), 0), corrected.eventAt, "the corrected interview date is stored")
        assertEquals(6, corrected.importance, "a correction nudges importance up by one")
        assertEquals(2, corrected.mentions)
        assertTrue(userId in corrected.sourceIds, "the correcting message is kept as evidence: ${corrected.sourceIds}")
        assertEquals(40.0, corrected.strength, 0.001, "correction growth is applied")
        assertEquals(captureAt, corrected.updatedAt)
        assertNotNull(corrected.embedding, "the corrected memory is re-embedded")
        assertTrue(store.memories().none { "on Monday" in it.text }, "the old wording is replaced, not kept active")

        // The capture delta is separate from chat: +1 capture and +1 embedding, nothing else.
        val afterCapture = client.snapshot()
        assertEquals(afterChat["read"], afterCapture["read"], "capture makes no chat read call")
        assertEquals(afterChat["compose"], afterCapture["compose"], "capture makes no chat compose call")
        assertEquals(afterChat["decision"], afterCapture["decision"])
        assertEquals(afterChat["summary"], afterCapture["summary"], "capture is not a summary call")
        assertEquals(afterChat["curate"], afterCapture["curate"], "capture is not a curation call")
        assertEquals(afterChat["capture"]!! + 1, afterCapture["capture"])
        assertEquals(afterChat["embed"]!! + 1, afterCapture["embed"], "one embedding call for the corrected memory")
        assertEquals(listOf(1, 1), client.embedCalls.map { it.size })
        assertEquals(0, afterCapture["other"])

        // Healthy control: with nothing new to capture, no provider call is made.
        assertNull(e.memory.captureDueAt(), "nothing left to capture")
        assertTrue(e.memory.capture() == CaptureReport())
        assertEquals(afterCapture, client.snapshot(), "an empty capture makes no provider call")

        // Reopen: a fresh engine over the same store recalls the corrected memory, never the old date.
        val reopenedClient = CountingClient()
        val reopened = engine(reopenedClient, store, clock)
        val recalled = reopened.memory.recallFor("design interview tuesday", Long.MAX_VALUE)
        assertTrue(recalled.any { correctionText in it.line }, recalled.toString())
        assertTrue(recalled.none { "on Monday" in it.line }, recalled.toString())
        assertEquals(0, reopenedClient.count("capture"), "recall makes no capture call")
    }

    // ---- AD6-12 / prep G4: nightly fake-provider deltas counted apart from normal chat ----

    @Test fun nightlyProviderDeltasAreCountedSeparatelyFromNormalChat() = runTest {
        val store = InMemoryStore()
        val clock = FixedClock(at(day0, 9))
        val client = CountingClient()
        val e = engine(client, store, clock)
        assertTrue(e.saveCharacter(CharacterCard(name = "Asha", userName = "G", city = "Pune")))

        // Two finished days of conversation: Thursday written directly, Friday through a normal exchange.
        val dayOne = LocalDate.of(2026, 12, 10)
        val dayTwo = LocalDate.of(2026, 12, 11)
        store.addMessage(Message(role = Role.USER, text = "hi on the 10th", createdAt = at(dayOne, 10), deliverAt = at(dayOne, 10)))
        store.addMessage(Message(role = Role.COMPANION, text = "hey", createdAt = at(dayOne, 10, 5), deliverAt = at(dayOne, 10, 5)))
        clock.time = at(dayTwo, 20)
        clock.time = maxOf(clock.time, e.receiveUserMessage("hi on the 11th"))
        assertIs<ExchangeOutcome.Replied>(e.runDueExchange())

        // Normal chat: exactly one read + one compose (no memories, so no recall embedding);
        // none of the background memory jobs run.
        val afterChat = client.snapshot()
        assertEquals(1, afterChat["read"])
        assertEquals(1, afterChat["compose"])
        assertEquals(0, afterChat["capture"], "normal chat never runs capture")
        assertEquals(0, afterChat["summary"], "normal chat never runs summaries")
        assertEquals(0, afterChat["curate"], "normal chat never runs curation")
        assertEquals(0, afterChat["embed"])

        // The nightly pass after the 03:30 slot on day three: 1 capture + 2 day summaries + 1 curate
        // + 1 embedding call (two summaries), none of it touching chat read/compose.
        clock.time = at(day0, 3, 31)
        assertEquals(clock.now(), e.memory.nightlyDueAt(), "the nightly slot is due now")
        val report = e.memory.nightly()
        assertTrue(report.errors.isEmpty(), report.errors.toString())
        assertEquals(0, report.capture.changes, "an empty capture changes nothing")
        assertEquals(2, report.summaries, "one summary per finished day")
        assertEquals(0, report.rewritten)
        assertEquals(0, report.curated)
        assertEquals(2, report.embedded)

        val afterNightly = client.snapshot()
        assertEquals(afterChat["read"], afterNightly["read"], "nightly makes no chat read call")
        assertEquals(afterChat["compose"], afterNightly["compose"], "nightly makes no chat compose call")
        assertEquals(afterChat["decision"], afterNightly["decision"])
        assertEquals(afterChat["capture"]!! + 1, afterNightly["capture"], "the nightly capture delta")
        assertEquals(afterChat["summary"]!! + 2, afterNightly["summary"], "two day-summary calls")
        assertEquals(afterChat["curate"]!! + 1, afterNightly["curate"], "one curation call")
        assertEquals(afterChat["embed"]!! + 1, afterNightly["embed"], "one embedding call for both summaries")
        assertEquals(2, client.embedCalls.last().size, "both new summaries are embedded in one call")
        assertEquals(0, afterNightly["other"])

        // Durable state: two day summaries, embedded, and the night marked done.
        val sums = store.summaries()
        assertEquals(2, sums.size)
        assertTrue(sums.all { it.period == "day" && it.text.isNotBlank() && it.embedding != null }, sums.toString())
        assertTrue(e.memory.nightlyDueAt() > clock.now(), "done for tonight")

        // Healthy control: running the finished night again makes no provider call at all.
        val beforeAgain = client.snapshot()
        val again = e.memory.nightly()
        assertTrue(again.errors.isEmpty(), again.errors.toString())
        assertEquals(0, again.summaries)
        assertEquals(0, again.embedded)
        assertEquals(beforeAgain, client.snapshot(), "a finished night makes no provider call again")
    }

    // ---- A-D2 recheck: reviewed catalogue counts and affected old mappings ----

    @Test fun reviewedCatalogueCountsAndLegacyMappingsHold() {
        val all = options.values.flatMap { it.options }
        assertEquals(2319, all.size, "bundled option items after Round 5 Phase 2 catalogue additions")
        assertEquals(1063, all.count { it.qualify }, "stored assertions shown before selection")
        assertEquals(50, all.count { it.legacy }, "legacy-only catalogue ids")
        assertEquals(2319, all.map { it.id }.toSet().size, "no duplicate catalogue ids")

        val dir = listOf(File("../docs/round-4/repairs/editorial"), File("docs/round-4/repairs/editorial")).first { it.exists() }
        val lines = File(dir, "catalogue.tsv").readLines(Charsets.UTF_8).filter { it.isNotBlank() }
        val head = lines.first().split('\t')
        val rows = lines.drop(1).map { line -> head.zip(line.split('\t')).toMap() }
        assertEquals(947, rows.size, "catalogue editorial rows")
        assertEquals(751, rows.count { it["action"] == "SHOW_FULL" })
        assertEquals(13, rows.count { it["action"] == "LABEL" })
        assertEquals(8, rows.count { it["action"] == "SPLIT" })
        assertEquals(30, rows.count { it["action"] == "LEGACY" })
        assertEquals(103, rows.count { it["action"] == "REVIEW" })
        val byId = all.associateBy { it.id }
        for (r in rows) {
            val item = byId[r.getValue("stable_id")] ?: error("missing bundled id ${r["stable_id"]}")
            if (r["stable_id"] == "work_job_student") {
                // The reviewed SPLIT restores the authored legacy wording for the old combined id.
                assertEquals("Still studying", item.label, "work_job_student restored legacy label")
                assertEquals("They're still studying.", item.text, "work_job_student restored legacy assertion")
            } else {
                assertEquals(r.getValue("original_assertion"), item.text, "${r["stable_id"]} assertion")
            }
            when (r["action"]) {
                "LABEL" -> assertEquals(r.getValue("proposed_label").trim(), item.label, "${r["stable_id"]} label")
                "SHOW_FULL" -> assertTrue(item.qualify, "${r["stable_id"]} shows its stored assertion")
                "LEGACY" -> assertTrue(item.legacy, "${r["stable_id"]} is legacy-only")
                "REVIEW" -> {
                    assertEquals(r.getValue("original_label").trim(), item.label, "${r["stable_id"]} REVIEW untouched")
                    assertTrue(item.qualify, "Show the full meaning before selection for ${item.id}")
                }
            }
        }
        // Week content reviewed counts.
        assertEquals(30, content.sides.size, "week sides")
        assertEquals(22, content.sides.count { it.qualify }, "reviewed side assertions shown before selection")

        // Every legacy catalogue id still resolves and round-trips through export/import after an unrelated edit.
        var legacy = 0
        for ((field, file) in options) for (item in file.options.filter { it.legacy }) {
            legacy++
            val resolved = OptionRules.find(item.id, options) ?: error("legacy ${item.id} does not resolve")
            assertTrue(resolved.legacy)
            assertEquals(item.text, resolved.text, "${item.id} authored assertion")
            val card = CharacterCard(name = "Mira", city = "Pune", picks = mapOf(field to listOf(item.id)))
            val back = CardExport.fromV2(CardExport.toV2(card.copy(city = "Mumbai")))
            assertEquals(listOf(item.id), back.picks[field].orEmpty(), "${item.id} survives export/import")
        }
        assertEquals(50, legacy, "every legacy id checked for the round trip")
    }
}
