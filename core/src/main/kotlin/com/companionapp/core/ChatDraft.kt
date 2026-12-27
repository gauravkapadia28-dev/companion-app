package com.companionapp.core

import kotlinx.serialization.Serializable

/** The message being written, with everything that goes with it and the place in the chat it was written from. */
data class ChatDraft(
    val text: String = "",
    val photoPath: String? = null,
    val quotedId: Long? = null,
    /** The quoted message's edit time when it was chosen, to tell whether it has changed since. */
    val quotedRevision: Long? = null,
    /** The lowest message on screen and how far it was scrolled; null at the newest message. */
    val anchorId: Long? = null,
    val anchorOffset: Int = 0,
) {
    val isEmpty: Boolean get() = text.isBlank() && photoPath == null && quotedId == null

    /** Where the chat opens: back where a draft was left, else at the first unread, else where reading stopped. */
    fun openAt(firstUnread: Long?): Long? = if (isEmpty && firstUnread != null) firstUnread else anchorId ?: firstUnread

    companion object {
        const val KEY_REST = "chat.unsent_draft_rest"

        /** The text keeps its own older key, so a draft saved before the rest existed still loads. */
        @Serializable
        private data class Rest(
            val person: String? = null, val photoPath: String? = null, val quotedId: Long? = null,
            val quotedRevision: Long? = null, val anchorId: Long? = null, val anchorOffset: Int = 0,
        )

        /** Import the two older pointers only when there is no newer combined draft. */
        fun resume(store: Store, generation: Long, now: Long): ChatDraft = store.transaction {
            val current = read(store)
            if (store.get(KEY_REST) != null ||
                (store.get(ReplyDraft.KEY) == null && store.get(PhotoDraft.KEY) == null)) return@transaction current
            val quote = ReplyDraft.restore(store, generation, now)
            val merged = current.copy(photoPath = PhotoDraft.restore(store, generation),
                quotedId = quote, quotedRevision = quote?.let { store.message(it)?.editedAt })
            write(store, merged)
            merged
        }

        fun read(store: Store): ChatDraft {
            val text = store.get(ComposerState.KEY_DRAFT).orEmpty()
            val rest = store.get(KEY_REST)?.let {
                runCatching { lenientJson.decodeFromString(Rest.serializer(), it) }.getOrNull()
            } ?: return ChatDraft(text)
            if (rest.person != null && rest.person != LinkState.person(store)) return ChatDraft()
            return ChatDraft(text, rest.photoPath, rest.quotedId, rest.quotedRevision, rest.anchorId, rest.anchorOffset)
        }

        fun write(store: Store, draft: ChatDraft) = store.transaction {
            clearLegacy(store)
            val rest = Rest(LinkState.person(store), draft.photoPath, draft.quotedId, draft.quotedRevision, draft.anchorId, draft.anchorOffset)
            val json = lenientJson.encodeToString(Rest.serializer(), rest)
                .takeIf { rest != Rest(rest.person) }
            for ((key, value) in listOf(ComposerState.KEY_DRAFT to draft.text.ifBlank { null }, KEY_REST to json)) {
                if (store.get(key) != value) store.put(key, value)
            }
        }

        private fun clearLegacy(store: Store) {
            if (store.get(ReplyDraft.KEY) != null) store.put(ReplyDraft.KEY, null)
            if (store.get(PhotoDraft.KEY) != null) store.put(PhotoDraft.KEY, null)
        }

        fun clear(store: Store) {
            clearLegacy(store)
            store.put(ComposerState.KEY_DRAFT, null)
            store.put(KEY_REST, null)
        }
    }
}

/** What the message a draft replies to looks like now. */
sealed class DraftQuote {
    data class Here(val message: Message, val edited: Boolean) : DraftQuote()
    data object Gone : DraftQuote()
}

/** The quote on a draft, or null when it has none. A message held for deletion counts as gone until Undo. */
fun CompanionEngine.draftQuote(quotedId: Long?, quotedRevision: Long?): DraftQuote? {
    val m = store.message(quotedId ?: return null)
    return if (m == null || m.deletedAt != null || !m.visibleAt(clock.now()) || m.kind == Message.KIND_REACTION ||
        pendingDelete()?.first == m.id) DraftQuote.Gone
    else DraftQuote.Here(m, edited = m.editedAt != quotedRevision)
}

sealed class DraftSend {
    data class Sent(val dueAt: Long) : DraftSend()
    /** There was nothing to send, or a second tap. */
    data object Nothing : DraftSend()
    data object QuoteGone : DraftSend()
    data object PhotoMissing : DraftSend()
    data class NotSaved(val error: String) : DraftSend()
}

/**
 * Sends what [composer] holds. The message goes in and the saved draft is used up in one transaction, so a failure
 * leaves the whole draft as it was. A quote or photo that has gone is never dropped without asking.
 */
fun CompanionEngine.sendDraft(composer: ComposerState, photoExists: (String) -> Boolean): DraftSend {
    if (draftQuote(composer.quotedId, composer.quotedRevision) == DraftQuote.Gone) return DraftSend.QuoteGone
    if (composer.pendingPhoto?.let(photoExists) == false) return DraftSend.PhotoMissing
    val ticket = composer.consume() ?: return DraftSend.Nothing
    return try {
        // Loops first, then the store: the order every other writer takes them in.
        val due = synchronized(loops) {
            store.transaction {
                val due = if (ticket.photoPath != null) receiveUserImage(ticket.photoPath, ticket.text, ticket.quotedId)
                    else receiveUserMessage(ticket.text, ticket.quotedId)
                check(due > 0L) { "The message wasn't added" }
                ChatDraft.write(store, composer.draft())
                due
            }
        }
        DraftSend.Sent(due)
    } catch (e: Exception) {
        composer.putBack(ticket)
        DraftSend.NotSaved(e.message ?: e.toString())
    }
}

/** Finding messages the chat hasn't loaded. */
object ChatHistory {
    const val PAGE = 400
    /** How many older messages to show above one that was jumped to. */
    private const val CONTEXT = 30

    /** How many of the newest messages to load so that [id] is among them, or null when it isn't in the chat. */
    fun loadedToShow(store: Store, id: Long, loaded: Int): Int? {
        if (store.message(id)?.takeIf { it.deletedAt == null } == null) return null
        if (store.recentMessages(loaded).any { it.id == id }) return loaded
        val all = store.recentMessages(Int.MAX_VALUE)
        val index = all.indexOfFirst { it.id == id }
        return if (index < 0) null else all.size - index + CONTEXT
    }

    /** The line shown above a reply for the message it answers. */
    fun quoteText(store: Store, id: Long): String {
        val m = store.message(id) ?: return "Original unavailable"
        return when {
            m.deletedAt != null -> "Message deleted"
            m.text.isNotBlank() -> m.text
            else -> "Photo"
        }
    }
}
