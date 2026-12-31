package com.companionapp.core

import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Two Leelas: Mina's cousin (c1) and a colleague at the bookshop (c2). */
class PeopleTest {
    private val clock = FixedClock(1_800_000_000_000L)
    private var next = 100
    private val ids = PeopleIds({ "$it${next++}" }, { "pe${next++}" })

    private class FailingEntries(val backing: InMemoryStore = InMemoryStore()) : Store by backing {
        var fail = false
        override fun put(key: String, value: String?) {
            if (fail && key == CompanionEngine.KEY_CHARACTER) error("Card write failed")
            backing.put(key, value)
        }
    }

    private fun engine(store: Store = InMemoryStore()): CompanionEngine {
        val b = repoBehaviour()
        val s = UserSettings(slipOneIn = 0.0, pacing = false, outreach = false, web = false)
        return CompanionEngine(store, Router(FakeClient { _, _ -> error("no calls") }, store, { b }, { s }, clock), { b }, { s }, clock, Random(5))
    }

    private fun person(target: String) = ProfileLink(LinkKind.PERSON, target)

    private fun twoLeelas(): PeopleBook {
        var card = ProfileDetails.addField(CharacterCard(name = "Mina"), "pf1", "Keepsakes")
        card = ProfileDetails.add(card, "pe1", "Train tickets in a blue tin.", fieldId = "pf1")
        return PeopleBook(ProfileDetails.link(card, "pe1", person("c1")),
            cast = listOf(CastMember("c1", "Leela", "cousin"), CastMember("c2", "Leela", "colleague")))
    }

    private fun joined(book: PeopleBook, x: String, y: String, name: String = "Leela") =
        assertIs<JoinResult.Joined>(People.join(book, x, y, name, ids))

    /** The joined person with the window seat, a stocktake for the colleague and an outing nobody is sure about. */
    private fun whileJoined(j: JoinResult.Joined): PeopleBook {
        var b = j.book
        var card = ProfileDetails.add(b.card, "pe2", "Saturday stocktake.")
        card = ProfileDetails.link(card, "pe2", person("c2"))
        card = ProfileDetails.link(ProfileDetails.add(card, "pe3", "Prefers the window seat.", fieldId = "pf1"), "pe3", person(j.id))
        b = People.link(b.copy(card = card), PersonLink("pl1", LinkKind.EVENT, "se1", j.id, "Leela"))
        return People.edit(b, j.id) { it.copy(traits = "always early") }
    }

    private fun entry(b: PeopleBook, id: String) = assertNotNull(ProfileDetails.entry(b.card, id))

    @Test fun joinAndSeparateGiveEachFactBackInEitherOrder() {
        for ((x, y) in listOf("c1" to "c2", "c2" to "c1")) {
            val book = twoLeelas()
            val j = joined(book, x, y)
            val one = People.everyone(j.book).single()
            assertEquals(setOf("cousin", "colleague"), one.relation.split(", ").toSet())
            assertEquals(setOf("c1", "c2", j.id), one.allIds.toSet())

            val b = whileJoined(j)
            val plan = People.separation(b, j.id)
            assertEquals(setOf("Prefers the window seat.", "Leela", "always early"), plan.loose.map { it.text }.toSet())
            val apart = People.separate(b, j.id, ids)

            assertEquals(book.cast, apart.cast)
            assertEquals(listOf(person("c1")), entry(apart, "pe1").links)
            assertEquals("pf1", entry(apart, "pe1").fieldId)
            assertEquals(listOf(person("c2")), entry(apart, "pe2").links)
            assertFalse(entry(apart, "pe2").attributionPending)
            val seat = entry(apart, "pe3")
            assertTrue(seat.attributionPending && seat.fieldId.isEmpty())
            assertEquals(1, apart.card.profileEntries.count { it.text == "always early" && it.attributionPending })
            assertEquals(2, People.candidates(apart, j.id).size)
            assertFalse(ProfileReplies.facts(apart.card).any { "window" in it.text || "early" in it.text })
            // The outing keeps its wording and no longer says which Leela.
            assertEquals(listOf("Leela"), People.namesOn(apart, LinkKind.EVENT, "se1", emptyList()))
            assertEquals(listOf(ApartPair("c1", "c2")), apart.apart)

            val settled = People.assign(apart, "pe3", "c2")
            assertEquals(listOf(person("c2")), entry(settled, "pe3").links)
            assertFalse(entry(settled, "pe3").attributionPending)
        }
    }

    @Test fun chosenFactsGoToThePersonNamed() {
        val j = joined(twoLeelas(), "c1", "c2")
        val b = whileJoined(j)
        val assign = People.separation(b, j.id).loose.associate { it.key to "c2" }
        val apart = People.separate(b, j.id, ids, assign)
        assertFalse(apart.card.profileEntries.any { it.attributionPending })
        assertEquals("pf1", entry(apart, "pe3").fieldId)
        assertEquals("always early", apart.cast.first { it.id == "c2" }.traits)
        assertEquals("c2", apart.links.single().personId)
    }

    @Test fun keepSeparateOutlastsARenameAndAJoinThroughSomeoneElse() {
        var b = People.keepSeparate(twoLeelas(), "c2", "c1")
        assertTrue(People.sameNamePairs(b).isEmpty())
        b = People.rename(b, "c1", "Lee")
        assertEquals(listOf("c1", "c2"), People.matching(People.everyone(b), "leela").map { it.id })
        b = People.add(b, CastMember("c3", "Leela", "neighbour"))
        val viaThird = joined(b, "c1", "c3", "Lee")
        val refused = assertIs<JoinResult.KeptApart>(People.join(viaThird.book, viaThird.id, "c2", "Lee", ids))
        assertEquals(listOf(ApartPair("c1", "c2")), refused.pairs)
        val anyway = assertIs<JoinResult.Joined>(People.join(viaThird.book, "c2", viaThird.id, "Lee", ids, evenIfKeptApart = true))
        assertEquals(1, People.everyone(anyway.book).size)
        // Taking the colleague out again restores the earlier pair, not three strangers.
        val back = People.separate(anyway.book, anyway.id, ids, leaving = setOf("c2"))
        assertEquals(setOf("c1", "c3", viaThird.id), assertNotNull(People.find(People.everyone(back), "c1")).allIds.toSet())
        assertEquals(2, back.apart.size)
    }

    @Test fun renamesBetweenJoinAndSeparateStayWhereTheyWereMade() {
        val j = joined(twoLeelas(), "c1", "c2")
        var b = People.rename(j.book, "c1", "Lee")
        assertEquals("Lee", People.everyone(b).single().name)
        b = People.rename(b, j.id, "Lila")
        val apart = People.separate(b, j.id, ids)
        assertEquals(listOf("Lee", "Leela"), apart.cast.map { it.name })
        assertEquals(1, apart.card.profileEntries.count { it.text == "Goes by Lila" && it.attributionPending })
    }

    @Test fun aNewPersonWithAnOldNameInheritsNothing() {
        val e = engine()
        e.saveCharacter(twoLeelas().card)
        val r = e.life.records
        r.saveCast(CastMember("c1", "Leela", "cousin"))
        r.saveStory(Storyline("s5", "Moving house", who = "Leela", nextStepOn = "2027-01-20"))
        assertEquals("c1", People.inStory(r.people(), r.storylines().single())?.id)
        assertIs<Evolution.PeopleSave.Saved>(e.evolution.editPeople("Remove") { People.remove(it, "c1") })
        assertTrue(ProfileDetails.linkedTo(e.character(), LinkKind.PERSON, "c1").isEmpty())
        assertEquals("Train tickets in a blue tin.", e.character().profileEntries.single().text)

        r.saveCast(CastMember("c9", "Leela", "new neighbour"))
        assertNull(People.inStory(r.people(), r.storylines().single()))
        assertTrue(People.facts(e.evolution.peopleBook(), "c9").none { "entry" in it.key || "story" in it.key })
    }

    @Test fun rolesKeepTheirPastAndFollowAPlainEdit() {
        var b = People.addRole(twoLeelas(), "c1", PersonRole("r1", "friend", from = "college"))
        assertEquals("cousin, friend", b.cast[0].relation)
        b = People.changeRole(b, "c1", "r1") { it.copy(ended = true, until = "last year") }
        assertEquals("cousin", b.cast[0].relation)
        assertEquals("cousin; used to be friend (from college until last year)", People.forReplies(b.cast)[0].relation)
        val edited = b.cast[0].copy(relation = "cousin and flatmate")
        assertEquals(listOf("friend", "cousin and flatmate"), People.roles(edited).map { it.label })
    }

    @Test fun profileLinksFollowTheJoinAndWaitForAttributionAfterSplit() {
        for ((first, second) in listOf("c1" to "c2", "c2" to "c1")) {
            val e = engine()
            val start = twoLeelas()
            e.saveCharacter(ProfileDetails.link(ProfileDetails.add(start.card, "pe2", "Ticket"), "pe2", person("c2")))
            start.cast.forEach(e.life.records::saveCast)
            fun choices() = People.profileChoices(e.life.records.profileBook())
            fun matches(id: String) = ProfileSearch.search(e.character(), choices(), "", person = id)
                .filter { it.ref.kind == ProfileSearch.Kind.SAVED_ENTRY }.map { it.ref.key }.sorted()
            assertEquals(listOf("pe1"), matches("c1"))
            assertEquals(listOf("pe2"), matches("c2"))
            val joined = joined(e.evolution.peopleBook(), first, second)
            e.evolution.editPeople("Join") { joined.book }
            assertEquals(listOf(joined.id), choices().map { it.id })
            assertEquals(listOf("pe1", "pe2"), matches(joined.id))
            assertTrue(matches("c1").isEmpty() && matches("c2").isEmpty())
            val target = person(choices().single().id)
            e.evolution.editPeople("Seat") { b ->
                b.copy(card = ProfileDetails.link(ProfileDetails.add(b.card, "pe3", "Window seat"), "pe3", target))
            }
            assertEquals(listOf("pe1", "pe2", "pe3"), matches(joined.id))
            e.evolution.editPeople("Split") { People.separate(it, joined.id, e.evolution.peopleIds()) }
            assertEquals(listOf("pe1"), matches("c1"))
            assertEquals(listOf("pe2"), matches("c2"))
            assertTrue(matches(joined.id).isEmpty())
            assertFalse(ProfileDetails.available(e.character(), choices(), target))
            val split = e.evolution.peopleBook()
            val pending = entry(split, "pe3")
            assertTrue(pending.attributionPending)
            assertEquals(setOf("c1", "c2"), People.pendingChoices(split, pending).map { it.id }.toSet())
            val resolved = People.assign(split, "pe3", "c2")
            assertEquals(listOf(person("c2")), entry(resolved, "pe3").links)
            assertFalse(entry(resolved, "pe3").attributionPending)
        }
    }

    @Test fun anInterruptedSplitLeavesTheJoinWholeAndRetryWorks() {
        val store = FailingEntries()
        val e = engine(store)
        val start = twoLeelas()
        e.saveCharacter(start.card)
        start.cast.forEach(e.life.records::saveCast)
        var id = ""
        e.evolution.editPeople("Join") { b -> People.join(b, "c1", "c2", "Leela", e.evolution.peopleIds()).let { it as JoinResult.Joined; id = it.id; it.book } }
        e.evolution.editPeople("Seat") { b ->
            b.copy(card = ProfileDetails.link(ProfileDetails.add(b.card, "pe3", "Prefers the window seat."), "pe3", person(id)))
        }
        val before = e.evolution.peopleBook()
        store.fail = true
        assertFailsWith<IllegalStateException> { e.evolution.editPeople("Split") { People.separate(it, id, e.evolution.peopleIds()) } }
        assertEquals(before, e.evolution.peopleBook())
        store.fail = false
        assertIs<Evolution.PeopleSave.Saved>(e.evolution.editPeople("Split") { People.separate(it, id, e.evolution.peopleIds()) })
        assertEquals(2, e.life.records.people().size)
        assertEquals(1, e.character().profileEntries.count { it.attributionPending })
    }

    @Test fun undoingAJoinSeparatesAndKeepsLaterChoices() {
        val e = engine()
        val start = twoLeelas()
        e.saveCharacter(start.card)
        start.cast.forEach(e.life.records::saveCast)
        var id = ""
        val saved = assertIs<Evolution.PeopleSave.Saved>(e.evolution.editPeople("Join") { b ->
            (People.join(b, "c1", "c2", "Leela", e.evolution.peopleIds()) as JoinResult.Joined).also { id = it.id }.book
        })
        e.evolution.editPeople("Later") { b ->
            People.link(People.link(b, PersonLink("pl1", LinkKind.EVENT, "se1", "c2", "Leela")),
                PersonLink("pl2", LinkKind.EVENT, "se2", id, "Leela"))
        }
        assertEquals(1, e.evolution.separationForUndo(saved.changeId)?.loose?.size)
        assertTrue(e.evolution.undoWithResult(saved.changeId).undone)
        val now = e.evolution.peopleBook()
        assertEquals(2, People.everyone(now).size)
        assertEquals("c2", now.links.first { it.id == "pl1" }.personId)
        assertNull(People.find(People.everyone(now), now.links.first { it.id == "pl2" }.personId))
    }

    @Test fun correctingAGuestUndoesAloneAndGivesWayToALaterChoice() {
        val e = engine()
        listOf(CastMember("c1", "Leela"), CastMember("c2", "Asha")).forEach(e.life.records::saveCast)
        e.evolution.saveShapingEvent(ShapingEvent("se1", title = "Film club", people = listOf("Leela", "Dev")))
        e.evolution.editPeople("Link") { People.link(it, PersonLink("pl1", LinkKind.EVENT, "se1", "c1", "Leela")) }
        fun there() = People.namesOn(e.evolution.peopleBook(), LinkKind.EVENT, "se1", e.shaping.get("se1")!!.people)
        assertEquals(listOf("Dev", "Leela"), there())
        val off = e.evolution.editPeople("Wasn't there") { People.relink(it, "pl1", "") } as Evolution.PeopleSave.Saved
        assertEquals(listOf("Dev"), there())
        e.evolution.saveShapingEvent(e.shaping.get("se1")!!.copy(whenText = "June 2020"))
        e.evolution.editPeople("Asha") { People.relink(it, "pl1", "c2") }
        assertEquals(setOf(LifeRecords.K_PERSON_LINK), e.evolution.undoWithResult(off.changeId).skippedFields)
        assertEquals(listOf("Dev", "Asha"), there())
        assertEquals("June 2020", e.shaping.get("se1")!!.whenText)
    }

    @Test fun aStaleBookIsRefused() {
        val e = engine()
        e.life.records.saveCast(CastMember("c1", "Leela"))
        val old = e.evolution.peopleBook()
        e.evolution.editPeople("Rename") { People.rename(it, "c1", "Lee") }
        assertEquals(Evolution.PeopleSave.Stale, e.evolution.savePeople(old, People.rename(old, "c1", "Lila")))
        assertEquals("Lee", e.life.records.cast().single().name)
        assertEquals(listOf("Leela"), e.life.records.cast().single().formerNames)
    }

    @Test fun suggestedNamesakesAreKeptUnlessTheyAreTheSamePersonAgain() {
        val leela = CastMember("c1", "Leela", "flatmate")
        assertTrue(People.soundsLike(leela, "leela", "Mina's flatmate"))
        assertTrue(People.soundsLike(leela, "Leela", ""))
        assertFalse(People.soundsLike(leela, "Leela", "colleague"))
    }

    @Test fun resettingTheirLifeDoesntReuseAPersonsId() {
        val e = engine()
        val first = e.life.records.newId("c")
        DataWiper.wipe(e.store, DataWiper.LIFE)
        assertFalse(first == e.life.records.newId("c"))
    }

    @Test fun separatingStillWorksWhenJoinedRecordsHaveGone() {
        val three = twoLeelas().let { it.copy(cast = it.cast + CastMember("c3", "Lee", "neighbour")) }
        val pair = joined(three, "c1", "c2", "Lila")
        val all = joined(People.edit(pair.book, pair.id) { it.copy(traits = "early") }, pair.id, "c3", "Lila")
        // Undoing how they were first added takes the records but not the join.
        val left = all.book.copy(cast = all.book.cast.filter { it.id == "c3" })
        val apart = People.separate(left, all.id, ids)
        assertEquals(listOf("Lee"), People.everyone(apart).map { it.name })
        // The two who stay together were never joined on their own.
        val first = joined(three, "c1", "c3", "Lila")
        val both = joined(first.book, first.id, "c2", "Lila")
        val c3Only = both.book.copy(cast = both.book.cast.filter { it.id == "c3" })
        assertEquals(1, People.everyone(People.separate(c3Only, both.id, ids, leaving = setOf("c3"))).size)
        val one = all.book.copy(cast = all.book.cast.filter { it.id != "c2" })
        assertEquals(2, People.everyone(People.separate(one, all.id, ids)).size)
    }

    @Test fun typoRenameOfJoinedPersonUpdatesLinkedStoryWho() {
        val base = twoLeelas()
        val pair = joined(base, "c1", "c2", "Lila")
        val withStory = pair.book.copy(
            stories = listOf(Storyline(id = "s1", title = "Bookshop trip", who = "Lila", whoId = pair.id, nextStepOn = "2027-01-01")),
        )
        val renamed = People.rename(withStory, pair.id, "Leela", correctingTypo = true)
        assertEquals("Leela", renamed.stories.single().who)
        assertNotNull(People.inStory(People.everyone(renamed), renamed.stories.single()))
    }
}
