package com.companionapp.core

import kotlinx.coroutines.test.runTest
import java.time.LocalDate
import java.time.LocalTime
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/** Round 1 step 21: Suggest people and Suggest a storyline, both built on the one suggest context. */
class LifeAssistTest {
    private val zc = FixedClock(0)
    private val day = LocalDate.of(2026, 12, 14)
    private fun at(h: Int, m: Int = 0): Long = zc.at(day, LocalTime.of(h, m))

    private fun engine(reply: (String, String) -> String): Pair<CompanionEngine, FixedClock> {
        val store = InMemoryStore()
        val clock = FixedClock(at(10))
        val b = repoBehaviour()
        val settings = UserSettings(slipOneIn = 0.0, pacing = false, outreach = false, web = false)
        val client = FakeClient { _, msgs -> reply(msgs.first().content, msgs.last().content) }
        val e = CompanionEngine(store, Router(client, store, { b }, { settings }, clock), { b }, { settings }, clock, Random(5))
        e.saveCharacter(CharacterCard(name = "Riya", userName = "G", city = "Pune", stage = "middle",
            family = "Mum and dad in Nagpur; younger brother Arjun in college",
            friends = "Meera, best friend since design school"))
        return e to clock
    }

    @Test fun peopleSuggestedLeaveOutAnyoneAlreadyOnTheList() = runTest {
        var prompt = ""
        val (e, _) = engine { sys, user ->
            if (sys.contains("You suggest people")) {
                prompt = user
                """{"people":[{"name":"Maya","relation":"sister","traits":"loud and loyal","notes":""},
                    {"name":"arjun","relation":"brother","traits":"quiet"},{"name":"Kabir","relation":"from work","traits":"dry"}]}"""
            } else "{}"
        }
        e.life.records.saveCast(CastMember(id = "c1", name = "Arjun", relation = "brother"))
        val got = e.suggestPeople()
        assertEquals(listOf("Maya", "Kabir"), got.map { it.name }, "people already on the list, or repeated, are left out")
        assertEquals("sister", got.first().relation)
        assertEquals("loud and loyal", got.first().traits)
        assertTrue(got.all { it.id.isBlank() }, "the screen gives each a new id when it keeps one")
        assertTrue("THE CARD" in prompt && "Empty fields" in prompt, "the helper sees the one suggest context: $prompt")
        assertTrue("PEOPLE ALREADY ON THEIR LIST: Arjun (brother)" in prompt)
    }

    @Test fun storylinesSuggestedGetADateAKnownKindAndHowItStarts() = runTest {
        val (e, _) = engine { sys, _ ->
            if (sys.contains("You suggest threads")) {
                """{"storylines":[{"title":"Settling into the new flat","who":"self","kind":"home","starts":"the first small win"},
                    {"title":"Settling into the new flat","who":"self","kind":"home","starts":"repeat"},
                    {"title":"Meera's wedding","who":"Meera","kind":"nonsense","starts":""}]}"""
            } else "{}"
        }
        val got = e.suggestStorylines()
        assertEquals(listOf("Settling into the new flat", "Meera's wedding"), got.map { it.title }, "a repeated title is left out")
        val first = got.first()
        assertEquals("home", first.kind)
        assertEquals(day.plusDays(3).toString(), first.nextStepOn)
        assertEquals(listOf(StoryStep(day.toString(), 0, "the first small win")), first.steps)
        assertEquals("other", got[1].kind, "an unknown kind falls back to other")
        assertTrue(got[1].steps.isEmpty())
        assertNotNull(got.first().id.takeIf { it.isBlank() }, "the screen gives each a new id when it keeps one")
    }
}
