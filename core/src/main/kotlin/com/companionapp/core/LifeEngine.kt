package com.companionapp.core

import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.util.Locale
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt
import kotlin.random.Random

data class LifeReport(val steps: List<String>, val errors: List<String>)

/**
 * Round 3, D3: a brush-off ("whatever", "get over it", "sorry lol") must never count as a full repair in
 * applyFriction, whatever the read model labeled it.
 */
object RepairCheck {
    private val brushOff = Regex(
        """\b(whatever|get over it|chill( out)?|calm down|move on|let it go|no big deal|it was (just )?a joke|""" +
            """you'?re (overreacting|too sensitive|being dramatic)|stop being (dramatic|sensitive)|""" +
            """sorry not sorry|lol sorry|sorry lol)\b""",
        RegexOption.IGNORE_CASE,
    )

    fun isBrushOff(text: String): Boolean = brushOff.containsMatchIn(text)
}

/**
 * Its life (design doc, "What its days are made of" and "Its mood and energy"). Code does almost
 * all of it: it expands the weekly routine into each day's plan, draws the day's events from the
 * tables, guesses the weather from the climate profile, and keeps the four mood numbers. Models are
 * called once a night, to write yesterday's diary and give today's plan its detail and move a
 * storyline or two on, plus once ever for a place's climate and once a year for the festivals.
 */
class LifeEngine(
    private val store: Store,
    private val router: Router,
    private val behaviour: () -> Behaviour,
    private val settings: () -> UserSettings,
    private val clock: Clock,
    private val feelingsFriction: () -> FrictionTuning? = { null },
    private val character: () -> CharacterCard,
) {
    val records = LifeRecords(store)
    private val illnessDraws = IllnessDrawMarkers(store)
    var onNightlyDone: (Long) -> Unit = {}
    private val mutex = Mutex()
    private fun cfg() = behaviour().life

    // ---- dates and times ----

    fun dateOf(at: Long): LocalDate = clock.zoned(at).toLocalDate()
    private fun time(s: String, fallback: LocalTime = LocalTime.NOON): LocalTime =
        runCatching { LocalTime.parse(s.trim().padStart(5, '0')) }.getOrDefault(fallback)
    private fun at(d: LocalDate, t: LocalTime): Long = clock.at(d, t)
    private val hhmm = DateTimeFormatter.ofPattern("HH:mm")
    fun hm(at: Long): String = clock.zoned(at).format(hhmm)
    private fun dayKey(d: LocalDate) = d.dayOfWeek.getDisplayName(TextStyle.SHORT, Locale.ENGLISH)

    private fun seeded(vararg parts: Any): Random =
        Random((parts.joinToString("|") + "|" + character().name).hashCode().toLong() * 2654435761L)

    // ---- routine ----

    fun routine(): Routine = records.withUsedBlockIds(records.routine()?.takeIf { it.blocks.isNotEmpty() } ?: defaultRoutine(character().schedule))
    fun hasOwnRoutine() = records.routine()?.blocks?.isNotEmpty() == true

    /**
     * Round 4, A5b: translate the old sleep convention once. Before this pass a sleep block whose start was
     * before noon was expanded on the following day, so its stored weekday label named the evening before.
     * Each such legacy block's days move forward one day, preserving the times it actually had; the marker
     * stops this from running twice, and every block saved after this pass keeps its own labels (an explicit
     * Saturday 03:00 sleep stays Saturday).
     */
    internal fun translateLegacySleepOnce(): Boolean {
        if (store.get(KEY_SLEEP_TRANSLATED) != null) return false
        val current = records.routine()
        if (current == null) {
            store.put(KEY_SLEEP_TRANSLATED, "1")
            return false
        }
        var changed = false
        val blocks = current.blocks.map { b ->
            val st = minutesOf(b.start)
            val spec = b.days.trim()
            val ds = days(spec)
            // Only blocks from before persistent IDs used the old convention.
            if (b.id.isBlank() && isSleepBlock(b) && st != null && st < 12 * 60 && spec.lowercase(Locale.ROOT) !in setOf("", "all") && ds.size < 7) {
                changed = true
                b.copy(days = dayLabel(ds.map { it.plus(1) }.toSet()))
            } else b
        }
        if (changed) records.saveRoutine(current.copy(blocks = blocks))
        store.put(KEY_SLEEP_TRANSLATED, "1")
        return changed
    }

    // ---- usual hours ----

    /** The week, routine and one-off changes as saved. A week read from an older card keeps its old picks until it's saved. */
    fun timetable(): Timetable {
        val card = character()
        val draft = RoutinePlanner.start(routine(), WeekLinks.read(store))
        return Timetable(WeekLegacy.preview(card, behaviour().weekContent, behaviour().options), draft.routine, draft.links, records.occurrences())
    }

    /** True when an event could only have happened at work, so it goes when the shift does. */
    internal fun onlyAtWork(e: LifeEvent): Boolean =
        e.block == null && cfg().events.flatMap { it.items }.any { it.text == e.text && it.during == listOf("work") }

    /** Set by the engine: writes the routine (when there is one) and the schedule seed as one change you can undo. */
    var onWriteHours: (Routine?, SimpleSchedule, String) -> Unit = { _, _, _ -> }

    /** A blank-kind block whose phone is "asleep" is a sleep block too. */
    private fun isSleepBlock(b: RoutineBlock) = b.kind == "sleep" || (b.kind.isBlank() && normPhone(b.phone) == "asleep")
    private fun dayLabel(s: Set<DayOfWeek>): String =
        DayOfWeek.entries.filter { it in s }.joinToString(",") { it.getDisplayName(TextStyle.SHORT, Locale.ENGLISH) }
    private fun minutesOf(s: String): Int? =
        runCatching { LocalTime.parse(s.trim().padStart(5, '0')) }.getOrNull()?.let { it.hour * 60 + it.minute }
    private fun clockTime(m: Int): String = "%02d:%02d".format(((m / 60) % 24 + 24) % 24, ((m % 60) + 60) % 60)

    /** How long a block lasts as written ("23:45" to "07:30" is 7 h 45). */
    private fun spanOf(start: String, end: String): Int? {
        val s = minutesOf(start) ?: return null
        val e = minutesOf(end) ?: return null
        return if (e <= s) e + 1440 - s else e - s
    }

    private fun seedGroup(seed: SimpleSchedule) = UsualHours(days = ALL_DAYS, wake = seed.wake, sleep = seed.sleep,
        workDays = if (seed.workDays.isBlank()) "" else dayLabel(days(seed.workDays)),
        workStart = seed.workStart, workEnd = seed.workEnd, workPhone = normPhone(seed.workPhone))

    /**
     * Round 4, A-D2: applies a reviewed Routine and hours Save in one step: the routine, its activity links,
     * then replanning today and upcoming days. Nothing is written before this is called.
     */
    fun applySchedule(routine: Routine, links: WeekLinks): Boolean = synchronized(this) {
        records.saveRoutine(routine)
        WeekLinks.write(store, links)
        replanFrom(dateOf(clock.now()))
        true
    }

    /**
     * Its usual hours, read from the routine itself. One group per set of days its sleep blocks cover, with
     * the work blocks attached to the group whose days they fit inside. With no routine yet, or none with a
     * sleep or work block, the simple schedule seed stands in.
     */
    fun usualHours(): List<UsualHours> = usualHoursIn(records.routine()?.takeIf { it.blocks.isNotEmpty() }, character().schedule)

    private fun usualHoursIn(routine: Routine?, seed: SimpleSchedule): List<UsualHours> {
        val fallback = seedGroup(seed)
        if (routine == null) return listOf(fallback)
        // Shifts that ended, start later or stand for one date aren't their usual hours.
        val usual = routine.blocks.filter { Occurrences.isUsual(it, dateOf(clock.now())) }
        val sleeps = usual.filter { isSleepBlock(it) }
        val works = usual.filter { it.kind == "work" && it.start.isNotBlank() }
        if (sleeps.isEmpty() && works.isEmpty()) return listOf(fallback)
        val groups = mutableListOf<UsualHours>()
        sleeps.groupBy { dayLabel(days(it.days)) }.forEach { (label, blocks) ->
            val best = blocks.maxByOrNull { spanOf(it.start, it.end) ?: 0 }!!
            groups += UsualHours(days = label, wake = best.end, sleep = best.start)
        }
        // With no sleep block at all, the seed's hours stand in for the sleep, for every day.
        if (groups.isEmpty()) groups += UsualHours(days = ALL_DAYS, wake = seed.wake, sleep = seed.sleep)
        works.groupBy { dayLabel(days(it.days)) }.forEach { (label, blocks) ->
            val best = blocks.maxByOrNull { spanOf(it.start, it.end) ?: 0 }!!
            val wDays = days(label)
            val free = groups.indices.filter { groups[it].workDays.isBlank() }
            val pick = free.firstOrNull { days(groups[it].days) == wDays }
                ?: free.filter { days(groups[it].days).containsAll(wDays) }.minByOrNull { days(groups[it].days).size }
            if (pick != null) groups[pick] = groups[pick].copy(workDays = label, workStart = best.start,
                workEnd = best.end, workPhone = normPhone(best.phone))
            else groups += UsualHours(days = label, wake = seed.wake, sleep = seed.sleep, workDays = label,
                workStart = best.start, workEnd = best.end, workPhone = normPhone(best.phone))
        }
        return groups
    }

    /** Where it is on a date: a stay's place, or the city of its home that day. Blank when that isn't settled. */
    fun placeOn(d: LocalDate): String = awayOn(d)?.place ?: Homes.cityOn(character(), d)
    fun awayOn(d: LocalDate): LocationPeriod? = records.places().filter {
        runCatching { !d.isBefore(LocalDate.parse(it.start)) && !d.isAfter(LocalDate.parse(it.end)) }.getOrDefault(false)
    }.maxByOrNull { it.start }

    fun illnessOn(d: LocalDate): Illness? = records.illnesses().firstOrNull {
        runCatching { !d.isBefore(LocalDate.parse(it.start)) && !d.isAfter(LocalDate.parse(it.end)) }.getOrDefault(false)
    }

    private fun days(spec: String): Set<DayOfWeek> = spec.split(',', ' ').mapNotNull { s ->
        val k = s.trim().take(3).lowercase()
        if (k == "all" || k == "dai") null else DayOfWeek.entries.firstOrNull { it.name.take(3).lowercase() == k }
    }.toSet().ifEmpty { DayOfWeek.entries.toSet() }

    /** The result of planning one usual-hours edit: the write to make, or the block it clashes with. */
    private sealed class HoursPlan {
        data class Ok(val routine: Routine?, val seed: SimpleSchedule, val line: String) : HoursPlan()
        data class Clash(val what: String) : HoursPlan()
        data class Invalid(val reason: String) : HoursPlan()
    }

    /**
     * Writes the usual hours. Changes the routine's own sleep and work blocks for the group's days (adding one
     * when the routine has none at all), moves the morning block that began at the old wake time to the new one
     * and trims it to fit, copies the main group into the simple schedule seed so the fallback agrees, then
     * replans from today. With no routine yet it edits the seed only. The write goes through Evolution's Tx so
     * History lists it and Undo restores it. A clash changes nothing and returns [HoursResult.Clash].
     */
    fun setUsualHours(group: UsualHours): HoursResult = synchronized(this) {
        val seed = character().schedule
        val current = records.routine()?.takeIf { it.blocks.isNotEmpty() }
        when (val p = planUsualHours(group, current, seed)) {
            is HoursPlan.Clash -> HoursResult.Clash(p.what)
            is HoursPlan.Invalid -> HoursResult.Invalid(p.reason)
            is HoursPlan.Ok -> {
                if (p.routine != null || p.seed != seed) {
                    onWriteHours(p.routine, p.seed, p.line)
                    replanFrom(dateOf(clock.now()))
                }
                HoursResult.Ok
            }
        }
    }

    /** Works out what editing [group] would write, changing nothing. */
    private fun planUsualHours(group: UsualHours, current: Routine?, seed: SimpleSchedule): HoursPlan {
        val gDays = days(group.days)
        val wake = minutesOf(group.wake) ?: minutesOf(seed.wake) ?: 7 * 60 + 30
        val sleep = minutesOf(group.sleep) ?: minutesOf(seed.sleep) ?: 23 * 60 + 45
        val workDays = group.workDays.trim().takeIf { it.isNotBlank() }?.let { days(it) }
        val workStart = minutesOf(group.workStart)
        val workEnd = minutesOf(group.workEnd)
        val workPhone = group.workPhone.trim().lowercase().takeIf { it == "away" || it == "nearby" }
        val line = "Usual hours: wakes ${clockTime(wake)}, asleep by ${clockTime(sleep)}"

        // Round 4, A5b: unreadable or equal times are rejected by name, never silently replaced by the seed.
        fun bad(t: String) = t.isNotBlank() && minutesOf(t) == null
        if (bad(group.wake)) return HoursPlan.Invalid("Wake time should look like 07:30.")
        if (bad(group.sleep)) return HoursPlan.Invalid("Sleep time should look like 07:30.")
        minutesOf(group.wake)?.let { w -> minutesOf(group.sleep)?.let { s ->
            if (w == s) return HoursPlan.Invalid("Wake and sleep can't be the same time.")
        } }
        if (workDays != null) {
            if (bad(group.workStart)) return HoursPlan.Invalid("Work start should look like 09:30.")
            if (bad(group.workEnd)) return HoursPlan.Invalid("Work end should look like 18:30.")
            val ws0 = minutesOf(group.workStart); val we0 = minutesOf(group.workEnd)
            if (ws0 != null && we0 != null && ws0 == we0) return HoursPlan.Invalid("Work start and end can't be the same time.")
        }

        if (current == null) {
            // No routine yet: the seed is the hours.
            val newSeed = seed.copy(wake = clockTime(wake), sleep = clockTime(sleep),
                workDays = workDays?.let { dayLabel(it) } ?: seed.workDays,
                workStart = workStart?.let { clockTime(it) } ?: seed.workStart,
                workEnd = workEnd?.let { clockTime(it) } ?: seed.workEnd,
                workPhone = workPhone ?: seed.workPhone)
            // Writing is done by setUsualHours from the plan this returns.
            return HoursPlan.Ok(null, newSeed, line)
        }

        val blocks = current.blocks.toMutableList()
        val changed = mutableSetOf<Int>()
        val today = dateOf(clock.now())
        fun usual(b: RoutineBlock) = Occurrences.isUsual(b, today)

        // Its sleep for those days: update it, or add one when the routine has no sleep block at all.
        var oldWake: Int? = null
        var sleepMatched = false
        for (i in blocks.indices) {
            val b = blocks[i]
            if (!isSleepBlock(b) || !usual(b) || days(b.days) != gDays) continue
            sleepMatched = true
            if (oldWake == null) oldWake = minutesOf(b.end)
            blocks[i] = b.copy(start = clockTime(sleep), end = clockTime(wake), kind = "sleep", jitterMinutes = 0)
            changed += i
        }
        if (!sleepMatched && blocks.none { isSleepBlock(it) && usual(it) }) {
            blocks += RoutineBlock(days = dayLabel(gDays), start = clockTime(sleep), end = clockTime(wake),
                what = "asleep", where = "home", phone = "asleep", kind = "sleep", jitterMinutes = 0)
            changed += blocks.lastIndex
        }

        // Its work for those days: update it, or add one when the routine has no work block at all.
        if (workDays != null) {
            var workMatched = false
            for (i in blocks.indices) {
                val b = blocks[i]
                if (b.kind != "work" || !usual(b) || days(b.days) != workDays) continue
                workMatched = true
                blocks[i] = b.copy(start = workStart?.let { clockTime(it) } ?: b.start,
                    end = workEnd?.let { clockTime(it) } ?: b.end, phone = workPhone ?: normPhone(b.phone), jitterMinutes = 0)
                changed += i
            }
            if (!workMatched && blocks.none { it.kind == "work" && usual(it) } && workStart != null && workEnd != null) {
                blocks += RoutineBlock(days = dayLabel(workDays), start = clockTime(workStart), end = clockTime(workEnd),
                    what = "at work", where = "work", phone = workPhone ?: "nearby", kind = "work", jitterMinutes = 0)
                changed += blocks.lastIndex
            }
        }

        // The morning block that began at the old wake time moves with the new one, trimmed to the next block.
        val from = oldWake ?: minutesOf(seed.wake) ?: 7 * 60 + 30
        val moved = mutableSetOf<Int>()
        for (i in blocks.indices) {
            val b = blocks[i]
            if (b.kind != "morning" || !usual(b) || minutesOf(b.start) != from || days(b.days).none { it in gDays }) continue
            val len = spanOf(b.start, b.end) ?: continue
            var end = wake + len
            val next = blocks.indices.filter { j -> j != i && usual(blocks[j]) && days(blocks[j].days).any { it in gDays } }
                .map { j -> j to minutesOf(blocks[j].start) }
                .filter { (_, at) -> at != null && at >= wake }
                .minByOrNull { it.second!! }
            if (next != null) {
                if (next.second!! <= wake) return HoursPlan.Clash(blocks[next.first].what)
                if (end > next.second!!) end = next.second!!
            }
            if (end <= wake) return HoursPlan.Clash(b.what)
            blocks[i] = b.copy(start = clockTime(wake), end = clockTime(end))
            changed += i
            moved += i
        }

        // Nothing may overlap: check every touched block against the others on the days they share.
        fun interval(b: RoutineBlock): Pair<Int, Int>? {
            val s = minutesOf(b.start) ?: return null
            val e = minutesOf(b.end) ?: return null
            return s to (if (e <= s) e + 1440 else e)
        }
        // A moved morning block is checked first and is never itself named: the clash is the block it runs into.
        fun shiftedDay(d: DayOfWeek, by: Int): DayOfWeek = DayOfWeek.of(((d.value - 1 + by) % 7 + 7) % 7 + 1)
        fun overlaps(a: Pair<Int, Int>, b: Pair<Int, Int>, aDays: Set<DayOfWeek>, bDays: Set<DayOfWeek>): Boolean =
            listOf(0, 1440, -1440).any { shift ->
                val aligned = when (shift) {
                    0 -> aDays.any { it in bDays }
                    1440 -> aDays.any { shiftedDay(it, 1) in bDays }
                    else -> aDays.any { shiftedDay(it, -1) in bDays }
                }
                aligned && a.first < b.second + shift && b.first + shift < a.second
            }
        // Configured legacy hours are preserved: a pair that already overlapped before this edit is not
        // treated as a new clash, so an old routine can still be edited one field at a time (A5b).
        val old = current.blocks
        fun alreadyOverlapped(i: Int, j: Int): Boolean {
            if (i >= old.size || j >= old.size) return false
            val oa = interval(old[i]) ?: return false
            val ob = interval(old[j]) ?: return false
            return overlaps(oa, ob, days(old[i].days), days(old[j].days))
        }
        for (i in moved + (changed - moved)) {
            val a = interval(blocks[i]) ?: continue
            val aDays = days(blocks[i].days)
            for (j in blocks.indices) {
                if (j == i || j in moved || Occurrences.isExtra(blocks[j]) || Occurrences.ended(blocks[j], today)) continue
                val other = blocks[j]
                val b = interval(other) ?: continue
                val bDays = days(other.days)
                // A block past midnight (sleep from 23:45 to 09:30, a night shift) runs into the next
                // morning's blocks too, so the day labels are aligned with each shift (A5b).
                if (!alreadyOverlapped(i, j) && overlaps(a, b, aDays, bDays)) return HoursPlan.Clash(other.what)
            }
        }

        // Every saved block gets a persistent ID so an activity's hours link survives edits (A5b).
        val routine = WeekRoutine.ensureIds(records.withUsedBlockIds(current.copy(blocks = blocks)))
        val groups = usualHoursIn(routine, seed)
        val main = groups.firstOrNull { it.workDays.isNotBlank() } ?: groups.first()
        val newSeed = seed.copy(wake = main.wake, sleep = main.sleep,
            workDays = main.workDays.ifBlank { seed.workDays },
            workStart = main.workStart.ifBlank { seed.workStart },
            workEnd = main.workEnd.ifBlank { seed.workEnd },
            workPhone = main.workPhone.ifBlank { seed.workPhone })
        return HoursPlan.Ok(routine, newSeed, line)
    }

    /**
     * The routine and seed after a tag pick's usual-hours change, without writing anything: a sleep shift
     * moves every usual-hours group that many minutes, and phoneAway sets the phone away on the blocks it
     * names (evening: blocks starting after 20:00; random: evening and commute blocks, about a third of them).
     * Returns the lines Check what this changes shows. Null when the tag moves no hours. When a shift would
     * run into another block, [TagRoutinePlan.clash] names it and nothing about the hours is changed.
     */
    fun tagRoutinePlan(changes: TagSetChanges): TagRoutinePlan? {
        val shift = changes.sleepShift
        val away = changes.phoneAway
        if ((shift == null || shift == 0) && away == null) return null
        val seed0 = character().schedule
        val routine0 = records.routine()?.takeIf { it.blocks.isNotEmpty() }
        var routine = routine0
        var seed = seed0
        val lines = mutableListOf<String>()
        if (shift != null && shift != 0) {
            for (g in usualHours()) {
                val moved = g.shifted(shift)
                when (val p = planUsualHours(moved, routine, seed)) {
                    is HoursPlan.Clash -> {
                        val note = "Usual hours left as they are: the shift would run into \"${p.what}\"."
                        return TagRoutinePlan(routine = null, seed = seed0, lines = listOf(note), clash = p.what)
                    }
                    is HoursPlan.Invalid -> {
                        val note = "Usual hours left as they are: ${p.reason}"
                        return TagRoutinePlan(routine = null, seed = seed0, lines = listOf(note), clash = p.reason)
                    }
                    is HoursPlan.Ok -> {
                        routine = p.routine
                        seed = p.seed
                        lines += "Usual hours (${g.days}): wakes ${TheirPage.clockWord(g.wake)} \u2192 ${TheirPage.clockWord(moved.wake)}, " +
                            "asleep by ${TheirPage.clockWord(g.sleep)} \u2192 ${TheirPage.clockWord(moved.sleep)} (${TagText.shiftWord(shift)})"
                    }
                }
            }
        }
        if (away != null) {
            val before = routine
            if (before != null) {
                val blocks = before.blocks.map { b ->
                    if (Occurrences.isUsual(b, dateOf(clock.now())) && awayBlock(b, away)) b.copy(phone = "away") else b
                }
                val after = before.copy(blocks = blocks)
                if (after != before) {
                    val n = blocks.indices.count { blocks[it] != before.blocks[it] }
                    routine = after
                    lines += when (away) {
                        "evening" -> "Usual hours: phone away in the evenings ($n block${if (n == 1) "" else "s"})"
                        else -> "Usual hours: phone away on some evenings and commutes ($n block${if (n == 1) "" else "s"})"
                    }
                }
            } else {
                lines += "Usual hours: the phone rule applies once its weekly routine is drafted."
            }
        }
        if (routine == routine0 && seed == seed0 && lines.isEmpty()) return null
        return TagRoutinePlan(if (routine != routine0) routine else null, seed, lines)
    }

    private fun isEveningBlock(b: RoutineBlock) =
        b.kind == "evening" || (minutesOf(b.start)?.let { it >= 20 * 60 } == true)

    private fun awayBlock(b: RoutineBlock, mode: String): Boolean {
        if (isSleepBlock(b) || normPhone(b.phone) == "asleep") return false
        return when (mode) {
            "evening" -> isEveningBlock(b)
            "random" -> (isEveningBlock(b) || b.kind == "commute") &&
                Random(b.what.hashCode() * 31 + b.start.hashCode()).nextDouble() < 0.3
            else -> false
        }
    }

        /**
     * Round 4, A5b: expands one routine block on [startDay], the day its weekday label names (weekday labels
     * mean the day a commitment starts). A sleep block whose start is before noon stays on that day: an
     * explicit Saturday 03:00 sleep is Saturday 03:00 to 10:00, never advanced to Sunday. A block that runs
     * past midnight keeps its whole span here; [codePlan] splits its tail into the next local date.
     */
    private fun blockOn(o: Occurrence): PlanBlock? {
        val b = o.block
        val startDay = o.date
        if (b.start.isBlank()) return null
        val rnd = seeded("block", o.patternDate, o.index, o.usual.what, o.usual.start)
        if (rnd.nextDouble() >= b.chance && !o.changed) return null
        val st = time(b.start)
        val en = time(b.end)
        // Round 4, A5b: saved persistent blocks (blk_n) are exact commitments: zero jitter.
        val persistent = b.id.isNotBlank() && b.id.startsWith("blk_") && b.id.removePrefix("blk_").all { it.isDigit() }
        val j = if (persistent) 0 else b.jitterMinutes.coerceAtLeast(0)
        var s = at(startDay, st) + ((rnd.nextDouble() * 2 - 1) * j * 60_000).toLong()
        var e = at(if (!en.isAfter(st)) startDay.plusDays(1) else startDay, en) + ((rnd.nextDouble() * 2 - 1) * j * 60_000).toLong()
        if (e - s < 60_000L) e = s + 60_000L
        s -= s % 60_000L; e -= e % 60_000L
        if (o.open) return PlanBlock(s, e, Occurrences.openLabel(listOf(o)), phone = "nearby", kind = Occurrences.OPEN)
        return PlanBlock(s, e, b.what, b.where, b.with, normPhone(b.phone), b.kind, b.feel)
    }

    /** Visits nobody can place, with any that share time joined into one stretch. */
    private fun openBlocks(visits: List<Occurrence>): List<PlanBlock> {
        val out = mutableListOf<Pair<PlanBlock, List<Occurrence>>>()
        for ((b, o) in visits.mapNotNull { o -> blockOn(o)?.let { it to o } }.sortedBy { it.first.start }) {
            val last = out.lastOrNull()
            if (last == null || last.first.end <= b.start) out += b to listOf(o)
            else (last.second + o).let { all ->
                out[out.lastIndex] = last.first.copy(end = max(last.first.end, b.end), what = Occurrences.openLabel(all)) to all
            }
        }
        return out.map { it.first }
    }

    /** With only an end known, the time before it is open; whatever else they do that day is painted over it. */
    private fun untilBlocks(visits: List<Occurrence>, from: Long): List<PlanBlock> = visits.mapNotNull { o ->
        val en = Occurrences.time(o.block.end) ?: return@mapNotNull null
        val end = at(if (en.hour < 5) o.date.plusDays(1) else o.date, en)
        if (end - from < 60_000L) null
        else PlanBlock(from, end, Occurrences.openLabel(listOf(o)), phone = "free", kind = Occurrences.OPEN)
    }

    private fun normPhone(p: String) = p.trim().lowercase().let { if (it in PHONES) it else "nearby" }

    /** Paints [b] over the timeline: whatever it overlaps is cut back or split around it. */
    private fun paint(timeline: MutableList<PlanBlock>, b: PlanBlock) {
        val out = mutableListOf<PlanBlock>()
        for (x in timeline) {
            if (x.end <= b.start || x.start >= b.end) { out += x; continue }
            if (x.start < b.start) out += x.copy(end = b.start)
            if (x.end > b.end) out += x.copy(start = b.end)
        }
        out += b
        timeline.clear()
        timeline += out.filter { it.end - it.start >= 60_000L }.sortedBy { it.start }
    }

    /** Its bedtime block that starts on [d] (which ends the next morning). */
    fun sleepBlockOn(d: LocalDate, r: Routine = routine()): PlanBlock? {
        records.plan(d.toString())?.blocks?.lastOrNull { it.kind == "sleep" }?.let { return it }
        return Occurrences.startingOn(d, r, records.occurrences()).filter { it.block.kind == "sleep" }
            .firstNotNullOfOrNull { blockOn(it) }
    }

    /**
     * The plan worked out in code from the routine, a trip, an illness. No model, no events yet.
     * Round 4, A5b: a local date runs from midnight to midnight. Blocks that start today keep their whole
     * span; blocks that started yesterday and run past midnight contribute their early-hours tail to today,
     * so an overnight shift is never dropped or clipped at midnight. Only an evening sleep closes the day;
     * an explicit early-hours sleep (Saturday 03:00 to 10:00) stays where it was written.
     */
    fun codePlan(d: LocalDate): DayPlan {
        val r = routine()
        val away = awayOn(d)
        val ill = illnessOn(d)
        val dayStart = at(d, LocalTime.of(0, 0))
        val nextStart = at(d.plusDays(1), LocalTime.of(0, 0))
        val yesterday = d.minusDays(1)
        val changes = records.occurrences()
        val yesterdays = Occurrences.startingOn(yesterday, r, changes)
        val awayBefore = awayOn(yesterday)
        // Its routine pauses while it's away; its sleep and what it can do anywhere carry on.
        val visits = Occurrences.startingOn(d, r, changes).filter { away == null || isSleepBlock(it.block) || it.block.anywhere }
        // A visit missed because of a trip is missed whole: being back by midnight doesn't bring its tail back.
        val late = yesterdays.filter { ((away == null && awayBefore == null) || it.block.anywhere) && !isSleepBlock(it.block) }
        val morningSleepEnd = yesterdays.filter { isSleepBlock(it.block) && !it.open }.mapNotNull { blockOn(it) }
            .filter { it.start < dayStart && it.end > dayStart }.maxOfOrNull { it.end }
        val wake = morningSleepEnd ?: dayStart
        // What paints over what: unknown starts, then drafted blocks, then hours nobody can rely on, then saved ones.
        val anyOpen = (visits + late).any { it.open && !it.startUnknown }
        fun rank(o: Occurrence) = when {
            o.usual.id.isBlank() -> 1
            anyOpen && isSleepBlock(o.block) -> 1
            else -> 3
        }
        val today = visits.filter { !it.open }.mapNotNull { o -> blockOn(o)?.let { it to rank(o) } } +
            openBlocks(visits.filter { it.open }).map { it to 2 } +
            untilBlocks(visits.filter { it.startUnknown }, wake).map { it to 0 }
        val tails = (late.filter { !it.open }.mapNotNull { o -> blockOn(o)?.let { it to rank(o) } } +
            openBlocks(late.filter { it.open }).map { it to 2 })
            .filter { it.first.start < dayStart && it.first.end > dayStart }
            .map { it.first.copy(start = dayStart) to it.second }
        val awayBlocks = if (away == null) emptyList() else {
            val withPeople = Regex("family|wedding|friend|cousin|parents|home", RegexOption.IGNORE_CASE).containsMatchIn(away.reason)
            val noon = at(d, LocalTime.of(18, 0))
            listOf(
                PlanBlock(wake, wake + 90 * 60_000L, "slow morning in ${away.place}", away.place, phone = "free", kind = "morning"),
                PlanBlock(wake + 90 * 60_000L, noon, if (away.reason.isNotBlank()) away.reason else "out and about in ${away.place}",
                    away.place, phone = if (withPeople) "people" else "nearby", kind = "away"),
                PlanBlock(noon, at(d, LocalTime.of(22, 0)), "evening in ${away.place}", away.place,
                    phone = if (withPeople) "people" else "free", kind = "evening"),
            )
        }
        val tl = mutableListOf<PlanBlock>()
        // Longer blocks first, so a lunch paints over the working day it sits inside. Round 4, A5b:
        // generated/legacy blocks paint first and blocks the owner set (persistent ids) paint last, so
        // auto-filled lunch, commute or jitter can never clip a session the owner set.
        (today + tails + awayBlocks.map { it to 1 })
            .sortedWith(compareBy<Pair<PlanBlock, Int>> { it.second }.thenByDescending { it.first.end - it.first.start })
            .forEach { paint(tl, it.first) }
        // Tonight's sleep starts in the evening and closes the day whole (its morning tail is tomorrow's).
        val tonight = tl.filter { it.kind == "sleep" && it.start >= at(d, LocalTime.of(12, 0)) }.maxByOrNull { it.start }
        val dayEnd = tonight?.start ?: nextStart
        val kept = tl.mapNotNull { b ->
            when {
                tonight != null && b.kind == "sleep" && b.start == tonight.start && b.what == tonight.what -> b
                b.start >= dayEnd -> null
                else -> {
                    val s = if (b.start < wake) b.start else max(b.start, wake)
                    // A block that crosses midnight keeps its whole span when no evening sleep closes the
                    // day; only the bedtime block trims a block that runs into it.
                    val e = if (tonight == null) b.end else min(b.end, dayEnd)
                    if (e - s >= 60_000L) b.copy(start = s, end = e) else null
                }
            }
        }.sortedBy { it.start }
        // Fill the awake gaps with free time at home (or wherever it is). A block before wake is kept as is.
        val filled = mutableListOf<PlanBlock>()
        var t = wake
        for (b in kept.filter { it.start < wake }) { filled += b; t = max(t, b.end) }
        for (b in kept.filter { it.start >= wake }) {
            if (b.start - t >= 10 * 60_000L) filled += free(t, b.start, away?.place)
            filled += b
            t = max(t, b.end)
        }
        if (t < dayEnd && tonight == null) filled += free(t, dayEnd, away?.place)
        var blocks = filled.sortedBy { it.start }
        if (ill != null) {
            val dayOf = (d.toEpochDay() - LocalDate.parse(ill.start).toEpochDay()).toInt()
            val illCfg = cfg().illness
            blocks = blocks.map { b ->
                when {
                    // Round 4, A5b: an illness shows the exception as resting/unavailable; it never turns an
                    // in-person shift into remote work, and the routine's next normal shift is untouched.
                    b.kind == "work" && dayOf <= 1 -> b.copy(what = illCfg.workBlockLabel, where = "home", phone = illCfg.restPhone, kind = "home")
                    b.kind in setOf("exercise", "social") -> b.copy(what = illCfg.workBlockLabel, where = "home", phone = illCfg.restPhone, kind = "home")
                    else -> b
                }
            }
        }
        return DayPlan(d.toString(), blocks, "routine", away?.place ?: "")
    }

    private fun free(s: Long, e: Long, place: String?) =
        PlanBlock(s, e, if (place == null) "free time at home" else "free time", place ?: "home", phone = "free", kind = "home")

    /** Today's plan: the stored one, or one worked out now from the routine and the day's events. */
    /**
     * After you change its routine or its places: plans from [d] on are worked out again (its events stay).
     * [d] onward includes the next day, whose plan carries the crossing tail of a block that starts on [d],
     * and today's plan re-reads yesterday's blocks for any tail crossing into today (A5b). Yesterday's own
     * plan is left alone so its diary and history are not lost.
     */
    fun replanFrom(d: LocalDate) = synchronized(this) {
        illnessDraws.prune(dateOf(clock.now()))
        store.records(LifeRecords.K_PLAN).forEach { (k, _) -> if (k >= d.toString()) store.putRecord(LifeRecords.K_PLAN, k, null) }
    }

    /** Round 4, A5b: a changed local time zone invalidates future dated plans, never message timestamps. */
    private fun noteZoneChange() {
        val zone = clock.zone().id
        val stored = store.get(KEY_ZONE)
        if (stored == null) {
            store.put(KEY_ZONE, zone)
            return
        }
        if (stored != zone) {
            store.put(KEY_ZONE, zone)
            replanFrom(dateOf(clock.now()))
        }
    }

    fun ensureDay(d: LocalDate): DayPlan = synchronized(this) {
        noteZoneChange()
        val today = dateOf(clock.now())
        illnessDraws.prune(today)
        records.plan(d.toString())?.let { return it }
        settlePriorDays(d, today)
        generateDay(d, today)
    }

    /**
     * Round 5, P3-18: before drawing a day's events, generate any missing plans in the cooldown window
     * before it in date order, so events with a cooldown see the same earlier days whatever day is read
     * first. Capped to [LifeConfig.eventCooldownDays] days back, like [settleIllness].
     */
    private fun settlePriorDays(d: LocalDate, today: LocalDate) {
        val cooldown = cfg().eventCooldownDays.coerceAtLeast(0).toLong()
        val last = store.records(LifeRecords.K_PLAN).mapNotNull { Occurrences.date(it.first) }
            .filter { it < d }.maxOrNull() ?: return
        val from = maxOf(last.plusDays(1), d.minusDays(cooldown))
        if (from >= d) return
        generateSequence(from) { it.plusDays(1) }.takeWhile { it < d }.forEach { generateDay(it, today) }
    }

    private fun generateDay(d: LocalDate, today: LocalDate): DayPlan {
        settleIllness(d, today)
        val base = codePlan(d)
        val events = records.events(d.toString()) ?: drawEvents(d, base).also { records.saveEvents(d.toString(), it) }
        val plan = withEvents(base, events)
        records.savePlan(plan)
        return plan
    }

    /**
     * The day as it can be told at [now]. A past day nobody has looked at is worked out here from the routine and the
     * plans made for it, with no model, and stays that way. Looking ahead saves nothing.
     */
    fun account(d: LocalDate, now: Long = clock.now()): DayAccount = synchronized(this) {
        val key = d.toString()
        if (d > dateOf(now)) {
            val plan = records.plan(key)?.takeIf { it.source == "you" } ?: codePlan(d)
            return DayAccount(DayAccounts.visible(plan, records.events(key).orEmpty(), now), ahead = true)
        }
        val plan = ensureDay(d)
        val events = records.events(key).orEmpty()
        DayAccount(DayAccounts.visible(plan, events, now), events.filter { it.at <= now }, records.diary(key))
    }

    /** After a gap, the days in between come first, so a cold that began on one of them is there whichever day is read first. */
    private fun settleIllness(d: LocalDate, today: LocalDate) {
        if (records.plan(d.minusDays(1).toString()) == null) {
            val last = store.records(LifeRecords.K_PLAN).mapNotNull { Occurrences.date(it.first) }.filter { it < d }.maxOrNull()
            if (last != null) generateSequence(maxOf(last.plusDays(1), d.minusDays(MAX_GAP_DAYS))) { it.plusDays(1) }
                .takeWhile { it < d }.forEach { maybeStartIllness(it, today) }
        }
        maybeStartIllness(d, today)
    }

    private fun maybeStartIllness(d: LocalDate, today: LocalDate) {
        val s = settings()
        if (!s.illnessEnabled) return
        if (illnessOn(d) != null || illnessOn(d.minusDays(1)) != null) return
        if (!illnessDraws.markIfNew(d, today) { records.events(d.toString()) != null }) return
        val c = cfg().illness
        val months = records.climate(placeOn(d))?.illnessMonths.orEmpty()
        val n = months.size.coerceIn(0, 12)
        val avg = if (n == 0) 1.0 else (n * c.seasonFactor + (12 - n)) / 12.0
        val factor = if (n > 0 && d.monthValue in months) c.seasonFactor else 1.0
        val perYear = (s.illnessPerYearOverride?.takeIf { it.isFinite() } ?: c.perYear).coerceAtLeast(0.0)
        val p = perYear / 365.0 * factor / avg
        val rnd = seeded("illness", d)
        if (rnd.nextDouble() < p) {
            val len = c.days.first() + rnd.nextInt((c.days.getOrElse(1) { c.days.first() } - c.days.first() + 1).coerceAtLeast(1))
            records.saveIllness(Illness(records.newId("i"), c.what, d.toString(), d.plusDays(len.toLong() - 1).toString()))
        }
    }

    private fun poisson(rate: Double, rnd: Random): Int {
        if (rate <= 0) return 0
        val l = exp(-rate)
        var k = 0
        var p = 1.0
        do { k++; p *= rnd.nextDouble() } while (p > l)
        return k - 1
    }

    private fun matches(b: PlanBlock, during: List<String>): Boolean {
        if (b.kind == "sleep") return false
        if ("any" in during) return true
        if (b.kind == Occurrences.OPEN) return false
        val evening = clock.zoned(b.start).hour >= 17
        return during.any { it == b.kind || (it == "evening" && evening && b.kind != "work") }
    }

    /** Draws the day's events from the tables, deterministically for the date. */
    fun drawEvents(d: LocalDate, plan: DayPlan): List<LifeEvent> {
        val out = mutableListOf<LifeEvent>()
        val weekend = d.dayOfWeek == DayOfWeek.SATURDAY || d.dayOfWeek == DayOfWeek.SUNDAY
        val ill = illnessOn(d) != null
        val cast = records.people()
        val density = when (settings().lifeEventsDensity.trim().lowercase()) {
            "quiet" -> 0.5
            "busy" -> 1.5
            else -> 1.0
        }
        val cooldownDays = cfg().eventCooldownDays.coerceAtLeast(0)
        val recent = if (cooldownDays == 0) emptyList<LifeEvent>() else
            (1..cooldownDays).flatMap { records.events(d.minusDays(it.toLong()).toString()).orEmpty() }
        val recentIds = recent.map { it.id }.toSet()
        val recentTexts = recent.map { it.text }.toSet()
        fun onCooldown(item: EventItem): Boolean {
            if (item.text in recentTexts || item.text in recentIds) return true
            if ("{who}" !in item.text) return false
            val pattern = Regex("^" + Regex.escape(item.text).replace(Regex.escape("{who}"), ".*") + "$")
            return recentTexts.any { pattern.matches(it) }
        }
        for (table in cfg().events) {
            if (table.weekendOnly && !weekend) continue
            val rnd = seeded("events", d, table.category)
            val n = min(table.max, poisson((table.perDay + table.perWeek / 7.0) * density, rnd))
            repeat(n) {
                val eligible = table.items.filterNot { onCooldown(it) }
                val item = pick(eligible.ifEmpty { table.items }, rnd) ?: return@repeat
                if (item.evening && (ill || out.any { it.block != null } || plan.blocks.any { it.kind == "social" })) return@repeat
                val who = if (item.withCast && cast.isNotEmpty()) cast[rnd.nextInt(cast.size)].name else if (item.withCast) "a friend" else ""
                val text = item.text.replace("{who}", who)
                if (item.evening) {
                    val s = at(d, LocalTime.of(19, 0)) + rnd.nextLong(0, 90) * 60_000L
                    val e = s + (120 + rnd.nextLong(0, 60)) * 60_000L
                    val sleepStart = plan.blocks.lastOrNull { it.kind == "sleep" }?.start ?: Long.MAX_VALUE
                    if (e > sleepStart || plan.blocks.any { it.kind == Occurrences.OPEN && it.start < e && it.end > s }) return@repeat
                    val id = records.newId("e")
                    out += LifeEvent(id, d.toString(), s, table.category, text, item.effects, item.fadeHours, who,
                        PlanBlock(s - s % 60_000L, e - e % 60_000L, text, with = who, phone = "people", kind = "social", eventId = id))
                } else {
                    val blocks = plan.blocks.filter { matches(it, item.during) }
                    if (blocks.isEmpty()) return@repeat
                    val b = blocks[rnd.nextInt(blocks.size)]
                    val t = b.start + (rnd.nextDouble() * (b.end - b.start)).toLong()
                    out += LifeEvent(records.newId("e"), d.toString(), t - t % 60_000L, table.category, text, item.effects, item.fadeHours, who)
                }
            }
        }
        return out.sortedBy { it.at }
    }

    private fun pick(items: List<EventItem>, rnd: Random): EventItem? {
        val total = items.sumOf { it.weight.coerceAtLeast(0.0) }
        if (total <= 0) return null
        var x = rnd.nextDouble() * total
        for (i in items) { x -= i.weight.coerceAtLeast(0.0); if (x <= 0) return i }
        return items.last()
    }

    /** Puts the events into the plan: an evening plan becomes its own block, the rest become notes. */
    fun withEvents(plan: DayPlan, events: List<LifeEvent>): DayPlan {
        val tl = plan.blocks.toMutableList()
        for (e in events) {
            val b = e.block ?: continue
            if (tl.none { (it.phone == "people" || it.kind == Occurrences.OPEN) && it.start < b.end && it.end > b.start }) paint(tl, b)
        }
        val notes = tl.map { b ->
            val inside = events.filter { it.block == null && it.at >= b.start && it.at < b.end }
                .filter { e -> !b.note.contains(e.text.split(' ').take(3).joinToString(" "), ignoreCase = true) }
            if (inside.isEmpty()) b else b.copy(note = (listOf(b.note) + inside.map { it.text }).filter { it.isNotBlank() }.joinToString("; "))
        }
        return plan.copy(blocks = notes)
    }

    // ---- live state ----

    /** The visit a planned block shows, so the part after midnight opens the same one. Null for free time and drafted detail. */
    fun visitOf(b: PlanBlock): Occurrence? {
        val d = dateOf(b.start)
        val from = clock.zoned(b.start).toLocalDateTime()
        val r = routine()
        val changes = records.occurrences()
        return listOf(d, d.minusDays(1)).flatMap { Occurrences.startingOn(it, r, changes) }.firstOrNull { o ->
            b.what in setOf(o.block.what, Occurrences.openLabel(listOf(o))) &&
                (o.startUnknown || o.span()?.let { from >= it.first.minusMinutes(o.block.jitterMinutes.toLong()) && from < it.second } ?: false)
        }
    }

    private fun blockAt(now: Long): PlanBlock? {
        val d = dateOf(now)
        fun DayPlan.at() = blocks.firstOrNull { now >= it.start && now < it.end }
        val before = ensureDay(d.minusDays(1)).at()
        val today = ensureDay(d).at()
        // Past midnight today's plan has the rest of a shift too, along with anything that interrupts it.
        return if (before != null && before.kind != "sleep" && today != null && visitOf(today) != null) today else before ?: today
    }

    fun liveState(now: Long): LiveState {
        noteZoneChange()
        val b = blockAt(now) ?: return LiveState(Availability.FREE, "free time", null)
        val avail = when (b.phone) {
            "asleep" -> Availability.ASLEEP
            "away" -> Availability.BUSY_AWAY
            "people" -> Availability.WITH_PEOPLE
            "free" -> Availability.FREE
            else -> Availability.BUSY_NEARBY
        }
        // The state lasts until the phone situation changes, not just until this block ends. Only yesterday,
        // today and (when a crossing tail is present) today's plan are read; the fallback mirrors this.
        val d = dateOf(now)
        val later = (ensureDay(d.minusDays(1)).blocks + ensureDay(d).blocks)
            .filter { it.start >= b.end }.sortedBy { it.start }
        var until = b.end
        for (x in later) { if (x.start <= until && x.phone == b.phone) until = x.end else break }
        return LiveState(avail, b.what, until, open = b.kind == Occurrences.OPEN)
    }

    /** The short line under its name in the chat. */
    fun statusLine(now: Long): String {
        val s = liveState(now)
        val away = awayOn(dateOf(now))
        val base = when (s.availability) {
            Availability.ASLEEP -> "asleep"
            else -> s.activity
        }
        return if (away != null && !base.contains(away.place, ignoreCase = true)) "$base · in ${away.place}" else base
    }

    // ---- mood and energy ----

    data class FeelingsNow(val f: Feelings, val because: String?, val ill: Illness?)

    fun feelings(now: Long): FeelingsNow {
        val c = cfg()
        val d = dateOf(now)
        var f = c.baseline + Feelings(mood = c.weekday[dayKey(d)] ?: 0.0)
        var strongest: Pair<Double, String>? = null
        for (day in listOf(d.minusDays(2), d.minusDays(1), d)) {
            if (day.isBefore(d)) ensureDay(day) else ensureDay(d)
            for (e in records.events(day.toString()).orEmpty()) {
                if (e.at > now) continue
                val h = (now - e.at) / 3_600_000.0
                val k = Feelings(
                    mood = exp(-h / (e.fadeHours ?: c.fadeHours.mood)),
                    energy = exp(-h / (e.fadeHours ?: c.fadeHours.energy)),
                    stress = exp(-h / (e.fadeHours ?: c.fadeHours.stress)),
                    social = exp(-h / (e.fadeHours ?: c.fadeHours.social)),
                )
                val delta = Feelings(e.effects.mood * k.mood, e.effects.energy * k.energy, e.effects.stress * k.stress, e.effects.social * k.social)
                f += delta
                val size = abs(delta.mood) + abs(delta.energy) + abs(delta.stress)
                if (size > 0.06 && (strongest == null || size > strongest.first)) strongest = size to e.text
            }
        }
        // Last night's sleep and how long it has been awake.
        val blocks = ensureDay(d.minusDays(1)).blocks + ensureDay(d).blocks
        // Before this morning's wake, the last completed sleep may belong to the day before yesterday.
        val sleeps = (ensureDay(d.minusDays(2)).blocks + blocks).filter { it.kind == "sleep" }
        val lastSleep = sleeps.filter { it.end <= now }.maxByOrNull { it.end }
        if (lastSleep != null) {
            val slept = (lastSleep.end - lastSleep.start) / 3_600_000.0
            f += Feelings(energy = (slept - c.sleepNeedHours) * c.energyPerSleepHour)
            val awake = awakeHours(now, lastSleep.end, sleeps)
            if (awake > c.awakeHoursBeforeTiring) f += Feelings(energy = -(awake - c.awakeHoursBeforeTiring) * c.energyDropPerHourAfter)
            // Time among people drains its social battery; time alone fills it back up.
            var social = 0.0
            for (b in blocks.filter { it.start < now && it.end > lastSleep.end && it.kind != "sleep" }) {
                val hours = (min(now, b.end) - max(b.start, lastSleep.end)) / 3_600_000.0
                social = if (b.phone == "people") social - hours * c.socialDrainPerHour
                else min(0.0, social + hours * c.socialRechargePerHour)
            }
            f += Feelings(social = social)
        }
        val ill = illnessOn(d)
        if (ill != null) f += c.illness.effects
        return FeelingsNow(f.clamped(), strongest?.second, ill)
    }

    fun energyStressSnapshot(now: Long): Pair<Double, Double> =
        feelings(now).f.let { it.energy to it.stress }

    fun isTired(now: Long): Boolean = feelings(now).f.energy < 0.35

    /** The one plain line the compose call gets; the numbers themselves never reach the model. */
    fun moodLine(now: Long, lateNight: Boolean, includeMood: Boolean = true, includeEnergyStress: Boolean = true): String {
        val (f, because, ill) = feelings(now)
        val words = mutableListOf<String>()
        if (includeEnergyStress) {
            when {
                f.energy < 0.3 || (lateNight && f.energy < 0.5) -> words += "tired"
                f.energy < 0.42 -> words += "a bit low on energy"
                f.energy > 0.8 -> words += "full of energy"
            }
        }
        if (includeMood) {
            when {
                f.mood < 0.35 -> words += "flat"
                f.mood < 0.47 -> words += "a little flat"
                f.mood > 0.8 -> words += "in a really good mood"
                f.mood > 0.7 -> words += "in a good mood"
            }
        }
        if (includeEnergyStress) {
            when {
                f.stress > 0.65 -> words += "stressed"
                f.stress > 0.5 -> words += "a bit wound up"
            }
        }
        if (f.social < 0.3) words += "peopled out"
        val parts = mutableListOf<String>()
        if (ill != null) parts += "You're under the weather with ${ill.what}."
        if (words.isNotEmpty()) {
            val line = words.joinToString(", ").replaceFirstChar { it.uppercase() } +
                (because?.let { " after $it" } ?: "")
            val wants = when {
                (includeEnergyStress && f.energy < 0.35) || (includeMood && f.mood < 0.4) || f.social < 0.3 -> "; you'd like easy conversation"
                includeMood && f.mood > 0.7 && (!includeEnergyStress || f.energy > 0.6) -> "; you're chatty"
                else -> ""
            }
            parts += "$line$wants."
        } else if (lateNight) parts += "It's late and you're winding down."
        val fr = frictionNow(now)
        if (fr != null) {
            val end = endsAt(fr)
            val total = (end - (fr.raisedAt ?: fr.since)).coerceAtLeast(1L)
            val nearEnd = (end - now) < total / 3
            parts += when {
                fr.level >= 2 && nearEnd -> "You're mostly over it that ${fr.cause}, though it still stings a little."
                fr.level >= 2 -> "You're still a bit hurt that ${fr.cause}; it shows a little until you two talk about it."
                nearEnd -> "You've nearly let go of being put out that ${fr.cause}."
                else -> "You're slightly put out that ${fr.cause}, though it'll pass."
            }
        } else {
            val cleared = records.frictionClearedAt()
            val afterglow = frictionCfg().afterglowHours
            if (cleared != null && afterglow > 0 && now - cleared < (afterglow * 3_600_000.0).toLong()) {
                parts += "You've made up; you're over it, maybe a touch quieter than usual."
            }
        }
        return parts.joinToString(" ")
    }

    // ---- friction ----

    /** The friction settings in force: the user's overrides (clamped) over the behaviour layer's numbers. */
    fun frictionCfg(): FrictionConfig {
        val b = cfg().friction
        val ft = feelingsFriction()
        if (ft == null) {
            val s = settings()
            fun pick(user: Double?, fallback: Double) = if (user != null && user.isFinite()) user else fallback
            val mild = pick(s.frictionMildHours, b.mildHours).coerceIn(1.0, 24.0)
            val max = pick(s.frictionMaxHours, b.maxHours).coerceIn(6.0, 72.0).coerceAtLeast(mild)
            val afterglow = pick(s.frictionAfterglowHours, b.afterglowHours).coerceIn(0.0, 12.0)
            return b.copy(mildHours = mild, maxHours = max, afterglowHours = afterglow)
        }
        fun value(v: Double, fallback: Double) = if (v.isFinite()) v else fallback
        val mild = value(ft.mildHours, b.mildHours).coerceIn(1.0, 48.0)
        val max = value(ft.maxHours, b.maxHours).coerceIn(4.0, 96.0).coerceAtLeast(mild)
        val raiseAfter = value(ft.raiseAfterHours, b.raiseAfterHours).coerceIn(0.5, 24.0)
        val heal = value(ft.healAfterRaisedHours, b.healAfterRaisedHours).coerceIn(1.0, 48.0)
        val afterglow = value(ft.afterglowHours, b.afterglowHours).coerceIn(0.0, 24.0)
        val share = value(ft.partialRepairShare, b.partialRepairShare).coerceIn(0.1, 0.9)
        return b.copy(
            mildHours = mild,
            maxHours = max,
            raiseAfterHours = raiseAfter,
            healAfterRaisedHours = heal,
            afterglowHours = afterglow,
            partialRepairShare = share,
        )
    }

    /** When this friction ends: the earliest of its level's limit (shortened by partial repairs) and the hard cap. */
    fun endsAt(f: Friction): Long {
        val c = frictionCfg()
        val cap = f.since + (c.maxHours * 3_600_000.0).toLong()
        val levelEnd = when {
            f.level <= 1 -> f.since + ((c.mildHours - f.shortenedBy).coerceAtLeast(0.0) * 3_600_000.0).toLong()
            f.raisedAt != null -> f.raisedAt + ((c.healAfterRaisedHours - f.shortenedBy).coerceAtLeast(0.0) * 3_600_000.0).toLong()
            else -> f.since + ((c.maxHours - f.shortenedBy).coerceAtLeast(0.0) * 3_600_000.0).toLong()
        }
        return minOf(levelEnd, cap, f.endsBy ?: Long.MAX_VALUE)
    }

    fun frictionNow(now: Long): Friction? {
        if (!cfg().friction.enabled || !settings().friction || feelingsFriction()?.enabled == false) return null
        val f = records.friction() ?: return null
        if (now < f.since) return null
        val c = frictionCfg()
        val h = (now - f.since) / 3_600_000.0
        // One place decides when it ends: its level's own life, shortened by partial repairs, never past the cap.
        val expired = now > endsAt(f) || h > c.maxHours
        if (expired) { records.saveFriction(null); return null }
        return f
    }

    /**
     * From the read step. Only a cause in your message can start friction. A full repair clears a mild hurt
     * (returning it so the shared memory is written) or softens a real one to mild; a partial repair only
     * shortens its life. Returns the cleared friction, or null.
     */
    fun applyFriction(level: Int, cause: String, repairQuality: String, sourceIds: List<Long>, now: Long): Friction? {
        if (!cfg().friction.enabled || !settings().friction || feelingsFriction()?.enabled == false) return null
        val existing = frictionNow(now)
        if (existing != null) {
            // The same words read again, after a failed reply, neither restart the hurt nor help a second time.
            if (sourceIds.isNotEmpty() && existing.sourceIds.containsAll(sourceIds)) return null
            if (repairQuality == "full" || repairQuality == "partial") {
                val counted = records.apologies()
                if (sourceIds.isNotEmpty() && counted.containsAll(sourceIds)) return null
                records.saveApologies(counted + sourceIds)
            }
            when (repairQuality) {
                "full" -> {
                    if (existing.level <= 1) {
                        records.saveFriction(null)
                        records.saveFrictionClearedAt(now)
                        return existing
                    }
                    records.saveFriction(Friction(1, existing.cause, now, null, existing.sourceIds, endsBy = endsAt(existing)))
                    return null
                }
                "partial" -> {
                    val c = frictionCfg()
                    val ft = feelingsFriction()
                    val responsiveness = ft?.apologyResponsiveness?.takeIf { it.isFinite() }?.coerceIn(0.5, 2.0) ?: 1.0
                    val share = (c.partialRepairShare / (1 + existing.repairs) * responsiveness).coerceAtMost(0.95)
                    val remaining = (endsAt(existing) - now).coerceAtLeast(0L) / 3_600_000.0
                    val shorten = share * remaining
                    records.saveFriction(existing.copy(repairs = existing.repairs + 1, shortenedBy = existing.shortenedBy + shorten))
                    return null
                }
            }
        }
        if (level >= 1 && cause.isNotBlank()) {
            val ft = feelingsFriction()
            val sens = ft?.sensitivity?.takeIf { it.isFinite() }?.coerceIn(0.25, 2.0) ?: 1.0
            val lv = if (level == 1 && sens >= 1.5) 2 else level.coerceAtMost(2)
            if (existing == null || lv >= existing.level) {
                val c = frictionCfg()
                val baseHours = if (lv <= 1) c.mildHours else c.maxHours
                val hours = (baseHours * sens).coerceIn(1.0, c.maxHours)
                records.saveFriction(Friction(lv, cause.trim().trimEnd('.'), now, null, sourceIds,
                    endsBy = now + (hours * 3_600_000.0).toLong()))
            }
        }
        return null
    }

    /** A real friction it hasn't raised gets raised lightly once, a while later. */
    fun frictionToRaise(now: Long): Friction? {
        val f = frictionNow(now) ?: return null
        if (f.level < 2 || f.raisedAt != null) return null
        return if ((now - f.since) / 3_600_000.0 >= frictionCfg().raiseAfterHours) f else null
    }

    fun markFrictionRaised(now: Long) { records.friction()?.let { records.saveFriction(it.copy(raisedAt = now)) } }

    // ---- weather and festivals ----

    fun weather(d: LocalDate): Weather? {
        val place = placeOn(d)
        // A changed home or stay leaves the old place's weather behind.
        records.weather(d.toString())?.takeIf { it.place.equals(place, true) }?.let { return it }
        val climate = records.climate(place) ?: return null
        val m = climate.months.getOrNull(d.monthValue - 1) ?: return null
        val previousDay = d.minusDays(1)
        val previousPlace = placeOn(previousDay)
        val prior = if (previousPlace.equals(place, true)) {
            climate.months.getOrNull(previousDay.monthValue - 1)?.let {
                it to seeded("weather", previousDay, previousPlace)
            }
        } else null
        val w = drawWeather(d, place, m, seeded("weather", d, place), prior)
        records.saveWeather(w)
        return w
    }

    fun festivalsNear(d: LocalDate): List<Pair<Festival, Long>> {
        val ahead = cfg().festivalsLookAheadDays.toLong()
        return (festivals(d.year).orEmpty() + festivals(d.year + 1).orEmpty()).mapNotNull { f ->
            val fd = runCatching { LocalDate.parse(f.date) }.getOrNull() ?: return@mapNotNull null
            val diff = fd.toEpochDay() - d.toEpochDay()
            if (diff in 0..ahead) f to diff else null
        }
    }

    // ---- what the compose call is told ----

    /**
     * Its day so far and what's coming, the last few diary entries, and what's going on in its life. [asked] is what
     * was just said, so an earlier day it asks about is told too.
     */
    fun context(now: Long, asked: String = ""): String {
        val d = dateOf(now)
        val plan = account(d, now).plan
        val yesterday = ensureDay(d.minusDays(1))
        val place = placeOn(d)
        val sb = StringBuilder()
        val dayName = d.format(DateTimeFormatter.ofPattern("EEEE d MMMM", Locale.ENGLISH))
        sb.append("Today is $dayName").append(if (place.isNotBlank()) ", in $place" else "").append('.')
        weather(d)?.let { w -> sb.append(" Weather: ${w.conditions}, ${w.lowC.toInt()} to ${w.highC.toInt()}°C.") }
        festivalsNear(d).forEach { (f, diff) ->
            sb.append(when (diff) { 0L -> " Today is ${f.name}."; 1L -> " Tomorrow is ${f.name}."; else -> " ${f.name} is in $diff days." })
        }
        awayOn(d)?.let { sb.append(" You're away in ${it.place}" + (if (it.reason.isNotBlank()) " (${it.reason})" else "") + " until ${pretty(it.end)}.") }
        illnessOn(d)?.let { sb.append(" You've had ${it.what} since ${pretty(it.start)}.") }
        sb.appendLine()
        Homes.context(character(), records.people(), d).forEach { sb.appendLine(it) }
        Interests.context(character()).forEach { sb.appendLine(it) }
        val all = (yesterday.blocks.filter { it.kind == "sleep" } + plan.blocks).sortedBy { it.start }
        val wake = all.firstOrNull { it.kind == "sleep" && it.end <= now && it.end > now - 20 * 3_600_000L }?.end
            ?: plan.blocks.firstOrNull()?.start ?: now
        val done = all.filter { it.kind != "sleep" && it.end <= now && it.start >= wake - 60_000 }
        val current = all.firstOrNull { now >= it.start && now < it.end }
        val later = all.filter { it.start > now && it.start < now + 18 * 3_600_000L }.take(4)
        if (done.isNotEmpty()) {
            sb.appendLine("So far today:")
            done.forEach { sb.appendLine("- " + blockLine(it)) }
        }
        if (current != null) sb.appendLine("Now: " + blockLine(current, now = true))
        if (later.isNotEmpty()) sb.appendLine("Later: " + later.joinToString("; ") { "${hm(it.start)} ${it.what}" })
        if (all.any { it.kind == Occurrences.OPEN && it.end > now })
            sb.appendLine("Where a time is undecided, to check or has an unknown start, don't say you're there, that you're free then, or when you'll reply.")
        WeekLinks.read(store).modes.filterValues { it == WeekKindsHours.CHECK }.keys.mapNotNull { character().week?.activity(it) }.forEach {
            sb.appendLine("Your hours at ${it.title} have changed and you haven't said what the new ones are.")
        }
        val diary = (1..cfg().diaryDaysInPrompt).mapNotNull { records.diary(d.minusDays(it.toLong()).toString()) }
        if (diary.isNotEmpty()) {
            sb.appendLine("Recent days, from your diary:")
            diary.forEach { sb.appendLine("- ${pretty(it.date)}: ${it.told(320)}") }
        }
        val days = askedDays(asked, d, now)
        if (days.isNotEmpty()) {
            sb.appendLine("Earlier days that may be meant, as they went:")
            days.forEach { (day, line) -> sb.appendLine("- ${pretty(day)}: $line") }
            sb.appendLine("Anything else about those days isn't recorded: say so rather than fill it in. A question about it doesn't make it true. " +
                "What's undecided, to check or has an unknown start may not have happened.")
        }
        val stories = records.storylines().filter { it.active }.sortedBy { it.nextStepOn }.take(4)
        if (stories.isNotEmpty()) {
            val people = records.people()
            sb.appendLine("Going on in your life:")
            stories.forEach { s ->
                val who = People.inStory(people, s)?.let { "${it.name} (${it.relation})" } ?: if (s.who == "self") "you" else s.who
                val last = s.steps.lastOrNull()?.text?.take(160) ?: ""
                sb.appendLine("- ${s.title}, $who, ${Storyline.STAGES.getOrElse(s.stage) { "" }}: $last")
            }
        }
        return sb.toString().trim()
    }

    /** The past week's days that [asked] is about, by when it was or by what was in it, whether or not they wrote about them. */
    private fun askedDays(asked: String, today: LocalDate, now: Long): List<Pair<String, String>> {
        if (asked.isBlank()) return emptyList()
        // Before the first day anyone saw there is nothing to tell.
        val first = store.records(LifeRecords.K_PLAN).minOfOrNull { it.first } ?: return emptyList()
        val words = Words.tokens(asked).filter { it.length > 2 && it !in Evolution.GENERIC && it !in PASSING }.toSet()
        val lookback = settings().askedDaysLookback.coerceIn(7, 365).toLong()
        return (1L..lookback).map { today.minusDays(it) }.filter { it.toString() >= first }.mapNotNull { day ->
            val blocks = account(day, now).plan.blocks.filter { it.kind != "sleep" }
            val whole = DayAccounts.asksAbout(asked, day, today)
            val people = records.people().map { it.name.trim().split(' ').first() }.filter { it.length > 1 }
            fun meant(text: String) = Words.tokens(text).any { it in words }
            val lines = blocks.mapNotNull { b ->
                when {
                    whole -> b.takeIf { b.note.isNotBlank() || !b.what.startsWith("free time") }
                    // What happened then belongs to it, but not who else they heard from meanwhile.
                    meant("${b.what} ${b.where} ${b.with}") -> b.copy(note = b.note.split("; ").filter { part ->
                        people.none { part.contains(it, true) && !asked.contains(it, true) && !"${b.what} ${b.with}".contains(it, true) }
                    }.joinToString("; "))
                    else -> b.note.split("; ").filter(::meant).takeIf { it.isNotEmpty() }?.let { b.copy(note = it.joinToString("; ")) }
                }
            }
            if (!whole && lines.isEmpty()) null
            else day.toString() to lines.joinToString("; ") { blockLine(it) }.take(480).ifBlank { "a quiet day" }
        }.take(3)
    }

    private fun blockLine(b: PlanBlock, now: Boolean = false): String {
        val where = if (b.where.isNotBlank() && !b.what.contains(b.where, true) && b.where != "home") " at ${b.where}" else ""
        val with = if (b.with.isNotBlank() && !b.what.contains(b.with, true)) " with ${b.with}" else ""
        val note = if (b.note.isNotBlank()) " (${b.note.take(160)})" else ""
        return if (now) "${b.what}$where$with$note, until ${hm(b.end)}" else "${hm(b.start)} to ${hm(b.end)} ${b.what}$where$with$note"
    }

    private fun pretty(date: String) = runCatching {
        LocalDate.parse(date).format(DateTimeFormatter.ofPattern("EEE d MMM", Locale.ENGLISH))
    }.getOrDefault(date)

    /** Notes which of its people it just talked about, so their news stays in step. */
    fun noteMentions(bubbles: List<String>, now: Long) {
        val text = bubbles.joinToString(" ").lowercase()
        records.cast().forEach { c ->
            val first = c.name.trim().split(' ').first().lowercase()
            if (first.length >= 2 && Regex("\\b${Regex.escape(first)}\\b").containsMatchIn(text)) records.saveCast(c.copy(lastMentioned = now))
        }
    }

    /** Whether a draft says something about its own life that the continuity check should look at. */
    fun talksAboutItsLife(bubbles: List<String>): Boolean {
        val mode = cfg().continuityCheck
        if (mode == "off") return false
        if (mode == "always") return true
        val t = bubbles.joinToString(" ").lowercase()
        val firstPerson = Regex("""\b(i|i'm|im|i've|ive|i'd|my|me|we|we're|our)\b""").containsMatchIn(t)
        val lifeWords = Regex("""\b(today|tonight|yesterday|morning|earlier|last night|this week|weekend|work|office|went|was|were|had|got|been|just|later|tomorrow|gym|lunch|dinner|meeting|home|mom|mum|dad|brother|sister)\b""")
            .containsMatchIn(t)
        val namesCast = records.cast().any { c -> c.name.split(' ').first().lowercase().let { it.length > 1 && Regex("\\b${Regex.escape(it)}\\b").containsMatchIn(t) } }
        // Texts often drop the "I" ("just got back from the gym"), so life words alone count,
        // unless every bubble is a question to them.
        val onlyQuestions = bubbles.all { it.trim().endsWith("?") }
        return namesCast || (lifeWords && (firstPerson || !onlyQuestions))
    }

    /** Asks a small model whether the draft contradicts its own day, diary or people. Null when it fits. */
    suspend fun continuityProblem(bubbles: List<String>, now: Long, memories: String): String? {
        val (name, user) = character().let { it.name.ifBlank { "Sam" } to it.userName.ifBlank { "your person" } }
        val people = People.forReplies(records.people()).joinToString("\n") { "- ${it.name}: ${it.relation}; ${it.traits}" }.ifBlank { "(none recorded)" }
        val sys = fill(behaviour().prompt("continuity_system"), mapOf("name" to name, "user" to user))
        val msg = buildString {
            appendLine("ITS LIFE")
            appendLine(context(now, bubbles.joinToString(" ")))
            appendLine()
            appendLine("ITS PEOPLE")
            appendLine(people)
            appendLine()
            appendLine("WHAT IT REMEMBERS ABOUT $user")
            appendLine(memories)
            appendLine()
            appendLine("THE DRAFT")
            bubbles.forEach { appendLine(it) }
        }
        val r = router.call("continuity", listOf(ChatMessage("system", sys), ChatMessage("user", msg)))
        val o = extractJsonObject(r.text) ?: return null
        val ok = (o["ok"] as? JsonPrimitive)?.booleanOrNull ?: true
        if (ok) return null
        return (o["problem"] as? JsonPrimitive)?.content?.takeIf { it.isNotBlank() }
    }

    // ---- the nightly life pass ----

    fun nightlyDone(now: Long) = store.get(KEY_DONE) == dateOf(now).toString()

    /** Whether last night's pass still has to be made up. A failed one waits, because this is asked after every reply. */
    fun catchUpDue(now: Long): Boolean = !nightlyDone(now) && now >= (store.get(KEY_RETRY_AT)?.toLongOrNull() ?: 0L)

    suspend fun nightly(): LifeReport = nightly(stopOnCap = false)

    internal suspend fun nightly(stopOnCap: Boolean): LifeReport = mutex.withLock {
        val now = clock.now()
        val today = dateOf(now)
        val steps = mutableListOf<String>()
        val errors = mutableListOf<String>()
        var requiredSucceeded = true
        suspend fun step(name: String, required: Boolean = false, block: suspend () -> Boolean) {
            val succeeded = try {
                block().also { if (!it && required) errors += "$name: no valid result" }
            } catch (e: CapReachedException) {
                throw e
            } catch (e: Exception) {
                e.rethrowIfCancellation()
                errors += "$name: ${e.message}"
                false
            }
            if (succeeded) steps += name
            if (required && !succeeded) requiredSucceeded = false
        }
        try {
            if (records.cast().isEmpty() && !hasOwnRoutine() && store.get(KEY_DRAFTED) == null) step("drafted its life") { draftLife() }
            val places = (listOf(character().city) + records.places().filter {
                runCatching { !LocalDate.parse(it.end).isBefore(today) }.getOrDefault(false)
            }.map { it.place }).map { it.trim() }.filter { it.isNotBlank() }.distinctBy { it.lowercase() }
            for (p in places) if (records.climate(p) == null) step("climate for $p") { writeClimate(p) }
            for (y in listOfNotNull(today.year, if (today.monthValue == 12) today.year + 1 else null)) {
                if (festivals(y) == null && character().city.isNotBlank()) step("festivals for $y") { writeFestivals(y) }
            }
            val y = today.minusDays(1)
            if (records.diary(y.toString()) == null && records.plan(y.toString()) != null)
                step("diary for $y", required = true) { writeDiary(y) }
            if (records.plan(today.toString())?.source != "nightly")
                step("plan for $today", required = true) { planDay(today) }
            if (requiredSucceeded) store.put(KEY_DONE, today.toString())
            store.put(KEY_RETRY_AT, if (requiredSucceeded) null else (clock.now() + RETRY_MS).toString())
        } catch (e: CapReachedException) {
            if (stopOnCap) throw e
            errors += "daily cap reached; today runs on its routine"
        }
        runCatching { onNightlyDone(clock.now()) }.onFailure { it.rethrowIfCancellation() }
        LifeReport(steps, errors)
    }

    /** The one context block the life prompts read; the nightly jobs always see the saved card. */
    private fun cardBrief(): String = suggestContext(
        character(), behaviour().tags.tags, records.people(), ShapingEvents(store) { behaviour().shaping }.all())

    private suspend fun ask(job: String, prompt: String, user: String): String {
        val c = character()
        val sys = fill(behaviour().prompt(prompt), mapOf("name" to c.name.ifBlank { "Sam" }, "user" to c.userName.ifBlank { "your person" }))
        return router.call(job, listOf(ChatMessage("system", sys), ChatMessage("user", user))).text
    }

    /** First run: a routine and its people drafted from the card, for you to correct in the studio. */
    suspend fun draftLife(): Boolean {
        val text = ask("life_setup", "life_setup_system", cardBrief() + "\n\n" + scheduleText())
        val o = extractJsonObject(text) ?: return false
        val routine = (o["routine"] as? JsonArray)?.mapNotNull { el ->
            val b = el as? JsonObject ?: return@mapNotNull null
            fun s(k: String) = (b[k] as? JsonPrimitive)?.content?.trim() ?: ""
            if (s("start").isBlank() || s("end").isBlank() || s("what").isBlank()) return@mapNotNull null
            RoutineBlock(days = s("days").ifBlank { "Mon,Tue,Wed,Thu,Fri,Sat,Sun" }, start = s("start"), end = s("end"), what = s("what"),
                where = s("where"), with = s("with"), phone = normPhone(s("phone")), kind = s("kind"),
                chance = (b["chance"] as? JsonPrimitive)?.doubleOrNull?.coerceIn(0.05, 1.0) ?: 1.0)
        }.orEmpty()
        if (routine.size >= 4 && routine.any { it.kind == "sleep" }) {
            records.saveRoutine(Occurrences.carryOver(records.routine(), Routine(routine), dateOf(clock.now())))
            // Plans already worked out from the old routine are redone from the new one.
            replanFrom(dateOf(clock.now()))
        }
        addPeople(o["people"] as? JsonArray, 8)
        store.put(KEY_DRAFTED, "1")
        return true
    }

    private fun scheduleText(): String {
        val s = character().schedule
        return "Its usual hours: wakes ${s.wake}, sleeps ${s.sleep}; works ${s.workDays} from ${s.workStart} to ${s.workEnd} (phone ${s.workPhone} at work)."
    }

    private fun addPeople(
        arr: JsonArray?, limit: Int, save: (CastMember) -> Unit = { records.saveCast(it) },
    ): List<CastMember> {
        val existing = records.people().toMutableList()
        val added = mutableListOf<CastMember>()
        arr?.forEach { el ->
            val p = el as? JsonObject ?: return@forEach
            val name = (p["name"] as? JsonPrimitive)?.content?.trim().orEmpty()
            val relation = (p["relation"] as? JsonPrimitive)?.content?.trim().orEmpty()
            if (name.isBlank() || existing.any { People.soundsLike(it, name, relation) } || added.size >= limit || existing.size >= 14) return@forEach
            val c = CastMember(records.newId("c"), name, relation,
                (p["traits"] as? JsonPrimitive)?.content?.trim().orEmpty())
            save(c); existing += c; added += c
        }
        return added
    }

    suspend fun writeClimate(place: String): Boolean {
        val text = ask("climate", "climate_system", "Place: $place")
        val o = extractJsonObject(text) ?: return false
        val months = (o["months"] as? JsonArray)?.mapNotNull { el ->
            val m = el as? JsonObject ?: return@mapNotNull null
            val lo = (m["lowC"] as? JsonPrimitive)?.doubleOrNull ?: return@mapNotNull null
            val hi = (m["highC"] as? JsonPrimitive)?.doubleOrNull ?: return@mapNotNull null
            MonthClimate(min(lo, hi), max(lo, hi), ((m["rainDays"] as? JsonPrimitive)?.doubleOrNull ?: 3.0).coerceIn(0.0, 30.0),
                (m["conditions"] as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.content?.trim() }?.filter { it.isNotBlank() }
                    ?.ifEmpty { null } ?: listOf("clear"))
        }.orEmpty()
        if (months.size != 12) return false
        val ill = (o["illnessMonths"] as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.intOrNull }?.filter { it in 1..12 }.orEmpty()
        records.saveClimate(Climate(place.trim(), months, ill, (o["note"] as? JsonPrimitive)?.content.orEmpty()))
        return true
    }

    /** This year's festivals for the city it lives in now. */
    fun festivals(year: Int): List<Festival>? = records.festivals(character().city, year)

    suspend fun writeFestivals(year: Int): Boolean {
        val c = character()
        val text = ask("festivals", "festivals_system",
            "Year: $year\nCity: ${c.city}\nAbout ${c.name.ifBlank { "them" }}: ${c.biography.take(400)} ${c.family.take(200)}")
        val arr = extractJsonArray(text) ?: (extractJsonObject(text)?.get("festivals") as? JsonArray) ?: return false
        val list = arr.mapNotNull { el ->
            val f = el as? JsonObject ?: return@mapNotNull null
            val date = (f["date"] as? JsonPrimitive)?.content?.trim() ?: return@mapNotNull null
            val name = (f["name"] as? JsonPrimitive)?.content?.trim().orEmpty()
            if (name.isBlank() || runCatching { LocalDate.parse(date).year != year }.getOrDefault(true)) return@mapNotNull null
            Festival(date, name, (f["note"] as? JsonPrimitive)?.content?.trim().orEmpty())
        }
        if (list.isEmpty()) return false
        records.saveFestivals(c.city, year, list)
        return true
    }

    suspend fun writeDiary(d: LocalDate): Boolean {
        val account = account(d)
        val plan = account.plan
        val steps = records.storylines().flatMap { s -> s.steps.filter { it.date == d.toString() }.map { "${s.title}: ${it.text}" } }
        val chat = store.summaries().firstOrNull { it.period == "day" && dateOf(it.start) == d }?.text
        val evening = plan.blocks.lastOrNull { it.kind != "sleep" }?.let { it.end - 60_000 } ?: clock.at(d, LocalTime.of(21, 0))
        val user = buildString {
            // Who it is, in the same context block as the other helpers: its personality and how it texts.
            appendLine(cardBrief())
            appendLine()
            appendLine("Date: ${d.format(DateTimeFormatter.ofPattern("EEEE d MMMM yyyy", Locale.ENGLISH))}" +
                placeOn(d).let { if (it.isNotBlank()) ", in $it" else "" })
            weather(d)?.let { appendLine("Weather: ${it.conditions}, ${it.lowC.toInt()} to ${it.highC.toInt()}°C") }
            festivalsNear(d).filter { it.second == 0L }.forEach { appendLine("Festival: ${it.first.name}") }
            illnessOn(d)?.let { appendLine("Unwell with ${it.what}") }
            appendLine("How the day went, block by block:")
            plan.blocks.filter { it.kind != "sleep" }.forEach { appendLine("- " + blockLine(it)) }
            if (steps.isNotEmpty()) { appendLine("Developments:"); steps.forEach { appendLine("- $it") } }
            appendLine("How it felt by the evening: " + moodLine(evening, false).ifBlank { "ordinary" })
            if (chat != null) appendLine("Your notes on texting with ${character().userName.ifBlank { "them" }} that day: $chat")
        }
        val text = ask("diary", "diary_system", user).trim().removeSurrounding("\"")
        // The day was corrected while this was being written.
        if (text.isBlank() || account(d).let { it.plan != plan || it.happened != account.happened }) return false
        records.saveDiary(DiaryEntry(d.toString(), text))
        return true
    }

    /** The plan call: detail for today's plan, a step or two for the storylines, perhaps a new small one. */
    suspend fun planDay(d: LocalDate): Boolean {
        val code = ensureDay(d).takeIf { it.source != "nightly" } ?: return false
        val events = records.events(d.toString()).orEmpty()
        // The writer hears about plans, not about what is still to happen.
        val told = events.filter { it.block != null || it.at <= clock.now() }
        val activeReminders = Reminders(store, clock).active().filter { dateOf(it.at) == d }
        val dayLoops = store.records(Loops.KIND).mapNotNull { entry ->
            runCatching { lenientJson.decodeFromString(OpenLoop.serializer(), entry.second) }.getOrNull()
        }.filter { it.state == "open" && it.dueAt?.let { due -> dateOf(due) == d } == true }
        val c = cfg()
        val active = records.storylines().filter { it.active }
        val due = active.filter { it.nextStepOn <= d.toString() }.sortedBy { it.nextStepOn }.take(c.storyStepsPerNight)
        val wantNew = active.size < c.activeStoriesMin
        val user = buildString {
            appendLine(cardBrief())
            appendLine()
            appendLine("DATE: ${d.format(DateTimeFormatter.ofPattern("EEEE d MMMM yyyy", Locale.ENGLISH))}" +
                placeOn(d).let { if (it.isNotBlank()) ", in $it" else "" })
            weather(d)?.let { appendLine("Weather: ${it.conditions}, ${it.lowC.toInt()} to ${it.highC.toInt()}°C") }
            festivalsNear(d).forEach { (f, diff) -> appendLine(if (diff == 0L) "Today is ${f.name}." else "${f.name} is in $diff days.") }
            awayOn(d)?.let { appendLine("Away in ${it.place} (${it.reason}) until ${it.end}.") }
            illnessOn(d)?.let { appendLine("Unwell with ${it.what} (${it.start} to ${it.end}).") }
            records.diary(d.minusDays(1).toString())?.let { appendLine("Yesterday's diary: ${it.told()}") }
            appendLine()
            appendLine("TODAY'S PLAN FROM ITS ROUTINE (keep its shape; you may add detail and small changes):")
            DayAccounts.visible(code, events, clock.now()).blocks.forEach { b ->
                appendLine("- ${hm(b.start)}-${hm(b.end)} ${b.what} [kind ${b.kind.ifBlank { "other" }}, phone ${b.phone}]" +
                    (if (b.with.isNotBlank()) " with ${b.with}" else "") + (if (b.note.isNotBlank()) " ; note: ${b.note}" else ""))
            }
            if (told.isNotEmpty()) {
                appendLine("WHAT HAPPENS TODAY (keep each one, as a note on the block it falls in):")
                told.forEach { appendLine("- ${hm(it.at)} ${it.text}") }
            }
            if (activeReminders.isNotEmpty() || dayLoops.isNotEmpty()) {
                appendLine("COMMITMENTS ALREADY AGREED (keep these clear):")
                activeReminders.forEach { r ->
                    val what = listOf(r.about.trim(), r.text.trim()).filter { it.isNotBlank() }.distinct().joinToString(" — ")
                    appendLine("- ${hm(r.at)} reminder" + (if (what.isNotBlank()) ": $what" else ""))
                }
                dayLoops.forEach { l ->
                    appendLine("- ${l.what.trim()}" + (if (l.dueText.isNotBlank()) " (${l.dueText.trim()})" else ""))
                }
            }
            appendLine()
            appendLine("ITS PEOPLE:")
            val people = records.people()
            People.forReplies(people).forEach { appendLine("- ${it.name}: ${it.relation}; ${it.traits}") }
            if (active.isNotEmpty()) {
                appendLine("STORYLINES GOING ON:")
                active.forEach { s ->
                    appendLine("- [${s.id}] ${s.title} (${People.inStory(people, s)?.name ?: s.who}, ${s.kind}), now at ${Storyline.STAGES.getOrElse(s.stage) { "?" }}. " +
                        "So far: " + s.steps.takeLast(3).joinToString(" / ") { it.text })
                }
            }
            if (due.isNotEmpty()) appendLine("MOVE THESE ON BY ONE STEP TODAY: " + due.joinToString(", ") { it.id })
            appendLine(if (wantNew) "START ONE NEW SMALL STORYLINE." else "DON'T START A NEW STORYLINE.")
        }
        val text = ask("life_night", "life_night_system", user)
        // Their routine, a trip or the day itself changed while this was being written.
        if (records.plan(d.toString()) != code || records.events(d.toString()).orEmpty() != events) return false
        val o = extractJsonObject(text) ?: return false

        // The plan: painted over the routine's plan, inside its waking day, with its sleep kept.
        val sleep = code.blocks.lastOrNull { it.kind == "sleep" }
        val wake = sleepBlockOn(d.minusDays(1))?.end ?: code.blocks.first().start
        val dayEnd = sleep?.start ?: at(d.plusDays(1), LocalTime.MIDNIGHT)
        val blocks = o["plan"] as? JsonArray ?: return false
        val modelBlocks = blocks.mapNotNull { el ->
            val b = el as? JsonObject ?: return false
            fun s(k: String) = (b[k] as? JsonPrimitive)?.takeIf { it.isString }?.content?.trim().orEmpty()
            val st = runCatching { LocalTime.parse(s("start").padStart(5, '0')) }.getOrNull() ?: return false
            val en = runCatching { LocalTime.parse(s("end").padStart(5, '0')) }.getOrNull() ?: return false
            val start = at(d, st)
            val end = if (!en.isAfter(st)) at(d.plusDays(1), en) else at(d, en)
            if (s("what").isBlank()) return false
            if (s("kind") == "sleep") return@mapNotNull null
            val cs = max(start, wake)
            val ce = min(end, dayEnd)
            if (ce - cs < 5 * 60_000L) return@mapNotNull null
            PlanBlock(cs, ce, s("what").take(80), s("where").take(60), s("with").take(60), normPhone(s("phone")), s("kind"), "", s("note").take(200))
        }
        val storySteps = if ("steps" in o) o.modelObjects("steps") { step ->
            (step["id"] as? JsonPrimitive)?.takeIf { it.isString }?.content?.isNotBlank() == true &&
                (step["text"] as? JsonPrimitive)?.takeIf { it.isString }?.content?.isNotBlank() == true
        } else emptyList()
        val people = if ("new_people" in o) o.modelObjects("new_people") { person ->
            (person["name"] as? JsonPrimitive)?.takeIf { it.isString }?.content?.isNotBlank() == true
        } else emptyList()
        val newStory = when (val story = o["new_story"]) {
            null, kotlinx.serialization.json.JsonNull -> null
            is JsonObject -> story
            else -> return false
        }
        val covered = modelBlocks.sumOf { it.end - it.start }
        val plan = if (modelBlocks.size >= 3 && covered >= (dayEnd - wake) * 0.5) {
            val tl = code.blocks.toMutableList()
            modelBlocks.sortedByDescending { it.end - it.start }.forEach { paint(tl, it) }
            // The draft can't settle what nobody has settled.
            code.blocks.filter { it.kind == Occurrences.OPEN }.forEach { paint(tl, it) }
            withEvents(code.copy(blocks = tl.sortedBy { it.start }, source = "nightly"), events)
        } else code.copy(source = "nightly")

        // Keep the plan as the last write, and restore touched records if the pass fails.
        val before = linkedMapOf<Pair<String, String>, String?>()
        fun remember(kind: String, key: String) {
            val record = kind to key
            if (record !in before) before[record] = store.record(kind, key)
        }
        fun saveStory(story: Storyline) {
            remember(LifeRecords.K_STORY, story.id)
            records.saveStory(story)
        }
        try {
            // Storyline steps, only for the ones that were due, and at most one stage on.
            val byId = active.associateBy { it.id }
            storySteps.forEach { st ->
                val id = (st["id"] as? JsonPrimitive)?.content ?: return@forEach
                val s = byId[id]?.takeIf { it in due } ?: return@forEach
                val text2 = (st["text"] as? JsonPrimitive)?.content?.trim().orEmpty()
                if (text2.isBlank()) return@forEach
                // A small storyline can't grow into a big change of its own life step by step: that waits for your yes.
                val selfStory = s.who.isBlank() || s.who.equals("self", true) || s.who.equals(character().name, true)
                if (isBigStory(text2.lowercase(), selfStory) && !isBigStory("${s.title} ${s.kind}".lowercase(), selfStory)) {
                    saveStory(s.copy(nextStepOn = d.plusDays(pace(s.kind, d, s.id).toLong()).toString()))
                    return@forEach
                }
                val stage = ((st["stage"] as? JsonPrimitive)?.intOrNull ?: (s.stage + 1)).coerceIn(s.stage, min(4, s.stage + 1))
                val next = d.plusDays(pace(s.kind, d, s.id).toLong())
                saveStory(s.copy(stage = stage, steps = s.steps + StoryStep(d.toString(), stage, text2.take(300)),
                    nextStepOn = next.toString(), active = stage < 4))
            }
            // A finished storyline (aftermath reached) stops being active.
            records.storylines().filter { it.active && it.stage >= 4 }.forEach { saveStory(it.copy(active = false)) }

            // A new small storyline, never one of the big kinds (those wait for your yes, later).
            addPeople(JsonArray(people), 2) { person ->
                remember(LifeRecords.K_CAST, person.id)
                records.saveCast(person)
            }
            val ns = newStory
            if (wantNew && ns != null && records.storylines().count { it.active } < c.activeStoriesMax) {
                fun s(k: String) = (ns[k] as? JsonPrimitive)?.content?.trim().orEmpty()
                val kind = s("kind").lowercase().ifBlank { "other" }
                val about = (s("title") + " " + s("text") + " " + kind).lowercase()
                val self = s("who").isBlank() || s("who").equals("self", true) || s("who").equals(character().name, true)
                val big = isBigStory(about, self)
                if (!big && s("title").isNotBlank() && s("text").isNotBlank()) {
                    val id = records.newId("s")
                    val who = s("who").ifBlank { "self" }
                    saveStory(Storyline(id, s("title").take(80), who, kind, 0,
                        d.plusDays(pace(kind, d, id).toLong()).toString(), listOf(StoryStep(d.toString(), 0, s("text").take(300))),
                        whoId = if (self) "" else People.onlyOneNamed(records.people(), who)?.id.orEmpty()))
                }
            }
            remember(LifeRecords.K_PLAN, d.toString())
            records.savePlan(plan)
        } catch (e: Exception) {
            before.entries.toList().asReversed().forEach { (key, json) ->
                try {
                    store.putRecord(key.first, key.second, json)
                } catch (restore: Exception) {
                    restore.rethrowIfCancellation()
                    if (restore !== e) e.addSuppressed(restore)
                }
            }
            throw e
        }
        return true
    }

    /** A big change (its own job, home, relationship…; anyone's death or serious illness), in config or compiled words. */
    fun isBigStory(textLower: String, self: Boolean): Boolean {
        val c = cfg()
        return (self && (c.bigStoryKinds + BIG_FOR_SELF).any { textLower.contains(it) }) ||
            (c.bigForAnyone + BIG_FOR_ANYONE).any { textLower.contains(it) }
    }

    private fun pace(kind: String, d: LocalDate, id: String): Int {
        val r = cfg().storyPace[kind] ?: cfg().storyPace["other"] ?: listOf(3, 7)
        val lo = r.first(); val hi = r.getOrElse(1) { lo }
        return lo + seeded("pace", d, id).nextInt((hi - lo + 1).coerceAtLeast(1))
    }

    companion object {
        const val ALL_DAYS = "Mon,Tue,Wed,Thu,Fri,Sat,Sun"
        val PHONES = setOf("asleep", "away", "nearby", "people", "free")
        /** Stems that mark a big change of its own life, on top of the behaviour layer's list. */
        val BIG_FOR_SELF = listOf("new job", "job offer", "offer letter", "resign", "notice period", "handed in", "quit",
            "laid off", "fired", "promot", "new role", "new firm", "new company", "switching jobs", "leaving the studio",
            "moving", "move to", "moving out", "relocat", "new flat", "new apartment", "lease", "breakup", "break up",
            "broke up", "split up", "separat", "divorce", "ended things", "new relationship", "dating", "boyfriend",
            "girlfriend", "engaged", "propos", "wedding", "married", "pregnan", "baby", "visa", "abroad", "emigrat")
        val BIG_FOR_ANYONE = listOf("death", "died", "passed away", "funeral", "hospital", "icu", "serious illness",
            "cancer", "diagnos", "accident", "surgery")
        private const val MAX_GAP_DAYS = 60L
        /** Words for the part of a day, which on their own don't ask about an earlier one. */
        private val PASSING = Words.tokens("today tonight now morning afternoon evening night day time good free").toSet()
        const val KEY_DONE = "life.nightly_done"
        const val KEY_RETRY_AT = "life.nightly_retry_at"
        private const val RETRY_MS = 60 * 60_000L
        const val KEY_DRAFTED = "life.drafted"
        const val KEY_LAST = "life.last_nightly"
 
        /**
         * Round 4, A5b: a new card seeds only sleep (23:45 to 07:30, editable); unknown commitments are
         * flexible time, so no weekday job, commute or lunch is invented. Already configured seed hours
         * (anything typed, even if it matches the old defaults) keep one regular commitment block, labelled
         * neutrally until the week links it to an activity. Blank work days mean no work commitment.
         */
        fun defaultRoutine(s: SimpleSchedule): Routine {
            val all = "Mon,Tue,Wed,Thu,Fri,Sat,Sun"
            fun t(x: String, f: String) = runCatching { LocalTime.parse(x.trim().padStart(5, '0')) }.getOrElse { LocalTime.parse(f) }
            fun f(x: LocalTime) = x.format(DateTimeFormatter.ofPattern("HH:mm"))
            val blocks = mutableListOf(
                RoutineBlock(id = "blk_sleep", days = all, start = f(t(s.sleep, "23:45")), end = f(t(s.wake, "07:30")),
                    what = "asleep", where = "home", phone = "asleep", kind = "sleep", jitterMinutes = 20),
            )
            val wd = s.workDays.trim()
            if (wd.isNotEmpty() && s.workStart.isNotBlank() && s.workEnd.isNotBlank()) {
                val ws = t(s.workStart, "09:30"); val we = t(s.workEnd, "18:30")
                if (minutesOf(ws) != minutesOf(we)) {
                    val label = DayOfWeek.entries.filter { it in RoutineCheck.daysOf(wd) }
                        .joinToString(",") { it.getDisplayName(TextStyle.SHORT, Locale.ENGLISH) }
                    blocks += RoutineBlock(id = "blk_commitment", days = label, start = f(ws), end = f(we),
                        what = "Regular commitment", phone = if (s.workPhone.trim().equals("away", true)) "away" else "nearby",
                        kind = "work", jitterMinutes = 15)
                }
            }
            return Routine(blocks)
        }

        const val KEY_SLEEP_TRANSLATED = "life.routine_sleep_translated"
        const val KEY_ZONE = "life.zone"

        private fun minutesOf(t: LocalTime): Int = t.hour * 60 + t.minute
    }
}

internal class IllnessDrawMarkers(private val store: Store) {
    private var prunedOn: LocalDate? = null

    fun prune(today: LocalDate) {
        if (prunedOn == today) return
        // Feelings can backfill two days. Neither planning ahead nor replanning moves this cutoff.
        val cutoff = today.minusDays(2).toString()
        if (store.get(KEY_MIGRATED) == null) {
            // Old installs stored these as individual settings. Recover the dates from their plans.
            store.records(LifeRecords.K_PLAN).forEach { (day, _) ->
                val key = "$K_DRAW.$day"
                if (store.get(key) != null) {
                    if (day >= cutoff) store.putRecord(K_DRAW, day, "1")
                    store.put(key, null)
                }
            }
            store.put(KEY_MIGRATED, "1")
        }
        store.records(K_DRAW).forEach { (day, _) ->
            if (day < cutoff) store.putRecord(K_DRAW, day, null)
        }
        prunedOn = today
    }

    fun markIfNew(d: LocalDate, today: LocalDate, hasEvents: () -> Boolean): Boolean {
        val day = d.toString()
        val legacyKey = "$K_DRAW.$day"
        // A legacy marker can outlive its plan if an earlier replan removed that plan.
        val legacy = store.get(legacyKey) != null
        if (store.record(K_DRAW, day) != null) {
            if (legacy) store.put(legacyKey, null)
            return false
        }
        val recent = !d.isBefore(today.minusDays(2))
        if (recent) store.putRecord(K_DRAW, day, "1")
        if (legacy) store.put(legacyKey, null)
        // Events are saved after the illness check and survive replans, even for an empty draw.
        return !legacy && (recent || !hasEvents())
    }

    companion object {
        const val K_DRAW = "life.illness_drawn"
        private const val KEY_MIGRATED = "life.illness_draws_migrated"
    }
}

internal fun awakeHours(now: Long, wake: Long, sleeps: List<PlanBlock>): Double {
    val sleepStart = sleeps.filter { it.start >= wake && now >= it.start && now < it.end }
        .minOfOrNull { it.start }
    return ((sleepStart ?: now) - wake) / 3_600_000.0
}

internal fun drawWeather(d: LocalDate, place: String, m: MonthClimate, rnd: Random, prior: Pair<MonthClimate, Random>?): Weather {
    fun rainChance(month: MonthClimate, date: LocalDate) = (month.rainDays / date.lengthOfMonth()).coerceIn(0.0, 0.95)
    fun round1(x: Double) = Math.round(x * 10) / 10.0

    // Use yesterday's base draw, without recursively applying its own carryover or reading the cache.
    var previousOffset = 0.0
    var previousRain = false
    if (prior != null) {
        val (month, previousRandom) = prior
        previousOffset = (0.8 * gaussian(previousRandom)).coerceIn(-2.5, 2.5)
        previousRain = previousRandom.nextDouble() < rainChance(month, d.minusDays(1)) * 0.85
    }
    val offset = (0.6 * previousOffset + 0.8 * gaussian(rnd)).coerceIn(-2.5, 2.5)
    val swing = max(1.0, (m.highC - m.lowC) * 0.18)
    val p = rainChance(m, d)
    val rain = rnd.nextDouble() < if (previousRain) min(0.95, p * 1.5 + 0.1) else p * 0.85
    val cond = if (rain) listOf("light rain", "showers", "rain on and off", "heavy rain")[
        (rnd.nextDouble() * if (m.rainDays > 15) 4 else 3).toInt().coerceAtMost(3)]
    else m.conditions.ifEmpty { listOf("clear") }.let { it[rnd.nextInt(it.size)] }
    val low = round1(m.lowC + offset * swing)
    val high = max(low, round1(m.highC + offset * swing - if (rain) 1.5 else 0.0))
    return Weather(d.toString(), place, low, high, rain, cond, offset)
}

private fun gaussian(rnd: Random): Double {
    val u = max(rnd.nextDouble(), 1e-9)
    return sqrt(-2 * ln(u)) * kotlin.math.cos(2 * Math.PI * rnd.nextDouble())
}
