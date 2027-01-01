package com.companionapp.core

import kotlinx.coroutines.CancellationException
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * Smart suggestions for the Their life screens (step 21). Both use the one suggest context (step 9), return
 * nothing on bad or missing JSON, and pass a cap reached on for the screen to show.
 */

/**
 * People the character's own fields already mention who are not on their list of people yet. Each comes
 * back with a blank id, ready for the screen to save with the store's own new id once the person keeps it.
 */
suspend fun CompanionEngine.suggestPeople(limit: Int = 4): List<CastMember> =
    when (val res = suggestPeopleResult(limit)) {
        is SuggestResult.Ok -> res.value
        is SuggestResult.CapReached -> throw CapReachedException(router.spentToday(), res.capUsd)
        is SuggestResult.NoProvider -> throw NoProviderException(JobRoles.roleOf("people_suggest"), res.message)
        is SuggestResult.Failed, is SuggestResult.Empty -> emptyList()
    }

suspend fun CompanionEngine.suggestPeopleResult(limit: Int = 4): SuggestResult<List<CastMember>> {
    val card = character()
    val peopleKeys = listOf("family", "friends", "biography", "work")
    if (listOf(card.family, card.friends, card.biography, card.work).all { it.isBlank() } &&
        peopleKeys.all { card.picks[it].orEmpty().isEmpty() }
    ) return SuggestResult.Empty("Add someone's name in Family, Friends, or Bio first — or tap Add someone.")
    val system = fill(behaviour().prompt("people_suggest_system"), mapOf("name" to name(card), "user" to userName(card)))
    val existing = runCatching { life.records.people() }.getOrDefault(emptyList())
    val known = existing.toMutableList()
    val user = buildString {
        appendLine("THE CARD")
        appendLine(suggestContext(card))
        appendLine()
        appendLine("PEOPLE ALREADY ON THEIR LIST: " + existing.joinToString("; ") {
            it.name + if (it.relation.isBlank()) "" else " (${it.relation})"
        }.ifBlank { "(none)" })
        append("Suggest up to $limit people who belong on the list but are not on it yet.")
    }
    return try {
        val r = router.call("people_suggest", listOf(ChatMessage("system", system), ChatMessage("user", user)))
        val obj = extractJsonObject(r.text)
            ?: return SuggestResult.Failed(SuggestErrors.PARSE_MESSAGE, "bad_json")
        val arr = obj.get("people") as? JsonArray ?: return SuggestResult.Ok(emptyList())
        val out = mutableListOf<CastMember>()
        for (el in arr) {
            val o = el as? JsonObject ?: continue
            fun s(k: String) = (o[k] as? JsonPrimitive)?.takeIf { p -> p.isString }?.content?.trim().orEmpty()
            val n = s("name").take(60)
            val relation = s("relation").take(60)
            if (n.isEmpty() || known.any { People.soundsLike(it, n, relation) }) continue
            out += CastMember(id = "", name = n, relation = relation, traits = s("traits").take(200), notes = s("notes").take(300)).also { known += it }
            if (out.size >= limit) break
        }
        SuggestResult.Ok(out)
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        SuggestErrors.fromException(e)
    }
}

/** Storylines that could be going on in their life now, drawn from the same suggest context. */
suspend fun CompanionEngine.suggestStorylines(limit: Int = 3): List<Storyline> =
    when (val res = suggestStorylinesResult(limit)) {
        is SuggestResult.Ok -> res.value
        is SuggestResult.CapReached -> throw CapReachedException(router.spentToday(), res.capUsd)
        is SuggestResult.NoProvider -> throw NoProviderException(JobRoles.roleOf("storyline_suggest"), res.message)
        is SuggestResult.Failed, is SuggestResult.Empty -> emptyList()
    }

suspend fun CompanionEngine.suggestStorylinesResult(limit: Int = 3): SuggestResult<List<Storyline>> {
    val card = character()
    val system = fill(behaviour().prompt("storyline_suggest_system"), mapOf("name" to name(card), "user" to userName(card)))
    val existing = runCatching { life.records.storylines().filter { it.active }.map { it.title } }.getOrDefault(emptyList())
    val seen = existing.map { it.trim().lowercase() }.toMutableSet()
    val user = buildString {
        appendLine("THE CARD")
        appendLine(suggestContext(card))
        appendLine()
        appendLine("STORYLINES ALREADY GOING ON: " + existing.joinToString("; ").ifBlank { "(none)" })
        append("Suggest up to $limit storylines that could be going on now.")
    }
    return try {
        val r = router.call("storyline_suggest", listOf(ChatMessage("system", system), ChatMessage("user", user)))
        val obj = extractJsonObject(r.text)
            ?: return SuggestResult.Failed(SuggestErrors.PARSE_MESSAGE, "bad_json")
        val arr = obj.get("storylines") as? JsonArray ?: return SuggestResult.Ok(emptyList())
        val today = life.dateOf(clock.now())
        val out = mutableListOf<Storyline>()
        for (el in arr) {
            val o = el as? JsonObject ?: continue
            fun s(k: String) = (o[k] as? JsonPrimitive)?.takeIf { p -> p.isString }?.content?.trim().orEmpty()
            val title = s("title").take(80)
            if (title.isEmpty() || !seen.add(title.lowercase())) continue
            val kind = s("kind").lowercase().takeIf { it in STORY_KINDS } ?: "other"
            val steps = if (s("starts").isBlank()) emptyList() else listOf(StoryStep(today.toString(), 0, s("starts").take(200)))
            out += Storyline(id = "", title = title, who = s("who").ifBlank { "self" }.take(40), kind = kind,
                nextStepOn = today.plusDays(3).toString(), steps = steps)
            if (out.size >= limit) break
        }
        SuggestResult.Ok(out)
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        SuggestErrors.fromException(e)
    }
}

private val STORY_KINDS = setOf("work", "friend", "family", "hobby", "home", "health", "other")
