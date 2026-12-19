package com.companionapp.core

import kotlinx.coroutines.test.runTest
import java.io.File
import java.time.LocalDate
import java.time.LocalTime
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.minutes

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
        // Round 4, A5b: a new card now seeds only sleep and unknown commitments are flexible time (no
        // fabricated commute, morning or lunch), so the default routine has one waking block; richer
        // routines measured elsewhere still give 4-10. The old 4-10 floor assumed the invented routine.
        assertTrue(pct(waking, .5) in 1.0..10.0, "waking blocks per day")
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

    @Test fun loopsLapseRatherThanNag() {
        val (e, clock, store) = engine()
        val cfg = e.behaviour().loops
        val rnd = Random(13)
        val loops = Loops(store, clock, { cfg }, rnd)
        val hour = 3_600_000L
        val day = 24 * hour
        val t0 = clock.now()
        val kinds = listOf("event", "decision", "promise", "worry", "plan_together", "waiting_on")
        val dueTexts = listOf("tomorrow 3pm", "in 3 days", "sometime", "tonight", "this weekend")
        val burst = (cfg.maxOpenPerOwner + 2).coerceIn(1, 20)
        val arrivals = (0 until 40).groupBy { i ->
            if (i < burst) t0 else t0 + (1 + (i - burst) * 178 / (39 - burst)) * day + rnd.nextInt(12) * hour
        }
        val added = mutableMapOf<String, OpenLoop>()
        val checks = mutableMapOf<String, Int>()
        val grace = (cfg.lapseAfterDays * day + cfg.windowHours * hour).toLong() + day
        var lastDeadline = t0 + 180 * day
        var peakOpen = 0

        fun checkOpen(open: List<OpenLoop>) {
            for ((owner, records) in open.groupBy { it.owner }) {
                peakOpen = maxOf(peakOpen, records.size)
                assertTrue(records.size <= cfg.maxOpenPerOwner, "${records.size} open for $owner at ${clock.now()}")
            }
        }

        // Keep stepping after day 180 so the last arrivals have to meet their deadlines too.
        while (clock.now() <= lastDeadline + hour) {
            val now = clock.now()
            arrivals[now].orEmpty().forEach { i ->
                val loop = loops.add("user", "follow up on item $i", kinds[i % kinds.size], dueTexts[i % dueTexts.size],
                    importance = rnd.nextInt(1, 6))
                added[loop.id] = loop
                loop.dueAt?.let { lastDeadline = maxOf(lastDeadline, it + grace) }
                checkOpen(loops.open())
            }
            loops.dueFollowUp(now, emptyList())?.let { (loop, index) ->
                loops.markDone(loop.id, index, "in_reply", now)
                val count = checks.getOrDefault(loop.id, 0) + 1
                checks[loop.id] = count
                val limit = maxOf(cfg.maxChecks, added.getValue(loop.id).followUps.size)
                assertTrue(count <= limit && count <= 3, "${loop.id} (${loop.kind}) followed up $count times")
            }
            loops.lapse(now)
            checkOpen(loops.open())
            clock.advance(hour)
        }

        val final = loops.all().associateBy { it.id }
        val dated = added.values.filter { it.dueAt != null }
        line("loopsLapseRatherThanNag: ${added.size} loops, ${dated.size} dated, peak open $peakOpen, max follow-ups ${checks.values.maxOrNull()}")
        save()
        assertTrue(added.size == 40 && dated.isNotEmpty() && checks.isNotEmpty(), "the simulation must exercise real follow-ups")
        for (loop in added.values) {
            val record = final.getValue(loop.id)
            assertTrue(record.followUps.count { it.done && it.how == "in_reply" } == checks.getOrDefault(loop.id, 0),
                "${loop.id}: follow-ups were not recorded as in_reply")
            val due = loop.dueAt ?: continue
            val closed = record.closedAt
            assertTrue((record.state == "lapsed" || record.state == "done") && closed != null && closed <= due + grace,
                "${loop.id} (${loop.kind}): ${record.state}, closed at $closed, deadline ${due + grace}")
        }
    }

    @Test fun frictionNeverExceedsCap() {
        val hour = 3_600_000L
        val raiseAfter = repoBehaviour().life.friction.raiseAfterHours
        val results = listOf(UserSettings(web = false), UserSettings(web = false, frictionMildHours = 3.0,
            frictionMaxHours = (raiseAfter + 2.5).coerceIn(6.0, 72.0)))
            .map { settings ->
                val (e, clock, _) = engine(settings)
                val life = e.life
                val cfg = e.behaviour().life.friction
                val mild = (settings.frictionMildHours ?: cfg.mildHours).coerceIn(1.0, 24.0)
                val cap = (settings.frictionMaxHours ?: cfg.maxHours).coerceIn(6.0, 72.0).coerceAtLeast(mild)
                val rnd = Random(17)
                val starts = mutableMapOf<Long, Long>()
                val levels = mutableSetOf<Int>()
                var longest = 0.0
                var raised = 0

                fun sample(now: Long) {
                    val active = life.frictionNow(now) ?: return
                    levels += active.level
                    val source = active.sourceIds.single()
                    val age = (now - starts.getValue(source)) / hour.toDouble()
                    longest = maxOf(longest, age)
                    assertTrue(age <= cap + 1.0, "friction $source (level ${active.level}) stayed active for $age h; cap $cap h")
                }

                repeat(180 * 24) {
                    val now = clock.now()
                    sample(now)
                    when (rnd.nextInt(100)) {
                        in 0..4 -> {
                            val source = starts.size.toLong() + 1
                            starts[source] = now
                            life.applyFriction(rnd.nextInt(1, 3), "you broke promise $source", "none", listOf(source), now)
                        }
                        in 5..11 -> life.applyFriction(0, "", "partial", emptyList(), now)
                        in 12..18 -> life.applyFriction(0, "", "none", emptyList(), now) // brush-off
                    }
                    if (life.frictionToRaise(now) != null) {
                        life.markFrictionRaised(now)
                        raised++
                    }
                    sample(now)
                    clock.advance(hour)
                }
                repeat(cap.toInt() + 2) {
                    sample(clock.now())
                    clock.advance(hour)
                }
                assertTrue(life.frictionNow(clock.now()) == null, "friction survived the final quiet period")
                assertTrue(levels == setOf(1, 2) && raised > 0, "both levels and raised friction must be exercised")
                "cap $cap h: longest active ${f(longest)} h, raised $raised"
            }
        line("frictionNeverExceedsCap: 180 days per setting; ${results.joinToString("; ")}")
        save()
    }

    @Test fun closenessGrowthCapped() {
        val (e, clock, store) = engine(UserSettings(web = false, maxDailyCloseness = 0.003))
        e.saveCharacter(e.character().copy(stage = "early"))
        val evolution = Evolution(e)
        val cap = 0.003
        var largestGain = 0.0
        fun dimensions(b: Bond) = listOf(b.familiarity, b.trust, b.warmth, b.playfulness)

        repeat(180) { i ->
            val d = start.plusDays(i.toLong())
            val at = clock.at(d, LocalTime.of(20, 0))
            store.addMessage(Message(role = Role.USER, text = "I feel safe telling you this.", createdAt = at))
            store.addMessage(Message(role = Role.COMPANION, text = "I'm glad you told me.", createdAt = at + 60_000L))
            store.addMemory(Memory(text = "Something personal shared on $d", importance = 5, createdAt = at, source = Memory.SOURCE_CHAT))
            evolution.saveShared(SharedThing("ritual", "ritual", "Our evening check-in", firstOn = start.toString(),
                lastSeenOn = d.toString(), times = i + 1))
            clock.time = clock.at(d.plusDays(1), LocalTime.of(6, 0))
            val before = dimensions(evolution.bond())
            evolution.updateBond(d)
            val after = dimensions(evolution.bond())
            for ((dimension, value) in after.withIndex()) {
                val gain = value - before[dimension]
                largestGain = maxOf(largestGain, gain)
                assertTrue(value in 0.0..1.0, "$d: bond dimension $dimension was $value")
                assertTrue(gain <= cap + 1e-12, "$d: bond dimension $dimension gained $gain; cap $cap")
            }
        }
        line("closenessGrowthCapped: 180 positive days, largest daily dimension gain ${f(100 * largestGain)} percentage points")
        save()
        assertTrue(largestGain > 0.0, "the positive inputs must actually grow the bond")
    }

    // A8: the gates on writing first, over 90 days with a user who answers half the time.
    // Ninety simulated days can pass runTest's one-minute default on a slower machine.
    @Test fun outreachGatesOverThreeMonths() = runTest(timeout = 5.minutes) {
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

    // Item 11: whether a tapback is allowed varies by day (a jittered daily propensity, not a flat rate).
    @Test fun reactionRunsVaryByDay() {
        val (e, clock, _) = engine()
        val rate = repoBehaviour().voice.reactRate
        val read = ReadResult(situation = "news", tone = "normal")
        val daily = (0 until 60).map { day ->
            val d = start.plusDays(day.toLong())
            val allowed = (0 until 40).count { i ->
                val at = clock.at(d, LocalTime.of(9 + i % 13, (i * 7) % 60))
                e.reactAllowed(at, read, crisis = false, aiQuestion = false)
            }
            allowed / 40.0
        }
        val mean = daily.average()
        val sd = kotlin.math.sqrt(daily.sumOf { (it - mean) * (it - mean) } / daily.size)
        val distinct = daily.map { "%.3f".format(it) }.toSet().size
        val blocked = (0 until 200).count { i ->
            e.reactAllowed(clock.at(start, LocalTime.of(10, i % 60)), read, crisis = true, aiQuestion = false) ||
                e.reactAllowed(clock.at(start, LocalTime.of(11, i % 60)), read, crisis = false, aiQuestion = true)
        }
        line("== Reactions, 60 days x 40 exchanges ==")
        line("daily allowed rate mean ${f(mean)} sd ${f(sd)} min ${f(daily.min())} max ${f(daily.max())}; distinct days $distinct")
        save()
        assertTrue(distinct >= 5 && sd > 0.0, "the daily rate varies")
        assertTrue(mean in (rate * 0.5)..(rate * 1.5), "overall rate stays near the configured reactRate")
        assertTrue(daily.all { it <= 0.9 }, "never more than the 0.9 ceiling on a day")
        assertTrue(blocked == 0, "never in a crisis or a sincere AI question")
    }

    // Round 1, step 5: the values tags set take effect (reply pace, texting first, usual mood), over a simulated week.
    @Test fun tagEffectsOverAWeek() = runTest {
        val zc = FixedClock(0)
        val read = """{"wants":"chat","mood":"fine","tone":"light","situation":"banter","matters":1,"topics":[],"query":"","needs_reply":true,"sincere_ai_question":false,"crisis":false,"note":""}"""
        val plan = """{"threads":[],"ideas":[
          {"kind":"followup","topic":"how the bank interview went","why":"G had the bank interview today","matters":8,"timely":0.9,"best_at":"18:30","stale_after":"22:30","tone":"warm","thread":"","again":false},
          {"kind":"its_news","topic":"the bus driver singing old songs","why":"a funny moment from its commute","matters":4,"timely":0.6,"best_at":"09:00","stale_after":"14:00","tone":"light","thread":"","again":false},
          {"kind":"affection","topic":"nothing much","why":"filler","matters":0,"timely":0.0,"best_at":"20:00","stale_after":"22:00","tone":"light","thread":"","again":false}]}"""
        val client = FakeClient { _, msgs ->
            val sys = msgs.first().content
            val user = msgs.last().content
            when {
                sys.contains("You plan the day ahead for") -> plan
                user.contains("You are texting") -> {
                    val n = Regex("""(?m)^(\d+)\. At """).findAll(user).map { it.groupValues[1].toInt() }.maxOrNull() ?: 1
                    """{"drafts":[${(1..n).joinToString(",") { i -> """{"n":$i,"bubbles":["draft $i"]}""" }}]}"""
                }
                sys.contains("You read the newest") -> read
                sys.contains("check a draft text message") -> """{"ok":true}"""
                else -> """{"move":"reply","bubbles":["ok"]}"""
            }
        }
        fun engineFor(card: CharacterCard): Pair<CompanionEngine, FixedClock> {
            val clock = FixedClock(zc.at(start, LocalTime.of(6, 0)))
            val store = InMemoryStore()
            val b = repoBehaviour()
            val settings = UserSettings(slipOneIn = 0.0)
            val router = Router(client, store, { b }, { settings }, clock)
            val e = CompanionEngine(store, router, { b }, { settings }, clock, Random(11))
            e.saveCharacter(card)
            return e to clock
        }
        fun freeDelays(pace: String): List<Double> {
            val (e, _) = engineFor(CharacterCard(name = "Asha", userName = "G", city = "Pune", work = "architect", replyPace = pace))
            val out = mutableListOf<Double>()
            for (i in 0 until 7) {
                val d = start.plusDays(i.toLong())
                e.life.ensureDay(d)
                for (h in 0 until 24) for (m in 0..50 step 10) {
                    val t = zc.at(d, LocalTime.of(h, m))
                    val s = e.life.liveState(t)
                    if (s.availability == Availability.FREE) out += e.timing.noticeDelayMs(s, t, pace) / 60_000.0
                }
            }
            return out
        }
        suspend fun openings(textsFirst: String): Int {
            val (e, clock) = engineFor(CharacterCard(name = "Asha", userName = "G", city = "Pune", work = "architect", textsFirst = textsFirst))
            var n = 0
            for (i in 0 until 7) {
                val d = start.plusDays(i.toLong())
                clock.time = zc.at(d, LocalTime.of(7, 30))
                e.outreach.plan()
                n += e.outreach.pending().size
            }
            return n
        }
        val quick = freeDelays("quick"); val steady = freeDelays("steady"); val slow = freeDelays("slow")
        val rarely = openings("rarely"); val sometimes = openings("sometimes"); val often = openings("often")
        val (brightEngine, brightClock) = engineFor(CharacterCard(name = "Asha", userName = "G", city = "Pune", usualMood = "bright"))
        val t0 = zc.at(start, LocalTime.of(12, 0))
        brightClock.time = t0
        brightEngine.life.records.saveInnerState(InnerState(t0))
        brightClock.time = t0 + 3 * 86_400_000L
        val brightRest = brightEngine.feelings.current().baseline
        line("== Tags over a week: reply pace, texting first, usual mood ==")
        line("free notice delay (min) median: quick ${f(pct(quick, .5))}, steady ${f(pct(steady, .5))}, slow ${f(pct(slow, .5))}")
        line("openings planned in a week: rarely $rarely, sometimes $sometimes, often $often; bright baseline after 3 quiet days ${f(brightRest)}")
        save()
        assertTrue(pct(quick, .5) <= 0.6 * pct(steady, .5), "quick replies sooner")
        assertTrue(pct(slow, .5) >= 1.6 * pct(steady, .5), "slow replies later")
        assertTrue(rarely in 1..3, "rarely plans at most three a week")
        assertTrue(often > sometimes, "often plans more than sometimes")
        assertTrue(brightRest > 0.0 && brightRest < 0.24, "bright rests a little above zero, under the upbeat mark")
    }
}
