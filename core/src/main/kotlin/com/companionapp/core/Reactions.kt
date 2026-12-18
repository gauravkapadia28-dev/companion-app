package com.companionapp.core

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import java.text.BreakIterator

@Serializable
data class Reaction(
    val messageId: Long,
    /** "user" or "companion". */
    val role: String,
    val emoji: String,
    val at: Long,
)

/** Emoji reactions and reply links attached to messages, kept apart from the messages themselves. */
class Reactions(private val store: Store) {
    companion object {
        const val K_REACTION = "reaction"
        const val K_REPLY = "msg_reply"

        fun roleName(role: Role): String = when (role) {
            Role.USER -> "user"
            Role.COMPANION -> "companion"
            Role.SYSTEM -> "system"
        }
    }

    private fun key(messageId: Long, role: Role) = "$messageId:${roleName(role)}"

    /** One reaction per side per message: a second one replaces the first. */
    fun set(messageId: Long, role: Role, emoji: String, at: Long) {
        val r = Reaction(messageId, roleName(role), emoji, at)
        store.putRecord(K_REACTION, key(messageId, role), lenientJson.encodeToString(Reaction.serializer(), r))
    }

    fun remove(messageId: Long, role: Role) {
        store.putRecord(K_REACTION, key(messageId, role), null)
    }

    /** Reactions on [messageId] that have happened by [now]. */
    fun on(messageId: Long, now: Long): List<Reaction> =
        store.records(K_REACTION).mapNotNull { (_, json) ->
            runCatching { lenientJson.decodeFromString(Reaction.serializer(), json) }.getOrNull()
        }.filter { it.messageId == messageId && it.at <= now }

    fun setReplyTo(messageId: Long, to: Long) {
        store.putRecord(K_REPLY, "$messageId", """{"to":$to}""")
    }

    fun replyTo(messageId: Long): Long? =
        store.record(K_REPLY, "$messageId")?.let { json ->
            runCatching { lenientJson.parseToJsonElement(json).jsonObject["to"]!!.jsonPrimitive.long }.getOrNull()
        }

    /** Removes reactions on, and reply links from or to, the given messages. */
    fun deleteFor(ids: Collection<Long>) {
        if (ids.isEmpty()) return
        val set = ids.toSet()
        for (id in set) {
            store.records(K_REACTION).map { it.first }.filter { it.startsWith("$id:") }
                .forEach { store.putRecord(K_REACTION, it, null) }
            store.putRecord(K_REPLY, "$id", null)
        }
        for ((key, json) in store.records(K_REPLY)) {
            val to = runCatching { lenientJson.parseToJsonElement(json).jsonObject["to"]!!.jsonPrimitive.long }.getOrNull()
            if (to != null && to in set) store.putRecord(K_REPLY, key, null)
        }
    }
}

/**
 * True when [s] is exactly one emoji: one grapheme cluster that is an emoji. A flag, a family or a
 * skin-toned emoji counts as one; two emoji, or plain text, is false.
 */
fun isSingleEmoji(s: String): Boolean {
    val t = s.trim()
    if (t.isEmpty()) return false
    val bi = BreakIterator.getCharacterInstance()
    bi.setText(t)
    val parts = mutableListOf<String>()
    var i = bi.first()
    while (true) {
        val j = bi.next()
        if (j == BreakIterator.DONE) break
        parts += t.substring(i, j)
        i = j
    }
    // Join what the plain iterator splits but a reader sees as one emoji: skin-tone modifiers and
    // combining marks, zero-width-joiner sequences (families), and pairs of regional indicators (flags).
    val merged = mutableListOf<String>()
    for (p in parts) {
        val last = merged.lastOrNull()
        val join = last != null && (
            last.endsWith("\u200D") || p.startsWith("\u200D") ||
                p.codePointAt(0).let { it in 0x1F3FB..0x1F3FF || it == 0x20E3 || it == 0xFE0F } ||
                (isRegionalIndicator(last) && singleCodePoint(last) && isRegionalIndicator(p) && singleCodePoint(p))
            )
        if (join) merged[merged.lastIndex] = last + p else merged += p
    }
    if (merged.size != 1) return false
    var k = 0
    while (k < t.length) {
        val cp = t.codePointAt(k)
        // A keycap (1️⃣) or an emoji-style selector (©️, ↔️) makes the one character an emoji.
        if (isEmojiCodePoint(cp) || cp == 0x20E3 || cp == 0xFE0F) return true
        k += Character.charCount(cp)
    }
    return false
}

private fun singleCodePoint(s: String) = s.isNotEmpty() && s.codePointCount(0, s.length) == 1
private fun isRegionalIndicator(s: String) = s.isNotEmpty() && s.codePointAt(0) in 0x1F1E6..0x1F1FF

private fun isEmojiCodePoint(cp: Int): Boolean =
    cp in 0x1F000..0x1FAFF || cp in 0x2600..0x27BF || cp in 0x2300..0x23FF || cp in 0x2B00..0x2BFF ||
        cp == 0x203C || cp == 0x2049 || cp == 0x2122 || cp == 0x2139 || cp == 0x3030 || cp == 0x303D || cp == 0x3297 || cp == 0x3299
