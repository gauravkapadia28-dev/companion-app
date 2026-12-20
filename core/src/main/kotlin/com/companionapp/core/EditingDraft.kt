package com.companionapp.core

import kotlinx.serialization.Serializable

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
    val dirty: Boolean get() = card != base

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
        revision++
        return card
    }

    /** After a successful save the persisted version becomes [saved]; the draft is clean on the new revision. */
    fun markPersisted(saved: CharacterCard): Long {
        base = saved
        card = saved
        revision++
        return revision
    }

    fun snapshot(savedAt: Long = 0L): WhoDraft =
        WhoDraft(personKey, visitId, revision, cardJson(card), cardJson(base), savedAt)

    /** Restores a privately persisted draft only when it belongs to this person and base revision. */
    fun restore(snapshot: WhoDraft): Boolean {
        if (snapshot.personKey != personKey || snapshot.base != cardJson(base)) return false
        val restored = decode(snapshot.card) ?: return false
        card = restored
        revision = snapshot.revision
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
)

object WhoDraftStore {
    const val KEY_PREFIX = "draft.who_are."

    fun key(personKey: String): String = KEY_PREFIX + personKey.ifBlank { "local" }

    fun read(store: Store, personKey: String): WhoDraft? = store.get(key(personKey))
        ?.let { runCatching { lenientJson.decodeFromString(WhoDraft.serializer(), it) }.getOrNull() }

    fun write(store: Store, draft: WhoDraft) =
        store.put(key(draft.personKey), lenientJson.encodeToString(WhoDraft.serializer(), draft))

    fun clear(store: Store, personKey: String) = store.put(key(personKey), null)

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
        val ticket = ComposerTicket(revision, body, photo, revision + 1)
        consumedRevision = revision
        text = ""
        pendingPhoto = null
        revision++
        return ticket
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
