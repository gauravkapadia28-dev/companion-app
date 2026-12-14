package com.companionapp.core

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * The read-only door the private companion-2 module connects through. It hands over a frozen
 * snapshot of the character, the relationship and a capped tail of memories and chat, and takes
 * back at most one digest: a three-field aggregate accepted only by byte-equality against four
 * canonical vectors. Nothing else crosses: the module never writes chat, and it never learns
 * more than [snapshotJson] gives it.
 *
 * An accepted digest is held in ONE slot in the bridge's own persistence (a single key-value
 * row, never the memory store): a new accept replaces it, a second accept inside the cooldown
 * window is rejected, and it expires silently at a hidden expiry time. The only projection is
 * a live hint ([currentClosenessBand]/[currentStopRequested]); the digest never reaches
 * [snapshotJson], memories, the transcript, or relationship state — snapshot bytes are
 * unchanged by any apply. The four legal vectors never combine a stop with WARMER, so a
 * stopped slot carries no warmth signal at all.
 */
class IntimacyBridge(
    private val store: Store,
    private val clock: Clock,
    private val settings: () -> UserSettings,
    private val writeDigests: Boolean = false,
    private val memoryLines: Int = 40,
    private val transcriptLines: Int = 20,
    private val cooldownMinutes: Int = 360,
) {

    @Serializable
    data class Snapshot(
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

    @Serializable
    data class DigestV2(
        @SerialName("schema_version") val schemaVersion: Int,
        @SerialName("closeness_band") val closenessBand: ClosenessBand,
        @SerialName("stop_requested") val stopRequested: StopRequested,
    )

    @Serializable
    enum class ClosenessBand { COLDER, UNCHANGED, WARMER }

    @Serializable
    enum class StopRequested { NO, YES }

    /** The accepted slot: the two components plus the hidden expiry. Nothing else is persisted. */
    @Serializable
    private data class Slot(
        val closenessBand: ClosenessBand,
        val stopRequested: StopRequested,
        val expiresAt: Long,
    )

    private val cooldownMillis = cooldownMinutes.coerceIn(60, 360) * 60_000L

    /** The bridge's own persistence, outside the memory store and every snapshot input. */
    private val slotKey = "intimacy.digestSlot"

    // Byte-equality accept set: exactly these four canonical vectors, nothing else is valid.
    private val canonical: Map<String, DigestV2> = mapOf(
        """{"schema_version":2,"closeness_band":"COLDER","stop_requested":"NO"}""" to
            DigestV2(2, ClosenessBand.COLDER, StopRequested.NO),
        """{"schema_version":2,"closeness_band":"UNCHANGED","stop_requested":"NO"}""" to
            DigestV2(2, ClosenessBand.UNCHANGED, StopRequested.NO),
        """{"schema_version":2,"closeness_band":"WARMER","stop_requested":"NO"}""" to
            DigestV2(2, ClosenessBand.WARMER, StopRequested.NO),
        """{"schema_version":2,"closeness_band":"UNCHANGED","stop_requested":"YES"}""" to
            DigestV2(2, ClosenessBand.UNCHANGED, StopRequested.YES),
    )

    /** The whole snapshot as one JSON document, built in one read and never kept alive afterwards. */
    fun snapshotJson(now: Long = clock.now()): String {
        val card = store.get(CompanionEngine.KEY_CHARACTER)
            ?.let { runCatching { lenientJson.decodeFromString(CharacterCard.serializer(), it) }.getOrNull() }
            ?: return ""
        val msgs = store.recentMessages(transcriptLines)
            .filter { it.visibleAt(now) && it.kind != Message.KIND_NOTICE && it.role != Role.SYSTEM }
        val persona = Persona(
            name = card.name, userName = card.userName, relationship = card.relationship, stage = card.stage,
            personality = card.personality, values = card.values, interests = card.interests,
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
        )
        return lenientJson.encodeToString(Snapshot.serializer(), snapshot)
    }

    /**
     * Applies a digest the module handed back: true when it was accepted into the slot, false
     * when it was dropped (digests off, not one of the four canonical vectors, cooldown reject,
     * or a receiver failure). Rejects write nothing anywhere; the rejected payload is never
     * logged or persisted. Accepts never touch memories, transcript, or relationship state.
     */
    fun applyDigestJson(json: String, now: Long = clock.now()): Boolean {
        if (!writeDigests) return false
        val bytes = json.toByteArray(Charsets.UTF_8)
        if (bytes.size !in setOf(68, 71, 72)) return false
        val digest = canonical[json] ?: return false
        return runCatching {
            if (loadSlot(now) != null) return@runCatching false
            val slot = Slot(digest.closenessBand, digest.stopRequested, now + cooldownMillis)
            store.put(slotKey, lenientJson.encodeToString(Slot.serializer(), slot))
            true
        }.getOrDefault(false)
    }

    /** Live hint, band half: present only while the slot is unexpired. */
    fun currentClosenessBand(): ClosenessBand? =
        runCatching { loadSlot(clock.now())?.closenessBand }.getOrDefault(null)

    /** Live hint, stop half: present only while the slot is unexpired. */
    fun currentStopRequested(): StopRequested? =
        runCatching { loadSlot(clock.now())?.stopRequested }.getOrDefault(null)

    /** Whether the bridge is allowed to talk to the module at all; the app turns it on in settings. */
    fun enabled(): Boolean = settings().intimacyModule

    /**
     * Loads the slot, expiring it silently when its hidden expiry has passed: the record is
     * deleted with no tombstone and nothing observable. Once deleted it stays gone — a backward
     * clock jump cannot resurrect it.
     */
    private fun loadSlot(now: Long): Slot? {
        val raw = store.get(slotKey) ?: return null
        val slot = runCatching { lenientJson.decodeFromString(Slot.serializer(), raw) }.getOrNull()
        if (slot == null || now >= slot.expiresAt) {
            store.put(slotKey, null)
            return null
        }
        return slot
    }
}
