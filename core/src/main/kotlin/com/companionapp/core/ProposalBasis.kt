package com.companionapp.core

import kotlinx.serialization.Serializable
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

/** A job as it stood when a change was suggested, with its usual hours. */
@Serializable
data class BasisJob(val id: String, val title: String, val hours: List<String> = emptyList())

/** What their life looked like when a change was suggested, on the day it would start. */
@Serializable
data class ProposalBasis(
    val fields: Map<String, String> = emptyMap(),
    /** Null when the change isn't about work. */
    val jobs: List<BasisJob>? = null,
)

/** Whether a suggested change still fits the life it was made for. */
object ProposalCheck {
    const val REVIEW = "review"
    private val WORK = listOf("work", "job", "career", "promot", "business")

    private fun aboutWork(p: Proposal) = "work" in p.edits || WORK.any { p.category.contains(it, true) }
    private fun day(p: Proposal, today: LocalDate): LocalDate = Occurrences.date(p.startsOn.orEmpty()) ?: today
    private fun pretty(d: LocalDate) = d.format(DateTimeFormatter.ofPattern("EEE d MMM", Locale.ENGLISH))

    private fun jobsOn(t: Timetable, d: LocalDate): List<BasisJob> = t.week.activities
        .filter { a -> a.kind in setOf(WeekKinds.JOB, WeekKinds.INDEPENDENT) && (Occurrences.date(a.lastDay)?.let { d <= it } ?: !a.past) }
        .map { a ->
            BasisJob(a.id, a.title, WeekRoutine.refs(a.id, t.routine, t.links).map { it.block }.filter { Occurrences.isUsual(it, d) }
                .map { WeekRoutine.label(it.copy(firstDay = "", lastDay = "")) }.sorted())
        }

    fun basis(p: Proposal, t: Timetable, today: LocalDate, field: (String) -> String): ProposalBasis {
        val fields = p.edits.keys + (if (aboutWork(p)) setOf("work") else emptySet())
        return ProposalBasis(fields.associateWith(field), if (aboutWork(p)) jobsOn(t, day(p, today)) else null)
    }

    /** Why [p] can't go ahead as it was suggested, or null while it fits. One saved before this was kept is taken as it is. */
    fun problem(p: Proposal, t: () -> Timetable, today: LocalDate, field: (String) -> String): String? {
        val b = p.basis ?: return null
        val start = day(p, today)
        b.jobs?.let { was ->
            val week = t()
            // Catching up later, a job that changed after the agreed day counts as well.
            for (d in listOf(start, maxOf(start, today)).distinct()) {
                val now = jobsOn(week, d)
                val due = Occurrences.date(p.startsOn.orEmpty())?.let { " This was to start on ${pretty(it)}." }.orEmpty()
                was.firstOrNull { x -> now.none { it.id == x.id } }?.let { x ->
                    val last = week.week.activity(x.id)?.let { Occurrences.date(it.lastDay) }
                    val newer = now.firstOrNull { n -> was.none { it.id == n.id } }?.let { " ${it.title} is the newer job." }.orEmpty()
                    return (if (last != null) "${x.title} ends on ${pretty(last)}." else "${x.title} is no longer their job.") + newer + due
                }
                now.firstOrNull { n -> was.none { it.id == n.id } }?.let { return "${it.title} is a newer job.$due" }
                was.firstOrNull { x -> now.first { it.id == x.id }.hours != x.hours }?.let { return "The hours at ${it.title} have changed since.$due" }
            }
        }
        return b.fields.entries.firstOrNull { (k, was) -> field(k).trim().let { it != was.trim() && it != p.edits[k]?.trim() } }
            ?.let { "${HistoryText.fieldLabel(it.key)} has changed since this was suggested." }
    }

    /** A new day to start on, when [p]'s own has passed without an answer. */
    fun newStart(p: Proposal, today: LocalDate, leadDays: Int): LocalDate? {
        val was = p.startsOn ?: return null
        if (p.status != "pending" || p.size != "big" || Occurrences.date(was)?.let { it >= today } == true) return null
        return today.plusDays(leadDays.toLong())
    }

    /** [p] starting on [to], with a stay it includes moved by as many days. */
    fun startingOn(p: Proposal, to: LocalDate): Proposal {
        val from = Occurrences.date(p.startsOn.orEmpty())
        fun moved(d: String) = if (from == null) d else Occurrences.date(d)?.plusDays(to.toEpochDay() - from.toEpochDay())?.toString() ?: d
        return p.copy(startsOn = to.toString(), place = p.place?.let { it.copy(start = moved(it.start), end = moved(it.end)) })
    }
}
