package com.companionapp.core

import kotlinx.coroutines.CancellationException
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull

@Serializable
data class Tag(
    val id: String,
    val label: String,
    val group: String = "",
    val aka: List<String> = emptyList(),
    val near: List<String> = emptyList(),
    val far: List<String> = emptyList(),
    /** Card values that picking this tag sets, by field: replyPace, textsFirst, fixTypos, usualMood, emojiRate, usualWordsMax, sleepShift, phoneAway. */
    val sets: Map<String, JsonPrimitive> = emptyMap(),
    val prompt: String = "",
    val mutexGroup: String? = null,
)

/** Tags taken out of the vocabulary, with the other names they went by, so the card migration can drop them from cards. */
object RemovedTags {
    val LABELS = listOf("voice note sender", "voice notes", "rambling voice memo", "short voice notes", "meme fluent", "meme sender", "long voice messages")
    val OLD_NAMES = listOf("audio messages", "talker", "voice messages", "audio texter", "long voice notes", "audio essay", "audio essays", "rambles on audio",
        "quick audio", "clipped audio", "reaction images", "internet funny", "gif person", "joke forwarder")
    fun isRemoved(label: String): Boolean = label.trim().lowercase().let { it in LABELS || it in OLD_NAMES }
}

@Serializable
data class TagsConfig(val tags: List<Tag> = emptyList())

/**
 * What a tag pick implies: the card with the picked tags' values applied, the routine changes for the usual
 * hours writer, and which tag set each value. The most recently picked tag wins when two set the same value.
 * Removing a tag changes nothing and [note] says so. It returns changes; it never writes.
 */
data class TagSetChanges(
    /** [card] with the picked tags' values applied: card fields directly, emojiRate and usualWordsMax in the voice profile. */
    val card: CharacterCard,
    /** Minutes to move its sleep and wake: + moves them later, - earlier; null when no picked tag asked for it. */
    val sleepShift: Int? = null,
    /** evening: the phone is away on blocks starting after 20:00. random: evening and commute blocks, a 0.3 chance of away. */
    val phoneAway: String? = null,
    /** Which tag set each value, by its key in tags.json (replyPace, textsFirst, fixTypos, usualMood, emojiRate, usualWordsMax, sleepShift, phoneAway). */
    val setBy: Map<String, String> = emptyMap(),
    /** Explains what a removal kept, restored or left alone; blank when nothing was removed. */
    val note: String = "",
    /** The tag effect provenance after this change (Round 4, A2.2), kept beside the card. */
    val ledger: TagLedger = TagLedger(),
    /** Concrete effect lines shared by both editors' previews, e.g. "Reply pace · steady → quick". */
    val effectLines: List<String> = emptyList(),
)

/**
 * The card changes the picked tags imply. [added] is in pick order, so the most recently picked tag wins
 * when two set the same value. Removing a tag restores the previous applicable value unless a later manual
 * edit intervened (Round 4, A2.2). Never writes anything: the screens decide when and how to save.
 */
fun applyTagSets(card: CharacterCard, added: List<String>, removed: List<String>, tags: List<Tag>,
                 ledger: TagLedger = TagLedger()): TagSetChanges {
    val byLabel = tags.associateBy { it.label.trim().lowercase() }
    val effects = TagEffects.apply(card, tags, added, removed, ledger)
    val setBy = linkedMapOf<String, String>()
    setBy.putAll(effects.setBy)
    var sleepShift = effects.sleepShift
    var phoneAway = effects.phoneAway
    for (label in added) {
        val tag = byLabel[label.trim().lowercase()] ?: continue
        for ((key, raw) in tag.sets) {
            val value = raw.content.trim().lowercase()
            when (key) {
                "sleepShift" -> { raw.intOrNull?.let { sleepShift = it }; setBy[key] = tag.label }
                "phoneAway" -> if (value == "evening" || value == "random") { phoneAway = value; setBy[key] = tag.label }
                "replyPace", "textsFirst", "fixTypos", "usualMood", "emojiRate", "usualWordsMax" -> Unit
                else -> continue
            }
        }
    }
    return TagSetChanges(effects.card, sleepShift, phoneAway, setBy, effects.note, effects.ledger, effects.lines)
}

private val TAG_PACES = setOf("quick", "steady", "slow", "patchy")
private val TAG_FIRSTS = setOf("rarely", "sometimes", "often")
private val TAG_MOODS = setOf("bright", "even", "low-key", "changeable")

/**
 * The personality tag vocabulary. A card stores labels, not ids, so a person can type their own;
 * a label that isn't in the vocabulary is a custom tag.
 */
class TagVocab(private val cfg: () -> TagsConfig) {
    private fun tags(): List<Tag> = cfg().tags

    fun byId(id: String): Tag? = tags().firstOrNull { it.id == id }

    fun byLabel(label: String): Tag? {
        val l = label.trim().lowercase()
        if (l.isEmpty()) return null
        return tags().firstOrNull { it.label.trim().lowercase() == l }
    }

    /** A tag matching [label] by its label or any of its aka. */
    fun byAnyName(label: String): Tag? {
        val l = label.trim().lowercase()
        if (l.isEmpty()) return null
        return tags().firstOrNull { t ->
            t.label.trim().lowercase() == l || t.aka.any { it.trim().lowercase() == l }
        }
    }

    fun parse(cardTags: String): List<String> {
        val seen = mutableSetOf<String>()
        val out = mutableListOf<String>()
        for (part in cardTags.split(',')) {
            val t = part.trim()
            if (t.isEmpty()) continue
            if (seen.add(t.lowercase())) out += t
        }
        return out
    }

    fun format(labels: List<String>): String = labels.joinToString(", ")

    /** Ids hidden by any picked known tag: its `far`, tags that name it as `far`, and tags in its `mutexGroup`. */
    fun hidden(picked: List<String>): Set<String> {
        val out = mutableSetOf<String>()
        val all = tags()
        for (label in picked) {
            val p = byLabel(label) ?: continue
            out += p.far
            for (t in all) {
                if (p.id in t.far || (p.mutexGroup != null && p.mutexGroup == t.mutexGroup && t.id != p.id)) out += t.id
            }
        }
        return out
    }

    fun rank(picked: List<String>, showAll: Boolean = false, limit: Int = 12): List<Tag> {
        val all = tags()
        if (all.isEmpty() || limit <= 0) return emptyList()
        val pickedLower = picked.map { it.trim().lowercase() }.toSet()
        if (pickedLower.isEmpty()) return spread(all, limit)

        val pickedTags = picked.mapNotNull { byLabel(it) }
        val pickedIds = pickedTags.map { it.id }.toSet()
        val pickedGroups = pickedTags.map { it.group.trim().lowercase() }.filter { it.isNotEmpty() }.toSet()
        val hiddenIds = if (showAll) emptySet() else hidden(picked)

        val scored = all.mapIndexedNotNull { index, t ->
            if (t.label.trim().lowercase() in pickedLower) return@mapIndexedNotNull null
            if (t.id in hiddenIds) return@mapIndexedNotNull null
            val nearCount = pickedTags.count { t.id in it.near }
            val ownNearCount = t.near.count { it in pickedIds }
            val farCount = pickedTags.count { t.id in it.far }
            val ownFarCount = t.far.count { it in pickedIds }
            val groupBonus = if (t.group.trim().lowercase() !in pickedGroups) 0.5 else 0.0
            val score = nearCount + ownNearCount - 2 * (farCount + ownFarCount) + groupBonus
            Triple(t, score, index)
        }
        return scored.sortedWith(compareByDescending<Triple<Tag, Double, Int>> { it.second }.thenBy { it.third })
            .take(limit).map { it.first }
    }

    /** With nothing picked: the first tag of each group in turn, round-robin. */
    private fun spread(all: List<Tag>, limit: Int): List<Tag> {
        val groups = LinkedHashMap<String, ArrayDeque<Tag>>()
        for (t in all) {
            val g = t.group.trim().lowercase()
            groups.getOrPut(g) { ArrayDeque() }.addLast(t)
        }
        val out = mutableListOf<Tag>()
        while (out.size < limit && groups.values.any { it.isNotEmpty() }) {
            for (q in groups.values) {
                if (out.size >= limit) break
                if (q.isNotEmpty()) out += q.removeFirst()
            }
        }
        return out
    }

    fun filter(query: String, picked: List<String>, limit: Int = 12): List<Tag> {
        val q = query.trim().lowercase()
        if (q.isEmpty() || limit <= 0) return emptyList()
        val pickedLower = picked.map { it.trim().lowercase() }.toSet()
        val pickedMutex = picked.mapNotNull { byLabel(it)?.mutexGroup }.toSet()
        val wordRe = Regex("""(?<![\p{L}\p{M}\p{N}_])${Regex.escape(q)}(?![\p{L}\p{M}\p{N}_])""", RegexOption.IGNORE_CASE)
        val scored = tags().mapIndexedNotNull { index, t ->
            if (t.label.trim().lowercase() in pickedLower) return@mapIndexedNotNull null
            if (t.mutexGroup != null && t.mutexGroup in pickedMutex) return@mapIndexedNotNull null
            val label = t.label.trim()
            val rank = when {
                label.lowercase().startsWith(q) -> 0
                t.aka.any { it.trim().lowercase().startsWith(q) } -> 1
                wordRe.containsMatchIn(label) -> 2
                else -> return@mapIndexedNotNull null
            }
            Triple(t, rank, index)
        }
        return scored.sortedWith(compareBy<Triple<Tag, Int, Int>> { it.second }.thenBy { it.third })
            .take(limit).map { it.first }
    }

    fun phrases(labels: List<String>): List<String> = labels.map { label ->
        val t = byLabel(label)
        val p = t?.prompt?.trim().orEmpty()
        if (p.isNotEmpty()) p else "You are ${label.trim()}."
    }
}

/** Suggests personality tags for a card with the model, mapped back onto the vocabulary where it can. */
class TagAssist(private val engine: CompanionEngine) {
    /** [card] is the card as the screen has it, saved or not; the saved card is never read. */
    suspend fun suggestResult(card: CharacterCard, query: String, picked: List<String>): SuggestResult<List<String>> {
        val system = fill(engine.behaviour().prompt("tag_suggest_system"),
            mapOf("name" to engine.name(card), "user" to engine.userName(card)))
        val pickedText = picked.map { it.trim() }.filter { it.isNotEmpty() }.joinToString(", ").ifBlank { "(none)" }
        val ask = if (query.isBlank()) "SUGGEST MORE TAGS THAT FIT THE WHOLE CARD"
                  else "SUGGEST TAGS FOR: ${query.trim()}"
        val user = buildString {
            appendLine("THE CARD")
            appendLine(engine.suggestContext(card))
            appendLine()
            appendLine("TAGS PICKED: $pickedText")
            appendLine()
            append(ask)
        }
        return try {
            val r = engine.router.call("tag_suggest", listOf(ChatMessage("system", system), ChatMessage("user", user)))
            val o = extractJsonObject(r.text) ?: return SuggestResult.Failed(SuggestErrors.PARSE_MESSAGE, "bad_json")
            val pickedLower = picked.map { it.trim().lowercase() }.toSet()
            val vocab = engine.tagVocab
            val out = mutableListOf<String>()
            val seen = mutableSetOf<String>()
            (o["tags"] as? JsonArray)?.forEach { el ->
                val raw = (el as? JsonPrimitive)?.takeIf { it.isString }?.content?.trim()?.lowercase() ?: return@forEach
                if (raw.isEmpty() || raw in pickedLower) return@forEach
                val words = raw.split(Regex("""\s+""")).filter { it.isNotEmpty() }
                if (words.size !in 1..4) return@forEach
                val label = vocab.byAnyName(raw)?.label ?: raw
                val key = label.trim().lowercase()
                if (key in pickedLower || !seen.add(key)) return@forEach
                if (out.size < 5) out += label
            }
            SuggestResult.Ok(out)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            SuggestErrors.fromException(e)
        }
    }

    /** [card] is the card as the screen has it, saved or not; the saved card is never read. */
    suspend fun suggest(card: CharacterCard, query: String, picked: List<String>): List<String> =
        when (val res = suggestResult(card, query, picked)) {
            is SuggestResult.Ok -> res.value
            is SuggestResult.CapReached ->
                throw CapReachedException(engine.router.spentToday(), res.capUsd)
            is SuggestResult.NoProvider ->
                throw NoProviderException(JobRoles.roleOf("tag_suggest"), res.message)
            is SuggestResult.Failed, is SuggestResult.Empty -> emptyList()
        }
}
