package com.companion2.module

import java.util.concurrent.ConcurrentHashMap

data class VariantRecord(
    val variantId: Long,
    val label: String?,
    val outboundPolicy: OutboundBoundary.Policy,
    val cooldownMinutes: Int = SessionManager.DEFAULT_COOLDOWN_MIN,
    val createdAt: Long,
    val lastUsedAt: Long,
)

interface ModuleStore {
    // Variant CRUD
    fun createVariant(label: String?, policy: OutboundBoundary.Policy, at: Long): VariantRecord
    fun variants(): List<VariantRecord>
    fun variant(variantId: Long): VariantRecord?
    fun setVariantPolicy(variantId: Long, policy: OutboundBoundary.Policy): Boolean
    fun setVariantCooldownMinutes(variantId: Long, minutes: Int): Boolean
    fun deleteVariant(variantId: Long): Boolean
    fun markVariantUsed(variantId: Long, at: Long)

    // Sessions
    fun openSession(variantId: Long, s: SessionRecord): Long
    fun closeSession(variantId: Long, id: Long, endedAt: Long)
    fun session(variantId: Long, id: Long): SessionRecord?
    fun sessions(variantId: Long): List<SessionRecord>

    // Turns
    fun addTurn(variantId: Long, t: Turn): Long
    fun turns(variantId: Long, sessionId: Long): List<Turn>

    // Outcomes
    fun addOutcome(variantId: Long, o: SessionOutcome): Long
    fun getOutcomes(variantId: Long): List<SessionOutcome>
    fun markOutcomesSent(variantId: Long, sentAt: Long)

    // KV
    fun get(variantId: Long, key: String): String?
    fun put(variantId: Long, key: String, value: String?)
}

data class SessionRecord(
    val id: Long = 0,
    val variantId: Long,
    val startedAt: Long,
    val endedAt: Long? = null,
    val snapshotJson: String,
)

data class Turn(
    val id: Long = 0,
    val variantId: Long,
    val sessionId: Long,
    val role: String,
    val text: String,
    val at: Long,
)

data class SessionOutcome(
    val id: Long = 0,
    val variantId: Long,
    val closenessStep: Int,
    val stop: Boolean,
    /**
     * P19: latched only when adult interactions were actually emulated during
     * the session — never on a request, mode selection, or textual assertion.
     * Module-internal; crosses the boundary only folded into the coarse
     * `adult_emulation` enum (docs/digest-schema.md v3).
     */
    val adultEmulated: Boolean = false,
    val policy: OutboundBoundary.Policy,
    val sentAt: Long? = null,
    val createdAt: Long
)

class InMemoryModuleStore : ModuleStore {
    /** Gate confirmations live outside every variant namespace (see [GateStorage]). */
    val gateStorage = InMemoryGateStorage()

    private val variants = ConcurrentHashMap<Long, VariantRecord>()
    private val sessions = ConcurrentHashMap<Long, MutableList<SessionRecord>>()
    private val turns = ConcurrentHashMap<Long, MutableList<Turn>>()
    private val outcomes = ConcurrentHashMap<Long, MutableList<SessionOutcome>>()
    private val kv = ConcurrentHashMap<Pair<Long, String>, String>()
    private var nextVariantId = 1L
    private var nextSessionId = 1L
    private var nextTurnId = 1L
    private var nextOutcomeId = 1L
    var onVariantContentKeyDestroyed: ((Long) -> Unit)? = null

    @Synchronized override fun createVariant(label: String?, policy: OutboundBoundary.Policy, at: Long): VariantRecord {
        val id = nextVariantId++
        val record = VariantRecord(id, label, policy, SessionManager.DEFAULT_COOLDOWN_MIN, at, at)
        variants[id] = record
        return record
    }

    @Synchronized override fun variants() = variants.values.toList()
    @Synchronized override fun variant(variantId: Long) = variants[variantId]
    @Synchronized override fun setVariantPolicy(variantId: Long, policy: OutboundBoundary.Policy): Boolean {
        return variants[variantId]?.let {
            variants[variantId] = it.copy(outboundPolicy = policy)
            true
        } ?: false
    }

    @Synchronized override fun setVariantCooldownMinutes(variantId: Long, minutes: Int): Boolean {
        return variants[variantId]?.let {
            variants[variantId] = it.copy(cooldownMinutes = minutes.coerceIn(60, 360))
            true
        } ?: false
    }

    @Synchronized override fun deleteVariant(variantId: Long): Boolean {
        if (!variants.containsKey(variantId)) return false
        variants.remove(variantId)
        sessions.remove(variantId)
        turns.remove(variantId)
        outcomes.remove(variantId)
        kv.keys.removeAll { it.first == variantId }
        onVariantContentKeyDestroyed?.invoke(variantId)
        return true
    }

    @Synchronized override fun markVariantUsed(variantId: Long, at: Long) {
        variants[variantId]?.let {
            variants[variantId] = it.copy(lastUsedAt = at)
        }
    }

    @Synchronized override fun openSession(variantId: Long, s: SessionRecord): Long {
        require(variants.containsKey(variantId)) { "Variant $variantId does not exist" }
        require(s.variantId == variantId) { "Session variantId mismatch" }
        val id = nextSessionId++
        sessions.computeIfAbsent(variantId) { mutableListOf() }.add(s.copy(id = id))
        return id
    }

    @Synchronized override fun closeSession(variantId: Long, id: Long, endedAt: Long) {
        sessions[variantId]?.find { it.id == id }?.let {
            sessions[variantId]!![sessions[variantId]!!.indexOf(it)] = it.copy(endedAt = endedAt)
        }
    }

    @Synchronized override fun session(variantId: Long, id: Long) = sessions[variantId]?.find { it.id == id }
    @Synchronized override fun sessions(variantId: Long) = sessions[variantId]?.toList() ?: emptyList()

    @Synchronized override fun addTurn(variantId: Long, t: Turn): Long {
        require(variants.containsKey(variantId)) { "Variant $variantId does not exist" }
        require(t.variantId == variantId) { "Turn variantId mismatch" }
        val id = nextTurnId++
        turns.computeIfAbsent(variantId) { mutableListOf() }.add(t.copy(id = id))
        return id
    }

    @Synchronized override fun turns(variantId: Long, sessionId: Long) = 
        turns[variantId]?.filter { it.sessionId == sessionId } ?: emptyList()

    @Synchronized override fun addOutcome(variantId: Long, o: SessionOutcome): Long {
        require(variants.containsKey(variantId)) { "Variant $variantId does not exist" }
        require(o.variantId == variantId) { "Outcome variantId mismatch" }
        val id = nextOutcomeId++
        outcomes.computeIfAbsent(variantId) { mutableListOf() }.add(o.copy(id = id))
        return id
    }

    @Synchronized override fun getOutcomes(variantId: Long) = outcomes[variantId]?.toList() ?: emptyList()

    @Synchronized override fun markOutcomesSent(variantId: Long, sentAt: Long) {
        outcomes[variantId]?.forEachIndexed { i, o ->
            if (o.policy == OutboundBoundary.Policy.DIGEST && o.sentAt == null) {
                outcomes[variantId]!![i] = o.copy(sentAt = sentAt)
            }
        }
    }

    @Synchronized override fun get(variantId: Long, key: String) = kv[variantId to key]
    @Synchronized override fun put(variantId: Long, key: String, value: String?) {
        if (value == null) kv.remove(variantId to key) else kv[variantId to key] = value
    }
}