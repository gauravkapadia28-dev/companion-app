package com.companionapp.core

import java.time.LocalDate
import java.time.LocalDateTime
import java.time.format.TextStyle
import java.util.Locale

/** Their activities, the usual week and its one-off changes, edited and saved together. */
data class Timetable(
    val week: WeekPlan,
    val routine: Routine,
    val links: WeekLinks,
    val changes: List<OccurrenceChange> = emptyList(),
) {
    fun block(blockId: String): RoutineBlock? = routine.blocks.firstOrNull { it.id == blockId && blockId.isNotBlank() }
    fun startingOn(d: LocalDate): List<Occurrence> = Occurrences.startingOn(d, routine, changes)
}

/** Time to keep after the job goes, with what it's for now. */
data class KeptTime(val blockId: String, val what: String, val phone: String = "nearby")

/** A change to look at before saving, or the reason it can't be made. Nothing is written until it is saved. */
data class TimetableResult(val after: Timetable? = null, val lines: List<String> = emptyList(), val problem: String? = null) {
    val ok: Boolean get() = after != null
}

object TimetableEdit {
    private fun no(problem: String) = TimetableResult(problem = problem)
    private const val GONE = "That activity is no longer there."
    private const val NO_BLOCK = "Those hours are no longer there."

    private fun linked(t: Timetable, activityId: String) = WeekRoutine.refs(activityId, t.routine, t.links).map { it.block }
    private fun name(a: WeekActivity) = if (a.label.isBlank()) a.title else "${a.title} (${a.label})"
    private fun earlier(a: String, b: LocalDate): String = Occurrences.date(a)?.let { minOf(it, b) }?.toString() ?: b.toString()

    /** The kept slot becomes its own time from [from] on, with no tie to the job. */
    private fun keep(routine: Routine, was: List<RoutineBlock>, keep: List<KeptTime>, from: LocalDate): Routine =
        keep.fold(routine) { r, k ->
            val b = was.firstOrNull { it.id == k.blockId && !Occurrences.isExtra(it) && !Occurrences.ended(it, from) } ?: return@fold r
            r.copy(blocks = r.blocks + b.copy(id = WeekRoutine.nextBlockId(r), what = k.what.trim().ifBlank { "Busy" },
                where = "", with = "", kind = "", feel = "", phone = k.phone,
                firstDay = maxOf(Occurrences.date(b.firstDay) ?: from, from).toString()))
        }

    /**
     * The job ended: [lastDay] is the day its last shift starts, and that shift still runs to its end. Earlier
     * shifts stay, later ones go, including cover and shifts moved past the last day.
     */
    fun end(t: Timetable, activityId: String, lastDay: LocalDate, today: LocalDate, note: String = "", keep: List<KeptTime> = emptyList()): TimetableResult {
        val a = t.week.activity(activityId) ?: return no(GONE)
        val was = linked(t, activityId)
        val ids = was.map { it.id }.toSet()
        val never = was.filter { !Occurrences.started(it, lastDay) }.map { it.id }.toSet()
        val left = WeekRoutine.without(t.routine) { it.id in never }
        val blocks = left.blocks.map { if (it.id in ids) it.copy(lastDay = earlier(it.lastDay, lastDay)) else it }
        val changes = t.changes.filterNot { it.blockId in never }.map { c ->
            if (c.blockId in ids && (Occurrences.date(c.toDate) ?: LocalDate.MIN) > lastDay)
                OccurrenceChange(c.blockId, c.date, skipped = true) else c
        }
        val week = t.week.copy(activities = t.week.activities.map {
            if (it.id != activityId) it
            else it.copy(lastDay = lastDay.toString(), past = lastDay < today, pastNote = note.trim().ifBlank { it.pastNote })
        })
        val links = never.fold(t.links) { l, id -> l.withoutBlock("id:$id") }
        val routine = keep(left.copy(blocks = blocks), was, keep, lastDay.plusDays(1))
        return TimetableResult(Timetable(week, routine, links, changes), buildList {
            add("${name(a)} moves to past activities after ${day(lastDay)}. Earlier shifts stay.")
            if (was.isNotEmpty()) add("These hours end: " + was.joinToString(", ") { WeekRoutine.label(it) })
            addAll(keep.map { k -> "Kept as ${k.what.trim().ifBlank { "Busy" }}: " + was.filter { it.id == k.blockId }.joinToString { WeekRoutine.label(it) } })
        })
    }

    /** They never had this job: it leaves the past as well. [prose] is only checked, never rewritten. */
    fun mistake(t: Timetable, activityId: String, today: LocalDate, prose: String = "", keep: List<KeptTime> = emptyList()): TimetableResult {
        val was = linked(t, activityId)
        val removal = WeekEdit.removalPreview(t.week, activityId, t.links, t.routine)
        val a = removal.activity ?: return no(GONE)
        val applied = WeekEdit.applyRemoval(removal, t.links, t.routine, removeBlocks = true)
        val ids = was.map { it.id }.toSet()
        val routine = keep(checkNotNull(applied.routine), was, keep, today)
        val mentioned = Words.tokens(a.title).filter { it.length > 2 && it in Words.tokens(prose) }
        return TimetableResult(Timetable(applied.week, routine, applied.links, t.changes.filterNot { it.blockId in ids }), buildList {
            add("${name(a)} is removed, from their past too.")
            if (was.isNotEmpty()) add("These hours go: " + was.joinToString(", ") { WeekRoutine.label(it) })
            if (mentioned.isNotEmpty()) add("Your own words still mention ${mentioned.joinToString(", ")}. They stay as you wrote them.")
        })
    }

    /** One shift ended and the job goes on. */
    fun endBlock(t: Timetable, blockId: String, lastDay: LocalDate): TimetableResult {
        val b = t.block(blockId) ?: return no(NO_BLOCK)
        if (!Occurrences.started(b, lastDay)) return no("That's before it started.")
        return TimetableResult(edited(t, b.copy(lastDay = earlier(b.lastDay, lastDay))),
            listOf("${WeekRoutine.label(b)} ends after ${day(lastDay)}."))
    }

    private fun edited(t: Timetable, b: RoutineBlock) =
        t.copy(routine = t.routine.copy(blocks = t.routine.blocks.map { if (it.id == b.id) b else it }))

    /** Something changed and nobody has said what. The last hours stay visible but nothing relies on them. */
    fun hold(t: Timetable, activityId: String, blockId: String? = null): TimetableResult {
        val a = t.week.activity(activityId) ?: return no(GONE)
        val ids = linked(t, activityId).map { it.id }.filter { blockId == null || it == blockId }.toSet()
        if (blockId != null && ids.isEmpty()) return no(NO_BLOCK)
        return TimetableResult(t.copy(
            routine = t.routine.copy(blocks = t.routine.blocks.map { if (it.id in ids) it.copy(check = true) else it }),
            links = t.links.setMode(activityId, WeekKindsHours.CHECK)), listOf("${name(a)}: hours to check."))
    }

    /** Whether a trip leaves this in place, such as a class they join online. */
    fun setAnywhere(t: Timetable, blockId: String, anywhere: Boolean): TimetableResult {
        val b = t.block(blockId) ?: return no(NO_BLOCK)
        return TimetableResult(edited(t, b.copy(anywhere = anywhere)), listOf(if (anywhere) "${b.what} carries on during trips." else "${b.what} pauses during trips."))
    }

    /** The old hours turned out to be right. */
    fun settle(t: Timetable, blockId: String): TimetableResult {
        val b = t.block(blockId) ?: return no(NO_BLOCK)
        val next = edited(t, b.copy(check = false))
        return TimetableResult(next.copy(links = settled(next.links, next.routine, blockId)), listOf(WeekRoutine.label(b.copy(check = false))))
    }

    /** Once none of an activity's hours are left to check, it is a regular activity again. */
    internal fun settled(links: WeekLinks, routine: Routine, blockId: String): WeekLinks {
        val owner = links.ownerOf("id:$blockId") ?: return links
        val waiting = WeekRoutine.refs(owner, routine, links).any { it.block.check }
        return if (waiting || links.modeFor(owner) != WeekKindsHours.CHECK) links else links.setMode(owner, WeekKindsHours.REGULAR)
    }

    /** Just this visit: moved, skipped, changed or left undecided. A change that says nothing puts it back to usual. */
    fun changeOne(t: Timetable, change: OccurrenceChange): TimetableResult {
        val b = t.block(change.blockId) ?: return no(NO_BLOCK)
        val on = Occurrences.date(change.date)
        if (on == null || !Occurrences.runsOn(b, on)) return no("There's no visit on that day.")
        if (change.toDate.isNotBlank() && Occurrences.date(change.toDate) == null) return no("Dates look like 2026-12-20.")
        if (change.start != null || change.end != null)
            RoutineCheck.timeProblem(change.start ?: b.start, change.end ?: b.end)?.let { return no(it) }
        val rest = t.changes.filterNot { it.key == change.key }
        return TimetableResult(t.copy(changes = if (change.isUsual) rest else rest + change), listOf(when {
            change.isUsual -> "${b.what} on ${day(on)} is back to usual."
            change.skipped -> "${b.what} on ${day(on)} is skipped. Other visits stay."
            change.undecided -> "${b.what} on ${day(on)} is undecided. Other visits stay."
            Occurrences.date(change.toDate).let { it != null && it != on } ->
                "${b.what} moves from ${day(on)} to ${day(checkNotNull(Occurrences.date(change.toDate)))}. Other visits stay."
            else -> "${b.what} on ${day(on)} changes. Other visits stay."
        }))
    }

    /** Keeps both sides of a clash without saying which one happens. */
    fun undecided(t: Timetable, overlap: Overlap): TimetableResult = listOf(overlap.first, overlap.second)
        .fold(TimetableResult(t)) { r, o ->
            val now = r.after ?: return@fold r
            val old = now.changes.firstOrNull { it.key == o.key } ?: OccurrenceChange(o.usual.id, o.patternDate.toString())
            changeOne(now, old.copy(undecided = true)).let { it.copy(lines = r.lines + it.lines) }
        }

    /**
     * This and future visits: the pattern up to [from] stays in the past and [updated] carries on from there.
     * One-off changes follow when the new pattern still has a visit that day; the others are named in the preview.
     */
    fun changeFrom(t: Timetable, blockId: String, from: LocalDate, updated: RoutineBlock): TimetableResult {
        val old = t.block(blockId) ?: return no(NO_BLOCK)
        if (Occurrences.ended(old, from)) return no("Those hours have already ended.")
        RoutineCheck.timeProblem(updated.start, updated.end)?.let { return no(it) }
        if (updated.what.isBlank()) return no("Say what they're doing.")
        if (updated.days.isBlank()) return no("Choose at least one day.")
        val whole = Occurrences.date(old.firstDay)?.let { from <= it } ?: false
        val next = updated.copy(id = if (whole) old.id else WeekRoutine.nextBlockId(t.routine), check = false, jitterMinutes = 0,
            start = WeekRoutine.normTime(updated.start), end = WeekRoutine.normTime(updated.end),
            firstDay = if (whole) old.firstDay else from.toString(), lastDay = old.lastDay)
        val others = t.routine.blocks.map { if (it.id == old.id && !whole) it.copy(lastDay = from.minusDays(1).toString()) else it }
            .filterNot { whole && it.id == old.id }
        RoutineCheck.clash(others, next)?.let { return no("These times clash with \"$it\". Nothing was changed.") }
        val routine = t.routine.copy(blocks = if (whole) t.routine.blocks.map { if (it.id == old.id) next else it } else others + next)
        val dropped = mutableListOf<OccurrenceChange>()
        val changes = t.changes.mapNotNull { c ->
            val on = Occurrences.date(c.date)
            when {
                c.blockId != old.id || on == null || on < from -> c
                Occurrences.runsOn(next, on) -> c.copy(blockId = next.id)
                else -> { dropped += c; null }
            }
        }
        val owner = t.links.ownerOf(WeekRoutine.key(old))
        val linked = if (owner == null) t.links else t.links.copy(links = t.links.links.filterNot { it.blockKey == "id:${next.id}" } + WeekRoutineLink(owner, "id:${next.id}"))
        // The part that is over has nothing left to check.
        val clean = routine.copy(blocks = routine.blocks.map { if (it.id == old.id) it.copy(check = false) else it })
        return TimetableResult(Timetable(t.week, clean, settled(linked, clean, next.id), changes), buildList {
            add("From ${day(from)}: ${WeekRoutine.label(next.copy(firstDay = "", lastDay = ""))}")
            val dates = Occurrences.nextDates(clean, changes, next.id, from)
            if (dates.isNotEmpty()) add("Next: " + dates.joinToString(", ") { day(it) })
            if (dropped.isNotEmpty()) add("One-off changes that no longer apply: " + dropped.joinToString(", ") { day(LocalDate.parse(it.date)) })
        })
    }

    /** One more visit on one date, such as covering a shift. The usual week stays; check [Occurrences.overlaps] before saving. */
    fun addOnce(t: Timetable, date: LocalDate, block: RoutineBlock, activityId: String? = null): TimetableResult {
        RoutineCheck.timeProblem(block.start, block.end)?.let { return no(it) }
        val what = block.what.trim().ifBlank { activityId?.let { t.week.activity(it)?.title }.orEmpty() }
        if (what.isBlank()) return no("Say what they're doing.")
        val b = block.copy(id = WeekRoutine.nextBlockId(t.routine), what = what, jitterMinutes = 0, chance = 1.0,
            days = date.dayOfWeek.getDisplayName(TextStyle.SHORT, Locale.ENGLISH), firstDay = date.toString(), lastDay = date.toString(),
            start = WeekRoutine.normTime(block.start), end = WeekRoutine.normTime(block.end))
        val links = if (activityId == null) t.links else t.links.copy(links = t.links.links + WeekRoutineLink(activityId, "id:${b.id}"))
        return TimetableResult(t.copy(routine = t.routine.copy(blocks = t.routine.blocks + b), links = links),
            listOf("$what on ${day(date)} only."))
    }

    /** Whether the activity belongs to the past at [at]. The last shift counts until it ends, even past midnight. */
    fun isPastAt(t: Timetable, activityId: String, at: LocalDateTime): Boolean {
        val a = t.week.activity(activityId) ?: return true
        val last = Occurrences.date(a.lastDay) ?: return a.past
        if (at.toLocalDate() <= last) return false
        val ids = linked(t, activityId).map { it.id }.toSet()
        return t.startingOn(last).filter { it.usual.id in ids }.none { o -> o.span()?.let { at < it.second } ?: false }
    }

    private fun day(d: LocalDate) = d.dayOfWeek.getDisplayName(TextStyle.SHORT, Locale.ENGLISH) + " " + d.dayOfMonth + " " +
        d.month.getDisplayName(TextStyle.SHORT, Locale.ENGLISH)
}
