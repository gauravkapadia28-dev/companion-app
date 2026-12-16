package com.companionapp.core

/** Replays revised evidence through the regular capture pass without rewinding its cursor. */
internal class CaptureRevisions(private val store: Store) {
    fun rememberWindow(first: Long, last: Long) {
        store.put(WINDOW_PREFIX + first, last.toString())
    }

    private fun queued(): List<Pair<String, Message?>> = store.kvKeys(QUEUE_PREFIX).map { key ->
        val message = key.removePrefix(QUEUE_PREFIX).toLongOrNull()?.let(store::message)
        key to message?.takeIf { it.isCaptureCandidate() }
    }

    fun dueAt(now: Long): Long? =
        queued().minOfOrNull { (_, message) -> message?.deliverAt?.coerceAtLeast(now) ?: now }

    fun pending(now: Long): List<Message> = queued().mapNotNull { it.second }
        .filter { it.visibleAt(now) }.sortedBy { it.id }

    fun discardInvalid() {
        val invalid = queued().filter { it.second == null }
        if (invalid.isEmpty()) return
        invalid.forEach { (key, _) -> store.put(key, null) }
        complete(emptyList())
    }

    fun invalidate(message: Message, deleted: Boolean) {
        val since = store.get(MemoryKeeper.KEY_CAPTURED)?.toLongOrNull() ?: 0L
        val window = linkedSetOf(message.id)
        for (key in store.kvKeys(WINDOW_PREFIX)) {
            val first = key.removePrefix(WINDOW_PREFIX).toLongOrNull() ?: continue
            val last = store.get(key)?.toLongOrNull() ?: continue
            if (message.id in first..last) {
                window += store.messagesAfter(first - 1).filter { it.id <= last && it.isCaptureCandidate() }.map { it.id }
            }
        }

        val memories = store.memoriesIncludingPending().filter { it.source != Memory.SOURCE_YOU }
        val affected = memories.filter { m -> m.sourceIds.any { it in window } }.map { it.id }.toMutableSet()
        do {
            val added = memories.filter { m -> m.id !in affected && m.derivedFrom.any { it in affected } }
            affected += added.map { it.id }
        } while (added.isNotEmpty())

        if (deleted) store.put(QUEUE_PREFIX + message.id, null)
        val evidence = window + memories.filter { it.id in affected }.flatMap { it.sourceIds }
        for (id in evidence) {
            if (id <= since && store.message(id)?.isCaptureCandidate() == true) store.put(QUEUE_PREFIX + id, "1")
        }

        for (m in memories.filter { it.id in affected }) {
            val hasSource = m.sourceIds.any { store.message(it)?.isCaptureCandidate() == true }
            val hasIndependentParent = m.derivedFrom.any { it !in affected && store.memory(it) != null }
            if (deleted && !hasSource && !hasIndependentParent) {
                store.deleteMemories(listOf(m.id))
                store.put(PENDING_MEMORY_PREFIX + m.id, null)
            } else {
                // Until capture can extract facts from the revised evidence, don't recall, embed or curate the old wording.
                store.put(PENDING_MEMORY_PREFIX + m.id, "1")
            }
        }
        complete(emptyList())
    }

    /** Reuse a pending row only once fresh extraction supports it, never as input to extraction. */
    fun replacePending(replacement: Memory, threshold: Double): Boolean {
        val match = store.memoriesIncludingPending().firstOrNull {
            it.source != Memory.SOURCE_YOU && it.kind == replacement.kind &&
                store.get(PENDING_MEMORY_PREFIX + it.id) != null &&
                it.sourceIds.any { id -> id in replacement.sourceIds } &&
                (it.text == replacement.text || it.isDuplicate(replacement.kind, replacement.text, threshold))
        } ?: return false
        store.updateMemory(replacement.copy(id = match.id, createdAt = match.createdAt,
            pinned = match.pinned, neverForget = match.neverForget,
            protected = match.protected || replacement.protected))
        store.put(PENDING_MEMORY_PREFIX + match.id, null)
        return true
    }

    fun complete(replayed: List<Message>) {
        replayed.forEach { store.put(QUEUE_PREFIX + it.id, null) }
        if (store.kvKeys(QUEUE_PREFIX).isNotEmpty()) return
        val keys = store.kvKeys(PENDING_MEMORY_PREFIX)
        store.deleteMemories(keys.mapNotNull { it.removePrefix(PENDING_MEMORY_PREFIX).toLongOrNull() })
        keys.forEach { store.put(it, null) }
    }

    companion object {
        const val PENDING_MEMORY_PREFIX = "memory.pending_recapture."
        private const val WINDOW_PREFIX = "memory.capture_window."
        private const val QUEUE_PREFIX = "memory.recapture_message."
    }
}
