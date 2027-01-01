package com.companionapp.core

import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.longOrNull
import java.security.MessageDigest
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.time.temporal.TemporalAdjusters
import java.util.Locale

data class CaptureReport(val added: Int = 0, val updated: Int = 0, val strengthened: Int = 0, val dropped: Int = 0) {
    val changes get() = added + updated + strengthened
}

data class NightlyReport(
    val capture: CaptureReport = CaptureReport(),
    val summaries: Int = 0,
    val rewritten: Int = 0,
    val curated: Int = 0,
    val embedded: Int = 0,
    val errors: List<String> = emptyList(),
)

/**
 * Everything to do with what it remembers: capturing a conversation once it goes quiet, the
 * nightly curation and summaries, recall for a reply, and your corrections, pins and deletions.
 */
class MemoryKeeper(
    private val store: Store,
    private val router: Router,
    private val behaviour: () -> Behaviour,
    private val settings: () -> UserSettings,
    private val clock: Clock,
    /** The companion's name and the user's, for prompts. */
    private val names: () -> Pair<String, String>,
) {
    private val cfg = { behaviour().memory }
    val forgetting = Forgetting(cfg, settings)
    val recall = Recall(store, cfg, forgetting, clock)
    /** Forgetting one part of a memory, and taking that back. */
    val details = DetailForgetting(store, clock)
    /** Guesses, corrections and what used to be so. */
    val claims = MemoryClaims(store, clock) { m, at -> forgetting.grow(m, cfg().correctionGrowth, at) }
    private val consolidator by lazy { MemoryConsolidator(store, clock) { cfg() } }
    private val mutex = Mutex()

    private val revisions = CaptureRevisions(store)

    internal suspend fun <T> withMessageRevision(change: () -> T): T = mutex.withLock { change() }

    internal fun messageChanged(before: Message, deleted: Boolean) {
        revisions.invalidate(before, deleted)
        claims.messageChanged(before.id)
        val index = store.index()
        if (deleted) {
            index.purgeIndexFor(IndexItemType.MSG, before.id)
        } else {
            val current = store.message(before.id)?.takeIf { it.deletedAt == null }
            val safe = current?.let { router.exclusions().usable(it.text) }
            if (safe == null) {
                index.purgeIndexFor(IndexItemType.MSG, before.id)
            } else {
                val tags = index.tagsForItem(IndexItemType.MSG, before.id).joinToString(" ") { it.tag }
                index.upsertFts(IndexItemType.MSG, before.id, "", safe, tags)
            }
        }
        before.episodeId?.let { epId ->
            index.episode(epId)?.let { ep ->
                val guard = router.exclusions()
                val remaining = store.messagesBetween(ep.startAt, ep.endAt + 1)
                    .filter { it.episodeId == epId && it.deletedAt == null && it.role != Role.SYSTEM && it.kind != Message.KIND_NOTICE && guard.usable(it.text) != null }
                val newLabel = EpisodeSegmenter(store, clock).labelFor(remaining)
                val updatedEp = ep.copy(label = newLabel, messageCount = remaining.size)
                index.saveEpisode(updatedEp)
                if (newLabel.isBlank() && updatedEp.summaryText.isBlank()) {
                    index.purgeIndexFor(IndexItemType.EPISODE, epId)
                } else {
                    val epTags = index.tagsForItem(IndexItemType.EPISODE, epId).joinToString(" ") { it.tag }
                    index.upsertFts(IndexItemType.EPISODE, epId, newLabel, updatedEp.summaryText, epTags)
                }
            }
        }
        store.summaries().filter { before.id in it.sourceMsgIds }.forEach { s ->
            store.updateSummary(s.copy(needsRewrite = true, embedding = null, embedModel = null))
            index.purgeIndexFor(IndexItemType.SUMMARY, s.id)
        }
        val at = time(before)
        // A month can also contain a weekly summary whose first or last days fall outside that month.
        val thursday = clock.zoned(at).toLocalDate()
            .with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY)).plusDays(3)
            .atStartOfDay(clock.zone()).toInstant().toEpochMilli()
        val outdated = store.summaries().filter {
            it.period in setOf("day", "week", "month") &&
                (at in it.start until it.end || (it.period == "month" && thursday in it.start until it.end))
        }
        outdated.forEach {
            store.put(summaryRebuildKey(it.period, it.start), it.end.toString())
            index.purgeIndexFor(IndexItemType.SUMMARY, it.id)
        }
        store.deleteSummaries(outdated.map { it.id })
    }

    private fun summaryRebuildPrefix(period: String) = "memory.rebuild_summary.$period."

    private fun summaryRebuildKey(period: String, start: Long) = summaryRebuildPrefix(period) + start

    // ---- when to run ----

    /** When the next capture should run, or null if there is nothing new to capture. */
    fun captureDueAt(now: Long = clock.now()): Long? =
        captureReadyAt(now)?.let { maxOf(it, store.get(KEY_CAPTURE_WAIT)?.toLongOrNull() ?: 0L) }

    private fun captureReadyAt(now: Long): Long? {
        val replayDue = revisions.dueAt(now)
        if (replayDue == now) return now
        val since = store.get(KEY_CAPTURED)?.toLongOrNull() ?: 0L
        val candidates = captureCandidates(store, since)
        val prefix = candidates.deliveredCapturePrefix(now)
        val quiet = cfg().captureQuietMinutes * 60_000L
        val immediate = store.get(KEY_CAPTURE_NOW) == "1"
        val freshDue = when {
            prefix.isEmpty() -> candidates.firstOrNull()?.let { it.deliverAt + if (immediate) 0L else quiet }
            immediate -> now
            else -> prefix.maxOf { time(it) } + quiet
        }
        return listOfNotNull(replayDue, freshDue).minOrNull()
    }

    /** The next time the nightly pass is due: tonight's slot, or now if last night's was missed. */
    fun nightlyDueAt(now: Long = clock.now()): Long {
        fun parseSlot(value: String): LocalTime? = runCatching {
            val parts = value.split(":")
            require(parts.size == 2)
            LocalTime.of(parts[0].trim().toInt(), parts[1].trim().toInt())
        }.getOrNull()
        val time = parseSlot(cfg().nightlyAt) ?: checkNotNull(parseSlot(MemoryConfig().nightlyAt))
        val today = clock.zoned(now).toLocalDate()
        val todaySlot = clock.at(today, time)
        val done = store.get(KEY_NIGHTLY_DONE)?.let { runCatching { LocalDate.parse(it) }.getOrNull() }
        val due = when {
            done == null || done.isBefore(today) -> if (now >= todaySlot) now else todaySlot
            else -> clock.at(today.plusDays(1), time)
        }
        val wait = store.get(KEY_NIGHTLY_WAIT)?.toLongOrNull() ?: 0L
        return maxOf(due, wait)
    }

    /** How a message reads to the model: the engine turns a photo into its description and adds what a link is. */
    var shown: (Message) -> String = { it.text }

    private fun time(m: Message) = if (m.role == Role.COMPANION) m.deliverAt else m.createdAt

    /** Messages it may learn from: delivered, not notices, and nothing from a crisis exchange. */
    private fun capturable(msgs: List<Message>, now: Long): List<Message> {
        val from = store.get(KEY_STARTS_AT)?.toLongOrNull() ?: 0L
        return msgs.filter { it.isCaptureCandidate() && it.visibleAt(now) && time(it) >= from }
    }

    // ---- capture ----

    suspend fun capture(force: Boolean = false): CaptureReport = mutex.withLock {
        try {
            captureLocked(force)
        } catch (e: Exception) {
            e.rethrowIfCancellation()
            // The worker runs as soon as it is due, so a failure has to push that back or it would pay in a loop.
            store.put(KEY_CAPTURE_WAIT, (clock.now() + CAPTURE_RETRY_MS).toString())
            if (e is CapReachedException || e !is IllegalStateException) throw e
            // A malformed answer is a failed turn: leave the cursor where it is so the next run retries it.
            CaptureReport()
        }
    }

    private suspend fun captureLocked(force: Boolean, embed: Boolean = true): CaptureReport {
        val now = clock.now()
        val due = captureDueAt(now) ?: return CaptureReport()
        if (!force && now < due) return CaptureReport()
        revisions.discardInvalid()
        val since = store.get(KEY_CAPTURED)?.toLongOrNull() ?: 0L
        val fresh = captureCandidates(store, since).deliveredCapturePrefix(now)
        val windowSize = cfg().captureWindowMessages.takeIf { it > 0 } ?: MemoryConfig().captureWindowMessages
        val replay = revisions.pending(now).take(windowSize)
        val prefix = fresh.take(windowSize - replay.size)
        val window = (replay + prefix).sortedWith(compareBy({ time(it) }, { it.id }))
        if (window.isEmpty()) return CaptureReport()
        val more = fresh.size > prefix.size
        val (name, user) = names()
        val replayIds = replay.map { it.id }.toSet()
        val context = capturable(store.recentMessages(400).filter { it.id <= since && it.id !in replayIds }, now).takeLast(6)
        val existing = relatedMemories(window.joinToString(" ") { it.text })

        val prompt = buildString {
            appendLine("Today is ${dateTime(now)}.")
            appendLine()
            appendLine("WHAT $name ALREADY REMEMBERS (#id [kind; about] text)")
            appendLine(existing.joinToString("\n") { "#${it.id} [${it.kind}; ${it.about}${guessMark(it)}] ${it.text}" }.ifBlank { "(nothing yet)" })
            if (context.isNotEmpty()) {
                appendLine()
                appendLine("EARLIER, FOR CONTEXT ONLY (don't cite these)")
                appendLine(lines(context, name, user))
            }
            appendLine()
            appendLine("THE CONVERSATION TO LEARN FROM")
            appendLine(lines(window, name, user))
        }
        val system = fill(behaviour().prompt("capture_system"), mapOf("name" to name, "user" to user))
        val r = router.call("capture", listOf(ChatMessage("system", system), ChatMessage("user", prompt)))
        val report = applyCapture(r.text, window, now, protectUserMemories = replay.isNotEmpty())
        if (prefix.isNotEmpty()) {
            revisions.rememberWindow(prefix.first().id, prefix.last().id)
            store.put(KEY_CAPTURED, prefix.last().id.toString())
            store.put(KEY_CAPTURE_NOW, if (more) "1" else null)
        }
        revisions.complete(replay)
        store.put(KEY_CAPTURE_WAIT, null)
        if (embed) runCatching { embedMissing() }.onFailure { it.rethrowIfCancellation() }
        return report
    }

    /** Applies the capture model's ops after checking each against the conversation it came from. */
    fun applyCapture(text: String, window: List<Message>, now: Long, protectUserMemories: Boolean = false): CaptureReport {
        val o = checkNotNull(extractJsonObject(text)) { "Couldn't read capture output" }
        val items = o.modelObjects("items") { item ->
            when (item.str("op").lowercase()) {
                "add" -> item.str("text").isNotBlank()
                "mention" -> item.long("id") != null
                "update", "correct" -> item.long("id") != null && item.str("text").isNotBlank()
                // Unsupported ops are dropped below without discarding the valid ops beside them.
                else -> true
            }
        }
        val c = cfg()
        val byId = window.filter { it.deletedAt == null }.associateBy { it.id }
        val tombs = store.tombstones()
        val guard = router.exclusions()
        var added = 0; var updated = 0; var strengthened = 0; var dropped = 0
        for (item in items) {
            val op = item.str("op").lowercase()
            val sources = item.longs("sources").filter { it in byId }
            val fromUser = sources.any { byId[it]?.role == Role.USER }
            when (op) {
                "add" -> {
                    val kind = item.str("kind").lowercase().takeIf { it in Memory.KINDS } ?: Memory.KIND_FACT
                    val txt = item.str("text").trim().take(280)
                    // Evidence: a fact about them must come from something they said. Its own promises may come from its messages.
                    val evidenced = sources.isNotEmpty() && (fromUser || kind == Memory.KIND_PROMISE)
                    if (txt.isBlank() || !evidenced || forgotten(txt, tombs, guard)) { dropped++; continue }
                    val about = item.str("about").trim().take(60)
                    val memType = parseMemoryType(item.str("memory_type"))
                    val conf = parseConfidence(item.str("confidence"))
                    val tags = item.strings("tags")
                    val entityRefs = item.entityRefs("entity_refs")
                    val validFrom = item.timestamp("valid_from")
                    val validUntil = item.timestamp("valid_until")
                    val importance = (item.int("importance") ?: 3).coerceIn(1, 10)
                    val extracted = Memory(
                        kind = kind, about = about, text = txt, importance = importance,
                        strength = forgetting.initialStrength(importance), createdAt = now,
                        eventAt = item.date("event_date"), sourceIds = sources, source = Memory.SOURCE_CHAT,
                        protected = item.bool("protect") || isProtected(txt + " " + about),
                        memoryType = memType, confidence = conf, validFrom = validFrom, validUntil = validUntil,
                        tags = tags, entityRefs = entityRefs,
                    )
                    val dupe = consolidator.findDuplicate(extracted, store.memories())
                    if (dupe != null) {
                        if (protectUserMemories && dupe.source == Memory.SOURCE_YOU) continue
                        if (dupe.text.trim().equals(txt, ignoreCase = true)) {
                            if (strengthen(dupe, sources, byId, now)) strengthened++
                            val current = store.memory(dupe.id) ?: continue
                            val merged = current.copy(
                                tags = (current.tags + extracted.tags).distinct(),
                                entityRefs = (current.entityRefs + extracted.entityRefs).distinct(),
                                memoryType = if (item.str("memory_type").isNotBlank()) memType else current.memoryType,
                                confidence = if (item.str("confidence").isNotBlank()) conf else current.confidence,
                                validFrom = validFrom ?: current.validFrom,
                                validUntil = validUntil ?: current.validUntil,
                            )
                            store.updateMemory(merged)
                            consolidator.indexMemory(merged, guard)
                            continue
                        }
                        val pendingBefore = if (protectUserMemories) store.memoriesIncludingPending()
                            .filter { store.get(CaptureRevisions.PENDING_MEMORY_PREFIX + it.id) != null }
                            .map { it.id }.toSet() else emptySet()
                        val newId = if (protectUserMemories && revisions.replacePending(extracted, c.duplicateOverlap)) {
                            updated++
                            store.memoriesIncludingPending().firstOrNull {
                                it.id in pendingBefore && it.text == txt && it.sourceIds.any { id -> id in sources }
                            }?.id ?: 0L
                        } else {
                            added++
                            store.addMemory(extracted)
                        }
                        if (newId != 0L) {
                            consolidator.supersede(dupe, newId, validFrom ?: now)
                            store.memory(dupe.id)?.let { consolidator.indexMemory(it, guard) }
                            (store.memory(newId) ?: extracted.copy(id = newId)).let { consolidator.indexMemory(it, guard) }
                        }
                        continue
                    }
                    val pendingBefore = if (protectUserMemories) store.memoriesIncludingPending()
                        .filter { store.get(CaptureRevisions.PENDING_MEMORY_PREFIX + it.id) != null }
                        .map { it.id }.toSet() else emptySet()
                    if (protectUserMemories && revisions.replacePending(extracted, c.duplicateOverlap)) {
                        updated++
                        store.memoriesIncludingPending().firstOrNull {
                            it.id in pendingBefore && it.text == txt && it.sourceIds.any { id -> id in sources }
                        }?.let { consolidator.indexMemory(it, guard) }
                    } else {
                        val newId = store.addMemory(extracted)
                        store.memory(newId)?.let { consolidator.indexMemory(it, guard) }
                        added++
                    }
                }
                "mention" -> {
                    val m = item.long("id")?.let { store.memory(it) } ?: run { dropped++; null } ?: continue
                    if (sources.isEmpty() || (protectUserMemories && m.source == Memory.SOURCE_YOU)) { dropped++; continue }
                    if (strengthen(m, sources, byId, now)) strengthened++
                    store.memory(m.id)?.let { consolidator.indexMemory(it, guard) }
                }
                "update", "correct" -> {
                    val m = item.long("id")?.let { store.memory(it) } ?: run { dropped++; null } ?: continue
                    val txt = item.str("text").trim().take(280)
                    if (txt.isBlank() || !fromUser || (m.source == Memory.SOURCE_YOU && (protectUserMemories || op == "update"))) {
                        dropped++; continue
                    }
                    if (forgotten(txt, tombs, guard)) { dropped++; continue }
                    val told = sources.mapNotNull { byId[it] }.filter { it.role == Role.USER }
                    val standing = m.kind == Memory.KIND_FACT || m.kind == Memory.KIND_PREFERENCE
                    if (op == "update" && standing && MemoryClaims.tentative(told)) { dropped++; continue }
                    val news = sources.any { it !in m.sourceIds }
                    if (txt != m.text) {
                        if (op == "correct") claims.retract(m, txt, told.map { it.id })
                        else if (standing && WrongRule(m.text, txt) { false }.differs)
                            claims.keepPast(m, told.maxOf { it.createdAt }, false, told.map { it.id })
                    }
                    val growth = if (!news) 1.0 else if (op == "correct") c.correctionGrowth else c.mentionGrowth
                    val importance = item.int("importance")?.coerceIn(1, 10)
                        ?: if (op == "correct") (m.importance + 1).coerceAtMost(10) else m.importance
                    val nextTags = (m.tags + item.strings("tags")).distinct()
                    val nextEntities = (m.entityRefs + item.entityRefs("entity_refs")).distinct()
                    val nextMemType = if (item.str("memory_type").isNotBlank()) parseMemoryType(item.str("memory_type"), m.memoryType) else m.memoryType
                    val nextConfidence = if (item.str("confidence").isNotBlank()) parseConfidence(item.str("confidence"), m.confidence) else m.confidence
                    val updatedMem = forgetting.grow(m, growth, now).copy(
                        text = txt, importance = importance, mentions = m.mentions + if (news) 1 else 0,
                        eventAt = item.date("event_date") ?: m.eventAt,
                        sourceIds = (m.sourceIds + sources).distinct(),
                        source = if (m.isGuess) Memory.SOURCE_CHAT else m.source,
                        protected = m.protected || item.bool("protect") || isProtected(txt),
                        embedding = null, embedModel = null,
                        memoryType = nextMemType, confidence = nextConfidence,
                        tags = nextTags, entityRefs = nextEntities,
                        validFrom = item.timestamp("valid_from") ?: m.validFrom,
                        validUntil = item.timestamp("valid_until") ?: m.validUntil,
                        version = m.version + 1,
                    )
                    store.updateMemory(updatedMem)
                    consolidator.indexMemory(updatedMem, guard)
                    updated++
                }
                else -> dropped++
            }
        }
        if (c.episodeCaptureTags) {
            val patches = (o["turn_tags"] as? JsonArray)?.mapNotNull { el ->
                val obj = el as? JsonObject ?: return@mapNotNull null
                val mid = obj.long("message_id") ?: return@mapNotNull null
                TurnTagPatch(
                    messageId = mid,
                    topicTags = obj.strings("topic_tags"),
                    eventKey = obj.str("event_key"),
                    episodeLabel = obj.str("episode_label"),
                    speechActs = obj.strings("speech_acts"),
                )
            }.orEmpty()
            if (patches.isNotEmpty()) {
                MessageTagger(store, clock).applyCaptureTurnTags(patches, byId.keys, guard)
            }
        }
        return CaptureReport(added, updated, strengthened, dropped)
    }

    private fun guessMark(m: Memory) = if (m.isGuess) "; a guess" else ""

    /**
     * Counts a fresh mention. The same message read again, or the companion repeating it, supports nothing new;
     * the person saying it settles a guess.
     */
    private fun strengthen(m: Memory, sources: List<Long>, window: Map<Long, Message>, now: Long): Boolean {
        val fresh = sources.filter { it !in m.sourceIds && (m.kind == Memory.KIND_PROMISE || window[it]?.role == Role.USER) }
        if (fresh.isEmpty()) return false
        store.updateMemory(forgetting.grow(m, cfg().mentionGrowth, now).copy(mentions = m.mentions + 1,
            sourceIds = (m.sourceIds + fresh).distinct(), source = if (m.isGuess) Memory.SOURCE_CHAT else m.source))
        return true
    }

    /** Whether a model's line says something forgotten, however it came by it. */
    private fun forgotten(text: String, tombs: List<Tombstone>, guard: ExclusionGuard) =
        Recall.matchesTombstone(text, null, null, tombs, cfg().tombstoneOverlap) || guard.states(text)

    private fun isProtected(text: String) =
        cfg().protectedPatterns.any { runCatching { Regex(it, RegexOption.IGNORE_CASE).containsMatchIn(text) }.getOrDefault(false) }

    private fun relatedMemories(text: String): List<Memory> {
        val all = store.memories()
        if (all.isEmpty()) return emptyList()
        val idxState = store.index().indexState("search_fts")
        val top = if (idxState != null && idxState.dirtyCount == 0) {
            store.index().searchFts(text, setOf(IndexItemType.MEMORY), cfg().curateContextMemories)
                .map { it.itemId }.toSet()
        } else {
            val hits = KeywordIndex(all.map { it.id to (it.about + " " + it.text) }).search(text)
            hits.entries.sortedByDescending { it.value }.take(cfg().curateContextMemories).map { it.key }.toSet()
        }
        val recent = all.sortedByDescending { it.updatedAt }.take(10).map { it.id }
        val ids = top + recent
        return all.filter { it.id in ids }.sortedBy { it.id }
    }

    // ---- recall ----

    /** Recalls what may matter for a reply; embedding the query is skipped if it fails or [embed] is false. */
    suspend fun recallFor(
        query: String,
        windowStartId: Long,
        embed: Boolean = true,
        queryTags: Set<String> = emptySet(),
        queryEntities: Set<Pair<String, String>> = emptySet(),
        queryDates: Set<String> = emptySet(),
        historicalQuery: Boolean = false,
        linkedMemoryIds: Set<Long> = emptySet(),
    ): List<Recalled> {
        if (store.memories().isEmpty() && store.summaries().isEmpty()) return emptyList()
        var vec: FloatArray? = null
        var model: String? = null
        val asked = if (embed) router.exclusions().usable(query) else null
        if (asked != null) {
            try {
                val r = router.embed(listOf(asked.take(1000)))
                vec = r.vectors.first(); model = r.model
            } catch (e: CapReachedException) {
                throw e
            } catch (e: Exception) {
                e.rethrowIfCancellation()
            }
        }
        return recall.recall(
            query = query, queryVector = vec, queryModel = model, windowStartId = windowStartId, now = clock.now(),
            queryTags = queryTags, queryEntities = queryEntities, queryDates = queryDates,
            historicalQuery = historicalQuery, linkedMemoryIds = linkedMemoryIds,
        )
    }

    /** A memory that shows up in what it actually said counts as used, which strengthens it. */
    fun markUsed(recalled: List<Recalled>, said: List<String>) {
        val text = said.joinToString(" ")
        if (text.isBlank()) return
        val now = clock.now()
        for (r in recalled) {
            val m = r.memory ?: continue
            if (r.recollection == Recollection.ASK_AGAIN || m.isGuess) continue
            // The reply was written from a copy; what was edited or forgotten meanwhile must not come back with it.
            if (store.memory(m.id)?.text != m.text) continue
            if (Words.overlap(m.text, text) >= 0.3) store.updateMemory(forgetting.grow(m, cfg().useGrowth, now).copy(updatedAt = m.updatedAt))
        }
    }

    // ---- nightly ----

    suspend fun nightly(): NightlyReport = nightly(stopOnCap = false)

    internal suspend fun nightly(stopOnCap: Boolean): NightlyReport = mutex.withLock {
        val date = clock.zoned(clock.now()).toLocalDate().toString()
        val errors = mutableListOf<String>()
        var capReached = false
        suspend fun <T> step(label: String, default: T, block: suspend () -> T): T {
            if (capReached) return default
            return try { block() } catch (e: CapReachedException) {
                if (stopOnCap) throw e
                capReached = true; errors += "$label: ${e.message}"; default
            } catch (e: Exception) {
                e.rethrowIfCancellation()
                errors += "$label: ${e.message}"
                default
            }
        }
        val cap = step("capture", CaptureReport()) { captureLocked(force = true, embed = false) }
        val sums = step("summaries", 0) { summariseLocked() }
        val rew = step("rewrites", 0) { rewriteFlagged() }
        val cur = step("curation", 0) { curate() }
        step("past plans", Unit) { pastPlans() }
        val emb = step("embeddings", 0) { embedMissing() }
        // A night stopped by the spending cap is tried again after the cap resets.
        if (capReached) {
            val tomorrow = clock.zoned(clock.now()).toLocalDate().plusDays(1)
            store.put(KEY_NIGHTLY_WAIT, clock.at(tomorrow, LocalTime.of(0, 5)).toString())
        } else if (errors.isEmpty()) {
            store.put(KEY_NIGHTLY_DONE, date)
            store.put(KEY_NIGHTLY_WAIT, null)
        } else {
            // Leave the night unfinished, but give the scheduler a future retry time.
            store.put(KEY_NIGHTLY_WAIT, (clock.now() + 30 * 60_000L).toString())
        }
        NightlyReport(cap, sums, rew, cur, emb, errors)
    }

    /** Daily summaries for finished days, then weekly and monthly ones as weeks and months finish. */
    suspend fun summarise(): Int = mutex.withLock { summariseLocked() }

    private suspend fun summariseLocked(): Int {
        val now = clock.now()
        val zone = clock.zone()
        val today = clock.zoned(now).toLocalDate()
        val existing = store.summaries()
        fun has(period: String, start: Long) = existing.any { it.period == period && it.start == start }
        fun ms(d: LocalDate) = d.atStartOfDay(zone).toInstant().toEpochMilli()

        fun ranges(period: String, dates: List<LocalDate>, endDate: (LocalDate) -> LocalDate): List<Pair<Long, Long>> {
            val prefix = summaryRebuildPrefix(period)
            val rebuilds = store.kvKeys(prefix).mapNotNull { key ->
                val start = key.removePrefix(prefix).toLongOrNull() ?: return@mapNotNull null
                val end = store.get(key)?.toLongOrNull() ?: return@mapNotNull null
                (start to end).takeIf { start < end && end <= now }
            }
            return (rebuilds + dates.map { ms(it) to ms(endDate(it)) }).distinctBy { it.first }.sortedBy { it.first }
        }

        var made = 0
        fun hashOf(vararg parts: String): String =
            MessageDigest.getInstance("SHA-256").digest(parts.joinToString("\u0000").toByteArray(Charsets.UTF_8))
                .joinToString("") { "%02x".format(Locale.ROOT, it) }
        suspend fun build(period: String, start: Long, end: Long) {
            if (!has(period, start)) {
                val input = material(period, start, end, now)
                if (input != null) {
                    val text = summaryCall(period, periodLabel(period, start), input)
                    // It was kept out of the question, so an account that says it anyway isn't kept. Tried again next time.
                    check(!router.exclusions().states(text)) { "The $period summary said something forgotten" }
                    val srcMsgs = capturable(store.messagesBetween(start, end), now).map { it.id }
                    val srcSet = srcMsgs.toSet()
                    val srcMems = store.memories()
                        .filter { it.supersededBy == null && it.sourceIds.any { id -> id in srcSet } }
                        .map { it.id }
                    val sumId = store.addSummary(Summary(
                        period = period, start = start, end = end, text = text, createdAt = now,
                        sourceMsgIds = srcMsgs, sourceMemIds = srcMems,
                        contentHash = hashOf(period, start.toString(), end.toString(), input),
                    ))
                    store.index().upsertFts(IndexItemType.SUMMARY, sumId, period, text, "")
                    made++
                }
            }
            val key = summaryRebuildKey(period, start)
            if (store.get(key) != null) store.put(key, null)
        }

        ranges("day", (7 downTo 1).map { today.minusDays(it.toLong()) }) { it.plusDays(1) }
            .forEach { (start, end) -> build("day", start, end) }
        val thisWeek = today.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
        ranges("week", (4 downTo 1).map { thisWeek.minusWeeks(it.toLong()) }) { it.plusWeeks(1) }
            .forEach { (start, end) -> build("week", start, end) }
        val thisMonth = today.withDayOfMonth(1)
        ranges("month", (3 downTo 1).map { thisMonth.minusMonths(it.toLong()) }) { it.plusMonths(1) }
            .forEach { (start, end) -> build("month", start, end) }

        // Topic and entity rollups
        val guard = router.exclusions()
        for (scope in consolidator.eligibleRollupScopes()) {
            val period = when {
                scope.startsWith("entity:") -> "entity"
                scope.startsWith("topic:") -> "topic"
                else -> continue
            }
            val scopeMems = rollupMemoriesFor(scope).sortedBy { it.id }
            if (scopeMems.isEmpty()) continue
            val prev = store.summaries().filter { it.scopeKey == scope }.sortedByDescending { it.id }.firstOrNull()
            val sourceMems = if (prev != null && prev.needsRewrite && prev.sourceMemIds.isNotEmpty()) {
                prev.sourceMemIds.distinct().mapNotNull { store.memory(it) }
                    .filter { it.supersededBy == null && guard.usable(memoryGuardText(it)) != null }
            } else {
                scopeMems
            }
            if (sourceMems.isEmpty()) continue
            val start = sourceMems.minOf { it.createdAt }
            val end = sourceMems.maxOf { it.updatedAt.coerceAtLeast(it.createdAt) }
            val sourceMemIds = sourceMems.map { it.id }
            val sourceMsgIds = sourceMems.flatMap { it.sourceIds }.distinct()
            val hash = consolidator.rollupHash(scopeMems)
            val draft = Summary(
                period = period, start = start, end = end, text = "", createdAt = now,
                scopeKey = scope, sourceMsgIds = sourceMsgIds, sourceMemIds = sourceMemIds, contentHash = hash,
            )
            val mat = material(draft, now) ?: continue
            val text = summaryCall(period, periodLabel(draft), mat)
            check(!guard.states(text)) { "The $period rollup said something forgotten" }
            if (prev != null) {
                store.updateSummary(prev.copy(
                    period = period, start = start, end = end, text = text, createdAt = now,
                    needsRewrite = false, embedding = null, embedModel = null,
                    scopeKey = scope, sourceMsgIds = sourceMsgIds, sourceMemIds = sourceMemIds, contentHash = hash,
                ))
                store.index().upsertFts(IndexItemType.SUMMARY, prev.id, scope, text, scope)
            } else {
                val sumId = store.addSummary(Summary(
                    period = period, start = start, end = end, text = text, createdAt = now,
                    scopeKey = scope, sourceMsgIds = sourceMsgIds, sourceMemIds = sourceMemIds, contentHash = hash,
                ))
                store.index().upsertFts(IndexItemType.SUMMARY, sumId, scope, text, scope)
            }
            made++
        }
        return made
    }

    private fun memoryGuardText(m: Memory): String = if (m.about.isBlank()) m.text else "${m.about}: ${m.text}"

    private fun topicScopeKey(tag: String): String? {
        val trimmed = tag.trim()
        if (trimmed.isEmpty()) return null
        val slug = if (trimmed.startsWith("topic:", ignoreCase = true)) trimmed.substring(6) else trimmed
        val normalized = slug.trim().lowercase()
        return if (normalized.isEmpty()) null else "topic:$normalized"
    }

    private fun rollupMemoriesFor(scope: String): List<Memory> {
        val active = store.memories().filter { it.supersededBy == null }
        return when {
            scope.startsWith("entity:") -> {
                val eid = scope.removePrefix("entity:")
                active.filter { m ->
                    m.entityRefs.any { ref ->
                        !ref.ambiguous && ref.id.isNotBlank() && ref.id == eid && ref.kind in ROLLUP_ENTITY_KINDS
                    }
                }
            }
            scope.startsWith("topic:") -> active.filter { m -> m.tags.any { topicScopeKey(it) == scope } }
            else -> emptyList()
        }
    }

    private suspend fun summaryCall(period: String, label: String, material: String): String {
        val (name, user) = names()
        val system = fill(behaviour().prompt("summary_system"), mapOf("name" to name, "user" to user, "period" to period))
        val prompt = buildString {
            appendLine("Summarise $label.")
            appendLine()
            appendLine(material)
        }
        val r = router.call("summary", listOf(ChatMessage("system", system), ChatMessage("user", prompt)))
        val text = r.text.trim().removeSurrounding("\"").trim().take(1200)
        check(text.isNotBlank()) { "Blank $period summary" }
        return text
    }

    /** What a period's account is written from: its messages for a day, the shorter accounts for the rest. */
    private fun material(s: Summary, now: Long): String? = material(s.period, s.start, s.end, now, s)

    private fun material(period: String, start: Long, end: Long, now: Long, summary: Summary? = null): String? {
        val guard = router.exclusions()
        fun parts(l: List<Summary>) = l.sortedBy { it.start }
            .mapNotNull { s -> guard.usable(s.text)?.takeIf { s.text.isNotBlank() }?.let { "${dayLabel(s.start)}: $it" } }
            .joinToString("\n").ifBlank { null }
        return when (period) {
            "day" -> {
                val msgs = if (summary != null && summary.sourceMsgIds.isNotEmpty()) {
                    val picked = summary.sourceMsgIds.distinct().mapNotNull { store.message(it) }
                        .sortedWith(compareBy({ time(it) }, { it.id }))
                    capturable(picked, now)
                } else {
                    capturable(store.messagesBetween(start, end), now)
                }
                val (name, user) = names()
                if (msgs.size < 2) null else guard.usable(lines(msgs, name, user, ids = false))
            }
            "week" -> parts(store.summaries().filter { it.period == "day" && it.start in start until end && !it.needsRewrite })
            "topic", "entity" -> {
                val mems = summary?.sourceMemIds.orEmpty().distinct().mapNotNull { store.memory(it) }
                    .filter { it.supersededBy == null }
                mems.mapNotNull { m -> guard.usable(memoryGuardText(m))?.takeIf { it.isNotBlank() } }
                    .joinToString("\n").ifBlank { null }
            }
            else -> {
                val summaries = store.summaries().filter { !it.needsRewrite }
                // A week belongs to the month its Thursday falls in.
                parts(summaries.filter { it.period == "week" && thursdayOf(it.start) in start until end }
                    .ifEmpty { summaries.filter { it.period == "day" && it.start in start until end } })
            }
        }
    }

    private fun thursdayOf(weekStart: Long): Long =
        clock.zoned(weekStart).toLocalDate().plusDays(3).atStartOfDay(clock.zone()).toInstant().toEpochMilli()

    private fun periodLabel(s: Summary): String = periodLabel(s.period, s.start, s.scopeKey)

    private fun periodLabel(period: String, start: Long, scopeKey: String = "") = when (period) {
        "day" -> dayLabel(start)
        "week" -> "the week of ${dayLabel(start)}"
        "month" -> clock.zoned(start).format(MONTH)
        "topic", "entity" -> scopeKey.ifBlank { period }
        else -> clock.zoned(start).format(MONTH)
    }

    /**
     * Writes accounts that mentioned something since forgotten again, from what they were first written from. The old
     * account never leaves the phone. Days go first, because weeks and months are written from them.
     */
    suspend fun rewriteFlagged(): Int {
        var n = 0
        val now = clock.now()
        val order = listOf("day", "week", "month", "topic", "entity")
        for (s in store.summaries().filter { it.needsRewrite }.sortedBy { order.indexOf(it.period).let { idx -> if (idx < 0) Int.MAX_VALUE else idx } }) {
            val text = material(s, now)?.let { summaryCall(s.period, periodLabel(s), it) }.orEmpty()
            val current = store.summaries().firstOrNull { it.id == s.id && it.needsRewrite && it.text == s.text } ?: continue
            // With nothing left to write from, or an account that still says it, the words go.
            val guard = router.exclusions()
            val said = Recall.matchesTombstone(text, null, null, store.tombstones(), 0.85) || guard.states(text)
            val finalText = if (said) "" else text
            if (s.period in ROLLUP_PERIODS) {
                val liveMems = s.sourceMemIds.distinct().mapNotNull { store.memory(it) }
                    .filter { it.supersededBy == null }
                val allowedIds = liveMems.filter { guard.usable(memoryGuardText(it)) != null }.map { it.id }
                store.updateSummary(current.copy(
                    text = finalText, needsRewrite = false, embedding = null, embedModel = null,
                    sourceMemIds = allowedIds, contentHash = consolidator.rollupHash(liveMems),
                ))
            } else {
                store.updateSummary(current.copy(text = finalText, needsRewrite = false, embedding = null, embedModel = null))
            }
            if (finalText.isBlank()) store.index().purgeIndexFor(IndexItemType.SUMMARY, current.id)
            else store.index().upsertFts(IndexItemType.SUMMARY, current.id, current.scopeKey.ifBlank { current.period }, finalText, current.scopeKey)
            n++
        }
        return n
    }

    /**
     * The curator: merges duplicates, and updates or adds facts only with evidence from messages
     * since the last curation. It never deletes; only you do that.
     */
    suspend fun curate(): Int {
        val now = clock.now()
        val since = store.get(KEY_CURATED_AT)?.toLongOrNull() ?: 0L
        val changed = store.memories().filter { it.updatedAt > since }
        val msgs = capturable(store.messagesBetween(since, now + 1), now).takeLast(200)
        if (changed.isEmpty() && msgs.isEmpty()) { store.put(KEY_CURATED_AT, now.toString()); return 0 }
        val (name, user) = names()
        val related = (changed + relatedMemories(changed.joinToString(" ") { it.text })).distinctBy { it.id }.take(80)
        val prompt = buildString {
            appendLine("Today is ${dateTime(now)}.")
            appendLine()
            appendLine("MEMORIES (#id [kind; about; importance] text). Ones marked * changed today.")
            related.forEach { m -> appendLine("#${m.id}${if (m in changed) "*" else ""} [${m.kind}; ${m.about}; ${m.importance}${guessMark(m)}] ${m.text}") }
            appendLine()
            appendLine("TODAY'S MESSAGES")
            appendLine(lines(msgs, name, user).ifBlank { "(none)" })
        }
        val system = fill(behaviour().prompt("curate_system"), mapOf("name" to name, "user" to user))
        val r = router.call("curate", listOf(ChatMessage("system", system), ChatMessage("user", prompt)))
        val n = applyCuration(r.text, msgs, now)
        store.put(KEY_CURATED_AT, now.toString())
        return n
    }

    fun applyCuration(text: String, msgs: List<Message>, now: Long): Int {
        val o = checkNotNull(extractJsonObject(text)) { "Couldn't read curation output" }
        val ops = o.modelObjects("ops") { op ->
            when (op.str("op").lowercase()) {
                "merge" -> op.long("keep") != null && op.longs("drop").isNotEmpty()
                "update" -> op.long("id") != null && op.str("text").isNotBlank()
                "add" -> op.str("text").isNotBlank()
                "importance" -> op.long("id") != null && op.int("importance") != null
                else -> false
            }
        }
        val byId = msgs.associateBy { it.id }
        val tombs = store.tombstones()
        val guard = router.exclusions()
        val c = cfg()
        var n = 0
        for (op in ops) {
            val sources = op.longs("sources").filter { byId[it]?.role == Role.USER }
            when (op.str("op").lowercase()) {
                "merge" -> {
                    val keep = op.long("keep")?.let { store.memory(it) } ?: continue
                    val drops = op.longs("drop").mapNotNull { store.memory(it) }
                        .filter { it.id != keep.id && !it.pinned && it.isGuess == keep.isGuess && (Words.overlap(it.text, keep.text) >= 0.5 || (it.about.isNotBlank() && it.about.equals(keep.about, true))) }
                    if (drops.isEmpty()) continue
                    val txt = op.str("text").trim().takeIf { it.isNotBlank() }?.take(280)?.takeIf { !guard.states(it) } ?: keep.text
                    // Two memories of the same messages were still only said once.
                    val counted = keep.sourceIds.toMutableSet()
                    val mentions = keep.mentions + drops.sumOf { d ->
                        val news = d.sourceIds.isEmpty() || d.sourceIds.any { it !in counted }
                        counted += d.sourceIds
                        if (news) d.mentions else 0
                    }
                    val mergedKeep = keep.copy(
                        text = txt, importance = (drops.map { it.importance } + keep.importance).max(),
                        strength = (drops.map { it.strength } + keep.strength).max(), mentions = mentions,
                        sourceIds = (keep.sourceIds + drops.flatMap { it.sourceIds }).distinct(),
                        derivedFrom = (keep.derivedFrom + drops.flatMap { it.derivedFrom }).distinct(),
                        pinned = keep.pinned || drops.any { it.pinned }, neverForget = keep.neverForget || drops.any { it.neverForget },
                        protected = keep.protected || drops.any { it.protected },
                        updatedAt = now, embedding = if (txt == keep.text) keep.embedding else null,
                        embedModel = if (txt == keep.text) keep.embedModel else null,
                        tags = (keep.tags + drops.flatMap { it.tags }).distinct(),
                        entityRefs = (keep.entityRefs + drops.flatMap { it.entityRefs }).distinct(),
                        version = keep.version + 1,
                    )
                    store.updateMemory(mergedKeep)
                    // Anything worked out from a merged memory now hangs off the one kept.
                    store.memories().filter { m -> m.derivedFrom.any { d -> drops.any { it.id == d } } }.forEach { m ->
                        store.updateMemory(m.copy(derivedFrom = (m.derivedFrom.filter { d -> drops.none { it.id == d } } + keep.id).distinct()))
                    }
                    store.deleteMemories(drops.map { it.id })
                    drops.forEach { consolidator.onMemoryChangedOrForgotten(it.id) }
                    consolidator.onMemoryChangedOrForgotten(keep.id)
                    consolidator.indexMemory(mergedKeep, guard)
                    n++
                }
                "update" -> {
                    val m = op.long("id")?.let { store.memory(it) } ?: continue
                    val txt = op.str("text").trim().take(280)
                    if (txt.isBlank() || sources.isEmpty() || m.source == Memory.SOURCE_YOU) continue
                    if (forgotten(txt, tombs, guard)) continue
                    if (m.kind == Memory.KIND_FACT || m.kind == Memory.KIND_PREFERENCE) {
                        val told = sources.mapNotNull { byId[it] }
                        if (MemoryClaims.tentative(told)) continue
                        if (WrongRule(m.text, txt) { false }.differs) claims.keepPast(m, told.maxOf { it.createdAt }, false, sources)
                    }
                    val updatedMem = m.copy(text = txt, updatedAt = now, sourceIds = (m.sourceIds + sources).distinct(),
                        source = if (m.isGuess) Memory.SOURCE_CHAT else m.source,
                        eventAt = op.date("event_date") ?: m.eventAt, embedding = null, embedModel = null,
                        version = m.version + 1)
                    store.updateMemory(updatedMem)
                    consolidator.onMemoryChangedOrForgotten(m.id)
                    consolidator.indexMemory(updatedMem, guard)
                    n++
                }
                "add" -> {
                    val txt = op.str("text").trim().take(280)
                    val from = op.longs("from").filter { store.memory(it) != null }
                    if (txt.isBlank() || (sources.isEmpty() && from.isEmpty())) continue
                    if (forgotten(txt, tombs, guard)) continue
                    val kind = op.str("kind").lowercase().takeIf { it in Memory.KINDS } ?: Memory.KIND_FACT
                    if (store.memories().any { it.isDuplicate(kind, txt, c.duplicateOverlap) }) continue
                    val importance = (op.int("importance") ?: 3).coerceIn(1, 10)
                    val added = Memory(
                        kind = kind,
                        about = op.str("about").take(60), text = txt, importance = importance,
                        strength = forgetting.initialStrength(importance), createdAt = now, sourceIds = sources,
                        source = Memory.SOURCE_CURATOR, derivedFrom = from, protected = isProtected(txt),
                        memoryType = parseMemoryType(op.str("memory_type")),
                        confidence = parseConfidence(op.str("confidence")),
                        validFrom = op.timestamp("valid_from"),
                        validUntil = op.timestamp("valid_until"),
                        tags = op.strings("tags"), entityRefs = op.entityRefs("entity_refs"),
                        eventAt = op.date("event_date"),
                    )
                    val newId = store.addMemory(added)
                    consolidator.indexMemory(added.copy(id = newId), guard)
                    n++
                }
                "importance" -> {
                    val m = op.long("id")?.let { store.memory(it) } ?: continue
                    val v = op.int("importance") ?: continue
                    // A night's curation nudges importance by at most two.
                    val nv = v.coerceIn(m.importance - 2, m.importance + 2).coerceIn(1, 10)
                    if (nv != m.importance) { store.updateMemory(m.copy(importance = nv)); n++ }
                }
            }
        }
        return n
    }

    /** Plans whose day has passed become events; the curator can then update them from what was said. */
    fun pastPlans() {
        val today = clock.startOfToday()
        store.memories().filter { it.kind == Memory.KIND_PLAN && it.eventAt != null && it.eventAt < today }
            .forEach { store.updateMemory(it.copy(kind = Memory.KIND_EVENT)) }
    }

    /** Embeds memories and summaries that have no vector from the current embedding model. */
    suspend fun embedMissing(limit: Int = 64): Int {
        val model = runCatching { router.jobConfig("embed").model }.getOrNull() ?: return 0
        val guard = router.exclusions()
        val mems = store.memories().filter { (it.embedding == null || it.embedModel != model) && !guard.states("${it.about}: ${it.text}") }.take(limit)
        val sums = store.summaries().filter { !it.needsRewrite && it.text.isNotBlank() && (it.embedding == null || it.embedModel != model) && !guard.states(it.text) }
            .take((limit - mems.size).coerceAtLeast(0))
        if (mems.isEmpty() && sums.isEmpty()) return 0
        val r = router.embed(mems.map { "${it.about}: ${it.text}" } + sums.map { it.text })
        check(r.vectors.size == mems.size + sums.size) { "Unexpected embedding count" }
        // A vector belongs to the words it was made from, so one that comes back after they changed is dropped.
        store.transaction {
            mems.forEachIndexed { i, m ->
                store.memory(m.id)?.takeIf { it.text == m.text && it.about == m.about }
                    ?.let { store.updateMemory(it.copy(embedding = r.vectors[i], embedModel = r.model)) }
            }
            val now = store.summaries().associateBy { it.id }
            sums.forEachIndexed { i, s ->
                now[s.id]?.takeIf { it.text == s.text && !it.needsRewrite }
                    ?.let { store.updateSummary(it.copy(embedding = r.vectors[mems.size + i], embedModel = r.model)) }
            }
        }
        return mems.size + sums.size
    }

    // ---- what you do in the memory screen ----

    /** Everything that would go if [id] were deleted: it and whatever was worked out from it. */
    fun withDerived(id: Long): List<Memory> {
        val all = store.memories()
        val out = linkedMapOf<Long, Memory>()
        val queue = ArrayDeque(listOf(id))
        while (queue.isNotEmpty()) {
            val next = queue.removeFirst()
            if (next in out) continue
            val m = all.firstOrNull { it.id == next } ?: continue
            out[next] = m
            all.filter { next in it.derivedFrom }.forEach { queue.add(it.id) }
        }
        return out.values.toList()
    }

    /** Deletes a memory and everything derived from it, and remembers never to learn them again. */
    fun delete(id: Long): Int = holdForget(id)?.memories?.size ?: 0

    /**
     * Deletes a memory and everything derived from it, and remembers never to learn them again, returning
     * what went so the same forget can be put back with [undoForget] while the Undo message is up.
     */
    @Synchronized
    fun holdForget(id: Long): Forgotten? = store.transaction {
        val gone = withDerived(id)
        if (gone.isEmpty()) return@transaction null
        val now = clock.now()
        val past = gone.flatMap { m -> claims.stored(m.id).map { Tombstone(text = it.text, about = m.about, deletedAt = now) } }
            .distinctBy { it.text }.map { store.addTombstone(it) }
        val tombstoneIds = past + gone.map { store.addTombstone(Tombstone(text = it.text, about = it.about, deletedAt = now, embedding = it.embedding, embedModel = it.embedModel)) }
        val beforeFlagged = store.summaries().filter { !it.needsRewrite }.map { it.id }.toSet()
        store.deleteMemories(gone.map { it.id })
        gone.forEach { consolidator.onMemoryChangedOrForgotten(it.id) }
        for (s in store.summaries()) {
            if (s.needsRewrite) continue
            val hit = gone.any { m ->
                summaryMentions(s.text, m.text) || namedIn(s.text, m.about) ||
                    (s.embedding != null && m.embedding != null && s.embedModel == m.embedModel && Vectors.cosine(s.embedding, m.embedding) >= 0.8)
            }
            if (hit) store.updateSummary(s.copy(needsRewrite = true, embedding = null, embedModel = null))
        }
        val flagged = store.summaries().filter { it.needsRewrite && it.id in beforeFlagged }.map { it.id }
        Exclusions.bump(store)
        Forgotten(gone, tombstoneIds, flagged)
    }

    /** Puts back everything [holdForget] removed, exactly as it was; false once it is already back. */
    @Synchronized
    fun undoForget(forgotten: Forgotten): Boolean = store.transaction {
        val present = store.memoriesIncludingPending().map { it.id }.toSet()
        val absent = forgotten.memories.filter { it.id !in present }
        if (absent.isEmpty()) return@transaction false
        absent.forEach { store.restoreMemory(it) }
        forgotten.tombstoneIds.forEach { store.deleteTombstone(it) }
        Exclusions.bump(store)
        val guard = Exclusions.guard(store)
        absent.forEach { consolidator.indexMemory(it, guard) }
        DetailForgetting.clearFlags(store, forgotten.summariesFlagged)
        true
    }

    private fun summaryMentions(summary: String, fact: String): Boolean {
        val f = Words.tokens(fact).toSet()
        if (f.isEmpty()) return false
        val s = Words.tokens(summary).toSet()
        return f.intersect(s).size.toDouble() / f.size >= 0.5
    }

    /** A deleted memory about a named person or place flags any summary that names them. */
    private fun namedIn(summary: String, about: String): Boolean {
        val name = about.trim()
        if (name.isEmpty() || !name.first().isUpperCase()) return false
        return Regex("\\b" + Regex.escape(name) + "\\b", RegexOption.IGNORE_CASE).containsMatchIn(summary)
    }

    /** Lets it learn something you once deleted. */
    fun allowAgain(tombstoneId: Long) = store.transaction {
        store.deleteTombstone(tombstoneId)
        Exclusions.bump(store)
    }

    /** Your correction always wins: it replaces the text and makes the memory strong. */
    fun edit(id: Long, text: String, importance: Int, pinned: Boolean, neverForget: Boolean): Memory? {
        val m = store.memory(id) ?: return null
        val now = clock.now()
        val changedText = text.trim() != m.text
        val updated = forgetting.grow(m, if (changedText) cfg().correctionGrowth else 1.0, now).copy(
            text = text.trim().take(280), importance = importance.coerceIn(1, 10), pinned = pinned, neverForget = neverForget,
            source = if (changedText) Memory.SOURCE_YOU else m.source,
            embedding = if (changedText) null else m.embedding, embedModel = if (changedText) null else m.embedModel,
            protected = m.protected || isProtected(text),
            version = m.version + 1,
        )
        store.updateMemory(updated)
        consolidator.onMemoryChangedOrForgotten(id)
        consolidator.indexMemory(updated, Exclusions.guard(store))
        // Round 4, A8.2: a user edit increments the memory's own version so conditional Undo leaves it alone.
        if (updated.text != m.text || updated.importance != m.importance || updated.pinned != m.pinned ||
            updated.neverForget != m.neverForget) LinkReturn.bumpMemoryVersion(store, id)
        return updated
    }

    fun addByYou(text: String, kind: String, about: String, importance: Int): Long {
        val now = clock.now()
        val imp = importance.coerceIn(1, 10)
        val id = store.addMemory(Memory(kind = kind.takeIf { it in Memory.KINDS } ?: Memory.KIND_FACT, about = about.trim().take(60),
            text = text.trim().take(280), importance = imp, strength = forgetting.initialStrength(imp) * 4,
            createdAt = now, source = Memory.SOURCE_YOU, protected = isProtected(text)))
        store.memory(id)?.let { consolidator.indexMemory(it, Exclusions.guard(store)) }
        return id
    }

    // ---- formatting ----

    private fun lines(msgs: List<Message>, name: String, user: String, ids: Boolean = true): String {
        var lastDay = ""
        return msgs.joinToString("\n") { m ->
            val at = time(m)
            val day = dayLabel(at)
            val head = if (day != lastDay) { lastDay = day; "-- $day --\n" } else ""
            val who = if (m.role == Role.USER) user else name
            val t = if (m.kind == Message.KIND_REACTION) "(reacted ${m.text})" else shown(m)
            head + (if (ids) "[#${m.id}] " else "") + "${clock.zoned(at).format(HM)} $who: $t"
        }
    }

    private fun dayLabel(at: Long) = clock.zoned(at).toLocalDate().format(DAY)
    private fun dateTime(at: Long) = clock.zoned(at).format(DATETIME)

    private fun JsonObject.str(k: String) = (this[k] as? JsonPrimitive)?.content ?: ""
    private fun JsonObject.int(k: String) = (this[k] as? JsonPrimitive)?.let { it.intOrNull ?: it.content.toDoubleOrNull()?.toInt() }
    private fun JsonObject.long(k: String) = (this[k] as? JsonPrimitive)?.let { it.longOrNull ?: it.content.trim('#').toLongOrNull() }
    private fun JsonObject.bool(k: String) = (this[k] as? JsonPrimitive)?.let { it.booleanOrNull ?: (it.content == "true") } ?: false
    private fun JsonObject.longs(k: String): List<Long> = when (val v = this[k]) {
        is JsonArray -> v.mapNotNull { (it as? JsonPrimitive)?.let { p -> p.longOrNull ?: p.content.trim('#').toLongOrNull() } }
        is JsonPrimitive -> listOfNotNull(v.longOrNull ?: v.content.trim('#').toLongOrNull())
        else -> emptyList()
    }
    private fun JsonObject.strings(k: String): List<String> = when (val v = this[k]) {
        is JsonArray -> v.mapNotNull { (it as? JsonPrimitive)?.content?.trim()?.takeIf { s -> s.isNotEmpty() } }
        is JsonPrimitive -> v.content.trim().takeIf { it.isNotEmpty() }?.let { listOf(it) } ?: emptyList()
        else -> emptyList()
    }
    private fun JsonObject.entityRefs(k: String): List<EntityRef> = when (val v = this[k]) {
        is JsonArray -> v.mapNotNull { el ->
            val obj = el as? JsonObject ?: return@mapNotNull null
            val kind = obj.str("kind").trim()
            val id = obj.str("id").trim()
            if (kind.isEmpty() || id.isEmpty()) null else EntityRef(kind, id, obj.bool("ambiguous"))
        }
        is JsonObject -> {
            val kind = v.str("kind").trim()
            val id = v.str("id").trim()
            if (kind.isEmpty() || id.isEmpty()) emptyList() else listOf(EntityRef(kind, id, v.bool("ambiguous")))
        }
        else -> emptyList()
    }
    private fun JsonObject.timestamp(k: String): Long? {
        val p = this[k] as? JsonPrimitive ?: return null
        p.longOrNull?.let { return it }
        val raw = p.content.trim()
        if (raw.isEmpty()) return null
        raw.toLongOrNull()?.let { return it }
        return runCatching { LocalDate.parse(raw.take(10)).atStartOfDay(clock.zone()).toInstant().toEpochMilli() }.getOrNull()
    }
    private fun parseMemoryType(raw: String, fallback: MemoryType = MemoryType.SEMANTIC): MemoryType =
        MemoryType.values().firstOrNull { it.name.equals(raw.trim(), ignoreCase = true) } ?: fallback
    private fun parseConfidence(raw: String, fallback: Confidence = Confidence.ASSERTED): Confidence =
        Confidence.values().firstOrNull { it.name.equals(raw.trim(), ignoreCase = true) } ?: fallback
    private fun JsonObject.date(k: String): Long? = str(k).trim().takeIf { it.isNotEmpty() }?.let {
        runCatching { LocalDate.parse(it.take(10)).atStartOfDay(clock.zone()).toInstant().toEpochMilli() }.getOrNull()
    }

    companion object {
        const val KEY_CAPTURED = "memory.captured_through"
        const val KEY_CAPTURE_NOW = "memory.capture_now"
        const val KEY_NIGHTLY_DONE = "memory.nightly_done"
        const val KEY_CURATED_AT = "memory.curated_at"
        const val KEY_CAPTURE_WAIT = "memory.capture_wait"
        const val CAPTURE_RETRY_MS = 30 * 60_000L
        const val KEY_NIGHTLY_WAIT = "memory.nightly_wait"
        /** Set when their memory was deleted: nothing said before it is learned or summed up again. */
        const val KEY_STARTS_AT = "memory.starts_at"

        /** Empties what they remember, keeping what was forgotten on purpose because the chat still says it. */
        internal fun forgetAll(store: Store) {
            val messages = store.messagesAfter(0)
            val from = messages.maxOfOrNull { it.createdAt }?.plus(1)?.toString() ?: store.get(KEY_STARTS_AT)
            val captured = messages.maxOfOrNull { it.id }?.toString()
            val nightly = store.get(KEY_NIGHTLY_DONE)
            Exclusions.keepThrough(store) {
                store.wipe("memory")
                store.deleteKvPrefix("memory.")
            }
            store.put(KEY_STARTS_AT, from)
            store.put(KEY_CURATED_AT, from)
            store.put(KEY_CAPTURED, captured)
            store.put(KEY_NIGHTLY_DONE, nightly)
        }
        private val DAY = DateTimeFormatter.ofPattern("EEEE d MMMM yyyy", Locale.ENGLISH)
        private val MONTH = DateTimeFormatter.ofPattern("MMMM yyyy", Locale.ENGLISH)
        private val HM = DateTimeFormatter.ofPattern("HH:mm", Locale.ENGLISH)
        private val DATETIME = DateTimeFormatter.ofPattern("EEEE d MMMM yyyy, HH:mm", Locale.ENGLISH)
        private val ROLLUP_PERIODS = setOf("topic", "entity")
        private val ROLLUP_ENTITY_KINDS = setOf("person", "activity", "interest", "home")
    }
}

internal fun Memory.isDuplicate(kind: String, text: String, threshold: Double): Boolean =
    this.kind == kind && Words.tokens(this.text).toSet().intersect(Words.tokens(text).toSet()).size > 1 &&
        Words.overlap(this.text, text) >= threshold

internal fun Message.isCaptureCandidate() =
    deletedAt == null && role != Role.SYSTEM && kind != Message.KIND_NOTICE && kind != Message.KIND_CRISIS

internal fun captureCandidates(store: Store, since: Long): List<Message> =
    store.messagesAfter(since).filter { it.isCaptureCandidate() }.sortedBy { it.id }

/** The candidates are in ID order; a pending bubble blocks the cursor from passing its ID. */
internal fun List<Message>.deliveredCapturePrefix(now: Long): List<Message> =
    takeWhile { it.visibleAt(now) }
