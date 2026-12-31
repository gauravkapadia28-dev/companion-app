package com.companionapp.core

import java.nio.file.Files
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** B16.2: explicit Update vs Start fresh identity isolation regardless of name or Companion 2 link. */
class CardImportIdentityTest {
    private val gen = 3L
    private val now = 1_800_000_000_000L
    private val clock = FixedClock(now)

    private fun newEnv(): Triple<InMemoryStore, CompanionEngine, LinkStaging> {
        val store = InMemoryStore()
        val staging = LinkStaging(Files.createTempDirectory("card-import-id-").toFile())
        val b = repoBehaviour()
        val settings = UserSettings(slipOneIn = 0.0, pacing = false, outreach = false, web = false)
        val engine = CompanionEngine(store, Router(FakeClient { _, _ -> "{}" }, store, { b }, { settings }, clock), { b }, { settings }, clock, Random(9))
        return Triple(store, engine, staging)
    }

    private fun minaCard(name: String, note: String, extraLinks: List<ProfileLink> = emptyList()) = CharacterCard(
        name = name,
        age = "27",
        city = "Delhi",
        biography = "Works at the corner shop.",
        week = WeekPlan(listOf(WeekActivity("act_1", WeekKinds.JOB, "Bookshop", "Corner"))),
        profileEntries = listOf(
            ProfileEntry(
                id = "pe1",
                text = "Keeps a brass key",
                note = note,
                links = listOf(ProfileLink(LinkKind.PERSON, "c1"), ProfileLink(LinkKind.EVENT, "e1")) + extraLinks,
            ),
        ),
        homes = listOf(Home(id = "h1", label = "Canal flat", city = "Delhi", people = listOf(HomePerson(personId = "c1", name = "Leela")))),
    )

    @Test fun sameNameWithoutLinkFreshStartIsolatesAllAssociationsAndHistory() {
        val (store, engine, _) = newEnv()
        val original = minaCard("Mina", "original private note")
        assertTrue(engine.saveCharacter(original))
        WeekLinks.write(store, WeekLinks(listOf(WeekRoutineLink("act_1", "blk_1"))))
        assertNull(LinkState.person(store))

        val incoming = minaCard(
            "Mina",
            "incoming note",
            extraLinks = listOf(ProfileLink(LinkKind.HOME, "missing_home"), ProfileLink(LinkKind.ACTIVITY, "act_1")),
        )
        val result = engine.evolution.importCard(incoming, Evolution.ImportMode.FRESH_START)
        assertTrue(result.newPerson)
        assertNull(result.changeId, "fresh start must not leave old card patch in History")

        val after = engine.character()
        val entry = after.profileEntries.single()
        assertEquals(listOf(ProfileLink(LinkKind.ACTIVITY, "act_1")), entry.links, "person/event/dangling links must be stripped")
        assertEquals("", after.homes.single().people.single().personId)
        assertTrue(WeekLinks.read(store).links.isEmpty())
        assertNotNull(LinkState.person(store))
        assertFalse(LinkState.allowed(store, gen))
    }

    @Test fun sameNameWithoutLinkUpdatePreservesValidAssociationsAndChat() {
        val (store, engine, _) = newEnv()
        val original = minaCard("Mina", "original note")
        assertTrue(engine.saveCharacter(original))
        store.addMessage(Message(role = Role.USER, text = "Hello Mina", createdAt = now))
        WeekLinks.write(store, WeekLinks(listOf(WeekRoutineLink("act_1", "blk_1"))))

        val incoming = minaCard("Mina", "updated note").copy(city = "Pune")
        val result = engine.evolution.importCard(incoming, Evolution.ImportMode.UPDATE)
        assertFalse(result.newPerson)
        assertNotNull(result.changeId)

        val after = engine.character()
        assertEquals("Pune", after.city)
        assertEquals(listOf(ProfileLink(LinkKind.PERSON, "c1"), ProfileLink(LinkKind.EVENT, "e1")), after.profileEntries.single().links)
        assertEquals("c1", after.homes.single().people.single().personId)
        assertEquals(1, WeekLinks.read(store).links.size)
        assertEquals(1, store.messagesAfter(0).size)
    }

    @Test fun renamedUpdateWithLinkKeepsIdentityGrantDraftsAndAssociations() {
        val (store, engine, staging) = newEnv()
        val original = minaCard("Mina", "original note")
        assertTrue(engine.saveCharacter(original))
        assertTrue(LinkSender.setAllowed(store, staging, gen, true, now))
        val personBefore = LinkState.person(store)
        WeekLinks.write(store, WeekLinks(listOf(WeekRoutineLink("act_1", "blk_1"))))
        store.addMessage(Message(role = Role.USER, text = "Still here", createdAt = now))

        val renamed = minaCard("Mina K.", "renamed note")
        val diff = engine.evolution.previewImportDiff(renamed)
        assertEquals("Mina", diff.currentName)
        assertEquals("Mina K.", diff.incomingName)
        assertTrue("Name" in diff.replacedFields)

        val result = engine.evolution.importCard(renamed, Evolution.ImportMode.UPDATE)
        assertFalse(result.newPerson)
        assertEquals(personBefore, LinkState.person(store))
        assertTrue(LinkState.allowed(store, gen))
        assertEquals("Mina K.", engine.character().name)
        assertEquals("c1", engine.character().homes.single().people.single().personId)
        assertEquals(1, WeekLinks.read(store).links.size)
        assertEquals(1, store.messagesAfter(0).size)
    }

    @Test fun freshStartWithIdenticalCardAndActiveLinkRevokesGrantAndIssuesNewPerson() {
        val (store, engine, staging) = newEnv()
        val original = minaCard("Mina", "same note")
        assertTrue(engine.saveCharacter(original))
        assertTrue(LinkSender.setAllowed(store, staging, gen, true, now))
        val personBefore = LinkState.person(store)

        val result = engine.evolution.importCard(original, Evolution.ImportMode.FRESH_START)
        assertTrue(result.newPerson)
        assertNull(result.changeId)
        assertNotEquals(personBefore, LinkState.person(store))
        assertFalse(LinkState.allowed(store, gen))
        assertTrue(engine.character().profileEntries.single().links.isEmpty())
    }
}
