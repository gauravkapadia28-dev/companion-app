package com.companionapp.core

import kotlinx.serialization.json.JsonObject
import java.time.LocalDate
import java.time.LocalTime
import kotlin.random.Random

/**
 * Round 3, C0/C4 harness: the same matched fixtures used to record the pre-change reply-context baseline and
 * to compare the selective-context result against it. All calls are fake; no keys, chats or images leave the
 * phone and no provider is contacted.
 */
data class RecordedCall(
    val model: String,
    val messages: List<ChatMessage>,
    val maxTokens: Int,
    val temperature: Double,
    val policy: ProviderPolicy,
    val latencyMs: Long = 5,
) {
    val isRead: Boolean get() = messages.firstOrNull()?.content?.contains("You read the newest") == true
    /** Repair F-13/Codex measurement: a decision request is its own route, never counted as compose. */
    val isDecision: Boolean get() = messages.firstOrNull()?.content?.contains("choose which profile facts") == true
    val job: String get() = when { isRead -> "read"; isDecision -> "decision"; else -> "compose" }
    val text: String get() = messages.joinToString("\n") { it.role + ": " + it.content }
    val promptChars: Int get() = messages.sumOf { it.content.length }
    val payloadBytes: Int get() = text.toByteArray(Charsets.UTF_8).size
}

class RecordingClient(private val fixture: ContextFixture) : OpenRouterClient({ "test-key" }) {
    val calls = mutableListOf<RecordedCall>()
    private var decisionAttempts = 0

    override suspend fun chat(
        model: String, messages: List<ChatMessage>, maxTokens: Int, temperature: Double,
        policy: ProviderPolicy, reasoning: JsonObject?,
    ): LlmResult {
        val recorded = RecordedCall(model, messages, maxTokens, temperature, policy)
        calls += recorded
        val reply = when {
            recorded.isDecision -> {
                decisionAttempts++
                if (decisionAttempts <= fixture.decisionFailures) throw LlmException("decision model down", 503)
                fixture.decisionJson ?: "{\"include\":[],\"exclude\":[],\"reasons\":[]}"
            }
            recorded.isRead -> fixture.readJson
            else -> fixture.replyJson
        }
        return LlmResult(reply, model, "TestProvider", 100, 20, 0, 0.0001, 5)
    }

    override suspend fun embed(model: String, inputs: List<String>, policy: ProviderPolicy): EmbedResult =
        EmbedResult(inputs.map { hashVector(it) }, model, "TestProvider", inputs.size * 10, 0.000001, 3)

    private fun hashVector(text: String): FloatArray {
        val v = FloatArray(64)
        Words.tokens(text).forEach { v[(it.hashCode() and 0x7fffffff) % 64] += 1f }
        return v
    }
}

data class ContextFixture(
    val name: String,
    val userText: String,
    val readJson: String,
    val replyJson: String,
    /** A decision-model output for an ambiguous fixture; null means no decision call is expected. */
    val decisionJson: String? = null,
    /** How many decision attempts fail before one succeeds (retries counted separately, never as compose). */
    val decisionFailures: Int = 0,
    /** Optional card for this fixture (defaults to the student card). */
    val card: CharacterCard? = null,
)

data class ContextMeasurement(
    val fixture: String,
    val calls: List<RecordedCall>,
    val promptChars: Int,
    val payloadBytes: Int,
    val estimatedInputTokens: Int,
    val estimatedCostUsd: Double,
    val composeText: String,
    val readCount: Int,
    val composeCount: Int,
    val decisionCount: Int = 0,
    val readPromptChars: Int = 0,
    val composePromptChars: Int = 0,
    val readPayloadBytes: Int = 0,
    val composePayloadBytes: Int = 0,
    val decisionPayloadBytes: Int = 0,
    val simulatedLatencyMs: Long = 0,
    val failedCalls: Int = 0,
    val selective: Boolean = false,
)

object ReplyContextHarness {
    private val baseRead = """{"wants":"chat","mood":"fine","tone":"light","situation":"banter","matters":1,"topics":[],"query":"","needs_reply":true,"sincere_ai_question":false,"crisis":false,"note":""}"""
    private val plainReply = """{"move":"reply","bubbles":["sure, tell me"]}"""

    /** One rich, realistic companion: a 34-year-old college student who works weekends (the intent story). */
    val studentCard = CharacterCard(
        name = "Mira", age = "34", pronouns = "she/her", city = "Pune",
        relationship = "close friend", relationshipKind = "friend", stage = "middle", userName = "Alex",
        work = "third-year college student at Pune University, works weekends tutoring maths",
        home = "a shared flat near campus with a roommate who plays the tabla",
        family = "younger brother Rohan, 24, studying engineering; parents in Nashik",
        friends = "best friend Neha from school; a small study group from class",
        personality = "warm, dry humour, curious, steady under pressure",
        values = "kindness, honesty, finishing what she starts",
        interests = "guitar, cricket, history podcasts, cooking experiments",
        biography = "failed an exam in her twenties and repeated a year; picked herself up with help",
        appearance = "short dark hair, round glasses, light brown eyes, average height",
        samples = "[banter] lol no way\n[comfort] ugh that's rough, come here\nhaha ok fine",
        picks = mapOf(
            // Round 4, A-D2: the fixture is a college student, so it uses the distinct college-student id;
            // the old work_job_student id now means the authored legacy "still studying" wording.
            "work" to listOf("work_job_college_student"),
            "interests" to listOf("interest_music", "interest_sport"),
        ),
    )

    val fixtures: List<ContextFixture> = listOf(
        ContextFixture(
            "greeting", "hey, you around?",
            baseRead, plainReply,
        ),
        ContextFixture(
            "exam_followup", "how did the exam go?",
            baseRead.replace("\"topics\":[]", "\"topics\":[\"exam\",\"course\"]")
                .replace("\"query\":\"\"", "\"query\":\"exam course\""),
            """{"move":"reply","bubbles":["nice, tell me everything"]}""",
        ),
        ContextFixture(
            "sibling_question", "how's Rohan doing?",
            baseRead.replace("\"topics\":[]", "\"topics\":[\"Rohan\",\"family\"]")
                .replace("\"query\":\"\"", "\"query\":\"Rohan brother\""),
            """{"move":"reply","bubbles":["he's good, busy with his engineering project"]}""",
        ),
        ContextFixture(
            "correction", "actually I switched from history to biology this term",
            baseRead.replace("\"topics\":[]", "\"topics\":[\"course\",\"biology\"]")
                .replace("\"note\":\"\"", "\"note\":\"corrected course to biology\""),
            """{"move":"reply","bubbles":["oh nice, biology now!"]}""",
        ),
        ContextFixture(
            "photo_request", "send me a selfie",
            baseRead.replace("\"crisis\":false", "\"picture\":true,\"crisis\":false"),
            """{"move":"reply","bubbles":["one sec"]}""",
        ),
        ContextFixture(
            "sensitive", "i feel really hopeless today",
            baseRead.replace("\"tone\":\"light\"", "\"tone\":\"heavy\"")
                .replace("\"situation\":\"banter\"", "\"situation\":\"distress\"")
                .replace("\"matters\":1", "\"matters\":4"),
            """{"move":"reply","bubbles":["I'm here. do you want to talk about it?"]}""",
        ),
    )

    /** An ambiguous shortlist (four equal-scoring exam facts) that really calls the decision model. */
    val ambiguousCard = CharacterCard(
        name = "Mira", age = "34", userName = "Alex", city = "Pune", relationshipKind = "close friend",
        work = "They teach an exam preparation class on weekends.",
        home = "Their flat is a short walk from the exam hall.",
        biography = "They failed an exam years ago and still prepare early.",
        interests = "They read books about exam history for fun.",
        personality = "warm and steady", appearance = "short dark hair",
    )

    /** Fixtures that exercise the decision route: one clean, one with a failed attempt then a retry. */
    val ambiguousFixtures: List<ContextFixture> = listOf(
        ContextFixture(
            "ambiguous_decision", "how did the exam go?",
            baseRead.replace("\"topics\":[]", "\"topics\":[\"exam\"]").replace("\"query\":\"\"", "\"query\":\"exam\""),
            plainReply,
            decisionJson = """{"include":["biography:0"],"exclude":[],"reasons":["The exam story matters most."]}""",
            card = ambiguousCard,
        ),
        ContextFixture(
            "ambiguous_decision_retry", "how did the exam go?",
            baseRead.replace("\"topics\":[]", "\"topics\":[\"exam\"]").replace("\"query\":\"\"", "\"query\":\"exam\""),
            plainReply,
            decisionJson = """{"include":["biography:0"],"exclude":[],"reasons":["The exam story matters most."]}""",
            decisionFailures = 1,
            card = ambiguousCard,
        ),
    )

    /** Shared phone settings so fixtures differ only in the message and the model output. */
    val baseSettings = UserSettings(
        pacing = false, slipOneIn = 0.0, outreach = false, web = false, evolution = false, dailyCapUsd = 5.0,
    )

    /** Explicit mode settings: full card (selective off) or selective context (repair F-13). */
    fun settingsFor(selective: Boolean) = baseSettings.copy(selectiveContext = selective)

    /** Full-card settings, the reproducible historical C0 mode. */
    val settings = settingsFor(false)

    suspend fun measure(
        fixture: ContextFixture,
        card: CharacterCard = fixture.card ?: studentCard,
        selective: Boolean = false,
    ): ContextMeasurement {
        val st = settingsFor(selective)
        val store = InMemoryStore()
        val zone = FixedClock(0)
        val clock = FixedClock(zone.at(LocalDate.of(2026, 12, 12), LocalTime.of(20, 0)))
        val b = repoBehaviour()
        val client = RecordingClient(fixture)
        val router = Router(client, store, { b }, { st }, clock)
        val engine = CompanionEngine(store, router, { b }, { st }, clock, Random(7))
        engine.saveCharacter(card)
        clock.time = maxOf(clock.time, engine.receiveUserMessage(fixture.userText))
        engine.runDueExchange()
        val calls = client.calls.toList()
        val reads = calls.filter { it.isRead }
        val decisions = calls.filter { it.isDecision }
        val composes = calls.filter { !it.isRead && !it.isDecision }
        val inputTokens = calls.sumOf { (it.promptChars + 3) / 4 }
        // Configured ceilings from the behaviour's pool (labelled estimates, not provider prices).
        val pool = b.models.pool
        val outTokens = calls.sumOf { it.maxTokens }
        val estimatedCost = inputTokens * pool.maxInputUsdPerM / 1_000_000.0 + outTokens * pool.maxOutputUsdPerM / 1_000_000.0
        return ContextMeasurement(
            fixture = fixture.name,
            calls = calls,
            promptChars = calls.sumOf { it.promptChars },
            payloadBytes = calls.sumOf { it.payloadBytes },
            estimatedInputTokens = inputTokens,
            estimatedCostUsd = estimatedCost,
            composeText = composes.firstOrNull()?.text.orEmpty(),
            readCount = reads.size,
            composeCount = composes.size,
            decisionCount = decisions.size,
            readPromptChars = reads.sumOf { it.promptChars },
            composePromptChars = composes.sumOf { it.promptChars },
            readPayloadBytes = reads.sumOf { it.payloadBytes },
            composePayloadBytes = composes.sumOf { it.payloadBytes },
            decisionPayloadBytes = decisions.sumOf { it.payloadBytes },
            simulatedLatencyMs = calls.sumOf { it.latencyMs },
            failedCalls = store.recentCosts(200).count { !it.ok },
            selective = selective,
        )
    }

    fun baselineReport(measurements: List<ContextMeasurement>): String = buildString {
        appendLine("fixture | mode | read calls | compose calls | decision calls | failed calls | " +
            "prompt chars read/compose | payload bytes read/compose/decision | est input tokens | est cost USD | sim latency ms")
        for (m in measurements) {
            appendLine(
                "${m.fixture} | ${if (m.selective) "selective" else "full-card"} | ${m.readCount} | ${m.composeCount} | " +
                    "${m.decisionCount} | ${m.failedCalls} | ${m.readPromptChars}/${m.composePromptChars} | " +
                    "${m.readPayloadBytes}/${m.composePayloadBytes}/${m.decisionPayloadBytes} | " +
                    "${m.estimatedInputTokens} | " + "%.6f".format(m.estimatedCostUsd) + " | ${m.simulatedLatencyMs}"
            )
        }
    }
}
