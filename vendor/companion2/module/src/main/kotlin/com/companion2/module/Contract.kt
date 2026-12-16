package com.companion2.module

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * The shapes the companion app hands over. They are the module's whole view of the companion:
 * a snapshot at the moment a session starts, never a live handle into the app's stores.
 * The app side builds these from its own types (see docs/contract.md); nothing here writes
 * back into the companion except what the outbound boundary lets through.
 */

@Serializable
data class PersonaSnapshot(
    val name: String = "",
    val userName: String = "",
    val relationship: String = "close friend",
    /** early, middle or close; the register the companion already uses with you. */
    val stage: String = "middle",
    val personality: String = "",
    val values: String = "",
    val interests: String = "",
    val voiceNotes: String = "",
)

@Serializable
data class RelationshipState(
    /** The companion app's own continuity fields, read-only here. */
    val warmth: Int = 50,
    val trust: Int = 50,
    val stage: String = "middle",
    val notes: String = "",
)

@Serializable
data class MemoryLine(
    val text: String,
    val kind: String = "fact",
    val importance: Int = 3,
    val createdAt: Long = 0,
)

@Serializable
data class TranscriptLine(
    /** "user" or "companion". */
    val role: String,
    val text: String,
    val at: Long,
)

/** Everything a session starts from, taken in one read. */
@Serializable
data class SessionSnapshot(
    val persona: PersonaSnapshot = PersonaSnapshot(),
    val relationship: RelationshipState = RelationshipState(),
    val memories: List<MemoryLine> = emptyList(),
    /** The visible tail of the recent conversation, oldest first, already capped by the app. */
    val recentTranscript: List<TranscriptLine> = emptyList(),
    val takenAt: Long,
)

/**
 * The digest the module may hand the main app: one coarse tone band plus one
 * coarse emulation-status fact, nothing else (docs/digest-schema.md, v3).
 * Owner intent 2025-12-15 (P19/B4): the main app may know that adult
 * interactions were EMULATED — never the explicit words or details. All
 * fields are aggregates over the unsent DIGEST-policy backlog, never
 * per-session records. On the wire it is accepted only as one of the six
 * canonical strings held by [LeakFilter]; there is no free text, timestamp,
 * count, or identifier field.
 */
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

val contractJson = Json {
    ignoreUnknownKeys = true
    isLenient = true
    encodeDefaults = true
    explicitNulls = false
}
