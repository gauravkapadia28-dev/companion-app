package com.companionapp.core

import kotlinx.serialization.Serializable

/**
 * Round 4, A8: a dated "About us" entry on Closeness, separate from memories and never a numerical vote.
 * [version] rises on a local edit so conditional Undo leaves later changes alone.
 */
@Serializable
data class UsNote(
    val id: String,
    val text: String,
    val at: Long,
    val version: Int = 0,
    /** companion2 when returned and approved in the private app, blank when written here. */
    val source: String = "",
)

object UsNotes {
    const val KIND = "us_note"
    const val KEY_NEXT = "usnote.next_id"

    fun all(store: Store): List<UsNote> = store.records(KIND).mapNotNull { (_, json) ->
        runCatching { lenientJson.decodeFromString(UsNote.serializer(), json) }.getOrNull()
    }.sortedWith(compareBy<UsNote> { it.at }.thenBy { it.id })

    fun get(store: Store, id: String): UsNote? = store.record(KIND, id)?.let {
        runCatching { lenientJson.decodeFromString(UsNote.serializer(), it) }.getOrNull()
    }

    private fun save(store: Store, note: UsNote) =
        store.putRecord(KIND, note.id, lenientJson.encodeToString(UsNote.serializer(), note))

    fun restore(store: Store, note: UsNote) = save(store, note)

    fun add(store: Store, text: String, at: Long, source: String = ""): UsNote? {
        val t = text.trim()
        if (t.isEmpty()) return null
        val note = UsNote("n" + store.nextId(KEY_NEXT), t, at, 0, source)
        save(store, note)
        return note
    }

    fun edit(store: Store, id: String, text: String, now: Long): UsNote? {
        val old = get(store, id) ?: return null
        val t = text.trim()
        if (t.isEmpty()) return null
        val updated = old.copy(text = t, version = old.version + 1)
        save(store, updated)
        return updated
    }

    fun remove(store: Store, id: String) = store.putRecord(KIND, id, null)

    /** Notes relevant to a conversation: any content word shared with the query, never all of them blindly. */
    fun relevant(store: Store, tokens: Set<String>, limit: Int = 2): List<UsNote> {
        if (tokens.isEmpty()) return emptyList()
        return all(store).map { note -> note to Words.tokens(note.text).count { it in tokens } }
            .filter { it.second > 0 }
            .sortedWith(compareByDescending<Pair<UsNote, Int>> { it.second }.thenByDescending { it.first.at })
            .take(limit).map { it.first }
    }

    fun contextLines(notes: List<UsNote>): List<String> =
        notes.map { "About us: ${it.text.replace(Regex("\\s+"), " ").take(240)}" }
}
