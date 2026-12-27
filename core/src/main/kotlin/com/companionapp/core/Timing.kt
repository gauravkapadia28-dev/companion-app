package com.companionapp.core

import java.time.DayOfWeek
import java.time.LocalTime
import java.time.ZonedDateTime
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.max
import kotlin.random.Random

enum class Availability(val line: String) {
    ASLEEP("asleep"),
    BUSY_AWAY("busy, phone away"),
    BUSY_NEARBY("busy, phone nearby"),
    WITH_PEOPLE("with people"),
    FREE("free"),
    IN_CONVERSATION("in a conversation with you"),
}

/** What it is doing at a moment, and until when. Phase 3 replaces the schedule with the day plan. */
data class LiveState(
    val availability: Availability,
    val activity: String,
    val until: Long?,
    /** Hours unknown, to check or undecided: say neither that they're there nor that they're free. */
    val open: Boolean = false,
)

object Schedule {
    private fun parse(t: String, fallback: LocalTime): LocalTime = runCatching { LocalTime.parse(t.trim()) }.getOrDefault(fallback)

    private fun days(spec: String): Set<DayOfWeek> = spec.split(',', ' ').mapNotNull { s ->
        val k = s.trim().take(3).lowercase()
        DayOfWeek.entries.firstOrNull { it.name.take(3).lowercase() == k }
    }.toSet()

    /** The state from sleep and work hours alone, before conversation is considered. */
    fun baseState(s: SimpleSchedule, at: ZonedDateTime): LiveState {
        val wake = parse(s.wake, LocalTime.of(7, 30))
        val sleep = parse(s.sleep, LocalTime.of(23, 45))
        val t = at.toLocalTime()
        val asleep = if (sleep.isAfter(wake)) (t >= sleep || t < wake) else (t >= sleep && t < wake)
        if (asleep) {
            var wakeAt = at.with(wake)
            if (!wakeAt.isAfter(at)) wakeAt = wakeAt.plusDays(1)
            return LiveState(Availability.ASLEEP, "asleep", wakeAt.toInstant().toEpochMilli())
        }
        val ws = parse(s.workStart, LocalTime.of(9, 30))
        val we = parse(s.workEnd, LocalTime.of(18, 30))
        if (s.workDays.isNotBlank() && at.dayOfWeek in days(s.workDays) && t >= ws && t < we) {
            val away = s.workPhone.trim().equals("away", ignoreCase = true)
            return LiveState(
                if (away) Availability.BUSY_AWAY else Availability.BUSY_NEARBY,
                "Regular commitment",
                at.with(we).toInstant().toEpochMilli(),
            )
        }
        var nextSleep = at.with(sleep)
        if (!nextSleep.isAfter(at)) nextSleep = nextSleep.plusDays(1)
        return LiveState(Availability.FREE, "free time", nextSleep.toInstant().toEpochMilli())
    }
}

/**
 * Round 4, A5b: the fallback read. It works the same block out from the routine alone (no plans, events or
 * store) that the live read would pick for [at], with exact block times, so a failed live read never falls
 * back to the plain seed's phantom weekday job. Blocks are expanded on the day their weekday label names;
 * yesterday's block is checked for an overnight tail.
 */
fun routineState(routine: Routine, at: ZonedDateTime, seedName: String, changes: List<OccurrenceChange> = emptyList()): LiveState? {
    val zone = at.zone
    val now = at.toInstant().toEpochMilli()
    val date = at.toLocalDate()
    fun parse(t: String): LocalTime? = runCatching { LocalTime.parse(t.trim().padStart(5, '0')) }.getOrNull()
    fun expansion(o: Occurrence, startDay: java.time.LocalDate): PlanBlock? {
        val b = o.block
        val seed = listOf("block", o.patternDate, o.index, o.usual.what, o.usual.start).joinToString("|") + "|" + seedName
        val rnd = Random(seed.hashCode().toLong() * 2654435761L)
        if (rnd.nextDouble() >= b.chance && !o.changed) return null
        val st = parse(b.start) ?: return null
        val en = parse(b.end) ?: return null
        val j = b.jitterMinutes.coerceAtLeast(0)
        val s0 = startDay.atTime(st).atZone(zone).toInstant().toEpochMilli()
        val e0 = (if (!en.isAfter(st)) startDay.plusDays(1) else startDay).atTime(en).atZone(zone).toInstant().toEpochMilli()
        var s = s0 + ((rnd.nextDouble() * 2 - 1) * j * 60_000).toLong()
        var e = e0 + ((rnd.nextDouble() * 2 - 1) * j * 60_000).toLong()
        if (e - s < 60_000L) e = s + 60_000L
        s -= s % 60_000L; e -= e % 60_000L
        val phone = b.phone.trim().lowercase().let { if (it in LifeEngine.PHONES) it else "nearby" }
        if (o.open) return PlanBlock(s, e, Occurrences.openLabel(listOf(o)), phone = "nearby", kind = Occurrences.OPEN)
        return PlanBlock(s, e, b.what, b.where, b.with, phone, b.kind, b.feel)
    }
    val all = listOf(date.minusDays(1), date, date.plusDays(1)).flatMap { day ->
        Occurrences.startingOn(day, routine, changes).mapNotNull { expansion(it, day) }
    }
    val cur = all.filter { now >= it.start && now < it.end }.minByOrNull { it.end }
    val nextMidnight = date.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()
    if (cur == null) {
        // No block covers this moment: the plan fills it with free time at home, until the next block
        // that changes the phone situation today, or today's midnight (the end of the planned local day).
        val nextNonFree = all.filter { it.start >= now && it.phone != "free" && it.start < nextMidnight }.minOfOrNull { it.start }
        val unplaced = Occurrences.startingOn(date, routine, changes).filter { o ->
            o.startUnknown && parse(o.block.end)?.let { at.toLocalTime() < it } ?: false
        }
        if (unplaced.isNotEmpty()) return LiveState(Availability.FREE, Occurrences.openLabel(unplaced),
            minOf(nextNonFree ?: nextMidnight, date.atTime(unplaced.minOf { checkNotNull(parse(it.block.end)) }).atZone(zone).toInstant().toEpochMilli()), open = true)
        return LiveState(Availability.FREE, "free time at home", nextNonFree ?: nextMidnight)
    }
    val avail = when (cur.phone) {
        "asleep" -> Availability.ASLEEP
        "away" -> Availability.BUSY_AWAY
        "people" -> Availability.WITH_PEOPLE
        "free" -> Availability.FREE
        else -> Availability.BUSY_NEARBY
    }
    var until = cur.end
    if (cur.phone == "free") {
        // Free time runs through the plan's free gaps up to the next block that changes the phone situation
        // today, or today's midnight, exactly as the planned day does.
        val nextNonFree = all.filter { it.start >= cur.end && it.phone != "free" && it.start < nextMidnight }.minOfOrNull { it.start }
        until = nextNonFree ?: nextMidnight
    } else {
        for (x in all.filter { it.start >= cur.end }.sortedBy { it.start }) {
            if (x.start <= until && x.phone == cur.phone) until = x.end else break
        }
    }
    return LiveState(avail, cur.what, until, open = cur.kind == Occurrences.OPEN)
}

/** When it notices a message and how long each bubble takes to type. All results in epoch ms. */
class TimingModel(private val cfg: () -> TimingConfig, private val rnd: Random) {

    /** A skewed draw between lo and hi with the given median (log-normal-ish, clamped). */
    fun skewed(lo: Double, median: Double, hi: Double): Double {
        require(lo.isFinite() && median.isFinite() && hi.isFinite() && lo > 0.0 && lo <= median && median <= hi) {
            "Expected finite bounds with 0 < lo <= median <= hi"
        }
        val u = rnd.nextDouble()
        val v = rnd.nextDouble()
        val z = kotlin.math.sqrt(-2.0 * ln(max(u, 1e-9))) * kotlin.math.cos(2 * Math.PI * v)
        val sigma = (ln(hi) - ln(lo)) / 4.0
        return exp(ln(median) + sigma * z).coerceIn(lo, hi)
    }

    private fun uniform(range: List<Double>) = range[0] + rnd.nextDouble() * (range.getOrElse(1) { range[0] } - range[0])

    /**
     * When it notices a message in [state]. [pace] is the card's reply pace (quick, steady, slow or patchy):
     * it scales only the notice and glance parts, never the wait until it wakes or a block's end.
     */
    fun noticeDelayMs(state: LiveState, now: Long, pace: String = "steady"): Long {
        val c = cfg()
        val seconds: Double = when (state.availability) {
            Availability.IN_CONVERSATION -> c.inConversationNotice.let { skewed(it[0], it[1], it[2]) * paceFactor(pace) }
            Availability.FREE -> c.freeNotice.let { skewed(it[0], it[1], it[2]) * paceFactor(pace) }
            Availability.BUSY_NEARBY -> nextGlance(c.busyNearbyGlanceMinutes, state, now, paceFactor(pace))
            Availability.WITH_PEOPLE -> nextGlance(c.withPeopleGlanceMinutes, state, now, paceFactor(pace))
            Availability.BUSY_AWAY -> nextGlance(c.busyAwayGlanceMinutes, state, now, paceFactor(pace))
            Availability.ASLEEP -> {
                val wake = state.until ?: (now + 8 * 3600_000L)
                (wake - now) / 1000.0 + uniform(c.wakeNoticeMinutes) * 60
            }
        }
        return (seconds * 1000).toLong().coerceAtLeast(500)
    }

    /** How the reply pace scales a notice or a glance: quick half, slow double, patchy a fresh draw (0.4 to 3, around 1). */
    private fun paceFactor(pace: String): Double = when (pace.trim().lowercase()) {
        "quick" -> 0.5
        "slow" -> 2.0
        "patchy" -> skewed(0.4, 1.0, 3.0)
        else -> 1.0
    }

    /** Time until its next glance at the phone, or the end of the block if that comes sooner. */
    private fun nextGlance(intervalMinutes: List<Double>, state: LiveState, now: Long, factor: Double): Double {
        val interval = uniform(intervalMinutes) * 60
        val glance = rnd.nextDouble() * interval * factor
        val untilEnd = state.until?.let { (it - now) / 1000.0 + 30 + rnd.nextDouble() * 240 }
        return if (untilEnd != null && untilEnd < glance) untilEnd else glance
    }

    fun readAndThinkMs(incomingChars: Int, heavy: Boolean): Long {
        val c = cfg()
        val read = c.readBaseSeconds + incomingChars / c.readCharsPerSecond
        val think = uniform(c.thinkSeconds) * if (heavy) c.heavyThinkFactor else 1.0
        return ((read + think) * 1000).toLong()
    }

    fun typingMs(text: String, wpmOverride: Double? = null): Long {
        val c = cfg()
        val words = max(1, text.trim().split(Regex("\\s+")).size)
        val wpm = wpmOverride ?: c.wordsPerMinute
        val jitter = 1.0 + (rnd.nextDouble() * 2 - 1) * c.typingJitter
        return (max(c.minTypingSeconds, words / wpm * 60.0 * jitter) * 1000).toLong()
    }

    fun betweenBubblesMs(): Long = (uniform(cfg().betweenBubblesSeconds) * 1000).toLong()
}
