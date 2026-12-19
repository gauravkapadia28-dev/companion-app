package com.companionapp.core

import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonObject
import java.time.LocalDate
import java.time.LocalTime
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Round 3, Phase C (C2/C3): decision model assistance, rotation, validation, limited fallback payload, Why reasons. */
class DecisionModelTest {
    private val zone = FixedClock(0)
    private val at = zone.at(LocalDate.of(2026, 12, 12), LocalTime.of(20, 0))
    private val baseRead = """{"wants":"chat","mood":"fine","tone":"light","situation":"banter","matters":1,"topics":[],"query":"","needs_reply":true,"sincere_ai_question":false,"crisis":false,"note":""}"""
    private val examRead = baseRead.replace("\"topics\":[]", "\"topics\":[\"exam\"]")
        .replace("\"query\":\"\"", "\"query\":\"exam\"")

    /** Four equal-scoring exam facts make the shortlist ambiguous, so the decision model is asked. */
    private val ambiguousCard = CharacterCard(
        name = "Mira", age = "34", userName = "Alex", city = "Pune", relationshipKind = "close friend",
        work = "They teach an exam preparation class on weekends.",
        home = "Their flat is a short walk from the exam hall.",
        biography = "They failed an exam years ago and still prepare early.",
        interests = "They read books about exam history for fun.",
        personality = "warm and steady", appearance = "short dark hair",
    )
    private val workAnswer = "They teach an exam preparation class on weekends."
    private val homeAnswer = "Their flat is a short walk from the exam hall."
    private val bioAnswer = "They failed an exam years ago and still prepare early."
    private val interestsAnswer = "They read books about exam history for fun."

    private class RecordingDecisionClient(
        private val failZdr: Boolean = false,
        private val decisionJson: String = """{"include":["biography:0"],"exclude":[],"reasons":["The exam story matters most."]}""",
        private val replyJson: String = """{"move":"reply","bubbles":["ok"]}""",
        private val readJson: String = "",
    ) : OpenRouterClient({ "test-key" }) {
        val calls = mutableListOf<Triple<String, List<ChatMessage>, ProviderPolicy>>()
        val nonZdrCalls = mutableListOf<Pair<String, List<ChatMessage>>>()

        override suspend fun chat(model: String, messages: List<ChatMessage>, maxTokens: Int, temperature: Double,
                                  policy: ProviderPolicy, reasoning: JsonObject?): LlmResult {
            calls += Triple(model, messages, policy)
            val sys = messages.first().content
            if (sys.contains("choose which profile facts")) {
                if (failZdr) throw LlmException("no zero-retention decision model", 404)
                return LlmResult(decisionJson, model, "ZdrProvider", 50, 10, 0, 0.0001, 5)
            }
            if (sys.contains("You read the newest")) return LlmResult(readJson, model, "ZdrProvider", 10, 5, 0, 0.0001, 5)
            return LlmResult(replyJson, model, "ZdrProvider", 10, 5, 0, 0.0001, 5)
        }

        override suspend fun chatNonZdr(model: String, messages: List<ChatMessage>, maxTokens: Int, temperature: Double): LlmResult {
            nonZdrCalls += model to messages
            return LlmResult(decisionJson, model, "FreeProvider", 50, 10, 0, 0.0, 5)
        }

        override suspend fun embed(model: String, inputs: List<String>, policy: ProviderPolicy): EmbedResult =
            EmbedResult(inputs.map { FloatArray(8) }, model, "ZdrProvider", inputs.size, 0.0, 1)
    }

    private fun settings(selective: Boolean = true) = UserSettings(
        selectiveContext = selective, pacing = false, slipOneIn = 0.0, outreach = false, web = false,
        evolution = false, dailyCapUsd = 5.0,
    )

    private fun engine(
        client: OpenRouterClient, b: Behaviour = repoBehaviour(), card: CharacterCard = ambiguousCard,
        setup: (CompanionEngine) -> Unit = {},
        nonZdrEligible: (suspend (String) -> Boolean)? = null,
    ): Triple<CompanionEngine, FixedClock, InMemoryStore> {
        val store = InMemoryStore()
        val clock = FixedClock(at)
        val st = settings()
        val router = Router(client, store, { b }, { st }, clock, nonZdrEligible)
        val e = CompanionEngine(store, router, { b }, { st }, clock, Random(7))
        e.saveCharacter(card)
        setup(e)
        return Triple(e, clock, store)
    }

    private suspend fun exchange(e: CompanionEngine, clock: FixedClock, text: String): ExchangeOutcome.Replied {
        clock.time = maxOf(clock.time, e.receiveUserMessage(text))
        return e.runDueExchange() as ExchangeOutcome.Replied
    }

    private fun withDecideFallback(b: Behaviour, model: String): Behaviour {
        val jobs = b.models.jobs + ("decide" to b.models.jobs.getValue("decide").copy(nonZdrFallback = model))
        return Behaviour(b.version, b.prompts, b.models.copy(jobs = jobs), b.timing, b.voice, b.guardrails, b.memory,
            b.life, b.outreach, b.scout, b.evolution, b.testing, b.loops, b.shaping, b.tags, b.stance, b.feelings, b.options)
    }

    private fun isDecision(msgs: List<ChatMessage>) = msgs.first().content.contains("choose which profile facts")

    @Test fun ambiguousShortlistUsesDecisionIdsNeverRewritesFactsAndExplainsInWhy() = runTest {
        val client = RecordingDecisionClient(readJson = examRead)
        val (e, clock, store) = engine(client, setup = { eng ->
            eng.store.addMemory(Memory(text = "Alex private medical note about exam anxiety", importance = 5,
                createdAt = at, source = Memory.SOURCE_YOU, pinned = true))
        })
        val out = exchange(e, clock, "how did the exam go?")
        val compose = client.calls.last { it.second.first().content.contains("You are writing as") }.second.joinToString("\n") { it.content }
        assertTrue(bioAnswer in compose, "the chosen fact is kept verbatim")
        for (other in listOf(workAnswer, homeAnswer, interestsAnswer)) {
            assertFalse(other in compose, "the decision dropped an unrelated fact: $other")
        }
        val decisionCall = client.calls.single { isDecision(it.second) }
        val decisionText = decisionCall.second.joinToString("\n") { it.content }
        assertTrue("- biography:0 | Life so far |" in decisionText, "candidates are listed by opaque id and field label")
        assertTrue("- work:0 | Work |" in decisionText)
        assertTrue("fail exam year" in decisionText, "safe non-identifying attributes identify the candidate")
        assertFalse(bioAnswer in decisionText, "raw profile sentences are not sent to the decision model")
        assertFalse("how did the exam go?" in decisionText, "no raw chat text is sent to the decision model")
        assertFalse("Alex" in decisionText, "the user's name never reaches the decision model")
        assertFalse("private medical" in decisionText, "memories never reach the decision model")
        assertFalse("Pune" in decisionText, "the city never reaches the decision model")
        assertTrue("TOPIC CATEGORIES: study" in decisionText, "compact allowed topic categories are derived locally")

        val exchangeId = out.messages.first().exchangeId!!
        val d = assertNotNull(e.decisionFor(exchangeId))
        assertEquals("topics", d.contextMode)
        assertEquals(listOf("biography:0"), d.contextIncluded)
        assertTrue("work:0" in d.contextExcluded)
        val why = DecisionText.lines(d)
        assertTrue(why.any { "Kept Life so far" in it }, "Why names the retained field")
        assertFalse(why.any { "The exam story matters most." in it }, "never persist arbitrary model reasons")
        val stored = store.get("exchange.decision.$exchangeId")!!
        assertFalse("CANDIDATE PROFILE ITEMS" in stored, "raw decision prompts are never stored")
        assertFalse("You read the newest" in stored, "raw prompts are never stored")
        assertFalse(bioAnswer in stored, "stored decision holds ids and reasons, not profile prose")
    }

    @Test fun invalidRejectedOrUnavailableDecisionFallsBackToLocalSelection() = runTest {
        val read = ReadResult(topics = listOf("exam"), query = "exam")
        val incoming = listOf(Message(role = Role.USER, text = "how did the exam go?", createdAt = at))
        val local = SelectiveContext.select(ambiguousCard, read, incoming, emptyList())
        assertTrue(local.ambiguous)
        assertEquals(4, local.candidates.size)

        // Unknown ids are ignored and the local selection stays.
        val rejected = SelectiveContext.applyDecision(local, DecisionReply(listOf("nope", "ghost:9"), emptyList(), listOf("r")))
        assertEquals(local.card, rejected.card)
        assertTrue(rejected.reasons.any { it.contains("local choice stayed") })
        // Malformed JSON is not accepted.
        assertNull(SelectiveContext.parseDecision("I think the exam matters."))
        assertNull(SelectiveContext.parseDecision("""{"exclude":["work:0"]}"""))
        // Exclude cannot remove a corrected fact: corrections are not candidates and stay in the card.
        val card = ambiguousCard.copy(biography = "They studied history at college.\n$bioAnswer")
        val correction = listOf(Memory(text = "Their course changed from history to biology.", createdAt = at, source = Memory.SOURCE_YOU, pinned = true))
        val withCorrection = SelectiveContext.select(card, read, incoming, emptyList(), memories = correction)
        assertTrue("Correction: Their course changed from history to biology." in withCorrection.card)
        val applied = SelectiveContext.applyDecision(withCorrection,
            DecisionReply(listOf("biography:0"), listOf("correction:0", "work:0"), listOf("kept the exam story")))
        assertTrue("Correction: Their course changed from history to biology." in applied.card,
            "exclude never removes a corrected fact")
        assertFalse("studied history" in applied.card, "the superseded card line stays out")

        // A decision call that fails leaves the deterministic local choice in place.
        val client = RecordingDecisionClient(failZdr = true, readJson = examRead)
        val (e, clock, _) = engine(client)
        exchange(e, clock, "how did the exam go?")
        val compose = client.calls.last { it.second.first().content.contains("You are writing as") }.second.joinToString("\n") { it.content }
        for (answer in listOf(bioAnswer, workAnswer, homeAnswer, interestsAnswer)) {
            assertTrue(answer in compose, "offline fallback keeps every local candidate: $answer")
        }
        assertTrue(client.nonZdrCalls.isEmpty(), "no non-ZDR fallback is configured by default")
    }

    @Test fun decisionModelsRotatePerQueryOnZeroRetentionRoutes() = runTest {
        val client = RecordingDecisionClient()
        val (e, _, _) = engine(client, b = repoBehaviour(pool = true))
        val read = ReadResult(topics = listOf("exam"), query = "exam")
        val incoming = listOf(Message(role = Role.USER, text = "how did the exam go?", createdAt = at))
        repeat(8) { e.selectiveContext(ambiguousCard, read, incoming, emptyList()) }
        val decisionCalls = client.calls.filter { isDecision(it.second) }
        assertEquals(8, decisionCalls.size)
        val models = decisionCalls.map { it.first }
        assertTrue(models.toSet().size > 1, "eligible decision models rotate per query: $models")
        assertTrue(models.all { it.isNotBlank() })
        for ((_, _, policy) in decisionCalls) {
            assertTrue(policy.zdr, "decision calls ask for zero retention first")
            assertEquals("deny", policy.dataCollection)
            assertNotNull(policy.maxPrice, "pool calls stay under the price ceiling")
        }
        assertTrue(client.nonZdrCalls.isEmpty())
    }

    @Test fun nonZdrDecisionFallbackSeesLimitedProfileItemsOnly() = runTest {
        val client = RecordingDecisionClient(failZdr = true, readJson = examRead)
        val b = withDecideFallback(repoBehaviour(), "free/non-zdr-decision")
        // Injected eligibility stands in for the compiled allowlist/zero-price check that is empty today.
        val (e, clock, store) = engine(client, b = b, setup = { eng ->
            eng.store.addMemory(Memory(text = "Alex private medical note about exam anxiety", importance = 5,
                createdAt = at, source = Memory.SOURCE_YOU, pinned = true))
        }, nonZdrEligible = { it == "free/non-zdr-decision" })
        exchange(e, clock, "how did the exam go?")
        assertEquals(1, client.nonZdrCalls.size, "the allowlisted free fallback is used only after ZDR decision models fail")
        val (model, messages) = client.nonZdrCalls.single()
        assertEquals("free/non-zdr-decision", model)
        val payload = messages.joinToString("\n") { it.content }
        assertTrue("TOPIC CATEGORIES: study" in payload, "compact allowed categories only")
        assertTrue("- biography:0 | Life so far |" in payload, "shortlisted profile item by opaque id and safe attributes")
        assertFalse(bioAnswer in payload, "a non-ZDR fallback never receives raw profile sentences")
        for (forbidden in listOf("how did the exam go?", "Alex", "private medical", "Pune", "mira.work@example.com")) {
            assertFalse(forbidden in payload, "'$forbidden' must never reach a non-ZDR decision fallback")
        }
        assertTrue(client.calls.filter { isDecision(it.second) }.isNotEmpty(), "ZDR models were tried first")
        assertTrue(client.calls.all { it.third.zdr && it.third.dataCollection == "deny" },
            "ordinary conversation and ZDR decision attempts stay zero-retention on the wire")
        val compose = client.calls.last { it.second.first().content.contains("You are writing as") }.second.joinToString("\n") { it.content }
        assertTrue(bioAnswer in compose, "the fallback selection is applied")
        assertFalse(workAnswer in compose)
        assertTrue("Correction: Alex private medical note about exam anxiety" in compose,
            "corrections stay local and authoritative")
        assertTrue(store.recentCosts(50).any { it.job == "decide_non_zdr" }, "fallback cost is attributed")
    }
}
