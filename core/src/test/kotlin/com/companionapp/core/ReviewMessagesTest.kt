package com.companionapp.core

import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonObject
import java.time.LocalDate
import java.time.LocalTime
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/** Messages that would be lost, sent twice, or sent after they were called off. */
class ReviewMessagesTest {
    private val day = LocalDate.of(2027, 1, 20)
    private val clock = FixedClock(0).also { it.time = it.at(day, LocalTime.of(7, 30)) }
    private fun at(h: Int, m: Int = 0) = clock.at(day, LocalTime.of(h, m))
    private val backing = InMemoryStore()
    private var failOpening = false
    private val store = object : Store by backing {
        override fun putRecord(kind: String, key: String, json: String?) {
            if (failOpening && kind == Outreach.K_OPENING && json != null && "\"sent\"" in json) throw IllegalStateException("disk full")
            backing.putRecord(kind, key, json)
        }
    }
    private var settings = UserSettings(slipOneIn = 0.0, quietStart = "22:00", quietEnd = "07:00")
    private var plan = """{"threads":[],"ideas":[]}"""
    private var whilePicture: () -> Unit = {}
    private val client = object : OpenRouterClient({ "k" }) {
        override suspend fun chat(model: String, messages: List<ChatMessage>, maxTokens: Int, temperature: Double,
                                  policy: ProviderPolicy, reasoning: JsonObject?): LlmResult =
            LlmResult(if ("You plan the day ahead for" in messages.first().content) plan else """{"ok":true}""", model, "P", 10, 10, 0, 0.0001, 5)
        override suspend fun embed(model: String, inputs: List<String>, policy: ProviderPolicy): EmbedResult =
            EmbedResult(inputs.map { FakeClient.hashVector(it) }, model, "P", 10, 0.000001, 3)
        override suspend fun generateImage(model: String, prompt: String, references: List<String>, resolution: String?,
                                           quality: String?, maxUsdPerImage: Double?): ImageResult {
            whilePicture()
            return ImageResult(byteArrayOf(1, 2, 3), model, "P", 0.01, "gen-$model", 5)
        }
        override suspend fun endpoints(model: String) = listOf(EndpointInfo("P", null, null, 0, 1.0, perImageUsd = 0.01))
    }
    private val b = repoBehaviour()
    private val e = CompanionEngine(store, Router(client, store, { b }, { settings }, clock), { b }, { settings }, clock, Random(11)).also {
        var n = 0
        it.saveGeneratedImage = { "gen_chat_${++n}.jpg" }
        it.saveCharacter(CharacterCard(name = "Riya", userName = "G", city = "Pune", age = "29", appearance = "Tall, short dark hair.", work = "designer"))
    }
    private fun fromIt() = backing.recentMessages(50).filter { it.role == Role.COMPANION }

    private fun reminder(): Reminder {
        val p = e.loops.add("user", "call the bank", "event", "20 Jan 6 pm", 4, emptyList(), clock.now())
        return Reminder("rm1", p.id, "call the bank", "bank call time", at(18), at(19), clock.zone().id,
            createdAt = clock.now(), updatedAt = clock.now()).also { e.reminders.save(it) }
    }
    private fun opening(kind: String = "its_news") = Opening("op1", day.toString(), at(18), at(21), kind, "the terrace garden", "a clear evening",
        listOf("look at this sky"), 0.8, at(7)).also { e.outreach.saveOpening(it) }

    @Test fun aReminderGoesWhenQuietHoursEndWhileItIsStillUseful() = runTest {
        reminder()
        settings = settings.copy(quietStart = "17:30", quietEnd = "18:20")
        clock.time = at(18); e.outreach.deliverDue(true)
        val next = assertNotNull(e.outreach.nextAt())
        clock.time = next; e.outreach.deliverDue(true)
        assertEquals(Reminder.SENT, e.reminders.get("rm1")!!.state)
        assertTrue(next in at(18, 20)..at(18, 30), clock.zoned(next).toString())
    }

    @Test fun planningTheDayNeverMovesOrCancelsAPromisedReminder() = runTest {
        val r = reminder()
        plan = """{"threads":[{"id":"${r.planId}","topic":"call the bank","close":true}],"ideas":[]}"""
        e.outreach.plan()
        assertEquals(Reminder.SET, e.reminders.get("rm1")!!.state)
        plan = """{"threads":[{"id":"${r.planId}","topic":"call the bank","follow_up_on":"2027-01-22","close":false}],"ideas":[]}"""
        store.put(Outreach.KEY_PLANNED, null)
        e.outreach.plan()
        assertEquals(at(18), e.reminders.get("rm1")!!.at)
    }

    @Test fun aMutedPlanMentionedAgainStaysMuted() {
        val l = e.loops.add("user", "job interview", "event", "22 Jan", 4, emptyList(), clock.now())
        e.loops.update(l.id, "muted", null, "", clock.now())
        e.loops.add("user", "Job interview", "event", "23 Jan", 4, emptyList(), clock.now())
        assertEquals(listOf("muted"), e.loops.all().map { it.state })
    }

    @Test fun anOpeningThatCouldNotBeMarkedSentIsNotSentTwice() = runTest {
        opening()
        clock.time = at(18, 1); failOpening = true
        runCatching { e.outreach.deliverDue(true) }
        failOpening = false
        clock.time = at(18, 5); e.outreach.deliverDue(true)
        clock.time = at(20, 30); e.outreach.deliverDue(true)
        assertEquals(listOf("look at this sky"), fromIt().map { it.text })
    }

    @Test fun aPictureIsNotSentOnceTextingFirstIsTurnedOffWhileItIsMade() = runTest {
        settings = settings.copy(imagesEnabled = true)
        opening(Message.KIND_PICTURE)
        whilePicture = { settings = settings.copy(outreach = false); e.outreach.saveSettings(settings) }
        clock.time = at(18, 1); e.outreach.deliverDue(true)
        assertTrue(fromIt().isEmpty(), fromIt().toString())
        assertEquals("dropped", e.outreach.openings().single().status)
        assertTrue(PictureTakes.load(store, "outreach_op1").isEmpty(), "no picture is left behind under the working id")
    }

    @Test fun aPictureIsNotSentWhenTheyStartTalkingWhileItIsMade() = runTest {
        settings = settings.copy(imagesEnabled = true)
        opening(Message.KIND_PICTURE)
        whilePicture = { if (backing.recentMessages(5).isEmpty()) e.receiveUserMessage("i had an awful day") }
        clock.time = at(18, 1); e.outreach.deliverDue(true)
        assertTrue(fromIt().isEmpty(), fromIt().toString())
    }
}
