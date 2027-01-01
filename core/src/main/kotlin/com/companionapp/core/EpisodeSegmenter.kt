package com.companionapp.core

/**
 * Splits the chat stream into topic-coherent [ConversationEpisode]s.
 *
 * A new episode starts after a gap longer than [gapMinutes], or when the topic of the
 * incoming message drifts far enough from the tokens already in the episode.
 */
class EpisodeSegmenter(
    private val store: Store,
    private val clock: Clock,
    private val gapMinutes: () -> Int = { 90 },
    private val shiftThreshold: () -> Double = { 0.12 },
) {
    @Suppress("UNUSED_PARAMETER")
    fun segmentMessage(msg: Message, quotedEpisodeId: Long? = null): ConversationEpisode {
        val msgAt = eventTime(msg)
        val prev = store.index().latestEpisode()
            ?: return createEpisode(msg, msgAt)

        // A quote from a distant episode is only a reference: it never merges that episode
        // with the conversation that is currently being segmented.
        val history = episodeHistory(prev, excludeId = msg.id)
        val centroid = history.flatMap { Words.tokens(it.text) }.toSet()
        val recentTokens = Words.tokens(msg.text).toSet()

        if (shouldSplit(prev, prev.endAt, msg, centroid, recentTokens)) {
            return createEpisode(msg, msgAt)
        }
        return extendEpisode(prev, history, msg, msgAt)
    }

    fun rebuildAll(batchSize: Int = 100): Int {
        val eligible = store.recentMessages(Int.MAX_VALUE)
            .filter(::isEligible)
            .sortedWith(compareBy({ eventTime(it) }, { it.id }))
        val size = batchSize.coerceAtLeast(1)
        var segmented = 0
        for (batch in eligible.chunked(size)) {
            for (msg in batch) {
                val alreadyEpisode = msg.episodeId?.let { store.index().episode(it) }
                if (alreadyEpisode != null) continue
                segmentMessage(msg)
                segmented++
            }
        }
        return segmented
    }

    fun shouldSplit(
        prev: ConversationEpisode,
        prevMsgAt: Long,
        msg: Message,
        centroid: Set<String>,
        recentTokens: Set<String>,
    ): Boolean {
        val msgAt = eventTime(msg)
        val previousAt = prev.endAt.takeIf { it > 0L } ?: prevMsgAt
        if (msgAt - previousAt > gapMinutes().toLong() * 60_000L) return true
        if (centroid.size >= 4 && recentTokens.size >= 3) {
            val shared = centroid.count { it in recentTokens }
            val union = centroid.size + recentTokens.size - shared
            val jaccard = if (union == 0) 0.0 else shared.toDouble() / union
            if (jaccard < shiftThreshold()) return true
        }
        return false
    }

    fun labelFor(messages: List<Message>): String {
        val counts = LinkedHashMap<String, Int>()
        val firstSeen = LinkedHashMap<String, Int>()
        for (msg in messages) {
            for (token in Words.tokens(msg.text)) {
                if (token !in counts) {
                    counts[token] = 1
                    firstSeen[token] = firstSeen.size
                } else {
                    counts[token] = (counts[token] ?: 0) + 1
                }
            }
        }
        if (counts.isEmpty()) return ""
        val top = counts.keys
            .sortedWith(
                compareByDescending<String> { counts[it] ?: 0 }
                    .thenBy { firstSeen[it] ?: Int.MAX_VALUE }
            )
            .take(5)
        val parts = mutableListOf<String>()
        var length = 0
        for (token in top) {
            val addition = if (parts.isEmpty()) token.length else token.length + 1
            if (length + addition > MAX_LABEL_CHARS) {
                if (parts.isEmpty()) parts += token.take(MAX_LABEL_CHARS)
                break
            }
            parts += token
            length += addition
        }
        return parts.joinToString(" ")
    }

    private fun createEpisode(msg: Message, msgAt: Long): ConversationEpisode {
        val zoned = clock.zoned(msgAt)
        val localDate = msg.localDate?.takeIf { it.isNotBlank() } ?: zoned.toLocalDate().toString()
        val zoneId = msg.zoneId?.takeIf { it.isNotBlank() } ?: zoned.zone.id
        val initial = ConversationEpisode(
            id = 0L,
            startMsgId = msg.id,
            endMsgId = msg.id,
            startAt = msgAt,
            endAt = msgAt,
            localDate = localDate,
            zoneId = zoneId,
            messageCount = 1,
            label = labelFor(listOf(msg)),
        )
        val index = store.index()
        val epId = index.saveEpisode(initial)
        store.updateMessage(msg.copy(episodeId = epId))
        index.upsertFts(IndexItemType.EPISODE, epId, initial.label, initial.summaryText, "")
        return initial.copy(id = epId)
    }

    private fun extendEpisode(
        prev: ConversationEpisode,
        history: List<Message>,
        msg: Message,
        msgAt: Long,
    ): ConversationEpisode {
        val label = labelFor(history + msg).ifBlank { prev.label }
        val updated = prev.copy(
            endMsgId = if (msgAt >= prev.endAt) msg.id else prev.endMsgId,
            endAt = maxOf(prev.endAt, msgAt),
            messageCount = if (msg.episodeId == prev.id) prev.messageCount else prev.messageCount + 1,
            label = label,
        )
        val index = store.index()
        val epId = index.saveEpisode(updated)
        store.updateMessage(msg.copy(episodeId = epId))
        if (label != prev.label) {
            index.upsertFts(IndexItemType.EPISODE, epId, updated.label, updated.summaryText, "")
        }
        return updated.copy(id = epId)
    }

    private fun episodeHistory(episode: ConversationEpisode, excludeId: Long? = null): List<Message> {
        val assigned = store.recentMessages(Int.MAX_VALUE)
            .filter { it.episodeId == episode.id && isEligible(it) && it.id != excludeId }
        if (assigned.isNotEmpty()) return assigned
        if (episode.startAt > episode.endAt) return emptyList()
        return store.messagesBetween(episode.startAt, episode.endAt + 1)
            .filter { isEligible(it) && it.id != excludeId }
            .filter { it.episodeId == null || it.episodeId == episode.id }
    }

    private fun isEligible(msg: Message): Boolean =
        msg.role != Role.SYSTEM && msg.kind != Message.KIND_NOTICE && msg.deletedAt == null

    private fun eventTime(msg: Message): Long =
        if (msg.role == Role.COMPANION) msg.deliverAt else msg.createdAt

    private companion object {
        const val MAX_LABEL_CHARS = 60
    }
}
