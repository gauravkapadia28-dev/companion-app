package com.companionapp.core

import kotlinx.serialization.Serializable

/** One applied tag effect: which tag set it, what the value was before, and the value it set. */
@Serializable
data class TagEffectApplied(val tag: String, val before: String, val value: String)

/** The recorded provenance for one setting: the owner's baseline, the current applied value and the stack. */
@Serializable
data class TagEffectState(
    val baseline: String,
    val current: String,
    val applied: List<TagEffectApplied> = emptyList(),
)

/**
 * Round 4, A2.2: provenance for one routine effect a tag set: the usual-hours routine and seed before
 * and after, so removing the tag restores them unless a later manual edit intervened.
 */
@Serializable
data class TagRoutineEffect(
    val tag: String,
    val beforeRoutine: String? = null,
    val beforeSeed: String,
    val afterRoutine: String? = null,
    val afterSeed: String,
)

/** Tag effect provenance for a profile draft (Round 4, A2.2), kept beside the card, never inside it. */
@Serializable
data class TagLedger(
    val keys: Map<String, TagEffectState> = emptyMap(),
    val routine: List<TagRoutineEffect> = emptyList(),
)

data class TagEffectResult(
    val card: CharacterCard,
    val ledger: TagLedger,
    val sleepShift: Int? = null,
    val phoneAway: String? = null,
    val setBy: Map<String, String> = emptyMap(),
    /** Concrete lines such as "Reply pace · steady → quick". */
    val lines: List<String> = emptyList(),
    /** Explains why a removal restored nothing or changed nothing. */
    val note: String = "",
)

/**
 * Round 4, A2.2: tag effects with provenance. The latest explicitly approved tag wins; removing it restores
 * the previous applicable value only when no later manual edit intervened. A routine clash keeps the current
 * hours (handled by the routine planner). Shared by both editors so their preview is the same.
 */
object TagEffects {
    val KEYS = listOf("replyPace", "textsFirst", "fixTypos", "usualMood", "emojiRate", "usualWordsMax")

    fun label(key: String): String = when (key) {
        "replyPace" -> "Reply pace"
        "textsFirst" -> "Texts first"
        "fixTypos" -> "Fix typos"
        "usualMood" -> "Usual mood"
        "emojiRate" -> "Emoji share"
        "usualWordsMax" -> "Words per message"
        else -> key
    }

    fun pretty(key: String, value: String): String = when (key) {
        "emojiRate" -> TagText.shareText(value.toDoubleOrNull() ?: 0.0)
        else -> value.replaceFirstChar { it.uppercaseChar() }
    }

    fun value(card: CharacterCard, key: String): String? = when (key) {
        "replyPace" -> card.replyPace
        "textsFirst" -> card.textsFirst
        "fixTypos" -> card.fixTypos
        "usualMood" -> card.usualMood
        "emojiRate" -> card.voice.emojiRate.toString()
        "usualWordsMax" -> card.voice.usualWordsMax.toString()
        else -> null
    }

    fun normalized(key: String, raw: String): String? {
        val v = raw.trim().lowercase()
        return when (key) {
            "replyPace" -> v.takeIf { it in setOf("quick", "steady", "slow", "patchy") }
            "textsFirst" -> v.takeIf { it in setOf("rarely", "sometimes", "often") }
            "fixTypos" -> v.takeIf { it == "on" || it == "off" }
            "usualMood" -> v.takeIf { it in setOf("bright", "even", "low-key", "changeable") }
            "emojiRate" -> v.toDoubleOrNull()?.takeIf { it.isFinite() }?.coerceIn(0.0, 1.0)?.toString()
            "usualWordsMax" -> v.toIntOrNull()?.takeIf { it >= 1 }?.toString()
            else -> null
        }
    }

    fun withValue(card: CharacterCard, key: String, value: String): CharacterCard = when (key) {
        "replyPace" -> card.copy(replyPace = value)
        "textsFirst" -> card.copy(textsFirst = value)
        "fixTypos" -> card.copy(fixTypos = value)
        "usualMood" -> card.copy(usualMood = value)
        "emojiRate" -> value.toDoubleOrNull()?.let { card.copy(voice = card.voice.copy(emojiRate = it.coerceIn(0.0, 1.0))) } ?: card
        "usualWordsMax" -> value.toIntOrNull()?.let { max ->
            card.copy(voice = card.voice.copy(usualWordsMax = max, usualWordsMin = card.voice.usualWordsMin.coerceAtMost(max)))
        } ?: card
        else -> card
    }

    /**
     * Applies [added] and [removed] tag labels to [card], using [ledger] to know what each tag set and what
     * the owner's own value was. [card] already carries the final tag list.
     */
    fun apply(card: CharacterCard, tags: List<Tag>, added: List<String>, removed: List<String>,
              ledger: TagLedger = TagLedger()): TagEffectResult {
        val byLabel = tags.associateBy { it.label.trim().lowercase() }
        val addedTags = added.mapNotNull { byLabel[it.trim().lowercase()] }
        val removedTags = removed.mapNotNull { byLabel[it.trim().lowercase()] }
        val affected = (addedTags + removedTags).flatMap { it.sets.keys }.filter { it in KEYS }.toSet()
        var out = card
        val nextKeys = stillHeld(card, ledger).keys.toMutableMap()
        val setBy = linkedMapOf<String, String>()
        val lines = mutableListOf<String>()
        val notes = mutableListOf<String>()
        var sleepShift: Int? = null
        var phoneAway: String? = null
        for (tag in addedTags) for ((key, raw) in tag.sets) when (key) {
            "sleepShift" -> raw.content.trim().toIntOrNull()?.let { sleepShift = it }
            "phoneAway" -> raw.content.trim().lowercase().takeIf { it == "evening" || it == "random" }?.let { phoneAway = it }
            else -> Unit
        }
        for (key in KEYS) {
            if (key !in affected) continue
            val actualBefore = value(card, key) ?: continue
            val previous = ledger.keys[key]
            var manualBlocked = false
            var state = if (previous == null) {
                TagEffectState(baseline = actualBefore, current = actualBefore)
            } else if (previous.current != actualBefore) {
                // A later manual edit won: treat the current value as the new baseline and keep it.
                manualBlocked = true
                TagEffectState(baseline = actualBefore, current = actualBefore)
            } else previous
            for (tag in addedTags) {
                val raw = tag.sets[key]?.content ?: continue
                val v = normalized(key, raw) ?: continue
                state = state.copy(applied = state.applied + TagEffectApplied(tag.label, state.current, v), current = v)
                setBy[key] = tag.label
            }
            if (removed.isNotEmpty()) {
                // The latest active tag that still sets this key wins.
                // Only a tag whose change was accepted can set it again; a kept label alone never does.
                state = state.copy(applied = state.applied.filterNot { a -> removed.any { it.trim().equals(a.tag, true) } })
                val accepted = state.applied.map { it.tag.lowercase() }.toSet()
                val activeLabels = card.tags.split(',').map { it.trim() }.filter { it.lowercase() in accepted }
                val activeWinner = activeLabels.mapNotNull { byLabel[it.lowercase()] }
                    .filter { it.sets[key]?.let { raw -> normalized(key, raw.content) } != null }
                    .lastOrNull()
                if (manualBlocked) {
                    notes += "${label(key)} stays ${pretty(key, actualBefore)}: it was edited after the tag."
                } else if (activeWinner != null) {
                    val v = normalized(key, activeWinner.sets[key]!!.content)!!
                    setBy[key] = activeWinner.label
                    state = state.copy(current = v)
                } else if (state.applied.isNotEmpty() || state.baseline.isNotEmpty()) {
                    state = state.copy(current = state.baseline, applied = emptyList())
                }
            }
            val after = state.current
            nextKeys[key] = state
            if (after != actualBefore) {
                out = withValue(out, key, after)
                lines += "${label(key)} \u00b7 ${pretty(key, actualBefore)} \u2192 ${pretty(key, after)}"
            }
        }
        if (removed.isNotEmpty() && lines.isEmpty() && notes.isEmpty()) {
            notes += "Removing a tag leaves your own settings as they are."
        }
        return TagEffectResult(out, TagLedger(nextKeys, ledger.routine), sleepShift, phoneAway, setBy, lines, notes.joinToString(" "))
    }

    /** [ledger] without the settings the person has since chosen for themselves: that choice now stands. */
    fun stillHeld(card: CharacterCard, ledger: TagLedger): TagLedger =
        ledger.copy(keys = ledger.keys.filter { (key, state) -> value(card, key) == state.current })

    // ---- draft provenance storage (separate from the committed card) ----
    const val KEY_LEDGER = "draft.tag_ledger"

    fun read(store: Store): TagLedger = store.get(KEY_LEDGER)
        ?.let { runCatching { lenientJson.decodeFromString(TagLedger.serializer(), it) }.getOrNull() } ?: TagLedger()

    fun write(store: Store, ledger: TagLedger) =
        store.put(KEY_LEDGER, lenientJson.encodeToString(TagLedger.serializer(), ledger))
}
