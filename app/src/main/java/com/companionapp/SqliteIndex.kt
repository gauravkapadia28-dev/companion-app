package com.companionapp

import android.content.ContentValues
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteException
import com.companionapp.core.*

internal enum class SqliteFtsMode { FTS5, FTS4, FALLBACK }

internal class SqliteIndex(
    private val writableDb: () -> SQLiteDatabase,
    private val readableDb: () -> SQLiteDatabase,
    private val inTransaction: (() -> Unit) -> Unit,
    private val onChanged: () -> Unit,
    private val ftsMode: () -> SqliteFtsMode,
) : StoreIndex {
    companion object {
        fun createFtsTable(db: SQLiteDatabase): SqliteFtsMode {
            // Tier 1: FTS5
            try {
                db.execSQL(
                    "CREATE VIRTUAL TABLE IF NOT EXISTS search_fts USING fts5(" +
                        "item_type UNINDEXED, item_id UNINDEXED, title_or_about, body, tags_text, " +
                        "tokenize = 'porter unicode61')"
                )
                return SqliteFtsMode.FTS5
            } catch (_: SQLiteException) {}

            // Tier 2: FTS4
            try {
                db.execSQL(
                    "CREATE VIRTUAL TABLE IF NOT EXISTS search_fts USING fts4(" +
                        "item_type, item_id, title_or_about, body, tags_text, " +
                        "notindexed=item_type, notindexed=item_id, tokenize=porter)"
                )
                return SqliteFtsMode.FTS4
            } catch (_: SQLiteException) {}

            // Tier 3: plain table fallback
            db.execSQL(
                "CREATE TABLE IF NOT EXISTS search_fts_fallback (" +
                    "item_type TEXT NOT NULL, item_id INTEGER NOT NULL, " +
                    "title_or_about TEXT NOT NULL DEFAULT '', body TEXT NOT NULL DEFAULT '', " +
                    "tags_text TEXT NOT NULL DEFAULT '', PRIMARY KEY(item_type, item_id))"
            )
            return SqliteFtsMode.FALLBACK
        }

        internal fun ftsRowId(itemType: String, itemId: Long): Long {
            val typeCode: Long = when (itemType) {
                IndexItemType.MSG -> 1L
                IndexItemType.EPISODE -> 2L
                IndexItemType.MEMORY -> 3L
                IndexItemType.SUMMARY -> 4L
                else -> 5L
            }
            return (typeCode shl 56) or (itemId and 0x00FF_FFFF_FFFF_FFFFL)
        }
    }

    // ---- Cursor helpers ----

    private fun Cursor.str(c: String): String? =
        getColumnIndex(c).let { if (it < 0 || isNull(it)) null else getString(it) }

    private fun Cursor.reqStr(c: String): String = getString(getColumnIndexOrThrow(c))

    private fun Cursor.long(c: String): Long? =
        getColumnIndex(c).let { if (it < 0 || isNull(it)) null else getLong(it) }

    private fun Cursor.reqLong(c: String): Long = getLong(getColumnIndexOrThrow(c))

    private fun Cursor.blob(c: String): ByteArray? =
        getColumnIndex(c).let { if (it < 0 || isNull(it)) null else getBlob(it) }

    private fun <T> query(sql: String, args: Array<String>? = null, map: (Cursor) -> T): List<T> =
        readableDb().rawQuery(sql, args).use { c ->
            val out = ArrayList<T>(maxOf(c.count, 0))
            while (c.moveToNext()) out.add(map(c))
            out
        }

    private fun placeholders(n: Int): String = List(n) { "?" }.joinToString(",")

    // ---- Episodes ----

    private fun episodeValues(ep: ConversationEpisode): ContentValues = ContentValues().apply {
        put("start_msg_id", ep.startMsgId)
        put("end_msg_id", ep.endMsgId)
        put("start_at", ep.startAt)
        put("end_at", ep.endAt)
        put("local_date", ep.localDate)
        if (ep.zoneId != null) put("zone_id", ep.zoneId) else putNull("zone_id")
        put("message_count", ep.messageCount)
        put("label", ep.label)
        put("status", ep.status)
        put("event_key", ep.eventKey)
        put("summary_text", ep.summaryText)
        put("needs_reindex", if (ep.needsReindex) 1 else 0)
        val e = ep.embedding
        if (e != null) put("embedding", Vectors.toBytes(e)) else putNull("embedding")
        put("embed_model", ep.embedModel)
    }

    private fun Cursor.toEpisode(): ConversationEpisode = ConversationEpisode(
        id = reqLong("id"),
        startMsgId = reqLong("start_msg_id"),
        endMsgId = reqLong("end_msg_id"),
        startAt = reqLong("start_at"),
        endAt = reqLong("end_at"),
        localDate = reqStr("local_date"),
        zoneId = str("zone_id"),
        messageCount = (long("message_count") ?: 0L).toInt(),
        label = str("label") ?: "",
        status = str("status") ?: "open",
        eventKey = str("event_key") ?: "",
        summaryText = str("summary_text") ?: "",
        needsReindex = (long("needs_reindex") ?: 0L) == 1L,
        embedding = blob("embedding")?.let { Vectors.fromBytes(it) },
        embedModel = str("embed_model"),
    )

    override fun saveEpisode(ep: ConversationEpisode): Long {
        var result = ep.id
        inTransaction {
            val db = writableDb()
            if (ep.id == 0L) {
                result = db.insertOrThrow("conversation_episodes", null, episodeValues(ep))
            } else {
                val updated = db.update(
                    "conversation_episodes",
                    episodeValues(ep),
                    "id = ?",
                    arrayOf(ep.id.toString()),
                )
                if (updated == 0) {
                    db.insertOrThrow(
                        "conversation_episodes",
                        null,
                        episodeValues(ep).apply { put("id", ep.id) },
                    )
                }
                result = ep.id
            }
        }
        onChanged()
        return result
    }

    override fun episode(id: Long): ConversationEpisode? =
        query("SELECT * FROM conversation_episodes WHERE id = ?", arrayOf(id.toString())) { it.toEpisode() }
            .firstOrNull()

    override fun latestEpisode(): ConversationEpisode? =
        query("SELECT * FROM conversation_episodes ORDER BY start_at DESC, id DESC LIMIT 1") { it.toEpisode() }
            .firstOrNull()

    override fun episodes(limit: Int): List<ConversationEpisode> {
        if (limit <= 0) return emptyList()
        return query(
            "SELECT * FROM conversation_episodes ORDER BY start_at DESC, id DESC LIMIT ?",
            arrayOf(limit.toString()),
        ) { it.toEpisode() }
    }

    override fun episodesByEventKey(eventKey: String): List<ConversationEpisode> =
        query(
            "SELECT * FROM conversation_episodes WHERE event_key = ? ORDER BY start_at ASC, id ASC",
            arrayOf(eventKey),
        ) { it.toEpisode() }

    override fun episodesByDate(localDate: String): List<ConversationEpisode> =
        query(
            "SELECT * FROM conversation_episodes WHERE local_date = ? ORDER BY start_at ASC, id ASC",
            arrayOf(localDate),
        ) { it.toEpisode() }

    // ---- Tags ----

    override fun replaceItemTags(itemType: String, itemId: Long, tags: List<ItemTag>) {
        inTransaction {
            val db = writableDb()
            db.delete("item_tags", "item_type = ? AND item_id = ?", arrayOf(itemType, itemId.toString()))
            val seen = HashSet<String>()
            for (tag in tags) {
                val normalized = tag.tag.trim().lowercase()
                if (!seen.add(normalized)) continue
                db.insertOrThrow("item_tags", null, ContentValues().apply {
                    put("item_type", itemType)
                    put("item_id", itemId)
                    put("tag", normalized)
                    put("source", tag.source)
                    put("weight", tag.weight)
                })
            }
        }
        onChanged()
    }

    override fun tagsForItem(itemType: String, itemId: Long): List<ItemTag> =
        query(
            "SELECT * FROM item_tags WHERE item_type = ? AND item_id = ? ORDER BY tag",
            arrayOf(itemType, itemId.toString()),
        ) { c ->
            ItemTag(
                itemType = c.reqStr("item_type"),
                itemId = c.reqLong("item_id"),
                tag = c.reqStr("tag"),
                source = c.str("source") ?: "auto",
                weight = c.getDouble(c.getColumnIndexOrThrow("weight")),
            )
        }

    override fun itemsByTags(tags: Collection<String>, itemType: String?): List<Pair<String, Long>> {
        val wanted = tags.map { it.trim().lowercase() }.toSet()
        if (wanted.isEmpty()) return emptyList()
        val args = ArrayList<String>()
        val sql = StringBuilder("SELECT DISTINCT item_type, item_id FROM item_tags WHERE tag IN (")
        sql.append(placeholders(wanted.size)).append(")")
        args.addAll(wanted)
        if (itemType != null) {
            sql.append(" AND item_type = ?")
            args.add(itemType)
        }
        val out = LinkedHashSet<Pair<String, Long>>()
        readableDb().rawQuery(sql.toString(), args.toTypedArray()).use { c ->
            while (c.moveToNext()) out.add(c.getString(0) to c.getLong(1))
        }
        return out.toList()
    }

    // ---- Entities ----

    override fun replaceItemEntities(itemType: String, itemId: Long, entities: List<ItemEntity>) {
        inTransaction {
            val db = writableDb()
            db.delete("item_entities", "item_type = ? AND item_id = ?", arrayOf(itemType, itemId.toString()))
            val seen = HashSet<Pair<String, String>>()
            for (e in entities) {
                if (!seen.add(e.entityKind to e.entityId)) continue
                db.insertOrThrow("item_entities", null, ContentValues().apply {
                    put("item_type", itemType)
                    put("item_id", itemId)
                    put("entity_kind", e.entityKind)
                    put("entity_id", e.entityId)
                    put("ambiguous", if (e.ambiguous) 1 else 0)
                })
            }
        }
        onChanged()
    }

    override fun entitiesForItem(itemType: String, itemId: Long): List<ItemEntity> =
        query(
            "SELECT * FROM item_entities WHERE item_type = ? AND item_id = ? ORDER BY entity_kind, entity_id",
            arrayOf(itemType, itemId.toString()),
        ) { c ->
            ItemEntity(
                itemType = c.reqStr("item_type"),
                itemId = c.reqLong("item_id"),
                entityKind = c.reqStr("entity_kind"),
                entityId = c.reqStr("entity_id"),
                ambiguous = (c.long("ambiguous") ?: 0L) == 1L,
            )
        }

    override fun itemsByEntities(entities: Collection<Pair<String, String>>, itemType: String?): List<Pair<String, Long>> {
        if (entities.isEmpty()) return emptyList()
        val wanted = entities.toSet()
        val args = ArrayList<String>()
        var sql = "SELECT item_type, item_id, entity_kind, entity_id FROM item_entities"
        if (itemType != null) {
            sql += " WHERE item_type = ?"
            args.add(itemType)
        }
        val out = LinkedHashSet<Pair<String, Long>>()
        readableDb().rawQuery(sql, args.toTypedArray()).use { c ->
            while (c.moveToNext()) {
                if ((c.getString(2) to c.getString(3)) in wanted) out.add(c.getString(0) to c.getLong(1))
            }
        }
        return out.toList()
    }

    // ---- Temporal ----

    override fun replaceItemTemporal(itemType: String, itemId: Long, anchors: List<ItemTemporal>) {
        inTransaction {
            val db = writableDb()
            db.delete("item_temporal", "item_type = ? AND item_id = ?", arrayOf(itemType, itemId.toString()))
            val seen = HashSet<Pair<String, String>>()
            for (anchor in anchors) {
                if (!seen.add(anchor.resolvedDate to anchor.anchorText)) continue
                db.insertOrThrow("item_temporal", null, ContentValues().apply {
                    put("item_type", itemType)
                    put("item_id", itemId)
                    put("resolved_date", anchor.resolvedDate)
                    put("precision", anchor.precision)
                    put("anchor_text", anchor.anchorText)
                })
            }
        }
        onChanged()
    }

    override fun temporalForItem(itemType: String, itemId: Long): List<ItemTemporal> =
        query(
            "SELECT * FROM item_temporal WHERE item_type = ? AND item_id = ? ORDER BY resolved_date, anchor_text",
            arrayOf(itemType, itemId.toString()),
        ) { c ->
            ItemTemporal(
                itemType = c.reqStr("item_type"),
                itemId = c.reqLong("item_id"),
                resolvedDate = c.reqStr("resolved_date"),
                precision = c.str("precision") ?: "day",
                anchorText = c.str("anchor_text") ?: "",
            )
        }

    override fun itemsByDates(dates: Collection<String>, itemType: String?): List<Pair<String, Long>> {
        if (dates.isEmpty()) return emptyList()
        val wanted = dates.toSet()
        val args = ArrayList<String>()
        var sql = "SELECT item_type, item_id, resolved_date FROM item_temporal"
        if (itemType != null) {
            sql += " WHERE item_type = ?"
            args.add(itemType)
        }
        val out = LinkedHashSet<Pair<String, Long>>()
        readableDb().rawQuery(sql, args.toTypedArray()).use { c ->
            while (c.moveToNext()) {
                if (c.getString(2) in wanted) out.add(c.getString(0) to c.getLong(1))
            }
        }
        return out.toList()
    }

    // ---- Full-text search ----

    override fun upsertFts(itemType: String, itemId: Long, titleOrAbout: String, body: String, tagsText: String) {
        inTransaction {
            val db = writableDb()
            if (ftsMode() == SqliteFtsMode.FALLBACK) {
                db.insertWithOnConflict("search_fts_fallback", null, ContentValues().apply {
                    put("item_type", itemType)
                    put("item_id", itemId)
                    put("title_or_about", titleOrAbout)
                    put("body", body)
                    put("tags_text", tagsText)
                }, SQLiteDatabase.CONFLICT_REPLACE)
            } else {
                val rid = ftsRowId(itemType, itemId)
                db.delete("search_fts", "rowid = ?", arrayOf(rid.toString()))
                db.insert("search_fts", null, ContentValues().apply {
                    put("rowid", rid)
                    put("item_type", itemType)
                    put("item_id", itemId)
                    put("title_or_about", titleOrAbout)
                    put("body", body)
                    put("tags_text", tagsText)
                })
            }
        }
        onChanged()
    }

    override fun deleteFts(itemType: String, itemId: Long) {
        inTransaction {
            val db = writableDb()
            if (ftsMode() == SqliteFtsMode.FALLBACK) {
                db.delete("search_fts_fallback", "item_type = ? AND item_id = ?", arrayOf(itemType, itemId.toString()))
            } else {
                db.delete("search_fts", "rowid = ?", arrayOf(ftsRowId(itemType, itemId).toString()))
            }
        }
        onChanged()
    }

    override fun searchFts(query: String, itemTypes: Set<String>, limit: Int): List<FtsHit> {
        if (query.isBlank() || limit <= 0) return emptyList()
        val tokens = Words.tokens(query).distinct()
        if (tokens.isEmpty()) return emptyList()
        val matchQuery = tokens.joinToString(" OR ") { "\"${it.replace("\"", "")}\"" }
        return when (ftsMode()) {
            SqliteFtsMode.FTS5 -> searchFts5(matchQuery, itemTypes, limit)
            SqliteFtsMode.FTS4 -> searchFts4(matchQuery, query, itemTypes, limit)
            SqliteFtsMode.FALLBACK -> searchFallback(query, itemTypes, limit)
        }
    }

    private fun searchFts5(matchQuery: String, itemTypes: Set<String>, limit: Int): List<FtsHit> {
        val args = ArrayList<String>()
        args.add(matchQuery)
        val sql = StringBuilder(
            "SELECT item_type, item_id, bm25(search_fts) FROM search_fts WHERE search_fts MATCH ?"
        )
        if (itemTypes.isNotEmpty()) {
            sql.append(" AND item_type IN (").append(placeholders(itemTypes.size)).append(")")
            args.addAll(itemTypes)
        }
        sql.append(" ORDER BY bm25(search_fts) ASC LIMIT ?")
        args.add(limit.toString())
        return query(sql.toString(), args.toTypedArray()) { c ->
            val score = (-c.getDouble(2)).coerceAtLeast(0.0)
            FtsHit(c.getString(0), c.getLong(1), score)
        }
    }

    private fun searchFts4(matchQuery: String, originalQuery: String, itemTypes: Set<String>, limit: Int): List<FtsHit> {
        val candidateLimit = maxOf(limit * 4, 200)
        val args = ArrayList<String>()
        args.add(matchQuery)
        val sql = StringBuilder(
            "SELECT item_type, item_id, title_or_about, body, tags_text FROM search_fts WHERE search_fts MATCH ?"
        )
        if (itemTypes.isNotEmpty()) {
            sql.append(" AND item_type IN (").append(placeholders(itemTypes.size)).append(")")
            args.addAll(itemTypes)
        }
        sql.append(" LIMIT ?")
        args.add(candidateLimit.toString())
        val rows = query(sql.toString(), args.toTypedArray()) { c ->
            Triple(
                c.getString(0),
                c.getLong(1),
                "${c.getString(2) ?: ""}\n${c.getString(3) ?: ""}\n${c.getString(4) ?: ""}",
            )
        }
        return rerank(rows, originalQuery, limit)
    }

    private fun searchFallback(query: String, itemTypes: Set<String>, limit: Int): List<FtsHit> {
        val args = ArrayList<String>()
        val sql = StringBuilder(
            "SELECT item_type, item_id, title_or_about, body, tags_text FROM search_fts_fallback"
        )
        if (itemTypes.isNotEmpty()) {
            sql.append(" WHERE item_type IN (").append(placeholders(itemTypes.size)).append(")")
            args.addAll(itemTypes)
        }
        val rows = query(sql.toString(), args.toTypedArray()) { c ->
            Triple(
                c.getString(0),
                c.getLong(1),
                "${c.getString(2) ?: ""}\n${c.getString(3) ?: ""}\n${c.getString(4) ?: ""}",
            )
        }
        return rerank(rows, query, limit)
    }

    private fun rerank(rows: List<Triple<String, Long, String>>, query: String, limit: Int): List<FtsHit> {
        if (rows.isEmpty()) return emptyList()
        val docs = rows.mapIndexed { i, row -> (i + 1L) to row.third }
        val scores = KeywordIndex(docs).search(query)
        return scores.entries
            .filter { it.value > 0.0 }
            .sortedByDescending { it.value }
            .mapNotNull { (key, score) ->
                val row = rows.getOrNull((key - 1L).toInt()) ?: return@mapNotNull null
                FtsHit(row.first, row.second, score)
            }
            .take(limit)
    }

    override fun purgeIndexFor(itemType: String, itemId: Long) {
        inTransaction {
            val db = writableDb()
            val itemArgs = arrayOf(itemType, itemId.toString())
            db.delete("item_tags", "item_type = ? AND item_id = ?", itemArgs)
            db.delete("item_entities", "item_type = ? AND item_id = ?", itemArgs)
            db.delete("item_temporal", "item_type = ? AND item_id = ?", itemArgs)
            if (ftsMode() == SqliteFtsMode.FALLBACK) {
                db.delete("search_fts_fallback", "item_type = ? AND item_id = ?", itemArgs)
            } else {
                db.delete("search_fts", "rowid = ?", arrayOf(ftsRowId(itemType, itemId).toString()))
            }
        }
        onChanged()
    }

    // ---- Provenance ----

    override fun saveProvenance(p: ExchangeProvenance) {
        inTransaction {
            writableDb().insertWithOnConflict("exchange_provenance", null, ContentValues().apply {
                put("exchange_id", p.exchangeId)
                put("created_at", p.createdAt)
                put("json", lenientJson.encodeToString(ExchangeProvenance.serializer(), p))
            }, SQLiteDatabase.CONFLICT_REPLACE)
        }
        onChanged()
    }

    override fun provenance(exchangeId: Long): ExchangeProvenance? =
        query("SELECT json FROM exchange_provenance WHERE exchange_id = ?", arrayOf(exchangeId.toString())) { c ->
            c.getString(0)
        }.firstOrNull()?.let { json ->
            runCatching { lenientJson.decodeFromString(ExchangeProvenance.serializer(), json) }.getOrNull()
        }

    override fun provenancesReferencingMemory(memoryId: Long): List<ExchangeProvenance> =
        query("SELECT json FROM exchange_provenance ORDER BY exchange_id") { c -> c.getString(0) }
            .mapNotNull { json ->
                runCatching { lenientJson.decodeFromString(ExchangeProvenance.serializer(), json) }.getOrNull()
            }
            .filter { p -> p.memoryRefs.any { it.id == memoryId } }

    override fun provenancesReferencingMessage(messageId: Long): List<ExchangeProvenance> =
        query("SELECT json FROM exchange_provenance ORDER BY exchange_id") { c -> c.getString(0) }
            .mapNotNull { json ->
                runCatching { lenientJson.decodeFromString(ExchangeProvenance.serializer(), json) }.getOrNull()
            }
            .filter { p -> messageId in p.quotedMsgIds || messageId in p.retrievedMsgIds }

    // ---- Bond events ----

    private fun bondValues(e: BondEvent): ContentValues = ContentValues().apply {
        put("local_date", e.localDate)
        if (e.exchangeId != null) put("exchange_id", e.exchangeId) else putNull("exchange_id")
        if (e.sourceMsgId != null) put("source_msg_id", e.sourceMsgId) else putNull("source_msg_id")
        put("dimension", e.dimension)
        put("delta", e.delta)
        put("reason", e.reason)
        put("created_at", e.createdAt)
        if (e.revertedAt != null) put("reverted_at", e.revertedAt) else putNull("reverted_at")
    }

    private fun Cursor.toBondEvent(): BondEvent = BondEvent(
        id = reqLong("id"),
        localDate = reqStr("local_date"),
        exchangeId = long("exchange_id"),
        sourceMsgId = long("source_msg_id"),
        dimension = reqStr("dimension"),
        delta = getDouble(getColumnIndexOrThrow("delta")),
        reason = str("reason") ?: "",
        createdAt = reqLong("created_at"),
        revertedAt = long("reverted_at"),
    )

    override fun addBondEvent(e: BondEvent): Long {
        var result = e.id
        inTransaction {
            val db = writableDb()
            if (e.id == 0L) {
                result = db.insertOrThrow("bond_events", null, bondValues(e))
            } else {
                val updated = db.update("bond_events", bondValues(e), "id = ?", arrayOf(e.id.toString()))
                if (updated == 0) {
                    db.insertOrThrow("bond_events", null, bondValues(e).apply { put("id", e.id) })
                }
                result = e.id
            }
        }
        onChanged()
        return result
    }

    override fun bondEventsOn(localDate: String, includeReverted: Boolean): List<BondEvent> {
        val sql = if (includeReverted) {
            "SELECT * FROM bond_events WHERE local_date = ? ORDER BY id"
        } else {
            "SELECT * FROM bond_events WHERE local_date = ? AND reverted_at IS NULL ORDER BY id"
        }
        return query(sql, arrayOf(localDate)) { it.toBondEvent() }
    }

    override fun bondEventsForMessage(sourceMsgId: Long): List<BondEvent> =
        query(
            "SELECT * FROM bond_events WHERE source_msg_id = ? ORDER BY id",
            arrayOf(sourceMsgId.toString()),
        ) { it.toBondEvent() }

    override fun revertBondEvents(ids: Collection<Long>, at: Long) {
        if (ids.isEmpty()) return
        inTransaction {
            val db = writableDb()
            val values = ContentValues().apply { put("reverted_at", at) }
            for (chunk in ids.distinct().chunked(500)) {
                db.update(
                    "bond_events",
                    values,
                    "reverted_at IS NULL AND id IN (${placeholders(chunk.size)})",
                    chunk.map { it.toString() }.toTypedArray(),
                )
            }
        }
        onChanged()
    }

    // ---- Index state ----

    override fun indexState(name: String): IndexState? =
        query("SELECT * FROM index_state WHERE index_name = ?", arrayOf(name)) { c ->
            IndexState(
                indexName = c.reqStr("index_name"),
                schemaRev = (c.long("schema_rev") ?: 0L).toInt(),
                lastItemId = c.long("last_item_id") ?: 0L,
                dirtyCount = (c.long("dirty_count") ?: 0L).toInt(),
                rebuiltAt = c.long("rebuilt_at") ?: 0L,
            )
        }.firstOrNull()

    override fun saveIndexState(state: IndexState) {
        inTransaction {
            writableDb().insertWithOnConflict("index_state", null, ContentValues().apply {
                put("index_name", state.indexName)
                put("schema_rev", state.schemaRev)
                put("last_item_id", state.lastItemId)
                put("dirty_count", state.dirtyCount)
                put("rebuilt_at", state.rebuiltAt)
            }, SQLiteDatabase.CONFLICT_REPLACE)
        }
        onChanged()
    }
}
