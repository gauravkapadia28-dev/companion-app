package com.companionapp.core

import kotlinx.coroutines.test.runTest
import java.time.LocalDate
import java.time.LocalTime
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/** Round 3, D6 (initiative source ranking) and D7 (evolving interests feed discovery and replies). */
class InitiativeAndEvolutionTest {
    private val zone = FixedClock(0)
    private val day = LocalDate.of(2026, 12, 14)
    private fun at(h: Int, m: Int = 0) = zone.at(day, LocalTime.of(h, m))

    private fun engine(client: OpenRouterClient, settings: UserSettings = UserSettings(pacing = false, slipOneIn = 0.0, outreach = false, web = false)):
        Pair<CompanionEngine, FixedClock> {
        val store = InMemoryStore()
        val clock = FixedClock(at(9, 30))
        val b = repoBehaviour()
        val e = CompanionEngine(store, Router(client, store, { b }, { settings }, clock), { b }, { settings }, clock, Random(7))
        e.saveCharacter(CharacterCard(name = "Mira", userName = "Alex", city = "Pune", stage = "middle",
            interests = "sourdough baking, trail running"))
        return e to clock
    }

    @Test fun initiativeSourceRankingPrefersRealLinksFindsLoopsAndCastOnTies() = runTest {
        val (e, _) = engine(FakeClient { _, _ -> "{}" })
        e.life.records.saveCast(CastMember("c1", "Rohan", "brother"))
        val generic = OutreachIdea("affection", "a quiet evening", "just because", 5, 0.5, "10:00", "20:00")
        val link = generic.copy(kind = "its_news", topic = "a good read https://bread.example/starter", why = "found online")
        val cast = generic.copy(kind = "share", topic = "Rohan's engineering project", why = "Rohan told me")
        val loop = generic.copy(kind = "followup", topic = "how the interview went", why = "the interview was today")
        val chosen = e.outreach.choose(listOf(generic, cast, loop, link), at(9, 30), day, 4)
        assertEquals(listOf(link.topic, loop.topic, cast.topic, generic.topic), chosen.map { it.idea.topic },
            "ties resolve to the real link/find, then the due loop, then the cast member, never the bare idea")

        // A real saved find also counts as a preferred source.
        e.scout.saveFind(Find("f1", "https://bread.example/starter", "Cold starters", gist = "Bakers cool their starter.",
            topic = "sourdough starters", foundAt = at(8)))
        val findIdea = generic.copy(kind = "its_news", topic = "cold sourdough starters", why = "a new trick from my reading")
        val chosen2 = e.outreach.choose(listOf(generic, findIdea), at(9, 30), day, 2)
        assertEquals(findIdea.topic, chosen2.first().idea.topic, "a saved find outranks a bare idea")
    }

    @Test fun evolvedInterestsImmediatelyFeedScoutQueriesAndReplyShortlisting() = runTest {
        val fullCalls = mutableListOf<String>()
        val read = """{"wants":"chat","mood":"fine","tone":"light","situation":"banter","matters":1,"topics":[],"query":"","needs_reply":true,"sincere_ai_question":false,"crisis":false,"note":""}"""
        val client = FakeClient { _, msgs ->
            val sys = msgs.first().content
            fullCalls += msgs.joinToString("\n") { it.content }
            when {
                sys.contains("looks up on the web today") -> """{"queries":[]}"""
                sys.contains("You read the newest") -> read
                    .replace("\"topics\":[]", "\"topics\":[\"pottery\"]")
                    .replace("\"query\":\"\"", "\"query\":\"pottery\"")
                sys.contains("You are writing as") -> """{"move":"reply","bubbles":["pottery is lovely"]}"""
                else -> """{"effects":[]}"""
            }
        }
        val settings = UserSettings(pacing = false, slipOneIn = 0.0, outreach = false, web = true, evolution = false)
        val (e, clock) = engine(client, settings)
        e.web = { FakeWeb() }
        val before = e.character()
        val draft = assertNotNull(e.evolution.draftFromEdits(mapOf("interests" to "pottery, night photography"),
            "Changed interest", cardAfter = before.copy(interests = "pottery, night photography")))
        assertNotNull(e.evolution.applyDraft(draft.id))
        assertEquals("pottery, night photography", e.character().interests)

        fullCalls.clear()
        e.scout.run()
        val queryCall = fullCalls.first { "INTERESTS: pottery, night photography" in it }
        assertTrue(queryCall.contains("pottery, night photography"), "scout query derivation sees the new interests at once")
        assertFalse(queryCall.contains("sourdough baking"), "and never the stale ones")

        fullCalls.clear()
        clock.time = maxOf(clock.time, e.receiveUserMessage("any pottery tips?"))
        e.runDueExchange()
        val composeCall = fullCalls.last { "You are writing as Mira" in it }
        assertTrue(composeCall.contains("Interests: pottery, night photography"), "reply shortlisting uses the new interests")
        assertFalse(composeCall.contains("sourdough baking"), "the old interest is gone from the shortlist too")
        assertTrue(composeCall.contains("pottery"), "the topic-relevant fact is present")
    }
}
