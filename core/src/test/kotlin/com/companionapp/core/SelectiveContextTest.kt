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

/** Round 3, Phase C (C1): selective reply context behind a setting, facts shortlisted by topic and person. */
class SelectiveContextTest {
    private val zone = FixedClock(0)
    private val at = zone.at(LocalDate.of(2026, 12, 12), LocalTime.of(20, 0))
    private val baseRead = """{"wants":"chat","mood":"fine","tone":"light","situation":"banter","matters":1,"topics":[],"query":"","needs_reply":true,"sincere_ai_question":false,"crisis":false,"note":""}"""
    private val reply = """{"move":"reply","bubbles":["ok"]}"""

    private fun read(topics: String = "[]", query: String = "", note: String = ""): String =
        baseRead.replace("\"topics\":[]", "\"topics\":$topics")
            .replace("\"query\":\"\"", "\"query\":\"$query\"")
            .let { if (note.isBlank()) it else it.replace("\"note\":\"\"", "\"note\":\"$note\"") }

    private fun settings(selective: Boolean) = UserSettings(
        selectiveContext = selective, pacing = false, slipOneIn = 0.0, outreach = false, web = false,
        evolution = false, dailyCapUsd = 5.0,
    )

    private fun engine(
        readJson: String,
        decision: String? = null,
        selective: Boolean = true,
        card: CharacterCard = ReplyContextHarness.studentCard,
        pool: Boolean = false,
        setup: (CompanionEngine) -> Unit = {},
    ): Triple<CompanionEngine, FixedClock, FakeClient> {
        val client = FakeClient { _, msgs ->
            val sys = msgs.first().content
            when {
                sys.contains("You read the newest") -> readJson
                sys.contains("choose which profile facts") -> decision ?: """{"include":[],"exclude":[],"reasons":[]}"""
                else -> reply
            }
        }
        val store = InMemoryStore()
        val clock = FixedClock(at)
        val b = repoBehaviour(pool)
        val st = settings(selective)
        val router = Router(client, store, { b }, { st }, clock)
        val e = CompanionEngine(store, router, { b }, { st }, clock, Random(7))
        e.saveCharacter(card)
        setup(e)
        return Triple(e, clock, client)
    }

    private suspend fun exchange(e: CompanionEngine, clock: FixedClock, text: String): ExchangeOutcome.Replied {
        clock.time = maxOf(clock.time, e.receiveUserMessage(text))
        return e.runDueExchange() as ExchangeOutcome.Replied
    }

    private fun isCompose(msgs: List<ChatMessage>): Boolean {
        val sys = msgs.first().content
        return sys.contains("You are writing as") && !sys.contains("You read the newest")
    }

    private fun composeMessages(client: FakeClient): List<ChatMessage> =
        client.calls.last { isCompose(it.second) }.second

    private fun composeText(client: FakeClient): String = composeMessages(client).joinToString("\n") { it.content }

    @Test fun selectiveOffKeepsTheFullCardAsBefore() = runTest {
        val (e, clock, client) = engine(read(), selective = false)
        exchange(e, clock, "hey, you around?")
        val text = composeText(client)
        for (piece in listOf("Work: third-year college student", "Home: a shared flat near campus",
            "Family: younger brother Rohan", "Interests: guitar, cricket", "Life so far: failed an exam",
            "How you look: short dark hair")) {
            assertTrue(piece in text, "setting off keeps today's full card: missing '$piece'")
        }
        assertEquals(2, client.calls.size)
    }

    @Test fun greetingKeepsIdentityVoiceAndRelationshipOnly() = runTest {
        val (e, clock, client) = engine(read())
        val out = exchange(e, clock, "hey, you around?")
        val text = composeText(client)
        assertTrue("Name: Mira" in text)
        assertTrue("Age: 34" in text)
        assertTrue("Personality: warm, dry humour" in text)
        val system = composeMessages(client).first().content
        assertTrue("HOW YOU TEXT" in system && "WHERE THE TWO OF YOU ARE" in system)
        for (piece in listOf("Work:", "Home:", "Family:", "Friends:", "Interests:", "Life so far:", "How you look:",
            "shared flat", "round glasses", "guitar", "failed an exam")) {
            assertFalse(piece in text, "unrelated '$piece' leaked into a greeting")
        }
        val d = assertNotNull(e.decisionFor(out.messages.first().exchangeId!!))
        assertEquals("greeting", d.contextMode)
        assertTrue(d.contextReasons.any { it.startsWith("Greeting") })
        val lines = DecisionText.lines(d)
        assertTrue(lines.any { it.startsWith("Greeting") }, "Why view explains the choice")
        assertTrue(lines.none { it.contains("third-year college student") || it.contains("guitar") },
            "Why lines carry no raw profile text or prompt")
        assertEquals(2, client.calls.size, "greeting needs no decision-model call")
    }

    @Test fun examFollowUpKeepsExamAndCollegeFactsAndDropsUnrelatedOnes() = runTest {
        val (e, clock, client) = engine(read("[\"exam\",\"course\"]", "exam course"))
        exchange(e, clock, "how did the exam go?")
        val text = composeText(client)
        assertTrue("failed an exam" in text, "the exam fact is present")
        assertTrue("third-year college student" in text, "the college fact is present")
        for (piece in listOf("shared flat near campus", "round glasses", "guitar, cricket", "younger brother Rohan")) {
            assertFalse(piece in text, "unrelated '$piece' stayed out of an exam follow-up")
        }
        assertEquals(2, client.calls.size, "an unambiguous shortlist keeps the call count unchanged")
    }

    @Test fun siblingQuestionKeepsTheFamilyFactAndOnlyThatCastMember() = runTest {
        val (e, clock, client) = engine(read("[\"Rohan\",\"family\"]", "Rohan brother"), setup = { eng ->
            eng.life.records.saveCast(CastMember("c1", "Rohan", "brother"))
            eng.life.records.saveCast(CastMember("c2", "Neha", "best friend"))
        })
        exchange(e, clock, "how's Rohan doing?")
        val text = composeText(client)
        assertTrue("younger brother Rohan" in text)
        assertTrue("Their people: Rohan, brother" in text)
        assertFalse("Neha" in text, "only the person asked about is kept")
        for (piece in listOf("third-year college student", "shared flat near campus", "round glasses",
            "guitar, cricket", "failed an exam")) {
            assertFalse(piece in text, "unrelated '$piece' stayed out of a sibling question")
        }
    }

    @Test fun photoRequestKeepsAppearanceOnly() = runTest {
        val asked = baseRead.replace("\"crisis\":false", "\"picture\":true,\"crisis\":false")
        val (e, clock, client) = engine(asked)
        val out = exchange(e, clock, "send me a selfie")
        val text = composeText(client)
        assertTrue("How you look: short dark hair, round glasses, light brown eyes, average height" in text)
        for (piece in listOf("third-year college student", "shared flat near campus", "younger brother Rohan",
            "guitar, cricket", "failed an exam")) {
            assertFalse(piece in text, "unrelated '$piece' stayed out of a photo request")
        }
        assertEquals("photo", e.decisionFor(out.messages.first().exchangeId!!)?.contextMode)
    }

    @Test fun sensitiveConversationUsesMinimalContext() = runTest {
        val heavy = baseRead.replace("\"tone\":\"light\"", "\"tone\":\"heavy\"")
            .replace("\"situation\":\"banter\"", "\"situation\":\"distress\"")
            .replace("\"matters\":1", "\"matters\":4")
        val (e, clock, client) = engine(heavy)
        val out = exchange(e, clock, "i feel really hopeless today")
        val text = composeText(client)
        assertTrue("Name: Mira" in text && "Personality: warm, dry humour" in text)
        for (piece in listOf("Work:", "Home:", "Family:", "Friends:", "Interests:", "Life so far:", "How you look:",
            "shared flat", "guitar", "failed an exam")) {
            assertFalse(piece in text, "minimal context keeps '$piece' out of a sensitive moment")
        }
        assertEquals("sensitive", e.decisionFor(out.messages.first().exchangeId!!)?.contextMode)
    }

    @Test fun correctionSupersedesTheOlderCardSentenceBeforeRanking() = runTest {
        val card = ReplyContextHarness.studentCard.copy(
            biography = "Mira studied a history course at college.\nFailed an exam in her twenties and repeated a year; picked herself up with help.",
        )
        val (e, clock, client) = engine(read("[\"course\",\"biology\"]", "", "corrected course to biology"), card = card,
            setup = { eng ->
                eng.store.addMemory(Memory(text = "Mira's course changed from history to biology this term.",
                    importance = 5, createdAt = at, source = Memory.SOURCE_YOU, pinned = true))
            })
        val out = exchange(e, clock, "actually I switched from history to biology this term")
        val text = composeText(client)
        assertTrue("Correction: Mira's course changed from history to biology this term." in text,
            "the user correction is authoritative and present")
        assertFalse("studied a history course" in text, "the superseded card line is excluded")
        val d = assertNotNull(e.decisionFor(out.messages.first().exchangeId!!))
        assertTrue(d.contextReasons.any { it.contains("corrected fact") }, "Why view explains the correction")
    }

    @Test fun voiceAndRelationshipStayIdenticalWhenSelectiveIsOn() = runTest {
        fun section(text: String, from: String, to: String): String =
            text.substringAfter(from).substringBefore(to)
        val (eOff, cOff, clOff) = engine(read("[\"exam\",\"course\"]", "exam course"), selective = false)
        exchange(eOff, cOff, "how did the exam go?")
        val sysOff = composeMessages(clOff).first().content
        val (eOn, cOn, clOn) = engine(read("[\"exam\",\"course\"]", "exam course"), selective = true)
        exchange(eOn, cOn, "how did the exam go?")
        val sysOn = composeMessages(clOn).first().content
        assertEquals(section(sysOff, "HOW YOU TEXT", "WHERE THE TWO OF YOU ARE"),
            section(sysOn, "HOW YOU TEXT", "WHERE THE TWO OF YOU ARE"), "voice stays identical")
        assertEquals(section(sysOff, "WHERE THE TWO OF YOU ARE", "NEVER"),
            section(sysOn, "WHERE THE TWO OF YOU ARE", "NEVER"), "relationship register stays identical")
        assertTrue(sysOn.length < sysOff.length, "the compose prompt is smaller with selective context")
    }
}
