package com.companionapp.core

import kotlinx.coroutines.CancellationException
import java.time.LocalDate
import java.time.temporal.ChronoUnit

data class AssembledReadContext(
    val recentHistory: List<Message>,
    val hydratedQuotes: List<HydratedQuote>,
    val episodeHints: List<String>,
    val tokensUsed: Int,
)

data class AssembledComposeContext(
    val selection: ContextSelection?,
    val recentTurns: List<Message>,
    val hydratedQuotes: Map<Long, HydratedQuote>,
    val retrievedEpisodesText: String,
    val interactionPrefsText: String,
    val memories: List<Recalled>,
    val memoriesText: String,
    val feelingsLine: String,
    val clarifyHint: String,
    val exchangeMap: Map<Int, Long>,
    val provenance: ExchangeProvenance,
)

class ContextAssembler(
    private val engine: CompanionEngine,
    private val cfg: () -> ContextConfig,
) {
    private data class EpisodeContext(
        val episode: ConversationEpisode,
        val members: List<Message>,
        val visibleMembers: List<Message>,
        val score: Double,
    )

    fun assembleForRead(card: CharacterCard, incoming: List<Message>, now: Long): AssembledReadContext {
        val budgets = cfg().forPreset(engine.settings().contextPreset)
        val guard = Exclusions.guard(engine.store)
        val hydrator = QuoteHydrator(engine.store, engine.clock) { cfg().quoteSurroundTurns }
        val hydratedQuotes = quoteTargetIds(incoming).map { targetId ->
            hydrator.hydrate(targetId, card, guard, now)
        }
        val quoteTokens = hydratedQuotes.sumOf { it.toBudgetBlock().tokens }

        val incomingIds = incoming.map { it.id }.toSet()
        val visibleHistory = engine.store.recentMessages(Int.MAX_VALUE)
            .filter {
                it.visibleAt(now) && it.kind != Message.KIND_NOTICE &&
                    it.role != Role.SYSTEM && it.id !in incomingIds
            }
            .mapNotNull { safeMessage(it, guard) }

        val query = incoming.joinToString(" ") { engine.shownText(it) }
        val hints = if (query.isBlank()) emptyList() else {
            episodeContexts(query, now, emptySet(), emptySet())
                .take(3)
                .mapNotNull { episodeHint(it, guard) }
        }
        val hintTokens = hints.sumOf { TokenEstimator.estimate(it) }

        val historyBudget = (budgets.readBudget - quoteTokens - hintTokens).coerceAtLeast(0)
        val recentHistory = trimRecent(visibleHistory, historyBudget, budgets.recentMinTurns)
        val historyTokens = recentHistory.sumOf { TokenEstimator.estimate(it.text) }

        return AssembledReadContext(
            recentHistory = recentHistory,
            hydratedQuotes = hydratedQuotes,
            episodeHints = hints,
            tokensUsed = historyTokens + quoteTokens + hintTokens,
        )
    }

    suspend fun assembleForCompose(
        card: CharacterCard,
        read: ReadResult,
        incoming: List<Message>,
        exchangeId: Long,
        now: Long,
        hardPromptTokens: Int,
        lifeText: String,
        samplesText: String,
        findsText: String,
        sharedText: String,
        crisis: Boolean,
        historicalQuery: Boolean = false,
    ): AssembledComposeContext {
        val budgets = cfg().forPreset(engine.settings().contextPreset)
        val guard = Exclusions.guard(engine.store)
        val hydrator = QuoteHydrator(engine.store, engine.clock) { cfg().quoteSurroundTurns }
        val hydratedQuotes = LinkedHashMap<Long, HydratedQuote>()
        for (targetId in quoteTargetIds(incoming)) {
            hydratedQuotes[targetId] = hydrator.hydrate(targetId, card, guard, now)
        }

        val incomingIds = incoming.map { it.id }.toSet()
        val allVisibleRecent = engine.store.recentMessages(Int.MAX_VALUE)
            .filter {
                it.visibleAt(now) && it.kind != Message.KIND_NOTICE &&
                    it.role != Role.SYSTEM && it.id !in incomingIds
            }
            .mapNotNull { safeMessage(it, guard) }
        val recentCap = maxOf(
            budgets.recentMaxTurns.coerceAtLeast(0),
            budgets.recentMinTurns.coerceAtLeast(0),
        ).let { if (it == 0) Int.MAX_VALUE else it }
        val recentCandidates = allVisibleRecent.takeLast(recentCap)

        val tagger = MessageTagger(engine.store, engine.clock)
        val cast = runCatching { engine.life.records.people() }.getOrDefault(emptyList())
        val signals = if (crisis) emptyList() else incoming.map { tagger.extract(it, card, cast, guard) }
        val queryTags = signals.flatMap { it.tags }.map { it.tag }.toSet()
        val queryEntities = signals.flatMap { it.entities }.map { it.entityKind to it.entityId }.toSet()
        val queryDates = signals.flatMap { it.temporal }.map { it.resolvedDate }.toSet()

        val query = listOf(
            read.query,
            read.topics.joinToString(" "),
            incoming.joinToString(" ") { engine.shownText(it) },
        ).filter { it.isNotBlank() }.joinToString(". ")
        val windowStartId = recentCandidates.firstOrNull()?.id ?: incoming.firstOrNull()?.id ?: 0L

        val recalled: List<Recalled> = if (crisis) emptyList() else try {
            engine.memory.recallFor(
                query = query,
                windowStartId = windowStartId,
                queryTags = queryTags,
                queryEntities = queryEntities,
                queryDates = queryDates,
                historicalQuery = historicalQuery,
            )
        } catch (e: CapReachedException) {
            throw e
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            e.rethrowIfCancellation()
            emptyList()
        }
        val safeMemories = recalled.mapNotNull { rec ->
            val line = guard.usable(rec.line) ?: return@mapNotNull null
            rec to line
        }

        val recentIds = recentCandidates.map { it.id }.toSet()
        val recentEpisodeIds = recentCandidates.mapNotNull { it.episodeId }.toSet()
        val retrieved = if (crisis) emptyList() else {
            episodeContexts(query, now, recentIds, recentEpisodeIds)
        }

        var disambiguation: DisambiguationResult? = null
        var selectedEpisodes = retrieved
        if (!crisis && retrieved.size >= 2) {
            val candidates = retrieved.map { episodeCandidate(it, hydratedQuotes, now) }
            val disambiguator = ContextDisambiguator(
                engine.router,
                { cfg().decisionTriggerRatio },
                { cfg().decisionMaxCandidates },
            )
            val hide = buildSet {
                addAll(Words.tokens(card.name))
                addAll(Words.tokens(card.userName))
                addAll(Words.tokens(card.city))
                cast.forEach { member ->
                    (listOf(member.name) + member.formerNames).forEach { addAll(Words.tokens(it)) }
                }
            }
            val categories = SelectiveContext.topicCategories(
                listOf(read.query) + read.topics + incoming.map { it.text },
                hide,
            ).ifEmpty {
                retrieved.flatMap { context -> candidateTopicCategories(context) }.distinct()
            }
            val result = disambiguator.disambiguate(categories, candidates, hydratedQuotes.isNotEmpty())
            disambiguation = result
            if (result.selectedIds.isNotEmpty()) {
                val selectedIds = result.selectedIds.toSet()
                val filtered = retrieved.filter { "ep:${it.episode.id}" in selectedIds }
                if (filtered.isNotEmpty()) selectedEpisodes = filtered
            }
        }

        val episodeTexts = LinkedHashMap<Long, String>()
        for (context in selectedEpisodes) {
            val text = episodeBlock(context, card, guard) ?: continue
            if (text.isNotBlank()) episodeTexts[context.episode.id] = text
        }

        val preferences = card.interactionPreferences.mapNotNull { raw ->
            val trimmed = raw.trim()
            if (trimmed.isEmpty()) null else guard.usable(trimmed)?.trim()?.takeIf { it.isNotEmpty() }
        }.distinct()
        val interactionPrefsFormatted = if (preferences.isEmpty()) "" else {
            "Standing interaction preferences:\n" + preferences.joinToString("\n") { "- $it" }
        }

        val fc = engine.feelingsConfig()
        val feelingWords = engine.feelings.current(now).replyWords(fc).copy(
            baselineWarmth = fc.temperament.baselineWarmth,
            expressionMode = fc.expressionMode,
            copingStyles = fc.copingStyles,
            copingNote = fc.copingNote,
            repairStyleNote = if (engine.life.frictionNow(now) != null) fc.friction.repairStyleNote else "",
        )
        val feelingsLine = compactFeelingsLine(feelingWords, cfg().maxFeelingPulsesInPrompt)

        val blocks = mutableListOf<BudgetBlock>()
        for (message in recentCandidates.asReversed()) {
            val who = if (message.role == Role.USER) engine.userName(card) else engine.name(card)
            blocks += BudgetBlock(
                id = "recent:${message.id}",
                slot = "recent",
                priority = 1,
                text = "$who: ${message.text}",
            )
        }
        for (quote in hydratedQuotes.values) blocks += quote.toBudgetBlock()
        if (interactionPrefsFormatted.isNotBlank()) {
            blocks += BudgetBlock(
                id = "profile:interaction_preferences",
                slot = "profile",
                priority = 1,
                text = interactionPrefsFormatted,
            )
        }
        for ((episodeId, text) in episodeTexts) {
            blocks += BudgetBlock(
                id = "episode:$episodeId",
                slot = "retrieved",
                priority = 2,
                text = text,
            )
        }
        for ((index, entry) in safeMemories.withIndex()) {
            blocks += BudgetBlock(
                id = "memory:$index",
                slot = "memory",
                priority = 2,
                text = entry.second,
            )
        }
        addOptionalBlock(blocks, guard, "life:today", "life", 2, lifeText)
        addOptionalBlock(blocks, guard, "profile:samples", "profile", 3, samplesText)
        addOptionalBlock(blocks, guard, "fill:finds", "fill", 3, findsText)
        addOptionalBlock(blocks, guard, "fill:shared", "fill", 3, sharedText)

        val packed = BudgetPacker.pack(blocks, hardPromptTokens.coerceAtLeast(0), budgets)
        val packedIds = packed.blocks.map { it.id }.toSet()
        val recentTurns = recentCandidates.filter { "recent:${it.id}" in packedIds }
        val retrievedEpisodesText = packed.blocks
            .filter { it.slot == "retrieved" }
            .joinToString("\n") { it.text }
        val keptEpisodeIds = packed.blocks
            .filter { it.slot == "retrieved" && it.id.startsWith("episode:") }
            .mapNotNull { it.id.removePrefix("episode:").toLongOrNull() }
            .toSet()
        val retrievedMsgIds = selectedEpisodes
            .filter { it.episode.id in keptEpisodeIds }
            .flatMap { context -> context.visibleMembers.map { it.id } }
            .distinct()
        val keptMemories = safeMemories.filterIndexed { index, _ -> "memory:$index" in packedIds }
        val memoriesText = packed.blocks
            .filter { it.slot == "memory" }
            .joinToString("\n") { it.text }
        val keptMemoriesResolved = keptMemories.map { it.first }
        val interactionPrefsText = packed.blocks
            .firstOrNull { it.id == "profile:interaction_preferences" }
            ?.text
            ?: ""

        val disamb = disambiguation
        val clarifyReason = if (disamb != null && (disamb.askClarify || disamb.ambiguous)) {
            disamb.reason
        } else ""
        val clarifyHint = when {
            disamb == null -> ""
            disamb.askClarify ->
                "More than one earlier conversation could fit (${disamb.reason}). " +
                    "Ask which one they mean before relying on details."
            disamb.ambiguous ->
                "Earlier conversations may be mixed up (${disamb.reason}). " +
                    "Keep them separate and clarify if it matters."
            else -> ""
        }

        val exchangeMap = (recentTurns + incoming)
            .filter { it.role != Role.SYSTEM }
            .mapIndexed { index, message -> (index + 1) to message.id }
            .toMap()

        val selection = if (engine.settings().selectiveContext) {
            engine.selectiveContext(card, read, incoming, recentCandidates)
        } else null

        val provenance = ExchangeProvenance(
            exchangeId = exchangeId,
            createdAt = now,
            contextMode = selection?.mode ?: if (crisis) "crisis" else "full",
            tokenBudget = budgets.totalBudget,
            tokensUsed = packed.tokensUsed,
            quotedMsgIds = hydratedQuotes.keys.toList(),
            retrievedMsgIds = retrievedMsgIds,
            memoryRefs = keptMemoriesResolved.mapNotNull { rec ->
                rec.memory?.let { memory ->
                    MemoryRefRecord(
                        id = memory.id,
                        version = memory.version,
                        recollection = rec.recollection.name,
                        score = rec.score,
                    )
                }
            },
            summaryIds = keptMemoriesResolved.mapNotNull { it.summary?.id },
            profileFactIds = selection?.included ?: emptyList(),
            lifeDates = emptyList(),
            disambiguated = disamb != null,
            clarifyReason = clarifyReason,
        )
        engine.store.index().saveProvenance(provenance)

        return AssembledComposeContext(
            selection = selection,
            recentTurns = recentTurns,
            hydratedQuotes = hydratedQuotes,
            retrievedEpisodesText = retrievedEpisodesText,
            interactionPrefsText = interactionPrefsText,
            memories = keptMemoriesResolved,
            memoriesText = memoriesText,
            feelingsLine = feelingsLine,
            clarifyHint = clarifyHint,
            exchangeMap = exchangeMap,
            provenance = provenance,
        )
    }

    fun compactFeelingsLine(feelings: FeelingWords, maxPulses: Int): String =
        feelings.copy(emotions = feelings.emotions.take(maxPulses.coerceAtLeast(0))).promptLine()

    private fun quoteTargetIds(incoming: List<Message>): List<Long> {
        val ids = LinkedHashSet<Long>()
        for (message in incoming) {
            engine.reactions.replyTo(message.id)?.let { ids += it }
        }
        return ids.toList()
    }

    private fun safeMessage(message: Message, guard: ExclusionGuard): Message? {
        if (message.text.isBlank()) return message
        val safe = guard.usable(message.text) ?: return null
        return if (safe == message.text) message else message.copy(text = safe)
    }

    private fun trimRecent(history: List<Message>, budget: Int, minTurns: Int): List<Message> {
        if (history.isEmpty()) return emptyList()
        val keep = ArrayList<Message>()
        var used = 0
        val minimum = minTurns.coerceAtLeast(0)
        for (message in history.asReversed()) {
            val tokens = TokenEstimator.estimate(message.text)
            if (keep.size < minimum || used + tokens <= budget) {
                keep += message
                used += tokens
            } else {
                break
            }
        }
        keep.reverse()
        return keep
    }

    private fun episodeContexts(
        query: String,
        now: Long,
        excludeMessageIds: Set<Long>,
        excludeEpisodeIds: Set<Long>,
    ): List<EpisodeContext> {
        val queryTokens = Words.tokens(query).toSet()
        if (queryTokens.isEmpty()) return emptyList()
        val queryCategories = SelectiveContext.topicCategories(listOf(query), emptySet()).toSet()
        val queryLower = query.lowercase()
        val index = engine.store.index()
        val allMessages = engine.store.recentMessages(Int.MAX_VALUE).filter { it.deletedAt == null }
        val byEpisode = allMessages.filter { it.episodeId != null }.groupBy { it.episodeId!! }
        val out = mutableListOf<EpisodeContext>()

        for (episode in index.episodes(500)) {
            if (episode.id in excludeEpisodeIds) continue
            if (episode.startAt > now) continue
            val members = byEpisode[episode.id] ?: if (episode.endAt < episode.startAt) emptyList() else {
                allMessages.filter { message ->
                    (message.episodeId == null || message.episodeId == episode.id) &&
                        eventTime(message) in episode.startAt..episode.endAt
                }
            }
            val sorted = members.distinctBy { it.id }
                .sortedWith(compareBy<Message>({ it.deliverAt }, { it.id }))
            val visible = sorted.filter {
                it.visibleAt(now) && it.role != Role.SYSTEM && it.kind != Message.KIND_NOTICE
            }
            if (sorted.isNotEmpty() && visible.isEmpty()) continue
            if (visible.isEmpty()) {
                if (episode.endAt > now) continue
                if (episode.messageCount > 0) continue
                val anchor = listOf(episode.startMsgId, episode.endMsgId)
                    .filter { it != 0L }
                    .mapNotNull { engine.store.message(it) }
                    .firstOrNull()
                if (anchor != null && !anchor.visibleAt(now)) continue
            }
            if (visible.any { it.id in excludeMessageIds }) continue

            val corpus = buildString {
                append(episode.label)
                append(' ')
                append(episode.summaryText)
                for (message in visible) {
                    append(' ')
                    append(message.text)
                }
            }
            val corpusTokens = Words.tokens(corpus).toSet()
            val overlap = queryTokens.count { it in corpusTokens }
            val tags = (index.tagsForItem(IndexItemType.EPISODE, episode.id) +
                visible.flatMap { index.tagsForItem(IndexItemType.MSG, it.id) })
                .map { it.tag.trim().lowercase() }
                .distinct()
            val topicTags = tags
                .filter { it.startsWith("topic:") }
                .map { it.removePrefix("topic:") }
                .filter { it.isNotBlank() }
            val tagMatches = topicTags.count { category ->
                category in queryCategories ||
                    category.replace('_', ' ').split(' ').any { it.isNotBlank() && it in queryTokens }
            }
            val entities = index.entitiesForItem(IndexItemType.EPISODE, episode.id) +
                visible.flatMap { index.entitiesForItem(IndexItemType.MSG, it.id) }
            val entityMatches = entities.count { entity ->
                val id = entity.entityId.trim().lowercase()
                id.isNotEmpty() &&
                    (queryLower.contains(id) || Words.tokens(id).any { it in queryTokens })
            }
            val score = overlap * 3.0 + tagMatches * 2.0 + entityMatches * 2.0
            if (score <= 0.0) continue
            out += EpisodeContext(episode, sorted, visible, score)
        }

        return out.sortedWith(
            compareByDescending<EpisodeContext> { it.score }
                .thenByDescending { it.episode.startAt }
                .thenByDescending { it.episode.id },
        )
    }

    private fun episodeHint(context: EpisodeContext, guard: ExclusionGuard): String? {
        val episode = context.episode
        val pieces = mutableListOf<String>()
        val date = episode.localDate.trim()
        if (date.isNotEmpty()) pieces += date
        val label = episode.label.trim().ifBlank {
            context.visibleMembers.firstOrNull()?.let { engine.shownText(it).trim().take(80) }.orEmpty()
        }
        if (label.isNotEmpty()) pieces += label
        val summary = episode.summaryText.trim()
        if (summary.isNotEmpty() && summary != label) pieces += summary
        if (pieces.isEmpty()) return null
        return guard.usable(pieces.joinToString(" — "))?.takeIf { it.isNotBlank() }
    }

    private fun episodeBlock(context: EpisodeContext, card: CharacterCard, guard: ExclusionGuard): String? {
        val episode = context.episode
        val lines = mutableListOf<String>()
        val meta = listOf(episode.localDate.trim(), episode.label.trim())
            .filter { it.isNotEmpty() }
            .joinToString(", ")
        lines += if (meta.isBlank()) "Earlier conversation:" else "Earlier conversation ($meta):"
        val summary = episode.summaryText.trim()
        if (summary.isNotEmpty()) lines += summary
        for (message in context.visibleMembers) {
            val shown = engine.shownText(message)
            val who = if (message.role == Role.USER) engine.userName(card) else engine.name(card)
            lines += "- $who: $shown"
        }
        val raw = lines.joinToString("\n")
        return guard.usable(raw)?.takeIf { it.isNotBlank() }
    }

    private fun candidateTopicCategories(context: EpisodeContext): List<String> {
        val index = engine.store.index()
        return (index.tagsForItem(IndexItemType.EPISODE, context.episode.id) +
            context.visibleMembers.flatMap { index.tagsForItem(IndexItemType.MSG, it.id) })
            .map { it.tag.trim().lowercase() }
            .filter { it.startsWith("topic:") }
            .map { it.removePrefix("topic:") }
            .filter { it.isNotBlank() }
            .distinct()
    }

    private fun episodeCandidate(
        context: EpisodeContext,
        hydratedQuotes: Map<Long, HydratedQuote>,
        now: Long,
    ): DisambiguationCandidate {
        val episode = context.episode
        val index = engine.store.index()
        val memberIds = context.members.map { it.id }.toSet()
        val replyLinked = hydratedQuotes.keys.any { targetId ->
            targetId in memberIds || engine.store.message(targetId)?.episodeId == episode.id
        }
        val tags = (index.tagsForItem(IndexItemType.EPISODE, episode.id) +
            context.visibleMembers.flatMap { index.tagsForItem(IndexItemType.MSG, it.id) })
            .map { it.tag.trim().lowercase() }
            .distinct()
        val shortTags = tags.map { it.substringAfterLast(':') }.toSet()
        val entities = index.entitiesForItem(IndexItemType.EPISODE, episode.id) +
            context.visibleMembers.flatMap { index.entitiesForItem(IndexItemType.MSG, it.id) }
        val rawPlaceKeys = entities
            .filter { it.entityKind in setOf("place_text", "home") && it.entityId.isNotBlank() }
            .map { it.entityId }
            .toSet()
        val rawPersonIds = entities
            .filter { it.entityKind == "person" && it.entityId.isNotBlank() }
            .map { it.entityId }
            .toSet()
        val texts = context.visibleMembers.joinToString(" ") { engine.shownText(it) }
        val companionRole = when {
            rawPersonIds.isNotEmpty() -> "with_family_or_friend"
            WE_TOGETHER.containsMatchIn(texts) -> "with_user"
            else -> "solo"
        }
        val status = episode.status.trim().lowercase()
        val flags = linkedSetOf<String>()
        if (status == "cancelled" || "cancellation" in shortTags || "cancelled" in shortTags ||
            "cancelled_later" in shortTags || CANCEL_TEXT.containsMatchIn(texts)
        ) flags += "cancelled_later"
        if (status == "superseded" || "moved" in shortTags || "moved_date" in shortTags ||
            MOVE_TEXT.containsMatchIn(texts)
        ) flags += "moved_date"
        if ("agreement" in shortTags || "booked" in shortTags || BOOKED_TEXT.containsMatchIn(texts)) {
            flags += "booked"
        }
        if ("tentative" in shortTags || TENTATIVE_TEXT.containsMatchIn(texts)) flags += "tentative"
        if (status == "open" || "open" in shortTags || "outcome_open" in shortTags) {
            flags += "outcome_open"
        }

        return DisambiguationCandidate(
            internalId = "ep:${episode.id}",
            kind = "episode",
            score = context.score,
            relativeAge = relativeAge(episode, now),
            topicCategories = candidateTopicCategories(context),
            companionRole = companionRole,
            statusFlags = flags.toList(),
            replyLinked = replyLinked,
            rawPlaceKeys = rawPlaceKeys,
            rawPersonIds = rawPersonIds,
        )
    }

    private fun relativeAge(episode: ConversationEpisode, now: Long): String {
        val today = engine.clock.zoned(now).toLocalDate()
        val date = runCatching { LocalDate.parse(episode.localDate.trim()) }.getOrNull()
            ?: engine.clock.zoned(episode.startAt).toLocalDate()
        val days = ChronoUnit.DAYS.between(date, today)
        return when {
            days <= 0L -> "today"
            days == 1L -> "yesterday"
            else -> "$days days ago"
        }
    }

    private fun addOptionalBlock(
        blocks: MutableList<BudgetBlock>,
        guard: ExclusionGuard,
        id: String,
        slot: String,
        priority: Int,
        raw: String,
    ) {
        if (raw.isBlank()) return
        val safe = guard.usable(raw) ?: return
        if (safe.isBlank()) return
        blocks += BudgetBlock(id = id, slot = slot, priority = priority, text = safe)
    }

    private fun eventTime(message: Message): Long =
        if (message.role == Role.COMPANION) message.deliverAt else message.createdAt

    private companion object {
        val WE_TOGETHER = Regex("""\b(?:we|together)\b""", RegexOption.IGNORE_CASE)
        val CANCEL_TEXT = Regex(
            """\b(?:cancel(?:s|led|ed|ing|lation)?|call(?:ed|ing)?\s+off|withdraw(?:n|ing)?|scrap(?:ped|ping)?|no\s+longer|not\s+happening|abort(?:ed|ing)?)\b""",
            RegexOption.IGNORE_CASE,
        )
        val MOVE_TEXT = Regex(
            """\b(?:mov(?:e|ed|ing)|reschedul(?:e|ed|ing)|postpon(?:e|ed|ing)|shift(?:ed|ing)?|(?:new|different)\s+(?:time|date|day))\b""",
            RegexOption.IGNORE_CASE,
        )
        val BOOKED_TEXT = Regex("""\b(?:booked|confirmed|reserved)\b""", RegexOption.IGNORE_CASE)
        val TENTATIVE_TEXT = Regex(
            """\b(?:tentative(?:ly)?|maybe|might|possibly|not\s+sure|unsure|thinking\s+(?:of|about)|probably)\b""",
            RegexOption.IGNORE_CASE,
        )
    }
}
