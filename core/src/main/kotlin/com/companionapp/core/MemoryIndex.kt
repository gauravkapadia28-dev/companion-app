package com.companionapp.core

import kotlinx.serialization.Serializable

object IndexItemType {
    const val MSG = "msg"
    const val EPISODE = "episode"
    const val MEMORY = "memory"
    const val SUMMARY = "summary"
}

@Serializable
data class ConversationEpisode(
    val id: Long = 0,
    val startMsgId: Long,
    val endMsgId: Long,
    val startAt: Long,
    val endAt: Long,
    val localDate: String,
    val zoneId: String? = null,
    val messageCount: Int = 0,
    val label: String = "",
    val status: String = "open", // "open" | "settled" | "cancelled" | "superseded"
    val eventKey: String = "",
    val summaryText: String = "",
    val needsReindex: Boolean = false,
    @kotlinx.serialization.Transient val embedding: FloatArray? = null,
    val embedModel: String? = null,
)

@Serializable
data class ItemTag(
    val itemType: String,
    val itemId: Long,
    val tag: String,
    val source: String = "auto", // "auto" | "llm" | "user"
    val weight: Double = 1.0,
)

@Serializable
data class ItemEntity(
    val itemType: String,
    val itemId: Long,
    val entityKind: String,
    val entityId: String,
    val ambiguous: Boolean = false,
)

@Serializable
data class ItemTemporal(
    val itemType: String,
    val itemId: Long,
    val resolvedDate: String, // "YYYY-MM-DD"
    val precision: String = "day", // "exact" | "day" | "range" | "vague"
    val anchorText: String = "",
)

data class FtsHit(val itemType: String, val itemId: Long, val bm25Score: Double)

@Serializable
data class MemoryRefRecord(
    val id: Long,
    val version: Int,
    val recollection: String, // "SURE" | "HEDGE" | "ASK_AGAIN" | "REDACTED"
    val score: Double,
)

/** Single authoritative provenance source (#28), persisted in SQLite table exchange_provenance. */
@Serializable
data class ExchangeProvenance(
    val exchangeId: Long,
    val createdAt: Long,
    val contextMode: String,
    val tokenBudget: Int,
    val tokensUsed: Int,
    val quotedMsgIds: List<Long> = emptyList(),
    val retrievedMsgIds: List<Long> = emptyList(),
    val memoryRefs: List<MemoryRefRecord> = emptyList(),
    val summaryIds: List<Long> = emptyList(),
    val profileFactIds: List<String> = emptyList(),
    val lifeDates: List<String> = emptyList(),
    val disambiguated: Boolean = false,
    val clarifyReason: String = "",
)

@Serializable
data class BondEvent(
    val id: Long = 0,
    val localDate: String,
    val exchangeId: Long? = null,
    val sourceMsgId: Long? = null,
    val dimension: String, // "familiarity" | "trust" | "warmth" | "playfulness"
    val delta: Double,
    val reason: String,
    val createdAt: Long,
    val revertedAt: Long? = null,
)

@Serializable
data class IndexState(
    val indexName: String,
    val schemaRev: Int,
    val lastItemId: Long = 0,
    val dirtyCount: Int = 0,
    val rebuiltAt: Long = 0,
)

interface StoreIndex {
    fun saveEpisode(ep: ConversationEpisode): Long
    fun episode(id: Long): ConversationEpisode?
    fun latestEpisode(): ConversationEpisode?
    fun episodes(limit: Int = 200): List<ConversationEpisode>
    fun episodesByEventKey(eventKey: String): List<ConversationEpisode>
    fun episodesByDate(localDate: String): List<ConversationEpisode>

    fun replaceItemTags(itemType: String, itemId: Long, tags: List<ItemTag>)
    fun tagsForItem(itemType: String, itemId: Long): List<ItemTag>
    fun itemsByTags(tags: Collection<String>, itemType: String? = null): List<Pair<String, Long>>

    fun replaceItemEntities(itemType: String, itemId: Long, entities: List<ItemEntity>)
    fun entitiesForItem(itemType: String, itemId: Long): List<ItemEntity>
    fun itemsByEntities(entities: Collection<Pair<String, String>>, itemType: String? = null): List<Pair<String, Long>>

    fun replaceItemTemporal(itemType: String, itemId: Long, anchors: List<ItemTemporal>)
    fun temporalForItem(itemType: String, itemId: Long): List<ItemTemporal>
    fun itemsByDates(dates: Collection<String>, itemType: String? = null): List<Pair<String, Long>>

    fun upsertFts(itemType: String, itemId: Long, titleOrAbout: String, body: String, tagsText: String)
    fun deleteFts(itemType: String, itemId: Long)
    /** Returns hits ordered by descending positive BM25 score (`bm25Score >= 0.0`, higher = better match). */
    fun searchFts(query: String, itemTypes: Set<String> = emptySet(), limit: Int = 50): List<FtsHit>

    fun purgeIndexFor(itemType: String, itemId: Long)

    fun saveProvenance(p: ExchangeProvenance)
    fun provenance(exchangeId: Long): ExchangeProvenance?
    fun provenancesReferencingMemory(memoryId: Long): List<ExchangeProvenance>
    fun provenancesReferencingMessage(messageId: Long): List<ExchangeProvenance>

    fun addBondEvent(e: BondEvent): Long
    fun bondEventsOn(localDate: String, includeReverted: Boolean = false): List<BondEvent>
    fun bondEventsForMessage(sourceMsgId: Long): List<BondEvent>
    fun revertBondEvents(ids: Collection<Long>, at: Long)

    fun indexState(name: String): IndexState?
    fun saveIndexState(state: IndexState)
}

class ReadOnlyStoreIndex(private val delegate: StoreIndex) : StoreIndex {
    override fun saveEpisode(ep: ConversationEpisode): Long = 0L
    override fun episode(id: Long): ConversationEpisode? = delegate.episode(id)
    override fun latestEpisode(): ConversationEpisode? = delegate.latestEpisode()
    override fun episodes(limit: Int): List<ConversationEpisode> = delegate.episodes(limit)
    override fun episodesByEventKey(eventKey: String): List<ConversationEpisode> = delegate.episodesByEventKey(eventKey)
    override fun episodesByDate(localDate: String): List<ConversationEpisode> = delegate.episodesByDate(localDate)

    override fun replaceItemTags(itemType: String, itemId: Long, tags: List<ItemTag>) = Unit
    override fun tagsForItem(itemType: String, itemId: Long): List<ItemTag> = delegate.tagsForItem(itemType, itemId)
    override fun itemsByTags(tags: Collection<String>, itemType: String?): List<Pair<String, Long>> =
        delegate.itemsByTags(tags, itemType)

    override fun replaceItemEntities(itemType: String, itemId: Long, entities: List<ItemEntity>) = Unit
    override fun entitiesForItem(itemType: String, itemId: Long): List<ItemEntity> = delegate.entitiesForItem(itemType, itemId)
    override fun itemsByEntities(entities: Collection<Pair<String, String>>, itemType: String?): List<Pair<String, Long>> =
        delegate.itemsByEntities(entities, itemType)

    override fun replaceItemTemporal(itemType: String, itemId: Long, anchors: List<ItemTemporal>) = Unit
    override fun temporalForItem(itemType: String, itemId: Long): List<ItemTemporal> = delegate.temporalForItem(itemType, itemId)
    override fun itemsByDates(dates: Collection<String>, itemType: String?): List<Pair<String, Long>> =
        delegate.itemsByDates(dates, itemType)

    override fun upsertFts(itemType: String, itemId: Long, titleOrAbout: String, body: String, tagsText: String) = Unit
    override fun deleteFts(itemType: String, itemId: Long) = Unit
    override fun searchFts(query: String, itemTypes: Set<String>, limit: Int): List<FtsHit> =
        delegate.searchFts(query, itemTypes, limit)

    override fun purgeIndexFor(itemType: String, itemId: Long) = Unit

    override fun saveProvenance(p: ExchangeProvenance) = Unit
    override fun provenance(exchangeId: Long): ExchangeProvenance? = delegate.provenance(exchangeId)
    override fun provenancesReferencingMemory(memoryId: Long): List<ExchangeProvenance> =
        delegate.provenancesReferencingMemory(memoryId)
    override fun provenancesReferencingMessage(messageId: Long): List<ExchangeProvenance> =
        delegate.provenancesReferencingMessage(messageId)

    override fun addBondEvent(e: BondEvent): Long = 0L
    override fun bondEventsOn(localDate: String, includeReverted: Boolean): List<BondEvent> =
        delegate.bondEventsOn(localDate, includeReverted)
    override fun bondEventsForMessage(sourceMsgId: Long): List<BondEvent> = delegate.bondEventsForMessage(sourceMsgId)
    override fun revertBondEvents(ids: Collection<Long>, at: Long) = Unit

    override fun indexState(name: String): IndexState? = delegate.indexState(name)
    override fun saveIndexState(state: IndexState) = Unit
}

class InMemoryIndex : StoreIndex {

    data class Snapshot(
        val episodes: Map<Long, ConversationEpisode>,
        val nextEpId: Long,
        val tags: Map<Pair<String, Long>, List<ItemTag>>,
        val entities: Map<Pair<String, Long>, List<ItemEntity>>,
        val temporal: Map<Pair<String, Long>, List<ItemTemporal>>,
        val ftsDocs: Map<Pair<String, Long>, Triple<String, String, String>>,
        val provenances: Map<Long, ExchangeProvenance>,
        val bondEvents: List<BondEvent>,
        val nextBondId: Long,
        val states: Map<String, IndexState>,
    )

    private val episodes = LinkedHashMap<Long, ConversationEpisode>()
    private var nextEpId = 1L
    private val tags = LinkedHashMap<Pair<String, Long>, List<ItemTag>>()
    private val entities = LinkedHashMap<Pair<String, Long>, List<ItemEntity>>()
    private val temporal = LinkedHashMap<Pair<String, Long>, List<ItemTemporal>>()
    private val ftsDocs = LinkedHashMap<Pair<String, Long>, Triple<String, String, String>>()
    private val provenances = LinkedHashMap<Long, ExchangeProvenance>()
    private val bondEvents = mutableListOf<BondEvent>()
    private var nextBondId = 1L
    private val states = LinkedHashMap<String, IndexState>()

    private val episodeOrder = compareBy<ConversationEpisode>({ it.startAt }, { it.id })

    @Synchronized
    override fun saveEpisode(ep: ConversationEpisode): Long {
        val id: Long
        if (ep.id == 0L) {
            id = nextEpId++
            episodes[id] = ep.copy(id = id)
        } else {
            id = ep.id
            episodes[id] = ep
            if (ep.id >= nextEpId) nextEpId = ep.id + 1
        }
        return id
    }

    @Synchronized
    override fun episode(id: Long): ConversationEpisode? = episodes[id]

    @Synchronized
    override fun latestEpisode(): ConversationEpisode? = episodes.values.maxWithOrNull(episodeOrder)

    @Synchronized
    override fun episodes(limit: Int): List<ConversationEpisode> {
        if (limit <= 0) return emptyList()
        return episodes.values.sortedWith(episodeOrder.reversed()).take(limit)
    }

    @Synchronized
    override fun episodesByEventKey(eventKey: String): List<ConversationEpisode> =
        episodes.values.filter { it.eventKey == eventKey }.sortedWith(episodeOrder)

    @Synchronized
    override fun episodesByDate(localDate: String): List<ConversationEpisode> =
        episodes.values.filter { it.localDate == localDate }.sortedWith(episodeOrder)

    @Synchronized
    override fun replaceItemTags(itemType: String, itemId: Long, tags: List<ItemTag>) {
        val key = itemType to itemId
        if (tags.isEmpty()) {
            this.tags.remove(key)
        } else {
            this.tags[key] = tags.map { it.copy(tag = it.tag.trim().lowercase()) }
        }
    }

    @Synchronized
    override fun tagsForItem(itemType: String, itemId: Long): List<ItemTag> =
        tags[itemType to itemId] ?: emptyList()

    @Synchronized
    override fun itemsByTags(tags: Collection<String>, itemType: String?): List<Pair<String, Long>> {
        val wanted = tags.map { it.trim().lowercase() }.toSet()
        if (wanted.isEmpty()) return emptyList()
        val out = LinkedHashSet<Pair<String, Long>>()
        for ((key, list) in this.tags) {
            if (itemType != null && key.first != itemType) continue
            if (list.any { it.tag in wanted }) out.add(key)
        }
        return out.toList()
    }

    @Synchronized
    override fun replaceItemEntities(itemType: String, itemId: Long, entities: List<ItemEntity>) {
        val key = itemType to itemId
        if (entities.isEmpty()) this.entities.remove(key) else this.entities[key] = entities.toList()
    }

    @Synchronized
    override fun entitiesForItem(itemType: String, itemId: Long): List<ItemEntity> =
        entities[itemType to itemId] ?: emptyList()

    @Synchronized
    override fun itemsByEntities(entities: Collection<Pair<String, String>>, itemType: String?): List<Pair<String, Long>> {
        if (entities.isEmpty()) return emptyList()
        val wanted = entities.toSet()
        val out = LinkedHashSet<Pair<String, Long>>()
        for ((key, list) in this.entities) {
            if (itemType != null && key.first != itemType) continue
            if (list.any { (it.entityKind to it.entityId) in wanted }) out.add(key)
        }
        return out.toList()
    }

    @Synchronized
    override fun replaceItemTemporal(itemType: String, itemId: Long, anchors: List<ItemTemporal>) {
        val key = itemType to itemId
        if (anchors.isEmpty()) temporal.remove(key) else temporal[key] = anchors.toList()
    }

    @Synchronized
    override fun temporalForItem(itemType: String, itemId: Long): List<ItemTemporal> =
        temporal[itemType to itemId] ?: emptyList()

    @Synchronized
    override fun itemsByDates(dates: Collection<String>, itemType: String?): List<Pair<String, Long>> {
        if (dates.isEmpty()) return emptyList()
        val wanted = dates.toSet()
        val out = LinkedHashSet<Pair<String, Long>>()
        for ((key, list) in temporal) {
            if (itemType != null && key.first != itemType) continue
            if (list.any { it.resolvedDate in wanted }) out.add(key)
        }
        return out.toList()
    }

    @Synchronized
    override fun upsertFts(itemType: String, itemId: Long, titleOrAbout: String, body: String, tagsText: String) {
        ftsDocs[itemType to itemId] = Triple(titleOrAbout, body, tagsText)
    }

    @Synchronized
    override fun deleteFts(itemType: String, itemId: Long) {
        ftsDocs.remove(itemType to itemId)
    }

    @Synchronized
    override fun searchFts(query: String, itemTypes: Set<String>, limit: Int): List<FtsHit> {
        if (query.isBlank() || limit <= 0) return emptyList()
        val entries = ftsDocs.entries.filter { itemTypes.isEmpty() || it.key.first in itemTypes }
        if (entries.isEmpty()) return emptyList()
        val docs = entries.mapIndexed { i, entry ->
            val (title, body, tagsText) = entry.value
            (i.toLong() + 1L) to "$title\n$body\n$tagsText"
        }
        val scores = KeywordIndex(docs).search(query)
        return scores.entries
            .filter { it.value > 0.0 }
            .sortedByDescending { it.value }
            .mapNotNull { (key, score) ->
                val entry = entries[(key - 1L).toInt()]
                FtsHit(entry.key.first, entry.key.second, score)
            }
            .take(limit)
    }

    @Synchronized
    override fun purgeIndexFor(itemType: String, itemId: Long) {
        val key = itemType to itemId
        tags.remove(key)
        entities.remove(key)
        temporal.remove(key)
        ftsDocs.remove(key)
    }

    @Synchronized
    override fun saveProvenance(p: ExchangeProvenance) {
        provenances[p.exchangeId] = p
    }

    @Synchronized
    override fun provenance(exchangeId: Long): ExchangeProvenance? = provenances[exchangeId]

    @Synchronized
    override fun provenancesReferencingMemory(memoryId: Long): List<ExchangeProvenance> =
        provenances.values.filter { p -> p.memoryRefs.any { it.id == memoryId } }

    @Synchronized
    override fun provenancesReferencingMessage(messageId: Long): List<ExchangeProvenance> =
        provenances.values.filter { p -> messageId in p.quotedMsgIds || messageId in p.retrievedMsgIds }

    @Synchronized
    override fun addBondEvent(e: BondEvent): Long {
        val id: Long
        if (e.id == 0L) {
            id = nextBondId++
            bondEvents.add(e.copy(id = id))
        } else {
            id = e.id
            val idx = bondEvents.indexOfFirst { it.id == id }
            if (idx >= 0) bondEvents[idx] = e else bondEvents.add(e)
            if (id >= nextBondId) nextBondId = id + 1
        }
        return id
    }

    @Synchronized
    override fun bondEventsOn(localDate: String, includeReverted: Boolean): List<BondEvent> =
        bondEvents.filter { it.localDate == localDate && (includeReverted || it.revertedAt == null) }

    @Synchronized
    override fun bondEventsForMessage(sourceMsgId: Long): List<BondEvent> =
        bondEvents.filter { it.sourceMsgId == sourceMsgId }

    @Synchronized
    override fun revertBondEvents(ids: Collection<Long>, at: Long) {
        if (ids.isEmpty()) return
        val wanted = ids.toSet()
        for (i in bondEvents.indices) {
            val e = bondEvents[i]
            if (e.id in wanted && e.revertedAt == null) bondEvents[i] = e.copy(revertedAt = at)
        }
    }

    @Synchronized
    override fun indexState(name: String): IndexState? = states[name]

    @Synchronized
    override fun saveIndexState(state: IndexState) {
        states[state.indexName] = state
    }

    @Synchronized
    fun clearTypes(types: Set<String>) {
        if (types.isEmpty()) return
        tags.keys.removeAll { it.first in types }
        entities.keys.removeAll { it.first in types }
        temporal.keys.removeAll { it.first in types }
        ftsDocs.keys.removeAll { it.first in types }
    }

    @Synchronized
    fun clearEpisodes() {
        episodes.clear()
        nextEpId = 1L
    }

    @Synchronized
    fun clearProvenance() {
        provenances.clear()
    }

    @Synchronized
    fun clearBondEvents() {
        bondEvents.clear()
        nextBondId = 1L
    }

    @Synchronized
    fun hasAnyIndexData(table: String): Boolean = when (table) {
        "conversation_episodes" -> episodes.isNotEmpty()
        "item_tags" -> tags.isNotEmpty()
        "item_entities" -> entities.isNotEmpty()
        "item_temporal" -> temporal.isNotEmpty()
        "search_fts" -> ftsDocs.isNotEmpty()
        "exchange_provenance" -> provenances.isNotEmpty()
        "bond_events" -> bondEvents.isNotEmpty()
        "index_state" -> states.isNotEmpty()
        else -> false
    }

    @Synchronized
    fun snapshot(): Snapshot = Snapshot(
        episodes = LinkedHashMap(episodes),
        nextEpId = nextEpId,
        tags = tags.mapValues { it.value.toList() },
        entities = entities.mapValues { it.value.toList() },
        temporal = temporal.mapValues { it.value.toList() },
        ftsDocs = LinkedHashMap(ftsDocs),
        provenances = LinkedHashMap(provenances),
        bondEvents = bondEvents.toList(),
        nextBondId = nextBondId,
        states = LinkedHashMap(states),
    )

    @Synchronized
    fun restore(s: Snapshot) {
        episodes.clear()
        episodes.putAll(s.episodes)
        nextEpId = s.nextEpId
        tags.clear()
        tags.putAll(s.tags.mapValues { it.value.toList() })
        entities.clear()
        entities.putAll(s.entities.mapValues { it.value.toList() })
        temporal.clear()
        temporal.putAll(s.temporal.mapValues { it.value.toList() })
        ftsDocs.clear()
        ftsDocs.putAll(s.ftsDocs)
        provenances.clear()
        provenances.putAll(s.provenances)
        bondEvents.clear()
        bondEvents.addAll(s.bondEvents)
        nextBondId = s.nextBondId
        states.clear()
        states.putAll(s.states)
    }
}
