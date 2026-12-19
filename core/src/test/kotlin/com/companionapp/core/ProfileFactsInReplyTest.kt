package com.companionapp.core

import kotlinx.coroutines.test.runTest
import java.time.LocalDate
import java.time.LocalTime
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Repair F-03 / R-09: retained picks resolve into reply-time facts independent of a short prose summary. */
class ProfileFactsInReplyTest {
    private val zone = FixedClock(0)
    private val at = zone.at(LocalDate.of(2026, 12, 12), LocalTime.of(20, 0))
    private val b = repoBehaviour()
    private val settings = UserSettings(selectiveContext = true, pacing = false, slipOneIn = 0.0, outreach = false, web = false,
        evolution = false, dailyCapUsd = 5.0)
    private val baseRead = """{"wants":"chat","mood":"fine","tone":"light","situation":"banter","matters":1,"topics":[],"query":"","needs_reply":true,"sincere_ai_question":false,"crisis":false,"note":""}"""
    private val reply = """{"move":"reply","bubbles":["ok"]}"""
    private fun isRead(msgs: List<ChatMessage>) = msgs.first().content.contains("You read the newest")
    private fun isCompose(msgs: List<ChatMessage>): Boolean {
        val s = msgs.first().content
        return s.contains("You are writing as") && !isRead(msgs)
    }

    private fun engine(store: InMemoryStore, client: OpenRouterClient, clock: FixedClock = FixedClock(at)): CompanionEngine =
        CompanionEngine(store, Router(client, store, { b }, { settings }, clock), { b }, { settings }, clock, Random(7))

    private fun manyBioPicks(): List<String> {
        val bio = b.options.getValue("biography")
        val sorted = bio.options.sortedWith(compareBy({ bio.parts.indexOfFirst { p -> p.id == it.part } }))
        val picks = sorted.filter { it.id != "biography_setback_retake_year" }.take(54).map { it.id }
        return picks + "biography_setback_retake_year"
    }

    @Test fun fiftyFivePicksWithAnIncompleteSummaryReachATopicalReplyAndStayOutOfAGreeting() = runTest {
        val picks = manyBioPicks()
        assertEquals(55, picks.size)
        val retakeText = b.options.getValue("biography").byId("biography_setback_retake_year")!!.text
        val card = CharacterCard(
            name = "Mira", age = "34", city = "Pune", userName = "Alex", relationshipKind = "close friend",
            biography = "They study at college.", // deliberately incomplete summary from a drafting model
            picks = mapOf("biography" to picks),
        )
        val store = InMemoryStore()
        assertTrue(engine(store, FakeClient { _, _ -> reply }).saveCharacter(card))
        // Reopen and round-trip through export/import: picks and prose are kept exactly.
        val reopened = engine(store, FakeClient { _, _ -> reply }).character()
        assertEquals(picks, reopened.picks.getValue("biography"))
        val imported = CardExport.fromV2(CardExport.toV2(reopened), b.tags.tags)
        assertEquals(picks, imported.picks.getValue("biography"))

        val client = FakeClient { _, msgs ->
            if (isRead(msgs)) baseRead
                .replace("\"topics\":[]", "\"topics\":[\"exam\",\"course\",\"college\",\"class\"]")
                .replace("\"query\":\"\"", "\"query\":\"exam course college class\"")
            else reply
        }
        val clock = FixedClock(at)
        val e = engine(store, client, clock)
        clock.time = maxOf(clock.time, e.receiveUserMessage("how did the exam go?"))
        e.runDueExchange()
        val topical = client.calls.last { isCompose(it.second) }.second.joinToString("\n") { it.content }
        assertTrue(retakeText in topical, "the omitted last-section pick reaches a topical reply prompt")
        assertTrue("They study at college." in topical, "the short summary stays as written")

        // An unrelated greeting stays identity/voice only: no pick facts leak in.
        val greetClient = FakeClient { _, msgs -> if (isRead(msgs)) baseRead else reply }
        val e2 = engine(store, greetClient, clock)
        clock.time = maxOf(clock.time, e2.receiveUserMessage("hey, you around?"))
        e2.runDueExchange()
        val greeting = greetClient.calls.last { isCompose(it.second) }.second.joinToString("\n") { it.content }
        assertFalse(retakeText in greeting, "an unrelated greeting does not get pick facts")
        assertFalse("They study at college." in greeting)
    }

    @Test fun correctionSupersedesPickDerivedFactsToo() {
        val options = mapOf("biography" to OptionFile(
            field = "biography", parts = listOf(OptionPart("x", "X", max = 0)),
            options = listOf(OptionItem("hist", "x", "History course", "They studied a history course at college.")),
        ))
        val card = CharacterCard(name = "Mira", userName = "Alex", biography = "They enjoy painting.",
            picks = mapOf("biography" to listOf("hist")))
        val memory = Memory(text = "Mira's course is biology.", createdAt = at, source = Memory.SOURCE_YOU, pinned = true)
        val sel = SelectiveContext.select(
            card, ReadResult(topics = listOf("course", "biology"), query = "course biology"),
            listOf(Message(role = Role.USER, text = "actually my course is biology", createdAt = at)),
            emptyList(), memories = listOf(memory), options = options,
        )
        assertTrue("Correction: Mira's course is biology." in sel.card)
        assertFalse("studied a history course" in sel.card, "the superseded pick fact is not resurrected")
        assertTrue("biography:pick:hist" in sel.excluded, "superseded pick is recorded as excluded: ${sel.excluded}")
    }

    @Test fun unacceptedDraftAndRemovedPickNeverBecomeReplyFacts() = runTest {
        val store = InMemoryStore()
        val bakerText = b.options.getValue("work").byId("work_baker")!!.text
        val clock = FixedClock(at)
        val card = CharacterCard(name = "Mira", userName = "Alex", relationshipKind = "close friend",
            work = "They help at a family shop.", picks = mapOf("work" to listOf("work_baker")))
        store.put(CompanionEngine.KEY_CHARACTER, lenientJson.encodeToString(CharacterCard.serializer(), card))
        val drafting = engine(store, FakeClient { _, _ -> "They bake pastries downtown." }, clock)
        val draft = drafting.writeFromPicks(card, "work")
        assertEquals("They bake pastries downtown.", draft)
        assertEquals(card, drafting.character(), "an unaccepted draft never changes the saved card")

        var topics = listOf("work", "bakery")
        val client = FakeClient { _, msgs ->
            if (isRead(msgs)) baseRead.replace("\"topics\":[]", "\"topics\":[${topics.joinToString(",") { "\"$it\"" }}]")
                .replace("\"query\":\"\"", "\"query\":\"${topics.joinToString(" ")}\"")
            else reply
        }
        val e = engine(store, client, clock)
        clock.time = maxOf(clock.time, e.receiveUserMessage("how is work going?"))
        e.runDueExchange()
        val first = client.calls.last { isCompose(it.second) }.second.joinToString("\n") { it.content }
        assertTrue(bakerText in first, "the saved pick fact reaches a relevant reply")
        assertFalse("They bake pastries downtown." in first, "an unaccepted draft is not a reply fact")

        // Removing the pick (saved edit) means it is never resurrected.
        e.saveCharacter(e.character().copy(picks = mapOf("work" to emptyList())))
        val reopened = engine(store, client, clock).character()
        assertTrue(reopened.picks["work"].orEmpty().isEmpty())
        topics = listOf("work", "bakery", "family", "shop")
        clock.time = maxOf(clock.time, e.receiveUserMessage("still busy at work?"))
        e.runDueExchange()
        val second = client.calls.last { isCompose(it.second) }.second.joinToString("\n") { it.content }
        assertFalse(bakerText in second, "a removed pick is not resurrected")
        assertTrue("family shop" in second)
    }
}
