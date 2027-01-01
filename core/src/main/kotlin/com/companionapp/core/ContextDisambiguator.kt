package com.companionapp.core

import kotlinx.coroutines.CancellationException
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonPrimitive
import java.util.Locale

data class DisambiguationCandidate(
    val internalId: String,
    val kind: String,        // "episode" | "memory" | "profile_fact"
    val score: Double,
    val relativeAge: String,
    val topicCategories: List<String>,
    val companionRole: String, // "solo" | "with_family_or_friend" | "with_user" | "unknown"
    val statusFlags: List<String>,
    val replyLinked: Boolean,
    val rawPlaceKeys: Set<String> = emptySet(), // NEVER sent; mapped to "same_place_A"
    val rawPersonIds: Set<String> = emptySet(), // NEVER sent; mapped to "same_person_1"
)

data class DisambiguationResult(
    val selectedIds: List<String>,
    val ambiguous: Boolean,
    val askClarify: Boolean,
    val usedModel: Boolean,
    val reason: String,
)

class ContextDisambiguator(
    private val router: Router,
    private val triggerRatio: () -> Double = { 1.6 },
    private val maxCandidates: () -> Int = { 8 },
) {
    fun shouldInvoke(candidates: List<DisambiguationCandidate>, exactQuoteTarget: Boolean): Boolean {
        if (candidates.size < 2) return false
        if (exactQuoteTarget && candidates.count { it.replyLinked } == 1) return false
        val sorted = candidates.sortedByDescending { it.score }
        val s1 = sorted[0].score
        val s2 = sorted[1].score
        return s1 / s2.coerceAtLeast(1e-6) < triggerRatio()
    }

    fun buildMessages(
        queryCategories: List<String>,
        candidates: List<DisambiguationCandidate>,
    ): Pair<List<ChatMessage>, Map<String, String>> {
        val sorted = candidates
            .sortedByDescending { it.score }
            .take(maxCandidates().coerceAtLeast(0))

        val idMap = linkedMapOf<String, String>()
        val placeMap = linkedMapOf<String, String>()
        val personMap = linkedMapOf<String, String>()

        sorted.forEachIndexed { index, candidate ->
            idMap["C${index + 1}"] = candidate.internalId
            candidate.rawPlaceKeys.forEach { key ->
                if (key !in placeMap) placeMap[key] = "same_place_${letterLabel(placeMap.size)}"
            }
            candidate.rawPersonIds.forEach { key ->
                if (key !in personMap) personMap[key] = "same_person_${personMap.size + 1}"
            }
        }

        val system = "You help choose which earlier context items a companion should keep in mind for one reply. " +
            "Reply with only a JSON object: {\"selected\":[\"<id>\"],\"ambiguous\":false,\"ask_clarify\":false}. " +
            "Use only the candidate ids listed. Never invent facts and never write the reply."

        val categories = cleanList(queryCategories).ifEmpty { listOf("general") }
        val user = buildString {
            appendLine("TOPIC CATEGORIES: " + categories.joinToString(", "))
            appendLine("CANDIDATES:")
            sorted.forEachIndexed { index, candidate ->
                val id = "C${index + 1}"
                val kind = safeKind(candidate.kind)
                val age = cleanLabel(candidate.relativeAge)
                val topics = cleanList(candidate.topicCategories)
                val role = safeRole(candidate.companionRole)
                val flags = cleanList(candidate.statusFlags)
                val places = candidate.rawPlaceKeys.mapNotNull { placeMap[it] }.distinct()
                val people = candidate.rawPersonIds.mapNotNull { personMap[it] }.distinct()
                val score = String.format(Locale.US, "%.3f", candidate.score)
                append("- $id | kind=$kind | score=$score | age=${age.ifEmpty { "unknown" }}")
                append(" | companion=$role")
                append(" | topics=${topics.joinToString(", ").ifEmpty { "none" }}")
                append(" | status=${flags.joinToString(", ").ifEmpty { "none" }}")
                append(" | reply_linked=${candidate.replyLinked}")
                append(" | place=${places.joinToString(", ").ifEmpty { "none" }}")
                appendLine(" | people=${people.joinToString(", ").ifEmpty { "none" }}")
            }
            append("Choose which candidates to keep for the reply. Reply with JSON only.")
        }
        return listOf(ChatMessage("system", system), ChatMessage("user", user)) to idMap
    }

    suspend fun disambiguate(
        queryCategories: List<String>,
        candidates: List<DisambiguationCandidate>,
        exactQuoteTarget: Boolean,
    ): DisambiguationResult {
        if (candidates.isEmpty()) {
            return DisambiguationResult(emptyList(), ambiguous = false, askClarify = false, usedModel = false, reason = "disambiguated")
        }
        val sorted = candidates.sortedByDescending { it.score }
        if (!shouldInvoke(candidates, exactQuoteTarget)) {
            val local = when {
                candidates.size < 2 -> candidates.map { it.internalId }
                exactQuoteTarget && candidates.count { it.replyLinked } == 1 ->
                    candidates.filter { it.replyLinked }.map { it.internalId }
                else -> listOf(sorted.first().internalId)
            }
            return DisambiguationResult(
                selectedIds = preserveReplyLinked(local, sorted),
                ambiguous = false,
                askClarify = false,
                usedModel = false,
                reason = "disambiguated",
            )
        }

        val (messages, idMap) = buildMessages(queryCategories, candidates)
        val raw = try {
            router.call("context_select", messages).text
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            return fallback(sorted)
        }

        val obj = extractJsonObject(raw) ?: return fallback(sorted)
        val selectedArray = obj["selected"] as? JsonArray ?: return fallback(sorted)
        val selectedIds = selectedArray.mapNotNull { element ->
            (element as? JsonPrimitive)?.takeIf { it.isString }?.content?.trim()?.takeIf { it.isNotEmpty() }
        }.mapNotNull { idMap[it] }.distinct()
        val ambiguous = jsonBool(obj["ambiguous"]) ?: false
        val askClarify = jsonBool(obj["ask_clarify"]) ?: false
        val selected = preserveReplyLinked(selectedIds, sorted)
        if (selectedIds.isEmpty() && selected.isEmpty()) return fallback(sorted)
        return DisambiguationResult(
            selectedIds = selected,
            ambiguous = ambiguous,
            askClarify = askClarify,
            usedModel = true,
            reason = if (ambiguous || askClarify) "ambiguous" else "disambiguated",
        )
    }

    private fun fallback(sorted: List<DisambiguationCandidate>): DisambiguationResult {
        val top = sorted.take(maxCandidates().coerceAtLeast(1)).map { it.internalId }
        return DisambiguationResult(
            selectedIds = preserveReplyLinked(top, sorted),
            ambiguous = true,
            askClarify = true,
            usedModel = false,
            reason = "fallback",
        )
    }

    private fun preserveReplyLinked(selected: List<String>, sorted: List<DisambiguationCandidate>): List<String> {
        val out = selected.distinct().toMutableList()
        for (candidate in sorted) {
            if (candidate.replyLinked && candidate.internalId !in out) out += candidate.internalId
        }
        return out
    }

    private fun safeKind(value: String): String = when (value.trim()) {
        "episode", "memory", "profile_fact" -> value.trim()
        else -> "unknown"
    }

    private fun safeRole(value: String): String = when (value.trim()) {
        "solo", "with_family_or_friend", "with_user", "unknown" -> value.trim()
        else -> "unknown"
    }

    private fun cleanList(values: List<String>): List<String> =
        values.map { cleanLabel(it) }.filter { it.isNotEmpty() }.distinct().take(12)

    private fun cleanLabel(raw: String): String =
        Privacy.scrubContact(raw.replace(Regex("[\\r\\n\\t]+"), " "))
            .replace(Regex("\\s+"), " ")
            .trim()
            .take(48)

    private fun letterLabel(index: Int): String {
        var n = index
        val out = StringBuilder()
        do {
            out.insert(0, ('A'.code + (n % 26)).toChar())
            n = n / 26 - 1
        } while (n >= 0)
        return out.toString()
    }

    private fun jsonBool(element: JsonElement?): Boolean? {
        val primitive = element as? JsonPrimitive ?: return null
        return primitive.content.trim().lowercase().toBooleanStrictOrNull()
    }
}
