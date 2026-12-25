package com.companionapp.core

import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject

/**
 * The one-time change of the saved card to version 2. It works on the raw JSON, so it can read keys the card class
 * no longer has (neverList, profileInReplies). Every rule is fixed and makes no model call.
 */
object CardMigration {
    const val VERSION = 2
    const val KEY_DATA_VERSION = "data.version"
    const val KEY_BEFORE = "character.before_v2"
    /** Set when the old card had "Use in replies" on, for the profile screen to explain once. */
    const val KEY_PROFILE_NOTE = "profile.replies_switch_removed"

    /** The defaults of the new values: a card that keeps them behaves as it did before. */
    val DEFAULTS = mapOf("replyPace" to "steady", "textsFirst" to "sometimes", "fixTypos" to "on", "usualMood" to "even")
    private const val DEFAULT_EMOJI_RATE = 0.1
    private const val DEFAULT_WORDS_MAX = 16

    data class Result(val card: JsonObject, val profileWasInReplies: Boolean)

    enum class UnsupportedReason { FUTURE, MALFORMED }

    /** A read-only description of the stored profile and its independent data-version marker. */
    sealed interface ProfileDecision {
        data object Absent : ProfileDecision
        data class Current(val version: Int?) : ProfileDecision
        data class Legacy(val version: Int?) : ProfileDecision
        data object Unreadable : ProfileDecision
        data class Unsupported(val reason: UnsupportedReason, val marker: String?) : ProfileDecision
    }

    /**
     * Classifies the raw card without writing or migrating it. JSON readability is checked separately by the
     * engine because an old shape may need the supported conversion before it can be decoded.
     */
    fun decide(raw: String?, marker: String?): ProfileDecision {
        if (raw == null) {
            if (marker != null) {
                val version = marker.toIntOrNull() ?: return ProfileDecision.Unsupported(UnsupportedReason.MALFORMED, marker)
                if (version > VERSION) return ProfileDecision.Unsupported(UnsupportedReason.FUTURE, marker)
                if (version < 1) return ProfileDecision.Unsupported(UnsupportedReason.MALFORMED, marker)
            }
            return ProfileDecision.Absent
        }
        val o = runCatching { lenientJson.parseToJsonElement(raw).jsonObject }.getOrNull()
            ?: return ProfileDecision.Unreadable
        val version: Int?
        if (marker == null) {
            version = null
        } else {
            version = marker.toIntOrNull() ?: return ProfileDecision.Unsupported(
                UnsupportedReason.MALFORMED, marker)
        }
        if (version != null && version > VERSION) return ProfileDecision.Unsupported(UnsupportedReason.FUTURE, marker)
        if (version != null && version < 1) return ProfileDecision.Unsupported(UnsupportedReason.MALFORMED, marker)
        return if (needs(o) || version == null || version < VERSION) {
            ProfileDecision.Legacy(version)
        } else {
            ProfileDecision.Current(version)
        }
    }

    /** Whether a stored card is still in the old shape. */
    fun needs(o: JsonObject): Boolean = "neverList" in o || "profileInReplies" in o || "replyPace" !in o

    fun needs(raw: String): Boolean = runCatching { needs(lenientJson.parseToJsonElement(raw).jsonObject) }.getOrDefault(false)

    fun migrate(raw: String, tags: List<Tag>): Result = migrate(lenientJson.parseToJsonElement(raw).jsonObject, tags)

    fun migrate(o: JsonObject, tags: List<Tag>): Result {
        val out = o.toMutableMap()
        val profileOn = (o["profileInReplies"] as? JsonPrimitive)?.content == "true"
        out.remove("profileInReplies")

        if (text(o, "relationshipKind").isBlank()) {
            out["relationshipKind"] = JsonPrimitive(relationshipKind(text(o, "relationship").ifBlank { "close friend" }))
        }

        if ("neverList" in o) {
            val (words, does) = splitNever(text(o, "neverList"))
            out["neverWords"] = JsonPrimitive(joinLines(text(o, "neverWords"), words))
            out["neverDo"] = JsonPrimitive(joinLines(text(o, "neverDo"), does))
            out.remove("neverList")
        }

        val picked = text(o, "tags").split(',').map { it.trim() }.filter { it.isNotEmpty() }
        val kept = picked.filterNot { RemovedTags.isRemoved(it) }
        if (kept.size != picked.size) out["tags"] = JsonPrimitive(kept.joinToString(", "))

        // Values the remaining tags set, applied once and only where the card still holds the default.
        // The tag picked last wins. Routine changes (sleepShift, phoneAway) are left alone: the routine was drafted
        // with the old card and may already reflect them.
        val byLabel = tags.associateBy { it.label.lowercase() }
        val setsNow = mutableMapOf<String, JsonPrimitive>()
        kept.forEach { label -> byLabel[label.lowercase()]?.sets?.forEach { (k, v) -> setsNow[k] = v } }
        for ((field, default) in DEFAULTS) {
            val v = setsNow[field]?.content ?: continue
            if (text(o, field).ifBlank { default } == default) out[field] = JsonPrimitive(v)
        }
        val voice = (o["voice"] as? JsonObject)?.toMutableMap() ?: mutableMapOf()
        var voiceChanged = false
        setsNow["emojiRate"]?.doubleOrNull?.let { rate ->
            val now = (voice["emojiRate"] as? JsonPrimitive)?.doubleOrNull ?: DEFAULT_EMOJI_RATE
            if (now == DEFAULT_EMOJI_RATE) { voice["emojiRate"] = JsonPrimitive(rate); voiceChanged = true }
        }
        setsNow["usualWordsMax"]?.intOrNull?.let { max ->
            val now = (voice["usualWordsMax"] as? JsonPrimitive)?.intOrNull ?: DEFAULT_WORDS_MAX
            val min = (voice["usualWordsMin"] as? JsonPrimitive)?.intOrNull ?: 2
            if (now == DEFAULT_WORDS_MAX) {
                voice["usualWordsMax"] = JsonPrimitive(max.coerceAtLeast(min)); voiceChanged = true
            }
        }
        if (voiceChanged) out["voice"] = JsonObject(voice)

        for ((field, default) in DEFAULTS) if (field !in out) out[field] = JsonPrimitive(default)
        for (field in listOf("neverWords", "neverDo", "profileSource")) if (field !in out) out[field] = JsonPrimitive("")
        return Result(JsonObject(out), profileOn)
    }

    private val PARTNER_WORDS = listOf("partner", "girlfriend", "boyfriend", "wife", "husband", "fiancé", "fiancée",
        "fiance", "fiancee", "spouse")

    /** friend, close friend or partner, from the relationship as written. Anything unclear is close friend. */
    fun relationshipKind(text: String): String {
        val t = text.lowercase()
        val words = Regex("[\\p{L}]+").findAll(t).map { it.value }.toSet()
        return when {
            PARTNER_WORDS.any { it in words } -> "partner"
            "close" in words || "best" in words -> "close friend"
            "friend" in words || "friends" in words -> "friend"
            else -> "close friend"
        }
    }

    private val VERBS = setOf("talk", "mention", "say", "bring", "ask", "use", "swear", "discuss", "joke", "send")

    /**
     * Sorts the old never list line by line. A line of one to three words with none of the verbs above is a word to
     * filter; everything else, including anything unclear, only guides the prompt. Filtering a sentence is what used
     * to delete whole sentences.
     */
    fun splitNever(text: String): Pair<List<String>, List<String>> {
        val words = mutableListOf<String>()
        val does = mutableListOf<String>()
        text.lines().map { it.trim().removePrefix("-").trim() }.filter { it.isNotEmpty() }.forEach { line ->
            val parts = line.split(Regex("\\s+"))
            val hasVerb = parts.any { it.lowercase().trim(',', '.', '!', '?', '"', '\'') in VERBS }
            val sentence = line.endsWith(".") || line.contains(",")
            if (parts.size in 1..3 && !hasVerb && !sentence && !parts.first().equals("never", ignoreCase = true) &&
                !parts.first().equals("don't", ignoreCase = true) && !parts.first().equals("no", ignoreCase = true)) words += line
            else does += line
        }
        return words to does
    }

    /** Moves an edit of the old never list to the new field and drops edits to the removed switch. */
    fun migrateEdits(edits: Map<String, String>): Map<String, String> {
        if ("neverList" !in edits && "profileInReplies" !in edits) return edits
        val out = edits.toMutableMap()
        out.remove("profileInReplies")
        out.remove("neverList")?.let { out["neverDo"] = joinLines(edits["neverDo"].orEmpty(), it.lines()) }
        return out
    }

    /**
     * Appearance option ids were renamed from `look_…` to `appearance_…` (audit fix C-1) so the catalogue names
     * its ids after its field. A card saved before the rename keeps working: its old appearance ids are mapped
     * when the card is read, in memory only (never written back by this).
     */
    const val LEGACY_APPEARANCE_PREFIX = "look_"
    const val APPEARANCE_PREFIX = "appearance_"

    /** The current id for a saved appearance pick: `look_…` becomes `appearance_…`, anything else is unchanged. */
    fun currentPickId(id: String): String =
        if (id.startsWith(LEGACY_APPEARANCE_PREFIX)) APPEARANCE_PREFIX + id.removePrefix(LEGACY_APPEARANCE_PREFIX) else id

    /** [card] with any old `look_…` appearance picks moved to their `appearance_…` ids; other fields are left alone. */
    fun withCurrentPickIds(card: CharacterCard): CharacterCard {
        val appearance = card.picks["appearance"] ?: return card
        val mapped = appearance.map(::currentPickId)
        return if (mapped == appearance) card else card.copy(picks = card.picks + ("appearance" to mapped))
    }

    private fun joinLines(existing: String, add: List<String>): String =
        (existing.lines() + add).map { it.trim() }.filter { it.isNotEmpty() }.distinct().joinToString("\n")

    private fun text(o: JsonObject, k: String): String = (o[k] as? JsonPrimitive)?.content.orEmpty()

    @Suppress("unused") private fun JsonElement?.str() = (this as? JsonPrimitive)?.content.orEmpty()
}
