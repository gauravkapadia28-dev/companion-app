package com.companionapp.core

import kotlinx.serialization.Serializable

/** An unfinished edit to a memory, kept so that going to a source message and back doesn't lose it. */
@Serializable
data class MemoryEditDraft(
    val text: String, val importance: Int, val pinned: Boolean, val neverForget: Boolean,
    /** The memory's wording when the edit began. A draft over other wording, such as forgotten words, is dropped. */
    val base: String,
) {
    companion object {
        // Under "memory." so that deleting their memory deletes this too.
        private const val KEY = "memory.edit_draft."

        fun read(store: Store, id: Long, current: String): MemoryEditDraft? = store.get(KEY + id)
            ?.let { runCatching { lenientJson.decodeFromString(serializer(), it) }.getOrNull() }
            ?.takeIf { it.base == current }

        fun write(store: Store, id: Long, draft: MemoryEditDraft?) =
            store.put(KEY + id, draft?.let { lenientJson.encodeToString(serializer(), it) })
    }
}
