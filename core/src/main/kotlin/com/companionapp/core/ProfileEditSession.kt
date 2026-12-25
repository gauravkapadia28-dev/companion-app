package com.companionapp.core

/** One tap on Save: finished results count only while the draft they were computed from is still on screen. */
data class SaveRequest(val id: Long, val generation: Long, val editId: String, val editRevision: Long)

/**
 * The private draft behind one open profile editor: its [draft], the writer that keeps it on the phone and
 * the Save in progress. Edits and [whileCurrent] share one lock, so a review is never recorded for words
 * that have already changed.
 */
class ProfileEditSession(
    private val store: Store,
    private val personKey: String,
    saved: CharacterCard,
    private val now: () -> Long,
    private val dropReviews: (editId: String) -> Int,
) {
    private val lock = Any()
    private val initial = WhoDraftStore.read(store, personKey)

    /** Whether this visit has a copy on the phone; the first write of a new visit has to open it. */
    @Volatile private var stored = initial != null

    var draft: EditingDraft =
        (if (initial == null) EditingDraft(personKey, saved)
        else EditingDraft(personKey, saved, visitId = initial.visitId).also { it.restore(initial) })
        private set

    /** Advances whenever work computed from an earlier draft goes out of date. */
    @Volatile var generation = 0L
        private set
    @Volatile var left = false
        private set
    private var requests = 0L
    private var saving: Long? = null

    private val writer = DraftWriter<WhoDraft>({ snapshot ->
        check(if (stored) WhoDraftStore.write(store, snapshot) else WhoDraftStore.start(store, snapshot)) {
            "The private draft changed; review it again."
        }
        stored = true
    })

    /** Why the latest private write failed, or null when the draft on the phone is up to date. */
    val lastError: Throwable? get() = writer.lastError

    fun edit(next: CharacterCard) {
        mutate { it.set(next); true }
    }

    /** Remembers the open topic, on the phone only once there is an edit to come back to. */
    fun openTopic(topicId: String) = synchronized(lock) {
        draft.topicId = topicId
        if (draft.dirty) writer.submit(draft.snapshot(now()), typing = false)
    }

    fun keepSaved(fields: Set<String>): Boolean = mutate { it.keepSaved(fields) }

    fun keepMine(fields: Set<String>): Boolean = mutate { it.keepMine(fields) }

    private fun mutate(change: (EditingDraft) -> Boolean): Boolean = synchronized(lock) {
        if (!change(draft)) return false
        generation++
        writer.submit(draft.snapshot(now()), typing = false)
        true
    }

    /** Puts exactly the visible draft on the phone, including a restore that merged newer saved fields. */
    fun persist(): Boolean {
        writer.submit(draft.snapshot(now()), typing = false)
        writer.flush()
        return writer.lastError == null
    }

    /** Claims Save for the draft as it is now; null while another Save runs or a conflict is undecided. */
    fun beginSave(): SaveRequest? = synchronized(lock) {
        if (saving != null || draft.restoreConflicts.isNotEmpty()) return null
        val request = SaveRequest(++requests, generation, draft.visitId, draft.revision)
        saving = request.id
        request
    }

    /** Runs [block] only if nothing changed since [request]; an edit waits until it has finished. */
    fun whileCurrent(request: SaveRequest, block: () -> Unit): Boolean = synchronized(lock) {
        if (request.generation != generation) return false
        block()
        true
    }

    /** Ends [request], letting Save be pressed again, and says whether its result still fits the draft. */
    fun finish(request: SaveRequest): Boolean = synchronized(lock) {
        if (saving == request.id) saving = null
        request.generation == generation
    }

    /**
     * Ends this edit without publishing it: its private copy and its reviews close together, and the editor
     * starts a new visit from [saved]. On failure the draft stays as it was and false comes back.
     */
    fun retire(saved: CharacterCard): Boolean {
        writer.flush()
        if (writer.lastError != null) return false
        if (stored) {
            if (!persist()) return false
            val snapshot = draft.snapshot(now())
            val closed = runCatching {
                store.transaction {
                    WhoDraftStore.close(store, snapshot).also { if (it) dropReviews(snapshot.visitId) }
                }
            }.getOrDefault(false)
            if (!closed) return false
        }
        synchronized(lock) {
            draft = EditingDraft(personKey, saved).also { it.topicId = draft.topicId }
            stored = false
            generation++
        }
        return true
    }

    /** The editor is closing: late results are ignored and the last edit reaches the phone. */
    fun leave() {
        synchronized(lock) {
            left = true
            generation++
        }
        writer.close()
    }
}
