package com.companionapp.core

import kotlinx.serialization.Serializable
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime

/**
 * One visit that differs from its usual pattern. [date] is the day the pattern puts it on, which with
 * [blockId] names the visit whatever happens to it. A null field stays as usual.
 */
@Serializable
data class OccurrenceChange(
    val blockId: String,
    val date: String,
    val skipped: Boolean = false,
    /** It clashes with something and nobody has said which one happens. */
    val undecided: Boolean = false,
    val toDate: String = "",
    val start: String? = null,
    val end: String? = null,
    val what: String? = null,
    val where: String? = null,
    val with: String? = null,
    val phone: String? = null,
    /** Kept, or missed, just this once while they're away. */
    val anywhere: Boolean? = null,
) {
    val key: String get() = Occurrences.key(blockId, date)
    val isUsual: Boolean get() = this == OccurrenceChange(blockId, date)
}

/** One visit on the day it starts, with its one-off change applied. A visit past midnight is still one visit. */
data class Occurrence(
    val index: Int,
    /** The block as the weekly pattern has it. */
    val usual: RoutineBlock,
    /** The block as it is this time. */
    val block: RoutineBlock,
    val patternDate: LocalDate,
    val date: LocalDate,
    val undecided: Boolean = false,
    val changed: Boolean = false,
) {
    val key: String get() = if (usual.id.isBlank()) "" else Occurrences.key(usual.id, patternDate.toString())
    val startUnknown: Boolean get() = block.start.isBlank()
    /** Nobody can say they're there, or free, on the strength of this. */
    val open: Boolean get() = undecided || block.check || startUnknown

    /** Null while a time is missing or unreadable. */
    fun span(): Pair<LocalDateTime, LocalDateTime>? {
        val s = Occurrences.time(block.start) ?: return null
        val e = Occurrences.time(block.end) ?: return null
        return date.atTime(s) to (if (e > s) date else date.plusDays(1)).atTime(e)
    }
}

/** Two visits that share some time. */
data class Overlap(val first: Occurrence, val second: Occurrence, val from: LocalDateTime, val to: LocalDateTime)

/** The one place that says which visits a date has. */
object Occurrences {
    const val OPEN = "open"

    fun key(blockId: String, date: String) = "$blockId@$date"
    fun time(t: String): LocalTime? = runCatching { LocalTime.parse(t.trim().padStart(5, '0')) }.getOrNull()
    fun date(d: String): LocalDate? = d.trim().takeIf { it.isNotEmpty() }?.let { runCatching { LocalDate.parse(it) }.getOrNull() }

    /** A block that stands for a single date, such as cover for a colleague. */
    fun isExtra(b: RoutineBlock): Boolean = b.firstDay.isNotBlank() && b.firstDay == b.lastDay
    fun started(b: RoutineBlock, d: LocalDate): Boolean = date(b.firstDay)?.let { d >= it } ?: true
    fun ended(b: RoutineBlock, d: LocalDate): Boolean = date(b.lastDay)?.let { d > it } ?: false
    /** Part of the ordinary week on [d]. */
    fun isUsual(b: RoutineBlock, d: LocalDate): Boolean = !isExtra(b) && started(b, d) && !ended(b, d)
    fun runsOn(b: RoutineBlock, d: LocalDate): Boolean =
        started(b, d) && !ended(b, d) && d.dayOfWeek in RoutineCheck.daysOf(b.days)

    /** Every visit that starts on [d]: skipped ones are gone and moved ones are on their new day. */
    fun startingOn(d: LocalDate, routine: Routine, changes: List<OccurrenceChange> = emptyList()): List<Occurrence> {
        val byKey = changes.associateBy { it.key }
        return routine.blocks.flatMapIndexed { i, b ->
            val out = mutableListOf<Occurrence>()
            if (runsOn(b, d)) {
                val c = if (b.id.isBlank()) null else byKey[key(b.id, d.toString())]
                if (c == null) out += Occurrence(i, b, b, d, d)
                else if (!c.skipped && (date(c.toDate) ?: d) == d) out += changed(i, b, c, d, d)
            }
            for (c in changes) {
                if (c.blockId != b.id || b.id.isBlank() || c.skipped || date(c.toDate) != d) continue
                val from = date(c.date) ?: continue
                if (from != d && runsOn(b, from)) out += changed(i, b, c, from, d)
            }
            out
        }
    }

    private fun changed(i: Int, b: RoutineBlock, c: OccurrenceChange, from: LocalDate, on: LocalDate) = Occurrence(
        i, b, b.copy(start = c.start ?: b.start, end = c.end ?: b.end, what = c.what ?: b.what, where = c.where ?: b.where,
            with = c.with ?: b.with, phone = c.phone ?: b.phone, anywhere = c.anywhere ?: b.anywhere, check = b.check && c.start == null && c.end == null),
        from, on, c.undecided, changed = true)

    /** The next dates [blockId] would run on, for a preview. */
    fun nextDates(routine: Routine, changes: List<OccurrenceChange>, blockId: String, from: LocalDate, count: Int = 4): List<LocalDate> =
        generateSequence(from) { it.plusDays(1) }.take(count * 7 + 7)
            .filter { d -> startingOn(d, routine, changes).any { it.usual.id == blockId } }.take(count).toList()

    /** Visits that share time, where at least one starts on [d]. Visits with an unknown start aren't compared. */
    fun overlaps(d: LocalDate, routine: Routine, changes: List<OccurrenceChange> = emptyList()): List<Overlap> {
        val all = listOf(d.minusDays(1), d, d.plusDays(1)).flatMap { startingOn(it, routine, changes) }
        val out = mutableListOf<Overlap>()
        for (i in all.indices) for (j in i + 1 until all.size) {
            val a = all[i]; val b = all[j]
            if (a.date != d && b.date != d) continue
            val x = a.span() ?: continue; val y = b.span() ?: continue
            val from = maxOf(x.first, y.first); val to = minOf(x.second, y.second)
            if (from < to) out += Overlap(a, b, from, to)
        }
        return out
    }

    /** What to call visits nobody can place, without saying where they are. */
    fun openLabel(visits: List<Occurrence>): String {
        fun name(o: Occurrence) = o.block.what + if (o.block.where.isBlank() || o.block.what.contains(o.block.where, true)) "" else " (${o.block.where})"
        val undecided = visits.filter { it.undecided }.map(::name).distinct()
        val check = visits.filter { !it.undecided && !it.startUnknown }.map { it.block.what }.distinct()
        val late = visits.filter { !it.undecided && it.startUnknown }.distinctBy { it.key + it.block.what }
        return listOfNotNull(
            undecided.takeIf { it.isNotEmpty() }?.let { "undecided: " + it.joinToString(" or ") },
            check.takeIf { it.isNotEmpty() }?.let { it.joinToString(", ") + ", hours to check" },
            late.takeIf { it.isNotEmpty() }?.joinToString("; ") { "${it.block.what}, ends at ${it.block.end}, start unknown" },
        ).joinToString("; ")
    }

    /** True when two block date ranges share a day with [shift] days between their start days. */
    fun datesMeet(a: RoutineBlock, b: RoutineBlock, shift: Long): Boolean {
        val aDays = RoutineCheck.daysOf(a.days); val bDays = RoutineCheck.daysOf(b.days)
        val from = listOfNotNull(date(a.firstDay), date(b.firstDay)?.minusDays(shift)).maxOrNull()
        val to = listOfNotNull(date(a.lastDay), date(b.lastDay)?.minusDays(shift)).minOrNull()
        val start = from ?: to?.minusDays(6) ?: LocalDate.of(2026, 1, 5)
        return (0L..6L).map { start.plusDays(it) }.any { d ->
            (to == null || d <= to) && d.dayOfWeek in aDays && d.plusDays(shift).dayOfWeek in bDays
        }
    }

    /**
     * A redrafted routine that keeps what the draft can't express: a block it left alone keeps its ID and dates,
     * and blocks that have ended or stand for one date stay.
     */
    fun carryOver(old: Routine?, new: Routine, today: LocalDate): Routine {
        if (old == null) return new
        val left = old.blocks.toMutableList()
        fun take(match: (RoutineBlock) -> Boolean): RoutineBlock? =
            left.firstOrNull { isUsual(it, today) && match(it) }?.also { left.remove(it) }
        val kept = new.blocks.map { b ->
            val sameDays = { o: RoutineBlock -> RoutineCheck.daysOf(o.days) == RoutineCheck.daysOf(b.days) }
            val o = take { sameDays(it) && it.what.equals(b.what, true) && it.start == b.start && it.end == b.end }
                ?: take { sameDays(it) && it.what.equals(b.what, true) } ?: return@map b
            b.copy(id = o.id, anywhere = o.anywhere, firstDay = o.firstDay, lastDay = o.lastDay,
                check = o.check && o.start == b.start && o.end == b.end)
        }
        return old.copy(blocks = kept + left.filter { !isUsual(it, today) })
    }
}
