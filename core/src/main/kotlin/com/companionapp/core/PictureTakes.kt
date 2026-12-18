package com.companionapp.core

import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer

/** One take of a generated picture as stored: the file's path in the app's images folder, or what went wrong. */
@Serializable
data class StoredTake(val model: String, val path: String, val costUsd: Double? = null, val problem: String? = null)

/**
 * Picture takes (round 2, steps B7 and B8): the takes of a generated picture kept in the store under
 * "picture_takes.<id>" so they survive the screen that made them. An absent or broken record reads as empty.
 */
object PictureTakes {
    const val KIND_PREFIX = "picture_takes."
    const val KEPT_PREFIX = "picture_kept."
    private val listSerializer = ListSerializer(StoredTake.serializer())

    fun save(store: Store, id: String, takes: List<StoredTake>) =
        store.put(KIND_PREFIX + id, lenientJson.encodeToString(listSerializer, takes))

    /** The takes recorded under [id]; empty when there are none or the record can't be read. */
    fun load(store: Store, id: String): List<StoredTake> =
        store.get(KIND_PREFIX + id)
            ?.let { runCatching { lenientJson.decodeFromString(listSerializer, it) }.getOrNull() }
            ?: emptyList()

    fun clear(store: Store, id: String) = store.put(KIND_PREFIX + id, null)

    fun saveKept(store: Store, id: String, path: String) = store.put(KEPT_PREFIX + id, path)

    fun kept(store: Store, id: String): String? = store.get(KEPT_PREFIX + id)

    fun clearKept(store: Store, id: String) = store.put(KEPT_PREFIX + id, null)

    /** Clears every kept link whose value is [path] (the picture on the Pictures screen is going away). */
    fun clearKeptByPath(store: Store, path: String) {
        for (key in store.kvKeys(KEPT_PREFIX)) if (store.get(key) == path) store.put(key, null)
    }

    /** A picture message is going away: delete its unkept take files, clear both records, keep a kept file (it is in the ten). */
    fun dropMessage(store: Store, id: String, delete: (String) -> Unit) {
        val keep = kept(store, id)
        load(store, id).forEach { if (it.path != keep) runCatching { delete(it.path) } }
        clear(store, id)
        clearKept(store, id)
    }
}
