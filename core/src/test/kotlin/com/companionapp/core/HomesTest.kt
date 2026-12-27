package com.companionapp.core

import java.time.LocalDate
import java.time.LocalTime
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Homes, stays and moves: one account of where they are on any date. */
class HomesTest {
    private fun jan(day: Int) = LocalDate.of(2027, 1, day)
    private val clock = FixedClock(0).also { it.time = it.at(jan(10), LocalTime.of(9, 0)) }
    private fun now(day: Int) { clock.time = clock.at(jan(day), LocalTime.of(9, 0)) }

    private fun engine(card: CharacterCard = CharacterCard(name = "Mina", userName = "Alex", city = "Delhi")): CompanionEngine {
        val store = InMemoryStore()
        val b = repoBehaviour()
        val s = UserSettings(slipOneIn = 0.0)
        val e = CompanionEngine(store, Router(FakeClient { _, _ -> "{}" }, store, { b }, { s }, clock), { b }, { s }, clock)
        e.saveCharacter(card)
        return e
    }
    private fun CompanionEngine.homes(change: (CharacterCard) -> HomesResult): ChangeSet {
        val before = character()
        val r = change(before)
        assertNotNull(r.after, r.problem)
        return assertNotNull(evolution.saveHomes(before, r))
    }
    private val flat: (Home) -> Home = { it.copy(label = "the flat above the market", people = listOf(HomePerson("c1", "Leela")),
        details = listOf(HomeDetail("", "A tiny balcony."), HomeDetail("", "Two pots of basil."), HomeDetail("", "A blue tin of train tickets."))) }

    @Test fun delhiPuneThenMumbai() {
        val e = engine()
        e.life.records.saveCast(CastMember("c1", "Lee", "cousin"))
        e.homes { Homes.correct(it, "home_1", jan(10), flat) }
        assertNotNull(e.evolution.saveStay(LocationPeriod("", "Pune", "2027-01-12", "2027-01-14", "visiting Asha")))
        val delhi = e.character().homes.single()
        assertEquals(listOf("home_1_d1", "home_1_d2", "home_1_d3"), delhi.details.map { it.id })
        val moved = e.homes { Homes.move(e.store, it, "home_1", jan(16), Home("", city = "Mumbai"), jan(10), came = setOf("home_1_d2"), stayed = setOf("home_1_d1")) }

        fun places() = listOf(11, 13, 15, 16).map { e.life.placeOn(jan(it)) }
        assertEquals(listOf("Delhi", "Pune", "Delhi", "Mumbai"), places())
        assertEquals("Delhi", e.character().city)
        assertEquals(listOf("Home · the flat above the market", "Staying in Pune until 14 January 2027"), Homes.linesOn(e.character(), e.life.awayOn(jan(13)), jan(13)))

        now(16)
        assertEquals("Mumbai", e.character().city, "the city follows the home on the day")
        assertEquals(listOf("Delhi", "Pune", "Delhi", "Mumbai"), places())
        val (old, new) = e.character().homes
        assertEquals("c1", old.people.single().personId, "the former household stays")
        assertTrue(new.people.isEmpty())
        assertEquals(listOf("Two pots of basil."), new.details.map { it.text })
        val said = e.life.context(clock.time)
        assertTrue("You shared it with Lee. Where they live now isn't known." in said, said)
        assertTrue("came with you isn't known: A blue tin" in said, said)

        e.homes { Homes.settle(it, "home_1", "home_1_d3", "home_2") }
        assertFalse("isn't known: A blue tin" in e.life.context(clock.time))
        val settled = e.evolution.history().first { it.title == "Homes" }
        assertTrue(e.evolution.undo(settled.id))
        assertTrue(e.evolution.undo(moved.id))
        assertEquals(listOf("Delhi", "Pune", "Delhi", "Delhi"), places())
        assertEquals("Delhi", e.character().city)
        e.homes { Homes.add(e.store, it, Home("", city = "Agra", whenText = "in the holidays"), jan(16)) }
        assertEquals("home_3", e.character().homes.last().id, "an undone home's ID isn't used again")
    }

    @Test fun undoingAMoveFromAPlainCityPutsTheCityBackEvenAfterTheDay() {
        val e = engine()
        val moved = e.homes { Homes.move(e.store, it, "home_1", jan(16), Home("", city = "Mumbai"), jan(10)) }
        now(17)
        e.saveCharacter(e.character().copy(biography = "Something new."))
        assertTrue(e.evolution.undo(moved.id))
        assertEquals("Delhi" to "Something new.", e.character().let { it.city to it.biography })
        assertEquals("Delhi", e.life.placeOn(jan(17)))
    }

    @Test fun mumbaiAllAlongIsTheSameHomeAndLeavesTheVisit() {
        val e = engine()
        e.homes { Homes.correct(it, "home_1", jan(10), flat) }
        e.evolution.saveStay(LocationPeriod("", "Pune", "2027-01-12", "2027-01-14"))
        // Typing another city in the profile corrects the home too.
        val edit = assertNotNull(e.evolution.saveStudioEdit(e.character().copy(city = "Mumbai")))
        val home = e.character().homes.single()
        assertEquals("Mumbai" to 3, home.city to home.details.size)
        assertEquals(listOf("Mumbai", "Pune", "Mumbai"), listOf(11, 13, 15).map { e.life.placeOn(jan(it)) })
        assertTrue(e.evolution.undo(edit))
        assertEquals("Delhi", e.life.placeOn(jan(11)))
    }

    @Test fun reversedDatesAreRefusedAndChangeNothing() {
        val e = engine()
        val stay = LocationPeriod("p1", "Pune", "2027-01-14", "2027-01-12")
        assertEquals(Homes.REVERSED, Homes.stayProblem(stay))
        assertNull(e.evolution.saveStay(stay))
        assertTrue(e.life.records.places().isEmpty())
        assertEquals(Homes.REVERSED, Homes.correct(e.character(), "home_1", jan(10)) { it.copy(start = "2027-01-09", end = "2027-01-02") }.problem)
        assertEquals("2027-01-14" to "2027-01-12", stay.start to stay.end)
    }

    @Test fun shorteningAVisitBringsThemHomeADayEarlier() {
        val e = engine()
        e.evolution.saveStay(LocationPeriod("p1", "Pune", "2027-01-08", "2027-01-14"))
        now(15)
        assertEquals("Pune", e.life.ensureDay(jan(14)).place)
        val cs = assertNotNull(e.evolution.saveStay(e.life.records.places().single().copy(end = "2027-01-13")))
        assertEquals("" to "Delhi", e.life.ensureDay(jan(14)).place to e.life.placeOn(jan(14)))
        assertTrue(e.evolution.undo(cs.id))
        assertEquals("Pune", e.life.ensureDay(jan(14)).place)
    }

    @Test fun twoHomesLeaveTodayOpen() {
        val e = engine()
        e.homes { Homes.add(e.store, it, Home("", "her room at her parents'", "Pune", whenText = "in the holidays"), jan(10)) }
        assertEquals("", e.life.placeOn(jan(10)))
        assertTrue("isn't settled" in e.life.context(clock.time))
        assertEquals("Delhi", e.character().city)
    }

    @Test fun anOnlineClassCarriesOnDuringAStayAndTheShiftIsMissed() {
        val e = engine()
        fun b(id: Int, what: String, start: String, end: String) = RoutineBlock(days = "Wed", start = start, end = end, what = what, kind = "work", id = "blk_$id", jitterMinutes = 0)
        e.life.applySchedule(Routine(listOf(b(1, "Bookshop", "14:00", "18:00"), b(2, "Accounting online", "10:00", "12:00"))), WeekLinks())
        val stay = LocationPeriod("", "Pune", "2027-01-12", "2027-01-14")
        val before = e.life.timetable()
        assertEquals(listOf("Bookshop", "Accounting online"), Homes.missed(stay, before).map { it.block.what })
        val kept = TimetableEdit.changeOne(before, OccurrenceChange("blk_2", "2027-01-13", anywhere = true)).after!!
        val cs = assertNotNull(e.evolution.saveStay(stay, before, kept))
        assertEquals(listOf("Accounting online"), e.life.ensureDay(jan(13)).blocks.map { it.what }.filter { it in setOf("Bookshop", "Accounting online") })
        assertEquals("Bookshop", e.life.liveState(clock.at(jan(20), LocalTime.of(15, 0))).activity)
        assertTrue(e.evolution.undo(cs.id))
        assertTrue(e.life.records.places().isEmpty() && e.life.records.occurrences().isEmpty())
    }

    @Test fun anOlderCardLoadsWithItsCityAsHome() {
        val card = lenientJson.decodeFromString(CharacterCard.serializer(), """{"name":"Mina","city":"Delhi"}""")
        assertEquals("Delhi", Homes.on(card, jan(1)).single().city)
        assertTrue(card.homes.isEmpty())
    }
}
