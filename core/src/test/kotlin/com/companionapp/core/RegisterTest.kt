package com.companionapp.core

import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Step 7: the register line follows the relationship kind (friend, close friend, partner) and the stage. */
class RegisterTest {
    private fun engine(behaviour: Behaviour = repoBehaviour()): CompanionEngine {
        val store = InMemoryStore()
        val clock = FixedClock(0)
        val settings = UserSettings()
        return CompanionEngine(store, Router(FakeClient { _, _ -> "ok" }, store, { behaviour }, { settings }, clock),
            { behaviour }, { settings }, clock, Random(7))
    }

    private fun withRegisters(b: Behaviour, registers: Map<String, Map<String, String>>) = Behaviour(
        b.version, b.prompts, b.models, b.timing, b.voice, b.guardrails, b.memory, b.life, b.outreach, b.scout,
        b.evolution, b.testing, b.loops, b.shaping, b.tags, b.stance.copy(registers = registers), b.feelings)

    private fun registerText(e: CompanionEngine, card: CharacterCard): String {
        val now = e.clock.now()
        val incoming = listOf(Message(role = Role.USER, text = "guess who got the job", createdAt = now))
        val system = e.composeMessages(card, LiveState(Availability.FREE, "at home", null), emptyList(), incoming, ReadResult(), "").first().content
        return system.substringAfter("WHERE THE TWO OF YOU ARE\n").substringBefore("\n\nNEVER")
    }

    @Test fun partnerAndCloseFriendAtCloseStageGetDifferentRegistersFromTheTable() {
        val e = engine()
        val base = CharacterCard(name = "Asha", userName = "G", stage = "close")
        val partner = registerText(e, base.copy(relationshipKind = "partner"))
        val closeFriend = registerText(e, base.copy(relationshipKind = "close friend"))
        assertTrue(partner.isNotBlank() && closeFriend.isNotBlank())
        assertTrue(partner != closeFriend, "partner and close friend should not read the same at close stage")
        val table = e.behaviour().stance.registers
        assertEquals(table.getValue("partner").getValue("close"), partner)
        assertEquals(table.getValue("close friend").getValue("close"), closeFriend)
    }

    @Test fun everyKindAndStageInTheTableIsFilledIn() {
        val table = repoBehaviour().stance.registers
        for (kind in listOf("friend", "close friend", "partner")) for (stage in listOf("early", "middle", "close")) {
            assertTrue(!table[kind]?.get(stage).isNullOrBlank(), "stance.json has no register for $kind at $stage")
        }
        val e = engine()
        for (stage in listOf("early", "middle", "close")) {
            val friend = registerText(e, CharacterCard(name = "Asha", userName = "G", relationshipKind = "friend", stage = stage))
            val partner = registerText(e, CharacterCard(name = "Asha", userName = "G", relationshipKind = "partner", stage = stage))
            assertTrue(friend != partner, "friend and partner read the same at $stage")
        }
    }

    @Test fun aBlankKindGetsTodaysRegisterWordForWordAtEveryStage() {
        val e = engine()
        val base = CharacterCard(name = "Asha", userName = "G")
        assertEquals(
            "You're still getting to know each other: friendly but a little careful. You ask more and assume less, and there are no pet names yet.",
            registerText(e, base.copy(stage = "early")),
        )
        assertEquals(
            "You know each other well: you tease, refer back to things you've shared, have opinions about their people and plans, and say what you think.",
            registerText(e, base.copy(stage = "middle")),
        )
        assertEquals(
            "You're very close: comfortable with silence, you use shorthand and pet names if that suits you, you can be blunt with them, and you don't need to fill every gap.",
            registerText(e, base.copy(stage = "close")),
        )
        assertEquals(registerText(e, base.copy(stage = "close")),
            registerText(e, base.copy(stage = "close", relationshipKind = "close friend")))
    }

    @Test fun aMissingOrBlankCellFallsBackToTodaysTextForThatStage() {
        val e = engine(withRegisters(repoBehaviour(), mapOf("partner" to mapOf("close" to "  "))))
        val card = CharacterCard(name = "Asha", userName = "G", relationshipKind = "partner", stage = "close")
        assertEquals(
            "You're very close: comfortable with silence, you use shorthand and pet names if that suits you, you can be blunt with them, and you don't need to fill every gap.",
            registerText(e, card),
        )
        val emptyTable = engine(withRegisters(repoBehaviour(), emptyMap()))
        assertEquals(
            "You're still getting to know each other: friendly but a little careful. You ask more and assume less, and there are no pet names yet.",
            registerText(emptyTable, card.copy(stage = "early")),
        )
        assertEquals(
            "You know each other well: you tease, refer back to things you've shared, have opinions about their people and plans, and say what you think.",
            registerText(emptyTable, card.copy(stage = "middle")),
        )
    }

    @Test fun anUnknownKindReadsAsCloseFriend() {
        val e = engine()
        val known = registerText(e, CharacterCard(name = "Asha", userName = "G", relationshipKind = "close friend", stage = "close"))
        val unknown = registerText(e, CharacterCard(name = "Asha", userName = "G", relationshipKind = "girlfriend", stage = "close"))
        assertEquals(known, unknown)
    }
}
