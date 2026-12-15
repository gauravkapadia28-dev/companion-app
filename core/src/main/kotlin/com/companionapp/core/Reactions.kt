package com.companionapp.core

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long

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
