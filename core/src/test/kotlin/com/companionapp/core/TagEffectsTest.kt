package com.companionapp.core

import kotlinx.coroutines.test.runTest
import java.time.LocalDate
import java.time.LocalTime
import kotlin.math.abs
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/** Round 1 step 5: the values tags set take effect (reply pace, texting first, typos, usual mood, usual hours). */
class TagEffectsTest {
    private val zc = FixedClock(0)
    private val start = LocalDate.of(2027, 1, 4) // a Monday
    private fun at(d: LocalDate, h: Int, m: Int = 0) = zc.at(d, LocalTime.of(h, m))

    private val readJson = """{"wants":"chat","mood":"fine","tone":"light","situation":"banter","matters":1,"topics":[],"query":"","needs_reply":true,"sincere_ai_question":false,"crisis":false,"note":""}"""

    private fun replies(reply: String = """{"move":"reply","bubbles":["ok then"]}"""): (String, List<ChatMessage>) -> String = { _, msgs ->
        val sys = msgs.first().content
        when {
            sys.contains("You read the newest") -> readJson
            sys.contains("check a draft text message") -> """{"ok":true}"""
            else -> reply
        }
    }

    private val planJson = """{"threads":[],
      "ideas":[
        {"kind":"followup","topic":"how the bank interview went","why":"G had the bank interview today","matters":8,"timely":0.9,"best_at":"18:30","stale_after":"22:30","tone":"warm","thread":"","again":false},
        {"kind":"its_news","topic":"the bus driver singing old songs","why":"a funny moment from its commute","matters":4,"timely":0.6,"best_at":"09:00","stale_after":"14:00","tone":"light","thread":"","again":false},
        {"kind":"affection","topic":"nothing much","why":"filler","matters":0,"timely":0.0,"best_at":"20:00","stale_after":"22:00","tone":"light","thread":"","again":false}]}"""

    private fun outreachClient(): (String, List<ChatMessage>) -> String = { _, msgs ->
        val sys = msgs.first().content
        val user = msgs.last().content
        when {
            sys.contains("You plan the day ahead for") -> planJson
            user.contains("You are texting") -> {
                val n = Regex("""(?m)^(\d+)\. At """).findAll(user).map { it.groupValues[1].toInt() }.maxOrNull() ?: 1
                """{"drafts":[${(1..n).joinToString(",") { i -> """{"n":$i,"bubbles":["draft $i goes here"]}""" }}]}"""
            }
            sys.contains("You read the newest") -> readJson
            sys.contains("check a draft text message") -> """{"ok":true}"""
            else -> """{"move":"reply","bubbles":["ok"]}"""
        }
    }

    private fun card(fields: CharacterCard.() -> CharacterCard = { this }) =
        CharacterCard(name = "Asha", userName = "G", city = "Pune", work = "architect").fields()

    private fun engine(card: CharacterCard = card(), settings: UserSettings = UserSettings(slipOneIn = 0.0),
                       seed: Int = 11, client: (String, List<ChatMessage>) -> String = replies()): Pair<CompanionEngine, FixedClock> {
        val store = InMemoryStore()
        val clock = FixedClock(at(start, 6))
        val b = repoBehaviour()
        val router = Router(FakeClient(client), store, { b }, { settings }, clock)
        val e = CompanionEngine(store, router, { b }, { settings }, clock, Random(seed))
        e.saveCharacter(card)
        return e to clock
    }

    private fun median(xs: List<Double>): Double = xs.sorted().let { it[it.size / 2] }

    @Test fun replyDelayFollowsThePaceTag() {
        fun delays(pace: String): List<Double> {
            val (e, _) = engine(card { copy(replyPace = pace) })
            val out = mutableListOf<Double>()
            for (i in 0 until 7) {
                val d = start.plusDays(i.toLong())
                e.life.ensureDay(d)
                for (h in 0 until 24) for (m in 0..50 step 10) {
                    val t = at(d, h, m)
                    val s = e.life.liveState(t)
                    if (s.availability != Availability.FREE) continue
                    out += e.timing.noticeDelayMs(s, t, pace) / 60_000.0
                }
            }
            return out
        }
        val quick = delays("quick")
        val steady = delays("steady")
        val slow = delays("slow")
        assertTrue(steady.size >= 40, "enough free moments to measure: ${steady.size}")
        assertTrue(median(quick) <= 0.6 * median(steady), "quick ${median(quick)} vs steady ${median(steady)}")
        assertTrue(median(slow) >= 1.6 * median(steady), "slow ${median(slow)} vs steady ${median(steady)}")
    }

    @Test fun aSleepingCompanionsWakeUpDelayIsTheSameAtEveryPace() {
        val b = repoBehaviour()
        val t0 = at(start, 2)
        val asleep = LiveState(Availability.ASLEEP, "asleep", at(start, 7, 30))
        for (seed in 1..20) {
            fun delay(pace: String) = TimingModel({ b.timing }, Random(seed)).noticeDelayMs(asleep, t0, pace)
            val steady = delay("steady")
            assertEquals(steady, delay("quick"))
            assertEquals(steady, delay("slow"))
            assertEquals(steady, delay("patchy"))
        }
    }

    @Test fun rarelyPlansAtMostThreeInAWeekAndOftenMoreThanSometimes() = runTest {
        suspend fun week(textsFirst: String): Int {
            val (e, clock) = engine(card { copy(textsFirst = textsFirst) }, client = outreachClient())
            var n = 0
            for (i in 0 until 7) {
                val d = start.plusDays(i.toLong())
                clock.time = at(d, 7, 30)
                e.outreach.plan()
                n += e.outreach.pending().size
            }
            return n
        }
        val rarely = week("rarely")
        val sometimes = week("sometimes")
        val often = week("often")
        assertTrue(rarely in 1..3, "a rarely card plans one to three openings in a week: $rarely")
        assertTrue(often > sometimes, "an often card plans more than a sometimes card: $often vs $sometimes")
    }

    @Test fun aRarelyDayDrawIsKeptForTheMiddayReplan() = runTest {
        val (e, clock) = engine(card { copy(textsFirst = "rarely") }, client = outreachClient())
        clock.time = at(start, 7, 30)
        e.outreach.plan()
        val draw = e.store.record(Outreach.K_RARE_DAY, start.toString())
        assertNotNull(draw, "the day's draw is stored with the day")
        e.store.addMessage(Message(role = Role.USER, text = "morning!", createdAt = at(start, 11)))
        clock.time = at(start, 12, 30)
        val midday = e.outreach.plan(midday = true)
        assertEquals(draw, e.store.record(Outreach.K_RARE_DAY, start.toString()), "the midday replan does not redraw")
        if (draw == "0") assertEquals(0, midday.planned) else assertTrue(midday.planned <= 1)
        assertTrue(e.outreach.pending().size <= 1, "never more than one opening a day")
    }

    @Test fun aFixTyposOffCardNeverSendsAStarredCorrection() = runTest {
        suspend fun corrections(fixTypos: String): Int {
            val reply = """{"move":"reply","bubbles":["that is definitely true and your right about it"]}"""
            val (e, clock) = engine(card { copy(fixTypos = fixTypos) }, UserSettings(slipOneIn = 1.0, pacing = false),
                seed = 5, client = replies(reply))
            repeat(40) { i ->
                clock.time = maxOf(clock.time, e.receiveUserMessage("hey there $i"))
                val out = e.runDueExchange()
                if (out is ExchangeOutcome.Replied) clock.time = maxOf(clock.time, out.lastDeliverAt) + 1
            }
            return e.store.recentMessages(1000).count { it.kind == Message.KIND_CORRECTION }
        }
        assertEquals(0, corrections("off"), "no starred correction when fixTypos is off")
        assertTrue(corrections("on") > 0, "on is today's behaviour: corrections still come")
    }

    @Test fun aBrightCardRestsAboveZeroAfterThreeQuietDays() {
        fun baselineAfter(mood: String, settings: UserSettings = UserSettings(slipOneIn = 0.0)): Double {
            val (e, clock) = engine(card { copy(usualMood = mood) }, settings)
            val t0 = at(start, 12)
            clock.time = t0
            e.life.records.saveInnerState(InnerState(t0))
            clock.time = t0 + 3 * 86_400_000L
            return e.feelings.current().baseline
        }
        val bright = baselineAfter("bright")
        assertTrue(bright > 0.0, "a bright card's baseline rests above zero: $bright")
        assertTrue(bright < 0.24, "the bright resting point stays under the upbeat mark: $bright")
        val lowKey = baselineAfter("low-key")
        assertTrue(lowKey < 0.0 && lowKey > -0.24, "low-key rests a little under zero: $lowKey")
        assertEquals(0.0, baselineAfter("even"), 1e-9)
        assertEquals(0.0, baselineAfter("bright", UserSettings(slipOneIn = 0.0, feelings = FeelingsOverrides(moodOn = false))),
            1e-9, "with mood off the usual mood does nothing")
    }

    @Test fun changeableDoublesTheMoodShift() {
        fun afterRead(mood: String): Double {
            val (e, clock) = engine(card { copy(usualMood = mood) })
            val t0 = at(start, 12)
            clock.time = t0
            e.life.records.saveInnerState(InnerState(t0))
            e.feelings.read(t0, 1L, listOf(Emotion.GRATEFUL))
            return e.life.records.innerState()!!.baseline
        }
        val even = afterRead("even")
        val changeable = afterRead("changeable")
        assertTrue(even > 0.0)
        assertTrue(abs(changeable - 2 * even) < 1e-9, "changeable shifts the baseline twice as far: $changeable vs $even")
    }

    private fun tagWith(key: String, value: String, tags: List<Tag>) = tags.first { it.sets[key]?.content == value }

    @Test fun applyTagSetsReturnsTheValuesWithTheTagThatSetThem() {
        val tags = repoBehaviour().tags.tags
        val base = card()
        val quickTag = tagWith("replyPace", "quick", tags)
        val quick = applyTagSets(base, listOf(quickTag.label), emptyList(), tags)
        assertEquals("quick", quick.card.replyPace)
        assertEquals(quickTag.label, quick.setBy["replyPace"])
        assertEquals(0.35, applyTagSets(base, listOf(tagWith("emojiRate", "0.35", tags).label), emptyList(), tags).card.voice.emojiRate, 1e-9)
        assertEquals(6, applyTagSets(base, listOf(tagWith("usualWordsMax", "6", tags).label), emptyList(), tags).card.voice.usualWordsMax)
        // The most recently picked tag wins when two set the same value.
        val rarelyTag = tagWith("textsFirst", "rarely", tags)
        val oftenTag = tagWith("textsFirst", "often", tags)
        assertEquals("often", applyTagSets(base, listOf(rarelyTag.label, oftenTag.label), emptyList(), tags).card.textsFirst)
        assertEquals("rarely", applyTagSets(base, listOf(oftenTag.label, rarelyTag.label), emptyList(), tags).card.textsFirst)
        // Removing a tag changes nothing, and says so.
        val removed = applyTagSets(base, emptyList(), listOf(quickTag.label), tags)
        assertEquals(base, removed.card)
        assertTrue(removed.note.isNotBlank(), "removing a tag says it changes nothing")
        assertTrue(removed.setBy.isEmpty() && removed.sleepShift == null && removed.phoneAway == null)
    }

    @Test fun nightOwlMovesTheRoutineTwoHoursLaterAndReplans() {
        val (e, _) = engine()
        val life = e.life
        life.records.saveRoutine(Routine(listOf(
            RoutineBlock(days = WEEKDAYS, start = "23:30", end = "07:15", what = "asleep", where = "home",
                phone = "asleep", kind = "sleep", jitterMinutes = 0),
            RoutineBlock(days = WEEKDAYS, start = "07:15", end = "08:15", what = "getting ready", where = "home",
                phone = "nearby", kind = "morning", jitterMinutes = 0),
            RoutineBlock(days = WEEKDAYS, start = "09:30", end = "18:30", what = "at work", where = "work",
                phone = "nearby", kind = "work", jitterMinutes = 0),
        )))
        val today = start // the engine's clock sits at 06:00 on Monday
        val before = life.ensureDay(today)
        assertEquals(at(today, 23, 30), before.blocks.last { it.kind == "sleep" }.start)
        val tags = repoBehaviour().tags.tags
        val changes = applyTagSets(e.character(), listOf("night owl"), emptyList(), tags)
        assertEquals(120, changes.sleepShift, "night owl pushes its hours two hours later")
        assertEquals("night owl", changes.setBy["sleepShift"])
        val moved = life.usualHours().single().shifted(changes.sleepShift!!)
        assertEquals("01:30", moved.sleep)
        assertEquals("09:15", moved.wake)
        // Applying it through step 4's writer changes the routine and replans tonight.
        assertEquals(HoursResult.Ok, life.setUsualHours(moved))
        val sleep = life.records.routine()!!.blocks.first { it.kind == "sleep" }
        assertEquals("01:30", sleep.start)
        assertEquals("09:15", sleep.end)
        val after = life.ensureDay(today)
        // Round 4, A5b: weekday labels now name the day the commitment starts, so 01:30-09:15 runs in the
        // early hours of each Mon-Fri day (today's morning is still in today's plan, not slipped to Sunday).
        val thisMorning = after.blocks.single { it.kind == "sleep" && it.start == at(today, 1, 30) }
        assertEquals(at(today, 9, 15), thisMorning.end)
        val next = life.ensureDay(today.plusDays(1)).blocks.last { it.kind == "sleep" }
        assertEquals(at(today.plusDays(1), 1, 30), next.start)
        assertEquals(at(today.plusDays(1), 9, 15), next.end)
    }

    private companion object { const val WEEKDAYS = "Mon,Tue,Wed,Thu,Fri" }
}
