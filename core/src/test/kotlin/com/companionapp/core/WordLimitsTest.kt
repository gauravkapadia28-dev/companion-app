package com.companionapp.core

import kotlinx.coroutines.test.runTest
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class WordLimitsTest {
    private class Zoned(var time: Long, zone: ZoneId, private val held: Array<ZoneId> = arrayOf(zone)) :
        Clock({ held[0] }) {
        override fun now() = time
        fun move(to: ZoneId) { held[0] = to }
    }
    private val delhi = ZoneId.of("Asia/Kolkata")
    private val clock = Zoned(LocalDateTime.of(2026, 12, 12, 23, 30).atZone(delhi).toInstant().toEpochMilli(), delhi)
    private val store = InMemoryStore()
    private var reply = """{"move":"reply","bubbles":["Good luck, sweetheart!","practice at nine, sweetheart"]}"""
    private val client = FakeClient { _, msgs ->
        if (msgs.first().content.contains("You read the newest"))
            """{"wants":"chat","tone":"light","situation":"banter","matters":1,"topics":[],"needs_reply":true}"""
        else reply
    }
    private val b = repoBehaviour()
    private val settings = UserSettings(slipOneIn = 0.0)
    private val e = CompanionEngine(store, Router(client, store, { b }, { settings }, clock), { b }, { settings }, clock, Random(7))
        .also { it.saveCharacter(CharacterCard(name = "Mina", userName = "Alex", city = "Delhi", stage = "middle")) }

    private suspend fun exchange(text: String): List<Message> {
        clock.time = maxOf(clock.time, e.receiveUserMessage(text))
        return (e.runDueExchange() as ExchangeOutcome.Replied).messages
    }

    @Test fun neverCallAndNeverUseAreSeparate() {
        val call = CharacterCard(neverCallMe = "sweetheart")
        val use = CharacterCard(neverWords = "sweetheart")
        assertEquals("Good luck!", WordLimits.apply(call, "Good luck, sweetheart!"))
        assertEquals("Morning", WordLimits.apply(call, "Morning sweetheart"))
        assertEquals("Practice time", WordLimits.apply(call, "Sweetheart, practice time"))
        assertEquals("", WordLimits.apply(call, "you're my sweetheart."))
        val quote = "I wrote \"Good luck, sweetheart!\" last time."
        assertEquals(quote, WordLimits.apply(call, quote))
        assertEquals("", WordLimits.apply(use, quote))
        assertEquals("good luck", WordLimits.apply(use, "good luck, sweetheart"))
        assertEquals("Nothing to change.  Really.", WordLimits.apply(call, "Nothing to change.  Really."))
    }

    @Test fun theS11WalkthroughKeepsTheFirstMessageAndRewordsTheSecond() = runTest {
        val sent = exchange("wish me luck")
        assertEquals(2, sent.size)
        val (first, second) = sent
        clock.time = first.deliverAt
        assertTrue(second.deliverAt > clock.time)

        e.saveCharacter(e.character().copy(neverWords = "sweetheart"))

        assertEquals(first.text, store.message(first.id)?.text)
        assertTrue("sweetheart" in first.text)
        assertEquals("practice at nine", store.message(second.id)?.text)
        assertEquals("practice at nine", e.notificationMessage(second)?.text)
        val system = e.composeMessages(e.character(), e.liveState(clock.time), emptyList(), emptyList(), ReadResult(), "")
            .first().content
        assertTrue("sweetheart" in system)
        val prompt = e.composeMessages(e.character(), e.liveState(clock.time), listOf(first), emptyList(), ReadResult(), "")
            .last().content
        assertTrue("point back" in prompt)
    }

    @Test fun aBubbleThatIsOnlyTheWordIsDroppedBeforeItAppears() = runTest {
        reply = """{"move":"reply","bubbles":["ok","sweetheart"]}"""
        val (first, second) = exchange("hi")
        clock.time = first.deliverAt
        e.saveCharacter(e.character().copy(neverCallMe = "sweetheart"))
        assertNotNull(store.message(second.id)?.deletedAt)
        assertNull(e.notificationMessage(second))
    }

    @Test fun aLimitSavedWhileTheReplyIsWrittenStillApplies() = runTest {
        var saved = false
        val slow = FakeClient { _, msgs ->
            if (msgs.first().content.contains("You read the newest"))
                """{"wants":"chat","tone":"light","situation":"banter","matters":1,"topics":[],"needs_reply":true}"""
            else { saved = true; e.saveCharacter(e.character().copy(neverCallMe = "babe")); """{"move":"reply","bubbles":["night, babe"]}""" }
        }
        val engine = CompanionEngine(store, Router(slow, store, { b }, { settings }, clock), { b }, { settings }, clock, Random(7))
        clock.time = engine.receiveUserMessage("night")
        val out = engine.runDueExchange() as ExchangeOutcome.Replied
        assertTrue(saved)
        assertEquals(listOf("night"), out.messages.map { it.text })
    }

    @Test fun todayEndsAtTheMidnightWhereItWasSaidEvenAfterMovingToDubai() = runTest {
        val first = exchange("I have exams").first()
        clock.time = LocalDateTime.of(2026, 12, 12, 23, 58).atZone(delhi).toInstant().toEpochMilli()
        reply = """{"move":"reply","bubbles":["ok"]}"""
        val midnight = LocalDate.of(2026, 12, 13).atStartOfDay(delhi).toInstant().toEpochMilli()
        assertTrue(e.retry(first.id, "Less joking today") is ExchangeOutcome.Replied)
        val kept = e.voicePreferences().single()
        assertEquals(midnight, kept.until)
        assertEquals("Asia/Kolkata", kept.zone)

        clock.move(ZoneId.of("Asia/Dubai"))
        clock.time = midnight - 1
        assertEquals(1, e.voicePreferences().size)
        assertTrue("Less joking today" in e.samplesFor(e.character(), "banter"))
        clock.time = midnight
        assertTrue(e.voicePreferences().isEmpty())
        assertFalse("Less joking today" in e.samplesFor(e.character(), "banter"))
    }

    @Test fun aReplacementAfterMidnightDoesNotCarryTodayIntoTheNextDay() = runTest {
        val first = exchange("I have exams").first()
        clock.time = LocalDateTime.of(2026, 12, 12, 23, 58).atZone(delhi).toInstant().toEpochMilli()
        val asked = clock.time
        val failing = CompanionEngine(store, Router(FakeClient { _, _ -> throw java.io.IOException("down") }, store,
            { b }, { settings }, clock), { b }, { settings }, clock, Random(7))
        assertTrue(failing.retry(first.id, "Less joking today") is ExchangeOutcome.Failed)
        assertEquals(asked, e.retryDraft(first.id)?.at)
        clock.time += 10 * 60_000
        reply = """{"move":"reply","bubbles":["ok"]}"""
        assertTrue(e.retry(first.id, "Less joking today") is ExchangeOutcome.Replied)
        assertTrue(e.voicePreferences().isEmpty())
    }

    @Test fun thisReplyOnlyIsNotKeptAndAFirmLimitOutlivesLaterNotes() = runTest {
        var last = exchange("I have exams").first()
        reply = """{"move":"reply","bubbles":["ok"]}"""
        suspend fun again(note: String, scope: NoteScope? = null) {
            clock.time = maxOf(clock.time, last.deliverAt) + 1
            last = (e.retry(last.id, note, scope = scope) as ExchangeOutcome.Replied).messages.first()
        }
        again("shorter", NoteScope.THIS_REPLY)
        assertTrue(e.voicePreferences().isEmpty())
        again("Never joke about my exams")
        repeat(6) { again("funnier $it") }
        val system = e.voiceSystem(e.character())
        assertTrue("Never joke about my exams" in system)
        val firm = e.voicePreferences().single { it.text == "Never joke about my exams" }
        e.editVoicePreference(firm.id, "Never joke about my results")
        assertTrue("my results" in e.voiceSystem(e.character()))
        e.removeVoicePreference(firm.id)
        assertFalse("my results" in e.voiceSystem(e.character()))
    }
}
