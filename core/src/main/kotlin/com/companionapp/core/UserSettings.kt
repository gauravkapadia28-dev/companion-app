package com.companionapp.core

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject

/** What the phone's settings screen changes. Null means "use the behaviour layer's default". */
@Serializable
data class UserSettings(
    val replyModel: String? = null,
    val readModel: String? = null,
    val jobModels: Map<String, String> = emptyMap(),
    val dailyCapUsd: Double? = null,
    /** Show "Seen" under your messages when it has noticed them. */
    val readReceipts: Boolean = true,
    /** One slip in this many messages; 0 turns slips off. */
    val slipOneIn: Double? = null,
    val wordsPerMinute: Double? = null,
    /** Pace replies like a person. Off makes it answer at once (useful for testing). */
    val pacing: Boolean = true,
    /** How often it re-asks about things: 0.5 less, 1 normal, 2 more. Minor details are always re-asked more. */
    val reaskScale: Double = 1.0,
    /** Let it occasionally forget something bigger, as people do. */
    val forgetBigThings: Boolean = true,
    /** Never forget things that would hurt to forget, such as an allergy or a bereavement. */
    val protectSensitiveMemories: Boolean = true,
    /** Let it be put out when you give it a real reason (never for being away). */
    val friction: Boolean = true,
    /** How long a mild hurt lasts, in hours; null uses the behaviour layer's number. */
    val frictionMildHours: Double? = null,
    /** The longest any hurt lasts, in hours; null uses the behaviour layer's number. */
    val frictionMaxHours: Double? = null,
    /** How long the afterglow lasts after making up, in hours; null uses the behaviour layer's number. */
    val frictionAfterglowHours: Double? = null,
    /** Let it text first now and then, with a reason. */
    val outreach: Boolean = true,
    /** Nothing it sends first arrives between these times (24-hour, your time). */
    val quietStart: String = "23:00",
    val quietEnd: String = "08:00",
    /** At most this many first messages a day; null uses the behaviour layer's number (3). */
    val openingsPerDay: Int? = null,
    /** Let it look things up on the web about its own interests (needs a DeepSeek key). */
    val web: Boolean = true,
    /** Web searches and page reads a day; null uses the behaviour layer's number (12). */
    val webRequestsPerDay: Int? = null,
    /** Words and names it must never put in a search, one per line. */
    val neverSearch: String = "",
    /** Let its searches name its city (for local events). Off by default. */
    val allowCityInSearch: Boolean = false,
    /** Let it change over time: closeness, shared history, the weekly review and the monthly check. */
    val evolution: Boolean = true,
    /** Most any closeness dimension may rise in one day; null uses the behaviour layer's number. */
    val maxDailyCloseness: Double? = null,
    /** Apply the review's small drifts at once (each can be undone); off makes them wait for your yes too. */
    val autoApplySmall: Boolean = true,
    /** Let the review propose a breakup of its own relationship. Off by default. */
    val allowBreakup: Boolean = false,
    /** Roughly how many big changes of its own life a year (default 1). 0 means none. */
    val bigChangesPerYear: Double? = null,
    /** Let the review propose a permanent move to another city. Off by default. */
    val allowMove: Boolean = false,
    /** Share the companion with Companion 2 when you tap Send or Update. Off by default; while off, nothing is sent. */
    val intimacyModule: Boolean = false,
    /** Models to take turns on, by job ("compose", "life_night"…). Empty uses the one model set for that job. */
    val cycleModels: Map<String, List<String>> = emptyMap(),
    /** Take turns each "day" or on each "call". */
    val cycleEach: String = "day",
    /** Repository that behaviour releases come from, as owner/name. */
    val syncRepo: String = "gauravkapadia28-dev/companion-app",
    /** Where behaviour releases come from: "github" (a private repo and a read-only token) or "server" (signed releases from your update server). */
    val updateSource: String = "github",
    /** The update server's address (https://…/behaviour); empty uses the one built into the app, if any. */
    val updateServer: String = "",
    val feelings: FeelingsOverrides? = null,
    val editsTeachStyle: EditStyle = EditStyle.NORMAL,
    /** "Make pictures of their day" (round 2). Null means the behaviour's images block, which ships off. */
    val imagesEnabled: Boolean? = null,
    /** The per-image limit in dollars; null means the behaviour's maxUsdPerImage. It can only make it lower. */
    val imagesMaxUsdPerImage: Double? = null,
    /**
     * Selective reply context (round 3, Phase C): keep identity, voice and relationship stable and shortlist
     * specific profile facts per reply (with a decision model for ambiguous choices). Off keeps the full card
     * in every compose; the setting is reversible.
     */
    val selectiveContext: Boolean = true,
    /** Scan replies for guilt-trip and pressure lines using the editable behaviour/user patterns. */
    val pressureScanEnabled: Boolean = true,
    /** Extra pressure patterns the user added (regexes; matched case-insensitively against a sentence). */
    val pressureUserPatterns: List<String> = emptyList(),
    /** Behaviour-layer pressure patterns the user turned off. The compiled floor can never be disabled. */
    val pressureDisabledPatterns: List<String> = emptyList(),
    /** Fetch and show link previews automatically in Chat. Off by default (tap to load instead). */
    val linkPreviews: Boolean = false,
    /** Separate toggle for spontaneous daily pictures; null falls back to imagesEnabled. */
    val spontaneousImagesEnabled: Boolean? = null,
    // --- Locked cross-phase fields (#28) ---
    /** Strict Scout memory blocklist (Q4). False allows ordinary hobby nouns while still blocking names/identifiers/Exclusions. */
    val strictScoutBlocklist: Boolean = false,
    /** Display unit for CharacterCard.heightCm: "cm" or "ft_in" (matching Measurements.UNIT_FT_IN). */
    val heightUnit: String = "cm",
    /** Dynamic reply context token preset: "compact", "balanced", or "deep". */
    val contextPreset: String = "balanced",

    // --- Phase 3 emulation customisation knobs ---
    /** Enabled outreach kinds; null uses behaviour/settings/outreach.json default. */
    val outreachKindsEnabled: Set<String>? = null,
    /** Override outreach.json pauseAfterUnanswered; null uses behaviour default. */
    val outreachPauseAfterUnanswered: Int? = null,
    /** Override outreach.json minGapMinutes; null uses behaviour default. */
    val outreachMinGapMinutes: Int? = null,
    /** Override outreach.json earliest (HH:mm); null uses behaviour default. */
    val outreachEarliest: String? = null,
    /** Override outreach.json latest (HH:mm); null uses behaviour default. */
    val outreachLatest: String? = null,
    /** Override outreach.json rareDayChance (0.0..1.0); null uses behaviour default. */
    val outreachRareDayChance: Double? = null,
    /** Override outreach.json reminderUsefulMinutes; null uses behaviour default. */
    val reminderUsefulMinutes: Int? = null,
    /** Explicit opt-in allowing user-requested reminders inside quiet hours. Default false. */
    val reminderBypassQuietHours: Boolean = false,
    /** Life event density preset: "quiet", "normal", or "busy". */
    val lifeEventsDensity: String = "normal",
    /** Toggle random companion illness events. Default true. */
    val illnessEnabled: Boolean = true,
    /** Override life.json illness.perYear; null uses behaviour default. */
    val illnessPerYearOverride: Double? = null,
    /** Days back LifeEngine.askedDays() searches for past plans/events. */
    val askedDaysLookback: Int = 90,
    /** Allowed evolution small-change categories; null uses all behaviour defaults. */
    val allowedSmallCategories: Set<String>? = null,
) {
    /** These settings with the change from [before] to [after] taken back, and anything set since left alone. */
    fun undoing(before: UserSettings, after: UserSettings): UserSettings {
        fun fields(s: UserSettings) = lenientJson.encodeToJsonElement(serializer(), s).jsonObject
        val was = fields(before); val made = fields(after)
        val out = fields(this).toMutableMap()
        for (key in was.keys + made.keys) if (was[key] != made[key] && out[key] == made[key]) {
            was[key]?.let { out[key] = it } ?: out.remove(key)
        }
        return lenientJson.decodeFromJsonElement(serializer(), JsonObject(out))
    }
}

@Serializable
enum class EditStyle(val label: String, val markWeight: Double) {
    OFF("Off", 0.0),
    LIGHT("Light", 1.5),
    NORMAL("Normal", 2.0),
    STRONG("Strong", 3.0),
}
