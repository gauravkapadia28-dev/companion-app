package com.companionapp.privatechat

import com.companion2.module.GateStorage
import com.companion2.module.ModuleStore
import com.companion2.module.OutboundBoundary
import com.companion2.module.SessionManager
import com.companion2.module.SessionOutcome
import com.companion2.module.SessionRecord
import com.companion2.module.Turn
import com.companion2.module.VariantRecord
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File

/**
 * Encrypts/decrypts one file's bytes. Implementations own a key; [destroy] must make
 * existing ciphertext permanently unreadable.
 */
interface VaultCodec {
    fun encrypt(plain: ByteArray): ByteArray
    fun decrypt(enc: ByteArray): ByteArray
    /** Destroys the underlying key. After this, existing ciphertext is unreadable forever. */
    fun destroy()
}

// --- DTOs: the module's data classes are not @Serializable, so we mirror them here. ---

@Serializable
private data class VariantDto(
    val variantId: Long,
    val label: String? = null,
    val policy: String,
    val cooldownMinutes: Int,
    val createdAt: Long,
    val lastUsedAt: Long,
)

@Serializable
private data class VariantsFile(
    val variants: List<VariantDto> = emptyList(),
    val nextVariantId: Long = 1L,
    val nextSessionId: Long = 1L,
    val nextTurnId: Long = 1L,
    val nextOutcomeId: Long = 1L,
)

@Serializable
private data class SessionDto(
    val id: Long,
    val variantId: Long,
    val startedAt: Long,
    val endedAt: Long? = null,
    val snapshotJson: String,
)

@Serializable
private data class TurnDto(
    val id: Long,
    val variantId: Long,
    val sessionId: Long,
    val role: String,
    val text: String,
    val at: Long,
)

@Serializable
private data class OutcomeDto(
    val id: Long,
    val variantId: Long,
    val closenessStep: Int,
    val stop: Boolean,
    val adultEmulated: Boolean = false,
    val policy: String,
    val sentAt: Long? = null,
    val createdAt: Long,
)

@Serializable
private data class VariantData(
    val sessions: List<SessionDto> = emptyList(),
    val turns: List<TurnDto> = emptyList(),
    val outcomes: List<OutcomeDto> = emptyList(),
    val kv: Map<String, String> = emptyMap(),
)

@Serializable
private data class GateData(
    val kv: Map<String, String> = emptyMap(),
)

private fun policyFromName(name: String): OutboundBoundary.Policy =
    runCatching { OutboundBoundary.Policy.valueOf(name) }.getOrDefault(OutboundBoundary.Policy.SEALED)

private fun VariantRecord.toDto() = VariantDto(
    variantId = variantId,
    label = label,
    policy = outboundPolicy.name,
    cooldownMinutes = cooldownMinutes,
    createdAt = createdAt,
    lastUsedAt = lastUsedAt,
)

private fun VariantDto.toRecord() = VariantRecord(
    variantId = variantId,
    label = label,
    outboundPolicy = policyFromName(policy),
    cooldownMinutes = cooldownMinutes,
    createdAt = createdAt,
    lastUsedAt = lastUsedAt,
)

private fun SessionRecord.toDto() = SessionDto(id, variantId, startedAt, endedAt, snapshotJson)
private fun SessionDto.toRecord() = SessionRecord(id, variantId, startedAt, endedAt, snapshotJson)

private fun Turn.toDto() = TurnDto(id, variantId, sessionId, role, text, at)
private fun TurnDto.toRecord() = Turn(id, variantId, sessionId, role, text, at)

private fun SessionOutcome.toDto() =
    OutcomeDto(id, variantId, closenessStep, stop, adultEmulated, policy.name, sentAt, createdAt)

private fun OutcomeDto.toRecord() =
    SessionOutcome(id, variantId, closenessStep, stop, adultEmulated, policyFromName(policy), sentAt, createdAt)

/**
 * File-backed [ModuleStore]: one encrypted file per variant plus an encrypted index.
 * Every load fails closed — a missing or undecryptable file is treated as empty state,
 * never an exception. Deleting a variant shreds its file and destroys its key.
 *
 * Every mutating operation is guarded by [exists] so that operations against a deleted
 * variant are safe no-ops and never recreate the variant's file or metadata.
 */
class PrivateModuleStore(
    private val dir: File,
    private val storeCodec: VaultCodec,
    private val codecFor: (variantId: Long) -> VaultCodec,
) : ModuleStore {

    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    private val variantsFile = File(dir, "variants.json")
    private var meta: VariantsFile = loadMeta()
    private val cache = mutableMapOf<Long, VariantData>()

    init {
        dir.mkdirs()
    }

    private fun variantFile(variantId: Long) = File(dir, "variant-$variantId.json")

    /** Single source of truth for "does this variant still exist in metadata?". */
    private fun exists(variantId: Long): Boolean =
        meta.variants.any { it.variantId == variantId }

    private fun loadMeta(): VariantsFile {
        if (!variantsFile.exists()) return VariantsFile()
        val raw = runCatching { storeCodec.decrypt(variantsFile.readBytes()) }.getOrNull()
            ?: return VariantsFile()
        return runCatching { json.decodeFromString(VariantsFile.serializer(), raw.decodeToString()) }
            .getOrDefault(VariantsFile())
    }

    private fun saveMeta() {
        writeEncrypted(
            variantsFile,
            storeCodec,
            json.encodeToString(VariantsFile.serializer(), meta).encodeToByteArray(),
        )
    }

    private fun dataFor(variantId: Long): VariantData {
        cache[variantId]?.let { return it }
        val file = variantFile(variantId)
        val data = if (file.exists()) {
            val raw = runCatching { codecFor(variantId).decrypt(file.readBytes()) }.getOrNull()
            raw?.let {
                runCatching { json.decodeFromString(VariantData.serializer(), it.decodeToString()) }.getOrNull()
            } ?: VariantData()
        } else {
            VariantData()
        }
        cache[variantId] = data
        return data
    }

    private fun saveVariant(variantId: Long) {
        val data = cache[variantId] ?: return
        writeEncrypted(
            variantFile(variantId),
            codecFor(variantId),
            json.encodeToString(VariantData.serializer(), data).encodeToByteArray(),
        )
    }

    private fun writeEncrypted(file: File, codec: VaultCodec, plain: ByteArray) {
        dir.mkdirs()
        val enc = codec.encrypt(plain)
        val tmp = File(dir, file.name + ".tmp")
        tmp.writeBytes(enc)
        if (!tmp.renameTo(file)) {
            file.writeBytes(enc)
            tmp.delete()
        }
    }

    @Synchronized
    override fun createVariant(label: String?, policy: OutboundBoundary.Policy, at: Long): VariantRecord {
        val id = meta.nextVariantId
        val record = VariantRecord(id, label, policy, SessionManager.DEFAULT_COOLDOWN_MIN, at, at)
        meta = meta.copy(variants = meta.variants + record.toDto(), nextVariantId = id + 1)
        saveMeta()
        cache[id] = VariantData()
        saveVariant(id)
        return record
    }

    @Synchronized
    override fun variants(): List<VariantRecord> = meta.variants.map { it.toRecord() }

    @Synchronized
    override fun variant(variantId: Long): VariantRecord? =
        meta.variants.find { it.variantId == variantId }?.toRecord()

    @Synchronized
    override fun setVariantPolicy(variantId: Long, policy: OutboundBoundary.Policy): Boolean {
        if (!exists(variantId)) return false
        val idx = meta.variants.indexOfFirst { it.variantId == variantId }
        val updated = meta.variants.toMutableList().also { it[idx] = it[idx].copy(policy = policy.name) }
        meta = meta.copy(variants = updated)
        saveMeta()
        return true
    }

    @Synchronized
    override fun setVariantCooldownMinutes(variantId: Long, minutes: Int): Boolean {
        if (!exists(variantId)) return false
        val idx = meta.variants.indexOfFirst { it.variantId == variantId }
        val updated = meta.variants.toMutableList().also {
            it[idx] = it[idx].copy(cooldownMinutes = minutes.coerceIn(60, 360))
        }
        meta = meta.copy(variants = updated)
        saveMeta()
        return true
    }

    @Synchronized
    override fun deleteVariant(variantId: Long): Boolean {
        if (!exists(variantId)) return false
        // Shred: remove the ciphertext file, then destroy the key so leftover bytes are useless.
        variantFile(variantId).delete()
        codecFor(variantId).destroy()
        cache.remove(variantId)
        meta = meta.copy(variants = meta.variants.filterNot { it.variantId == variantId })
        saveMeta()
        return true
    }

    @Synchronized
    override fun markVariantUsed(variantId: Long, at: Long) {
        if (!exists(variantId)) return
        val idx = meta.variants.indexOfFirst { it.variantId == variantId }
        val updated = meta.variants.toMutableList().also { it[idx] = it[idx].copy(lastUsedAt = at) }
        meta = meta.copy(variants = updated)
        saveMeta()
    }

    @Synchronized
    override fun openSession(variantId: Long, s: SessionRecord): Long {
        if (!exists(variantId)) return 0L
        require(s.variantId == variantId) { "Session variantId mismatch" }
        val id = meta.nextSessionId
        meta = meta.copy(nextSessionId = id + 1)
        saveMeta()
        val data = dataFor(variantId)
        cache[variantId] = data.copy(sessions = data.sessions + s.copy(id = id).toDto())
        saveVariant(variantId)
        return id
    }

    @Synchronized
    override fun closeSession(variantId: Long, id: Long, endedAt: Long) {
        if (!exists(variantId)) return
        val data = dataFor(variantId)
        val idx = data.sessions.indexOfFirst { it.id == id }
        if (idx < 0) return
        val sessions = data.sessions.toMutableList().also { it[idx] = it[idx].copy(endedAt = endedAt) }
        cache[variantId] = data.copy(sessions = sessions)
        saveVariant(variantId)
    }

    @Synchronized
    override fun session(variantId: Long, id: Long): SessionRecord? =
        if (!exists(variantId)) null
        else dataFor(variantId).sessions.find { it.id == id }?.toRecord()

    @Synchronized
    override fun sessions(variantId: Long): List<SessionRecord> =
        if (!exists(variantId)) emptyList()
        else dataFor(variantId).sessions.map { it.toRecord() }

    @Synchronized
    override fun addTurn(variantId: Long, t: Turn): Long {
        if (!exists(variantId)) return 0L
        require(t.variantId == variantId) { "Turn variantId mismatch" }
        val id = meta.nextTurnId
        meta = meta.copy(nextTurnId = id + 1)
        saveMeta()
        val data = dataFor(variantId)
        cache[variantId] = data.copy(turns = data.turns + t.copy(id = id).toDto())
        saveVariant(variantId)
        return id
    }

    @Synchronized
    override fun turns(variantId: Long, sessionId: Long): List<Turn> =
        if (!exists(variantId)) emptyList()
        else dataFor(variantId).turns.filter { it.sessionId == sessionId }.map { it.toRecord() }

    @Synchronized
    override fun addOutcome(variantId: Long, o: SessionOutcome): Long {
        if (!exists(variantId)) return 0L
        require(o.variantId == variantId) { "Outcome variantId mismatch" }
        val id = meta.nextOutcomeId
        meta = meta.copy(nextOutcomeId = id + 1)
        saveMeta()
        val data = dataFor(variantId)
        cache[variantId] = data.copy(outcomes = data.outcomes + o.copy(id = id).toDto())
        saveVariant(variantId)
        return id
    }

    @Synchronized
    override fun getOutcomes(variantId: Long): List<SessionOutcome> =
        if (!exists(variantId)) emptyList()
        else dataFor(variantId).outcomes.map { it.toRecord() }

    @Synchronized
    override fun markOutcomesSent(variantId: Long, sentAt: Long) {
        if (!exists(variantId)) return
        val data = dataFor(variantId)
        var changed = false
        val outcomes = data.outcomes.map {
            if (it.policy == OutboundBoundary.Policy.DIGEST.name && it.sentAt == null) {
                changed = true
                it.copy(sentAt = sentAt)
            } else {
                it
            }
        }
        if (!changed) return
        cache[variantId] = data.copy(outcomes = outcomes)
        saveVariant(variantId)
    }

    @Synchronized
    override fun get(variantId: Long, key: String): String? =
        if (!exists(variantId)) null
        else dataFor(variantId).kv[key]

    @Synchronized
    override fun put(variantId: Long, key: String, value: String?) {
        if (!exists(variantId)) return
        val data = dataFor(variantId)
        val kv = data.kv.toMutableMap()
        if (value == null) kv.remove(key) else kv[key] = value
        cache[variantId] = data.copy(kv = kv)
        saveVariant(variantId)
    }
}

/** File-backed [GateStorage]: gate state lives outside every variant namespace. */
class PrivateGateStorage(private val dir: File, private val gateCodec: VaultCodec) : GateStorage {

    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    private val file = File(dir, "gate.json")
    private var data: GateData = load()

    private fun load(): GateData {
        if (!file.exists()) return GateData()
        val raw = runCatching { gateCodec.decrypt(file.readBytes()) }.getOrNull() ?: return GateData()
        return runCatching { json.decodeFromString(GateData.serializer(), raw.decodeToString()) }
            .getOrDefault(GateData())
    }

    private fun save() {
        dir.mkdirs()
        val enc = gateCodec.encrypt(json.encodeToString(GateData.serializer(), data).encodeToByteArray())
        val tmp = File(dir, "gate.json.tmp")
        tmp.writeBytes(enc)
        if (!tmp.renameTo(file)) {
            file.writeBytes(enc)
            tmp.delete()
        }
    }

    @Synchronized
    override fun get(key: String): String? = data.kv[key]

    @Synchronized
    override fun put(key: String, value: String?) {
        val kv = data.kv.toMutableMap()
        if (value == null) kv.remove(key) else kv[key] = value
        data = data.copy(kv = kv)
        save()
    }
}