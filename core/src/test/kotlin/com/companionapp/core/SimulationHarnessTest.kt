package com.companionapp.core

import kotlinx.coroutines.test.runTest
import java.io.File
import java.time.LocalDate
import java.time.LocalTime
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * Deterministic simulation of the rule-based parts over months of simulated time, with no model calls
 * and no network (the model client fails any call). Measures the day plan, the life clock, reply timing,
 * the gates on writing first, slips and forgetting against the acceptance criteria (A-ids) in
 * docs/review/intent-and-threat-model.md, and writes the numbers to build/sim-report.txt.
 * Written by the reviewing orchestrator; review models must not edit this file.
 */
class SimulationHarnessTest {
    private val start = LocalDate.of(2027, 1, 4) // a Monday
    private val report = StringBuilder()
    private fun line(s: String) { report.appendLine(s); println(s) }

    private val noNetwork = object : OpenRouterClient({ null }) {
        override suspend fun chat(model: String, messages: List<ChatMessage>, maxTokens: Int, temperature: Double,
                                  policy: ProviderPolicy, reasoning: kotlinx.serialization.json.JsonObject?): LlmResult =
            throw LlmException("no network in the harness")
    }

    private fun engine(settings: UserSettings = UserSettings(web = false), seed: Int = 11): Triple<CompanionEngine, FixedClock, Store> {
        val zc = FixedClock(0)
        val clock = FixedClock(zc.at(start, LocalTime.of(6, 0)))
        val store = InMemoryStore()
        val b = repoBehaviour()
        val router = Router(noNetwork, store, { b }, { settings }, clock)
        val e = CompanionEngine(store, router, { b }, { settings }, clock, Random(seed))
        e.saveCharacter(CharacterCard(name = "Asha", userName = "G", city = "Pune", work = "architect at a small studio",
            stage = "middle", samples = "[banter] lol no way"))
        return Triple(e, clock, store)
    }

    private fun pct(xs: List<Double>, p: Double) = xs.sorted().let { if (it.isEmpty()) Double.NaN else it[((it.size - 1) * p).toInt()] }
    private fun f(x: Double) = "%.2f".format(x)

    private fun save() {
        File("build").mkdirs()
        File("build/sim-report.txt").appendText(report.toString())
    }

    // A6, A7: the day plan and the life clock over half a year.
    @Test fun lifeOverSixMonths() {
        val (e, clock, store) = engine()
        val days = 182
        val waking = mutableListOf<Double>()
        val missingFields = mutableListOf<String>()
        val byCategory = mutableMapOf<String, Int>()
        var illDays = 0
        var colds = 0
        var awakeAt3 = 0
        var asleepAt14 = 0
        for (i in 0 until days) {
            val d = start.plusDays(i.toLong())
            val p = e.life.ensureDay(d)
            val w = p.blocks.filter { it.kind != "sleep" }
            waking += w.size.toDouble()
            p.blocks.forEach { b -> if (b.what.isBlank() || b.phone.isBlank()) missingFields += "${p.date} ${b.kind}" }
            e.life.records.events(d.toString()).orEmpty().forEach { byCategory.merge(it.category, 1, Int::plus) }
            if (e.life.illnessOn(d) != null) illDays++
            if (e.life.illnessOn(d)?.start == d.toString()) colds++
            if (e.life.liveState(clock.at(d, LocalTime.of(3, 0))).availability != Availability.ASLEEP) awakeAt3++
            if (e.life.liveState(clock.at(d, LocalTime.of(14, 0))).availability == Availability.ASLEEP) asleepAt14++
        }
        val weeks = days / 7.0
        line("== Life over $days days ==")
        line("waking blocks/day: median ${f(pct(waking, .5))}, p10 ${f(pct(waking, .1))}, p90 ${f(pct(waking, .9))}  (A6 wants 6-8 incl. sleep context)")
        line("events: " + byCategory.entries.sortedBy { it.key }.joinToString { "${it.key} ${f(it.value / days.toDouble())}/day (${f(it.value / weeks)}/wk)" })
        line("colds: $colds in $days days (${f(colds * 365.0 / days)}/yr; A7 wants 2-3/yr), ill days $illDays")
        line("awake at 03:00 on $awakeAt3/$days days; asleep at 14:00 on $asleepAt14/$days days")
        line("blocks missing activity or phone: ${missingFields.size}")
        save()
        assertTrue(pct(waking, .5) in 4.0..10.0, "waking blocks per day")
        assertTrue((byCategory["texture"] ?: 0) / days.toDouble() in 0.3..2.0, "texture events 0-2/day")
        assertTrue((byCategory["social"] ?: 0) / weeks in 0.5..3.0, "social 1-3/week")
        assertTrue(awakeAt3 == 0, "never awake at 3am on an ordinary routine")
        assertTrue(missingFields.isEmpty())
    }

    // A1, A3: notice delays by state, and typing time.
    @Test fun replyTimingByState() {
        val (e, clock, _) = engine()
        val delays = mutableMapOf<Availability, MutableList<Double>>()
        var replyBeforeWake = 0
        val rnd = Random(3)
        for (i in 0 until 60) {
            val d = start.plusDays(i.toLong())
            e.life.ensureDay(d)
            repeat(48) {
                val t = clock.at(d, LocalTime.of(0, 0)) + rnd.nextLong(86_400_000L)
                val s = e.life.liveState(t)
                val ms = e.timing.noticeDelayMs(s, t)
                delays.getOrPut(s.availability) { mutableListOf() } += ms / 60_000.0
                if (s.availability == Availability.ASLEEP && s.until != null && t + ms < s.until) replyBeforeWake++
            }
        }
        line("== Notice delay (minutes) by state, 60 days x 48 random moments ==")
        delays.entries.sortedBy { it.key.ordinal }.forEach { (a, xs) ->
            line("${a.name.padEnd(16)} n=${xs.size.toString().padEnd(5)} p10 ${f(pct(xs, .1))}  median ${f(pct(xs, .5))}  p90 ${f(pct(xs, .9))}  max ${f(xs.max())}")
        }
        val typing = (1..2000).map { e.timing.typingMs("one two three four five six seven eight nine ten") / 1000.0 }
        line("ten-word bubble typing: median ${f(pct(typing, .5))} s (A3 ~15 s at 36 wpm)")
        line("replies noticed before waking: $replyBeforeWake")
        save()
        assertTrue(replyBeforeWake == 0, "A1: nothing noticed while asleep")
        delays[Availability.FREE]?.let { assertTrue(pct(it, .5) <= 3.0, "A1: free replies within a minute or two") }
        delays[Availability.BUSY_NEARBY]?.let { assertTrue(pct(it, .9) <= 25.0, "A1: nearby 5-20 min") }
        assertTrue(pct(typing, .5) in 12.0..19.0)
    }

    // A4: slip rate and its multipliers.
    @Test fun slipRates() {
        val b = repoBehaviour()
        val slips = Slips({ b.voice.slips }, Random(5))
        val text = listOf("honestly that was such a good day, we should definitely do it again soon")
        fun rate(tired: Boolean, rushed: Boolean, serious: Boolean): Double {
            val c = slips.chance(null, tired, rushed, serious)
            return (1..20_000).count { slips.apply(text, c).slipped } / 20_000.0
        }
        val base = rate(false, false, false)
        line("== Slips ==")
        line("one visible slip in ${f(1 / base)} messages (A4 wants ~15); tired x${f(rate(true, false, false) / base)}, rushed x${f(rate(false, true, false) / base)}, serious x${f(rate(false, false, true) / base)}")
        val link = listOf("look https://example.com/a-b-c and 1440 pm")
        val c = slips.chance(2.0, false, false, false)
        val touched = (1..5000).map { slips.apply(link, c) }.count { r -> r.slipped && ("https://example.com/a-b-c" !in r.bubbles[0] || "1440" !in r.bubbles[0]) }
        line("slips that touched a link or number: $touched")
        save()
        assertTrue(1 / base in 11.0..20.0)
        assertTrue(touched == 0)
    }

    // A5: forgetting over 120 days without use, by importance.
    @Test fun forgettingCurve() {
        val (e, clock, _) = engine()
        val b = repoBehaviour()
        val fg = Forgetting({ b.memory }, { UserSettings() })
        val t0 = clock.now()
        line("== Forgetting: share of days it would ask again / hedge, by importance, 120 days unused ==")
        val askShare = mutableMapOf<Int, Double>()
        for (imp in listOf(1, 3, 5, 7, 9)) {
            val mems = (1L..200L).map { Memory(id = it, text = "x", importance = imp, strength = fg.initialStrength(imp), createdAt = t0) }
            var ask = 0; var hedge = 0; var n = 0
            for (day in 1..120) {
                val now = t0 + day * 86_400_000L
                mems.forEach { m -> n++; when (fg.recollection(m, now, clock.zone())) {
                    Recollection.ASK_AGAIN -> ask++; Recollection.HEDGE -> hedge++; else -> {} } }
            }
            askShare[imp] = ask / n.toDouble()
            line("importance $imp: ask again ${f(100.0 * ask / n)}%  hedge ${f(100.0 * hedge / n)}%")
        }
        val pinned = Memory(id = 9, text = "allergic to peanuts", importance = 2, strength = 1.0, createdAt = t0, pinned = true)
        val pinnedAsks = (1..365).count { fg.recollection(pinned, t0 + it * 86_400_000L, clock.zone()) != Recollection.SURE }
        line("pinned memory not sure on $pinnedAsks of 365 days")
        save()
        assertTrue(askShare.getValue(1) > askShare.getValue(9), "A5: minor details re-asked more than important ones")
        assertTrue(askShare.getValue(9) > 0.0, "A5: even big things can slip now and then")
        assertTrue(askShare.getValue(9) < 0.02, "A5: big things only rarely")
        assertTrue(pinnedAsks == 0)
    }

    // A8: the gates on writing first, over 90 days with a user who answers half the time.
    @Test fun outreachGatesOverThreeMonths() = runTest {
        val (e, clock, store) = engine(UserSettings(web = false))
        val rnd = Random(9)
        val sentTimes = mutableListOf<Long>()
        var maxUnansweredRun = 0
        var run = 0
        val times = listOf(7 to 30, 9 to 0, 10 to 15, 12 to 40, 16 to 0, 19 to 30, 23 to 30)
        for (i in 0 until 90) {
            val d = start.plusDays(i.toLong())
            e.life.ensureDay(d)
            times.forEachIndexed { k, (h, m) ->
                val at = clock.at(d, LocalTime.of(h, m))
                e.outreach.saveOpening(Opening("o$i-$k", d.toString(), at, at + 3 * 3_600_000L, "affection", "thinking of you $i $k",
                    "test", listOf("hey you"), 1.0, at - 3_600_000L))
            }
            var t = clock.at(d, LocalTime.of(0, 0))
            val end = t + 86_400_000L
            // Most days they text on their own too, at some point between 9 and 22.
            val ownAt = if (rnd.nextDouble() < 0.8) clock.at(d, LocalTime.of(9 + rnd.nextInt(13), rnd.nextInt(60))) else null
            if (ownAt != null) store.addMessage(Message(role = Role.USER, text = "random thought", createdAt = ownAt))
            while (t < end) {
                clock.time = t
                val r = e.outreach.deliverDue(background = true)
                if (ownAt != null && t >= ownAt && t < ownAt + 5 * 60_000L) run = 0
                if (r.sent.isNotEmpty()) {
                    sentTimes += t; run++; maxUnansweredRun = maxOf(maxUnansweredRun, run)
                    if (rnd.nextDouble() < 0.5) {
                        store.addMessage(Message(role = Role.USER, text = "haha hi", createdAt = t + 20 * 60_000L))
                        run = 0
                    }
                }
                t += 5 * 60_000L
            }
        }
        val perDay = sentTimes.groupBy { clock.zoned(it).toLocalDate() }.mapValues { it.value.size }
        val gaps = sentTimes.zipWithNext { a, b -> (b - a) / 60_000.0 }
        val quiet = sentTimes.count { e.outreach.inQuietHours(it) }
        line("== Writing first, 90 days, 7 drafts a day, user answers half and texts on their own most days ==")
        line("sent ${sentTimes.size}; per day max ${perDay.values.maxOrNull()} mean ${f(sentTimes.size / 90.0)}; min gap ${f(gaps.minOrNull() ?: 0.0)} min; in quiet hours $quiet; longest unanswered run $maxUnansweredRun")
        save()
        assertTrue((perDay.values.maxOrNull() ?: 0) <= 3, "A8: at most 3 a day")
        assertTrue((gaps.minOrNull() ?: 999.0) >= 90.0, "A8: 90 minutes apart")
        assertTrue(quiet == 0, "A8: none in quiet hours")
        assertTrue(maxUnansweredRun <= 2, "A8: pause after two unanswered")
        assertTrue(sentTimes.size / 90.0 in 0.5..3.0, "writes first on most days when you talk")
    }
}
