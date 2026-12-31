package com.companionapp.core

import kotlinx.coroutines.test.runTest
import java.time.LocalDate
import java.time.LocalTime
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class HurtAndTagTest {
    private val clock = FixedClock(0).also { it.time = it.at(LocalDate.of(2026, 12, 12), LocalTime.of(10, 0)) }
    private val store = InMemoryStore()
    private var repair = "none"
    private var failWriting = false
    private val client = FakeClient { _, msgs ->
        if (msgs.first().content.contains("You read the newest"))
            """{"wants":"chat","tone":"light","situation":"banter","matters":1,"topics":[],"needs_reply":true,""" +
                """"repair_quality":"${if (msgs.any { "was unfair" in it.content }) repair else "none"}"}"""
        else if (failWriting) throw java.io.IOException("down")
        else """{"move":"reply","bubbles":["ok"]}"""
    }
    private val b = repoBehaviour()
    private var settings = UserSettings(slipOneIn = 0.0)
    private val e = CompanionEngine(store, Router(client, store, { b }, { settings }, clock), { b }, { settings }, clock, Random(7))
        .also { it.saveCharacter(CharacterCard(name = "Mina", userName = "Alex", stage = "middle")) }
    private val hour = 3_600_000L

    private fun hurt(level: Int) = e.life.applyFriction(level, "you laughed at the bookshop", "none", listOf(99L), clock.time)
    private fun now() = e.life.frictionNow(clock.time)

    @Test fun anApologyNeverMovesTheEndLater() {
        hurt(2)
        val end = e.life.endsAt(now()!!)
        clock.time = end - hour
        e.life.applyFriction(0, "", "full", listOf(2L), clock.time)
        val softened = now()!!
        assertEquals(1, softened.level)
        assertTrue(e.life.endsAt(softened) <= end)
    }

    @Test fun theSameApologyHelpsOnce() {
        hurt(2)
        clock.time += hour
        e.life.applyFriction(0, "", "full", listOf(2L), clock.time)
        val once = now()
        e.life.applyFriction(0, "", "full", listOf(2L), clock.time)
        assertEquals(once, now())
    }

    @Test fun aLongerLimitAppliesOnlyToLaterHurtsAndAShorterOneApplies() {
        settings = settings.copy(frictionMildHours = 4.0)
        hurt(1)
        val end = e.life.endsAt(now()!!)
        settings = settings.copy(frictionMildHours = 20.0)
        assertEquals(end, e.life.endsAt(now()!!))
        settings = settings.copy(frictionMildHours = 2.0)
        assertEquals(end - 2 * hour, e.life.endsAt(now()!!))
    }

    private fun say(text: String) { clock.time = maxOf(clock.time, e.receiveUserMessage(text)) }

    @Test fun anApologyIsNotCountedAgainAfterAFailedReplyOrARetry() = runTest {
        hurt(2)
        clock.time += hour
        repair = "partial"
        failWriting = true
        say("sorry, that was unfair")
        e.runDueExchange()
        val once = now()!!
        assertEquals(1, once.repairs)
        failWriting = false
        say("are you there?")
        val reply = (e.runDueExchange() as ExchangeOutcome.Replied).messages.first()
        assertEquals(1, now()!!.repairs, "the new message is read on its own and is no apology")
        clock.time = reply.deliverAt + 1
        e.retry(reply.id)
        assertEquals(1, now()!!.repairs)
    }

    @Test fun retryingOverTheApologyIsFlagged() = runTest {
        say("hi")
        val first = (e.runDueExchange() as ExchangeOutcome.Replied).messages.first()
        clock.time = first.deliverAt + 1
        hurt(2)
        repair = "partial"
        say("sorry, that was unfair")
        val later = (e.runDueExchange() as ExchangeOutcome.Replied).messages.first()
        clock.time = later.deliverAt + 1
        assertTrue(e.retryRemovesApology(first.id))
        assertTrue(!e.retryRemovesApology(later.id))
    }

    private val tags = b.tags.tags
    private fun setting(value: String) = tags.first { it.sets["textsFirst"]?.content == value }.label

    @Test fun aManualChoiceStaysWhenTheTagGoes() {
        val quiet = setting("rarely")
        val before = e.character()
        // Accepted: the plan is applied.
        val plan = e.planTagPick(before, before.copy(tags = quiet), listOf(quiet), emptyList())
        e.evolution.saveCardAndRoutine(plan.card, null, tagLedger = plan.ledger)
        assertEquals("rarely", e.character().textsFirst)
        e.evolution.saveCardAndRoutine(e.character().copy(textsFirst = "often"), null)
        e.evolution.saveCardAndRoutine(e.character().copy(textsFirst = "rarely"), null)
        val removed = e.planTagPick(e.character(), e.character().copy(tags = ""), emptyList(), listOf(quiet),
            TagEffects.read(store))
        assertEquals("rarely", removed.card.textsFirst)
    }

    @Test fun aTagThatWasKeptWithoutItsChangeNeverAppliesLater() {
        val quiet = setting("rarely")
        val chatty = setting("often")
        // "Keep tag only": the label is on the card and no plan was applied.
        val kept = e.character().copy(tags = quiet)
        val both = e.planTagPick(kept, kept.copy(tags = "$quiet, $chatty"), listOf(chatty), emptyList())
        assertEquals("often", both.card.textsFirst)
        val removed = e.planTagPick(both.card, both.card.copy(tags = quiet), emptyList(), listOf(chatty), both.ledger)
        assertEquals("sometimes", removed.card.textsFirst)
    }

    @Test fun tagAttributionClearsAfterManualOverrideAndPreservesRoutineLedger() {
        val quiet = setting("rarely")
        val before = e.character()
        val routineEntry = listOf(TagRoutineEffect(tag = "night_owl", beforeSeed = "s1", afterSeed = "s2"))
        val withRoutine = TagLedger(routine = routineEntry)
        val plan = e.planTagPick(before, before.copy(tags = quiet), listOf(quiet), emptyList(), withRoutine)
        assertEquals(routineEntry, plan.ledger.routine, "TagEffects.apply must preserve ledger.routine")
        assertEquals(quiet, TagText.tagSetting(plan.card, "textsFirst", tags, plan.ledger))
        e.evolution.saveCardAndRoutine(plan.card, null, tagLedger = plan.ledger)
        // Manual override drops provenance from TagLedger, so SetBy must stop attributing the tag.
        e.evolution.saveCardAndRoutine(e.character().copy(textsFirst = "often"), null)
        val loadedLedger = TagEffects.read(store)
        assertEquals("often", e.character().textsFirst)
        assertEquals(null, TagText.tagSetting(e.character(), "textsFirst", tags, loadedLedger))
    }

    @Test fun lateApologyReplayedAcrossRestartHelpsOnlyOnceAndKeepsDeadline() {
        val baseTime = clock.now()
        hurt(2)
        val start = assertNotNull(now())
        val deadline = assertNotNull(e.life.endsAt(start))
        clock.time = deadline - 3_600_000L
        val msgId = store.addMessage(Message(role = Role.USER, text = "I'm really sorry about earlier.", createdAt = clock.now()))
        e.life.applyFriction(level = 0, cause = "", repairQuality = "full", sourceIds = listOf(msgId), now = clock.now())
        val firstState = assertNotNull(now())
        assertTrue(e.life.endsAt(firstState) <= deadline)
        // Simulate restart with a fresh engine over the same store and replay the same message ID.
        val reopened = CompanionEngine(store, Router(FakeClient { _, _ -> "{}" }, store, { b }, { UserSettings(pacing = false, slipOneIn = 0.0) }, clock),
            { b }, { UserSettings(pacing = false, slipOneIn = 0.0) }, clock)
        reopened.life.applyFriction(level = 1, cause = "", repairQuality = "partial", sourceIds = listOf(msgId), now = clock.now())
        val replayState = assertNotNull(reopened.life.frictionNow(clock.now()))
        assertEquals(firstState.level, replayState.level)
        assertEquals(e.life.endsAt(firstState), reopened.life.endsAt(replayState))
    }
}
