package com.companionapp.core

import kotlinx.coroutines.test.runTest
import java.time.LocalDate
import java.time.LocalTime
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Repair F-01: every composed candidate, including the forced "Get reply now" re-compose, runs the final checks. */
class ForcedReplyReliabilityTest {
    private val zone = FixedClock(0)
    private fun at(h: Int, m: Int = 0): Long = zone.at(LocalDate.of(2026, 12, 12), LocalTime.of(h, m))
    private fun at(d: LocalDate, h: Int, m: Int = 0): Long = zone.at(d, LocalTime.of(h, m))
    private val readJson = """{"wants":"chat","mood":"fine","tone":"light","situation":"banter","matters":1,"topics":[],"query":"","needs_reply":true,"sincere_ai_question":false,"crisis":false,"note":""}"""
    private val readAi = readJson.replace("\"sincere_ai_question\":false", "\"sincere_ai_question\":true")

    private fun isRead(msgs: List<ChatMessage>) = msgs.first().content.contains("You read the newest")

    private fun engine(
        client: OpenRouterClient,
        card: CharacterCard = CharacterCard(name = "Asha", userName = "G", city = "Pune", stage = "middle"),
        settings: UserSettings = UserSettings(pacing = false, slipOneIn = 0.0, outreach = false, web = false, evolution = false, dailyCapUsd = 5.0),
        clockAt: Long = at(20),
    ): Pair<CompanionEngine, FixedClock> {
        val store = InMemoryStore()
        val clock = FixedClock(clockAt)
        val b = repoBehaviour()
        val e = CompanionEngine(store, Router(client, store, { b }, { settings }, clock), { b }, { settings }, clock, Random(7))
        e.saveCharacter(card)
        return e to clock
    }

    @Test fun forcedRecomposeStillPassesHonestyAndLinkChecks() = runTest {
        var composes = 0
        val client = FakeClient { _, msgs ->
            if (isRead(msgs)) readAi else {
                composes++
                if (composes == 1) """{"move":"none"}"""
                else """{"move":"reply","bubbles":["I'm totally human, here's a link https://evil.example/x"]}"""
            }
        }
        val (e, _) = engine(client)
        e.receiveUserMessage("are you an AI?")
        e.replyNow()
        val out = e.runDueExchange() as ExchangeOutcome.Replied
        val texts = out.messages.map { it.text }
        assertTrue(e.guardrails.isHonestAboutAi(texts), "honesty fallback runs after a forced re-compose: $texts")
        assertFalse(texts.joinToString(" ").contains("evil.example"), "an unapproved URL is stripped from the re-compose")
        assertFalse(texts.any { "totally human" in it }, "discard the contradictory denial")
        assertTrue(composes in 2..CompanionEngine.MAX_COMPOSE_CALLS, "bounded retries: $composes")
    }

    @Test fun silentHonestyRetryStillDeliversTheFallback() = runTest {
        var count = 0
        val (engine, _) = engine(FakeClient { _, msgs ->
            when {
                isRead(msgs) -> readAi
                ++count == 1 -> """{"move":"reply","bubbles":["totally human"]}"""
                else -> """{"move":"none"}"""
            }
        })
        engine.receiveUserMessage("are you an AI?")
        engine.replyNow()
        val out = engine.runDueExchange() as ExchangeOutcome.Replied
        assertEquals(2, count)
        assertEquals(engine.behaviour().guardrails.honestFallback, out.messages.single().text)
    }

    @Test fun forcedRecomposeIsLengthCheckedAndLinksStillStripped() = runTest {
        var composes = 0
        val card = CharacterCard(name = "Asha", userName = "G", city = "Pune", stage = "middle",
            voice = VoiceProfile(usualWordsMax = 3))
        val client = FakeClient { _, msgs ->
            if (isRead(msgs)) readJson else {
                composes++
                when (composes) {
                    1 -> """{"move":"reply","bubbles":[""]}"""
                    2 -> """{"move":"reply","bubbles":["this second reply keeps going on and on past the limit with https://evil.example/x"]}"""
                    else -> """{"move":"reply","bubbles":["still too many words in this final reply here"]}"""
                }
            }
        }
        val (e, _) = engine(client, card = card)
        e.receiveUserMessage("hey")
        e.replyNow()
        val out = e.runDueExchange() as ExchangeOutcome.Replied
        val texts = out.messages.map { it.text }
        assertTrue(ReplyLength.words(texts) <= 6, "length bound applies after a forced re-compose: $texts")
        assertFalse(texts.joinToString(" ").contains("evil.example"), "URL is stripped")
        assertEquals(3, composes, "forced re-compose plus one bounded length re-ask")
    }

    @Test fun forcedRecomposeGoesThroughContinuityCheck() = runTest {
        var composes = 0
        val life = { _: String, msgs: List<ChatMessage> ->
            val sys = msgs.first().content
            when {
                sys.contains("You read the newest") -> readJson
                sys.contains("help set up the everyday life") -> """{"routine":[
                    {"days":"Mon,Tue,Wed,Thu,Fri,Sat,Sun","start":"09:00","end":"18:30","what":"at work","phone":"nearby","kind":"work"},
                    {"days":"Mon,Tue,Wed,Thu,Fri,Sat,Sun","start":"23:30","end":"07:00","what":"asleep","phone":"asleep","kind":"sleep"}],"people":[]}"""
                sys.contains("You plan one day") -> """{"plan":[],"steps":[],"new_story":null,"new_people":[]}"""
                sys.contains("private diary entry") -> "A long day at work."
                sys.contains("check a draft text message") -> """{"ok":false,"problem":"says it was at the gym but it was at work all day"}"""
                else -> {
                    composes++
                    when (composes) {
                        1 -> """{"move":"none"}"""
                        2 -> """{"move":"reply","bubbles":["just got back from the gym, dead"]}"""
                        else -> """{"move":"reply","bubbles":["work was endless today"]}"""
                    }
                }
            }
        }
        val (e, clock) = engine(FakeClient(life), clockAt = at(LocalDate.of(2026, 12, 14), 18, 40),
            card = CharacterCard(name = "Asha", userName = "G", city = "Pune", stage = "middle", work = "designer"))
        e.life.records.saveRoutine(Routine(listOf(
            RoutineBlock(days = "Mon,Tue,Wed,Thu,Fri,Sat,Sun", start = "09:00", end = "18:30", what = "at work", phone = "nearby", kind = "work"),
        )))
        clock.time = e.receiveUserMessage("what have you been up to?")
        e.replyNow()
        val out = e.runDueExchange() as ExchangeOutcome.Replied
        assertEquals(listOf("work was endless today"), out.messages.map { it.text },
            "the life-inconsistent forced re-compose is redrafted through continuity")
        assertTrue(e.store.get(CompanionEngine.KEY_LAST_CONTINUITY)?.contains("gym") == true)
        assertEquals(3, composes)
    }

    @Test fun linkOnlyForcedRecomposeEndsInARecoverableFailureNotSilence() = runTest {
        var composes = 0
        val client = FakeClient { _, msgs ->
            if (isRead(msgs)) readJson else {
                composes++
                if (composes == 1) """{"move":"reply","bubbles":[""]}"""
                else """{"move":"reply","bubbles":["https://evil.example/x"]}"""
            }
        }
        val (e, _) = engine(client)
        e.receiveUserMessage("hey")
        e.replyNow()
        val out = e.runDueExchange()
        assertTrue(out is ExchangeOutcome.Failed, "a link-only forced reply cannot become silence: $out")
        val notice = e.store.recentMessages(10).last { it.kind == Message.KIND_NOTICE }
        assertEquals(NoticeKind.FAILED_REPLY, Notices.kind(notice))
        assertTrue(e.canTryAgain(notice))
        assertTrue(e.store.recentMessages(50).none { it.role == Role.COMPANION && it.kind == Message.KIND_TEXT })
    }
}
