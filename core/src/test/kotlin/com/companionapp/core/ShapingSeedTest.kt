package com.companionapp.core

import kotlinx.coroutines.test.runTest
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ShapingSeedTest {
    private val biography = "Asha moved to Pune at 14 and later watched her band break up."

    private fun engine(client: OpenRouterClient, story: String = biography): CompanionEngine {
        val store = InMemoryStore()
        val clock = FixedClock(0)
        val b = repoBehaviour()
        val settings = UserSettings()
        val router = Router(client, store, { b }, { settings }, clock)
        return CompanionEngine(store, router, { b }, { settings }, clock, Random(7)).also {
            it.saveCharacter(CharacterCard(name = "Asha", userName = "G", biography = story,
                family = "Her sister Mira", friends = "Her bandmate Dev", home = "A flat above a bakery"))
        }
    }

    @Test fun blankBiographyDoesNotCallTheModel() = runTest {
        val client = FakeClient { _, _ -> """{"events":[]}""" }
        val e = engine(client, story = " \n ")
        assertTrue(e.shapingAssist.seedFromBiography().isEmpty())
        assertTrue(client.calls.isEmpty())
        assertFalse(e.shapingAssist.seeded())
    }

    @Test fun parsesDraftsWithoutSavingAndFiltersInvalidOrRecordedEvents() = runTest {
        val client = FakeClient { _, _ ->
            """{"events":[
                {"title":" ","what_happened":"Missing a title"},
                {"title":"Missing a story","what_happened":" "},
                {"title":" FIRST GIG ","what_happened":"They played in town."},
                {"title":" The move ","when":" at 14 ","what_happened":"She moved to Pune.",
                 "people":[" Mira ",""],"processed":" RAW ","effect_now":"She worries about starting over.",
                 "triggers":[" moving ","new schools"],"shows_up":" OFTEN "},
                {"title":"The breakup","what_happened":"Her band split up.","processed":"unknown","shows_up":"unknown"}
            ]}"""
        }
        val e = engine(client)
        val existing = ShapingEvent(id = e.shaping.newId(), title = " First gig ")
        e.shaping.save(existing)
        assertFalse(e.shapingAssist.seeded())

        val drafts = e.shapingAssist.seedFromBiography()

        assertEquals(listOf(
            ShapingEvent(id = "", title = "The move", whenText = "at 14", whatHappened = "She moved to Pune.",
                people = listOf("Mira"), processed = "raw", effectNow = "She worries about starting over.",
                triggers = listOf("moving", "new schools"), showsUp = "often"),
            ShapingEvent(id = "", title = "The breakup", whatHappened = "Her band split up."),
        ), drafts)
        assertEquals(listOf(existing), e.shaping.all())
        assertTrue(e.shapingAssist.seeded())
        val request = client.calls.single().second
        val card = request.single { it.role == "user" }.content
        assertTrue(card.contains(biography))
        assertTrue(card.contains("Her sister Mira"))
        assertTrue(card.contains("Her bandmate Dev"))
        assertTrue(card.contains("A flat above a bakery"))
        assertEquals(
            "THE CARD\n" + e.cardTextFor(e.character()) +
                "\nHome: ${e.character().home}\nFamily: ${e.character().family}\nFriends: ${e.character().friends}" +
                "\n\nEVENTS ALREADY RECORDED\nFirst gig\n\nFIND THE FORMATIVE EVENTS IN THE BIOGRAPHY ABOVE.",
            card,
        )
        assertTrue(e.store.recentCosts(10).any { it.job == "shaping_seed" })
    }

    @Test fun capsDraftsAtFive() = runTest {
        val events = (1..7).joinToString(",") { """{"title":"Event $it","what_happened":"Something happened."}""" }
        val e = engine(FakeClient { _, _ -> """{"events":[$events]}""" })

        assertEquals((1..5).map { "Event $it" }, e.shapingAssist.seedFromBiography().map { it.title })
    }

    @Test fun emptyResultMarksTheAttemptAndLifeWipeClearsItAndTheEvents() = runTest {
        val e = engine(FakeClient { _, _ -> """{"events":[]}""" })
        assertFalse(e.shapingAssist.seeded())
        assertTrue(e.shapingAssist.seedFromBiography().isEmpty())
        assertTrue(e.shapingAssist.seeded())
        e.shaping.save(ShapingEvent(id = e.shaping.newId(), title = "The move"))

        DataWiper.wipe(e.store, DataWiper.LIFE)

        assertFalse(e.shapingAssist.seeded())
        assertTrue(e.shaping.all().isEmpty())
    }

    @Test fun clientFailureReturnsEmptyWithoutMarkingTheAttempt() = runTest {
        val client = FakeClient { _, _ -> throw IllegalStateException("offline") }
        val e = engine(client)

        assertTrue(e.shapingAssist.seedFromBiography().isEmpty())
        assertTrue(client.calls.isNotEmpty())
        assertFalse(e.shapingAssist.seeded())
    }
}
