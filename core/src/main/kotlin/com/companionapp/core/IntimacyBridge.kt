package com.companionapp.core

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/*
 * What the app shares with Companion 2, the separate app the user also builds. It is a frozen,
 * read-only snapshot of the character, the relationship and a capped tail of memories and chat.
 * Sharing is one way: nothing comes back into this app, and Companion 2 gets nothing beyond
 * [snapshotJson]. The snapshot is only built when the user taps Send or Update on the sharing
 * screen; nothing here schedules or triggers a send.
 *
 * Companion 2 parses the snapshot strictly and rejects unknown fields, so a field added here
 * must be added on its side first. [Snapshot.schemaVersion] lets either side refuse a shape it
 * doesn't know, and [Snapshot.companionId] is a stable id for the one character this app keeps,
 * so renaming the character doesn't make an Update look like a different companion.
 */
class IntimacyBridge(
    private val store: Store,
    private val clock: Clock,
    private val settings: () -> UserSettings,
    private val memoryLines: Int = 40,
    private val transcriptLines: Int = 20,
    /**
     * Round 4, A5a: normal Sync uses the same resolved facts as every other consumer when the caller
     * supplies the active catalogue; with no catalogue (older callers/tests) the authored prose is sent.
     */
    private val options: () -> Map<String, OptionFile> = { emptyMap() },
    private val weekContent: () -> WeekContent = { WeekContent.EMPTY },
) {

    @Serializable
    data class Snapshot(
        @SerialName("schema_version") val schemaVersion: Int = SCHEMA_VERSION,
        @SerialName("companion_id") val companionId: String,
        val persona: Persona = Persona(),
        val relationship: Relationship = Relationship(),
        val memories: List<MemoryLine> = emptyList(),
        val recentTranscript: List<TranscriptLine> = emptyList(),
        val takenAt: Long,
    )

    @Serializable
    data class Persona(
        val name: String = "",
        val userName: String = "",
        val relationship: String = "close friend",
        val stage: String = "middle",
        val personality: String = "",
        val values: String = "",
        val interests: String = "",
        val voiceNotes: String = "",
    )

    @Serializable
    data class Relationship(
        val warmth: Int = 50,
        val trust: Int = 50,
        val stage: String = "middle",
        val notes: String = "",
    )

    @Serializable
    data class MemoryLine(val text: String, val kind: String, val importance: Int, val createdAt: Long)

    @Serializable
    data class TranscriptLine(val role: String, val text: String, val at: Long)

    /** The whole snapshot as one JSON document (empty while sharing is off or there is no character), built in one read and never kept alive afterwards. */
    fun snapshotJson(now: Long = clock.now()): String {
        if (!enabled()) return ""
        val card = store.get(CompanionEngine.KEY_CHARACTER)
            ?.let { runCatching { lenientJson.decodeFromString(CharacterCard.serializer(), it) }.getOrNull() }
            ?: return ""
        val msgs = store.recentMessages(transcriptLines)
            .filter { it.visibleAt(now) && it.kind != Message.KIND_NOTICE && it.role != Role.SYSTEM }
        val opts = options()
        val content = weekContent()
        val kept = runCatching { ConflictLedger.read(store) }.getOrDefault(emptySet())
        fun resolved(field: String, raw: String): String = Facts.publicText(card, field, opts, content, kept)
        val relationshipLabel = card.relationship.trim().ifBlank {
            card.relationshipKind.trim().ifBlank { "close friend" }
        }
        val persona = Persona(
            name = card.name, userName = card.userName, relationship = relationshipLabel, stage = card.stage,
            personality = resolved("personality", card.personality), values = resolved("values", card.values),
            interests = resolved("interests", card.interests),
            voiceNotes = listOf(card.voice.notes, card.voice.petPhrases).filter { it.isNotBlank() }.joinToString("; "),
        )
        val relationship = Relationship(stage = card.stage)
        val snapshot = Snapshot(
            persona = persona,
            relationship = relationship,
            memories = store.memories()
                .sortedWith(compareByDescending<Memory> { it.importance }.thenByDescending { it.updatedAt })
                .take(memoryLines)
                .map { MemoryLine(it.text, it.kind, it.importance, it.createdAt) },
            recentTranscript = msgs.map {
                TranscriptLine(if (it.role == Role.USER) "user" else "companion", it.text, it.deliverAt)
            },
            takenAt = now,
            companionId = COMPANION_ID,
        )
        return lenientJson.encodeToString(Snapshot.serializer(), snapshot)
    }

    /** Whether sharing is allowed at all; the user turns it on in settings, and it is off by default. */
    fun enabled(): Boolean = settings().intimacyModule

    companion object {
        const val SCHEMA_VERSION = 1

        /** The app keeps exactly one character, so its id is fixed. Matches [A-Za-z0-9._:-]{1,128}. */
        const val COMPANION_ID = "companionapp.character"

        /** The store row the retired warmer/colder signal used; only the leftover clean-up reads it. */
        const val RETIRED_DIGEST_SLOT_KEY = "intimacy.digestSlot"
    }
}
