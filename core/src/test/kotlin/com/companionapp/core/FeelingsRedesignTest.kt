package com.companionapp.core

import java.time.LocalDate
import java.time.LocalTime
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** P4-12 Part 1: feelings v2 redesign coverage. */
class FeelingsRedesignTest {
    private val zone = FixedClock(0)
    private fun at(h: Int, m: Int = 0): Long =
        zone.at(LocalDate.of(2026, 12, 12), LocalTime.of(h, m))
    private fun hours(n: Int) = n * 3_600_000L

    private fun engine(
        store: InMemoryStore = InMemoryStore(),
        settings: UserSettings = UserSettings(slipOneIn = 0.0, pacing = false, outreach = false, web = false),
        card: CharacterCard = CharacterCard(name = "Riya", age = "29", city = "Pune", stage = "middle"),
        clock: FixedClock = FixedClock(at(20)),
        client: FakeClient = FakeClient { _, _ -> "{}" },
    ): Pair<CompanionEngine, FixedClock> {
        val b = repoBehaviour()
        val e = CompanionEngine(store, Router(client, store, { b }, { settings }, clock), { b }, { settings }, clock, Random(7))
        e.saveCharacter(card)
        return e to clock
    }

    @Test
    fun legacyFeelingsOverridesAutoUpgradeTo26EmotionsAndAutonomy() {
        val store = InMemoryStore()
        store.put(
            CompanionEngine.KEY_SETTINGS,
            """{"feelings":{"allowedEmotions":["PROUD","WORRIED","HURT","EXCITED","RELIEVED","IRRITATED","GRATEFUL","CONTENT"],"enabledNeeds":["CONNECTION","REST","NOVELTY"]}}""",
        )
        val (e, _) = engine(store = store)

        assertEquals(1, e.feelingsOverrides()!!.feelingTaxonomyVersion)
        val upgraded = e.feelingsConfig()
        assertEquals(26, upgraded.allowedEmotions.size)
        assertEquals(Emotion.entries.toSet(), upgraded.allowedEmotions)
        assertEquals(CompanionNeed.entries.toSet(), upgraded.enabledNeeds)
        assertTrue(CompanionNeed.AUTONOMY in upgraded.enabledNeeds)

        e.saveFeelingsOverrides(FeelingsOverrides(
            allowedEmotions = setOf(Emotion.PROUD),
            enabledNeeds = setOf(CompanionNeed.CONNECTION),
        ))
        assertEquals(2, e.feelingsOverrides()!!.feelingTaxonomyVersion)
        val explicit = e.feelingsConfig()
        assertEquals(setOf(Emotion.PROUD), explicit.allowedEmotions)
        assertEquals(setOf(CompanionNeed.CONNECTION), explicit.enabledNeeds)
        assertFalse(CompanionNeed.AUTONOMY in explicit.enabledNeeds)
    }

    @Test
    fun moodHalfLifeHoursOverrideChangesDecayAndEmotionHalfLifeRespects18Cap() {
        val resolved = FeelingsConfig().resolve(
            FeelingsOverrides(moodHalfLifeHours = 24.0, emotionHalfLifeHours = 99.0),
        )
        assertEquals(24.0, resolved.moodHalfLifeHours)
        assertEquals(18.0, resolved.emotionHalfLifeHours)

        val start = InnerState(0L, baseline = 0.8)
        val faster = start.advance(hours(24), resolved)
        val slower = start.advance(hours(24), FeelingsConfig())
        assertTrue(faster.baseline < slower.baseline, "faster mood half-life decays baseline sooner")

        val pulse = InnerState(0L).feel(Emotion.PROUD, 1.0, resolved)
        val faded = pulse.advance(hours(18), resolved)
        assertEquals(0.5, faded.emotions.getValue(Emotion.PROUD).intensity, 0.000001) // capped at an 18-hour half-life
    }

    @Test
    fun baselineValenceCrossesUpbeatThresholdAndExplicitZeroSticks() {
        val (e, clock) = engine(card = CharacterCard(name = "Riya", city = "Pune", usualMood = "bright"))
        val now = clock.now()

        e.saveFeelingsOverrides(FeelingsOverrides(temperament = TemperamentConfig(baselineValence = 0.35)))
        e.feelings.resetLiveState()
        assertEquals(0.35, e.feelings.current(now).baseline, 0.000001)
        assertEquals("upbeat", e.feelings.current(now).moodWord(e.feelingsConfig()))

        e.saveFeelingsOverrides(FeelingsOverrides(temperament = TemperamentConfig(baselineValence = 0.0)))
        e.feelings.resetLiveState()
        assertEquals(0.0, e.feelings.current(now).baseline, 0.000001)
        assertEquals("steady", e.feelings.current(now).moodWord(e.feelingsConfig()))

        e.saveFeelingsOverrides(FeelingsOverrides())
        assertNull(e.feelingsOverrides()!!.temperament)
        e.feelings.resetLiveState()
        assertEquals(0.12, e.feelings.current(now).baseline, 0.000001)
    }

    @Test
    fun allFiveTemperamentAndFrictionTuningAxesAffectCoreBehaviour() {
        val now = at(12)
        fun withOverrides(overrides: FeelingsOverrides): CompanionEngine {
            val (e, _) = engine(clock = FixedClock(now))
            e.saveFeelingsOverrides(overrides)
            e.feelings.resetLiveState()
            return e
        }

        // steadiness -> moodShift / baseline
        val steady = withOverrides(FeelingsOverrides(temperament = TemperamentConfig(steadiness = 0.95)))
        val changeable = withOverrides(FeelingsOverrides(temperament = TemperamentConfig(steadiness = 0.2)))
        assertTrue(steady.feelings.setEmotion(Emotion.PROUD, "", 0.8))
        assertTrue(changeable.feelings.setEmotion(Emotion.PROUD, "", 0.8))
        assertTrue(changeable.feelings.current(now).baseline > steady.feelings.current(now).baseline)

        // stressTolerance -> syncEnergyStress
        val fragile = withOverrides(FeelingsOverrides(temperament = TemperamentConfig(stressTolerance = 0.5)))
        val resilient = withOverrides(FeelingsOverrides(temperament = TemperamentConfig(stressTolerance = 2.0)))
        fragile.feelings.syncEnergyStress(0.5, 0.8, now)
        resilient.feelings.syncEnergyStress(0.5, 0.8, now)
        assertTrue(fragile.feelings.current(now).stress > resilient.feelings.current(now).stress)

        // baselineEnergy -> syncEnergyStress
        val lowEnergy = withOverrides(FeelingsOverrides(temperament = TemperamentConfig(baselineEnergy = 0.2)))
        val highEnergy = withOverrides(FeelingsOverrides(temperament = TemperamentConfig(baselineEnergy = 0.9)))
        lowEnergy.feelings.syncEnergyStress(0.5, 0.2, now)
        highEnergy.feelings.syncEnergyStress(0.5, 0.2, now)
        assertTrue(highEnergy.feelings.current(now).energy > lowEnergy.feelings.current(now).energy)

        // baselineWarmth -> promptLine()
        val warmCfg = FeelingsConfig().resolve(
            FeelingsOverrides(temperament = TemperamentConfig(baselineWarmth = 0.9)),
        )
        val reservedCfg = FeelingsConfig().resolve(
            FeelingsOverrides(temperament = TemperamentConfig(baselineWarmth = 0.2)),
        )
        val warmLine = InnerState(0L).replyWords(warmCfg).promptLine()
        val reservedLine = InnerState(0L).replyWords(reservedCfg).promptLine()
        assertTrue(warmLine.contains("naturally warm"))
        assertTrue(reservedLine.contains("reserved"))
        assertNotEquals(warmLine, reservedLine)

        // friction.sensitivity -> LifeEngine.applyFriction
        val sensitive = withOverrides(FeelingsOverrides(friction = FrictionTuning(sensitivity = 1.8)))
        val gentle = withOverrides(FeelingsOverrides(friction = FrictionTuning(sensitivity = 0.5)))
        sensitive.life.applyFriction(1, "they laughed at my plans", "none", emptyList(), now)
        gentle.life.applyFriction(1, "they laughed at my plans", "none", emptyList(), now)
        val high = assertNotNull(sensitive.life.frictionNow(now))
        val low = assertNotNull(gentle.life.frictionNow(now))
        assertTrue(high.level > low.level)
        assertTrue(sensitive.life.endsAt(high) > gentle.life.endsAt(low))
    }

    @Test
    fun legacyUserSettingsFrictionRemainsActiveWhenFeelingsFrictionOverrideIsNull() {
        val settings = UserSettings(
            slipOneIn = 0.0, pacing = false, outreach = false, web = false,
            frictionMildHours = 4.0,
        )
        val (e, clock) = engine(settings = settings)
        val now = clock.now()

        assertNull(e.feelingsOverrides()?.friction)
        assertEquals(4.0, e.life.frictionCfg().mildHours, 0.000001)
        e.life.applyFriction(1, "a small mix-up", "none", emptyList(), now)
        val f = assertNotNull(e.life.frictionNow(now))
        assertEquals(now + 4 * 3_600_000L, e.life.endsAt(f))
    }

    @Test
    fun manualEmotionRespectsCustomIntensityWithEmptyReason() {
        val (e, clock) = engine()
        val now = clock.now()
        assertTrue(e.feelings.setEmotion(Emotion.PROUD, "", 0.4))
        val pulse = assertNotNull(e.feelings.current(now).emotions[Emotion.PROUD])
        assertEquals(0.4, pulse.intensity, 0.000001)
    }

    @Test
    fun perEmotionSensitivityAndDecayIsolateHurtVsExcited() {
        val defaults = FeelingsConfig()
        val tuned = defaults.resolve(FeelingsOverrides(
            perEmotion = mapOf(Emotion.EXCITED to PerEmotionTuning(sensitivity = 0.5, decayScale = 2.0)),
        ))
        val start = InnerState(0L)

        val baseExcited = start.feel(Emotion.EXCITED, 0.8, defaults)
        val tunedExcited = start.feel(Emotion.EXCITED, 0.8, tuned)
        val basePulse = baseExcited.emotions.getValue(Emotion.EXCITED)
        val tunedPulse = tunedExcited.emotions.getValue(Emotion.EXCITED)
        assertTrue(tunedPulse.intensity < basePulse.intensity)
        assertTrue(tunedPulse.fadeScale > basePulse.fadeScale)

        val baseHurt = start.feel(Emotion.HURT, 0.8, defaults).emotions.getValue(Emotion.HURT)
        val tunedHurt = start.feel(Emotion.HURT, 0.8, tuned).emotions.getValue(Emotion.HURT)
        assertEquals(baseHurt.intensity, tunedHurt.intensity, 0.000001)
        assertEquals(baseHurt.fadeScale, tunedHurt.fadeScale, 0.000001)

        val baseAfter = baseExcited.advance(hours(3), defaults)
        val tunedAfter = tunedExcited.advance(hours(3), tuned)
        val baseRatio = baseAfter.emotions.getValue(Emotion.EXCITED).intensity / basePulse.intensity
        val tunedRatio = tunedAfter.emotions.getValue(Emotion.EXCITED).intensity / tunedPulse.intensity
        assertTrue(tunedRatio > baseRatio, "EXCITED decay slowdown applies only to EXCITED")

        val baseHurtAfter = start.feel(Emotion.HURT, 0.8, defaults).advance(hours(3), defaults)
        val tunedHurtAfter = start.feel(Emotion.HURT, 0.8, tuned).advance(hours(3), tuned)
        assertEquals(
            baseHurtAfter.emotions.getValue(Emotion.HURT).intensity,
            tunedHurtAfter.emotions.getValue(Emotion.HURT).intensity,
            0.000001,
        )
    }

    @Test
    fun autonomyNeedBuildsWhileBusyAndEasesWhenFree() {
        val defaults = FeelingsConfig()
        val start = InnerState(0L)
        val busy = start.advance(hours(16), defaults, listOf(
            PlanBlock(0L, hours(8), "Morning shift", phone = "away"),
            PlanBlock(hours(8), hours(16), "Afternoon shift", phone = "away"),
        ))
        val busyAutonomy = busy.needs.getValue(CompanionNeed.AUTONOMY)
        assertTrue(busyAutonomy > 0.0)

        val free = busy.advance(hours(40), defaults, listOf(
            PlanBlock(hours(16), hours(40), "Free time", phone = "free"),
        ))
        assertTrue(free.needs.getValue(CompanionNeed.AUTONOMY) < busyAutonomy)
    }

    @Test
    fun customTriggerNudgesEmotionLocallyWithZeroCallsAndReachesDecisionText() {
        val client = FakeClient { _, _ -> "{}" }
        val (e, clock) = engine(client = client)
        val now = clock.now()
        val trigger = FeelingTrigger(
            id = "t1",
            phrase = "the seedlings came up",
            keywords = listOf("seedling"),
            emotion = Emotion.PROUD,
            strength = 0.7,
        )
        e.saveFeelingsOverrides(FeelingsOverrides(triggers = listOf(trigger)))
        e.feelings.resetLiveState()

        val matched = e.feelings.applyTriggers("guess what, the seedlings came up today", now)
        assertEquals(listOf("the seedlings came up"), matched)
        assertTrue(client.calls.isEmpty(), "local triggers make no model call")

        val words = e.feelings.current(now).replyWords(e.feelingsConfig())
        assertEquals(listOf("the seedlings came up"), words.triggeredLabels)
        assertTrue(words.emotions.any { it.startsWith("proud") }, "trigger nudged emotion: ${words.emotions}")
        val lines = DecisionText.lines(ExchangeDecision(
            exchangeId = 1L,
            at = now,
            availability = Availability.FREE.name,
            feelings = words,
        ))
        assertTrue("Triggered: the seedlings came up" in lines)
    }

    @Test
    fun expressionModeCopingAndLonelyFloorNeverBlame() {
        fun lineFor(overrides: FeelingsOverrides): String {
            val c = FeelingsConfig().resolve(overrides)
            return InnerState(0L).feel(Emotion.PROUD, 0.9, c).replyWords(c).promptLine()
        }

        val subtle = lineFor(FeelingsOverrides(expressionMode = ExpressionMode.SUBTLE))
        val natural = lineFor(FeelingsOverrides(expressionMode = ExpressionMode.NATURAL))
        val expressive = lineFor(FeelingsOverrides(expressionMode = ExpressionMode.EXPRESSIVE))
        assertTrue(subtle.contains("background undertone"))
        assertTrue(natural.contains("tone, pacing, and phrasing"))
        assertTrue(expressive.contains("named openly"))
        assertEquals(3, setOf(subtle, natural, expressive).size)

        val coping = lineFor(FeelingsOverrides(
            expressionMode = ExpressionMode.NATURAL,
            copingStyles = setOf(CopingStyle.HUMOR_DEFLECT, CopingStyle.OPEN),
            copingNote = "Leads with a light joke when unsure.",
        ))
        assertTrue(coping.contains("coping style: open, humor deflect"))
        assertTrue(coping.contains("Leads with a light joke when unsure."))

        val guard = "Never assign blame, pressure, or mention time apart."
        for (emotion in listOf(Emotion.LONELY, Emotion.WISTFUL)) {
            val c = FeelingsConfig()
            val line = InnerState(0L).feel(emotion, 0.9, c).replyWords(c).promptLine()
            assertTrue(line.contains(guard), "$emotion keeps the non-blaming guard: $line")
        }
        val proudLine = InnerState(0L).feel(Emotion.PROUD, 0.9, FeelingsConfig()).replyWords(FeelingsConfig()).promptLine()
        assertFalse(proudLine.contains(guard))
    }

    @Test
    fun outreachFrictionModeDefaultsPauseAffectionateAndSupportsAllModes() {
        assertEquals("pause_affectionate", FrictionTuning().outreachFrictionMode)
        val settings = UserSettings(slipOneIn = 0.0, pacing = false, outreach = true, web = false)
        val (e, clock) = engine(settings = settings, clock = FixedClock(at(13)))
        val now = clock.now()
        fun opening(id: String, kind: String) = Opening(
            id = id,
            date = e.life.dateOf(now).toString(),
            sendAt = now,
            staleAt = now + 3_600_000L,
            kind = kind,
            topic = "a small thing",
            why = "because I thought of you",
            bubbles = listOf("hey you"),
            score = 0.7,
            createdAt = now - 60_000L,
        )
        e.life.applyFriction(1, "they laughed at my plans", "none", emptyList(), now)

        assertEquals("things are still sore between you", e.outreach.gate(opening("a1", "affection"), now))
        assertEquals("things are still sore between you", e.outreach.gate(opening("p1", Message.KIND_PICTURE), now))
        assertNull(e.outreach.gate(opening("n1", "its_news"), now))

        e.saveFeelingsOverrides(FeelingsOverrides(friction = FrictionTuning(outreachFrictionMode = "pause_all")))
        assertEquals("things are still sore between you", e.outreach.gate(opening("n2", "its_news"), now))
        assertEquals("things are still sore between you", e.outreach.gate(opening("a2", "affection"), now))

        e.saveFeelingsOverrides(FeelingsOverrides(friction = FrictionTuning(outreachFrictionMode = "allow_gentle")))
        assertNull(e.outreach.gate(opening("a3", "affection"), now))
        assertNull(e.outreach.gate(opening("p3", Message.KIND_PICTURE), now))
    }

    @Test
    fun safeStudioReasonAllowsBenignYouButBlocksBlame() {
        assertTrue(safeStudioReason("happy you finished the race", emptyList()))
        assertFalse(safeStudioReason("you ignored me", emptyList()))
        assertFalse(safeStudioReason("your fault", emptyList()))
        assertNotNull(checkStudioReason("you ignored me", emptyList()))
        assertNotNull(checkStudioReason("your fault", emptyList()))
        assertNull(checkStudioReason("happy you finished the race", emptyList()))
    }

    @Test
    fun theirPageMatchesFeelingsOffNoFeelingOffPhrasingJoinedCountAndMovedHome() {
        val moved = CharacterCard(
            name = "Riya",
            age = "29",
            city = "Mumbai",
            stage = "middle",
            homes = listOf(
                Home(id = "home_1", label = "the old flat", city = "Delhi", end = "2026-12-10", former = true),
                Home(id = "home_2", label = "the new place", city = "Mumbai", start = "2026-12-11"),
            ),
        )
        val (e, clock) = engine(card = moved)
        val now = clock.now()

        e.saveFeelingsOverrides(FeelingsOverrides(moodOn = false))
        assertEquals("Mood off", TheirPage.feelings(e, now))
        val rightNow = TheirPage.rightNow(e, now)
        assertFalse(rightNow.contains("feeling off", ignoreCase = true), rightNow)

        e.life.records.saveCast(CastMember(id = "c1", name = "Leela", relation = "sister"))
        e.life.records.saveCast(CastMember(id = "c2", name = "Leela R", relation = "cousin"))
        assertEquals("2 people", TheirPage.people(e))
        e.evolution.editPeople("Join") { book ->
            val joined = People.join(book, "c1", "c2", "Leela", e.evolution.peopleIds())
            (joined as JoinResult.Joined).book
        }
        assertEquals("1 person", TheirPage.people(e))

        val today = e.life.dateOf(now)
        assertEquals(listOf("Mumbai"), Homes.on(e.character(), today).map { it.city })
        assertEquals("Mumbai", TheirPage.places(e, now))
    }

    @Test
    fun stanceRuleEnabledCardWeightsRepeatPenaltyAndBondAffectPick() {
        val cfg = StanceConfig(
            enabled = true,
            rules = listOf(
                StanceRule(id = "playful", stance = "playful", weight = 1.2),
                StanceRule(id = "warm", stance = "warm", weight = 1.0),
            ),
            topN = 1,
            repeatPenalty = 0.5,
        )
        val neutral = stanceFacts(playfulness = 0.5, warmth = 0.5)

        val disabled = cfg.copy(rules = listOf(
            StanceRule(id = "off", stance = "playful", weight = 3.0, enabled = false),
            StanceRule(id = "on", stance = "warm", weight = 0.5, enabled = true),
        ))
        assertEquals("warm", StancePicker.pick(disabled, neutral, emptyList(), 0))

        assertEquals("playful", StancePicker.pick(
            cfg, neutral, emptyList(), 0,
            stanceWeights = mapOf("playful" to 2.5, "warm" to 0.5),
        ))
        assertEquals("warm", StancePicker.pick(
            cfg, neutral, emptyList(), 0,
            stanceWeights = mapOf("playful" to 0.4, "warm" to 2.0),
        ))

        assertEquals("playful", StancePicker.pick(cfg, neutral, listOf("playful"), 0, repeatPenaltyOverride = 1.0))
        assertEquals("warm", StancePicker.pick(cfg, neutral, listOf("playful"), 0, repeatPenaltyOverride = 0.5))

        val equalRules = cfg.copy(rules = listOf(
            StanceRule(id = "playful", stance = "playful", weight = 1.0),
            StanceRule(id = "warm", stance = "warm", weight = 1.0),
        ))
        val playfulBond = Bond(
            familiarity = 0.5, trust = 0.5, warmth = 0.1, playfulness = 0.95, fromStage = "middle",
        )
        val warmBond = Bond(
            familiarity = 0.5, trust = 0.5, warmth = 0.95, playfulness = 0.1, fromStage = "middle",
        )
        assertEquals("playful", StancePicker.pick(equalRules, bondFacts(playfulBond), emptyList(), 0))
        assertEquals("warm", StancePicker.pick(equalRules, bondFacts(warmBond), emptyList(), 0))
    }

    private fun stanceFacts(playfulness: Double, warmth: Double) = StanceFacts(
        situation = "other",
        tone = "light",
        matters = 1,
        stage = "middle",
        availability = Availability.FREE.name,
        hour = 12,
        followUp = false,
        friction = false,
        familiarity = 0.5,
        trust = 0.5,
        warmth = warmth,
        playfulness = playfulness,
    )

    private fun bondFacts(b: Bond) = stanceFacts(playfulness = b.playfulness, warmth = b.warmth)
}
