package com.companionapp.core

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject

/** Private input, never published on a CharacterCard until Save in the dialog. */
@Serializable
data class DetailEdit(
    val topic: String,
    val id: String? = null,
    val text: String = "",
    val tags: String = "",
    val tagFocus: Boolean = false,
    val filing: DetailFiling? = null,
    val textStart: Int = 0,
    val textEnd: Int = 0,
    val tagStart: Int = 0,
    val tagEnd: Int = 0,
) {
    val valid: Boolean get() = text.isNotBlank() && text.length <= 240 && tags.length <= 120
}

/** A typed name is a search, not consent to create a field or reuse one with the same name. */
@Serializable
data class DetailFiling(
    val note: String = "",
    val query: String = "",
    val fieldId: String = "",
    val create: Boolean = false,
    val topic: String = "",
    val source: BioPassage? = null,
    val links: List<ProfileLink> = emptyList(),
) {
    fun resolved(card: CharacterCard): Boolean = when {
        create -> query.isNotBlank() && fieldId.isEmpty()
        fieldId.isEmpty() -> query.isBlank()
        else -> card.profileFields.count { it.id == fieldId } == 1
    }
}

/**
 * Round 4, A-D1 (D8, A2): one draft owner per person and editing visit. Every mutation — including Undo
 * and an edit that changes a value away and back again — advances [revision] monotonically. A tap applies
 * synchronously to the latest [card]; persistence is scheduled from the resulting revision, never from a
 * stale snapshot. [base] stays the last persisted version for the visit, and [discard] restores it exactly
 * without resetting the revision.
 */
class EditingDraft(
    val personKey: String,
    persisted: CharacterCard,
    initial: CharacterCard = persisted,
    val visitId: String = java.util.UUID.randomUUID().toString(),
) {
    var base: CharacterCard = persisted
        private set
    var card: CharacterCard = initial
        private set
    var revision: Long = 0L
        private set
    /** Top-level fields where the saved card and this draft made different changes since the draft base. */
    var restoreConflicts: Set<String> = emptySet()
        private set
    /** The topic open in the editor, by name; blank on the list. Moving around is not an edit. */
    var topicId: String = ""
    var detail: DetailEdit? = null
        private set
    val dirty: Boolean get() = card != base || detail != null

    fun editDetail(value: DetailEdit?) {
        detail = value
        revision++
    }

    /** Applies one synchronous mutation to the latest card and returns the new revision. */
    fun apply(change: (CharacterCard) -> CharacterCard): Long {
        card = change(card)
        revision++
        return revision
    }

    fun set(next: CharacterCard): Long = apply { next }

    /** Undo of a local edit: the target state is applied synchronously and still advances the revision. */
    fun undo(previous: CharacterCard): Long = apply { previous }

    /** Discard: back to the last persisted version; the monotonic revision is never reset. */
    fun discard(): CharacterCard {
        card = base
        detail = null
        restoreConflicts = emptySet()
        revision++
        return card
    }

    /** After a successful save the persisted version becomes [saved]; the draft is clean on the new revision. */
    fun markPersisted(saved: CharacterCard): Long {
        base = saved
        card = saved
        detail = null
        restoreConflicts = emptySet()
        revision++
        return revision
    }

    fun snapshot(savedAt: Long = 0L): WhoDraft =
        WhoDraft(personKey, visitId, revision, cardJson(card), cardJson(base), savedAt,
            conflicts = restoreConflicts, topicId = topicId, detail = detail)

    /**
     * Restores a private draft for this person. Independent saved changes are carried into the new
     * base; a field changed differently in both places is reported and refused rather than overwritten.
     * A conflict stays reported on every later restore until [keepSaved] or [keepMine] settles it.
     */
    fun restore(snapshot: WhoDraft): Boolean {
        restoreConflicts = emptySet()
        if (snapshot.personKey != personKey || snapshot.status != "open") return false
        // Even when nothing is recovered, this visit's next write has to follow the copy on the phone.
        revision = maxOf(snapshot.revision, revision)
        topicId = snapshot.topicId
        val oldBase = decode(snapshot.base) ?: return false
        val restored = decode(snapshot.card) ?: return false
        detail = snapshot.detail
        if (oldBase == base) {
            card = restored
            restoreConflicts = snapshot.conflicts
            return restoreConflicts.isEmpty()
        }
        if (restored == oldBase) return false

        val beforeJson = lenientJson.parseToJsonElement(cardJson(oldBase)).jsonObject
        val draftJson = lenientJson.parseToJsonElement(cardJson(restored)).jsonObject
        val currentJson = lenientJson.parseToJsonElement(cardJson(base)).jsonObject
        val fields = beforeJson.keys + draftJson.keys + currentJson.keys
        val draftChanged = fields.filter { beforeJson[it] != draftJson[it] }.toSet()
        val currentChanged = fields.filter { beforeJson[it] != currentJson[it] }.toSet()
        val conflicts = currentChanged.filter { it in draftChanged && currentJson[it] != draftJson[it] }.toSet()

        val merged = currentJson.toMutableMap()
        for (field in draftChanged) {
            val value = draftJson[field]
            if (value == null) merged.remove(field) else merged[field] = value
        }
        val mergedCard = decode(JsonObject(merged).toString()) ?: return false
        card = mergedCard
        restoreConflicts = conflicts + snapshot.conflicts.filter { merged[it] != currentJson[it] }
        revision++
        return restoreConflicts.isEmpty()
    }

    /** Settles the named conflict fields in favour of the private draft; Save then replaces the saved value. */
    fun keepMine(fields: Set<String>): Boolean {
        if (!restoreConflicts.containsAll(fields)) return false
        restoreConflicts = restoreConflicts - fields
        revision++
        return true
    }

    /** Keeps the newer saved value for the named conflict fields while retaining the other private edits. */
    fun keepSaved(fields: Set<String>): Boolean {
        if (!restoreConflicts.containsAll(fields)) return false
        val currentJson = lenientJson.parseToJsonElement(cardJson(base)).jsonObject
        val draftJson = lenientJson.parseToJsonElement(cardJson(card)).jsonObject.toMutableMap()
        for (field in fields) {
            val value = currentJson[field]
            if (value == null) draftJson.remove(field) else draftJson[field] = value
        }
        val resolved = decode(JsonObject(draftJson).toString()) ?: return false
        card = resolved
        restoreConflicts = restoreConflicts - fields
        revision++
        return true
    }

    companion object {
        fun cardJson(c: CharacterCard): String = lenientJson.encodeToString(CharacterCard.serializer(), c)
        fun decode(json: String): CharacterCard? =
            runCatching { lenientJson.decodeFromString(CharacterCard.serializer(), json) }.getOrNull()
    }
}

/** Private draft recovery record for one person's editing visit; never put in a saved-state bundle. */
@Serializable
data class WhoDraft(
    val personKey: String,
    val visitId: String,
    val revision: Long,
    val card: String,
    val base: String,
    val savedAt: Long = 0L,
    /** open or closed; a closed tombstone rejects late writes from this visit. */
    val status: String = "open",
    /** Fields where a newer saved value differs from this draft and nobody has chosen between them yet. */
    val conflicts: Set<String> = emptySet(),
    /** The topic to reopen, by name; blank for the list. */
    val topicId: String = "",
    val detail: DetailEdit? = null,
)

object WhoDraftStore {
    const val KEY_PREFIX = "draft.who_are."

    fun key(personKey: String): String = KEY_PREFIX + personKey.ifBlank { "local" }

    private fun decode(raw: String?): WhoDraft? = raw?.let {
        runCatching { lenientJson.decodeFromString(WhoDraft.serializer(), it) }.getOrNull()
    }

    private fun encode(draft: WhoDraft): String = lenientJson.encodeToString(WhoDraft.serializer(), draft)

    private fun closed(draft: WhoDraft): WhoDraft = draft.copy(
        status = "closed", revision = draft.revision + 1, card = "", base = "", detail = null,
    )

    fun read(store: Store, personKey: String): WhoDraft? = decode(store.get(key(personKey)))
        ?.takeIf { it.status == "open" }

    /** Writes only the current open visit and never lets an older snapshot replace a newer one. */
    fun write(store: Store, draft: WhoDraft): Boolean = store.transaction {
        val current = decode(store.get(key(draft.personKey)))
        val allowed = draft.status == "open" && when {
            current == null -> true
            current.status != "open" -> false
            current.visitId != draft.visitId -> false
            current.revision > draft.revision -> false
            else -> true
        }
        if (allowed) store.put(key(draft.personKey), encode(draft))
        allowed
    }

    /** Explicitly starts a new visit; a late writer for the closed visit cannot call this successfully. */
    fun start(store: Store, draft: WhoDraft): Boolean = store.transaction {
        val current = decode(store.get(key(draft.personKey)))
        val allowed = when {
            current == null -> true
            current.status != "open" -> current.visitId != draft.visitId
            current.visitId != draft.visitId -> false
            current.revision > draft.revision -> false
            else -> true
        }
        if (allowed) store.put(key(draft.personKey), encode(draft.copy(status = "open")))
        allowed
    }

    /** Closes exactly the supplied visit/revision, or records a tombstone if no snapshot reached disk. */
    fun close(store: Store, draft: WhoDraft): Boolean = store.transaction {
        val key = key(draft.personKey)
        val current = decode(store.get(key))
        when {
            current == null -> {
                store.put(key, encode(closed(draft)))
                true
            }
            current.visitId != draft.visitId -> false
            current.status != "open" -> true
            current.revision != draft.revision -> false
            else -> {
                store.put(key, encode(closed(current)))
                true
            }
        }
    }

    /** Retires only the review's originating visit. Missing or replaced visits are not silently cleared. */
    fun closeByVisit(store: Store, visitId: String, revision: Long): Boolean = store.transaction {
        val matches = store.kvKeys(KEY_PREFIX).mapNotNull { key ->
            decode(store.get(key))?.let { key to it }
        }.filter { it.second.visitId == visitId }
        if (matches.isEmpty()) return@transaction false
        if (matches.any { it.second.status == "open" && it.second.revision != revision }) return@transaction false
        if (matches.any { it.second.status != "open" && it.second.status != "closed" }) return@transaction false
        matches.forEach { (key, current) ->
            if (current.status == "open") store.put(key, encode(closed(current)))
        }
        true
    }

    /** Closes the private copy behind an applied [review]; throws, undoing the Apply, if it has changed since. */
    fun retireApplied(store: Store, review: ShapingDraft) {
        if (review.editId.isBlank()) return
        check(closeByVisit(store, review.editId, review.editRevision)) { "The private draft changed; review it again." }
    }

    /**
     * Closes the private copy behind a dropped [review]. Words typed after the review was made aren't part of
     * it, so a newer copy stays open for the editor and false comes back.
     */
    fun retireDropped(store: Store, review: ShapingDraft): Boolean = store.transaction {
        if (review.editId.isBlank()) return@transaction true
        val open = store.kvKeys(KEY_PREFIX).mapNotNull { decode(store.get(it)) }
            .filter { it.visitId == review.editId && it.status == "open" }
        val newer = open.any { it.revision > review.editRevision }
        if (!newer) open.forEach { store.put(key(it.personKey), encode(closed(it))) }
        !newer
    }

    fun clearAll(store: Store) = store.deleteKvPrefix(KEY_PREFIX)
}

/**
 * Compact navigation state for one picker visit (Round 4, A2/D8): query, section expansion, the chosen
 * sheet, and the scroll anchor/offset only. It never carries the whole card; the draft itself lives in
 * [EditingDraft]/[WhoDraftStore]. Restored by field and stable item/part IDs.
 */
@Serializable
data class PickerNavigation(
    val field: String = "",
    val query: String = "",
    val searchPage: Int = 0,
    val showAllParts: Boolean = false,
    val openParts: List<String> = emptyList(),
    val chosenOpen: Boolean = false,
    val expandedSections: List<String> = emptyList(),
    val scrollAnchorId: String = "",
    val scrollOffset: Int = 0,
) {
    fun encode(): String = lenientJson.encodeToString(serializer(), this)

    companion object {
        const val KEY_PREFIX = "draft.picker_nav."

        fun key(field: String) = KEY_PREFIX + field
        fun decode(raw: String?): PickerNavigation? =
            raw?.let { runCatching { lenientJson.decodeFromString(serializer(), it) }.getOrNull() }
        fun read(store: Store, field: String): PickerNavigation =
            decode(store.get(key(field))) ?: PickerNavigation(field = field)
        fun write(store: Store, nav: PickerNavigation) = store.put(key(nav.field), nav.encode())
        fun clear(store: Store, field: String) = store.put(key(field), null)
        fun clearAll(store: Store) = store.deleteKvPrefix(KEY_PREFIX)
    }
}

/** A preview request bound to the person, draft revision and request id captured at the tap. */
data class PreviewRequest(val id: Long, val person: String, val revision: Long)

/** What a late preview completion means for the draft owner: fresh, stale-but-readable, ignored or timed out. */
sealed interface PreviewCompletion {
    val text: String? get() = null
    data class Fresh(override val text: String) : PreviewCompletion
    data class Stale(override val text: String) : PreviewCompletion
    data class Ignored(val reason: String) : PreviewCompletion
    data class TimedOut(val message: String) : PreviewCompletion
}

/**
 * Round 4, A-D1 (D13): binds a generated preview to the person, the draft revision and a request id.
 * Obsolete completions (an older request, or another person) are ignored; any draft mutation — including
 * edit-away-and-back — advances the revision so a late result stays readable but stale, never a fresh
 * overwrite. A timeout keeps the owner's manual edits and says why.
 */
class PreviewGate(person: String = "", initialRevision: Long = 0L) {
    var person: String = person
        private set
    var revision: Long = initialRevision
        private set
    private var nextRequest = 0L
    private var latestRequest = 0L

    fun bind(person: String, revision: Long) {
        this.person = person
        this.revision = revision
    }

    /** Called on every draft mutation (typing, pick, undo, edit-away-and-back). */
    fun mutate(): Long {
        revision++
        return revision
    }

    /** Captures the binding at the tap, before awaiting the model. Only one request is current at a time. */
    fun begin(): PreviewRequest {
        val id = ++nextRequest
        latestRequest = id
        return PreviewRequest(id, person, revision)
    }

    fun complete(request: PreviewRequest, text: String): PreviewCompletion {
        if (request.person != person) return PreviewCompletion.Ignored("it belongs to another person")
        if (request.id != latestRequest) return PreviewCompletion.Ignored("a newer draft request replaced it")
        return if (request.revision == revision) PreviewCompletion.Fresh(text)
        else PreviewCompletion.Stale(text)
    }

    fun timeout(request: PreviewRequest,
                message: String = "The draft took too long. Your own words are still here."): PreviewCompletion =
        if (request.id != latestRequest) PreviewCompletion.Ignored("a newer draft request replaced it")
        else PreviewCompletion.TimedOut(message)
}

/** One claimed Send: the composer revision it consumed and the exact text at that moment. */
data class ComposerTicket(
    val revision: Long,
    val text: String,
    val photoPath: String? = null,
    val revisionAfterConsume: Long = revision + 1,
    val quotedId: Long? = null,
    val quotedRevision: Long? = null,
)

/**
 * Round 4, A-D1 (D9): one composer owner. Typing and attaching a photo advance a monotonic revision;
 * [consume] atomically claims the current revision once, clears the composer immediately and returns null
 * for blank text without a photo or for a repeated tap. A message typed while a send completes belongs to
 * the next revision and is preserved; two genuine identical messages are never deduplicated.
 */
class ComposerState(initialText: String = "", initialPhoto: String? = null) {
    var text: String = initialText
        private set
    var pendingPhoto: String? = initialPhoto
        private set
    var revision: Long = if (initialText.isBlank() && initialPhoto == null) 0L else 1L
        private set
    private var consumedRevision: Long = -1L
    var quotedId: Long? = null
        private set
    var quotedRevision: Long? = null
        private set
    private var anchorId: Long? = null
    private var anchorOffset = 0

    constructor(saved: ChatDraft) : this(saved.text, saved.photoPath) {
        quotedId = saved.quotedId
        quotedRevision = saved.quotedRevision
        readingAt(saved.anchorId, saved.anchorOffset)
    }

    fun draft() = ChatDraft(text, pendingPhoto, quotedId, quotedRevision, anchorId, anchorOffset)

    /** Sets or clears the message this one replies to. */
    fun quote(m: Message?) {
        quotedId = m?.id
        quotedRevision = m?.editedAt
    }

    /** Remembers the reading position; it stays when a message is sent. */
    fun readingAt(messageId: Long?, offset: Int) {
        anchorId = messageId
        anchorOffset = if (messageId == null) 0 else offset
    }

    fun type(next: String): Long {
        if (next != text) {
            text = next
            revision++
        }
        return revision
    }

    fun attachPhoto(path: String?): Long {
        if (path != pendingPhoto) {
            pendingPhoto = path
            revision++
        }
        return revision
    }

    /** Atomically consumes the current revision once. Blank text without a photo never submits. */
    fun consume(): ComposerTicket? {
        if (revision == consumedRevision) return null
        val body = text.trim()
        val photo = pendingPhoto
        if (body.isEmpty() && photo == null) return null
        val ticket = ComposerTicket(revision, body, photo, revision + 1, quotedId, quotedRevision)
        consumedRevision = revision
        text = ""
        pendingPhoto = null
        quote(null)
        revision++
        return ticket
    }

    /** Puts back a message that couldn't be sent, ahead of anything written since. */
    fun putBack(ticket: ComposerTicket) {
        text = listOf(ticket.text, text).filter { it.isNotBlank() }.joinToString("\n")
        pendingPhoto = pendingPhoto ?: ticket.photoPath
        if (quotedId == null) {
            quotedId = ticket.quotedId
            quotedRevision = ticket.quotedRevision
        }
        revision++
    }

    /** A late completion may clear the persisted unsent draft only if nothing newer was typed meanwhile. */
    fun completionMayClearDraft(ticket: ComposerTicket): Boolean =
        text.isBlank() && pendingPhoto == null && revision == ticket.revisionAfterConsume

    /** Restores text kept locally through navigation or process death; restored text starts a new revision. */
    fun restoreDraft(saved: String) {
        if (saved.isNotBlank() && saved != text) {
            text = saved
            revision++
        }
    }

    companion object {
        const val KEY_DRAFT = "chat.unsent_draft"
    }
}
