package com.companionapp.core

import java.nio.file.Files
import java.time.LocalDate
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue
import kotlinx.serialization.json.jsonObject

/** Corrected, stopped or forgotten things reaching a request, a picture or Companion 2 by a side door. */
class ReviewPrivacyTest {
    private val now = 1_800_000_000_000L
    private val store = InMemoryStore()
    private val staging = LinkStaging(Files.createTempDirectory("review-share-").toFile())
    private val clock = FixedClock(now)
    private val b = repoBehaviour()
    private val settings = UserSettings(slipOneIn = 0.0, pacing = false, outreach = false, web = false)
    private val engine = CompanionEngine(store, Router(FakeClient { _, _ -> "{}" }, store, { b }, { settings }, clock), { b }, { settings }, clock, Random(3))
    private val plain = CharacterCard(name = "Mira", age = "24", userName = "Sam", city = "Delhi", relationship = "friend", relationshipKind = "friend",
        biography = "Grew up by the sea. Studied law for a year.", appearance = "Tall. Has a scar on the chin.",
        interests = "Pottery, old films", profileEntries = listOf(ProfileEntry("p1", "Grew up by the sea."), ProfileEntry("p2", "Has a scar on the chin.")))
    private fun corrected(c: CharacterCard) = ProfileDetails.edit(ProfileDetails.edit(c, "p1", "Grew up in the hills.", WordingChange.CORRECTED),
        "p2", "Has a dimple on the chin.", WordingChange.CORRECTED)

    private fun share(at: Long) = assertIs<LinkSyncPlan.Launch>(LinkSender.planSync(store, staging, 2L, LinkPeerState.READY, at))
    private fun words(l: LinkSyncPlan.Launch) = String(l.bytes, Charsets.UTF_8)
    private fun context(c: CharacterCard) = suggestContext(c, emptyList(), emptyList(), emptyList(), b.options, b.weekContent)

    @Test fun aMistakenSentenceIsNotSentToHelpersOrThePlanner() {
        assertTrue("by the sea" in context(plain))
        val c = context(corrected(plain))
        assertFalse("by the sea" in c, c); assertFalse("scar" in c, c)
        assertTrue("Studied law" in c)
    }

    @Test fun aStoppedInterestIsNotSentToHelpersOrThePlanner() {
        val with = plain.copy(interestEntries = listOf(Interest("i1", "Pottery")))
        val c = context(Interests.setPast(with, "i1", true, now)!!)
        assertFalse("Pottery" in c, c)
        assertTrue("old films" in c, c)
    }

    @Test fun aMistakenLookDoesNotReachAPicture() {
        val line = AppearanceSheet.line(corrected(plain), b.options)
        assertFalse("scar" in line, line)
        assertTrue("Tall" in line, line)
    }

    @Test fun aMistakenSentenceIsNotSharedAndCorrectingItCallsForANewShare() {
        assertTrue(engine.saveCharacter(plain))
        assertTrue(LinkSender.setAllowed(store, staging, 2L, true, now))
        assertTrue("by the sea" in words(share(now + 1)))
        assertTrue(engine.saveCharacter(corrected(engine.character())))
        val l = share(now + 2)
        assertFalse("by the sea" in words(l), words(l)); assertFalse("scar" in words(l), words(l))
        assertTrue("Studied law" in words(l))
        assertFalse("biography" in lenientJson.parseToJsonElement(words(l)).jsonObject["edit"]!!.jsonObject)
    }

    @Test fun aForgottenAnswerIsNotSharedWhenTheQuestionIsInTheMessageBefore() {
        assertTrue(engine.saveCharacter(plain))
        store.addMessage(Message(role = Role.COMPANION, text = "what time is your train?", createdAt = now - 20))
        store.addMessage(Message(role = Role.USER, text = "8:10, always packed", createdAt = now - 10))
        val id = engine.memory.addByYou("They take the 8:10 train to work.", Memory.KIND_FACT, "Commute", 6)
        val m = store.memory(id)!!
        engine.memory.details.forget(id, engine.memory.details.detailsOf(m).single { it.kind == DetailKind.TIME })
        assertTrue(LinkSender.setAllowed(store, staging, 2L, true, now))
        val l = share(now + 1)
        assertFalse("8:10" in words(l), words(l))
        assertEquals("\"0\"", lenientJson.parseToJsonElement(words(l)).jsonObject["moreMessages"].toString().let { if (it.startsWith("\"")) it else "\"$it\"" })
    }

    @Test fun aJoinedPersonIsOnePersonAtHome() {
        val r = engine.life.records
        assertTrue(engine.saveCharacter(plain.copy(homes = listOf(Home("home_1", city = "Delhi",
            people = listOf(HomePerson("c1", "Lee"), HomePerson("c2", "Leela")))))))
        r.saveCast(CastMember("c1", "Lee", "cousin")); r.saveCast(CastMember("c2", "Leela", "cousin"))
        engine.evolution.editPeople("Join") { (People.join(it, "c1", "c2", "Leela", engine.evolution.peopleIds()) as JoinResult.Joined).book }
        val said = engine.life.context(clock.time)
        assertTrue("shared with Leela." in said || "shared with Leela\n" in said, said)
    }

    @Test fun aLinkToAJoinedPersonKeepsTheirNameForAHelper() {
        val r = engine.life.records
        assertTrue(engine.saveCharacter(plain))
        r.saveCast(CastMember("c1", "Lee", "cousin")); r.saveCast(CastMember("c2", "Leela", "cousin"))
        var id = ""
        engine.evolution.editPeople("Join") { (People.join(it, "c1", "c2", "Leela", engine.evolution.peopleIds()) as JoinResult.Joined).also { j -> id = j.id }.book }
        val people = engine.helpCatalogue().people
        assertEquals(listOf("Leela", "Leela", "Leela"), listOf(id, "c1", "c2").map { people[it] })
    }
}
