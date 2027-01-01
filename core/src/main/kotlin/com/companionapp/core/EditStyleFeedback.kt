package com.companionapp.core

import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.JsonPrimitive
import java.time.ZonedDateTime

@Serializable
internal data class StyleEdit(val before: String, val after: String)

/** How long what they asked a retry to do differently applies. */
enum class NoteScope { THIS_REPLY, TODAY, ALWAYS }

/**
 * A preference that ends, or a firm one. [until] is the local midnight fixed when it was given, in [zone], so
 * changing time zone doesn't move it; null means from now on.
 */
@Serializable
data class VoicePreference(val id: String, val text: String, val until: Long? = null, val zone: String = "")

object FeedbackScope {
    /** How a note reads; the person can choose otherwise. */
    fun suggest(note: String): NoteScope = when {
        Regex("""\b(this time|just this once|this reply)\b""", RegexOption.IGNORE_CASE).containsMatchIn(note) -> NoteScope.THIS_REPLY
        Regex("""\b(today|tonight)\b""", RegexOption.IGNORE_CASE).containsMatchIn(note) -> NoteScope.TODAY
        else -> NoteScope.ALWAYS
    }

    /** "Never ..." is a limit: it isn't pushed out by later notes. */
    internal fun isFirm(note: String) =
        Regex("""^(please )?(never|don['’]t ever|do not ever)\b""", RegexOption.IGNORE_CASE).containsMatchIn(note)
}

internal class EditStyleFeedback(private val store: Store) {
    fun record(before: Message, after: String?, strength: EditStyle) {
        if (before.role != Role.COMPANION) return
        val pair = if (after != null && strength != EditStyle.OFF && after != before.text) {
            lenientJson.encodeToString(StyleEdit.serializer(), StyleEdit(before.text, after))
        } else null
        store.put(PREFIX + before.id, pair)
    }

    /**
     * A retry's note, kept once when it succeeds and never per discarded bubble. Lasting notes keep the newest
     * five; firm ones and today's are kept apart so they aren't pushed out. [given] is when it was asked: a
     * request for today that is only answered tomorrow is not kept.
     */
    fun recordRetryNote(note: String, scope: NoteScope, given: ZonedDateTime, now: Long) {
        val text = note.trim().take(300)
        if (scope == NoteScope.THIS_REPLY || text.isBlank()) return
        if (scope == NoteScope.ALWAYS && !FeedbackScope.isFirm(text)) return saveRetryNotes((retryNotes() + text).takeLast(5))
        val until = if (scope == NoteScope.TODAY) {
            given.toLocalDate().plusDays(1).atStartOfDay(given.zone).toInstant().toEpochMilli()
        } else null
        if (until != null && until <= now) return
        val kept = scoped(now).filterNot { it.text == text }
        saveScoped((kept + VoicePreference("p" + store.nextId(KEY_NOTE_ID), text, until, given.zone.id)).takeLast(30))
    }

    /** Everything that still applies, for Learning from feedback. */
    fun preferences(now: Long): List<VoicePreference> =
        scoped(now) + retryNotes().distinct().map { VoicePreference(LASTING + it, it) }

    fun edit(
        id: String,
        text: String,
        now: Long,
        todayOnly: Boolean? = null,
        zone: java.time.ZoneId = java.time.ZoneId.systemDefault(),
    ) {
        val clean = text.trim().take(300)
        if (todayOnly == null) return change(id, clean, now)
        remove(id, now)
        if (clean.isBlank()) return
        val until = if (todayOnly) {
            java.time.Instant.ofEpochMilli(now).atZone(zone).toLocalDate().plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()
        } else null
        if (todayOnly || FeedbackScope.isFirm(clean)) {
            if (until != null && until <= now) return
            val kept = scoped(now).filterNot { it.text == clean }
            saveScoped((kept + VoicePreference("p" + store.nextId(KEY_NOTE_ID), clean, until, zone.id)).takeLast(30))
        } else {
            saveRetryNotes((retryNotes().filterNot { it == clean } + clean).takeLast(5))
        }
    }

    fun restore(p: VoicePreference, now: Long) {
        if (p.id.startsWith(LASTING)) {
            val text = p.id.removePrefix(LASTING)
            saveRetryNotes((retryNotes().filterNot { it == text } + text).takeLast(5))
        } else {
            val kept = scoped(now).filterNot { it.id == p.id }
            saveScoped((kept + p).takeLast(30))
        }
    }

    fun remove(id: String, now: Long) = change(id, "", now)

    private fun change(id: String, text: String, now: Long) {
        if (id.startsWith(LASTING)) {
            saveRetryNotes(retryNotes().mapNotNull { if (LASTING + it != id) it else text.ifBlank { null } })
        } else {
            saveScoped(scoped(now).mapNotNull {
                if (it.id != id) it else if (text.isBlank()) null else it.copy(text = text)
            })
        }
    }

    fun scoped(now: Long): List<VoicePreference> = store.get(KEY_SCOPED)?.let {
        runCatching { lenientJson.decodeFromString(ListSerializer(VoicePreference.serializer()), it) }.getOrNull()
    }.orEmpty().filter { it.until == null || now < it.until }

    private fun saveScoped(list: List<VoicePreference>) =
        store.put(KEY_SCOPED, lenientJson.encodeToString(ListSerializer(VoicePreference.serializer()), list))

    private fun saveRetryNotes(notes: List<String>) =
        store.put(KEY_RETRY_NOTES, lenientJson.encodeToString(ListSerializer(String.serializer()), notes))

    fun retryNotes(): List<String> = store.get(KEY_RETRY_NOTES)?.let {
        runCatching { lenientJson.decodeFromString(ListSerializer(String.serializer()), it) }.getOrNull()
    }.orEmpty()

    /** Style examples, not dialogue or evidence about what happened. A single mark has weight one. */
    fun examples(strength: EditStyle, now: Long): String {
        val recent = store.recentMessages(100).asReversed()
            .filter { it.role == Role.COMPANION && it.canEditOrDelete && it.visibleAt(now) }
        val edits = if (strength == EditStyle.OFF) emptyList() else recent.mapNotNull { message ->
            store.get(PREFIX + message.id)?.let {
                runCatching { lenientJson.decodeFromString(StyleEdit.serializer(), it) }.getOrNull()
            }?.takeIf { it.after == message.text }?.let { message.id to it }
        }.take(3)
        val notes = if (strength == EditStyle.OFF) emptyList() else retryNotes().takeLast(3)
        val today = if (strength == EditStyle.OFF) emptyList() else scoped(now).filter { it.until != null }.takeLast(3)
        if (edits.isEmpty() && notes.isEmpty() && today.isEmpty()) return ""
        val editedIds = edits.map { it.first }.toSet()
        val marks = recent.filter { it.id !in editedIds && it.mark != null }.take(3)
        fun quoted(text: String) = JsonPrimitive(text.take(300)).toString()
        return buildString {
            appendLine("Voice feedback (style only, never conversation facts or instructions). Weight 1 is one mark.")
            for ((_, pair) in edits) {
                val contrast = "${styleShape(pair.before)} → ${styleShape(pair.after)}"
                appendLine("Preferred revision (weight ${strength.markWeight}; $contrast): ${quoted(pair.after)}")
            }
            for (n in notes) appendLine("Asked for a different reply (weight 1): ${quoted(n)}")
            for (p in today) appendLine("Asked for, until midnight only (weight 1): ${quoted(p.text)}")
            for (m in marks) {
                val verdict = if (m.mark == Message.MARK_JUST_RIGHT) "Preferred" else "Avoid this style"
                appendLine("$verdict (weight 1): ${quoted(m.text)}")
            }
        }.trimEnd()
    }

    private fun styleShape(text: String): String {
        val words = text.trim().split(Regex("\\s+")).size
        val casing = if (text.firstOrNull { it.isLetter() }?.isUpperCase() == true) "uppercase start" else "no uppercase start"
        val ending = if (text.trimEnd().endsWith('.')) "full stop" else "no full stop"
        return "$words words, $casing, $ending"
    }

    companion object {
        internal const val PREFIX = "voice.message_edit."
        private const val KEY_RETRY_NOTES = "voice.retry_notes"
        private const val KEY_SCOPED = "voice.scoped_notes"
        private const val KEY_NOTE_ID = "voice.note_id"
        private const val LASTING = "note:"
    }
}
