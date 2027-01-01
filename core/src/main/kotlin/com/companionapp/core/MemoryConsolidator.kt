package com.companionapp.core

import java.security.MessageDigest
import java.util.Locale

class MemoryConsolidator(
    private val store: Store,
    private val clock: Clock,
    private val cfg: () -> MemoryConfig = { MemoryConfig() },
) {
    fun indexMemory(m: Memory, guard: ExclusionGuard) {
        val safe = guard.usable("${m.about}: ${m.text}")
        val index = store.index()
        if (safe == null) {
            index.purgeIndexFor(IndexItemType.MEMORY, m.id)
            return
        }
        index.replaceItemTags(
            IndexItemType.MEMORY,
            m.id,
            m.tags.map { ItemTag(IndexItemType.MEMORY, m.id, it) },
        )
        index.replaceItemEntities(
            IndexItemType.MEMORY,
            m.id,
            m.entityRefs.map { ref ->
                ItemEntity(IndexItemType.MEMORY, m.id, ref.kind, ref.id, ref.ambiguous)
            },
        )
        val dates = listOfNotNull(m.eventAt, m.validFrom)
            .map { clock.zoned(it).toLocalDate().toString() }
            .distinct()
        index.replaceItemTemporal(
            IndexItemType.MEMORY,
            m.id,
            dates.map { ItemTemporal(IndexItemType.MEMORY, m.id, it) },
        )
        index.upsertFts(IndexItemType.MEMORY, m.id, m.about, safe, m.tags.joinToString(" "))
    }

    fun findDuplicate(candidate: Memory, existing: List<Memory>): Memory? {
        val c = cfg()
        return existing.firstOrNull { e ->
            e.supersededBy == null &&
                e.source != Memory.SOURCE_YOU &&
                (candidate.id == 0L || e.id != candidate.id) &&
                e.kind == candidate.kind &&
                !entityConflict(candidate.entityRefs, e.entityRefs) &&
                (
                    Words.overlap(candidate.text, e.text) >= c.duplicateOverlap ||
                        sameModelCosine(candidate, e) >= 0.88
                    )
        }
    }

    fun supersede(old: Memory, newId: Long, effectiveAt: Long) {
        store.updateMemory(
            old.copy(
                supersededBy = newId,
                validUntil = effectiveAt,
                updatedAt = clock.now(),
                version = old.version + 1,
            ),
        )
    }

    fun onMemoryChangedOrForgotten(memoryId: Long, purgeSummaryRefs: Boolean = true) {
        store.index().purgeIndexFor(IndexItemType.MEMORY, memoryId)
        if (!purgeSummaryRefs) return
        for (summary in store.summaries()) {
            if (memoryId !in summary.sourceMemIds) continue
            store.updateSummary(
                summary.copy(
                    needsRewrite = true,
                    embedding = null,
                    embedModel = null,
                ),
            )
        }
    }

    fun eligibleRollupScopes(): List<String> {
        val c = cfg()
        val memoriesByScope = LinkedHashMap<String, MutableList<Memory>>()
        for (m in store.memories()) {
            if (m.supersededBy != null) continue
            for (scope in memoryScopeKeys(m)) {
                memoriesByScope.getOrPut(scope) { mutableListOf() }.add(m)
            }
        }

        val episodesByScope = LinkedHashMap<String, MutableSet<Long>>()
        val index = store.index()
        for (ep in index.episodes(limit = 500)) {
            val scopes = LinkedHashSet<String>()
            for (tag in index.tagsForItem(IndexItemType.EPISODE, ep.id)) {
                topicScope(tag.tag)?.let(scopes::add)
            }
            for (entity in index.entitiesForItem(IndexItemType.EPISODE, ep.id)) {
                entityScope(entity.entityKind, entity.entityId, entity.ambiguous)?.let(scopes::add)
            }
            for (scope in scopes) {
                episodesByScope.getOrPut(scope) { LinkedHashSet() }.add(ep.id)
            }
        }

        val summaries = store.summaries()
        val everyScope = (memoriesByScope.keys + episodesByScope.keys).toSortedSet()
        val minSpanMs = c.rollupMinSpanDays * 86_400_000L
        val out = mutableListOf<String>()
        for (scope in everyScope) {
            val mems = memoriesByScope[scope].orEmpty()
            val epCount = episodesByScope[scope]?.size ?: 0
            if (mems.size < c.rollupMinMemories && epCount < c.rollupMinEpisodes) continue
            val span = if (mems.isEmpty()) 0L else mems.maxOf { it.createdAt } - mems.minOf { it.createdAt }
            if (span < minSpanMs) continue
            val hash = rollupHash(mems)
            if (summaries.any { it.scopeKey == scope && !it.needsRewrite && it.contentHash == hash }) continue
            out += scope
        }
        return out
    }

    fun rollupHash(memories: List<Memory>): String {
        val payload = memories
            .sortedWith(compareBy<Memory>({ it.id }, { it.version }, { it.text }))
            .joinToString("\n") { "${it.id}:${it.version}:${it.text}" }
        return MessageDigest.getInstance("SHA-256")
            .digest(payload.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(Locale.ROOT, it) }
    }

    private fun memoryScopeKeys(m: Memory): Set<String> = buildSet {
        for (tag in m.tags) {
            topicScope(tag)?.let(::add)
        }
        for (ref in m.entityRefs) {
            entityScope(ref.kind, ref.id, ref.ambiguous)?.let(::add)
        }
    }

    private fun topicScope(tag: String): String? {
        val trimmed = tag.trim()
        if (trimmed.isEmpty()) return null
        val slug = if (trimmed.startsWith("topic:", ignoreCase = true)) trimmed.substring(6) else trimmed
        val normalized = slug.trim().lowercase()
        return if (normalized.isEmpty()) null else "topic:$normalized"
    }

    private fun entityScope(kind: String, id: String, ambiguous: Boolean): String? {
        if (ambiguous || kind !in STABLE_ENTITY_KINDS || id.isBlank()) return null
        return "entity:$id"
    }

    private fun entityConflict(a: List<EntityRef>, b: List<EntityRef>): Boolean {
        val left = a.filter { !it.ambiguous && it.id.isNotBlank() }.groupBy { it.kind }
        val right = b.filter { !it.ambiguous && it.id.isNotBlank() }.groupBy { it.kind }
        for ((kind, refs) in left) {
            val others = right[kind] ?: continue
            if (refs.none { ref -> others.any { it.id == ref.id } }) return true
        }
        return false
    }

    private fun sameModelCosine(a: Memory, b: Memory): Double {
        val ea = a.embedding ?: return 0.0
        val eb = b.embedding ?: return 0.0
        if (a.embedModel != b.embedModel) return 0.0
        return Vectors.cosine(ea, eb)
    }

    private companion object {
        val STABLE_ENTITY_KINDS = setOf("person", "activity", "interest", "home")
    }
}
