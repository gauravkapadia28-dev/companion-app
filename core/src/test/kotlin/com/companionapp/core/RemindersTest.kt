package com.companionapp.core

import kotlinx.coroutines.test.runTest
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** "Remind me at nine", from asking to the text itself, and every way it can be called off in between. */
class RemindersTest {
    private val wednesday = LocalDate.of(2027, 1, 20)
    private val clock = FixedClock(0).also { it.time = it.at(wednesday, LocalTime.of(15, 0)) }
    private fun at(h: Int, m: Int = 0, d: LocalDate = wednesday) = clock.at(d, LocalTime.of(h, m))
    private val backing = InMemoryStore()
    private var failSaving = false
    private var failMessages = false
    private val store = object : Store by backing {
        override fun putRecord(kind: String, key: String, json: String?) {
            if (failSaving && kind == Reminder.KIND) throw IllegalStateException("disk full")
            backing.putRecord(kind, key, json)
        }
        override fun addMessage(m: Message): Long {
            if (failMessages && m.role == Role.COMPANION) throw IllegalStateException("disk full")
            return backing.addMessage(m)
        }
    }
    private var settings = UserSettings(pacing = false, slipOneIn = 0.0, quietStart = "22:00", quietEnd = "08:00")
    private var phone = ReminderPhone()
    private var asks = ""
    private var loops = ""
    private var updates = ""
    private var reply = "ok"
    private var duringReply: () -> Unit = {}
    private val client = FakeClient { _, msgs ->
        if (msgs.first().content.contains("You read the newest"))
            """{"wants":"chat","tone":"light","situation":"plans","matters":1,"topics":[],"needs_reply":true,"new_loops":[$loops],"loop_updates":[$updates],"reminders":[$asks]}"""
        else { duringReply(); """{"move":"reply","bubbles":["$reply"]}""" }
    }
    private val b = repoBehaviour()
    private fun newEngine() = CompanionEngine(store, Router(client, store, { b }, { settings }, clock), { b }, { settings }, clock, Random(7))
        .also { it.reminderPhone = { phone } }
    private val e = newEngine().also { it.saveCharacter(CharacterCard(name = "Mina", userName = "Alex", city = "Delhi")) }

    private val practiceLoop = """{"what":"practise interview answers","kind":"plan_together","when":"tonight","importance":3}"""
    private fun ask(words: String = "at nine", at: String = "2027-01-20T21:00", about: String = "practise interview answers",
                    line: String = "time to practise?", extra: String = "") =
        """{"do":"set","about":"$about","when":"$words","at":"$at","line":"$line"$extra}"""

    private suspend fun say(text: String, reads: String = "", update: String = "", loop: String = "", answer: String = "ok"): ExchangeOutcome {
        asks = reads; updates = update; loops = loop; reply = answer
        e.receiveUserMessage(text)
        val out = e.runDueExchange()
        clock.time += 60_000
        return out
    }

    private suspend fun agreed(): Reminder {
        say("Let's practise my interview answers tonight. Remind me at nine.", ask(), loop = practiceLoop, answer = "sure, i'll remind you at 9")
        return e.reminders.all().single()
    }

    private fun texts() = backing.recentMessages(100).filter { it.role == Role.COMPANION }.map { it.text }
    private suspend fun wake(time: Long): DeliveryReport { clock.time = time; return e.outreach.deliverDue(background = true) }
    private fun lastWriting() = client.calls.last { it.second.first().content.contains("You read the newest").not() }.second.joinToString("\n") { it.content }

    // ---- choosing by hand ----

    @Test fun oneThatWasNotSetCanBeGivenATimeOrPutAway() = runTest {
        say("remind me to call the bank tomorrow at nine", ask("tomorrow at nine", "", "call the bank", "bank call time"))
        val refused = e.reminders.all().single()
        assertEquals(Reminder.NOT_SET, refused.state)
        assertEquals(ReminderWhy.QUIET_HOURS, e.reminderDesk.choose(refused.id, at(23)))
        assertEquals(Reminder.NOT_SET, e.reminders.all().single().state)
        assertNull(e.reminderDesk.choose(refused.id, at(20)))
        val set = e.reminders.all().single()
        assertEquals(Reminder.SET, set.state); assertEquals(at(20), set.at)
        assertEquals(set.planId, e.loops.all().single().id)
        e.reminders.dismiss(set.id)
        assertEquals(1, e.reminders.all().size, "one that is set isn't put away")
    }

    // ---- agreeing ----

    @Test fun itIsSavedBeforeSheSaysYesAndKeepsItsOwnPlan() = runTest {
        var whenWriting: List<Reminder>? = null
        duringReply = { whenWriting = whenWriting ?: e.reminders.all() }
        val r = agreed()
        assertEquals(listOf(r), whenWriting)
        assertEquals(at(21), r.at); assertEquals(Reminder.SET, r.state); assertEquals("time to practise?", r.text)
        val plan = e.loops.all().single()
        assertEquals(plan.id, r.planId)
        assertEquals(at(21), plan.dueAt, "one plan, at nine")
        assertEquals("Reminder set · Tonight at 9 pm", ReminderText.row(r, clock.now(), clock))
        assertTrue("sure, i'll remind you at 9" in texts())
        assertEquals(at(21), e.outreach.nextAt())
    }

    @Test fun anUnclearTimeIsAskedAboutAndAYesSetsIt() = runTest {
        say("remind me to call the bank tomorrow at nine", ask("tomorrow at nine", "", "call the bank", "bank call time"), answer = "will do")
        assertEquals(Reminder.NOT_SET, e.reminders.all().single().state)
        assertEquals(ReminderWhy.TIME_UNCLEAR, e.reminders.all().single().reason())
        assertFalse(texts().any { it == "will do" }, "she can't agree to what isn't set")
        assertNull(e.outreach.nextAt())
        say("in the morning, 9 am", ask("9 am tomorrow", "2027-01-21T09:00", "call the bank", "bank call time"), answer = "ok")
        assertEquals(listOf(Reminder.SET), e.reminders.all().map { it.state })
        assertEquals(at(9, d = wednesday.plusDays(1)), e.reminders.all().single().at)
    }

    @Test fun theReaderIsOnlyAskedAboutRemindersWhenThereMightBeOne() = runTest {
        fun asked() = client.calls.last { it.second.first().content.contains("You read the newest") }.second.last().content.contains(ReminderDesk.READ_NOTE)
        say("haha that song again"); assertFalse(asked())
        say("9 baje yaad dila dena"); assertTrue(asked())
        agreed(); say("cheers"); assertTrue(asked(), "one is waiting")
    }

    @Test fun nothingIsMadeOfWordsThatOnlyMentionReminding() = runTest {
        say("I'll remind you at nine", ask()); say("did you remind me at nine?", ask())
        assertTrue(e.reminders.all().isEmpty()); assertTrue(e.loops.all().isEmpty())
    }

    @Test fun aPromiseTheReaderMissedIsNotMade() = runTest {
        say("can you remind me about the bank", answer = "yep, i'll remind you!")
        assertFalse(texts().any { "remind you!" in it }, texts().toString())
        assertTrue("No reminder is saved" in lastWriting())
    }

    @Test fun settingsAndThePhoneAreExplainedBeforeAgreeing() = runTest {
        suspend fun refused(words: String = "at nine", at: String = "2027-01-20T21:00"): ReminderWhy? {
            e.reminders.all().forEach { e.reminders.delete(it.id) }
            say("remind me ${words} to stretch", ask(words, at, "stretch", "stretch now"), answer = "sure")
            val r = e.reminders.all().single()
            assertEquals(Reminder.NOT_SET, r.state)
            assertFalse(texts().last() == "sure")
            return r.reason()
        }
        assertEquals(ReminderWhy.QUIET_HOURS, refused("at 10:30 pm", "2027-01-20T22:30"))
        settings = settings.copy(outreach = false); assertEquals(ReminderWhy.TEXTING_OFF, refused())
        settings = settings.copy(outreach = true); phone = ReminderPhone(background = false)
        assertEquals(ReminderWhy.BACKGROUND_OFF, refused())
        phone = ReminderPhone(); settings = settings.copy(openingsPerDay = 0); assertEquals(ReminderWhy.DAILY_LIMIT, refused())
        settings = settings.copy(openingsPerDay = null); phone = ReminderPhone(exact = false)
        assertEquals(ReminderWhy.APPROXIMATE, refused())
        assertTrue("around 9 pm" in lastWriting())
        say("yes, nine is fine", ask("nine", about = "stretch", line = "stretch now"))
        val r = e.reminders.all().single()
        assertEquals(Reminder.SET, r.state)
        assertEquals("Reminder set · Tonight around 9 pm", ReminderText.row(r, clock.now(), clock))
        assertTrue(ReminderText.upFront(settings, ReminderPhone(true, false, false)).size == 3)
    }

    @Test fun aSaveThatFailsPromisesNothing() = runTest {
        failSaving = true
        say("Remind me at nine to stretch.", ask(about = "stretch", line = "stretch now"), answer = "sure, i'll remind you")
        assertTrue(e.reminders.all().isEmpty()); assertTrue(e.loops.all().isEmpty())
        assertFalse(texts().any { "i'll remind you" in it })
        assertTrue("couldn't save" in lastWriting())
    }

    @Test fun tryingAFailedReplyAgainKeepsOneReminder() = runTest {
        duringReply = { throw java.io.IOException("network down") }
        assertIs<ExchangeOutcome.Failed>(say("Remind me at nine to stretch.", ask(about = "stretch", line = "stretch now")))
        val r = e.reminders.all().single()
        duringReply = {}
        backing.put(CompanionEngine.KEY_DUE, clock.now().toString())
        assertIs<ExchangeOutcome.Replied>(e.runDueExchange())
        assertEquals(listOf(r), e.reminders.all())
        // Called off from the plan, it isn't set again by reading the same message once more.
        assertNotNull(e.reminders.cancel(r.id))
        backing.put(CompanionEngine.KEY_LAST_ANSWERED, "0"); backing.put(CompanionEngine.KEY_DUE, clock.now().toString())
        e.runDueExchange()
        assertEquals(listOf(Reminder.CANCELLED), e.reminders.all().map { it.state })
    }

    // ---- sending ----

    @Test fun twoWakesAtNineSendOneWithoutACall() = runTest {
        val r = agreed()
        val calls = client.calls.size
        assertTrue(wake(at(20, 59)).sent.isEmpty())
        val sent = wake(at(21)).sent.single()
        assertEquals("time to practise?", sent.text)
        assertTrue(wake(at(21)).sent.isEmpty()); assertTrue(newEngine().outreach.deliverDue(true).sent.isEmpty())
        clock.time = at(20, 30); assertTrue(e.outreach.deliverDue(true).sent.isEmpty(), "turning the clock back sends nothing twice")
        assertEquals(1, texts().count { it == "time to practise?" })
        assertEquals(calls, client.calls.size)
        val done = e.reminders.get(r.id)!!
        assertEquals(Reminder.SENT, done.state); assertEquals(sent.id, done.messageId); assertEquals(at(21), done.sentAt)
        assertEquals(done, e.reminders.sentAs(sent.id))
        assertEquals("open", e.loops.get(r.planId)!!.state, "sending it doesn't say they practised")
        assertEquals("You asked them to remind you: practise interview answers", e.outreach.whyFor(sent.exchangeId))
    }

    @Test fun aLateWakeStillSendsAndAUselessOneIsMissed() = runTest {
        val r = agreed()
        assertEquals("time to practise?", wake(at(21, 5)).sent.single().text)
        e.reminders.save(r)
        assertTrue(wake(at(22)).sent.isEmpty())
        val missed = e.reminders.get(r.id)!!
        assertEquals("Missed", ReminderText.row(missed, clock.now(), clock))
        assertEquals("open", e.loops.get(r.planId)!!.state)
        assertNull(e.reminders.nextAt())
    }

    @Test fun theMessageAndItsCompletionAreSavedTogether() = runTest {
        val r = agreed()
        failMessages = true
        assertTrue(runCatching { wake(at(21)) }.isFailure)
        assertEquals(Reminder.SET, e.reminders.get(r.id)!!.state)
        failMessages = false; failSaving = true
        assertTrue(runCatching { wake(at(21, 1)) }.isFailure)
        assertFalse("time to practise?" in texts(), "no message without its record")
        failSaving = false
        assertEquals(1, wake(at(21, 2)).sent.size)
    }

    @Test fun afterASilenceTheReminderGoesAndTheCheckInDoesNot() = runTest {
        agreed()
        e.outreach.saveOpening(Opening("o1", "$wednesday", at(21, 2), at(23), "followup", "the bank", "", listOf("any news from the bank?"), 1.0, clock.now()))
        val r = wake(at(21, 40))
        assertEquals(listOf("time to practise?"), r.sent.map { it.text })
        assertTrue(e.outreach.pending().isEmpty())
        assertTrue(wake(at(21, 41)).sent.isEmpty())
    }

    @Test fun beingHurtHoldsCheckInsButNotAPromise() = runTest {
        agreed()
        e.life.applyFriction(2, "they forgot", "none", listOf(1), clock.now())
        assertNotNull(e.life.frictionNow(at(21)))
        assertEquals(1, wake(at(21)).sent.size)
    }

    @Test fun itWaitsForAPauseInTheChat() = runTest {
        agreed()
        backing.addMessage(Message(role = Role.COMPANION, text = "so anyway", createdAt = at(20, 58), deliverAt = at(20, 58)))
        assertTrue(wake(at(21)).sent.isEmpty())
        assertEquals(at(21, 3), e.outreach.nextAt())
        assertEquals(1, wake(at(21, 3)).sent.size)
    }

    // ---- calling it off ----

    @Test fun turningTextingFirstOffCancelsAndTurningItOnDoesNotRevive() = runTest {
        val r = agreed()
        e.outreach.saveOpening(Opening("o1", "$wednesday", at(20), at(23), "share", "a song", "", listOf("listen"), 1.0, clock.now()))
        settings = settings.copy(outreach = false); e.outreach.saveSettings(settings)
        settings = settings.copy(outreach = true); e.outreach.saveSettings(settings)
        assertEquals(ReminderWhy.TEXTING_OFF, e.reminders.get(r.id)!!.reason())
        assertTrue(e.outreach.pending().isEmpty())
        assertTrue(wake(at(21)).sent.isEmpty())
        assertEquals("open", e.loops.get(r.planId)!!.state)
    }

    @Test fun cancellingKeepsThePlanAndCallingOffStopsBoth() = runTest {
        val r = agreed()
        assertEquals(Reminder.CANCELLED, e.reminders.cancel(r.id)!!.state)
        assertEquals("open", e.loops.get(r.planId)!!.state)
        assertTrue(e.reminders.undoCancel(r))
        e.loops.update(r.planId, "cancelled", null, null, clock.now())
        assertEquals("Reminder cancelled", ReminderText.row(e.reminders.get(r.id)!!, clock.now(), clock))
        assertFalse(e.reminders.undoCancel(r), "not while its plan is off")
        assertTrue(wake(at(21)).sent.isEmpty())
    }

    @Test fun mutingStopsCheckInsOnly() = runTest {
        val r = agreed()
        e.loops.update(r.planId, "muted", null, null, clock.now())
        assertEquals("time to practise?", wake(at(21)).sent.single().text)
    }

    @Test fun aMutedTopicStaysOutOfTheReminder() = runTest {
        val job = e.loops.add("user", "hospital results", now = clock.now())
        e.loops.update(job.id, "muted", null, null, clock.now())
        say("remind me at nine to stretch", ask(about = "stretch", line = "stretch, and any hospital results"))
        assertEquals("reminder: stretch", e.reminders.all().single().text)
    }

    @Test fun cancelThatInTheChatLeavesThePlan() = runTest {
        val r = agreed()
        say("Actually, cancel that", """{"do":"cancel","ref":"M1"}""", answer = "ok, no reminder")
        assertEquals(Reminder.CANCELLED, e.reminders.get(r.id)!!.state)
        assertEquals("open", e.loops.get(r.planId)!!.state)
        assertTrue("is cancelled, but the plan itself still stands" in lastWriting())
    }

    @Test fun cancelThatWithTwoRemindersHoldsBothUntilTheySay() = runTest {
        val r = agreed()
        say("and remind me at 8 pm to send the map", ask("8 pm", "2027-01-20T20:00", "send the map", "map time"))
        say("cancel that", """{"do":"cancel"}""", answer = "which one?")
        assertTrue(e.reminders.active().all { it.held() == ReminderWhy.WHICH })
        assertTrue(wake(at(20)).sent.isEmpty())
        clock.time = at(20, 10)
        say("just the map", """{"do":"cancel","ref":"M1"},{"do":"keep","ref":"M2"}""", answer = "ok")
        assertEquals(listOf(r.id), e.reminders.active().map { it.id })
        assertEquals("time to practise?", wake(at(21)).sent.single().text)
    }

    @Test fun aWithdrawalWhileSheIsWritingStopsThePromise() = runTest {
        var once = false
        duringReply = { if (!once) { once = true; e.receiveUserMessage("actually, cancel that") } }
        assertIs<ExchangeOutcome.NotYet>(say("Remind me at nine to stretch.", ask(about = "stretch", line = "stretch now"), answer = "sure, i'll remind you at 9"))
        assertTrue(texts().isEmpty())
        asks = """{"do":"cancel","ref":"M1"}"""; reply = "ok, no reminder"
        assertIs<ExchangeOutcome.Replied>(e.runDueExchange())
        assertEquals(listOf("ok, no reminder"), texts())
        assertEquals(listOf(Reminder.CANCELLED), e.reminders.all().map { it.state })
    }

    @Test fun anUnreadCancellationHoldsTheSend() = runTest {
        agreed()
        clock.time = at(20, 50)
        e.receiveUserMessage("never mind about tonight")
        assertTrue(wake(at(21)).sent.isEmpty())
    }

    @Test fun aCancellationThatCannotBeSavedHoldsTheText() = runTest {
        val r = agreed()
        failSaving = true
        assertNull(e.reminders.cancel(r.id)); assertTrue(e.reminders.couldNotSaveCancel(r.id))
        failSaving = false
        assertTrue(wake(at(21)).sent.isEmpty())
        assertEquals(Reminder.CANCELLED, e.reminders.cancel(r.id)!!.state)
        assertFalse(e.reminders.couldNotSaveCancel(r.id))
    }

    // ---- moving, waiting for a word ----

    @Test fun aMovedPlanTakesItsReminderAlong() = runTest {
        val r = agreed()
        e.loops.update(r.planId, "moved", "tomorrow 8pm", null, clock.now())
        assertEquals(at(20, d = wednesday.plusDays(1)), e.reminders.get(r.id)!!.at)
        assertTrue(wake(at(21)).sent.isEmpty())
        e.loops.update(r.planId, "moved", "tomorrow 11pm", null, clock.now())
        assertEquals(ReminderWhy.QUIET_HOURS, e.reminders.get(r.id)!!.held())
    }

    @Test fun anotherTimeThatDoesNotWorkNeverFallsBackToTheOldOne() = runTest {
        val r = agreed()
        say("make that 9:30", """{"do":"change","ref":"M1","when":"9:30"}""")
        assertEquals(at(21, 30), e.reminders.get(r.id)!!.at)
        say("make that ten", """{"do":"change","ref":"M1","when":"ten"}""")
        assertEquals(ReminderWhy.QUIET_HOURS, e.reminders.get(r.id)!!.held())
        assertTrue(wake(at(21, 30)).sent.isEmpty())
    }

    @Test fun aConditionNeedsTheirWordInTime() = runTest {
        suspend fun set(): Reminder {
            e.reminders.all().forEach { e.reminders.delete(it.id) }
            clock.time = at(15)
            say("if I get home by nine, remind me then to practise", ask("by nine", extra = ""","if":"you're home""""))
            return e.reminders.all().single()
        }
        var r = set()
        assertEquals("Waiting for you to say you're home · Until 9 pm", ReminderText.row(r, clock.now(), clock))
        say("on my way", """{"do":"met","ref":"M1"}""")
        assertTrue(wake(at(21)).sent.isEmpty())
        assertEquals(Reminder.LAPSED, e.reminders.get(r.id)!!.state)
        assertEquals("open", e.loops.get(r.planId)!!.state)

        r = set()
        say("I'm home", """{"do":"met","ref":"M1"}""")
        say("oh wait, wrong building", """{"do":"not_met","ref":"M1"}""")
        assertNull(e.reminders.get(r.id)!!.conditionMetAt)
        assertNotNull(e.reminders.confirm(r.id))
        assertEquals(1, wake(at(21)).sent.size)
    }

    // ---- messages, retries and forgetting ----

    @Test fun deletingTheRequestWithdrawsItAndChangingItsTimeHoldsIt() = runTest {
        val r = agreed()
        e.editMessage(r.sourceIds.single(), "Let's practise my interview answers tonight! Remind me at nine.")
        assertEquals("", e.reminders.get(r.id)!!.hold)
        e.editMessage(r.sourceIds.single(), "Let's practise my interview answers tonight. Remind me at eight.")
        assertEquals(ReminderWhy.MESSAGE_CHANGED, e.reminders.get(r.id)!!.held())
        e.deleteMessage(r.sourceIds.single())
        assertEquals(ReminderWhy.MESSAGE_DELETED, e.reminders.get(r.id)!!.reason())
    }

    @Test fun aRetryReportsTheReminderAndNeverBringsItBack() = runTest {
        val r = agreed()
        val first = backing.recentMessages(10).first { it.role == Role.COMPANION }
        assertEquals(listOf(RetryReminder(r, stops = false)), e.retryReminders(first.id))
        reply = "yep, i'll remind you at 9"
        assertIs<ExchangeOutcome.Replied>(e.retry(first.id, "shorter"))
        assertEquals(listOf(r), e.reminders.all(), "a new wording books nothing")
        assertTrue("Saved: you'll text them tonight at 9 pm" in lastWriting())

        clock.time += 60_000
        say("cancel that", """{"do":"cancel","ref":"M1"}""", answer = "ok, no reminder")
        val yes = backing.recentMessages(10).first { it.role == Role.COMPANION }
        assertEquals(Reminder.CANCELLED, e.retryReminders(yes.id).single().reminder.state)
        asks = ask(); reply = "sure, i'll remind you at 9"
        assertIs<ExchangeOutcome.Replied>(e.retry(yes.id))
        assertEquals(listOf(Reminder.CANCELLED), e.reminders.all().map { it.state })
        assertFalse(texts().any { "i'll remind you" in it }, texts().toString())
    }

    @Test fun aRetryWrittenWhileTheReminderChangedReplacesNothing() = runTest {
        val r = agreed()
        val first = backing.recentMessages(10).first { it.role == Role.COMPANION }
        duringReply = { e.reminders.cancel(r.id) }
        assertEquals(ExchangeOutcome.ReviewChanges(ExchangeOutcome.Changed.REMINDERS), e.retry(first.id))
        assertNull(backing.message(first.id)!!.deletedAt)
    }

    @Test fun aRetryThatRemovesTheRequestSaysItStops() = runTest {
        say("hey", answer = "hey you")
        val first = backing.recentMessages(10).first { it.role == Role.COMPANION }
        agreed()
        assertTrue(e.retryReminders(first.id).single().stops)
        assertIs<ExchangeOutcome.Replied>(e.retry(first.id))
        assertEquals(ReminderWhy.MESSAGE_DELETED, e.reminders.all().single().reason())
    }

    @Test fun forgettingADetailStopsOnlyTheReminderThatGivesItAway() = runTest {
        agreed()
        say("remind me at 8 pm to pack for the train", ask("8 pm", "2027-01-20T20:00", "pack for the train", "train bag, go pack"))
        val id = backing.addMemory(Memory(text = "They usually take the 8:10 train to work", about = "commute", createdAt = clock.now()))
        val detail = e.memory.details.detailsOf(backing.memory(id)!!).single()
        assertEquals(listOf("pack for the train"), e.memory.details.preview(id, detail)!!.requested.map { it.about })
        val forgotten = assertNotNull(e.memory.details.forget(id, detail))
        assertEquals(listOf("practise interview answers"), e.reminders.active().map { it.about })
        e.memory.details.undo(forgotten)
        assertEquals(ReminderWhy.FORGOTTEN, e.reminders.all().first { "train" in it.about }.reason(), "undo doesn't restart it")
        assertEquals(listOf("time to practise?"), wake(at(21)).sent.map { it.text })
    }

    // ---- stored data ----

    @Test fun deletingTheChatOrResettingTheirLifeKeepsWhatIsStillToCome() = runTest {
        val r = agreed()
        say("remind me at 8 pm to stretch", ask("8 pm", "2027-01-20T20:00", "stretch", "stretch now"))
        e.reminders.cancel(e.reminders.active().first { it.about == "stretch" }.id)
        DataWiper.wipe(backing, DataWiper.CHAT)
        val left = e.reminders.all().single()
        assertEquals(r.id, left.id); assertTrue(left.sourceIds.isEmpty())
        DataWiper.wipe(backing, DataWiper.LIFE)
        assertEquals(r.id, e.reminders.active().single().id)
        e.loops.delete(r.planId)
        DataWiper.wipe(backing, DataWiper.LIFE)
        assertTrue(e.reminders.all().isEmpty())
    }

    @Test fun anOlderOrShorterRecordStillLoads() {
        backing.putRecord(Reminder.KIND, "rem9", """{"id":"rem9","at":5}""")
        assertTrue(e.reminders.get("rem9")!!.active)
    }

    @Test fun aPromisedReminderKeepsItsRoomInTheDay() = runTest {
        settings = settings.copy(openingsPerDay = 1)
        agreed()
        assertEquals("already has today's planned", e.outreach.plan().note)
        assertEquals(1, wake(at(21)).sent.size)
    }

    // ---- times ----

    @Test fun timesComeFromTheirWords() {
        fun time(words: String, said: String? = null, text: String = "remind me $words", from: LocalTime = LocalTime.of(15, 0), plan: Long? = null): Any? {
            val sent = clock.at(wednesday, from)
            return when (val a = ReminderTime.resolve(words, said?.let(LocalDateTime::parse), listOf(text), emptyList(), plan, sent, sent, clock)) {
                is ReminderTime.At -> clock.zoned(a.at).toLocalDateTime().toString()
                else -> a
            }
        }
        assertEquals("2027-01-20T21:00", time("at nine"))
        assertEquals("2027-01-20T15:20", time("in 20 minutes"))
        assertEquals("2027-01-20T16:30", time("in an hour and a half"))
        assertEquals("2027-01-21T07:30", time("tomorrow at 7:30 am"))
        assertEquals("2027-01-21T09:00", time("tomorrow at nine", "2027-01-21T09:00"))
        assertEquals("2027-01-20T21:00", time("nine tonight"))
        assertEquals(ReminderTime.Unclear, time("tomorrow at nine"))
        assertEquals(ReminderTime.Unclear, time("after work", "2027-01-20T18:00"))
        assertEquals(ReminderTime.Unclear, time("at nine", "2027-01-23T21:00"), "a day nobody mentioned")
        assertEquals(ReminderTime.Unclear, time("at eight", text = "remind me at nine"), "a time they didn't say")
        assertEquals(ReminderTime.Unclear, time("at nine", from = LocalTime.of(21, 30)))
        assertEquals("2027-01-21T07:00", time("at 7", "2027-01-21T07:00", "My train is tomorrow at 8. Remind me at 7"))
        assertEquals(ReminderTime.Passed, time("today at 9 am"))
    }

    @Test fun wednesdayAtNineExpiresStrictlyBefore2115() = runTest {
        val base = agreed()
        val exact = base.copy(usefulUntil = at(21, 15))
        e.reminders.save(exact)
        fun snapshot(): CompanionEngine {
            val copy = InMemoryStore()
            for (k in store.kvKeys("")) copy.put(k, store.get(k))
            for (kind in listOf(Loops.KIND, Reminder.KIND, Outreach.K_OPENING)) {
                store.records(kind).forEach { (id, v) -> copy.putRecord(kind, id, v) }
            }
            return CompanionEngine(copy, Router(client, copy, { b }, { settings }, clock), { b }, { settings }, clock, Random(1))
        }
        // 21:05 -> sends once, second wake sends nothing
        clock.time = at(21, 5)
        val e2105 = snapshot()
        assertEquals(1, e2105.outreach.deliverDue(background = false).sent.size)
        assertEquals(0, e2105.outreach.deliverDue(background = false).sent.size)
        // 21:14:59 -> sends once, second wake sends nothing
        clock.time = at(21, 14) + 59_000L
        val e2114 = snapshot()
        assertEquals(1, e2114.outreach.deliverDue(background = false).sent.size)
        assertEquals(0, e2114.outreach.deliverDue(background = false).sent.size)
        // 21:15:00 -> expired strictly, sends nothing and marks MISSED
        clock.time = at(21, 15)
        val e2115 = snapshot()
        assertEquals(0, e2115.outreach.deliverDue(background = false).sent.size)
        assertEquals(0, e2115.outreach.deliverDue(background = false).sent.size)
        assertEquals(Reminder.MISSED, e2115.reminders.get(exact.id)?.state)
    }
}
