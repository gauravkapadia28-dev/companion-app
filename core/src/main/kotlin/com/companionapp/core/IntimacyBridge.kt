package com.companionapp.core

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/*
 * The read-only door the private companion-2 module connects through. It hands over a frozen
 * snapshot of the character, the relationship and a capped tail of memories and chat, and takes
 * back at most one digest: two coarse facts accepted only by byte-equality against six
 * canonical vectors (schema v3). Nothing else crosses: the module never writes chat, and it
 * never learns more than [snapshotJson] gives it.
 *
 * An accepted digest is held in ONE slot in the bridge's own persistence (a single key-value
 * row, never the memory store): a new accept replaces it, a second accept inside the cooldown
 * window is rejected, and it expires silently at a hidden expiry time. The only projection is
 * a live hint ([currentClosenessBand] and [currentAdultEmulation]); the digest never reaches
 * [snapshotJson], memories, the transcript, or relationship state - snapshot bytes are
 * unchanged by any apply.
 *
 * Owner verdict 2025-12-15 (R15, final): stop signalling never crosses. The bridge knows
 * nothing about stops - the retired four-field vectors (with "stop_requested") are
 * non-canonical and rejected like any other payload.
 *
 * Schema v3 cutover (B4): the retired band-only v2 vectors (schema_version 2) are likewise
 * non-canonical and rejected like any other payload - no dual acceptance of v2 and v3.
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
    data class DigestV3(
        @SerialName("schema_version") val schemaVersion: Int,
        @SerialName("closeness_band") val closenessBand: ClosenessBand,
        @SerialName("adult_emulation") val adultEmulation: AdultEmulation,
    )

    @Serializable
    enum class ClosenessBand { COLDER, UNCHANGED, WARMER }

    @Serializable
    enum class AdultEmulation { NONE, EMULATED }

    /** The accepted slot: the two coarse facts plus the hidden expiry. Nothing else is persisted. */
    @Serializable
    private data class Slot(
        val closenessBand: ClosenessBand,
        val adultEmulation: AdultEmulation,
        val expiresAt: Long,
    )

    private val cooldownMillis = cooldownMinutes.coerceIn(60, 360) * 60_000L

    /** The bridge's own persistence, outside the memory store and every snapshot input. */
    private val slotKey = "intimacy.digestSlot"

    // Byte-equality accept set: exactly these six canonical vectors, nothing else is valid.
    private val canonical: Map<String, DigestV3> = mapOf(
        """{"schema_version":3,"closeness_band":"COLDER","adult_emulation":"NONE"}""" to
            DigestV3(3, ClosenessBand.COLDER, AdultEmulation.NONE),
        """{"schema_version":3,"closeness_band":"COLDER","adult_emulation":"EMULATED"}""" to
            DigestV3(3, ClosenessBand.COLDER, AdultEmulation.EMULATED),
        """{"schema_version":3,"closeness_band":"UNCHANGED","adult_emulation":"NONE"}""" to
            DigestV3(3, ClosenessBand.UNCHANGED, AdultEmulation.NONE),
        """{"schema_version":3,"closeness_band":"UNCHANGED","adult_emulation":"EMULATED"}""" to
            DigestV3(3, ClosenessBand.UNCHANGED, AdultEmulation.EMULATED),
        """{"schema_version":3,"closeness_band":"WARMER","adult_emulation":"NONE"}""" to
            DigestV3(3, ClosenessBand.WARMER, AdultEmulation.NONE),
        """{"schema_version":3,"closeness_band":"WARMER","adult_emulation":"EMULATED"}""" to
            DigestV3(3, ClosenessBand.WARMER, AdultEmulation.EMULATED),
    )

    // Derived from the accept set itself, so the vector shapes can never drift apart.
    private val legalSizes = canonical.keys.map { it.toByteArray(Charsets.UTF_8).size }.toSet()

    /** The whole snapshot as one JSON document (empty while the module setting is off), built in one read and never kept alive afterwards. */
    fun snapshotJson(now: Long = clock.now()): String {
        if (!enabled()) return ""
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
     * when it was dropped (digests off, not one of the six canonical vectors, cooldown reject,
     * or a receiver failure). Rejects write nothing anywhere; the rejected payload is never
     * logged or persisted. Accepts never touch memories, transcript, or relationship state.
     */
    fun applyDigestJson(json: String, now: Long = clock.now()): Boolean {
        if (!writeDigests) return false
        val bytes = json.toByteArray(Charsets.UTF_8)
        if (bytes.size !in legalSizes) return false
        val digest = canonical[json] ?: return false
        return runCatching {
            if (loadSlot(now) != null) return@runCatching false
            val slot = Slot(digest.closenessBand, digest.adultEmulation, now + cooldownMillis)
            store.put(slotKey, lenientJson.encodeToString(Slot.serializer(), slot))
            true
        }.getOrDefault(false)
    }

    /** Live hint, band half: present only while the slot is unexpired. */
    fun currentClosenessBand(): ClosenessBand? =
        runCatching { loadSlot(clock.now())?.closenessBand }.getOrDefault(null)

    /** Live hint, emulation half: present only while the slot is unexpired. */
    fun currentAdultEmulation(): AdultEmulation? =
        runCatching { loadSlot(clock.now())?.adultEmulation }.getOrDefault(null)

    /** Whether the bridge is allowed to talk to the module at all; the app turns it on in settings. */
    fun enabled(): Boolean = settings().intimacyModule

    /**
     * Loads the slot, expiring it silently when its hidden expiry has passed: the record is
     * deleted with no tombstone and nothing observable. Once deleted it stays gone — a backward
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
