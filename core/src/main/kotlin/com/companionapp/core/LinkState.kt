package com.companionapp.core

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.jsonObject
import java.io.File
import java.security.MessageDigest
import java.util.UUID
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock

/** One active grant. Installation-local: a restore or another phone's copy never authorizes a transfer. */
@Serializable
data class LinkGrant(
    val id: String,
    val person: String,
    val installation: Long,
    val active: Boolean = true,
    val createdAt: Long = 0,
)

/** The one current forward attempt, kept as a small marker; the bytes live in temporary staging. */
@Serializable
data class LinkAttempt(
    val transfer: String,
    val person: String,
    val grant: String,
    val seq: Long,
    val at: Long,
    val expiresAt: Long,
    val fingerprint: String,
    /** sent, unknown or resolved. */
    val state: String = "sent",
    val hasBytes: Boolean = true,
    /** Hash of the card, field versions, memories, records and visible chat the bytes were built from. */
    val sourceRevision: String = "",
    /**
     * Round 4, A2: the tentative edit tokens of this attempt, persisted together with its sequence,
     * fingerprint and transfer binding before launch. Promoted to the acknowledged record only by a
     * matching accepted result; a legacy marker without one keeps the acknowledged record as it is.
     */
    val candidate: LinkEditState? = null,
)

@Serializable
data class LinkBase(val person: String, val grant: String, val seq: Long)

@Serializable
data class LinkFieldToken(
    val person: String,
    val grant: String,
    val token: String,
    val fingerprint: String,
    val version: Long,
    val eligible: Boolean = true,
)

@Serializable
data class LinkEditState(val next: Long = 1, val fields: Map<String, LinkFieldToken> = emptyMap())

@Serializable
data class LinkResultState(
    val status: String? = null,
    val at: Long = 0,
    val omitted: Int? = null,
    val seq: Long? = null,
    val transfer: String? = null,
    val lastFullSuccessAt: Long = 0,
    val partialOmitted: Int? = null,
    val partialSeq: Long? = null,
    val partialTransfer: String? = null,
)

/** A durable return receipt: routing identifiers and the exact approved-body fingerprint only. */
@Serializable
data class LinkReceipt(
    val person: String,
    val grant: String,
    val direction: String = "return",
    val transfer: String,
    val fingerprint: String,
    val base: Long = 0,
    val appliedAt: Long = 0,
)

/**
 * Round 4, A7: the persistent link identity and state. The person UUID and last allocated sequence live
 * in the store (and so travel with a whole backup); the grant is installation-local and a restore or
 * another installation's copy never reactivates it. Receipts live under their own prefix, outside the
 * chat, memory and life wipes. All mutations of the link state are serialized by [lock].
 */
object LinkState {
    const val KEY_PERSON = "companionlink.person"
    const val KEY_SEQ_PREFIX = "companionlink.seq."
    const val KEY_GRANT = "companionlink.grant"
    const val KEY_ATTEMPT = "companionlink.attempt"
    const val KEY_BASE = "companionlink.base"
    const val KEY_RESULT = "companionlink.result"
    const val KEY_EDIT = "companionlink.edit"
    const val KEY_FIELDVER_PREFIX = "companionlink.fieldver."
    const val KEY_RECEIPT_PREFIX = "companionlink.receipt."

    /** Serializes sync, revocation and return commits within this process. */
    val lock = ReentrantLock()

    fun <T> withLock(block: () -> T): T = lock.withLock(block)

    fun sha256Hex(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }

    fun sha256Hex(text: String): String = sha256Hex(text.toByteArray(Charsets.UTF_8))

    private inline fun <reified T> read(store: Store, key: String, serializer: kotlinx.serialization.KSerializer<T>): T? =
        store.get(key)?.let { runCatching { lenientJson.decodeFromString(serializer, it) }.getOrNull() }

    private inline fun <reified T> write(store: Store, key: String, serializer: kotlinx.serialization.KSerializer<T>, value: T?) {
        store.put(key, value?.let { lenientJson.encodeToString(serializer, it) })
    }

    fun person(store: Store): String? = store.get(KEY_PERSON)?.takeIf { LinkV2.wireId(it) }

    /** The person's stable id; created once when the link first needs an identity. Renaming keeps it. */
    fun ensurePerson(store: Store): String = person(store) ?: UUID.randomUUID().toString().also { store.put(KEY_PERSON, it) }

    /** A brand new person identity: a different card or a reset clears the old one and starts fresh. */
    fun newPerson(store: Store): String = UUID.randomUUID().toString().also { store.put(KEY_PERSON, it) }

    fun lastSequence(store: Store, person: String): Long = store.get(KEY_SEQ_PREFIX + person)?.toLongOrNull() ?: 0L

    /** Allocates the next monotonic sequence for [person] and persists it before anything is launched. */
    fun allocateSequence(store: Store, person: String): Long {
        val next = lastSequence(store, person) + 1
        check(next > 0) { "The link sequence is exhausted." }
        store.put(KEY_SEQ_PREFIX + person, next.toString())
        return next
    }

    fun grant(store: Store): LinkGrant? = read(store, KEY_GRANT, LinkGrant.serializer())

    /** True when an active grant belongs to this installation generation and this person. */
    fun allowed(store: Store, generation: Long): Boolean {
        val g = grant(store) ?: return false
        return g.active && generation > 0 && g.installation == generation && g.person == person(store)
    }

    fun activeGrant(store: Store, generation: Long): LinkGrant? = grant(store)?.takeIf {
        it.active && generation > 0 && it.installation == generation && it.person == person(store)
    }

    fun createGrant(store: Store, generation: Long, now: Long): LinkGrant {
        val p = ensurePerson(store)
        val g = LinkGrant(UUID.randomUUID().toString(), p, generation, active = true, createdAt = now)
        write(store, KEY_GRANT, LinkGrant.serializer(), g)
        return g
    }

    fun revokeGrant(store: Store): LinkGrant? {
        val old = grant(store)
        old?.let { write(store, KEY_GRANT, LinkGrant.serializer(), it.copy(active = false)) }
        return old
    }

    fun attempt(store: Store): LinkAttempt? = read(store, KEY_ATTEMPT, LinkAttempt.serializer())
    fun saveAttempt(store: Store, attempt: LinkAttempt?) = write(store, KEY_ATTEMPT, LinkAttempt.serializer(), attempt)
    fun clearAttempt(store: Store) = store.put(KEY_ATTEMPT, null)

    fun base(store: Store): LinkBase? = read(store, KEY_BASE, LinkBase.serializer())

    fun acknowledgedBase(store: Store, person: String, grant: String): Long? =
        base(store)?.takeIf { it.person == person && it.grant == grant }?.seq

    fun saveBase(store: Store, person: String, grant: String, seq: Long) =
        write(store, KEY_BASE, LinkBase.serializer(), LinkBase(person, grant, seq))

    fun clearBase(store: Store) = store.put(KEY_BASE, null)

    fun result(store: Store): LinkResultState =
        read(store, KEY_RESULT, LinkResultState.serializer()) ?: LinkResultState()

    fun saveResult(store: Store, state: LinkResultState) =
        write(store, KEY_RESULT, LinkResultState.serializer(), state)

    fun editState(store: Store): LinkEditState =
        read(store, KEY_EDIT, LinkEditState.serializer()) ?: LinkEditState()

    fun saveEditState(store: Store, state: LinkEditState) =
        write(store, KEY_EDIT, LinkEditState.serializer(), state)

    /**
     * Round 4, A2: promotes one attempt's tentative tokens to the acknowledged record when its accepted
     * result matches. Issued token numbers only ever move forward and the live field-version counters are
     * never rewritten here, so IDs are never reused and intervening versions are never rolled back.
     */
    fun promoteEditState(store: Store, candidate: LinkEditState) {
        val ack = editState(store)
        saveEditState(store, LinkEditState(maxOf(ack.next, candidate.next), candidate.fields))
    }

    fun fieldVersion(store: Store, field: String): Long =
        store.get(KEY_FIELDVER_PREFIX + field)?.toLongOrNull() ?: 0L

    fun bumpFieldVersion(store: Store, field: String): Long {
        val next = fieldVersion(store, field) + 1
        store.put(KEY_FIELDVER_PREFIX + field, next.toString())
        return next
    }

    // ---- receipts: routing identifiers and the approved-body fingerprint only ----

    private fun receiptKey(grant: String, transfer: String) = "$KEY_RECEIPT_PREFIX$grant.$transfer"

    fun receipt(store: Store, grant: String, transfer: String): LinkReceipt? =
        read(store, receiptKey(grant, transfer), LinkReceipt.serializer())

    fun saveReceipt(store: Store, receipt: LinkReceipt) =
        write(store, receiptKey(receipt.grant, receipt.transfer), LinkReceipt.serializer(), receipt)

    fun clearReceipts(store: Store, grant: String) = store.deleteKvPrefix("$KEY_RECEIPT_PREFIX$grant.")

    /**
     * A local card save bumps the version of every saved card field whose value changed, plus any tracked
     * field whose dependencies changed. Changing an unrelated memory never touches these; changing the tags
     * that own a setting does. Versions, rather than values alone, also detect an edit away and back.
     */
    fun onCardSaved(store: Store, before: CharacterCard?, after: CharacterCard, tags: List<Tag> = emptyList()) {
        if (before == null) return
        val changed = mutableSetOf<String>()
        for (field in LinkCapabilities.TRACKED_FIELDS) {
            if (LinkCapabilities.changeSignature(before, field, tags) != LinkCapabilities.changeSignature(after, field, tags)) {
                changed += field
            }
        }
        val beforeJson = lenientJson.encodeToJsonElement(CharacterCard.serializer(), before).jsonObject
        val afterJson = lenientJson.encodeToJsonElement(CharacterCard.serializer(), after).jsonObject
        for (field in beforeJson.keys + afterJson.keys) {
            if (beforeJson[field] != afterJson[field]) changed += field
        }
        for (field in changed) bumpFieldVersion(store, field)
    }

    /** A new grant (Allow on) or revocation (Allow off): old attempts and receipts never carry over. */
    fun invalidateGrant(store: Store, old: LinkGrant?) {
        clearAttempt(store)
        clearBase(store)
        old?.let { clearReceipts(store, it.id) }
    }

    /** Reset clears identity altogether: a fresh person gets a fresh UUID, sequence, grant and receipts. */
    fun resetIdentity(store: Store) {
        withLock { clearIdentity(store) }
    }

    /**
     * A different card imported as a new person: the old identity, grants, attempts, sequences, field
     * versions and receipts go, and a fresh UUID is issued now. Round 4, A-D1 (D10): the old person's tag
     * rollback ledger, kept-conflict ledger, saved editing draft, picker navigation and unsent composer
     * text are cleared too, so nothing from the previous person can be restored or sent to the new one.
     * Renames of the same card never call this.
     */
    fun replaceForNewPerson(store: Store): String = withLock {
        clearIdentity(store)
        store.put(TagEffects.KEY_LEDGER, null)
        ConflictLedger.clear(store)
        WhoDraftStore.clearAll(store)
        PickerNavigation.clearAll(store)
        store.put(ComposerState.KEY_DRAFT, null)
        store.put(PhotoDraft.KEY, null)
        UUID.randomUUID().toString().also { store.put(KEY_PERSON, it) }
    }

    private fun clearIdentity(store: Store) {
        store.put(ReplyDraft.KEY, null)
        listOf(KEY_PERSON, KEY_GRANT, KEY_ATTEMPT, KEY_BASE, KEY_RESULT, KEY_EDIT).forEach { store.put(it, null) }
        listOf(KEY_SEQ_PREFIX, KEY_FIELDVER_PREFIX, KEY_RECEIPT_PREFIX).forEach { prefix ->
            store.kvKeys(prefix).forEach { store.put(it, null) }
        }
    }
}

/**
 * Temporary staging for the exact forward bytes of one attempt, outside the database and never backed up.
 * Removing it on result, cancellation, expiry or revocation stops new reads; bytes already delivered cannot
 * be recalled. The directory is app-owned and holds only wire IDs as file names.
 */
class LinkStaging(val dir: File) {
    init { runCatching { dir.mkdirs() } }

    fun file(transfer: String): File? = transfer.takeIf { LinkV2.wireId(it) }?.let { File(dir, "$it.json") }

    fun write(transfer: String, bytes: ByteArray): Boolean {
        val f = file(transfer) ?: return false
        return runCatching {
            dir.mkdirs()
            val tmp = File(dir, "$transfer.json.tmp")
            tmp.writeBytes(bytes)
            if (f.exists()) f.delete()
            if (!tmp.renameTo(f)) {
                f.writeBytes(bytes)
                tmp.delete()
            }
            true
        }.getOrDefault(false)
    }

    fun read(transfer: String): ByteArray? = file(transfer)?.takeIf { it.isFile }?.let { runCatching { it.readBytes() }.getOrNull() }

    fun exists(transfer: String): Boolean = file(transfer)?.isFile == true

    fun remove(transfer: String) {
        file(transfer)?.let { runCatching { it.delete() } }
        runCatching { File(dir, "$transfer.json.tmp").delete() }
    }

    /** Removes expired or orphaned staging files. Returns transfers removed. */
    fun cleanup(keepTransfer: String?): List<String> {
        val keep = keepTransfer?.let { "$it.json" }
        val removed = mutableListOf<String>()
        dir.listFiles()?.forEach { f ->
            if (!f.isFile) return@forEach
            if (f.name == keep) return@forEach
            if (f.name.endsWith(".json") || f.name.endsWith(".tmp")) {
                if (f.delete()) removed += f.name.removeSuffix(".tmp").removeSuffix(".json")
            }
        }
        return removed
    }

    fun clear() {
        dir.listFiles()?.forEach { runCatching { it.deleteRecursively() } }
    }
}
