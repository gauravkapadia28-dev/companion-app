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
    fun recentCosts(limit: Int): List<CostEntry>

    fun get(key: String): String?
    fun put(key: String, value: String?)

    /** Visible messages whose time (sent, or delivered for the companion) falls in [start, end). */
    fun messagesBetween(start: Long, end: Long): List<Message>

    fun addMemory(m: Memory): Long
    fun updateMemory(m: Memory)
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

class InMemoryStore : Store {
    private val messages = mutableListOf<Message>()
    private val costs = mutableListOf<CostEntry>()
    private val kv = mutableMapOf<String, String>()
    private var nextId = 1L

    @Synchronized override fun addMessage(m: Message): Long {
        val id = nextId++
        messages += m.copy(id = id)
        return id
    }

    @Synchronized override fun updateMessage(m: Message) {
        val i = messages.indexOfFirst { it.id == m.id }
        if (i >= 0) messages[i] = m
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

    @Synchronized override fun addMemory(m: Memory): Long { val id = nextMemId++; mems += m.copy(id = id); return id }
    @Synchronized override fun updateMemory(m: Memory) { val i = mems.indexOfFirst { it.id == m.id }; if (i >= 0) mems[i] = m }
    @Synchronized override fun memory(id: Long) =
        mems.firstOrNull { it.id == id && get(CaptureRevisions.PENDING_MEMORY_PREFIX + id) == null }
    @Synchronized override fun memories() =
        mems.filter { get(CaptureRevisions.PENDING_MEMORY_PREFIX + it.id) == null }
    @Synchronized override fun memoriesIncludingPending() = mems.toList()
    @Synchronized override fun deleteMemories(ids: Collection<Long>) { mems.removeAll { it.id in ids } }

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
    }
    @Synchronized override fun record(kind: String, key: String) = life[kind]?.get(key)
    @Synchronized override fun records(kind: String) = life[kind]?.entries?.map { it.key to it.value } ?: emptyList()

    @Synchronized fun all(): List<Message> = messages.toList()
    @Synchronized override fun wipe(part: String) {
        when (part) {
            "messages" -> messages.clear()
            "memory" -> { mems.clear(); sums.clear(); tombs.clear() }
            "life" -> life.clear()
            "costs" -> costs.clear()
        }
    }
    @Synchronized override fun deleteKvPrefix(prefix: String) { kv.keys.removeAll { it.startsWith(prefix) } }
    @Synchronized override fun kvKeys(prefix: String) = kv.keys.filter { it.startsWith(prefix) }.sorted()
}
