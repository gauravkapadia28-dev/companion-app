package com.companionapp.core

import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

enum class QuoteStatus { FULL, SAFE_EXCERPT, EXCLUDED_LOCAL, WORD_LIMITED, DELETED, MISSING }

data class HydratedMessage(
    val id: Long,
    val role: Role,
    val text: String,
    val localDate: String,
    val localTime: String,
    val zoneId: String,
    val dateApproximate: Boolean,
    val status: QuoteStatus,
)

data class HydratedQuote(
    val targetId: Long,
    val status: QuoteStatus,
    val target: HydratedMessage?,
    val surrounding: List<HydratedMessage> = emptyList(),
    val followUps: List<HydratedMessage> = emptyList(),
    val competingFollowUps: List<HydratedMessage> = emptyList(),
    val isWordLimited: Boolean = false,
    val hasCancellation: Boolean = false,
    val hasMove: Boolean = false,
) {
    val verbatimToken: String get() = "[[QUOTE:m$targetId]]"

    fun toPromptBlock(companionName: String, userName: String): String {
        fun who(m: HydratedMessage): String = when (m.role) {
            Role.USER -> userName
            Role.COMPANION -> companionName
            Role.SYSTEM -> "System"
        }

        fun stamp(m: HydratedMessage): String =
            "${m.localDate} ${m.localTime} (${m.zoneId}${if (m.dateApproximate) ", date approximate" else ""})"

        fun line(m: HydratedMessage): String = "${who(m)} [${stamp(m)}]: ${m.text}"

        val lines = mutableListOf<String>()
        lines += "Quoted message #$targetId:"
        val t = target
        when (status) {
            QuoteStatus.MISSING -> lines += "[The quoted message is not available.]"
            QuoteStatus.DELETED -> lines += "[The quoted message was deleted.]"
            QuoteStatus.EXCLUDED_LOCAL -> lines += if (t == null) {
                "[Original message hidden: forgotten on purpose]"
            } else {
                line(t)
            }
            QuoteStatus.WORD_LIMITED -> lines += if (t == null) {
                "[Quoted message limited by the companion's word limits.]"
            } else {
                "${who(t)} [${stamp(t)}]: [Original message not quoted: it contains a word the companion never uses.]"
            }
            else -> if (t == null) {
                lines += "[The quoted message is not available.]"
            } else {
                val excerpt = if (status == QuoteStatus.SAFE_EXCERPT) " (safe excerpt)" else ""
                lines += "${who(t)} [${stamp(t)}]$excerpt: ${t.text}"
                lines += "Use $verbatimToken where these exact words should appear."
            }
        }

        if (surrounding.isNotEmpty()) {
            lines += "Messages around the quoted message:"
            surrounding.forEach { lines += "- ${line(it)}" }
        }
        if (followUps.isNotEmpty()) {
            lines += "Later messages linked to the quoted message:"
            followUps.forEach { lines += "- ${line(it)}" }
        }
        if (competingFollowUps.isNotEmpty()) {
            lines += "Linked messages that may be about a different person or trip (not merged):"
            competingFollowUps.forEach { lines += "- ${line(it)}" }
        }
        if (isWordLimited) {
            lines += "The quoted message contains a word the companion never uses and must not be quoted verbatim."
        }
        if (hasCancellation) lines += "A later linked message cancels what the quoted message was about."
        if (hasMove) lines += "A later linked message moves or reschedules what the quoted message was about."
        return lines.joinToString("\n")
    }

    fun toBudgetBlock(): BudgetBlock = BudgetBlock(
        id = "quote:$targetId",
        slot = "quote",
        priority = 0,
        text = toPromptBlock("Companion", "User"),
        atomic = true,
    )
}

class QuoteHydrator(
    private val store: Store,
    private val clock: Clock,
    private val surroundTurns: () -> Int = { 2 },
) {
    fun hydrate(targetId: Long, card: CharacterCard, guard: ExclusionGuard, now: Long): HydratedQuote {
        val msg = store.message(targetId)
        if (msg == null) return HydratedQuote(targetId, QuoteStatus.MISSING, null)
        if (msg.deletedAt != null) return HydratedQuote(targetId, QuoteStatus.DELETED, null)
        if (!msg.visibleAt(now)) return HydratedQuote(targetId, QuoteStatus.MISSING, null)

        val usable = guard.usable(msg.text)
        val wordLimited = hasNeverWord(card, msg.text)
        if (usable == null) {
            val hidden = hydrateMessage(msg, HIDDEN_ORIGINAL, QuoteStatus.EXCLUDED_LOCAL)
            return HydratedQuote(
                targetId = targetId,
                status = QuoteStatus.EXCLUDED_LOCAL,
                target = hidden,
                isWordLimited = wordLimited,
            )
        }

        val status = when {
            wordLimited -> QuoteStatus.WORD_LIMITED
            usable != msg.text -> QuoteStatus.SAFE_EXCERPT
            else -> QuoteStatus.FULL
        }
        val target = hydrateMessage(msg, usable, status)
        val surrounding = surroundingFor(msg, guard, card, now)

        val explicitIds = explicitReplyIds(targetId)
        val indexedIds = indexedFollowUpIds(msg, target).filter { it > targetId }
        val candidateIds = LinkedHashSet<Long>().apply {
            addAll(explicitIds)
            addAll(indexedIds)
        }

        val index = store.index()
        val targetPersons = personEntities(index, targetId)
        val merged = mutableListOf<Pair<Message, HydratedMessage>>()
        val competing = mutableListOf<Pair<Message, HydratedMessage>>()
        for (id in candidateIds) {
            if (id == targetId) continue
            val m = store.message(id) ?: continue
            if (m.deletedAt != null || !m.visibleAt(now)) continue
            if (m.role == Role.SYSTEM || m.kind == Message.KIND_NOTICE) continue
            val h = hydrateSafe(m, guard, card) ?: continue
            val candidatePersons = personEntities(index, id)
            val ambiguous = targetPersons.second || candidatePersons.second
            if (candidatePersons.first == targetPersons.first && !ambiguous) {
                merged += m to h
            } else {
                competing += m to h
            }
        }

        val order = compareBy<Pair<Message, HydratedMessage>>({ it.first.deliverAt }, { it.first.id })
        merged.sortWith(order)
        competing.sortWith(order)

        val followUps = merged.map { it.second }
        val hasCancellation = merged.any { (m, h) ->
            hasTag(index, m.id, ACTION_CANCELLATION) || CANCEL_WORDING.containsMatchIn(h.text)
        }
        val hasMove = merged.any { (m, h) ->
            hasTag(index, m.id, ACTION_MOVED) || MOVE_WORDING.containsMatchIn(h.text)
        }

        return HydratedQuote(
            targetId = targetId,
            status = status,
            target = target,
            surrounding = surrounding,
            followUps = followUps,
            competingFollowUps = competing.map { it.second },
            isWordLimited = wordLimited,
            hasCancellation = hasCancellation,
            hasMove = hasMove,
        )
    }

    fun injectVerbatimQuotes(
        bubbles: List<String>,
        quotes: Map<Long, HydratedQuote>,
        card: CharacterCard,
        guard: ExclusionGuard,
    ): List<String> = bubbles.map { bubble ->
        if (!bubble.contains("[[QUOTE:", ignoreCase = true)) {
            bubble
        } else {
            QUOTE_TOKEN.replace(bubble) { match ->
                val id = match.groupValues[1].toLongOrNull() ?: return@replace match.value
                val quote = quotes[id] ?: return@replace match.value
                val target = quote.target ?: return@replace match.value
                if (quote.status != QuoteStatus.FULL && quote.status != QuoteStatus.SAFE_EXCERPT) {
                    return@replace match.value
                }
                if (quote.isWordLimited) return@replace match.value
                val safe = guard.usable(target.text) ?: return@replace match.value
                if (hasNeverWord(card, safe)) return@replace match.value
                wrapQuoted(safe)
            }
        }
    }

    private fun surroundingFor(
        msg: Message,
        guard: ExclusionGuard,
        card: CharacterCard,
        now: Long,
    ): List<HydratedMessage> {
        val turns = surroundTurns().coerceAtLeast(0)
        val candidates = if (msg.episodeId != null) {
            val ep = store.index().episode(msg.episodeId)
            if (ep == null) emptyList() else store.messagesBetween(ep.startAt, ep.endAt + 1)
        } else {
            store.messagesByIds((((msg.id - 15).coerceAtLeast(1L))..(msg.id + 15)).toList())
        }
        val eligible = candidates
            .filter {
                it.deletedAt == null && it.visibleAt(now) &&
                    it.role != Role.SYSTEM && it.kind != Message.KIND_NOTICE &&
                    it.id != msg.id
            }
            .sortedWith(MESSAGE_ORDER)

        val before = eligible.filter { MESSAGE_ORDER.compare(it, msg) < 0 }.takeLast(turns)
        val after = eligible.filter { MESSAGE_ORDER.compare(it, msg) > 0 }.take(turns)
        return (before + after).mapNotNull { hydrateSafe(it, guard, card) }
    }

    private fun explicitReplyIds(targetId: Long): List<Long> {
        val out = mutableListOf<Long>()
        for ((key, json) in store.records(Reactions.K_REPLY)) {
            val to = runCatching {
                lenientJson.parseToJsonElement(json).jsonObject["to"]!!.jsonPrimitive.long
            }.getOrNull() ?: continue
            if (to != targetId) continue
            val id = key.toLongOrNull() ?: continue
            if (id != targetId) out += id
        }
        return out
    }

    private fun indexedFollowUpIds(msg: Message, target: HydratedMessage): List<Long> {
        val index = store.index()
        val dates = LinkedHashSet<String>().apply {
            addAll(index.temporalForItem(IndexItemType.MSG, msg.id).map { it.resolvedDate })
            if (!target.dateApproximate) add(target.localDate)
        }
        val entities = index.entitiesForItem(IndexItemType.MSG, msg.id)
            .map { it.entityKind to it.entityId }
            .filter { it.second.isNotBlank() }
            .distinct()
        if (dates.isEmpty() || entities.isEmpty()) return emptyList()

        fun ids(found: List<Pair<String, Long>>): Set<Long> =
            found.asSequence().filter { it.first == IndexItemType.MSG }.map { it.second }.toSet()

        val byDates = ids(index.itemsByDates(dates, IndexItemType.MSG))
        if (byDates.isEmpty()) return emptyList()
        val byEntities = ids(index.itemsByEntities(entities, IndexItemType.MSG))
        if (byEntities.isEmpty()) return emptyList()
        val byTags = ids(index.itemsByTags(ACTION_TAGS, IndexItemType.MSG))
        if (byTags.isEmpty()) return emptyList()
        return (byDates intersect byEntities intersect byTags).toList()
    }

    private fun personEntities(index: StoreIndex, messageId: Long): Pair<Set<String>, Boolean> {
        val list = index.entitiesForItem(IndexItemType.MSG, messageId)
            .filter { it.entityKind == "person" && it.entityId.isNotBlank() }
        return list.map { it.entityId }.toSet() to list.any { it.ambiguous }
    }

    private fun hasTag(index: StoreIndex, messageId: Long, tag: String): Boolean =
        index.tagsForItem(IndexItemType.MSG, messageId).any { it.tag.equals(tag, ignoreCase = true) }

    private fun hydrateSafe(m: Message, guard: ExclusionGuard, card: CharacterCard): HydratedMessage? {
        val usable = guard.usable(m.text) ?: return null
        val status = when {
            hasNeverWord(card, usable) -> QuoteStatus.WORD_LIMITED
            usable != m.text -> QuoteStatus.SAFE_EXCERPT
            else -> QuoteStatus.FULL
        }
        return hydrateMessage(m, usable, status)
    }

    private fun hydrateMessage(m: Message, text: String, status: QuoteStatus): HydratedMessage {
        val at = if (m.role == Role.USER) m.createdAt else m.deliverAt
        val zoneIdText = m.zoneId?.takeIf { it.isNotBlank() } ?: clock.zone().id
        val zone = runCatching { ZoneId.of(zoneIdText) }.getOrElse { clock.zone() }
        val zdt = Instant.ofEpochMilli(at).atZone(zone)
        val localDate = m.localDate?.takeIf { it.isNotBlank() } ?: zdt.toLocalDate().toString()
        val localTime = zdt.toLocalTime().format(TIME_FORMAT)
        return HydratedMessage(
            id = m.id,
            role = m.role,
            text = text,
            localDate = localDate,
            localTime = localTime,
            zoneId = zoneIdText,
            dateApproximate = m.localDate.isNullOrBlank(),
            status = status,
        )
    }

    private fun hasNeverWord(card: CharacterCard, text: String): Boolean =
        card.neverWords.lines()
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .any { text.contains(it, ignoreCase = true) }

    private fun wrapQuoted(text: String): String {
        val trimmed = text.trim()
        val already = (trimmed.length >= 2 && trimmed.startsWith("\"") && trimmed.endsWith("\"")) ||
            (trimmed.length >= 2 && trimmed.startsWith("“") && trimmed.endsWith("”"))
        return if (already) trimmed else "\"$trimmed\""
    }

    private companion object {
        const val HIDDEN_ORIGINAL = "[Original message hidden: forgotten on purpose]"
        const val ACTION_CANCELLATION = "act:cancellation"
        const val ACTION_MOVED = "act:moved"
        val ACTION_TAGS = setOf(ACTION_CANCELLATION, ACTION_MOVED, "act:correction", "act:agreement")

        val QUOTE_TOKEN = Regex("""\[\[QUOTE:m(\d+)]]""", RegexOption.IGNORE_CASE)
        val MESSAGE_ORDER = compareBy<Message>({ it.deliverAt }, { it.id })
        val TIME_FORMAT: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm", Locale.ENGLISH)

        val CANCEL_WORDING = Regex(
            """\b(?:cancel(?:s|led|ed|ing|lation)?|call(?:ed|ing)?\s+off|withdraw(?:n|ing)?|scrap(?:ped|ping)?|no\s+longer|not\s+happening|abort(?:ed|ing)?)\b""",
            RegexOption.IGNORE_CASE,
        )
        val MOVE_WORDING = Regex(
            """\b(?:mov(?:e|ed|ing)|reschedul(?:e|ed|ing)|postpon(?:e|ed|ing)|shift(?:ed|ing)?|(?:new|different)\s+(?:time|date|day))\b""",
            RegexOption.IGNORE_CASE,
        )
    }
}
