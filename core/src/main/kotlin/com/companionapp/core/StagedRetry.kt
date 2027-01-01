package com.companionapp.core

import kotlinx.serialization.Serializable

/** What the person asked a retry to do differently, kept until a replacement is saved so Try again still has it. */
@Serializable
data class RetryDraft(val messageId: Long, val note: String = "", val teachVoice: Boolean = true) {
    // Outside the constructor so two drafts of the same request still compare equal.
    /** When this note was first given, which fixes where "today" ends. */
    var at: Long = 0
    /** The scope the person chose, if they chose one. */
    var scope: NoteScope? = null
}

/** The messages one retry removes and answers again. */
internal data class RetryRange(
    val exchangeId: Long, val rewindTo: Long, val discard: List<Message>, val answered: List<Message>,
)

/** A written answer that isn't in the chat yet. [publish] saves it, inside the caller's transaction. */
internal class PreparedRetry(
    val messageId: Long, val note: String, val serviceVersion: Long, val waiting: List<String?>,
    val discardIds: Set<Long>, val conversation: List<Any?>, val forgotten: Long,
    val reminders: List<Any?>, val staged: StagedStore,
    val publish: () -> ExchangeOutcome,
    val rewindAt: Long,
)

/**
 * What has to be unchanged before a reviewed range is replaced: every message's words, and for the ones being
 * removed also the person's own feedback on them. Read receipts and notices are not a change.
 */
internal fun conversationRevision(store: Store, discardIds: Set<Long>): List<Any?> {
    val reactions = store.records(Reactions.K_REACTION)
        .filter { (key, _) -> key.endsWith(":user") && key.substringBefore(':').toLongOrNull() in discardIds }
    return store.messagesAfter(0).filter { it.role != Role.SYSTEM }
        .map { listOf(it.id, it.text, it.editedAt, it.mark.takeIf { _ -> it.id in discardIds }) } + reactions
}

/**
 * A copy-on-write view of [base] for writing an answer without touching the chat. Writes stay here until
 * [applyAnswer]; spending goes straight through, because a call is charged whether or not its answer is used.
 * Inside [live], everything goes to [base].
 */
internal class StagedStore(private val base: Store) : Store {
    /** Everything written so far, as one value so a failed inner transaction can put it back. */
    private data class Writes(
        val messages: Map<Long, Message>,
        val kv: Map<String, String?> = emptyMap(),
        val records: Map<Pair<String, String>, String?> = emptyMap(),
        val memories: List<Memory>? = null,
        val summaries: List<Summary>? = null,
        /** For the answer's own writes: which they were, and the value each one replaced. */
        val answering: Boolean = false,
        val kvBefore: Map<String, String?> = emptyMap(),
        val recordsBefore: Map<Pair<String, String>, String?> = emptyMap(),
        val answeredMessages: Set<Long> = emptySet(),
    )

    private var live = false
    private var w = Writes(base.messagesAfter(0).associateBy { it.id })

    /** From here on, writes belong to the answer rather than to the rewind (which is redone on [base]). */
    fun startAnswer() { w = w.copy(answering = true) }

    fun <T> live(block: () -> T): T {
        live = true
        return try { block() } finally { live = false }
    }

    /** Copies the answer's own writes to [base], leaving anything something else changed meanwhile. */
    fun applyAnswer() {
        for ((key, before) in w.kvBefore) if (base.get(key) == before) base.put(key, w.kv[key])
        for ((at, before) in w.recordsBefore) {
            if (base.record(at.first, at.second) == before) base.putRecord(at.first, at.second, w.records[at])
        }
        for (id in w.answeredMessages) {
            val mine = w.messages[id] ?: continue
            base.message(id)?.let { base.updateMessage(it.copy(kind = mine.kind, seenAt = it.seenAt ?: mine.seenAt)) }
        }
    }

    private fun unsupported(what: String): Nothing = error("A reply being written can't $what")

    override fun <T> transaction(block: () -> T): T {
        if (live) return base.transaction(block)
        val saved = w
        return try {
            block()
        } catch (failure: Throwable) {
            w = saved
            throw failure
        }
    }

    // ---- messages ----

    private fun visible() = w.messages.values.filter { it.deletedAt == null }
        .sortedWith(compareBy({ it.deliverAt }, { it.id }))

    /** Only a failure notice is ever added while writing, and the retry reports its own failure instead. */
    override fun addMessage(m: Message): Long = if (live) base.addMessage(m) else 0L

    override fun updateMessage(m: Message) {
        if (live) return base.updateMessage(m)
        w = w.copy(messages = w.messages + (m.id to m),
            answeredMessages = if (w.answering) w.answeredMessages + m.id else w.answeredMessages)
    }

    override fun message(id: Long): Message? = if (live) base.message(id) else w.messages[id] ?: base.message(id)

    override fun editMessage(id: Long, newText: String, at: Long): Message? =
        if (live) base.editMessage(id, newText, at) else unsupported("edit a message")

    override fun deleteMessage(id: Long, at: Long): Message? {
        if (live) return base.deleteMessage(id, at)
        val before = message(id)?.takeIf { it.canEditOrDelete } ?: return null
        updateMessage(before.copy(deletedAt = at))
        return before
    }

    override fun recentMessages(limit: Int): List<Message> =
        if (live) base.recentMessages(limit) else visible().takeLast(limit)

    override fun messagesAfter(id: Long): List<Message> =
        if (live) base.messagesAfter(id) else visible().filter { it.id > id }

    override fun messagesBetween(start: Long, end: Long): List<Message> =
        if (live) base.messagesBetween(start, end)
        else visible().filter { (if (it.role == Role.COMPANION) it.deliverAt else it.createdAt) in start until end }

    override fun deleteUndelivered(now: Long): Int =
        if (live) base.deleteUndelivered(now) else unsupported("drop waiting messages")

    override fun markSeen(ids: List<Long>, at: Long) {
        if (live) return base.markSeen(ids, at)
        ids.forEach { id -> message(id)?.takeIf { it.seenAt == null }?.let { updateMessage(it.copy(seenAt = at)) } }
    }

    override fun setMark(id: Long, mark: String?) = if (live) base.setMark(id, mark) else unsupported("mark a message")

    // ---- spending ----

    override fun addCost(c: CostEntry) = base.addCost(c)
    override fun costSince(at: Long) = base.costSince(at)
    override fun recentCosts(limit: Int) = base.recentCosts(limit)

    // ---- values and records ----

    override fun get(key: String): String? = if (!live && key in w.kv) w.kv[key] else base.get(key)

    override fun put(key: String, value: String?) {
        if (live) return base.put(key, value)
        if (w.answering && key !in w.kvBefore) w = w.copy(kvBefore = w.kvBefore + (key to get(key)))
        w = w.copy(kv = w.kv + (key to value))
    }

    /** Real numbers, so an ID handed out while writing can never be handed out again. */
    override fun nextId(counterKey: String): Long = base.nextId(counterKey)

    override fun kvKeys(prefix: String): List<String> {
        if (live) return base.kvKeys(prefix)
        val mine = w.kv.filterKeys { it.startsWith(prefix) }
        return (base.kvKeys(prefix).filter { it !in mine } + mine.filterValues { it != null }.keys).sorted()
    }

    override fun deleteKvPrefix(prefix: String) =
        if (live) base.deleteKvPrefix(prefix) else kvKeys(prefix).forEach { put(it, null) }

    override fun record(kind: String, key: String): String? =
        if (!live && (kind to key) in w.records) w.records[kind to key] else base.record(kind, key)

    override fun putRecord(kind: String, key: String, json: String?) {
        if (live) return base.putRecord(kind, key, json)
        val at = kind to key
        if (w.answering && at !in w.recordsBefore) w = w.copy(recordsBefore = w.recordsBefore + (at to record(kind, key)))
        w = w.copy(records = w.records + (at to json))
    }

    override fun records(kind: String): List<Pair<String, String>> {
        if (live) return base.records(kind)
        val mine = w.records.filterKeys { it.first == kind }
        if (mine.isEmpty()) return base.records(kind)
        return (base.records(kind).filter { (kind to it.first) !in mine } +
            mine.mapNotNull { (at, json) -> json?.let { at.second to it } }).sortedBy { it.first }
    }

    // ---- memory ----

    override fun addMemory(m: Memory): Long = if (live) base.addMemory(m) else unsupported("add a memory")

    override fun updateMemory(m: Memory) = if (live) base.updateMemory(m) else unsupported("change a memory")
    override fun restoreMemory(m: Memory) = if (live) base.restoreMemory(m) else unsupported("restore a memory")
    override fun memory(id: Long): Memory? = if (live) base.memory(id) else memories().firstOrNull { it.id == id }
    override fun memories(): List<Memory> {
        if (live) return base.memories()
        val pending = kvKeys(CaptureRevisions.PENDING_MEMORY_PREFIX).toSet()
        return memoriesIncludingPending().filter { CaptureRevisions.PENDING_MEMORY_PREFIX + it.id !in pending }
    }
    override fun memoriesIncludingPending(): List<Memory> =
        if (live) base.memoriesIncludingPending() else w.memories ?: base.memoriesIncludingPending()

    override fun deleteMemories(ids: Collection<Long>) {
        if (live) return base.deleteMemories(ids)
        w = w.copy(memories = memoriesIncludingPending().filter { it.id !in ids })
    }

    override fun addSummary(s: Summary): Long = if (live) base.addSummary(s) else unsupported("add a summary")
    override fun updateSummary(s: Summary) = if (live) base.updateSummary(s) else unsupported("change a summary")
    override fun summaries(): List<Summary> = if (live) base.summaries() else w.summaries ?: base.summaries()
    override fun deleteSummaries(ids: Collection<Long>) {
        if (live) return base.deleteSummaries(ids)
        w = w.copy(summaries = summaries().filter { it.id !in ids })
    }

    override fun addTombstone(t: Tombstone): Long = if (live) base.addTombstone(t) else unsupported("forget a memory")
    override fun tombstones(): List<Tombstone> = base.tombstones()
    override fun deleteTombstone(id: Long) = if (live) base.deleteTombstone(id) else unsupported("allow a memory again")

    override fun changeRevision(): Long = base.changeRevision()
    override fun index(): StoreIndex = if (live) base.index() else ReadOnlyStoreIndex(base.index())
    override fun sharedUrls(): Set<String> = base.sharedUrls()
    override fun wipe(part: String) = if (live) base.wipe(part) else unsupported("wipe $part")
}
