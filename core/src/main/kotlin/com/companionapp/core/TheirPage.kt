package com.companionapp.core

import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.util.Locale

/**
 * The live one-line summaries under the rows of their page, and the plain words for its top ("Right now",
 * the waiting cards). Everything here reads the engine and changes nothing; a failure while reading the
 * life records leaves the line plain rather than breaking the page.
 */
object TheirPage {
    private fun plural(n: Int, one: String, many: String = "${one}s") = if (n == 1) "1 $one" else "$n $many"

    private fun cap(s: String) = s.trim().replaceFirstChar { it.uppercaseChar() }

    /** "7:30" from "07:30": the hour without a leading zero. */
    fun clockWord(hhmm: String): String = hhmm.trim().let { t ->
        val p = t.split(':')
        if (p.size == 2) (p[0].toIntOrNull()?.toString() ?: p[0]) + ":" + p[1] else t
    }

    /** The mood in one word, from its present feelings. */
    fun moodWord(e: CompanionEngine, now: Long): String {
        val current = runCatching { e.feelings.current(now).moodWord(e.feelingsConfig()) }.getOrNull()
        if (current != null) return current.ifBlank { "off" }
        val mood = runCatching { e.life.feelings(now).f.mood }.getOrNull() ?: return "steady"
        return when {
            mood >= 0.62 -> "upbeat"
            mood <= 0.38 -> "flat"
            else -> "steady"
        }
    }

    /** "At work until 18:00" while it's doing something with an end, or just what it's doing. */
    fun today(e: CompanionEngine, now: Long): String {
        val s = runCatching { e.liveState(now) }.getOrNull() ?: return ""
        return s.until?.let { "${cap(s.activity)} until ${e.formatTime(it)}" } ?: cap(s.activity)
    }

    /** "Up at 7:30, asleep by 23:30" from the main usual hours group. */
    fun routineAndHours(e: CompanionEngine): String {
        val groups = runCatching { e.life.usualHours() }.getOrDefault(emptyList())
        val main = groups.firstOrNull { it.workDays.isNotBlank() } ?: groups.firstOrNull() ?: return ""
        val wake = main.wake.ifBlank { e.character().schedule.wake }
        val sleep = main.sleep.ifBlank { e.character().schedule.sleep }
        return "Up at ${clockWord(wake)}, asleep by ${clockWord(sleep)}"
    }

    fun people(e: CompanionEngine): String {
        val n = runCatching { People.everyone(e.life.records.peopleBook()).size }.getOrDefault(0)
        return if (n == 0) "No one yet" else plural(n, "person", "people")
    }

    /** Their city, or where they are away until: "Away in Goa until Sunday". */
    fun places(e: CompanionEngine, now: Long): String {
        val today = e.life.dateOf(now)
        val away = runCatching { e.life.awayOn(today) }.getOrNull()
        if (away != null) {
            val end = runCatching { LocalDate.parse(away.end) }.getOrNull()
            val until = when {
                end == null -> away.end
                end.year == today.year && end.dayOfYear - today.dayOfYear in 0..6 ->
                    end.dayOfWeek.getDisplayName(TextStyle.FULL, Locale.getDefault())
                else -> end.format(DateTimeFormatter.ofPattern("d MMM", Locale.getDefault()))
            }
            return "Away in ${away.place} until $until"
        }
        val homes = runCatching { Homes.on(e.character(), today) }.getOrDefault(emptyList())
        val places = homes.map { it.city.trim().ifBlank { it.label.trim() } }
            .filter { it.isNotBlank() }
            .distinctBy { it.lowercase() }
        val place = when {
            places.size > 1 -> places.joinToString(" & ")
            places.size == 1 -> places[0]
            else -> e.character().city.trim()
        }
        return place.ifBlank { "No city yet" }
    }

    fun storylines(e: CompanionEngine): String {
        val n = runCatching { e.life.records.storylines().count { it.active } }.getOrDefault(0)
        return if (n == 0) "Nothing going on" else "$n going on"
    }

    fun interests(e: CompanionEngine): String {
        val card = e.character()
        val now = Interests.of(card)
        return when {
            now.isNotEmpty() -> now.joinToString(", ") { it.text }
            card.interests.isNotBlank() -> "Written about them"
            else -> "Nothing yet"
        }
    }

    fun bond(e: CompanionEngine): String = e.character().relationship.trim().ifBlank { "Not said yet" }

    fun theirPast(e: CompanionEngine): String {
        val n = runCatching { e.shaping.all().size }.getOrDefault(0)
        return if (n == 0) "Nothing yet" else plural(n, "event")
    }

    /** "Last entry this morning" when last night wrote one for yesterday, else which day it was. */
    fun diary(e: CompanionEngine, now: Long): String {
        val entries = runCatching { e.life.records.diaryAll() }.getOrDefault(emptyList())
        val latest = entries.mapNotNull { runCatching { LocalDate.parse(it.date) }.getOrNull() }.maxOrNull()
            ?: return "No entries yet"
        val today = e.life.dateOf(now)
        return when (latest) {
            today -> "Last entry today"
            today.minusDays(1) -> "Last entry this morning"
            else -> "Last entry on " + latest.format(DateTimeFormatter.ofPattern("d MMM", Locale.getDefault()))
        }
    }

    /** The next festival within a month, or the season it is there now. */
    fun seasons(e: CompanionEngine, now: Long): String {
        val today = e.life.dateOf(now)
        val next = runCatching { e.life.festivalsNear(today) }.getOrDefault(emptyList())
            .firstOrNull { it.second in 0..30 }
        if (next != null) return next.first.name
        return when (today.monthValue) {
            12, 1, 2 -> "Winter now"
            3, 4, 5 -> "Spring now"
            6, 7, 8 -> "Summer now"
            else -> "Autumn now"
        }
    }

    fun remembers(e: CompanionEngine): String {
        val mems = runCatching { e.store.memories() }.getOrDefault(emptyList())
        if (mems.isEmpty()) return "Nothing yet"
        val pinned = mems.count { it.pinned }
        return plural(mems.size, "thing") + ", " + plural(pinned, "pinned", "pinned")
    }

    /** "3 open, 1 due today": unfinished things, and those falling due today. */
    fun followUps(e: CompanionEngine, now: Long): String {
        val open = runCatching { e.loops.open() }.getOrDefault(emptyList())
        if (open.isEmpty()) return "Nothing open"
        val day = e.life.dateOf(now)
        val dueToday = open.count { l -> l.dueAt?.let { e.life.dateOf(it) == day } == true }
        return "${open.size} open" + if (dueToday > 0) ", $dueToday due today" else ""
    }

    fun closeness(e: CompanionEngine): String {
        val stage = runCatching { e.evolution.stage() }.getOrDefault("early").lowercase()
        return when (stage) {
            "close" -> "Close: very close"
            "middle" -> "Middle: you know each other well"
            else -> "Early: still getting to know each other"
        }
    }

    fun yoursTogether(e: CompanionEngine): String {
        val n = runCatching { e.evolution.sharedThings().size }.getOrDefault(0)
        return if (n == 0) "Nothing yet" else "$n inside jokes and rituals"
    }

    fun bigChangesWaiting(e: CompanionEngine): Int = runCatching { e.evolution.pendingBig().size }.getOrDefault(0)

    fun bigChanges(e: CompanionEngine): String {
        val n = bigChangesWaiting(e)
        val held = runCatching { e.evolution.needingReview().size }.getOrDefault(0)
        return listOfNotNull(if (n > 0) "$n waiting for you" else null,
            if (held > 0) plural(held, "needs review", "need review") else null).joinToString(", ").ifBlank { "Nothing waiting" }
    }

    /** "Riya, 29 \u00b7 Pune": their name, age and city. */
    fun whoTheyAre(e: CompanionEngine): String {
        val c = e.character()
        val name = e.name(c)
        val head = if (c.age.isBlank()) name else "$name, ${c.age.trim()}"
        return if (c.city.isBlank()) head else "$head \u00b7 ${c.city.trim()}"
    }

    /** True while a Describe a change draft (or a form save with effects) is waiting to be applied. */
    fun changeReady(e: CompanionEngine): Boolean =
        runCatching { e.evolution.drafts().any { it.status == "open" } }.getOrDefault(false)

    fun describeChange(e: CompanionEngine): String =
        if (changeReady(e)) "A change is ready to apply" else "Change something in your own words"

    fun pictures(e: CompanionEngine): String {
        val images = runCatching { e.companionImages.all() }.getOrDefault(emptyList())
        if (images.isEmpty()) return "No pictures yet"
        val cycle = runCatching { e.companionImages.cycle }.getOrDefault(AvatarCycle.OFF)
        val main = when (cycle) {
            AvatarCycle.DAILY -> "main changes daily"
            AvatarCycle.WEEKLY -> "main changes weekly"
            AvatarCycle.OFF -> "main stays the same"
        }
        return plural(images.size, "picture") + ", $main"
    }

    /** Up to date or Out of date: a blank source hash reads Up to date. */
    fun profile(e: CompanionEngine): String =
        if (runCatching { e.profileOutOfDate(e.character()) }.getOrDefault(false)) "Out of date" else "Up to date"

    internal fun emojiWord(rate: Double): String = when {
        rate <= 0.01 -> "no emoji"
        rate < 0.12 -> "few emoji"
        rate < 0.3 -> "some emoji"
        else -> "lots of emoji"
    }

    internal fun casingWord(casing: String): String = when (casing.trim().lowercase()) {
        "lowercase" -> "lowercase"
        "mostly-lowercase" -> "mostly lowercase"
        else -> "normal casing"
    }

    /** "lowercase, few emoji": a short sample of how they text. */
    fun howTheyText(e: CompanionEngine): String {
        val v = e.character().voice
        return casingWord(v.casing) + ", " + emojiWord(v.emojiRate)
    }

    fun feelings(e: CompanionEngine, now: Long): String {
        val c = e.feelingsConfig()
        if (!c.moodOn) return "Mood off"
        val mood = moodWord(e, now)
        val top = runCatching {
            if (!c.emotionsOn) null
            else e.feelings.current(now).emotions.maxByOrNull { it.value.intensity }?.key?.word
        }.getOrNull()
        return if (top.isNullOrBlank()) mood else "$mood \u00b7 $top"
    }

    /** "At work, feeling steady": mood and what they're doing, on one line. */
    fun rightNow(e: CompanionEngine, now: Long): String {
        val doing = today(e, now)
        if (!e.feelingsConfig().moodOn) return doing.ifBlank { "Mood off" }
        return if (doing.isBlank()) "Feeling ${moodWord(e, now)}" else "$doing, feeling ${moodWord(e, now)}"
    }

    internal fun ago(now: Long, at: Long): String {
        val minutes = ((now - at) / 60_000L).coerceAtLeast(0L)
        return when {
            minutes < 1 -> "just now"
            minutes < 60 -> "${plural(minutes.toInt(), "minute")} ago"
            minutes < 24 * 60 -> "${plural((minutes / 60).toInt(), "hour")} ago"
            minutes < 48 * 60 -> "yesterday"
            else -> "${(minutes / (24 * 60)).toInt()} days ago"
        }
    }

    /** "Last change 2 days ago" from the newest History entry. */
    fun history(e: CompanionEngine, now: Long): String {
        val last = runCatching { e.evolution.history().firstOrNull() }.getOrNull() ?: return "No changes yet"
        return "Last change " + ago(now, last.at)
    }

    /** The hurt state's cause while it lasts, for the card on their page. */
    fun stillOnTheirMind(e: CompanionEngine, now: Long): String? =
        runCatching { e.life.frictionNow(now)?.cause?.takeIf { it.isNotBlank() } }.getOrNull()

    const val KEY_DOT_SEEN = "chat.dot_seen"

    /**
     * What waits for the person right now, as one key: a big change to answer, phone setup unfinished, or
     * today's cap reached (the day counts, so tomorrow's cap counts again). Null when nothing waits.
     */
    fun waitingKey(e: CompanionEngine, now: Long, phoneSetupUnfinished: Boolean): String? {
        val big = bigChangesWaiting(e)
        val cap = e.settings().dailyCapUsd ?: e.behaviour().models.dailyCapUsd
        val spent = runCatching { e.router.spentToday() }.getOrDefault(0.0)
        val day = runCatching { e.life.dateOf(now) }.getOrNull()?.toString().orEmpty()
        val parts = buildList {
            if (big > 0) add("big:$big")
            if (phoneSetupUnfinished) add("phone")
            if (spent >= cap) add("cap:$day")
        }
        return parts.takeIf { it.isNotEmpty() }?.joinToString("|")
    }

    /**
     * True while something waits and the person hasn't opened their page since it began to wait. Once
     * nothing waits, the mark goes, so a later wait shows the dot again.
     */
    fun showsWaitingDot(e: CompanionEngine, now: Long, phoneSetupUnfinished: Boolean): Boolean {
        val key = waitingKey(e, now, phoneSetupUnfinished)
        if (key == null) {
            if (e.store.get(KEY_DOT_SEEN) != null) e.store.put(KEY_DOT_SEEN, null)
            return false
        }
        return e.store.get(KEY_DOT_SEEN) != key
    }

    /** The person opened their page: nothing that was waiting there counts as unseen any more. */
    fun markWaitingSeen(e: CompanionEngine, now: Long, phoneSetupUnfinished: Boolean) {
        waitingKey(e, now, phoneSetupUnfinished)?.let { e.store.put(KEY_DOT_SEEN, it) }
    }
}
