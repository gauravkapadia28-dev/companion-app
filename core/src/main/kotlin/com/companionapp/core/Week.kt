package com.companionapp.core

import kotlinx.serialization.Serializable

/**
 * Round 4, A3: their week is made of activities. A role is a choice in the catalogue; an activity is one
 * instance in this person's life; a timetable block belongs to an instance (referenced from outside this
 * structure). Nothing here is keyed by role, title, list position or count: every activity and every
 * custom detail carries a persistent local id, and every selected choice carries a local instance id so the
 * same catalogue choice can appear in two activities. Free text ([CharacterCard.work]) stays independent
 * prose and is never rewritten from these facts.
 */
object WeekKinds {
    const val STUDY = "study"
    const val JOB = "job"
    const val INDEPENDENT = "independent"
    const val CARE = "care"
    const val SEARCH = "search"
    const val HOME = "home"
    const val VOLUNTEER = "volunteer"
    const val BREAK = "break"
    const val OTHER = "other"
    const val LOCATION = "location"

    /** Entrance kinds in the order of the content sheet. */
    val ALL = listOf(STUDY, JOB, INDEPENDENT, CARE, SEARCH, HOME, VOLUNTEER, BREAK, OTHER)

    /** The short path word used in search results, e.g. "Study → Architecture". */
    fun path(kind: String): String = when (kind) {
        STUDY -> "Study"
        JOB -> "Paid work"
        INDEPENDENT -> "Independent"
        CARE -> "Care"
        SEARCH -> "Search"
        HOME -> "Household"
        VOLUNTEER -> "Volunteer"
        BREAK -> "Break"
        OTHER -> "Something else"
        LOCATION -> "Where"
        else -> kind.replaceFirstChar { it.uppercaseChar() }
    }
}

/** One chosen option inside one activity. [meaning] stays readable even if a later bundle lacks [id]. */
@Serializable
data class WeekChoice(
    /** Local instance association: unique within the week, so one catalogue choice can sit in two activities. */
    val instanceId: String = "",
    /** Stable catalogue or bundled choice id. */
    val id: String,
    val questionId: String = "",
    val question: String = "",
    val label: String = "",
    val meaning: String = "",
    /** Revision of this chosen entry; moves and edits never retarget it by label. */
    val version: Int = 0,
)

/** A detail written in the owner's own words for one question of one activity. */
@Serializable
data class WeekCustom(
    val id: String,
    val questionId: String = "",
    val question: String = "",
    val text: String,
    val version: Int = 0,
)

/** One activity: a course, a job, a side business, caring, a search, a household, volunteering or a break. */
@Serializable
data class WeekActivity(
    /** Persistent local id. Never derived from role, title, index or count. */
    val id: String,
    val kind: String,
    /** The activity's own title, e.g. "Architecture" or "Café work". */
    val title: String,
    /** Optional distinguishing label when the same activity is added twice. */
    val label: String = "",
    /** Chosen options, ordered by question. */
    val choices: List<WeekChoice> = emptyList(),
    /** Details in the owner's own words, one per question at most. */
    val custom: List<WeekCustom> = emptyList(),
    /** Free narrative kept from earlier setup (never parsed into hours). */
    val narrative: String = "",
    /** An older period moved here on confirmation: it stays editable and no longer controls availability. */
    val past: Boolean = false,
    val pastNote: String = "",
    /** The day its last shift or class starts, when it ended or will end; see [TimetableEdit.isPastAt]. */
    val lastDay: String = "",
    /** Legacy pick ids this activity was projected from, for edit history and rollback. Not a derived fact. */
    val legacyFrom: List<String> = emptyList(),
    /** Revision of this activity and high-water mark for its custom-entry IDs. */
    val version: Int = 0,
    val retiredCustomNumber: Int = 0,
)

/** One line under "Anything else they do regularly?": a kept side activity, with its own instance id. */
@Serializable
data class WeekSide(
    val instanceId: String,
    val id: String,
    val label: String,
    val meaning: String,
    val group: String = "",
    /** Legacy pick ids this side came from, for rollback. */
    val legacyFrom: List<String> = emptyList(),
    val version: Int = 0,
)

/** "Other week details": a saved detail whose owner is ambiguous or unknown; can be assigned or removed. */
@Serializable
data class WeekDetail(
    val id: String,
    val text: String,
    val question: String = "",
    /** The original pick id when this came from legacy data. */
    val source: String = "",
    val version: Int = 0,
)

/** Compatibility evidence: an original legacy pick kept for export history and rollback. Never a derived fact. */
@Serializable
data class WeekLegacyPick(val id: String, val text: String = "")

/**
 * Their week. Null on the card means legacy (the old work picks are projected for reading only). Present
 * with zero activities means deliberately empty: no replay of legacy picks and no implied unemployment.
 */
@Serializable
data class WeekPlan(
    val activities: List<WeekActivity> = emptyList(),
    val also: List<WeekSide> = emptyList(),
    val unassigned: List<WeekDetail> = emptyList(),
    /**
     * Archive of original pick ids. Excluded from derived facts, conflict scans, suggestions, sync and
     * generated hours, and stripped from portable exports. Internal to a full backup or edit history.
     */
    val legacy: List<WeekLegacyPick> = emptyList(),
    /** Avoid reusing the ID of a detached commitment when another activity is added. */
    val retiredActivityNumber: Int = 0,
    /** High-water mark for side instance IDs, including sides promoted or removed. */
    val retiredSideNumber: Int = 0,
) {
    val isEmpty: Boolean get() = activities.isEmpty() && also.isEmpty() && unassigned.isEmpty()
    val isNotEmpty: Boolean get() = !isEmpty
    fun activity(id: String): WeekActivity? = activities.firstOrNull { it.id == id }
    fun side(instanceId: String): WeekSide? = also.firstOrNull { it.instanceId == instanceId }

    /** Only the first activity is the lead, and only for summaries. Never a mandatory primary job. */
    val lead: WeekActivity? get() = activities.firstOrNull()

    /** The same week with the archive swapped out (portable copies). */
    fun withoutArchive(): WeekPlan = if (legacy.isEmpty()) this else copy(legacy = emptyList())
}

/** One option of one week question, from bundled content or the existing local catalogue. */
data class WeekOption(
    val id: String,
    val questionId: String,
    val kind: String,
    val label: String,
    val meaning: String,
    val aka: List<String> = emptyList(),
    val appliesTo: List<String> = emptyList(),
    /** True when this option reuses an existing catalogue id and keeps its stored meaning. */
    val existing: Boolean = false,
)
