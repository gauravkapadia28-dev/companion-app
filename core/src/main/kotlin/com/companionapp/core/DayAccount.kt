package com.companionapp.core

import kotlinx.serialization.Serializable
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.format.TextStyle
import java.util.Locale

/** What a diary entry says that turned out differently. [now] is blank when it didn't happen. */
@Serializable
data class DiaryCorrection(val date: String, val was: String, val now: String = "")

/**
 * One day as it can be told at one moment. Today, Diary and Chat all read this. The plan can look ahead;
 * something that hasn't happened yet is left out of it and of [happened].
 */
data class DayAccount(
    val plan: DayPlan,
    val happened: List<LifeEvent> = emptyList(),
    /** Null when they haven't written about it. */
    val diary: DiaryEntry? = null,
    /** The day hasn't come yet, and looking at it settled nothing. */
    val ahead: Boolean = false,
)

object DayAccounts {
    /** The plan without a trace of what is still to happen at [now]. An evening with someone is a plan, so it shows ahead. */
    fun visible(plan: DayPlan, events: List<LifeEvent>, now: Long): DayPlan = plan.copy(blocks = plan.blocks.map { b ->
        if (b.note.isBlank()) return@map b
        // The overnight update describes the whole day in advance, so its wording waits for the block to begin.
        if (plan.source == "nightly" && b.start > now) return@map b.copy(note = "")
        val inside = events.filter { it.block == null && it.at >= b.start && it.at < b.end }
        val (past, coming) = inside.partition { it.at <= now }
        when {
            coming.isEmpty() -> b
            plan.source == "nightly" -> b.copy(note = past.joinToString("; ") { it.text })
            else -> b.copy(note = without(b.note, coming.map { it.text } - past.map { it.text }.toSet()))
        }
    })

    private fun without(note: String, texts: List<String>): String =
        texts.fold(note) { n, t -> n.replace(t, "") }.split(";").map { it.trim() }.filter { it.isNotEmpty() }.joinToString("; ")

    /** Whether [asked] names [day], seen from [today]: "yesterday", "the weekend", "on Friday", "16 Jan". */
    fun asksAbout(asked: String, day: LocalDate, today: LocalDate): Boolean {
        val t = asked.lowercase()
        fun has(words: String) = Regex("\\b(?:$words)\\b").containsMatchIn(t)
        val weekend = day.dayOfWeek == DayOfWeek.SATURDAY || day.dayOfWeek == DayOfWeek.SUNDAY
        val name = day.dayOfWeek.getDisplayName(TextStyle.FULL, Locale.ENGLISH).lowercase()
        val months = mapOf(
            "january" to 1, "february" to 2, "march" to 3, "april" to 4, "may" to 5, "june" to 6,
            "july" to 7, "august" to 8, "september" to 9, "october" to 10, "november" to 11, "december" to 12,
            "jan" to 1, "feb" to 2, "mar" to 3, "apr" to 4, "jun" to 6, "jul" to 7, "aug" to 8,
            "sep" to 9, "sept" to 9, "oct" to 10, "nov" to 11, "dec" to 12,
        )
        val iso = Regex("\\b(\\d{4})-(\\d{1,2})-(\\d{1,2})\\b").find(t)?.let {
            runCatching { LocalDate.of(it.groupValues[1].toInt(), it.groupValues[2].toInt(), it.groupValues[3].toInt()) }.getOrNull()
        }
        val dayMonth = Regex("\\b(\\d{1,2})(?:st|nd|rd|th)?\\s+(" + months.keys.joinToString("|") + ")\\b").find(t)?.let {
            val month = months[it.groupValues[2]]
            month?.let { m ->
                runCatching {
                    val date = LocalDate.of(today.year, m, it.groupValues[1].toInt())
                    if (date > today) date.minusYears(1) else date
                }.getOrNull()
            }
        }
        val lastMonth = today.minusMonths(1)
        return (iso != null && iso == day) || (dayMonth != null && dayMonth == day) ||
            (day == today.minusDays(1) && has("yesterday|last night")) ||
            (day == today.minusDays(2) && has("two days ago|the other night")) ||
            (day == today.minusWeeks(2) && has("two weeks ago")) ||
            (day.year == lastMonth.year && day.month == lastMonth.month && has("last month")) ||
            (weekend && has("weekend")) || has(name) ||
            has("these days|past few days|last few days|this past week|last week")
    }

    /** The events once [e] is corrected to [text], or gone when it's blank. What happened during an evening goes with it. */
    fun correct(events: List<LifeEvent>, e: LifeEvent, text: String): List<LifeEvent> {
        if (text.isBlank()) return events - goneWith(events, e).toSet()
        val with = e.with.takeIf { text.contains(it, true) }.orEmpty()
        // How the old version felt doesn't carry over to another one.
        return events.map {
            if (it.id != e.id) it
            else it.copy(text = text, with = with, effects = Feelings(), block = it.block?.copy(what = text, with = with))
        }
    }

    /** [e] and whatever only makes sense if it happened. */
    fun goneWith(events: List<LifeEvent>, e: LifeEvent): List<LifeEvent> {
        val b = e.block ?: return listOf(e)
        return events.filter { it.id == e.id || (it.block == null && e.with.isNotBlank() && it.with.equals(e.with, true) && it.at >= b.start && it.at < b.end) }
    }

    /** The saved plan of that day after a correction. The rest of the day stays as it was told. */
    fun correct(plan: DayPlan, before: List<LifeEvent>, after: List<LifeEvent>): DayPlan {
        val changed = before.filter { it !in after }
        val now = after.associateBy { it.id }
        fun texts(inside: List<LifeEvent>) = inside.joinToString("; ") { it.text }
        return plan.copy(blocks = plan.blocks.map { b ->
            val mine = changed.filter { it.block == null && it.at >= b.start && it.at < b.end }
            var out = b
            if (mine.isNotEmpty()) {
                val left = after.filter { it.block == null && it.at >= b.start && it.at < b.end }
                // The overnight wording may tell the same thing in other words.
                out = b.copy(note = if (plan.source == "nightly") texts(left) else mine.fold(b.note) { n, e ->
                    now[e.id]?.let { n.replace(e.text, it.text) } ?: without(n, listOf(e.text))
                })
            }
            val evening = changed.firstOrNull { e ->
                e.block != null && ((e.id.isNotBlank() && b.eventId == e.id) ||
                    (b.what == e.block.what && b.start < e.block.end && b.end > e.block.start))
            }
            if (evening == null) out
            else now[evening.id]?.block?.let { out.copy(what = it.what, with = it.with) }
                ?: out.copy(what = "free time at home", where = "home", with = "", phone = "free", kind = "home")
        })
    }

    /** Whether [text] seems to tell [event]: most of its telling words, and never just a name. */
    fun mentions(text: String, event: String): Boolean {
        val words = Words.tokens(event).filter { it.length > 2 && it !in Evolution.GENERIC }.toSet()
        val shared = words.intersect(Words.tokens(text).toSet()).size
        return shared >= 2 && shared * 2 >= words.size
    }

    fun mark(d: DiaryEntry, corrections: List<DiaryCorrection>): DiaryEntry {
        val again = corrections.map { it.date to it.was }.toSet()
        // Something corrected twice keeps what the entry said and what holds now.
        val moved = d.corrections.map { old -> corrections.firstOrNull { it.date == old.date && it.was == old.now && old.now.isNotBlank() }?.let { old.copy(now = it.now) } ?: old }
        val absorbed = d.corrections.filter { old -> old.now.isNotBlank() && old.date to old.now in again }.map { it.date to it.now }.toSet()
        return d.copy(corrections = moved.filterNot { it.date to it.was in again } + corrections.filterNot { it.date to it.was in absorbed })
    }
}
