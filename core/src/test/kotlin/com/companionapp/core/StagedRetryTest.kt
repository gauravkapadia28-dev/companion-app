package com.companionapp.core

import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import java.time.LocalDate
import java.time.LocalTime
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** A retry writes its answer first and touches the chat only when it can swap the whole thing in. */
class StagedRetryTest {
    private val clock = FixedClock(0).also { it.time = it.at(LocalDate.of(2026, 12, 12), LocalTime.of(20, 0)) }
    private val backing = InMemoryStore()
    private var failSaving = false
    private val store = object : Store by backing {
        override fun addMessage(m: Message): Long {
            if (failSaving && m.role == Role.COMPANION) throw IllegalStateException("disk full")
            return backing.addMessage(m)
        }
    }
    private var cap = 1000.0
    private var reply = """{"move":"reply","bubbles":["one","two"]}"""
    private var duringReply: () -> Unit = {}
    private val client = FakeClient { _, msgs ->
        if (msgs.first().content.contains("You read the newest"))
            """{"wants":"chat","tone":"light","situation":"banter","matters":1,"topics":[],"needs_reply":true,""" +
                """"new_loops":[{"what":"job interview","kind":"event","when":"tomorrow 3pm","importance":4}]}"""
        else { duringReply(); reply }
    }
    private val b = repoBehaviour()
    private val settings get() = UserSettings(slipOneIn = 0.0, dailyCapUsd = cap)
    private val e = CompanionEngine(store, Router(client, store, { b }, { settings }, clock), { b }, { settings }, clock, Random(7))
        .also { it.saveCharacter(CharacterCard(name = "Mina", userName = "Alex", city = "Delhi", stage = "middle")) }

    private suspend fun exchange(text: String): List<Message> {
        clock.time = maxOf(clock.time, e.receiveUserMessage(text))
        val out = e.runDueExchange() as ExchangeOutcome.Replied
        clock.time = out.messages.maxOf { it.deliverAt } + 1
        return out.messages
    }

    /**
     * Everything a person could notice: messages, feedback on them, memories, loops and what was taught.
     * Spending is left out on purpose: a call that was paid for stays paid for, whatever became of its answer.
     */
    private fun everything() = listOf(
        backing.all().filter { it.kind != Message.KIND_NOTICE },
        backing.records(Reactions.K_REACTION), backing.records(Reactions.K_REPLY), backing.records(Loops.KIND),
        backing.memoriesIncludingPending(), backing.summaries(),
        backing.kvKeys("").filter { it != CompanionEngine.KEY_RETRY_DRAFT && it != CompanionEngine.KEY_CHAT_SERVICE && !it.startsWith("spend.") }
            .associateWith { backing.get(it) },
    )

    private suspend fun ready(): Message {
        val first = exchange("my interview is tomorrow").first()
        e.reactions.set(first.id, Role.USER, "❤️", clock.now())
        backing.addMemory(Memory(text = "Mina said one", createdAt = clock.now(), sourceIds = listOf(first.id)))
        clock.time += 60_000
        reply = """{"move":"reply","bubbles":["new answer"]}"""
        return first
    }

    @Test fun aProviderFailureKeepsEverythingAndTheNote() = runTest {
        val first = ready()
        val before = everything()
        duringReply = { throw java.io.IOException("network down") }
        assertTrue(e.retry(first.id, "one line", teachVoice = true) is ExchangeOutcome.Failed)
        assertEquals(before, everything())
        assertEquals(RetryDraft(first.id, "one line", true), e.retryDraft(first.id))
        assertFalse(e.turnInProgress())

        duringReply = {}
        val out = e.retry(first.id, "one line", teachVoice = true) as ExchangeOutcome.Replied
        assertEquals(listOf("new answer"), out.messages.map { it.text })
        assertEquals("[\"one line\"]", backing.get("voice.retry_notes"), "taught once, on success")
        assertNull(e.retryDraft(first.id))
        assertEquals(listOf("my interview is tomorrow", "new answer"), backing.recentMessages(10).map { it.text })
        assertTrue(backing.memories().isEmpty(), "what it had said goes with it")
    }

    @Test fun theOldReplyStaysVisibleWhileTheNewOneIsWritten() = runTest {
        val first = ready()
        val before = everything()
        var during: List<Any?>? = null
        duringReply = { during = everything() }
        assertTrue(e.retry(first.id) is ExchangeOutcome.Replied)
        assertEquals(before, during)
        assertTrue(client.calls.last().second.none { "one" == it.content }, "and it isn't shown to the model")
        assertFalse(client.calls.last().second.last().content.contains("Mina: one"), "nor in the transcript")
    }

    @Test fun theCapRefusesBeforeAnyCallAndKeepsEverything() = runTest {
        val first = ready()
        val before = everything()
        val calls = client.calls.size
        cap = 0.00001
        val out = e.retry(first.id, "shorter") as ExchangeOutcome.Failed
        assertTrue(out.capped)
        assertEquals(calls, client.calls.size)
        assertEquals(before, everything())
        assertNull(e.dueAt(), "nothing is queued to run by itself")
    }

    @Test fun aMessageArrivingMeanwhileStopsTheReplacement() = runTest {
        val first = ready()
        duringReply = { duringReply = {}; e.receiveUserMessage("wait, one more thing") }
        assertEquals(ExchangeOutcome.ReviewChanges(ExchangeOutcome.Changed.MESSAGES), e.retry(first.id, "shorter"))
        assertEquals(listOf("my interview is tomorrow", "one", "two", "wait, one more thing"), backing.recentMessages(10).map { it.text })
        assertNull(backing.get("voice.retry_notes"))
        assertEquals("shorter", e.retryDraft(first.id)?.note)
        assertNotNull(e.dueAt(), "the new message still gets its answer")
    }

    @Test fun anEditArrivingMeanwhileStopsTheReplacement() = runTest {
        val first = ready()
        val mine = backing.recentMessages(10).first()
        duringReply = { duringReply = {}; runBlocking { assertTrue(e.editMessage(mine.id, "my exam is tomorrow")) } }
        assertEquals(ExchangeOutcome.ReviewChanges(ExchangeOutcome.Changed.MESSAGES), e.retry(first.id))
        assertEquals(listOf("my exam is tomorrow", "one", "two"), backing.recentMessages(10).map { it.text })
    }

    @Test fun aHeldDeleteOrNewFeedbackMeanwhileStopsTheReplacement() = runTest {
        val first = ready()
        duringReply = { duringReply = {}; assertTrue(e.holdDelete(first.id) > 0) }
        assertEquals(ExchangeOutcome.ReviewChanges(ExchangeOutcome.Changed.MESSAGES), e.retry(first.id))
        assertTrue(e.undoDelete(first.id), "Undo still works")
        duringReply = { duringReply = {}; e.reactAsUser(first.id, "😂") }
        assertEquals(ExchangeOutcome.ReviewChanges(ExchangeOutcome.Changed.MESSAGES), e.retry(first.id))
        assertNull(backing.message(first.id)?.deletedAt)
    }

    @Test fun aReviewThatIsOutOfDateMakesNoCall() = runTest {
        val first = ready()
        val reviewed = assertNotNull(e.retryPlan(first.id))
        e.receiveUserMessage("hello?")
        val calls = client.calls.size
        assertEquals(ExchangeOutcome.ReviewChanges(ExchangeOutcome.Changed.MESSAGES), e.retry(first.id, reviewed = reviewed))
        assertEquals(calls, client.calls.size)
        assertTrue(e.retry(first.id, reviewed = e.retryPlan(first.id)) is ExchangeOutcome.Replied)
    }

    @Test fun switchingTheChatServiceAwayAndBackRejectsTheLateAnswer() = runTest {
        val first = ready()
        val before = everything()
        duringReply = { duringReply = {}; e.chatServiceChanged(); e.chatServiceChanged() }
        assertEquals(ExchangeOutcome.ReviewChanges(ExchangeOutcome.Changed.CHAT_SERVICE), e.retry(first.id, "shorter"))
        assertEquals(before, everything())
        assertEquals("shorter", e.retryDraft(first.id)?.note)
    }

    @Test fun aFailedSaveKeepsTheAnswerForALocalSecondTry() = runTest {
        val first = ready()
        val before = everything()
        failSaving = true
        val failed = e.retry(first.id, "shorter") as ExchangeOutcome.Failed
        assertTrue(failed.answerReady)
        assertEquals(before, everything())
        val calls = client.calls.size
        val spent = backing.recentCosts(100).size

        failSaving = false
        val out = e.retry(first.id, "shorter") as ExchangeOutcome.Replied
        assertEquals(listOf("new answer"), out.messages.map { it.text })
        assertEquals(calls, client.calls.size, "no second call")
        assertEquals(spent, backing.recentCosts(100).size, "and no second charge")
        assertEquals("[\"shorter\"]", backing.get("voice.retry_notes"))
        assertEquals(1, e.loops.open().size)
    }

    @Test fun aReadyAnswerIsDroppedOnceTheChatHasMovedOn() = runTest {
        val first = ready()
        failSaving = true
        assertTrue((e.retry(first.id) as ExchangeOutcome.Failed).answerReady)
        failSaving = false
        e.receiveUserMessage("never mind")
        assertEquals(ExchangeOutcome.ReviewChanges(ExchangeOutcome.Changed.MESSAGES), e.retry(first.id))
        assertNull(backing.message(first.id)?.deletedAt)
    }

    @Test fun aRetryThatComesBackSilentKeepsTheOldReply() = runTest {
        val first = ready()
        val before = everything()
        reply = """{"move":"none","bubbles":[]}"""
        assertTrue(e.retry(first.id) is ExchangeOutcome.Failed)
        assertEquals(before, everything())
    }

    @Test fun aRemovedPictureLosesItsFileOnlyOnSuccess() = runTest {
        val first = ready()
        val deleted = mutableListOf<String>()
        e.deleteImageFile = { deleted += it }
        val picture = e.sendPicture("", first.exchangeId)
        PictureTakes.save(store, picture.id.toString(), listOf(StoredTake("m", "a.jpg")))
        failSaving = true
        assertTrue(e.retry(first.id) is ExchangeOutcome.Failed)
        assertTrue(deleted.isEmpty())
        failSaving = false
        assertTrue(e.retry(first.id) is ExchangeOutcome.Replied)
        assertEquals(listOf("a.jpg"), deleted)
    }

    @Test fun retryCommitsCleanlyWhenClockAdvancesDuringFailedSave() = runTest {
        val first = ready()
        val callsBefore = client.calls.size
        failSaving = true
        val failed = e.retry(first.id)
        assertTrue(failed is ExchangeOutcome.Failed && failed.answerReady)
        clock.time += 120_000L
        failSaving = false
        assertTrue(e.retry(first.id) is ExchangeOutcome.Replied)
        assertEquals(callsBefore + 2, client.calls.size, "local retry after failed save makes zero extra calls")
    }
}
