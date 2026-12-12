package com.companionapp.core

/** Persistence the engine needs. The app implements it over SQLite; tests use [InMemoryStore]. */
interface Store {
    fun addMessage(m: Message): Long
    fun updateMessage(m: Message)
    /** The last [limit] messages by delivery time, oldest first, including ones not yet delivered. */
    fun recentMessages(limit: Int): List<Message>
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

    @Synchronized override fun recentMessages(limit: Int): List<Message> =
        messages.sortedWith(compareBy({ it.deliverAt }, { it.id })).takeLast(limit)

    @Synchronized override fun messagesAfter(id: Long): List<Message> =
        messages.filter { it.id > id }.sortedWith(compareBy({ it.deliverAt }, { it.id }))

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

    @Synchronized fun all(): List<Message> = messages.toList()
}
