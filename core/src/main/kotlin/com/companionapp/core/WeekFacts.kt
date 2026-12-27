package com.companionapp.core

/** One activity's structured facts, as later work should read them. */
data class WeekFact(
    val activityId: String,
    val kind: String,
    val title: String,
    val past: Boolean,
    val lines: List<String>,
)

/**
 * Round 4, A3: the one interpretation of the week for later work. When a typed week exists it is the sole
 * source of structured week facts and the old picks are ignored; without one, the read-only legacy
 * projection stands in. The archive never reaches here, and free prose ([CharacterCard.work]) is never
 * rewritten from these facts.
 */
object WeekFacts {
    /** The week the app should read, or null when there is neither a typed week nor old work picks. */
    fun activeWeek(card: CharacterCard, content: WeekContent, all: Map<String, OptionFile> = emptyMap()): WeekPlan? {
        card.week?.let { return it }
        val picks = card.picks["work"].orEmpty().filter { it.isNotBlank() }
        if (picks.isEmpty()) return null
        return WeekLegacy.project(picks, content, all).takeIf { !it.isEmpty }
    }

    /** True when the facts come from a saved typed week rather than the old projection. */
    fun isTyped(card: CharacterCard): Boolean = card.week != null

    fun facts(card: CharacterCard, content: WeekContent, all: Map<String, OptionFile> = emptyMap()): List<WeekFact> {
        val week = activeWeek(card, content, all) ?: return emptyList()
        val activities = week.activities.map { a ->
            WeekFact(
                activityId = a.id, kind = a.kind,
                title = if (a.label.isBlank()) a.title else "${a.title} (${a.label})",
                past = a.past,
                lines = buildList {
                    addAll(a.choices.map { it.meaning.ifBlank { it.label } }.filter { it.isNotBlank() })
                    addAll(a.custom.map { it.text })
                    if (a.narrative.isNotBlank()) add(a.narrative)
                    if (a.past) {
                        if (a.pastNote.isNotBlank()) add("Past: ${a.pastNote}")
                        add("This describes an earlier period and does not set current availability.")
                    }
                    lastDayLine(a)?.let { add(it) }
                },
            )
        }
        val sides = week.also.map { s -> WeekFact(s.instanceId, Weeks.SIDE_KIND, s.label, false, listOf(s.meaning)) }
        return activities + sides
    }

    /** Flat lines for a prompt or a summary; the archive and unattached details never appear. */
    fun lines(card: CharacterCard, content: WeekContent, all: Map<String, OptionFile> = emptyMap()): List<String> =
        facts(card, content, all).flatMap { it.lines }

    /** Worded so it stays true whichever side of the day it is read on. */
    fun lastDayLine(a: WeekActivity): String? = a.lastDay.takeIf { it.isNotBlank() }
        ?.let { "The last day of ${a.title} is $it. Up to then it is current; after that it is in the past." }

    /** Activities that may shape availability on [day]: a past job no longer controls it. */
    fun available(week: WeekPlan, day: java.time.LocalDate? = null): List<WeekActivity> = week.activities.filterNot { a ->
        val last = Occurrences.date(a.lastDay)
        if (day == null || last == null) a.past else day > last
    }

    /** One line per activity, lead first: e.g. "Architecture · Rebuilding models before reviews". */
    fun summaryLines(card: CharacterCard, content: WeekContent, all: Map<String, OptionFile> = emptyMap()): List<String> {
        val week = activeWeek(card, content, all) ?: return emptyList()
        return week.activities.map { WeekEdit.activityLine(it) }
    }
}
