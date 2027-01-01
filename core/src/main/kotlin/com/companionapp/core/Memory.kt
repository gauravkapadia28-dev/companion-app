package com.companionapp.core

import kotlinx.serialization.Serializable

@Serializable
enum class MemoryType { EPISODIC, SEMANTIC, PROCEDURAL }

@Serializable
enum class Confidence { ASSERTED, CONFIRMED, INFERRED, TENTATIVE }

@Serializable
data class EntityRef(
    val kind: String, // "person" | "home" | "activity" | "interest" | "loop" | "reminder" | "place_text"
    val id: String,
    val ambiguous: Boolean = false,
)

/**
 * One thing it remembers. [strength] is how many days the memory holds before it starts to fade
 * (a stability, in the forgetting-curve sense); it grows each time the fact is mentioned or used.
 * [sourceIds] are the messages it came from; [derivedFrom] are memories it was worked out from,
 * so deleting one of those deletes this too.
 */
data class Memory(
    val id: Long = 0,
    val kind: String = KIND_FACT,
    val about: String = "",
    val text: String,
    val importance: Int = 3,
    val strength: Double = 3.0,
    val mentions: Int = 1,
    val createdAt: Long,
    val updatedAt: Long = createdAt,
    val lastUsedAt: Long = createdAt,
    /** The day the fact concerns, if any (an interview date, a trip), as epoch millis at local midnight. */
    val eventAt: Long? = null,
    val sourceIds: List<Long> = emptyList(),
    /** chat, you (typed in the memory screen), or curator. */
    val source: String = SOURCE_CHAT,
    val pinned: Boolean = false,
    val neverForget: Boolean = false,
    /** Would hurt to forget (an allergy, a bereavement); exempt from forgetting while that setting is on. */
    val protected: Boolean = false,
    val derivedFrom: List<Long> = emptyList(),
    val embedding: FloatArray? = null,
    val embedModel: String? = null,
    val memoryType: MemoryType = MemoryType.SEMANTIC,
    val confidence: Confidence = if (source == SOURCE_YOU) Confidence.CONFIRMED else Confidence.ASSERTED,
    val validFrom: Long? = null,
    val validUntil: Long? = null,
    val supersededBy: Long? = null,
    val tags: List<String> = emptyList(),
    val entityRefs: List<EntityRef> = emptyList(),
    val episodeId: Long? = null,
    val version: Int = 1,
) {
    companion object {
        const val KIND_FACT = "fact"
        const val KIND_PREFERENCE = "preference"
        const val KIND_PERSON = "person"
        const val KIND_EVENT = "event"
        const val KIND_PLAN = "plan"
        const val KIND_PROMISE = "promise"
        const val KIND_SHARED = "shared"
        val KINDS = listOf(KIND_FACT, KIND_PREFERENCE, KIND_PERSON, KIND_EVENT, KIND_PLAN, KIND_PROMISE, KIND_SHARED)

        const val SOURCE_CHAT = "chat"
        const val SOURCE_YOU = "you"
        const val SOURCE_CURATOR = "curator"
    }

    override fun equals(other: Any?) = other is Memory && other.id == id && other.text == text &&
        other.updatedAt == updatedAt && other.strength == strength && other.pinned == pinned &&
        other.version == version && other.supersededBy == supersededBy && other.validUntil == validUntil &&
        other.tags == tags && other.entityRefs == entityRefs
    override fun hashCode() = id.hashCode()
}

/** A rolled-up account of a day, week or month of conversation. */
data class Summary(
    val id: Long = 0,
    /** day, week or month */
    val period: String,
    val start: Long,
    val end: Long,
    val text: String,
    val createdAt: Long,
    /** Set when something it mentions was deleted; it is left out of recall until rewritten. */
    val needsRewrite: Boolean = false,
    val embedding: FloatArray? = null,
    val embedModel: String? = null,
    /** '' for time periods (day/week/month); 'topic:<slug>' or 'entity:<id>' for rollups. */
    val scopeKey: String = "",
    val sourceMsgIds: List<Long> = emptyList(),
    val sourceMemIds: List<Long> = emptyList(),
    val contentHash: String = "",
) {
    override fun equals(other: Any?) = other is Summary && other.id == id && other.text == text &&
        other.needsRewrite == needsRewrite && other.scopeKey == scopeKey && other.contentHash == contentHash
    override fun hashCode() = id.hashCode()
}

/** What remains of a deleted memory: enough to recognise it and never learn it again. */
data class Tombstone(
    val id: Long = 0,
    val text: String,
    val about: String,
    val deletedAt: Long,
    val embedding: FloatArray? = null,
    val embedModel: String? = null,
)

/** A memory forget that can still be undone: what went, the tombstones it left, and the summaries it flagged. */
data class Forgotten(
    val memories: List<Memory>,
    val tombstoneIds: List<Long>,
    val summariesFlagged: List<Long>,
)

/** How sure it is of a memory at the moment of a reply. */
enum class Recollection { SURE, HEDGE, ASK_AGAIN }

@Serializable
data class MemoryConfig(
    /** Minutes of quiet after which the conversation is captured. */
    val captureQuietMinutes: Int = 30,
    /** Local time of the nightly pass, HH:mm. */
    val nightlyAt: String = "03:30",
    val recallMax: Int = 10,
    val recallMinScore: Double = 0.12,
    val pinnedAlways: Int = 3,
    val keywordWeight: Double = 0.45,
    val meaningWeight: Double = 0.55,
    val importanceWeight: Double = 0.12,
    val recencyWeight: Double = 0.06,
    /** Days a new memory holds at importance 0; each point of importance adds [strengthPerImportance] of that. */
    val baseStrengthDays: Double = 2.0,
    val strengthPerImportance: Double = 0.6,
    val mentionGrowth: Double = 2.0,
    val useGrowth: Double = 1.4,
    val correctionGrowth: Double = 4.0,
    val maxStrengthDays: Double = 3650.0,
    /** Retrievability at or above this is used plainly; at or above [hedgeAt] it hedges; below, it asks again. */
    val sureAt: Double = 0.6,
    val hedgeAt: Double = 0.3,
    /** Importance lifts the floor of retrievability: floor = importance x this. */
    val floorPerImportance: Double = 0.075,
    /** Daily chance a recalled memory slips: base x ((11 - importance) / 10)^2, plus the floor. */
    val slipBase: Double = 0.06,
    val slipFloor: Double = 0.004,
    /** Token overlap at which a new memory counts as one it already has. */
    val duplicateOverlap: Double = 0.75,
    /** Overlap or meaning similarity at which a new memory matches something deleted. */
    val tombstoneOverlap: Double = 0.6,
    val tombstoneSimilarity: Double = 0.86,
    val captureWindowMessages: Int = 120,
    val curateContextMemories: Int = 40,
    /** Regexes (case-insensitive) that mark a memory as one that would hurt to forget. */
    val protectedPatterns: List<String> = emptyList(),
    val tagWeight: Double = 0.18,
    val entityWeight: Double = 0.22,
    val bm25Weight: Double = 0.28,
    val temporalWeight: Double = 0.15,
    val pinBoost: Double = 0.35,
    val minRelevance: Double = 0.14,
    val recencyHalfLifeDays: Double = 30.0,
    val embeddingFloors: Map<String, Double> = emptyMap(),
    val defaultEmbeddingFloor: Double = 0.30,
    val rollupMinMemories: Int = 6,
    val rollupMinEpisodes: Int = 4,
    val rollupMinSpanDays: Int = 14,
    val episodeCaptureTags: Boolean = true,
)
