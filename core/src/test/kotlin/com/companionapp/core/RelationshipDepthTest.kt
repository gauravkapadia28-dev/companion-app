package com.companionapp.core

import java.time.LocalTime
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Round 3, D1: partner vs close friend vs friend differ in code-observable behaviour, not one paragraph. */
class RelationshipDepthTest {
    private val cfg = repoBehaviour().stance

    private fun facts(kind: String, situation: String, tone: String = "light") =
        StanceFacts(situation, tone, 1, "middle", Availability.FREE.name, 12, false, false, "", emptySet(), kind)

    private fun picks(kind: String, situation: String, tone: String = "light"): List<String?> =
        (0L until 400L).map { seed -> StancePicker.pick(cfg, facts(kind, situation, tone), emptyList(), seed) }

    @Test fun stanceRulesFilterByRelationshipKindAndChangeTheChosenApproach() {
        assertTrue(cfg.rules.any { "partner" in it.relationshipKinds })
        assertTrue(cfg.rules.any { "friend" in it.relationshipKinds })
        assertTrue(cfg.rules.any { "close friend" in it.relationshipKinds })

        // Same facts, same stage: partner leans reassurance, close friend leans listening with comfort.
        val partnerComfort = picks("partner", "comfort")
        val closeComfort = picks("close friend", "comfort")
        assertTrue(partnerComfort.count { it == "reassure" } > closeComfort.count { it == "reassure" },
            "partner reassurance ${partnerComfort.count { it == "reassure" }} vs close friend ${closeComfort.count { it == "reassure" }}")
        assertTrue(closeComfort.count { it == "comfort" } > partnerComfort.count { it == "comfort" })
        assertTrue((0L until 400L).any { seed ->
            StancePicker.pick(cfg, facts("partner", "comfort"), emptyList(), seed) !=
                StancePicker.pick(cfg, facts("close friend", "comfort"), emptyList(), seed)
        }, "at least one seed gives a different approach")

        // A friend greets/teases differently from a partner at the same stage.
        val partnerGreet = picks("partner", "greeting")
        val friendGreet = picks("friend", "greeting")
        assertTrue(partnerGreet.count { it == "warm_short" } > friendGreet.count { it == "warm_short" })
        assertTrue(friendGreet.count { it == "banter" } > partnerGreet.count { it == "banter" })

        // A partner plans concretely more often than a friend.
        val partnerPlans = picks("partner", "plans")
        val closePlans = picks("close friend", "plans")
        assertTrue(partnerPlans.count { it == "plan_together" } > closePlans.count { it == "plan_together" })
    }

    @Test fun blankKindKeepsTheExistingApproaches() {
        // No relationshipKind on StanceFacts reads as close friend, matching the app's normalisation.
        val blank = (0L until 100L).map { StancePicker.pick(cfg, facts("", "comfort"), emptyList(), it) }
        val close = (0L until 100L).map { StancePicker.pick(cfg, facts("close friend", "comfort"), emptyList(), it) }
        assertEquals(close, blank)
    }

    @Test fun registerAndOutreachContextCarryTheKindDifference() {
        val b = repoBehaviour()
        val e = CompanionEngine(InMemoryStore(), Router(FakeClient { _, _ -> "ok" }, InMemoryStore(), { b },
            { UserSettings() }, FixedClock(0)), { b }, { UserSettings() }, FixedClock(0), Random(1))
        val partner = CharacterCard(name = "Asha", userName = "G", stage = "close", relationshipKind = "partner", relationship = "partner")
        val friend = partner.copy(relationshipKind = "friend", relationship = "friend")
        val partnerVoice = e.voiceSystem(partner)
        val friendVoice = e.voiceSystem(friend)
        assertTrue(partnerVoice != friendVoice, "outreach/compose voice system carries the kind-specific register")
        assertTrue(e.suggestContext(partner) != e.suggestContext(friend))
        assertTrue(e.suggestContext(partner).contains("Talks like: partner"))
        assertTrue(e.suggestContext(friend).contains("Talks like: friend"))
        // Partner and close friend differ even at the same stage in the register table.
        assertFalse(e.voiceSystem(partner.copy(relationshipKind = "close friend")) == partnerVoice)
    }
}
