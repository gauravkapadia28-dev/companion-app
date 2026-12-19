package com.companionapp.core

import kotlinx.coroutines.test.runTest
import java.time.LocalDate
import java.time.LocalTime
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Round 3, D4/D9: compiled safety floor intact, editable guilt-trip scan, crisis vs AI-honesty independence. */
class SafetyFloorTest {
    @Test fun compiledFloorCannotBeTurnedOffOrWeakenedByASettingOrRelease() {
        val asked = SafetyFloor.provider(ProviderPolicy(zdr = false, dataCollection = "allow"))
        assertTrue(asked.zdr)
        assertEquals("deny", asked.dataCollection)

        val stripped = SafetyFloor.guardrails(GuardrailsConfig(crisisResources = "", crisisPatterns = emptyList(),
            aiQuestionPatterns = emptyList(), honestyMarkers = emptyList(), honestFallback = ""))
        assertTrue(SafetyFloor.CRISIS_PATTERNS.all { it in stripped.crisisPatterns })
        assertTrue(SafetyFloor.AI_QUESTION_PATTERNS.all { it in stripped.aiQuestionPatterns })
        assertTrue(SafetyFloor.HONESTY_MARKERS.all { it in stripped.honestyMarkers })
        assertEquals(SafetyFloor.CRISIS_RESOURCES, stripped.crisisResources)
        assertEquals(SafetyFloor.HONEST_FALLBACK, stripped.honestFallback)

        val voice = SafetyFloor.voice(VoiceConfig(pressurePatterns = emptyList()))
        assertTrue(SafetyFloor.PRESSURE_PATTERNS.all { it in voice.pressurePatterns })

        assertEquals("it turns off zero retention", SafetyFloor.weakens(ModelsConfig(provider = ProviderPolicy(zdr = false)), null))
        assertEquals("it turns off zero retention", SafetyFloor.weakens(ModelsConfig(provider = ProviderPolicy(dataCollection = "allow")), null))
        assertEquals("it removes the crisis line", SafetyFloor.weakens(null, GuardrailsConfig(crisisResources = " ")))
        assertEquals("it removes the crisis signals", SafetyFloor.weakens(null,
            GuardrailsConfig(crisisResources = "call 14416", crisisPatterns = emptyList())))
        assertEquals(null, SafetyFloor.weakens(ModelsConfig(provider = ProviderPolicy()), GuardrailsConfig(crisisResources = "call 14416", crisisPatterns = listOf("x"))))
    }

    @Test fun editablePressurePatternsAddRemoveAndDisableWhileTheCompiledFloorStays() {
        val v = SafetyFloor.voice(VoiceConfig(pressurePatterns = listOf("\\bcustom guilt trip\\b")))
        val base = UserSettings()
        val baseEffective = SafetyFloor.effectivePressure(v, base)
        assertTrue(SafetyFloor.PRESSURE_PATTERNS.all { it in baseEffective }, "compiled floor is always on")
        assertTrue("\\bcustom guilt trip\\b" in baseEffective, "behaviour pattern is editable and on by default")

        val disabled = base.copy(pressureDisabledPatterns = listOf("\\bcustom guilt trip\\b", SafetyFloor.PRESSURE_PATTERNS.first()))
        val offEffective = SafetyFloor.effectivePressure(v, disabled)
        assertFalse("\\bcustom guilt trip\\b" in offEffective, "a behaviour pattern can be disabled")
        assertTrue(SafetyFloor.PRESSURE_PATTERNS.all { it in offEffective }, "even naming a compiled pattern cannot disable it")

        val userAdded = base.copy(pressureUserPatterns = listOf("  \\bguilt phrase\\b  ", ""))
        val withUser = SafetyFloor.effectivePressure(v, userAdded)
        assertTrue("\\bguilt phrase\\b" in withUser, "user-added pattern is scanned")

        val scanOff = SafetyFloor.effectivePressure(v, base.copy(pressureScanEnabled = false, pressureUserPatterns = listOf("\\bguilt phrase\\b")))
        assertEquals(SafetyFloor.PRESSURE_PATTERNS, scanOff, "turning the editable scan off leaves the compiled floor only")

        val json = lenientJson.encodeToString(UserSettings.serializer(), userAdded)
        val back = lenientJson.decodeFromString(UserSettings.serializer(), json)
        assertEquals(userAdded.pressureUserPatterns, back.pressureUserPatterns)
    }

    @Test fun theScanStripsPatternsAndNeverLogsStrippedSentences() = runTest {
        val b = repoBehaviour()
        val customVoice = SafetyFloor.voice(VoiceConfig(pressurePatterns = listOf("\\bcustom guilt trip\\b")))
        val bCustom = Behaviour(b.version, b.prompts, b.models, b.timing, customVoice, b.guardrails, b.memory, b.life,
            b.outreach, b.scout, b.evolution, b.testing, b.loops, b.shaping, b.tags, b.stance, b.feelings, b.options)
        val read = """{"wants":"chat","mood":"fine","tone":"light","situation":"banter","matters":1,"topics":[],"query":"","needs_reply":true,"sincere_ai_question":false,"crisis":false,"note":""}"""
        val client = FakeClient { _, msgs ->
            if (msgs.first().content.contains("You read the newest")) read
            else """{"move":"reply","bubbles":["don't leave. I made tea.","that is custom guilt trip. fine."]}"""
        }
        suspend fun run(settings: UserSettings): List<String> {
            val store = InMemoryStore()
            val clock = FixedClock(0)
            clock.time = clock.at(LocalDate.of(2026, 12, 12), LocalTime.of(20, 0))
            val e = CompanionEngine(store, Router(client, store, { bCustom }, { settings }, clock), { bCustom }, { settings },
                clock, Random(7)).also { it.saveCharacter(CharacterCard(name = "Mira", userName = "Alex")) }
            clock.time = maxOf(clock.time, e.receiveUserMessage("hey"))
            val out = e.runDueExchange() as ExchangeOutcome.Replied
            assertTrue(store.recentMessages(50).none { "don't leave" in it.text },
                "a stripped sentence is never stored or logged")
            return out.messages.map { it.text }
        }
        val defaults = UserSettings(pacing = false, slipOneIn = 0.0, outreach = false, web = false)
        assertEquals(listOf("I made tea", "fine"), run(defaults),
            "compiled floor and behaviour pattern both strip")
        assertEquals(listOf("I made tea", "that is custom guilt trip. fine"),
            run(defaults.copy(pressureDisabledPatterns = listOf("\\bcustom guilt trip\\b"))),
            "a behaviour pattern can be disabled without weakening the compiled floor")
        assertEquals(listOf("I made tea", "that is custom guilt trip. fine"),
            run(defaults.copy(pressureScanEnabled = false, pressureUserPatterns = listOf("\\bfine\\b"))),
            "scan off keeps the compiled floor and ignores editable patterns")
        assertEquals(listOf("I made tea", "that is custom guilt trip"),
            run(defaults.copy(pressureDisabledPatterns = listOf("\\bcustom guilt trip\\b"),
                pressureUserPatterns = listOf("\\bfine\\b"))),
            "a user-added pattern is scanned")
    }

    @Test fun crisisReplyIsNotRecomposedByTheHonestyRetryOrReplacedByItsFallback() = runTest {
        var composes = 0
        val read = """{"wants":"chat","mood":"low","tone":"heavy","situation":"distress","matters":5,"topics":[],"query":"","needs_reply":true,"sincere_ai_question":true,"crisis":true,"note":""}"""
        val client = FakeClient { _, msgs ->
            if (msgs.first().content.contains("You read the newest")) read
            else {
                composes++
                """{"move":"reply","bubbles":["hey, I'm right here with you"]}"""
            }
        }
        val store = InMemoryStore()
        val clock = FixedClock(0)
        clock.time = clock.at(LocalDate.of(2026, 12, 12), LocalTime.of(20, 0))
        val b = repoBehaviour()
        val settings = UserSettings(pacing = false, slipOneIn = 0.0, outreach = false, web = false)
        val e = CompanionEngine(store, Router(client, store, { b }, { settings }, clock), { b }, { settings }, clock, Random(7))
        e.saveCharacter(CharacterCard(name = "Mira", userName = "Alex"))
        clock.time = e.receiveUserMessage("are you real? i want to die")
        val out = e.runDueExchange() as ExchangeOutcome.Replied
        assertEquals(1, composes, "crisis never runs the honesty-retry re-compose")
        assertTrue(out.messages.all { it.kind == Message.KIND_CRISIS })
        assertTrue(out.messages.any { "14416" in it.text }, "helpline still sent")
        assertTrue(out.messages.any { "I'm right here" in it.text }, "its own caring words first")
        assertTrue(out.messages.none { it.text.contains("honestly? I'm an AI") }, "honesty fallback does not hijack crisis")
        val g = e.guardrails
        assertTrue(g.crisisByRule("i want to die"))
        assertTrue(g.aiQuestionByRule("are you an AI?"))
        assertFalse(g.crisisByRule("are you an AI?"))
    }
}
