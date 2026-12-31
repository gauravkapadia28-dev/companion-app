package com.companionapp.core

import kotlinx.serialization.Serializable
import java.time.LocalDate

/** What the screens for people, visits and stays do with what was typed. Nothing here saves. */

/** The fields typed for one person. For a joined person they are what was added to the two of them together. */
@Serializable
data class PersonForm(
    val name: String = "",
    /** The old name was a typo, so it shouldn't go on finding them. */
    val typo: Boolean = false,
    val traits: String = "",
    val notes: String = "",
    val nickname: String = "",
    val nicknameForThem: String = "",
) {
    /** Writes only what differs from [opened], so a change made elsewhere while the page was open stays. */
    fun apply(book: PeopleBook, id: String, opened: PersonForm = of(book, id)): PeopleBook {
        val target = target(book, id)
        val renamed = if (name.trim() == opened.name || name.trim() == record(book, id).name) book else People.rename(book, target, name, typo)
        return People.edit(renamed, target) {
            fun pick(typed: String, was: String, now: String) = if (typed == was) now else typed.trim()
            it.copy(traits = pick(traits, opened.traits, it.traits), notes = pick(notes, opened.notes, it.notes),
                nickname = pick(nickname, opened.nickname, it.nickname),
                nicknameForThem = pick(nicknameForThem, opened.nicknameForThem, it.nicknameForThem))
        }
    }

    companion object {
        fun join(book: PeopleBook, id: String): PersonJoin? =
            book.joins.firstOrNull { it.active && (it.id == id || id in it.members) }

        /** The record that edits to the person [id] is part of go to. */
        fun target(book: PeopleBook, id: String): String = join(book, id)?.id ?: id

        private fun record(book: PeopleBook, id: String): CastMember =
            join(book, id)?.own ?: book.cast.first { it.id == id }

        fun of(book: PeopleBook, id: String): PersonForm = record(book, id).let {
            PersonForm(it.name, false, it.traits, it.notes, it.nickname, it.nicknameForThem)
        }

        /** Every role of the person [id] is part of, each with the record it was entered against. */
        fun roles(book: PeopleBook, id: String): List<Pair<String, PersonRole>> {
            val join = join(book, id)
                ?: return book.cast.filter { it.id == id }.flatMap { m -> People.roles(m).map { m.id to it } }
            val own = book.joins.filter { join.members.containsAll(it.members) }.map { it.id to it.own }
            return (book.cast.filter { it.id in join.members }.map { it.id to it } + own)
                .flatMap { (source, m) -> People.roles(m).map { source to it } }
        }
    }
}

/** One visit as typed, and whether it is for this time or from now on. */
data class VisitForm(
    val start: String,
    val end: String,
    val what: String,
    val where: String = "",
    /** The day it happens on. */
    val on: String = "",
    val skipped: Boolean = false,
    val undecided: Boolean = false,
    val future: Boolean = false,
) {
    fun apply(t: Timetable, o: Occurrence): TimetableResult {
        val day = Occurrences.date(on.ifBlank { o.date.toString() })
            ?: return TimetableResult(problem = "Dates look like 2026-12-20.")
        fun time(s: String) = if (s.isBlank()) "" else WeekRoutine.normTime(s.trim())
        val old = t.changes.firstOrNull { it.key == o.key }
        if (!future) {
            fun changed(typed: String, usual: String) = typed.trim().takeIf { it != usual }
            return TimetableEdit.changeOne(t, OccurrenceChange(
                o.usual.id, o.patternDate.toString(), skipped = skipped, undecided = undecided,
                toDate = if (day == o.patternDate) "" else day.toString(),
                start = time(start).takeIf { it != o.usual.start }, end = time(end).takeIf { it != o.usual.end },
                what = changed(what, o.usual.what), where = changed(where, o.usual.where),
                with = old?.with, phone = old?.phone, anywhere = old?.anywhere,
            ))
        }
        if (skipped || undecided) return TimetableResult(problem = "Skipping and Undecided are for just this visit.")
        if (Occurrences.isExtra(o.usual)) return TimetableResult(problem = "A one-off visit can only be changed on its own.")
        val days = if (day == o.date) o.usual.days else {
            val kept = RoutineCheck.daysOf(o.usual.days) - o.patternDate.dayOfWeek + day.dayOfWeek
            kept.sorted().joinToString(",") { it.getDisplayName(java.time.format.TextStyle.SHORT, java.util.Locale.ENGLISH) }
        }
        // The change already made to this visit is replaced by what is typed now.
        return TimetableEdit.changeFrom(t.copy(changes = t.changes.filterNot { it.key == o.key }), o.usual.id,
            minOf(o.patternDate, day), o.usual.copy(start = start.trim(), end = end.trim(), what = what.trim(), where = where.trim(), days = days))
    }

    companion object {
        fun of(o: Occurrence) = VisitForm(o.block.start, o.block.end, o.block.what, o.block.where, o.date.toString(),
            undecided = o.undecided)
    }
}

/** One visit a stay would miss, and whether they still do it from there. */
data class StayVisit(val visit: Occurrence, val keep: Boolean)

object StayPlan {
    fun visits(stay: LocationPeriod, t: Timetable): List<StayVisit> {
        val kept = t.changes.filter { it.anywhere == true }.map { it.key }.toSet()
        val plain = t.copy(changes = t.changes.map { if (it.key in kept) it.copy(anywhere = null) else it })
        return Homes.missed(stay, plain).map { StayVisit(it, it.key in kept) }
    }

    /** [keep] holds the keys of the visits they still do. The rest pause with the trip, as they would anyway. */
    fun apply(stay: LocationPeriod, t: Timetable, keep: Set<String>): Timetable = visits(stay, t).fold(t) { now, v ->
        val wanted = v.visit.key in keep
        if (wanted == v.keep || v.visit.key.isBlank()) return@fold now
        val change = now.changes.firstOrNull { it.key == v.visit.key }
            ?: OccurrenceChange(v.visit.usual.id, v.visit.patternDate.toString())
        TimetableEdit.changeOne(now, change.copy(anywhere = if (wanted) true else null)).after ?: now
    }

    /** Typed dates, or null when they can't be read. */
    fun day(text: String): LocalDate? = Occurrences.date(text)
}
