package com.companionapp.core

import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class BondHistoryTest {
    private val clock = FixedClock(1_800_000_000_000L)
    private var next = 1
    private val newId = { "b${next++}" }
    private val friends = CharacterCard(name = "Mina", userName = "Alex", relationship = "friends", relationshipKind = "friend",
        meeting = "We met at film club.", stage = "middle")

    private fun engine(): CompanionEngine {
        val b = repoBehaviour()
        val s = UserSettings(slipOneIn = 0.0, pacing = false, outreach = false, web = false)
        val store = InMemoryStore()
        return CompanionEngine(store, Router(FakeClient { _, _ -> error("no calls") }, store, { b }, { s }, clock), { b }, { s }, clock, Random(5))
    }

    /** Dating since June, with "mate" for any time and "love" only while dating. */
    private fun datingSinceJune(card: CharacterCard = friends): CharacterCard {
        val dating = BondHistory.changed(card, "dating", newId, from = "June")
        val id = dating.bondPeriods.last().id
        return BondHistory.addNickname(BondHistory.addNickname(dating, newId(), "mate", "when we're joking"), newId(), "love", periodId = id)
    }

    @Test fun datingSinceJuneThenJulyThenNever() {
        val june = datingSinceJune()
        assertEquals("dating", june.relationship)
        assertEquals("", june.relationshipKind)
        assertEquals("friends (earlier, not now); dating (now, from June)", BondHistory.line(june))
        assertEquals(listOf("mate", "love"), BondHistory.nicknamesNow(june).map { it.name })

        val id = june.bondPeriods.last().id
        val july = BondHistory.correct(june, id, from = "July")
        assertEquals(listOf("friends" to "", "dating" to "July"), july.bondPeriods.map { it.words to it.from })
        assertEquals(june.relationship, july.relationship)
        assertEquals(june.userNicknames, july.userNicknames)

        val removal = assertNotNull(BondHistory.removal(july, id))
        assertEquals(listOf("love"), removal.nicknames.map { it.name })
        assertTrue(removal.leavesOpen)
        val never = BondHistory.neverTrue(july, id)
        assertEquals("", never.relationship)
        assertEquals(listOf("friends"), never.bondPeriods.map { it.words })
        assertEquals(listOf("mate"), never.userNicknames.map { it.name })
        assertEquals("We met at film club.", never.meeting)
        assertFalse("dating" in BondHistory.line(never) || "love" in BondHistory.nicknameNote(never, "Alex"))
    }

    @Test fun closenessStaysAndUndoPutsThePeriodBack() {
        val e = engine()
        e.saveCharacter(friends)
        e.evolution.saveBond(e.evolution.bond().copy(trust = 0.8))
        val earned = e.evolution.bond()
        e.evolution.saveStudioEdit(datingSinceJune())
        val id = e.character().bondPeriods.last().id
        val undo = assertNotNull(e.evolution.saveStudioEdit(BondHistory.neverTrue(e.character(), id)))
        assertEquals(earned, e.evolution.bond())
        assertEquals("middle", e.character().stage)
        assertTrue(e.evolution.undoWithResult(undo).undone)
        assertEquals("dating", e.character().relationship)
        assertEquals(earned, e.evolution.bond())
        assertFalse(BondHistory.nextId(e.store, CharacterCard()) in e.character().bondPeriods.map { it.id } + e.character().userNicknames.map { it.id })
    }

    @Test fun anotherRoleSitsAlongsideAndAnEndedOneRetiresItsNickname() {
        val both = BondHistory.changed(friends, "flatmates", newId, alongside = true)
        assertEquals("friends, flatmates", both.relationship)
        assertEquals("friend", both.relationshipKind)
        val left = BondHistory.neverTrue(both, both.bondPeriods.last().id)
        assertEquals("friends", left.relationship)
        assertEquals("friend", left.relationshipKind)

        val june = datingSinceJune()
        val over = BondHistory.end(june, june.bondPeriods.last().id, "last week")
        assertEquals("", over.relationship)
        assertTrue("Don't call Alex \"love\"" in BondHistory.nicknameNote(over, "Alex"))
    }

    @Test fun anAnswerTypedOverIsKeptAndHoldsConditionalNicknames() {
        val typed = datingSinceJune().copy(relationship = "engaged")
        assertEquals(listOf("mate"), BondHistory.nicknamesNow(typed).map { it.name })
        assertTrue(BondHistory.needsAnswer(typed, "married"))
        assertFalse(BondHistory.needsAnswer(friends, "close friends"))
        val married = BondHistory.changed(typed, "married", newId)
        assertEquals(listOf("friends", "dating", "engaged", "married"), married.bondPeriods.map { it.words })
        assertEquals(listOf("married"), married.bondPeriods.filter { it.current }.map { it.words })
    }

    @Test fun historyIsExportedButNotSharedWithCompanion2() {
        val card = datingSinceJune()
        val read = CardImport.preview(CardExport.toV2(card)).card!!
        assertEquals(card.bondPeriods, read.bondPeriods)
        assertEquals(card.userNicknames, read.userNicknames)
        val plain = card.copy(bondPeriods = emptyList(), userNicknames = emptyList())
        assertEquals(LinkSnapshot.sourceSignature(InMemoryStore(), plain, clock.now()),
            LinkSnapshot.sourceSignature(InMemoryStore(), card, clock.now()))
    }

    @Test fun repliesUseTheHistoryWhenItIsAskedAbout() {
        val e = engine()
        val card = datingSinceJune()
        fun reply(text: String) = SelectiveContext.select(card, ReadResult(topics = listOf(text)),
            listOf(Message(id = 1, role = Role.USER, text = text, createdAt = 1)), emptyList()).card
        assertTrue("dating (now, from June)" in reply("how long have we been together"))
        assertFalse("June" in reply("train tickets"))
        assertTrue("dating (now, from June)" in e.voiceSystem(card) && "\"mate\" (when we're joking)" in e.voiceSystem(card))
    }

    @Test fun whatTheyAlreadyKnewIsNotSomethingToldInChat() {
        val e = engine()
        val event = ShapingEvent("se1", title = "Film club", whatHappened = "Nervous backstage.", knownToUser = "We both saw the screening.")
        e.shaping.save(event)
        val block = e.shaping.block(event, "Alex")
        assertTrue("We both saw the screening." in block && "told_story" in block)
        assertFalse(e.shaping.get("se1")!!.sharedWithUser)

        // A reply that started before a correction neither restores the old story nor marks the new one as told.
        e.shaping.save(event.copy(whatHappened = "Calm backstage."))
        e.shaping.told(event, 5)
        assertEquals("Calm backstage.", e.shaping.get("se1")!!.whatHappened)
        assertFalse(e.shaping.get("se1")!!.sharedWithUser)
        e.shaping.told(e.shaping.get("se1")!!, 6)
        assertTrue(e.shaping.get("se1")!!.sharedWithUser)
        e.shaping.delete("se1")
        e.shaping.told(event, 7)
        assertEquals(null, e.shaping.get("se1"))
    }
}
