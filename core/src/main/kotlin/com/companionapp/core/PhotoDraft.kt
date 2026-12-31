package com.companionapp.core

/** B04.3: the attached but unsent photo, by path, so it survives a detour or a restart. */
object PhotoDraft {
    internal const val KEY = "chat.unsent_photo"

    /** The path kept for this installation, store and person, or null. The caller checks the file is there. */
    fun restore(store: Store, generation: Long): String? {
        val owner = LinkState.person(store) ?: return null
        val raw = store.get(KEY) ?: return null
        val prefix = "$generation:${Readiness.storeGeneration(store)}:$owner:"
        return if (raw.startsWith(prefix)) raw.removePrefix(prefix).ifEmpty { null } else null
    }

    fun save(store: Store, generation: Long, path: String?) {
        store.transaction {
            if (path == null) store.put(KEY, null)
            else store.put(KEY, "$generation:${Readiness.storeGeneration(store)}:${LinkState.ensurePerson(store)}:$path")
        }
    }
}
