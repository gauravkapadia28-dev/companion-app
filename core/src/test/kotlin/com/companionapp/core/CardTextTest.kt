package com.companionapp.core

import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Step 7: Home, Family, Friends and the people in its life join the card text, kept to about 150 tokens. */
class CardTextTest {
    private fun engine(): CompanionEngine {
        val store = InMemoryStore()
        val clock = FixedClock(0)
        val b = repoBehaviour()
        val settings = UserSettings()
        return CompanionEngine(store, Router(FakeClient { _, _ -> "ok" }, store, { b }, { settings }, clock),
            { b }, { settings }, clock, Random(7))
    }

    private fun added(text: String) = text.lines().filter {
        it.startsWith("Home: ") || it.startsWith("Family: ") || it.startsWith("Friends: ") || it.startsWith("Their people: ")
    }

    @Test fun homeFamilyFriendsAndTheCastSitAfterWorkAndBeforePersonality() {
        val e = engine()
        e.life.records.saveCast(CastMember("c1", "Maya", "sister"))
        e.life.records.saveCast(CastMember("c2", "Arjun", "oldest friend"))
        val text = e.cardTextFor(CharacterCard(name = "Asha", work = "Designer", home = "A flat in Baner",
            family = "Parents in Nashik", friends = "Arjun from school", personality = "Warm"))
        assertTrue(
            "Work: Designer\nHome: A flat in Baner\nFamily: Parents in Nashik\nFriends: Arjun from school\n" +
                "Their people: Maya, sister; Arjun, oldest friend\nPersonality: Warm" in text,
            text,
        )
    }

    @Test fun aCastMemberWithNoRelationIsJustANameAndNoCastLeavesNoLine() {
        val e = engine()
        assertFalse("Their people" in e.cardTextFor(CharacterCard(name = "Asha", home = "A flat")))
        e.life.records.saveCast(CastMember("c1", "Maya", ""))
        e.life.records.saveCast(CastMember("c2", "Arjun", "oldest friend"))
        assertTrue("Their people: Maya; Arjun, oldest friend" in e.cardTextFor(CharacterCard(name = "Asha")))
    }

    @Test fun theAddedPartIsCappedAndTheCastLineGivesWayFirst() {
        val e = engine()
        repeat(40) { i -> e.life.records.saveCast(CastMember("c$i", "Person$i", "friend of the family")) }
        val card = CharacterCard(name = "Asha", home = "A rented flat in Baner with one flatmate",
            family = "Parents in Nashik, a younger sister", friends = "Arjun from school, a climbing group")
        val lines = added(e.cardTextFor(card))
        assertTrue(lines.joinToString("\n").length <= 150 * 4, "the added part is over the cap: ${lines.joinToString("\n").length} chars")
        assertTrue(lines.any { it.startsWith("Home: ") } && lines.any { it.startsWith("Family: ") } && lines.any { it.startsWith("Friends: ") },
            "the three fields stay whole while the cast line is trimmed: $lines")
        val people = lines.single { it.startsWith("Their people: ") }
        assertTrue("Person0" in people, "the first people stay: $people")
        assertTrue("Person39" !in people, "the last people on the cast line are the ones dropped")
    }

    @Test fun fieldsTooLongForTheCapAreShortenedLongestFirstAndStayLabelled() {
        val e = engine()
        repeat(30) { i -> e.life.records.saveCast(CastMember("c$i", "Person$i", "friend")) }
        val long = (1..400).joinToString(" ") { "word$it" }
        val card = CharacterCard(name = "Asha", home = long, family = "Parents in Nashik", friends = "Arjun from school")
        val lines = added(e.cardTextFor(card))
        assertTrue(lines.none { it.startsWith("Their people: ") }, "the cast line goes before a field is shortened")
        assertTrue(lines.joinToString("\n").length <= 150 * 4, "still over the cap: ${lines.joinToString("\n").length} chars")
        assertTrue(lines.any { it.startsWith("Family: Parents in Nashik") }, "the short fields survive whole: $lines")
        assertTrue(lines.any { it.startsWith("Friends: Arjun from school") }, "the short fields survive whole: $lines")
        val home = lines.single { it.startsWith("Home: ") }
        assertTrue(home.endsWith("…"), "the long field is cut at a word boundary: $home")
    }
}
