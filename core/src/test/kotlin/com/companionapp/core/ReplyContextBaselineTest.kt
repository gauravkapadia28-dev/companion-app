package com.companionapp.core

import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonPrimitive
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import java.io.File
import java.time.LocalDate
import java.time.LocalTime
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * Round 3, C0/C4 (repair F-13): the historical C0 numbers stay a labelled record from the build log; the
 * baseline test explicitly measures full-card mode (selective off), pins current full-card sizes so an
 * accidental context change fails, and writes to a separate current report (never the historical file).
 */
class ReplyContextBaselineTest {
    // Historical C0 prompt chars and wire bytes as recorded in docs/round-3/build-log.md. Not re-measured.
    private val historicalC0 = mapOf(
        "greeting" to 9987, "exam_followup" to 9995, "sibling_question" to 9991,
        "correction" to 10089, "photo_request" to 10053, "sensitive" to 10000,
    )
    private val historicalC0WireBytes = 10792

    // Current full-card (selective = false) values measured on this tree with explicit mode, fixed clock and seed.
    // Pinned so an accidental context change fails the baseline test instead of silently rewriting a report (F-13).
    // Round 4, A5b (deliberate update): a new card now seeds only sleep (no invented weekday job, commute or
    // lunch), so the live state wording in every prompt is shorter by the same small amount; re-measured on
    // this tree with explicit mode, fixed clock and seed.
    // Round 5, Phase 3 / P3-23 (deliberate update): read_system.txt (companion_signals + exact_quote_request +
    // historical_query), compose_system.txt (quote/CLARIFY/preferences rules), and compose_situation.txt
    // placeholders added; re-measured on this tree with explicit mode, fixed clock and seed.
    private val pinnedCurrentFullCard = mapOf(
        "greeting" to (11054 to 11088),
        "exam_followup" to (11060 to 11094),
        "sibling_question" to (11062 to 11096),
        "correction" to (11245 to 11279),
        "photo_request" to (11122 to 11156),
        "sensitive" to (11148 to 11182),
    )
    // Round 4, A5a/A5b: the selective exam_followup wire bytes moved 10351 -> 10348 (A5a WeekFacts projection)
    // and then 10348 -> 10202 (A5b sleep-only seed wording); updated deliberately with those changes.
    // Round 4, A-D2 (deliberate update): the student fixture now uses the distinct work_job_college_student
    // split id (the old id keeps its authored "still studying" legacy wording), moving 10202 -> 10205.
    // Round 5, Phase 3 / P3-23 (deliberate update): re-measured after Phase 3 prompt additions.
    private val pinnedCurrentWireBytes = 11878 to 11488 // full-card to selective exam_followup wire bytes

    private fun currentReport() = File("build/reports/round3-c4-current-context.txt").also { it.parentFile?.mkdirs() }
    private fun wireReport() = File("build/reports/round3-c4-wire.txt").also { it.parentFile?.mkdirs() }

    @Test fun fullCardModeIsExplicitPinnedAndKeepsHistoricalC0Separate() = runTest {
        // Explicitly the full-card mode: never rely on the current UserSettings default.
        assertFalse(ReplyContextHarness.settingsFor(false).selectiveContext)
        assertTrue(ReplyContextHarness.settingsFor(true).selectiveContext)
        val full = ReplyContextHarness.fixtures.map { ReplyContextHarness.measure(it, selective = false) }
        assertEquals(ReplyContextHarness.fixtures.size, full.size)
        for (m in full) {
            assertEquals(1, m.readCount, "${m.fixture}: one read call")
            assertEquals(1, m.composeCount, "${m.fixture}: one compose call")
            assertEquals(0, m.decisionCount, "${m.fixture}: no decision call in full-card mode")
            assertTrue(m.promptChars > 0 && m.payloadBytes > 0 && m.simulatedLatencyMs > 0)
            assertFalse(m.selective)
            assertTrue(m.calls.all { it.policy.zdr && it.policy.dataCollection == "deny" },
                "${m.fixture}: every call asks for zero retention on the wire")
            val pin = pinnedCurrentFullCard.getValue(m.fixture)
            assertEquals(pin.first, m.promptChars,
                "${m.fixture}: pinned full-card prompt chars changed (${m.promptChars}); update deliberately only")
            assertEquals(pin.second, m.payloadBytes,
                "${m.fixture}: pinned full-card payload bytes changed (${m.payloadBytes}); update deliberately only")
        }
        // Full-card mode still carries the whole card (the historical C0 behaviour).
        val examFull = full.first { it.fixture == "exam_followup" }.composeText
        for (piece in listOf("third-year college student", "a shared flat near campus", "round glasses", "failed an exam")) {
            assertTrue(piece in examFull, "full-card mode keeps '$piece'")
        }
        // Reproducible: the same fixture, clock and seed measures identically on a second run.
        val again = ReplyContextHarness.measure(ReplyContextHarness.fixtures.first(), selective = false)
        assertEquals(full.first().promptChars, again.promptChars, "full-card baseline is deterministic")
        assertEquals(full.first().payloadBytes, again.payloadBytes, "full-card payload bytes are deterministic")

        val paired = ReplyContextHarness.fixtures.map { ReplyContextHarness.measure(it, selective = true) }
        assertTrue(paired.all { it.selective && it.promptChars < full.first { f -> f.fixture == it.fixture }.promptChars })
        val report = buildString {
            appendLine("Round 3 current context report (paired full-card vs selective; historical C0 kept separately)")
            appendLine("historical C0 record from build-log (chars, not re-measured): $historicalC0")
            appendLine("historical C0 wire bytes: $historicalC0WireBytes (not re-measured)")
            appendLine(ReplyContextHarness.baselineReport(full + paired))
        }
        currentReport().writeText(report)
        println(report)
    }

    @Test fun wirePayloadIsZeroRetentionAndBothModesAreRecordedSeparatelyFromC0() = runTest {
        fun reply(content: String) = """{"model":"m","provider":"P","choices":[{"message":{"role":"assistant","content":${JsonPrimitive(content)}}}],"usage":{"prompt_tokens":10,"completion_tokens":5,"cost":0.0001}}"""
        val fixture = ReplyContextHarness.fixtures.first { it.name == "exam_followup" }
        suspend fun wireBytes(selective: Boolean): Int {
            val server = MockWebServer()
            server.enqueue(MockResponse().setBody(reply(fixture.readJson)))
            server.enqueue(MockResponse().setBody(reply(fixture.replyJson)))
            server.start()
            try {
                val client = object : OpenRouterClient({ "test-key" }, server.url("/api/v1").toString().trimEnd('/')) {
                    override suspend fun embed(model: String, inputs: List<String>, policy: ProviderPolicy): EmbedResult =
                        EmbedResult(inputs.map { FloatArray(4) }, model, "P", inputs.size, 0.0, 1)
                }
                val settings = ReplyContextHarness.settingsFor(selective)
                val store = InMemoryStore()
                val zone = FixedClock(0)
                val clock = FixedClock(zone.at(LocalDate.of(2026, 12, 12), LocalTime.of(20, 0)))
                val b = repoBehaviour()
                val router = Router(client, store, { b }, { settings }, clock)
                val engine = CompanionEngine(store, router, { b }, { settings }, clock, Random(7))
                engine.saveCharacter(ReplyContextHarness.studentCard)
                clock.time = maxOf(clock.time, engine.receiveUserMessage(fixture.userText))
                engine.runDueExchange()
                val bodies = listOf(server.takeRequest().body.readUtf8(), server.takeRequest().body.readUtf8())
                for (body in bodies) {
                    assertTrue("\"zdr\":true" in body, "zero retention is hardcoded on the wire")
                    assertTrue("\"data_collection\":\"deny\"" in body)
                }
                assertTrue(bodies.any { it.contains("You read the newest") }, "read call went over the wire")
                return bodies.sumOf { it.toByteArray().size }
            } finally {
                server.shutdown()
            }
        }
        val fullBytes = wireBytes(false)
        val selectiveBytes = wireBytes(true)
        assertTrue(fullBytes > 0 && selectiveBytes > 0)
        assertTrue(selectiveBytes < fullBytes, "selective wire payload is smaller ($selectiveBytes vs $fullBytes)")
        assertEquals(pinnedCurrentWireBytes.first, fullBytes, "pinned current full-card wire bytes")
        assertEquals(pinnedCurrentWireBytes.second, selectiveBytes, "pinned current selective wire bytes")
        val line = "wire exam_followup | full-card bytes $fullBytes | selective bytes $selectiveBytes | " +
            "historical C0 record $historicalC0WireBytes (not overwritten)\n"
        wireReport().writeText(line)
        println(line)
    }
}
