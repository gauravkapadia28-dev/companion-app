package com.companionapp.core

import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.serializer
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalTime
import java.time.Month
import java.time.format.DateTimeFormatter
import java.time.temporal.TemporalAdjusters
import java.util.Locale
import java.util.UUID
import kotlin.random.Random

@Serializable
data class FollowUp(
    val at: Long,
    val kind: String, // before | after | check
    val done: Boolean = false,
    val how: String = "", // in_reply | opening | ""
    val id: String = "", // Older records acquire an ID when read.
)

@Serializable
data class OpenLoop(
    val id: String,
    val owner: String, // "user" | "companion"
    val what: String,
    val kind: String = "event", // event | decision | promise | worry | plan_together | waiting_on
    val dueAt: Long? = null,
    val dueText: String = "",
    val certainty: String = "vague", // fixed | likely | vague
    val followUps: List<FollowUp> = emptyList(),
    val state: String = "open", // open | done | cancelled | lapsed | muted
    val outcome: String = "",
    val importance: Int = 3, // 1..5
    val sourceIds: List<Long> = emptyList(),
    val createdAt: Long = 0,
    val updatedAt: Long = 0,
    val closedAt: Long? = null,
    val storyId: String = "", // blank for loops from chat
    val storyNote: String = "", // latest storyline step
    val needsReread: Boolean = false,
)

internal fun OpenLoop.withLegacyFollowUpIds(): OpenLoop {
    if (followUps.none { it.id.isBlank() }) return this
    return copy(followUps = followUps.mapIndexed { index, f ->
        if (f.id.isNotBlank()) f else f.copy(id = "legacy:$id:${f.kind}:${f.at}:$index")
    })
}

@Serializable
data class LoopsConfig(
    val enabled: Boolean = true,
    val maxOpenPerOwner: Int = 12,
    val checkEveryDays: Double = 4.0,
    val maxChecks: Int = 2,
    val lapseAfterDays: Double = 7.0,
    val vagueCheckDays: List<Double> = listOf(5.0, 10.0),
    val afterHours: List<Double> = listOf(1.0, 6.0),
    val beforeHour: Int = 9, // a "before" check-in on the morning of the day
    val windowHours: Double = 36.0, // how long a follow-up stays offerable after its time
    val fromStories: Boolean = true,
)

/** Turns a short phrase like "tomorrow 3pm" into a due time and how sure we are of it. */
object DueParser {
    private val WEEKDAYS = mapOf(
        "monday" to DayOfWeek.MONDAY, "mon" to DayOfWeek.MONDAY,
        "tuesday" to DayOfWeek.TUESDAY, "tue" to DayOfWeek.TUESDAY, "tues" to DayOfWeek.TUESDAY,
        "wednesday" to DayOfWeek.WEDNESDAY, "wed" to DayOfWeek.WEDNESDAY,
        "thursday" to DayOfWeek.THURSDAY, "thu" to DayOfWeek.THURSDAY, "thur" to DayOfWeek.THURSDAY, "thurs" to DayOfWeek.THURSDAY,
        "friday" to DayOfWeek.FRIDAY, "fri" to DayOfWeek.FRIDAY,
        "saturday" to DayOfWeek.SATURDAY, "sat" to DayOfWeek.SATURDAY,
        "sunday" to DayOfWeek.SUNDAY, "sun" to DayOfWeek.SUNDAY,
    )

    private val MONTHS = mapOf(
        "jan" to Month.JANUARY, "january" to Month.JANUARY,
        "feb" to Month.FEBRUARY, "february" to Month.FEBRUARY,
        "mar" to Month.MARCH, "march" to Month.MARCH,
        "apr" to Month.APRIL, "april" to Month.APRIL,
        "may" to Month.MAY,
        "jun" to Month.JUNE, "june" to Month.JUNE,
        "jul" to Month.JULY, "july" to Month.JULY,
        "aug" to Month.AUGUST, "august" to Month.AUGUST,
        "sep" to Month.SEPTEMBER, "sept" to Month.SEPTEMBER, "september" to Month.SEPTEMBER,
        "oct" to Month.OCTOBER, "october" to Month.OCTOBER,
        "nov" to Month.NOVEMBER, "november" to Month.NOVEMBER,
        "dec" to Month.DECEMBER, "december" to Month.DECEMBER,
    )

    private val ISO = Regex("""\b(\d{4})-(\d{1,2})-(\d{1,2})\b""")
    private val DAY_MONTH = Regex("""\b(\d{1,2})(?:st|nd|rd|th)?\s+([a-z]+)\b""")
    private val MONTH_DAY = Regex("""\b([a-z]+)\s+(\d{1,2})(?:st|nd|rd|th)?\b""")
    private val IN_N = Regex("""\bin\s+(\d+)\s+days?\b""")
    private val CLOCK = Regex("""\b(\d{1,2})(?::(\d{2}))?\s*(am|pm)\b""")
    private val H24 = Regex("""\b(\d{1,2}):(\d{2})\b""")
    private val AT_HOUR = Regex("""\bat\s+(\d{1,2})\b""")

    fun parse(text: String, now: Long, clock: Clock): Pair<Long?, String> =
        parse(text, clock.zoned(now).toLocalDate()) { date, time -> clock.at(date, time) }

    internal fun parse(text: String, today: LocalDate, at: (LocalDate, LocalTime) -> Long): Pair<Long?, String> {
        val t = text.trim().lowercase()
        if (t.isEmpty()) return null to "vague"
        val parsedTime = parseTime(t)
        val time = parsedTime ?: DEFAULT_TIME

        // ISO date
        ISO.find(t)?.let { m ->
            val d = runCatching { LocalDate.of(m.groupValues[1].toInt(), m.groupValues[2].toInt(), m.groupValues[3].toInt()) }.getOrNull()
            if (d != null) return at(d, time) to "fixed"
        }

        // "20 dec" / "20th december"
        DAY_MONTH.find(t)?.let { m ->
            val month = MONTHS[m.groupValues[2]]
            val day = m.groupValues[1].toIntOrNull()
            if (month != null && day != null) {
                val d = dateThisOrNextYear(today, month, day)
                if (d != null) return at(d, time) to "fixed"
            }
        }

        // "dec 20"
        MONTH_DAY.find(t)?.let { m ->
            val month = MONTHS[m.groupValues[1]]
            val day = m.groupValues[2].toIntOrNull()
            if (month != null && day != null) {
                val d = dateThisOrNextYear(today, month, day)
                if (d != null) return at(d, time) to "fixed"
            }
        }

        // relative days
        if (t.contains("day after tomorrow")) return at(today.plusDays(2), time) to "fixed"
        if (t.contains("tomorrow")) return at(today.plusDays(1), time) to "fixed"
        if (t.contains("tonight")) return at(today, parsedTime ?: LocalTime.of(20, 0)) to "fixed"
        if (t.contains("today")) return at(today, time) to "fixed"

        // weekdays
        findWeekday(t)?.let { (weekday, modifier) ->
            val monday = today.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
            val thisWeekday = monday.plusDays(weekday.value - 1L)
            val d = when (modifier) {
                "this" -> thisWeekday
                "next" -> thisWeekday.plusWeeks(1)
                else -> today.with(TemporalAdjusters.next(weekday))
            }
            return at(d, time) to "fixed"
        }

        // fuzzy
        if (t.contains("this weekend")) {
            val day = if (today.dayOfWeek == DayOfWeek.SUNDAY) today
                else today.with(TemporalAdjusters.nextOrSame(DayOfWeek.SATURDAY))
            return at(day, time) to "fixed"
        }
        if (t.contains("next week")) {
            return at(today.plusDays(7), time) to "likely"
        }
        if (t.contains("end of the month") || t.contains("end of month")) {
            val last = today.with(TemporalAdjusters.lastDayOfMonth())
            return at(last, parsedTime ?: LocalTime.of(18, 0)) to "likely"
        }
        IN_N.find(t)?.let { m ->
            val n = m.groupValues[1].toIntOrNull() ?: return@let
            return at(today.plusDays(n.toLong()), time) to "likely"
        }
        if (Regex("""\bin\s+a\s+week\b""").containsMatchIn(t)) {
            return at(today.plusDays(7), time) to "likely"
        }

        // only a time given: today
        if (parsedTime != null) return at(today, parsedTime) to "likely"

        return null to "vague"
    }

    private val DEFAULT_TIME = LocalTime.of(12, 0)

    private fun dateThisOrNextYear(today: LocalDate, month: Month, day: Int): LocalDate? {
        val thisYear = runCatching { LocalDate.of(today.year, month, day) }.getOrNull() ?: return null
        return if (thisYear.isBefore(today)) {
            runCatching { LocalDate.of(today.year + 1, month, day) }.getOrNull()
        } else thisYear
    }

    private fun findWeekday(t: String): Pair<DayOfWeek, String>? {
        for ((name, dow) in WEEKDAYS) {
            val match = Regex("""\b(?:(this|next)\s+)?$name\b""").find(t) ?: continue
            return dow to match.groupValues[1]
        }
        return null
    }

    private fun parseTime(t: String): LocalTime? {
        CLOCK.find(t)?.let { m ->
            val h = m.groupValues[1].toIntOrNull() ?: return@let
            val min = m.groupValues[2].toIntOrNull() ?: 0
            val pm = m.groupValues[3] == "pm"
            val hour = when {
                pm && h < 12 -> h + 12
                !pm && h == 12 -> 0
                else -> h
            }
            if (hour in 0..23 && min in 0..59) return LocalTime.of(hour, min)
        }
        H24.find(t)?.let { m ->
            val h = m.groupValues[1].toIntOrNull() ?: return@let
            val min = m.groupValues[2].toIntOrNull() ?: return@let
            if (h in 0..23 && min in 0..59) return LocalTime.of(h, min)
        }
        AT_HOUR.find(t)?.let { m ->
            val h = m.groupValues[1].toIntOrNull() ?: return@let
            val hour = if (h in 3..7) h + 12 else h
            if (hour in 0..23) return LocalTime.of(hour, 0)
        }
        if (t.contains("morning")) return LocalTime.of(9, 0)
        if (t.contains("afternoon")) return LocalTime.of(15, 0)
        if (t.contains("evening")) return LocalTime.of(19, 0)
        if (t.contains("tonight")) return LocalTime.of(20, 0)
        if (t.contains("night")) return LocalTime.of(21, 0)
        return null
    }
}

/** Remembers that a story already had a loop, but only while the story still exists. */
internal class StoryLoopIds(private val store: Store, existing: Set<String>) {
    private val previous = store.get(Loops.KEY_STORIES)?.let {
        runCatching { lenientJson.decodeFromString(STORY_IDS, it) }.getOrNull()
    }.orEmpty().toSet()
    val remembered = previous.intersect(existing).toMutableSet()

    fun save() {
        if (remembered != previous) {
            store.put(Loops.KEY_STORIES, lenientJson.encodeToString(STORY_IDS, remembered.toList()))
        }
    }

    private companion object {
        val STORY_IDS = ListSerializer(String.serializer())
    }
}

class Loops(
    private val store: Store,
    private val clock: Clock,
    private val cfg: () -> LoopsConfig,
    private val rnd: Random,
) {
    /** The texts asked for about these plans. Each follows its plan, but is a record of its own. */
    val reminders = Reminders(store, clock)

    private fun decode(json: String): OpenLoop? =
        runCatching { lenientJson.decodeFromString(OpenLoop.serializer(), json) }.getOrNull()?.withLegacyFollowUpIds()

    fun all(): List<OpenLoop> =
        store.records(KIND).mapNotNull { decode(it.second) }.sortedBy { it.createdAt }

    fun open(owner: String? = null): List<OpenLoop> =
        all().filter { it.state == "open" && !it.needsReread && (owner == null || it.owner == owner) }
            .sortedWith(compareBy<OpenLoop> { it.dueAt == null }.thenBy { it.dueAt ?: Long.MAX_VALUE }.thenBy { it.createdAt })

    fun get(id: String): OpenLoop? = store.record(KIND, id)?.let { decode(it) }

    @Synchronized
    fun save(l: OpenLoop) = store.putRecord(
        KIND, l.id, lenientJson.encodeToString(OpenLoop.serializer(), l.withLegacyFollowUpIds()),
    )

    @Synchronized
    fun delete(id: String) = store.transaction {
        store.putRecord(KIND, id, null)
        reminders.planClosed(id, ReminderWhy.PLAN_DELETED, clock.now())
    }

    @Synchronized
    fun add(
        owner: String,
        what: String,
        kind: String = "event",
        dueText: String = "",
        importance: Int = 3,
        sourceIds: List<Long> = emptyList(),
        now: Long = clock.now(),
    ): OpenLoop {
        val trimmed = what.trim()
        // One they muted stays muted when it comes up again.
        val existing = all().filter { it.owner == owner && it.state in setOf("open", "muted") && !it.needsReread }
            .firstOrNull { it.storyId.isBlank() && it.what.trim().equals(trimmed, ignoreCase = true) }
        if (existing != null) return existing

        val (dueAt, certainty) = DueParser.parse(dueText, now, clock)
        val loop = OpenLoop(
            id = newId(),
            owner = owner,
            what = trimmed,
            kind = kind,
            dueAt = dueAt,
            dueText = dueText.trim(),
            certainty = certainty,
            importance = importance.coerceIn(1, 5),
            sourceIds = sourceIds,
            createdAt = now,
            updatedAt = now,
        )
        return saveNew(loop, now)
    }

    private fun saveNew(loop: OpenLoop, now: Long): OpenLoop {
        val scheduled = loop.copy(followUps = schedule(loop, now))
        save(scheduled)
        enforceCap(loop.owner, now, keep = loop.id)
        return scheduled
    }

    @Synchronized
    fun syncStories(stories: List<Storyline>, now: Long = clock.now()) {
        val c = cfg()
        if (!c.enabled || !c.fromStories) return

        val byId = stories.associateBy { it.id }
        val storyIds = StoryLoopIds(store, byId.keys)
        val remembered = storyIds.remembered

        // Free slots from finished or removed stories before applying the cap to new ones.
        for (loop in all()) {
            if (loop.storyId.isBlank()) continue
            val story = byId[loop.storyId]
            if (story == null) {
                delete(loop.id)
                continue
            }
            remembered += loop.storyId
            val note = story.latestNote()
            var updated = loop.copy(storyNote = note)
            if (loop.state == "open" || loop.state == "muted") {
                if (!story.active || story.stage >= 4) {
                    updated = updated.copy(state = "done", closedAt = now, outcome = note)
                } else {
                    val date = story.nextDate()
                    if (date != null && date != loop.dueAt?.let { clock.zoned(it).toLocalDate() }) {
                        updated = updated.copy(dueAt = storyDueAt(date), dueText = storyDueText(date), certainty = "likely")
                        updated = updated.copy(followUps = schedule(updated, now))
                    }
                }
            }
            if (updated != loop) save(updated.copy(updatedAt = now))
        }

        for (story in byId.values) {
            if (!story.active || story.stage >= 4 || story.id.isBlank() || story.id in remembered) continue
            val date = story.nextDate() ?: continue
            val who = story.who.trim()
            val self = who.isBlank() || who.equals("self", ignoreCase = true)
            // Round 3, D8: duplicate asks are prevented at question time in dueFollowUp; loops stay distinct
            // records so a storyline and a chat loop about the same thing never overwrite each other.
            saveNew(OpenLoop(
                id = newId(),
                owner = "companion",
                what = if (self) story.title else "$who's ${story.title}",
                kind = "waiting_on",
                dueAt = storyDueAt(date),
                dueText = storyDueText(date),
                certainty = "likely",
                importance = if (self) 3 else 2,
                createdAt = now,
                updatedAt = now,
                storyId = story.id,
                storyNote = story.latestNote(),
            ), now)
            remembered += story.id
        }
        storyIds.save()
    }

    private fun Storyline.nextDate(): LocalDate? =
        runCatching { LocalDate.parse(nextStepOn) }.getOrNull()

    private fun Storyline.latestNote(): String = steps.lastOrNull()?.text.orEmpty().take(200)

    private fun storyDueAt(date: LocalDate): Long = clock.at(date, LocalTime.of(18, 0))

    private fun storyDueText(date: LocalDate): String = "around ${date.format(STORY_DATE)}"

    private fun enforceCap(owner: String, now: Long, keep: String) {
        val max = cfg().maxOpenPerOwner
        val open = open(owner)
        if (open.size <= max) return
        val excess = open.size - max
        // The loop just added is never the one let go: the user (or the read) only now raised it.
        val victims = open.filter { it.id != keep }.sortedWith(compareBy<OpenLoop> { it.importance }.thenBy { it.createdAt }).take(excess)
        for (v in victims) save(v.copy(state = "lapsed", closedAt = now, updatedAt = now))
    }

    private fun range(r: List<Double>, default: Double) =
        if (r.size >= 2) r[0] + rnd.nextDouble() * (r[1] - r[0]) else r.firstOrNull() ?: default

    fun schedule(l: OpenLoop, now: Long): List<FollowUp> {
        val c = cfg()
        val due = l.dueAt
        val out = mutableListOf<FollowUp>()
        // A new schedule replaces the old follow-ups, even when a slot has the same time.
        fun followUp(at: Long, kind: String) = FollowUp(
            at, kind, id = UUID.nameUUIDFromBytes("${l.id}:${out.size}:$kind:$at".toByteArray()).toString(),
        )

        if (l.kind == "promise") {
            out += followUp(at = due ?: (now + 2 * DAY_MS), kind = "after")
            return out
        }

        if (l.kind == "decision" || l.kind == "waiting_on") {
            val n = c.maxChecks.coerceAtLeast(0)
            for (i in 1..n) {
                out += followUp(at = now + (c.checkEveryDays * i * DAY_MS).toLong(), kind = "check")
            }
            return out
        }

        if (l.kind == "worry") {
            out += followUp(at = now + (c.checkEveryDays * DAY_MS).toLong(), kind = "check")
            return out
        }

        if (due == null) {
            val d = range(c.vagueCheckDays, 5.0)
            out += followUp(at = now + (d * DAY_MS).toLong(), kind = "check")
            return out
        }

        when (l.kind) {
            "event", "plan_together" -> {
                if (l.certainty == "fixed" || l.certainty == "likely") {
                    if (l.importance >= 3 && due - now > 12 * HOUR_MS) {
                        val dueDate = LocalDate.from(clock.zoned(due))
                        val beforeAt = clock.at(dueDate, LocalTime.of(c.beforeHour, 0))
                        if (beforeAt < due && beforeAt > now) out += followUp(at = beforeAt, kind = "before")
                    }
                    val h = range(c.afterHours, 1.0)
                    out += followUp(at = due + (h * HOUR_MS).toLong(), kind = "after")
                } else {
                    val d = range(c.vagueCheckDays, 5.0)
                    out += followUp(at = now + (d * DAY_MS).toLong(), kind = "check")
                }
            }
            else -> {
                val h = range(c.afterHours, 1.0)
                out += followUp(at = due + (h * HOUR_MS).toLong(), kind = "after")
            }
        }
        return out
    }

    fun dueFollowUp(now: Long, topics: List<String>): Pair<OpenLoop, Int>? {
        val window = (cfg().windowHours * HOUR_MS).toLong()
        val topicWords = topics.flatMap { words(it) }.toSet()
        val candidates = mutableListOf<Triple<OpenLoop, Int, Boolean>>()
        val allLoops = all()
        val alreadyAsked = allLoops.filter { l -> l.followUps.any { it.done } }
        for (l in allLoops) {
            if (l.state != "open" || l.needsReread) continue
            // Round 3, D8: if a similar loop was already followed up on, don't ask the same thing again.
            if (alreadyAsked.any { a -> a.id != l.id && Words.overlap(a.what, l.what) >= 0.6 }) continue
            for ((i, f) in l.followUps.withIndex()) {
                if (f.done) continue
                if (now >= f.at && now < f.at + window) {
                    val match = words(l.what).any { it in topicWords }
                    candidates += Triple(l, i, match)
                }
            }
        }
        if (candidates.isEmpty()) return null
        // Shuffled first so ties break at random; the sort itself is stable and deterministic.
        val best = candidates.shuffled(rnd).sortedWith(
            compareByDescending<Triple<OpenLoop, Int, Boolean>> { it.third }
                .thenByDescending { it.first.importance }
        ).first()
        return best.first to best.second
    }

    private fun words(s: String): List<String> =
        s.lowercase().split(Regex("[^a-z0-9]+")).filter { it.length >= 3 }

    @Synchronized
    fun markDone(id: String, followUpId: String, how: String, now: Long) {
        val loop = get(id) ?: return
        val match = loop.followUps.withIndex().singleOrNull { it.value.id == followUpId } ?: return
        if (!match.value.done) markDone(id, match.index, how, now, match.value)
    }

    @Synchronized
    fun markDone(id: String, index: Int, how: String, now: Long, expected: FollowUp? = null) {
        val l = get(id) ?: return
        val current = l.followUps.getOrNull(index) ?: return
        if (expected != null && current != expected) return
        val updated = l.followUps.toMutableList()
        updated[index] = updated[index].copy(done = true, how = how)
        save(l.copy(followUps = updated, updatedAt = now))
    }

    @Synchronized
    fun update(id: String, state: String?, newDueText: String?, outcome: String?, now: Long): OpenLoop? {
        val l = get(id) ?: return null
        var out = l
        if (state != null) {
            when (state) {
                "done", "cancelled" -> out = out.copy(state = state, closedAt = now, outcome = outcome ?: out.outcome)
                "muted" -> out = out.copy(state = "muted")
                "open" -> out = out.copy(state = "open", closedAt = null)
                "moved" -> {
                    val text = newDueText ?: out.dueText
                    val (dueAt, certainty) = DueParser.parse(text, now, clock)
                    out = out.copy(dueAt = dueAt, dueText = text.trim(), certainty = certainty)
                    out = out.copy(followUps = schedule(out, now))
                }
            }
        }
        if (outcome != null && state != "done" && state != "cancelled") out = out.copy(outcome = outcome)
        out = out.copy(updatedAt = now)
        store.transaction {
            save(out)
            // Muting stops check-ins only.
            if (out.state == "done" || out.state == "cancelled") reminders.planClosed(id, ReminderWhy.PLAN_CLOSED, now)
            else if (state == "moved") reminders.planMoved(l, out, now)
        }
        return out
    }

    @Synchronized
    fun lapse(now: Long) {
        val c = cfg()
        val lapseMs = (c.lapseAfterDays * DAY_MS).toLong()
        val window = (c.windowHours * HOUR_MS).toLong()
        for (l in all()) {
            if (l.state != "open" || l.storyId.isNotBlank() || l.needsReread) continue
            val due = l.dueAt
            val shouldLapse = if (due != null) {
                val pastDue = now > due + lapseMs
                val followUpsSettled = l.followUps.all { it.done || now >= it.at + window }
                pastDue && followUpsSettled
            } else {
                now > l.createdAt + 30 * DAY_MS
            }
            if (shouldLapse) save(l.copy(state = "lapsed", closedAt = now, updatedAt = now))
        }
    }

    @Synchronized
    internal fun messageChanged(id: Long, deleted: Boolean, now: Long) {
        reminders.messageChanged(id, deleted, now)
        for (l in all().filter { id in it.sourceIds }) {
            val active = l.state == "open" || l.state == "muted"
            if (!active && !deleted) continue
            save(l.copy(what = "", dueAt = null, dueText = "", certainty = "vague", outcome = "",
                followUps = emptyList(), updatedAt = now, needsReread = active && !deleted,
                state = if (active && deleted) "cancelled" else l.state,
                closedAt = if (active && deleted) now else l.closedAt))
            if (deleted) reminders.planClosed(l.id, ReminderWhy.MESSAGE_DELETED, now)
        }
    }

    internal fun needingReread(): List<OpenLoop> = all().filter { it.needsReread }

    @Synchronized
    internal fun finishReread(expected: OpenLoop, revised: NewLoop?, now: Long) {
        val l = get(expected.id)?.takeIf { it == expected && it.needsReread } ?: return
        if (revised == null) {
            save(l.copy(state = "cancelled", closedAt = now, updatedAt = now, needsReread = false))
            reminders.planClosed(l.id, ReminderWhy.PLAN_CLOSED, now)
            return
        }
        val sourceAt = l.sourceIds.mapNotNull { store.message(it)?.createdAt }.maxOrNull() ?: now
        val (dueAt, certainty) = DueParser.parse(revised.`when`, sourceAt, clock)
        val updated = l.copy(what = revised.what, kind = revised.kind, importance = revised.importance,
            dueText = revised.`when`, dueAt = dueAt, certainty = certainty, needsReread = false, updatedAt = now)
        save(updated.copy(followUps = schedule(updated, now)))
        enforceCap(updated.owner, now, keep = updated.id)
    }

    @Synchronized
    fun deleteForMessages(ids: Collection<Long>) {
        if (ids.isEmpty()) return
        val idSet = ids.toSet()
        store.transaction {
            for (l in all()) {
                if (l.sourceIds.isNotEmpty() && l.sourceIds.all { it in idSet }) delete(l.id)
            }
        }
    }

    fun line(l: OpenLoop, f: FollowUp, now: Long): String {
        if (l.storyId.isNotBlank()) {
            val latest = if (l.storyNote.isNotBlank()) " (latest: ${l.storyNote})" else ""
            return "Still going on in your life: ${l.what}$latest. Bring it up only if it fits the moment."
        }
        val companion = l.owner == "companion"
        val what = l.what
        val due = l.dueText.ifBlank { "soon" }
        return when (f.kind) {
            "before" -> if (companion) {
                "Your $what is today. A short good-luck fits if the moment allows."
            } else {
                "Today is their $what ($due). A short good-luck fits if the moment allows."
            }
            "after" -> if (companion) {
                "You haven't told them how your $what went."
            } else {
                "Their $what was $due; you haven't heard how it went."
            }
            else -> if (companion) {
                "A while ago you mentioned your $what; you haven't said where it stands."
            } else {
                "A while ago they mentioned $what; you don't know where it stands."
            }
        }
    }

    private fun newId(): String = "loop${store.nextId("loops.next_id")}"

    companion object {
        const val KIND = "loop"
        internal const val KEY_STORIES = "loops.stories"
        private val STORY_DATE = DateTimeFormatter.ofPattern("EEE d MMM", Locale.ENGLISH)
        private const val HOUR_MS = 3_600_000L
        private const val DAY_MS = 86_400_000L
    }
}
