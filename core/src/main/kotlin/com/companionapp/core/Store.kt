package com.companionapp.core

/** Persistence the engine needs. The app implements it over SQLite; tests use [InMemoryStore]. */
interface Store {
    fun addMessage(m: Message): Long
    fun updateMessage(m: Message)
    /** Direct lookup, including soft-deleted rows. */
    fun message(id: Long): Message?
    /** Batch lookup with the same visibility as [message]. */
    fun messagesByIds(ids: Collection<Long>): List<Message> = ids.distinct().mapNotNull(::message)
    /** Returns the previous row if a change was made. */
    fun editMessage(id: Long, newText: String, at: Long): Message?
    fun deleteMessage(id: Long, at: Long): Message?
    /** The last [limit] non-deleted messages by delivery time, oldest first, including ones not yet delivered. */
    fun recentMessages(limit: Int): List<Message>
    /** Messages with IDs greater than [id], ordered by delivery time rather than by ID. */
    fun messagesAfter(id: Long): List<Message>
    /** Deletes companion bubbles not yet delivered at [now]; returns how many. */
    fun deleteUndelivered(now: Long): Int
    fun markSeen(ids: List<Long>, at: Long)
    fun setMark(id: Long, mark: String?)

    fun addCost(c: CostEntry)
    fun costSince(at: Long): Double
    fun costSinceForJob(at: Long, job: String): Double =
        recentCosts(Int.MAX_VALUE).filter { it.at >= at && it.job == job }.sumOf { it.costUsd }
    fun recentCosts(limit: Int): List<CostEntry>

    fun get(key: String): String?
    fun put(key: String, value: String?)

    /** Allocates the current counter value (starting at 1) and advances it atomically. */
    fun nextId(counterKey: String): Long

    /**
     * Runs synchronous store work atomically on the calling thread. Nested calls join the outer
     * transaction; an exception escaping a nested block prevents the outer commit even if caught.
     * Store wrappers must forward this call to the backing store that performs their writes.
     */
    fun <T> transaction(block: () -> T): T

    /** Visible messages whose time (sent, or delivered for the companion) falls in [start, end). */
    fun messagesBetween(start: Long, end: Long): List<Message>

    /**
     * Round 4, A7.1: a change revision for a captured generation check. Stores may return 0; the SQLite
     * store returns a counter that advances on committed writes.
     */
    fun changeRevision(): Long = 0L

    /** Persistent or in-memory derived search/tag/entity/episode/provenance/bond index. */
    fun index(): StoreIndex = EmptyStoreIndex

    /** All URLs ever sent by the user in visible non-deleted messages (no 300-message cap). */
    fun sharedUrls(): Set<String> = recentMessages(Int.MAX_VALUE)
        .filter { it.role == Role.USER && it.deletedAt == null }
        .flatMap { LinkPreviewer.urlsIn(it.text) }
        .map { it.trim().trimEnd('/', '.', ',', ')').lowercase() }
        .toSet()

    /**
     * Round 4, A7.1: visible shared chat rows for a forward snapshot, newest first, keyset-paged by
     * (deliverAt, id). Private, deleted, pending, notice, reaction and media rows never appear.
     */
    fun sharedMessagesDescending(cutoff: Long, beforeDeliverAt: Long, beforeId: Long, limit: Int): List<Message> =
        recentMessages(Int.MAX_VALUE)
            .filter { it.visibleAt(cutoff) && (it.role == Role.USER || it.role == Role.COMPANION) && it.kind in LinkV2.SHARED_MESSAGE_KINDS }
            .filter { it.deliverAt < beforeDeliverAt || (it.deliverAt == beforeDeliverAt && it.id < beforeId) }
            .sortedWith(compareByDescending<Message> { it.deliverAt }.thenByDescending { it.id })
            .take(limit)

    /** Number of eligible visible shared chat rows at [cutoff], used to count optional omissions. */
    fun countSharedMessages(cutoff: Long): Int =
        recentMessages(Int.MAX_VALUE).count {
            it.visibleAt(cutoff) && (it.role == Role.USER || it.role == Role.COMPANION) && it.kind in LinkV2.SHARED_MESSAGE_KINDS
        }

    fun addMemory(m: Memory): Long
    fun updateMemory(m: Memory)
    /** Puts a deleted memory back under its own id and contents, for Undo. */
    fun restoreMemory(m: Memory)
    fun memory(id: Long): Memory?
    fun memories(): List<Memory>
    fun memoriesIncludingPending(): List<Memory>
    fun deleteMemories(ids: Collection<Long>)

    fun addSummary(s: Summary): Long
    fun updateSummary(s: Summary)
    fun summaries(): List<Summary>
    fun deleteSummaries(ids: Collection<Long>)

    fun addTombstone(t: Tombstone): Long
    fun tombstones(): List<Tombstone>
    fun deleteTombstone(id: Long)

    /** Its life (plans, events, storylines, cast, places, diary, weather, festivals) as JSON records by kind and key. */
    fun putRecord(kind: String, key: String, json: String?)
    fun record(kind: String, key: String): String?
    /** All records of a kind as (key, json), ordered by key. */
    fun records(kind: String): List<Pair<String, String>>

    /** Empties one part: "messages", "memory" (memories, summaries, what you deleted), "life" (every record) or "costs". */
    fun wipe(part: String)
    fun deleteKvPrefix(prefix: String)
    fun kvKeys(prefix: String): List<String>
}

object EmptyStoreIndex : StoreIndex {
    override fun saveEpisode(ep: ConversationEpisode): Long = 0L
    override fun episode(id: Long): ConversationEpisode? = null
    override fun latestEpisode(): ConversationEpisode? = null
    override fun episodes(limit: Int): List<ConversationEpisode> = emptyList()
    override fun episodesByEventKey(eventKey: String): List<ConversationEpisode> = emptyList()
    override fun episodesByDate(localDate: String): List<ConversationEpisode> = emptyList()

    override fun replaceItemTags(itemType: String, itemId: Long, tags: List<ItemTag>) = Unit
    override fun tagsForItem(itemType: String, itemId: Long): List<ItemTag> = emptyList()
    override fun itemsByTags(tags: Collection<String>, itemType: String?): List<Pair<String, Long>> = emptyList()

    override fun replaceItemEntities(itemType: String, itemId: Long, entities: List<ItemEntity>) = Unit
    override fun entitiesForItem(itemType: String, itemId: Long): List<ItemEntity> = emptyList()
    override fun itemsByEntities(entities: Collection<Pair<String, String>>, itemType: String?): List<Pair<String, Long>> =
        emptyList()

    override fun replaceItemTemporal(itemType: String, itemId: Long, anchors: List<ItemTemporal>) = Unit
    override fun temporalForItem(itemType: String, itemId: Long): List<ItemTemporal> = emptyList()
    override fun itemsByDates(dates: Collection<String>, itemType: String?): List<Pair<String, Long>> = emptyList()

    override fun upsertFts(itemType: String, itemId: Long, titleOrAbout: String, body: String, tagsText: String) = Unit
    override fun deleteFts(itemType: String, itemId: Long) = Unit
    override fun searchFts(query: String, itemTypes: Set<String>, limit: Int): List<FtsHit> = emptyList()

    override fun purgeIndexFor(itemType: String, itemId: Long) = Unit

    override fun saveProvenance(p: ExchangeProvenance) = Unit
    override fun provenance(exchangeId: Long): ExchangeProvenance? = null
    override fun provenancesReferencingMemory(memoryId: Long): List<ExchangeProvenance> = emptyList()
    override fun provenancesReferencingMessage(messageId: Long): List<ExchangeProvenance> = emptyList()

    override fun addBondEvent(e: BondEvent): Long = 0L
    override fun bondEventsOn(localDate: String, includeReverted: Boolean): List<BondEvent> = emptyList()
    override fun bondEventsForMessage(sourceMsgId: Long): List<BondEvent> = emptyList()
    override fun revertBondEvents(ids: Collection<Long>, at: Long) = Unit

    override fun indexState(name: String): IndexState? = null
    override fun saveIndexState(state: IndexState) = Unit
}

class InMemoryStore : Store {
    private val messages = mutableListOf<Message>()
    private val costs = mutableListOf<CostEntry>()
    private val kv = mutableMapOf<String, String>()
    private var nextMessageId = 1L
    private var inTransaction = false
    private var transactionFailed = false
    private var revision = 0L
    private val memIndex = InMemoryIndex()

    @Synchronized override fun changeRevision(): Long = revision
    @Synchronized override fun index(): StoreIndex = memIndex
    private fun touched() { revision++ }

    @Synchronized override fun <T> transaction(block: () -> T): T {
        if (inTransaction) {
            return try {
                block()
            } catch (failure: Throwable) {
                transactionFailed = true
                throw failure
            }
        }

        val savedMessages = messages.toList()
        val savedCosts = costs.toList()
        val savedKv = kv.toMap()
        val savedMemories = mems.toList()
        val savedSummaries = sums.toList()
        val savedTombstones = tombs.toList()
        val savedLife = life.mapValues { java.util.TreeMap(it.value) }
        val savedIndex = memIndex.snapshot()
        val savedMessageId = nextMessageId
        val savedMemId = nextMemId
        val savedSumId = nextSumId
        val savedTombId = nextTombId

        inTransaction = true
        try {
            val result = block()
            check(!transactionFailed) { "A nested store transaction failed" }
            return result
        } catch (failure: Throwable) {
            messages.clear(); messages.addAll(savedMessages)
            costs.clear(); costs.addAll(savedCosts)
            kv.clear(); kv.putAll(savedKv)
            mems.clear(); mems.addAll(savedMemories)
            sums.clear(); sums.addAll(savedSummaries)
            tombs.clear(); tombs.addAll(savedTombstones)
            life.clear(); life.putAll(savedLife)
            memIndex.restore(savedIndex)
            nextMessageId = savedMessageId
            nextMemId = savedMemId
            nextSumId = savedSumId
            nextTombId = savedTombId
            throw failure
        } finally {
            inTransaction = false
            transactionFailed = false
        }
    }

    @Synchronized override fun addMessage(m: Message): Long {
        val id = nextMessageId++
        messages += m.copy(id = id)
        touched()
        return id
    }

    @Synchronized override fun updateMessage(m: Message) {
        val i = messages.indexOfFirst { it.id == m.id }
        if (i >= 0) { messages[i] = m; touched() }
    }

    @Synchronized override fun message(id: Long): Message? = messages.firstOrNull { it.id == id }

    @Synchronized override fun messagesByIds(ids: Collection<Long>): List<Message> {
        val wanted = ids.toSet()
        return messages.filter { it.id in wanted }
    }

    @Synchronized override fun editMessage(id: Long, newText: String, at: Long): Message? {
        val before = message(id)?.takeIf { it.canEditOrDelete && newText.isNotBlank() && it.text != newText } ?: return null
        updateMessage(before.copy(text = newText, editedAt = at, originalText = before.originalText ?: before.text))
        return before
    }

    @Synchronized override fun deleteMessage(id: Long, at: Long): Message? {
        val before = message(id)?.takeIf { it.canEditOrDelete } ?: return null
        updateMessage(before.copy(deletedAt = at))
        return before
    }

    @Synchronized override fun recentMessages(limit: Int): List<Message> =
        messages.filter { it.deletedAt == null }.sortedWith(compareBy({ it.deliverAt }, { it.id })).takeLast(limit)

    @Synchronized override fun messagesAfter(id: Long): List<Message> =
        messages.filter { it.id > id && it.deletedAt == null }.sortedWith(compareBy({ it.deliverAt }, { it.id }))

    @Synchronized override fun deleteUndelivered(now: Long): Int {
        val before = messages.size
        messages.removeAll { it.role == Role.COMPANION && it.deliverAt > now }
        return before - messages.size
    }

    @Synchronized override fun markSeen(ids: List<Long>, at: Long) {
        for (i in messages.indices) if (messages[i].id in ids && messages[i].seenAt == null) {
            messages[i] = messages[i].copy(seenAt = at)
        }
    }

    @Synchronized override fun setMark(id: Long, mark: String?) {
        val i = messages.indexOfFirst { it.id == id }
        if (i >= 0) messages[i] = messages[i].copy(mark = mark)
    }

    @Synchronized override fun addCost(c: CostEntry) { costs += c.copy(id = costs.size + 1L) }
    @Synchronized override fun costSince(at: Long) = costs.filter { it.at >= at }.sumOf { it.costUsd }
    @Synchronized override fun recentCosts(limit: Int) = costs.takeLast(limit).reversed()

    @Synchronized override fun get(key: String) = kv[key]
    @Synchronized override fun put(key: String, value: String?) {
        if (value == null) kv.remove(key) else kv[key] = value
        touched()
    }

    @Synchronized override fun nextId(counterKey: String): Long {
        val id = kv[counterKey]?.toLongOrNull() ?: 1L
        check(id < Long.MAX_VALUE) { "ID counter exhausted: $counterKey" }
        kv[counterKey] = (id + 1).toString()
        touched()
        return id
    }

    @Synchronized override fun messagesBetween(start: Long, end: Long): List<Message> =
        messages.filter {
            val t = if (it.role == Role.COMPANION) it.deliverAt else it.createdAt
            it.deletedAt == null && t >= start && t < end
        }
            .sortedWith(compareBy({ it.deliverAt }, { it.id }))

    private val mems = mutableListOf<Memory>()
    private val sums = mutableListOf<Summary>()
    private val tombs = mutableListOf<Tombstone>()
    private var nextMemId = 1L
    private var nextSumId = 1L
    private var nextTombId = 1L

    @Synchronized override fun addMemory(m: Memory): Long { val id = nextMemId++; mems += m.copy(id = id); touched(); return id }
    @Synchronized override fun updateMemory(m: Memory) { val i = mems.indexOfFirst { it.id == m.id }; if (i >= 0) { mems[i] = m; touched() } }
    @Synchronized override fun restoreMemory(m: Memory) {
        mems.removeAll { it.id == m.id }
        mems.add(m)
        mems.sortBy { it.id }
        if (m.id >= nextMemId) nextMemId = m.id + 1
        touched()
    }
    @Synchronized override fun memory(id: Long) =
        mems.firstOrNull { it.id == id && get(CaptureRevisions.PENDING_MEMORY_PREFIX + id) == null }
    @Synchronized override fun memories() =
        mems.filter { get(CaptureRevisions.PENDING_MEMORY_PREFIX + it.id) == null }
    @Synchronized override fun memoriesIncludingPending() = mems.toList()
    @Synchronized override fun deleteMemories(ids: Collection<Long>) { mems.removeAll { it.id in ids }; touched() }

    @Synchronized override fun addSummary(s: Summary): Long { val id = nextSumId++; sums += s.copy(id = id); return id }
    @Synchronized override fun updateSummary(s: Summary) { val i = sums.indexOfFirst { it.id == s.id }; if (i >= 0) sums[i] = s }
    @Synchronized override fun summaries() = sums.toList()
    @Synchronized override fun deleteSummaries(ids: Collection<Long>) { sums.removeAll { it.id in ids } }

    @Synchronized override fun addTombstone(t: Tombstone): Long { val id = nextTombId++; tombs += t.copy(id = id); return id }
    @Synchronized override fun tombstones() = tombs.toList()
    @Synchronized override fun deleteTombstone(id: Long) { tombs.removeAll { it.id == id } }

    private val life = mutableMapOf<String, java.util.TreeMap<String, String>>()
    @Synchronized override fun putRecord(kind: String, key: String, json: String?) {
        val m = life.getOrPut(kind) { java.util.TreeMap() }
        if (json == null) m.remove(key) else m[key] = json
        touched()
    }
    @Synchronized override fun record(kind: String, key: String) = life[kind]?.get(key)
    @Synchronized override fun records(kind: String) = life[kind]?.entries?.map { it.key to it.value } ?: emptyList()

    @Synchronized fun all(): List<Message> = messages.toList()
    @Synchronized override fun wipe(part: String) {
        when (part) {
            "messages" -> {
                messages.clear()
                memIndex.clearTypes(setOf(IndexItemType.MSG, IndexItemType.EPISODE))
                memIndex.clearEpisodes()
                memIndex.clearProvenance()
            }
            "memory" -> {
                mems.clear(); sums.clear(); tombs.clear()
                memIndex.clearTypes(setOf(IndexItemType.MEMORY, IndexItemType.SUMMARY))
                memIndex.clearProvenance()
            }
            "life" -> {
                life.clear()
                memIndex.clearBondEvents()
            }
            "bond_events" -> memIndex.clearBondEvents()
            "costs" -> costs.clear()
        }
        touched()
    }
    @Synchronized override fun deleteKvPrefix(prefix: String) { kv.keys.removeAll { it.startsWith(prefix) }; touched() }
    @Synchronized override fun kvKeys(prefix: String) = kv.keys.filter { it.startsWith(prefix) }.sorted()
}
