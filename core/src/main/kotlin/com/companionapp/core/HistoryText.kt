package com.companionapp.core

/**
 * Plain words for History and for the message after an Undo: field names as the screens call them (old
 * entries that name the former never list show under Things they don't do), where a change came from, and
 * what Undo left alone.
 */
object HistoryText {
    private val labels = mapOf(
        "name" to "Name", "age" to "Age", "gender" to "Gender", "pronouns" to "Pronouns", "relationship" to "In your own words",
        "relationshipKind" to "Talks like", "userName" to "What they call you", "city" to "City", "work" to "Work",
        "home" to "Home", "family" to "Family", "friends" to "Friends", "personality" to "Personality",
        "values" to "Values", "interests" to "Interests", "biography" to "Life so far", "meeting" to "How you met", "samples" to "Sample messages",
        "neverWords" to "Words they never use", "neverCallMe" to "Never call you", "neverDo" to "Things they don't do", "neverList" to "Things they don't do",
        "profileInReplies" to "Use in replies", "profileText" to "Profile", "profileSource" to "Profile",
        "tags" to "Personality tags", "stage" to "Stage", "schedule" to "Usual hours",
        "appearance" to "How they look", "picks" to "Picks",
        "voiceNotes" to "Texting notes", "petPhrases" to "Pet phrases", "replyPace" to "Reply pace",
        "usualMood" to "Usual mood", "fixTypos" to "Fix typos",
        "profileFields" to "Your own fields", "profileEntries" to "Saved details", "profileRemoved" to "Saved details",
        "bondPeriods" to "How you got here", "userNicknames" to "What else they call you",
        "homes" to "Homes", "interestEntries" to "Each interest",
    )

    const val TAG_LEDGER = "tagLedger"
    const val WEEK_LINKS = "weekLinks"
    const val MEMORY = "memory"

    /** What Undo can leave alone besides card fields, by record kind. */
    private val keptLabels = mapOf(
        LifeRecords.K_ROUTINE to "Routine and hours", LifeRecords.K_OCCURRENCE to "One-off changes",
        LifeRecords.K_EVENTS to "Their days", LifeRecords.K_PLAN to "Their days", LifeRecords.K_CAST to "People in their life",
        LifeRecords.K_JOIN to "Who is the same person", LifeRecords.K_APART to "Who is the same person",
        LifeRecords.K_PERSON_LINK to "Who was there",
        LifeRecords.K_STORY to "Storylines", LifeRecords.K_PLACE to "Trips and stays", LifeRecords.K_DIARY to "Their diary",
        Evolution.K_PROPOSAL to "Big changes",
        Loops.KIND to "Things to follow up", ShapingEvents.KIND to "What shaped them",
        MEMORY to "Memories", TAG_LEDGER to "What their tags set", WEEK_LINKS to "Activity hours links", "week" to "Their week",
    )

    /** The screen name of a card field or of something else Undo kept; an unknown key comes back as it is. */
    fun fieldLabel(key: String): String = labels[key] ?: keptLabels[key] ?: key

    /** A History line with its field name in plain words and any line breaks flattened. */
    fun line(text: String): String {
        val studio = text.removeSuffix(" changed")
        if (studio != text && studio in labels) return fieldLabel(studio) + " changed"
        val separator = text.indexOf(": ")
        if (separator > 0) {
            val key = text.substring(0, separator)
            if (key in labels) return fieldLabel(key) + ": " + text.substring(separator + 2).replace('\n', ' ').replace("  ", " ")
        }
        return text
    }

    /** What kind of thing a knock-on effect touches. */
    fun effectTarget(target: String): String = when (target) {
        "memory" -> "Something they remember"
        "diary" -> "Their diary"
        "story" -> "A storyline"
        "cast" -> "Someone in their life"
        "place" -> "A trip or stay"
        "message" -> "A message they already sent you"
        "routine" -> "Their routine"
        "shaping" -> "Something in their past"
        "sample" -> "A sample message"
        "loop" -> "Something to follow up"
        "profile" -> "Their profile"
        else -> target
    }

    /** Where a change came from: you, Describe a change, or the weekly review. */
    fun sourceLabel(source: String): String = when (source) {
        "shaping" -> "Describe a change"
        "evolution" -> "the weekly review"
        "companion2" -> "Companion 2"
        else -> "you"
    }

    /** What Undo left alone because a later change set that field again. */
    fun skippedNote(fields: Set<String>): String? {
        if (fields.isEmpty()) return null
        val names = fields.sorted().joinToString(", ") { fieldLabel(it) }
        return "Kept $names, because " + (if (fields.size == 1) "this field has" else "these fields have") + " changed shape."
    }

    /** Round 4, A8.2: what conditional Undo skipped and why, by item name. */
    fun skippedItemsNote(items: List<String>): String? =
        items.takeIf { it.isNotEmpty() }?.joinToString("; ")
}
