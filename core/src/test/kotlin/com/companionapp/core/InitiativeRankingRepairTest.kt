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

/** Repair F-12: interest source relevance, whole-entity name/link matching and stale-outreach handling. */
class InitiativeRankingRepairTest {
    private val zone = FixedClock(0)
    private val day = LocalDate.of(2026, 12, 14) // Monday
    private fun at(h: Int, m: Int = 0) = zone.at(day, LocalTime.of(h, m))

    private fun engine(
        clock: FixedClock = FixedClock(at(9, 30)),
        card: CharacterCard = CharacterCard(name = "Mira", userName = "Alex", city = "Pune", stage = "middle",
            relationshipKind = "close friend", interests = "sourdough baking, trail running",
            samples = "[banter] lol no way"),
        settings: UserSettings = UserSettings(pacing = false, slipOneIn = 0.0, outreach = false, web = false, evolution = false),
    ): Pair<CompanionEngine, FixedClock> {
        val store = InMemoryStore()
        val b = repoBehaviour()
        val e = CompanionEngine(store, Router(FakeClient { _, _ -> "{}" }, store, { b }, { settings }, clock),
            { b }, { settings }, clock, Random(7))
        e.saveCharacter(card)
        return e to clock
    }

    // Same kind/group as the other test ideas so only the source preference differs (balance stays equal).
    private val generic = OutreachIdea("share", "a quiet evening", "just because", 5, 0.5, "10:00", "20:00")

    @Test fun interestOnlyIdeaOutranksBareIdeaButNotARealLink() = runTest {
        val (e, _) = engine()
        val interest = generic.copy(kind = "share", topic = "trying sourdough baking at home", why = "trying a new loaf")
        val link = generic.copy(topic = "a good read https://bread.example/starter", why = "found online")
        val chosen = e.outreach.choose(listOf(generic, interest, link), at(9, 30), day, 3)
        assertEquals(listOf(link.topic, interest.topic, generic.topic), chosen.map { it.idea.topic },
            "a real link outranks an interest-only idea, which outranks a bare idea")
    }

    @Test fun castNamesAndLinksMatchAsCompleteEntitiesAndBlankUrlsNeverBoost() = runTest {
        val (e, _) = engine()
        e.life.records.saveCast(CastMember("c1", "Al", "brother"))
        val also = generic.copy(topic = "also a quiet evening", why = "just because")
        val interest = generic.copy(kind = "share", topic = "sourdough baking at home", why = "trying a loaf")
        val cast = generic.copy(kind = "share", topic = "Al's exam went well", why = "Al told me")
        val chosen = e.outreach.choose(listOf(also, interest, cast), at(9, 30), day, 3)
        assertEquals(cast.topic, chosen.first().idea.topic, "the real cast mention gets the cast boost")
        assertFalse(chosen.first().idea.topic == also.topic, "\"Al\" inside \"also\" is not a cast match")
        assertEquals(listOf(interest.topic, also.topic), chosen.drop(1).map { it.idea.topic },
            "the interest idea outranks the unboosted 'also' idea")

        // A blank-URL find must never boost every idea (the old always-true condition).
        e.scout.saveFind(Find("f1", "", "Something unrelated", gist = "", topic = "unrelated", foundAt = at(8)))
        val chosen2 = e.outreach.choose(listOf(generic, interest), at(9, 30), day, 2)
        assertEquals(listOf(interest.topic, generic.topic), chosen2.map { it.idea.topic },
            "a blank-url find does not boost the bare idea above the interest idea")
    }

    @Test fun evolvedInterestsImmediatelyFeedRanking() = runTest {
        val clock = FixedClock(at(9, 30))
        val (e, _) = engine(clock)
        val before = e.character()
        assertNotNull(e.evolution.draftFromEdits(mapOf("interests" to "pottery, night photography"),
            "Changed interest", cardAfter = before.copy(interests = "pottery, night photography")))
        e.saveCharacter(e.character().copy(interests = "pottery, night photography"))
        val stale = generic.copy(kind = "share", topic = "trying sourdough baking at home", why = "a new loaf")
        val evolved = generic.copy(kind = "share", topic = "pottery class on Saturday", why = "pottery is going well")
        val chosen = e.outreach.choose(listOf(stale, evolved), at(9, 30), day, 2)
        assertEquals(evolved.topic, chosen.first().idea.topic, "the evolved interest ranks above the stale one")
    }

    @Test fun staleOutreachIsDroppedAndSuppressedWithoutLosingADueCommitment() = runTest {
        val clock = FixedClock(at(20, 0))
        val settings = UserSettings(pacing = false, slipOneIn = 0.0, outreach = true, web = false, evolution = false)
        val (e, _) = engine(clock, settings = settings)
        val loop = e.loops.add("user", "job interview", "event", "tomorrow", 4, emptyList(), clock.now())
        val followUp = loop.followUps.first()
        val now = clock.now()
        val stale = Opening("stale", e.life.dateOf(now).toString(), now - 1_000, now - 500, "followup",
            "job interview", "the interview was today", listOf("how did it go?"), 0.7, now - 120_000, "pending",
            thread = loop.id, followUpId = followUp.at.toString())
        val good = Opening("good", e.life.dateOf(now).toString(), now - 1_000, now + 3_600_000, "share",
            "a small win", "it made me think of you", listOf("guess what happened today"), 0.7, now - 120_000, "pending")
        e.outreach.saveOpening(stale)
        e.outreach.saveOpening(good)
        val report = e.outreach.deliverDue(background = true)
        assertEquals(1, report.sent.size, "only the still-good opening goes after a missed run")
        assertTrue("guess what happened" in report.sent.single().text)
        assertEquals("dropped", e.outreach.openings().first { it.id == "stale" }.status)
        assertEquals("sent", e.outreach.openings().first { it.id == "good" }.status)
        val after = e.loops.get(loop.id)!!
        assertTrue(after.followUps.any { it.at == followUp.at && !it.done }, "the due commitment survives a stale drop")
        // A second delivery does not duplicate the sent opening.
        val again = e.outreach.deliverDue(background = true)
        assertTrue(again.sent.isEmpty())
    }
}
