package com.companionapp.core

import kotlinx.coroutines.test.runTest
import java.time.LocalDate
import java.time.LocalTime
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/** Repair F-05, F-06, R-01, R-02, R-03, R-09: decision payloads, validation, reasons, bounded ranking and supersession. */
class DecisionPrivacyTest {
    private val zone = FixedClock(0)
    private val at = zone.at(LocalDate.of(2026, 12, 12), LocalTime.of(20, 0))
    private val read = ReadResult(topics = listOf("exam", "email"), query = "exam email")

    private val piiCard = CharacterCard(
        name = "Mira", age = "34", userName = "Alex", city = "Pune", relationshipKind = "close friend",
        work = "Mira tutors at the exam prep centre for Alex; email mira.work@example.com; phone 98765 43210.",
        home = "They live at 42 MG Road, Pune, near the exam hall for Alex; email home@example.com.",
        biography = "They failed an exam years ago and still prepare early.",
        personality = "warm and steady", appearance = "short dark hair",
    )
    private val cast = listOf(CastMember("c1", "Rohan", "brother"))

    private fun prepare(card: CharacterCard, read: ReadResult = this.read): Pair<ContextSelection, List<ChatMessage>> {
        val local = SelectiveContext.select(
            card, read, listOf(Message(role = Role.USER, text = "how was the exam? my email is alex@example.com", createdAt = at)),
            emptyList(), cast = cast, options = repoBehaviour().options,
        )
        assertTrue(local.ambiguous, "fixture must reach the decision route")
        val offered = SelectiveContext.offeredCandidates(local, "Alex")
        assertTrue(offered.size >= 2)
        val prepared = local.copy(offered = offered.map { it.id })
        return prepared to SelectiveContext.decisionMessages(prepared, "Alex")
    }

    @Test fun decisionPayloadCarriesOnlyCategoriesOpaqueIdsAndSafeAttributes() {
        val (prepared, messages) = prepare(piiCard)
        val payload = messages.joinToString("\n") { it.content }
        assertTrue("TOPIC CATEGORIES: study" in payload, payload)
        // Hints from a raw email/city query collapse to compact allowed categories only.
        val categories = SelectiveContext.topicCategories(
            listOf("exam", "email", "alex@example.com", "pune"), emptySet())
        assertEquals(listOf("study"), categories)
        for (offered in prepared.offered) assertTrue("- $offered |" in payload, "offered id $offered is listed")
        val canaries = listOf(
            "mira.work@example.com", "home@example.com", "example.com", "98765", "43210", "42 MG Road",
            "Pune", "Mira", "Alex", "Rohan",
        )
        for (c in canaries) assertFalse(c in payload, "canary '$c' leaked into the decision payload:\n$payload")
        for (rawSentence in listOf("Mira tutors at the exam prep centre", "They live at 42 MG Road", "They failed an exam years ago")) {
            assertFalse(rawSentence in payload, "raw profile sentence '$rawSentence' reached the decision model")
        }
        assertFalse("@" in payload, "no email-like token in the decision payload")
    }

    @Test fun decisionReasonsAreSanitisedBeforeStorageAndWhyView() {
        val (prepared, _) = prepare(piiCard)
        val chosenId = prepared.offered.first()
        val applied = SelectiveContext.applyDecision(prepared, DecisionReply(
            listOf(chosenId), emptyList(),
            listOf("Mira at mira.work@example.com or 98765 near Pune knows the exam"),
        ))
        val allReasons = applied.reasons.joinToString(" | ")
        assertTrue("exam" in allReasons, "the safe part of the reason survives: $allReasons")
        for (c in listOf("Mira", "mira.work@example.com", "98765", "Pune")) {
            assertFalse(c in allReasons, "reason canary '$c' was stored/showed: $allReasons")
            assertFalse(applied.reasons.any { c in it }, "Why reasons carry '$c'")
        }
    }

    @Test fun moreThanEightCandidatesAreBoundedAndUnseenFactsAreNeverDroppedByOmission() {
        val facts = (0 until 10).joinToString("\n") { "They help with exam practice session $it." }
        val card = CharacterCard(
            name = "Mira", age = "34", userName = "Alex", city = "Pune", relationshipKind = "close friend",
            work = "They teach an exam preparation class on weekends.",
            home = "Their flat is a short walk from the exam hall.",
            biography = facts,
            personality = "warm and steady", appearance = "short dark hair",
        )
        val local = SelectiveContext.select(card, ReadResult(topics = listOf("exam"), query = "exam"),
            listOf(Message(role = Role.USER, text = "how did the exam go?", createdAt = at)), emptyList(),
            options = repoBehaviour().options)
        assertTrue(local.candidates.size > SelectiveContext.MAX_DECISION_CANDIDATES,
            "got ${local.candidates.size} candidates")
        val offered = SelectiveContext.offeredCandidates(local, "Alex")
        assertEquals(SelectiveContext.MAX_DECISION_CANDIDATES, offered.size, "the decision call is bounded")
        val prepared = local.copy(offered = offered.map { it.id })
        val unseen = local.candidates.map { it.id } - prepared.offered.toSet()
        assertTrue(unseen.isNotEmpty())
        val applied = SelectiveContext.applyDecision(prepared, DecisionReply(
            listOf(prepared.offered.first()), emptyList(), listOf("Kept the closest exam fact.")))
        assertTrue(prepared.offered.first() in applied.included)
        for (id in unseen) assertTrue(id in applied.included, "unseen fact $id was not dropped by omission")
        // A forged/off-offered id alone is ignored and the local selection stays.
        val forged = SelectiveContext.applyDecision(prepared, DecisionReply(listOf(unseen.first(), "ghost:9"), emptyList(), emptyList()))
        assertTrue(forged.reasons.any { "local choice stayed" in it })
    }

    @Test fun excludedRecordsSupersededLowScoreAndUnselectedFacts() {
        val card = CharacterCard(
            name = "Mira", age = "34", userName = "Alex", city = "Pune", relationshipKind = "close friend",
            work = "They tutor maths on weekends.",
            biography = "Mira studied a history course at college.\nMira enjoys pottery on Sundays.",
            personality = "warm and steady", appearance = "short dark hair",
        )
        val memory = Memory(text = "Mira's course is biology.", createdAt = at, source = Memory.SOURCE_YOU, pinned = true)
        val sel = SelectiveContext.select(
            card, ReadResult(topics = listOf("course", "biology"), query = "course biology"),
            listOf(Message(role = Role.USER, text = "actually my course is biology now", createdAt = at)),
            emptyList(), memories = listOf(memory), options = repoBehaviour().options,
        )
        assertTrue("Correction: Mira's course is biology." in sel.card)
        assertFalse("studied a history course" in sel.card, "the plain-statement correction supersedes the old course line")
        assertTrue("biography:0" in sel.excluded, "superseded fact is recorded as excluded: ${sel.excluded}")
        assertTrue("biography:1" in sel.excluded, "low-score unselected fact is recorded as excluded")
        // An unrelated sentence that shares only an ordinary word is not deleted by the correction.
        val unrelated = CharacterCard(name = "Mira", userName = "Alex", biography = "Mira studied a history course at college.\nMira enjoys pottery on Sundays.")
        val sel2 = SelectiveContext.select(unrelated, ReadResult(topics = listOf("course", "pottery"), query = "course pottery"),
            listOf(Message(role = Role.USER, text = "my course is biology", createdAt = at)), emptyList(),
            memories = listOf(memory))
        assertTrue("Mira enjoys pottery on Sundays." in sel2.card, "unrelated sentence survives supersession")
        assertFalse("studied a history course" in sel2.card, "plain statement supersedes the course sentence")
    }

    @Test fun paidOrUnverifiedNonZdrDecisionFallbackIsInactiveAtLoadAndUse() = runTest {
        val b = repoBehaviour()
        val badModels = b.models.copy(jobs = b.models.jobs +
            ("decide" to b.models.jobs.getValue("decide").copy(nonZdrFallback = "paid/any-model")))
        assertNotNull(NonZdrDecision.problem(badModels), "an unverified non-ZDR fallback is refused")
        assertNotNull(SafetyFloor.weakens(badModels, null), "a release naming it weakens the floor")
        val wrongJob = b.models.jobs + ("compose" to b.models.jobs.getValue("compose").copy(nonZdrFallback = "deepseek/deepseek-v4.1-flash"))
        assertNotNull(NonZdrDecision.problem(b.models.copy(jobs = wrongJob)), "fallback outside decide is refused")

        val client = object : OpenRouterClient({ "k" }) {
            val zdr = mutableListOf<String>()
            val nonZdr = mutableListOf<String>()
            override suspend fun chat(model: String, messages: List<ChatMessage>, maxTokens: Int, temperature: Double,
                                      policy: ProviderPolicy, reasoning: kotlinx.serialization.json.JsonObject?): LlmResult {
                zdr += model
                if (messages.first().content.contains("choose which profile facts")) throw LlmException("no zdr decision", 404)
                if (messages.first().content.contains("You read the newest")) return LlmResult(
                    """{"wants":"chat","mood":"fine","tone":"light","situation":"banter","matters":1,"topics":["exam"],"query":"exam","needs_reply":true,"sincere_ai_question":false,"crisis":false,"note":""}""",
                    model, "Zdr", 10, 5, 0, 0.0001, 5)
                return LlmResult("""{"move":"reply","bubbles":["ok"]}""", model, "Zdr", 10, 5, 0, 0.0001, 5)
            }
            override suspend fun chatNonZdr(model: String, messages: List<ChatMessage>, maxTokens: Int, temperature: Double): LlmResult {
                nonZdr += model
                return LlmResult("""{"include":["biography:0"],"exclude":[],"reasons":[]}""", model, "Free", 10, 5, 0, 0.0, 5)
            }
            override suspend fun embed(model: String, inputs: List<String>, policy: ProviderPolicy) = EmbedResult(inputs.map { FloatArray(4) }, model, "Zdr", 1, 0.0, 1)
        }
        val store = InMemoryStore()
        val clock = FixedClock(at)
        val st = UserSettings(selectiveContext = true, pacing = false, slipOneIn = 0.0, outreach = false, web = false, evolution = false, dailyCapUsd = 5.0)
        val badBehaviour = Behaviour(b.version, b.prompts, badModels, b.timing, b.voice, b.guardrails, b.memory, b.life,
            b.outreach, b.scout, b.evolution, b.testing, b.loops, b.shaping, b.tags, b.stance, b.feelings, b.options)
        val engine = CompanionEngine(store, Router(client, store, { badBehaviour }, { st }, clock), { badBehaviour }, { st }, clock, Random(7))
        engine.saveCharacter(ReplyContextHarness.ambiguousCard)
        clock.time = maxOf(clock.time, engine.receiveUserMessage("how did the exam go?"))
        val out = engine.runDueExchange() as ExchangeOutcome.Replied
        assertTrue(client.nonZdr.isEmpty(), "the unverified fallback is never called")
        assertTrue(client.zdr.size >= 2, "ZDR decision attempts + compose ran")
        assertTrue(out.messages.isNotEmpty())
        assertTrue(store.recentCosts(50).any { it.job == "decide" }, "the failed ZDR decision attempts are logged")
    }
}
