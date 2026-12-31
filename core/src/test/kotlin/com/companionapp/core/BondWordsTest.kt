package com.companionapp.core

import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class BondWordsTest {
    private val b = repoBehaviour()
    private val clock = FixedClock(0)
    private val store = InMemoryStore()
    private val e = CompanionEngine(store, Router(FakeClient { _, _ -> "" }, store, { b }, { UserSettings() }, clock),
        { b }, { UserSettings() }, clock, Random(1))
    private val open = CharacterCard(name = "Mina", userName = "Alex", relationship = "")

    @Test fun nameOnlyActivationAndExplicitChoiceReachThePrompt() {
        for (chosen in listOf(false, true)) {
            val db = InMemoryStore()
            val engine = CompanionEngine(db, Router(FakeClient { _, _ -> error("offline") }, db,
                { b }, { UserSettings() }, clock), { b }, { UserSettings() }, clock)
            val blank = FirstRun.State().card.copy(name = "Mina")
            val card = if (chosen) BondWords.pick(blank, "close friend") else blank
            assertTrue(FirstRun.finish(db, { engine.saveCharacter(it) }, card))
            val saved = engine.character()
            assertEquals(if (chosen) "close friend" else "", saved.relationshipKind)
            assertEquals(chosen, "close friend" in engine.voiceSystem(saved))
            assertTrue(db.recentMessages(1).isEmpty())
        }
    }

    @Test fun anUnsaidBondIsWarmAndClaimsNothing() {
        val system = e.voiceSystem(open)
        assertTrue("Mina is Alex's texting companion (" in system, system.take(300))
        assertFalse("Alex's close friend" in system)
        assertTrue("Be warm, easy and interested in them" in system)
        assertFalse("You know each other well" in system)
        assertFalse("close friend" in e.suggestContext(open))
        assertEquals("", LinkCapabilities.forwardFields(open)["relationshipKind"].orEmpty())
        assertTrue("{{char}} and {{user}} text each other." in CardExport.toV2(open))
    }

    @Test fun aChosenKindIsSaidAsItIs() {
        assertTrue("Mina is Alex's partner." in e.voiceSystem(open.copy(relationshipKind = "partner")))
        val old = e.voiceSystem(CharacterCard(name = "Mina", userName = "Alex"))
        assertTrue("Mina is Alex's close friend." in old && "You know each other well" in old, "older cards read as before")
    }

    @Test fun ownWordsKeepTheirMeaning() {
        val flat = open.copy(relationship = "We're flatmates and she's the first to hear good news.")
        val system = e.voiceSystem(flat)
        assertTrue("as they put it: \"We're flatmates and she's the first to hear good news\"." in system, system.take(400))
        assertFalse("You know each other well" in system)
        assertEquals("flatmate of three years", BondWords.phrase(open.copy(relationship = "flatmate of three years")))
    }

    @Test fun pickingAKindFillsOnlyALabelAnswerAndPickingAgainClearsIt() {
        val partner = BondWords.pick(open, "partner")
        assertEquals("partner" to "partner", partner.relationship to partner.relationshipKind)
        assertEquals(open, BondWords.pick(partner, "partner"))
        val own = BondWords.pick(open.copy(relationship = "flatmates"), "friend")
        assertEquals("flatmates" to "friend", own.relationship to own.relationshipKind)
        assertEquals("", BondWords.kind(BondWords.pick(CharacterCard(), "close friend")), "an older label-only answer clears too")
    }

    @Test fun howTheyMetReachesRepliesAndLeavesOtherCardsAlone() {
        val met = open.copy(meeting = "At a college film club.")
        assertTrue("How you met them: At a college film club." in e.cardTextFor(met))
        assertTrue("How the two of you met: At a college film club." in e.suggestContext(met))
        assertFalse("met" in e.cardTextFor(open))
        assertTrue(e.profileDraft.sourceHash(open) != e.profileDraft.sourceHash(met))
        assertEquals(listOf("meeting changed"), e.evolution.structuralChanges(open, met))
        fun pick(text: String, topics: List<String>) = SelectiveContext.select(met, ReadResult(topics = topics),
            listOf(Message(role = Role.USER, text = text, createdAt = 0)), emptyList()).card
        assertTrue("How you met them: At a college film club." in pick("how did we meet again?", listOf("how we met")))
        assertFalse("film club" in pick("my boss is annoying", listOf("work")))
    }

    @Test fun aCardSavedBeforeMeetingExistedLoads() {
        val card = lenientJson.decodeFromString(CharacterCard.serializer(), """{"name":"Mira"}""")
        assertEquals("", card.meeting)
    }
}
