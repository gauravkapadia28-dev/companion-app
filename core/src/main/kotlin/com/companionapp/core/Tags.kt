package com.companionapp.core

import kotlinx.coroutines.CancellationException
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive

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
)

/** Tags taken out of the vocabulary, with the other names they went by, so the card migration can drop them from cards. */
object RemovedTags {
    val LABELS = listOf("voice note sender", "voice notes", "rambling voice memo", "short voice notes", "meme fluent", "meme sender")
    val OLD_NAMES = listOf("audio messages", "talker", "voice messages", "audio texter", "long voice notes", "audio essay",
        "quick audio", "clipped audio", "reaction images", "internet funny", "gif person", "joke forwarder")
    fun isRemoved(label: String): Boolean = label.trim().lowercase().let { it in LABELS || it in OLD_NAMES }
}

@Serializable
data class TagsConfig(val tags: List<Tag> = emptyList())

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

    /** Ids that are in `far` of any picked known tag. */
    fun hidden(picked: List<String>): Set<String> {
        val out = mutableSetOf<String>()
        for (p in picked) byLabel(p)?.let { out += it.far }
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
        val wordRe = Regex("""(?<![\p{L}\p{M}\p{N}_])${Regex.escape(q)}(?![\p{L}\p{M}\p{N}_])""", RegexOption.IGNORE_CASE)
        val scored = tags().mapIndexedNotNull { index, t ->
            if (t.label.trim().lowercase() in pickedLower) return@mapIndexedNotNull null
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
    suspend fun suggest(query: String, picked: List<String>): List<String> {
        val card = engine.character()
        val system = fill(engine.behaviour().prompt("tag_suggest_system"),
            mapOf("name" to engine.name(card), "user" to engine.userName(card)))
        val pickedText = picked.map { it.trim() }.filter { it.isNotEmpty() }.joinToString(", ").ifBlank { "(none)" }
        val ask = if (query.isBlank()) "SUGGEST MORE TAGS THAT FIT THE WHOLE CARD"
                  else "SUGGEST TAGS FOR: ${query.trim()}"
        val user = buildString {
            appendLine("THE CARD")
            appendLine(engine.cardTextFor(card))
            appendLine()
            appendLine("TAGS PICKED: $pickedText")
            appendLine()
            append(ask)
        }
        return try {
            val r = engine.router.call("tag_suggest", listOf(ChatMessage("system", system), ChatMessage("user", user)))
            val o = extractJsonObject(r.text) ?: return emptyList()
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
            out
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            emptyList()
        }
    }
}
