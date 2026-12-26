package com.companionapp.core

/** A local pointer only. Never duplicate the quoted message's contents. */
object ReplyDraft {
    internal const val KEY = "chat.unsent_reply"

    fun restore(store: Store, generation: Long, now: Long): Long? {
        val owner = LinkState.person(store) ?: return null
        val raw = store.get(KEY) ?: return null
        val prefix = "$generation:${Readiness.storeGeneration(store)}:$owner:"
        if (!raw.startsWith(prefix)) return null
        val id = raw.removePrefix(prefix).toLongOrNull() ?: return null
        return store.message(id)?.takeIf { it.visibleAt(now) && it.kind != Message.KIND_REACTION }?.id
    }

    /** Reject a late callback from an editor belonging to a different person. */
    fun save(store: Store, generation: Long, owner: String?, id: Long?): String? = store.transaction {
        check(owner == LinkState.person(store))
        if (id == null) {
            store.put(KEY, null)
            owner
        } else {
            val person = LinkState.ensurePerson(store)
            store.put(KEY, "$generation:${Readiness.storeGeneration(store)}:$person:$id")
            person
        }
    }
}
