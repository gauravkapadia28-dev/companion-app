package com.companionapp.core

import kotlinx.serialization.Serializable

enum class Role { USER, COMPANION, SYSTEM }

/**
 * One bubble in the chat. Companion bubbles are written ahead with a [deliverAt] time; the
 * chat shows a bubble only once [deliverAt] has passed, and shows the typing indicator for
 * [typingMs] before it. A user bubble's [seenAt] is when the companion noticed it.
 */
data class Message(
    val id: Long = 0,
    val role: Role,
    val text: String,
    val createdAt: Long,
    val deliverAt: Long = createdAt,
    val typingMs: Long = 0,
    val seenAt: Long? = null,
    val kind: String = KIND_TEXT,
    val exchangeId: Long? = null,
    val mark: String? = null,
    val editedAt: Long? = null,
    val originalText: String? = null,
    val deletedAt: Long? = null,
    /** IANA zone ID of sender when written (e.g. "Asia/Kolkata"); null on legacy pre-v6 rows. */
    val zoneId: String? = null,
    /** Sender's local date "YYYY-MM-DD" when written; anchors relative dates like "tomorrow". */
    val localDate: String? = null,
    /** FK to conversation_episodes.id; null until segmented. */
    val episodeId: Long? = null,
) {
    fun visibleAt(now: Long) = deletedAt == null && deliverAt <= now

    val canEditOrDelete: Boolean
        get() = deletedAt == null && role != Role.SYSTEM &&
            kind in setOf(KIND_TEXT, KIND_OPENING, KIND_HOLDING, KIND_CORRECTION)

    /** True when the bubble may be deleted from chat (includes kept companion pictures without enabling text editing). */
    val canDelete: Boolean
        get() = deletedAt == null && (canEditOrDelete || (role == Role.COMPANION && kind == KIND_PICTURE))

    companion object {
        const val KIND_TEXT = "text"
        const val KIND_REACTION = "reaction"
        const val KIND_HOLDING = "holding"
        const val KIND_CRISIS = "crisis"
        const val KIND_CORRECTION = "correction"
        const val KIND_NOTICE = "notice"
        /** A message it sent first, written ahead and delivered by alarm. */
        const val KIND_OPENING = "opening"
        /** A photo you sent; the text is its caption. */
        const val KIND_IMAGE = "image"
        /** A picture they made: the text is its caption; its takes are stored under the message id. */
        const val KIND_PICTURE = "picture"
        const val MARK_NOT_LIKE = "not_like_them"
        const val MARK_JUST_RIGHT = "just_right"
    }
}

@Serializable
data class CostEntry(
    val id: Long = 0,
    val at: Long,
    val job: String,
    val model: String,
    val provider: String?,
    val promptTokens: Int,
    val completionTokens: Int,
    val cachedTokens: Int,
    val costUsd: Double,
    val latencyMs: Long,
    val ok: Boolean,
    val error: String? = null,
    /** What the call was for, a [ProviderUse] ID; blank in older logs. */
    val purpose: String = "",
    /** The service it went to, a [ProviderService] ID, and the ID of the saved key it used. Never the key. */
    val service: String = "",
    val keyId: String? = null,
)

/** The character as the studio edits it. Phase 1 keeps it as one record; later phases split it up. */
@Serializable
data class CharacterCard(
    val name: String = "",
    val age: String = "",
    val pronouns: String = "",
    val relationship: String = "close friend",
    /** friend, close friend or partner: how it talks to them. Blank until set, and read as close friend. */
    val relationshipKind: String = "",
    /** early, middle or close; picks the relationship register. */
    val stage: String = "middle",
    val userName: String = "",
    val city: String = "",
    val work: String = "",
    /** The bible: where it lives, its family, its friends. Its people get cards of their own in the life screen. */
    val home: String = "",
    val family: String = "",
    val friends: String = "",
    val personality: String = "",
    /** Comma-separated personality tag labels. */
    val tags: String = "",
    val values: String = "",
    val interests: String = "",
    val biography: String = "",
    /** How the two of them met, in the user's words. */
    val meeting: String = "",
    /**
     * How they look (round 2, item 7): a short physical description, built from picks or typed. Pictures are grounded
     * on it. Not in SuggestFields.NAMES, so cards saved before it existed keep their profile hash and empty-field list.
     */
    val appearance: String = "",
    /**
     * The option ids picked from the option catalogues, by field (work, personality, appearance, ...), so a field can be
     * rebuilt or reworded later. The text fields above stay the truth the companion reads.
     */
    val picks: Map<String, List<String>> = emptyMap(),
    /**
     * Round 4, A4: an explicit frequency per chosen interest (interest id -> occasionally / weekly /
     * most_days). Absent means Unspecified; an old profile's generated depth ids still resolve as Often
     * (legacy) until edited. Never generated into the catalogue.
     */
    val interestFrequency: Map<String, String> = emptyMap(),
    /** One entry per interest; see [Interests]. Not shared with Companion 2. */
    val interestEntries: List<Interest> = emptyList(),
    /**
     * Round 4, A4: topics the editor chose not to answer ("Prefer not to say"). A local editing
     * preference only: never a character fact, never in prose, and it suppresses the completion reminder
     * and generated fill suggestions for those topics. "Skip for now" persists nothing.
     */
    val preferNotToSay: List<String> = emptyList(),
    /**
     * Round 4, A3: their week, made of activities (study, jobs, caring, and so on), each with its own
     * structure. Absent (null) means a legacy card whose week is still projected from its old work picks;
     * present with zero activities means a deliberately empty week. Hours never live here: routine blocks
     * are referenced from outside this structure.
     */
    val week: WeekPlan? = null,
    /** Where they live and have lived; see [Homes]. Empty means [city] is all that's known. Not shared with Companion 2. */
    val homes: List<Home> = emptyList(),
    /**
     * Round 4, A5a: provenance for field prose that was accepted from a "Write from choices" preview.
     * Keyed by field name (work, interests, ...). A present entry means the field's text is a presentation
     * of those picks, not an independent note; a missing entry means the prose is authored notes. When the
     * recorded sources or their catalogue meaning change the draft is stale and excluded from active facts.
     */
    val fieldDrafts: Map<String, FieldDraft> = emptyMap(),
    /**
     * Round 4, A8: stand-alone editable details approved in Companion 2 and returned here (add_ fields).
     * Keyed by topic (work, personality, ...). Each has its own ID; never a replacement or a command.
     */
    val additionalDetails: Map<String, List<SupplementalDetail>> = emptyMap(),
    /** The person's own fields and saved details; see [ProfileDetails]. Not shared with Companion 2. */
    val profileFields: List<ProfileField> = emptyList(),
    val profileEntries: List<ProfileEntry> = emptyList(),
    /** What deleted details said, so organising the Bio never brings them back. Left out of shared copies. */
    val profileRemoved: List<RemovedDetail> = emptyList(),
    /** How the bond got here and what else they call the user; see [BondHistory]. Not shared with Companion 2. */
    val bondPeriods: List<BondPeriod> = emptyList(),
    val userNicknames: List<UserNickname> = emptyList(),
    /** Display text for the studio header and sharing; AI-drafted, user-edited. */
    val profileText: String = "",
    /** A hash of the fields the profile was drafted from, so it can tell when it is out of date. Blank until drafted. */
    val profileSource: String = "",
    /** The combined prompt for an outside image generator, built from the companion's images; editable. */
    val imagePrompt: String = "",
    /** Round 4, A4: the resolved looks the saved prompt was built from, so a hair change can flag it out of date. */
    val imagePromptSource: String = "",
    val voice: VoiceProfile = VoiceProfile(),
    /** One sample message per line, optionally starting with a [tag], e.g. "[banter] lol no". */
    val samples: String = "",
    /** Words and phrases it never uses, one per line: a word-for-word filter on what it sends. */
    val neverWords: String = "",
    /** What it must never call the person, one per line. Unlike [neverWords] it may still quote an old message. */
    val neverCallMe: String = "",
    /** Things it doesn't do, one per line: guidance for the prompt, never a filter. */
    val neverDo: String = "",
    /** How fast it notices and answers: quick, steady, slow or patchy. */
    val replyPace: String = "steady",
    /** How often it starts a conversation: rarely, sometimes or often. */
    val textsFirst: String = "sometimes",
    /** Whether it fixes its own typos with a starred correction: on or off. */
    val fixTypos: String = "on",
    /** Where its mood rests: bright, even, low-key or changeable. */
    val usualMood: String = "even",
    val schedule: SimpleSchedule = SimpleSchedule(),
    /** Optional self-description, independent of pronouns. */
    val gender: String = "",
    /** Numeric height in cm (120..230), null when unset. Legacy appearance_height_* picks stay untouched until set (Q6). */
    val heightCm: Int? = null,
    /** Standing user interaction preferences (e.g. "When I'm overwhelmed, listen first"). */
    val interactionPreferences: List<String> = emptyList(),
    /** Optional per-character stance weight overrides (stanceId -> multiplier). */
    val stanceWeights: Map<String, Double> = emptyMap(),
    /** Optional per-character stance repeat penalty override (0.0..1.0); null uses stance.json default. */
    val stanceRepeatPenalty: Double? = null,
)

/**
 * Round 4, A5a: the provenance of one field's accepted generated draft. [sourceIds] are the ordered pick
 * ids it was written from; [revision] is the meaning hash of those picks when accepted (assertions only,
 * never labels), so a label correction with unchanged meaning leaves the draft current while a changed
 * source or changed catalogue wording makes it stale. [edited] records that the person edited the
 * generated text; it stays linked to its sources until they choose "Keep as my words".
 */
@Serializable
data class FieldDraft(
    val sourceIds: List<String> = emptyList(),
    val revision: String = "",
    val edited: Boolean = false,
)

/**
 * Round 4, A8: one approved supplemental detail under a topic ("Additional details"). [version] rises on a
 * local edit so conditional Undo never removes a detail the owner changed after accepting it.
 */
@Serializable
data class SupplementalDetail(
    val id: String,
    val text: String,
    val at: Long = 0,
    val version: Int = 0,
    /** companion2 for a returned detail, blank for a locally added one. */
    val source: String = "",
    /** B05: the person's own words for finding this entry again. A tag changes no setting. */
    val tags: List<String> = emptyList(),
)

@Serializable
data class VoiceProfile(
    val usualWordsMin: Int = 2,
    val usualWordsMax: Int = 16,
    val maxBubbles: Int = 3,
    /** normal, lowercase, or mostly-lowercase */
    val casing: String = "normal",
    val laugh: String = "haha",
    val emoji: String = "",
    /** Rough share of messages that carry an emoji. */
    val emojiRate: Double = 0.1,
    val petPhrases: String = "",
    val endsWithFullStop: Boolean = false,
    val notes: String = "",
)

/**
 * The simple timetable its routine is worked out from until it has a routine of its own. Times are HH:mm,
 * local. Round 4, A5b: a new card carries only sleep hours; work days, start and end stay blank until the
 * person (or an older saved card) configures them, so the defaults no longer imply a weekday job.
 */
@Serializable
data class SimpleSchedule(
    val wake: String = "07:30",
    val sleep: String = "23:45",
    val workDays: String = "",
    val workStart: String = "",
    val workEnd: String = "",
    /** nearby or away: whether its phone is at hand while working. */
    val workPhone: String = "nearby",
)
