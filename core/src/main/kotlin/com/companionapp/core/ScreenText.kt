package com.companionapp.core

import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/** How long what they asked of its voice lasts, in words. */
object PreferenceText {
    private fun place(zone: ZoneId) = zone.id.substringAfterLast('/').replace('_', ' ')

    fun ends(p: VoicePreference): String {
        if (p.until == null) return "From now on"
        val zone = runCatching { ZoneId.of(p.zone) }.getOrDefault(ZoneId.of("UTC"))
        return "Until midnight in ${place(zone)}"
    }

    fun label(scope: NoteScope, zone: ZoneId): String = when (scope) {
        NoteScope.THIS_REPLY -> "This reply only"
        NoteScope.TODAY -> "Until midnight in ${place(zone)}"
        NoteScope.ALWAYS -> "From now on"
    }

    /** When a current hurt goes at the latest. */
    fun hurtEnds(endsAt: Long, zone: ZoneId, locale: Locale = Locale.getDefault()): String =
        "If it isn't made up sooner, it fades by " +
            Instant.ofEpochMilli(endsAt).atZone(zone).format(DateTimeFormatter.ofPattern("EEE d MMM, h:mm a", locale)) + " at the latest."
}

/** Lines for the Retry preview. */
object RetryText {
    const val APOLOGY = "This removes your apology. They'll go by what is left of the chat: nothing starts again and nothing lasts longer."

    fun line(m: Message, who: String): String {
        val text = m.text.ifBlank { "Photo" }
        return "$who: " + if (text.length > 80) text.take(80) + "…" else text
    }

    fun reminder(r: RetryReminder, time: String): String {
        val name = "Reminder “${r.reminder.about}”, $time. "
        return name + when (r.reminder.state) {
            Reminder.SET -> if (r.stops) "Set. The message asking for it goes, so it will be cancelled." else "Set. It stays as it is."
            Reminder.SENT -> "Already sent."
            Reminder.CANCELLED -> "Cancelled. Retrying won't bring it back."
            Reminder.NOT_SET -> "Wasn't set. Retrying won't set it."
            else -> "No longer waiting. Retrying won't bring it back."
        }
    }
}

/** Creation saves as they type; only typing in one free-text field can wait to be written. */
object CreationText {
    fun textOnly(a: CharacterCard, b: CharacterCard): Boolean {
        if (a == b) return false
        val changed = listOf(
            a.name != b.name, a.age != b.age, a.gender != b.gender, a.pronouns != b.pronouns, a.userName != b.userName, a.city != b.city,
            a.work != b.work, a.home != b.home, a.family != b.family, a.friends != b.friends, a.personality != b.personality,
            a.values != b.values, a.interests != b.interests, a.biography != b.biography, a.appearance != b.appearance,
            a.samples != b.samples, a.relationship != b.relationship, a.meeting != b.meeting, a.neverWords != b.neverWords,
            a.neverCallMe != b.neverCallMe, a.neverDo != b.neverDo,
        ).count { it }
        if (changed != 1) return false
        return a.copy(
            name = b.name, age = b.age, gender = b.gender, pronouns = b.pronouns, userName = b.userName, city = b.city, work = b.work,
            home = b.home, family = b.family, friends = b.friends, personality = b.personality, values = b.values,
            interests = b.interests, biography = b.biography, appearance = b.appearance, samples = b.samples,
            neverWords = b.neverWords, neverCallMe = b.neverCallMe, neverDo = b.neverDo,
            relationship = b.relationship, meeting = b.meeting,
        ) == b
    }
}
