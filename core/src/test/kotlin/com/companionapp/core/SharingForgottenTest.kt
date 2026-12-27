package com.companionapp.core

import java.nio.file.Files
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

class SharingForgottenTest {
    private val gen = 2L
    private val now = 1_800_000_000_000L
    private val store = InMemoryStore()
    private val staging = LinkStaging(Files.createTempDirectory("share-forgot-").toFile())
    private val engine = run {
        val clock = FixedClock(now)
        val b = repoBehaviour()
        val settings = UserSettings(slipOneIn = 0.0, pacing = false, outreach = false, web = false)
        CompanionEngine(store, Router(FakeClient { _, _ -> "{}" }, store, { b }, { settings }, clock), { b }, { settings }, clock, Random(3))
    }
    private val card = CharacterCard(
        name = "Mira", age = "24", userName = "Sam", relationship = "friend", relationshipKind = "friend",
        biography = "Grew up by the sea. Sam takes the 8:10 train to work.",
    )

    private fun share(at: Long): LinkSyncPlan.Launch =
        assertIs<LinkSyncPlan.Launch>(LinkSender.planSync(store, staging, gen, LinkPeerState.READY, at))

    private fun setUp() {
        assertTrue(engine.saveCharacter(card))
        assertTrue(LinkSender.setAllowed(store, staging, gen, true, now))
    }

    private fun doc(l: LinkSyncPlan.Launch) = lenientJson.parseToJsonElement(String(l.bytes, Charsets.UTF_8)).jsonObject

    @Test fun aForgottenTimeLeavesTheSharedProfileToo() {
        setUp()
        val id = engine.memory.addByYou("They take the 8:10 train to work.", Memory.KIND_FACT, "Commute", 6)
        val before = share(now + 1)
        assertTrue("8:10" in String(before.bytes))
        val details = engine.memory.details
        val m = store.memory(id)!!
        details.forget(id, details.detailsOf(m).single { it.kind == DetailKind.TIME })

        val after = share(now + 2)
        assertFalse("8:10" in String(after.bytes), String(after.bytes))
        val fields = doc(after)["fields"]!!.jsonObject
        assertEquals("Grew up by the sea.", fields["biography"]!!.jsonPrimitive.content)
        // Companion 2 saw only part of it, so it can't send back a replacement for the whole.
        assertFalse("biography" in doc(after)["edit"]!!.jsonObject)
        assertEquals("0", doc(after)["moreMemories"]!!.jsonPrimitive.content)
        assertEquals("0", doc(after)["moreMessages"]!!.jsonPrimitive.content)
    }

    @Test fun aFullShareAfterForgettingAWholeMemoryIsStillComplete() {
        setUp()
        store.addMessage(Message(role = Role.USER, text = "My sister Priya moved to Leeds.", createdAt = now - 10))
        val id = engine.memory.addByYou("Sister Priya moved to Leeds.", Memory.KIND_FACT, "Priya", 6)
        engine.memory.delete(id)
        val l = share(now + 1)
        assertFalse("Priya" in String(l.bytes))
        assertEquals("0", doc(l)["moreMemories"]!!.jsonPrimitive.content)
        assertEquals("0", doc(l)["moreMessages"]!!.jsonPrimitive.content)
    }

    @Test fun anotherCharacterOfTheSameNameDoesNotTakeOverTheLink() {
        setUp()
        share(now + 1)
        val person = LinkState.person(store)
        val other = card.copy(biography = "A different Mira altogether.")
        assertTrue(engine.evolution.importAsksAboutLink(other))
        assertTrue(engine.evolution.importCard(other).newPerson)
        assertTrue(LinkState.person(store) != person)
        assertFalse(LinkState.allowed(store, gen))
    }

    @Test fun theSameCharacterKeepsTheLinkWhenTheySaySo() {
        setUp()
        share(now + 1)
        val person = LinkState.person(store)
        assertFalse(engine.evolution.importAsksAboutLink(card))
        assertFalse(engine.evolution.importCard(card.copy(city = "Bath"), sameCharacter = true).newPerson)
        assertEquals(person, LinkState.person(store))
        assertTrue(LinkState.allowed(store, gen))
    }

    @Test fun aReturnedKindReplacesTheOldLabelAndUndoRestoresBoth() {
        setUp()
        val first = share(now + 1)
        assertIs<LinkSyncOutcome.Accepted>(LinkSender.recordResult(store, staging, gen, first.transfer, LinkV2.CODE_OK, "APPLIED", null, now + 2))
        val grant = LinkState.activeGrant(store, gen)!!
        val token = doc(first)["edit"]!!.jsonObject["relationshipKind"]!!.jsonPrimitive.content
        val raw = """{"v":2,"person":"${grant.person}","grant":"${grant.id}","transfer":"r1","base":${first.seq},"changes":[],"relationship":{"kind":"partner","token":"$token"}}"""
        val result = LinkReturn.apply(engine, gen, raw.toByteArray(), now + 3)
        assertEquals(LinkV2.Status.APPLIED, result.status)
        assertEquals("partner", engine.character().relationshipKind)
        assertEquals("partner", engine.character().relationship)
        assertTrue(engine.evolution.undo(result.changeId!!))
        assertEquals("friend", engine.character().relationshipKind)
        assertEquals("friend", engine.character().relationship)
    }
}
