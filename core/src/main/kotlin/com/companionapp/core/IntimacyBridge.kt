package com.companionapp.core

import kotlinx.serialization.Serializable

/**
 * The read-only door the private companion-2 module connects through, matching the contract in that
 * repo's docs/contract.md. It hands over a frozen snapshot of the character, the relationship and a
 * capped tail of memories and chat, and takes back at most a metadata digest whose summary passes a
 * leak check of its own. Nothing else crosses: the module never writes chat, and it never learns
 * more than [snapshot] gives it.
 */
class IntimacyBridge(
    private val store: Store,
    private val clock: Clock,
    private val settings: () -> UserSettings,
    /** Off by default: even a clean digest is kept only when this is on. */
    private val writeDigests: Boolean = false,
    private val memoryLines: Int = 40,
    private val transcriptLines: Int = 20,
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
    data class Digest(
        val startedAt: Long,
        val endedAt: Long,
        val turns: Int,
        val summary: String = "",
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
     * Applies a digest the module handed back: at most one plain memory, and only when digests are
     * switched on and the summary passes the leak check. Returns the memory id, or null.
     */
    fun applyDigestJson(json: String, now: Long = clock.now()): Long? {
        if (!writeDigests) return null
        val d = runCatching { lenientJson.decodeFromString(Digest.serializer(), json) }.getOrNull() ?: return null
        val summary = d.summary.trim()
        if (summary.isBlank() || LeakCheck.trips(summary)) return null
        return store.addMemory(
            Memory(text = summary, kind = Memory.KIND_SHARED, importance = 2, createdAt = now, source = "curator")
        )
    }

    /** Whether the bridge is allowed to talk to the module at all; the app turns it on in settings. */
    fun enabled(): Boolean = settings().intimacyModule

    /** A second, compiled-code check on top of the module's own filter, per the contract. */
    object LeakCheck {
        val TERMS = listOf(
            "anal", "blowjob", "clit", "cock", "cum", "cunnilingus", "dick", "erotic", "fellatio",
            "fetish", "fuck", "genitals", "handjob", "hardcore", "horny", "jerk off", "labia",
            "masturbat", "nipple", "nude", "naked", "orgasm", "penis", "porn", "pussy", "semen",
            "sex", "sexual", "slut", "threesome", "vagina", "vulva",
        )
        private val regexes = TERMS.map { Regex("(?i)" + Regex.escape(it)) }
        fun trips(text: String) = regexes.any { it.containsMatchIn(text) }
    }
}
