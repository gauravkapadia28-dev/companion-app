package com.companionapp

import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteException
import android.database.sqlite.SQLiteOpenHelper
import com.companionapp.core.Confidence
import com.companionapp.core.CostEntry
import com.companionapp.core.EntityRef
import com.companionapp.core.LinkPreviewer
import com.companionapp.core.LinkV2
import com.companionapp.core.Memory
import com.companionapp.core.MemoryType
import com.companionapp.core.Message
import com.companionapp.core.Role
import com.companionapp.core.Store
import com.companionapp.core.StoreIndex
import com.companionapp.core.Summary
import com.companionapp.core.Tombstone
import com.companionapp.core.Vectors
import com.companionapp.core.lenientJson
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.io.File
import java.io.OutputStream

/** Everything lives in this one SQLite file, so a backup is a copy of it. */
class SqliteStore(context: Context) : SQLiteOpenHelper(context, "companion.db", null, SCHEMA_VERSION), Store {

    companion object {
        internal const val SCHEMA_VERSION = 6
        private const val ACTIVE_MEMORY = "NOT EXISTS (SELECT 1 FROM kv WHERE key = 'memory.pending_recapture.' || memories.id)"
    }

    private val cacheDir = context.cacheDir
    private var ftsMode: SqliteFtsMode = SqliteFtsMode.FALLBACK
    private val sqliteIndex: StoreIndex by lazy {
        SqliteIndex({ writableDatabase }, { readableDatabase }, { b -> transaction { b() } }, { changed() }, { ftsMode })
    }
    private val _changes = MutableStateFlow(0L)
    /** Bumps after a write or a committed batch of writes, so screens can re-read. */
    val changes: StateFlow<Long> = _changes

    override fun index(): StoreIndex = sqliteIndex

    private class TransactionState(var dirty: Boolean = false, var failed: Boolean = false)
    private val activeTransaction = ThreadLocal<TransactionState>()

    private fun changed() {
        val active = activeTransaction.get()
        if (active != null) {
            active.dirty = true
        } else {
            do {
                val version = _changes.value
            } while (!_changes.compareAndSet(version, version + 1))
        }
    }

    override fun <T> transaction(block: () -> T): T {
        val active = activeTransaction.get()
        if (active != null) {
            return try {
                block()
            } catch (failure: Throwable) {
                active.failed = true
                throw failure
            }
        }

        val db = writableDatabase
        val state = TransactionState()
        db.beginTransaction()
        val result = try {
            activeTransaction.set(state)
            val value = block()
            check(!state.failed) { "A nested store transaction failed" }
            db.setTransactionSuccessful()
            value
        } finally {
            try {
                db.endTransaction()
            } finally {
                activeTransaction.remove()
            }
        }
        if (state.dirty) changed()
        return result
    }

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            """CREATE TABLE messages (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                role TEXT NOT NULL,
                text TEXT NOT NULL,
                created_at INTEGER NOT NULL,
                deliver_at INTEGER NOT NULL,
                typing_ms INTEGER NOT NULL DEFAULT 0,
                seen_at INTEGER,
                kind TEXT NOT NULL DEFAULT 'text',
                exchange_id INTEGER,
                mark TEXT,
                edited_at INTEGER,
                original_text TEXT,
                deleted_at INTEGER,
                zone_id TEXT,
                local_date TEXT,
                episode_id INTEGER
            )"""
        )
        db.execSQL("CREATE INDEX messages_deliver ON messages(deliver_at)")
        db.execSQL(
            """CREATE TABLE cost_log (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                at INTEGER NOT NULL,
                job TEXT NOT NULL,
                model TEXT NOT NULL,
                provider TEXT,
                prompt_tokens INTEGER NOT NULL,
                completion_tokens INTEGER NOT NULL,
                cached_tokens INTEGER NOT NULL,
                cost_usd REAL NOT NULL,
                latency_ms INTEGER NOT NULL,
                ok INTEGER NOT NULL,
                error TEXT,
                purpose TEXT NOT NULL DEFAULT '',
                service TEXT NOT NULL DEFAULT '',
                key_id TEXT
            )"""
        )
        db.execSQL("CREATE INDEX cost_at ON cost_log(at)")
        db.execSQL("CREATE TABLE kv (key TEXT PRIMARY KEY, value TEXT NOT NULL)")
        createMemory(db)
        createLife(db)
        createV6(db)
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        // One step per version, so any old copy can be brought up to date.
        if (oldVersion < 2) createMemory(db)
        if (oldVersion < 3) createLife(db)
        if (oldVersion < 4) {
            addColumnIfMissing(db, "messages", "edited_at", "edited_at INTEGER")
            addColumnIfMissing(db, "messages", "original_text", "original_text TEXT")
            addColumnIfMissing(db, "messages", "deleted_at", "deleted_at INTEGER")
        }
        if (oldVersion < 5) {
            addColumnIfMissing(db, "cost_log", "purpose", "purpose TEXT NOT NULL DEFAULT ''")
            addColumnIfMissing(db, "cost_log", "service", "service TEXT NOT NULL DEFAULT ''")
            addColumnIfMissing(db, "cost_log", "key_id", "key_id TEXT")
        }
        if (oldVersion < 6) upgradeToV6(db)
    }

    override fun onOpen(db: SQLiteDatabase) {
        super.onOpen(db)
        var hasFts5 = false
        var hasFts4 = false
        db.rawQuery("SELECT type, sql FROM sqlite_master WHERE name IN ('search_fts', 'search_fts_fallback')", null).use { c ->
            while (c.moveToNext()) {
                val sql = c.getString(c.getColumnIndexOrThrow("sql"))?.lowercase().orEmpty()
                if (sql.contains("fts5")) hasFts5 = true
                if (sql.contains("fts4")) hasFts4 = true
            }
        }
        ftsMode = when {
            hasFts5 -> SqliteFtsMode.FTS5
            hasFts4 -> SqliteFtsMode.FTS4
            else -> SqliteFtsMode.FALLBACK
        }
    }

    private fun hasColumn(db: SQLiteDatabase, table: String, col: String): Boolean =
        db.rawQuery("PRAGMA table_info($table)", null).use { c ->
            while (c.moveToNext()) if (c.getString(c.getColumnIndexOrThrow("name")) == col) return@use true
            false
        }

    private fun addColumnIfMissing(db: SQLiteDatabase, table: String, col: String, ddl: String) {
        if (!hasColumn(db, table, col)) db.execSQL("ALTER TABLE $table ADD COLUMN $ddl")
    }

    private fun createV6(db: SQLiteDatabase) {
        createV6Tables(db)
        ftsMode = SqliteIndex.createFtsTable(db)
    }

    private fun upgradeToV6(db: SQLiteDatabase) {
        addColumnIfMissing(db, "messages", "zone_id", "zone_id TEXT")
        addColumnIfMissing(db, "messages", "local_date", "local_date TEXT")
        addColumnIfMissing(db, "messages", "episode_id", "episode_id INTEGER")

        addColumnIfMissing(db, "memories", "memory_type", "memory_type TEXT NOT NULL DEFAULT 'SEMANTIC'")
        addColumnIfMissing(db, "memories", "confidence", "confidence TEXT NOT NULL DEFAULT 'ASSERTED'")
        addColumnIfMissing(db, "memories", "valid_from", "valid_from INTEGER")
        addColumnIfMissing(db, "memories", "valid_until", "valid_until INTEGER")
        addColumnIfMissing(db, "memories", "superseded_by", "superseded_by INTEGER")
        addColumnIfMissing(db, "memories", "tags_json", "tags_json TEXT NOT NULL DEFAULT '[]'")
        addColumnIfMissing(db, "memories", "entity_refs_json", "entity_refs_json TEXT NOT NULL DEFAULT '[]'")
        addColumnIfMissing(db, "memories", "episode_id", "episode_id INTEGER")
        addColumnIfMissing(db, "memories", "version", "version INTEGER NOT NULL DEFAULT 1")

        addColumnIfMissing(db, "summaries", "scope_key", "scope_key TEXT NOT NULL DEFAULT ''")
        addColumnIfMissing(db, "summaries", "source_msg_ids_json", "source_msg_ids_json TEXT NOT NULL DEFAULT '[]'")
        addColumnIfMissing(db, "summaries", "source_mem_ids_json", "source_mem_ids_json TEXT NOT NULL DEFAULT '[]'")
        addColumnIfMissing(db, "summaries", "content_hash", "content_hash TEXT NOT NULL DEFAULT ''")

        createV6Tables(db)
        ftsMode = SqliteIndex.createFtsTable(db)

        for (name in listOf("search_fts", "item_tags", "item_entities", "item_temporal", "shared_urls")) {
            db.insertWithOnConflict(
                "index_state",
                null,
                ContentValues().apply {
                    put("index_name", name)
                    put("schema_rev", 6)
                    put("last_item_id", 0L)
                    put("dirty_count", 1)
                    put("rebuilt_at", 0L)
                },
                SQLiteDatabase.CONFLICT_REPLACE,
            )
        }
    }

    private fun createV6Tables(db: SQLiteDatabase) {
        db.execSQL(
            """CREATE TABLE IF NOT EXISTS conversation_episodes (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                start_msg_id INTEGER NOT NULL,
                end_msg_id INTEGER NOT NULL,
                start_at INTEGER NOT NULL,
                end_at INTEGER NOT NULL,
                local_date TEXT NOT NULL,
                zone_id TEXT,
                message_count INTEGER NOT NULL DEFAULT 0,
                label TEXT NOT NULL DEFAULT '',
                status TEXT NOT NULL DEFAULT 'open',
                event_key TEXT NOT NULL DEFAULT '',
                summary_text TEXT NOT NULL DEFAULT '',
                needs_reindex INTEGER NOT NULL DEFAULT 0,
                embedding BLOB,
                embed_model TEXT
            )"""
        )
        db.execSQL("CREATE INDEX IF NOT EXISTS idx_episodes_start_at ON conversation_episodes(start_at)")
        db.execSQL("CREATE INDEX IF NOT EXISTS idx_episodes_local_date ON conversation_episodes(local_date)")
        db.execSQL("CREATE INDEX IF NOT EXISTS idx_episodes_event_key ON conversation_episodes(event_key)")
        db.execSQL(
            """CREATE TABLE IF NOT EXISTS item_tags (
                item_type TEXT NOT NULL,
                item_id INTEGER NOT NULL,
                tag TEXT NOT NULL,
                source TEXT NOT NULL DEFAULT 'auto',
                weight REAL NOT NULL DEFAULT 1.0,
                PRIMARY KEY (item_type, item_id, tag)
            )"""
        )
        db.execSQL("CREATE INDEX IF NOT EXISTS idx_item_tags_tag ON item_tags(tag)")
        db.execSQL(
            """CREATE TABLE IF NOT EXISTS item_entities (
                item_type TEXT NOT NULL,
                item_id INTEGER NOT NULL,
                entity_kind TEXT NOT NULL,
                entity_id TEXT NOT NULL,
                ambiguous INTEGER NOT NULL DEFAULT 0,
                PRIMARY KEY (item_type, item_id, entity_kind, entity_id)
            )"""
        )
        db.execSQL("CREATE INDEX IF NOT EXISTS idx_item_entities_entity ON item_entities(entity_kind, entity_id)")
        db.execSQL(
            """CREATE TABLE IF NOT EXISTS item_temporal (
                item_type TEXT NOT NULL,
                item_id INTEGER NOT NULL,
                resolved_date TEXT NOT NULL,
                precision TEXT NOT NULL DEFAULT 'day',
                anchor_text TEXT NOT NULL DEFAULT '',
                PRIMARY KEY (item_type, item_id, resolved_date, anchor_text)
            )"""
        )
        db.execSQL("CREATE INDEX IF NOT EXISTS idx_item_temporal_date ON item_temporal(resolved_date)")
        db.execSQL(
            """CREATE TABLE IF NOT EXISTS exchange_provenance (
                exchange_id INTEGER PRIMARY KEY,
                created_at INTEGER NOT NULL,
                json TEXT NOT NULL
            )"""
        )
        db.execSQL(
            """CREATE TABLE IF NOT EXISTS bond_events (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                local_date TEXT NOT NULL,
                exchange_id INTEGER,
                source_msg_id INTEGER,
                dimension TEXT NOT NULL,
                delta REAL NOT NULL,
                reason TEXT NOT NULL DEFAULT '',
                created_at INTEGER NOT NULL,
                reverted_at INTEGER
            )"""
        )
        db.execSQL("CREATE INDEX IF NOT EXISTS idx_bond_events_date ON bond_events(local_date)")
        db.execSQL("CREATE INDEX IF NOT EXISTS idx_bond_events_source_msg ON bond_events(source_msg_id)")
        db.execSQL(
            """CREATE TABLE IF NOT EXISTS index_state (
                index_name TEXT PRIMARY KEY,
                schema_rev INTEGER NOT NULL,
                last_item_id INTEGER NOT NULL DEFAULT 0,
                dirty_count INTEGER NOT NULL DEFAULT 0,
                rebuilt_at INTEGER NOT NULL DEFAULT 0
            )"""
        )
        db.execSQL(
            """CREATE TABLE IF NOT EXISTS shared_urls (
                url_norm TEXT NOT NULL,
                msg_id INTEGER NOT NULL,
                seen_at INTEGER NOT NULL,
                PRIMARY KEY (url_norm, msg_id)
            )"""
        )
        db.execSQL("CREATE INDEX IF NOT EXISTS idx_shared_urls_msg ON shared_urls(msg_id)")
    }

    /** Version 3: its life (routine, day plans, events, people, storylines, places, diary, weather...), one JSON record each. */
    private fun createLife(db: SQLiteDatabase) {
        db.execSQL(
            """CREATE TABLE life (
                kind TEXT NOT NULL,
                key TEXT NOT NULL,
                json TEXT NOT NULL,
                updated INTEGER NOT NULL,
                PRIMARY KEY (kind, key)
            )"""
        )
    }

    /** Version 2: memories, summaries, and what you deleted. */
    private fun createMemory(db: SQLiteDatabase) {
        db.execSQL(
            """CREATE TABLE memories (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                kind TEXT NOT NULL,
                about TEXT NOT NULL DEFAULT '',
                text TEXT NOT NULL,
                importance INTEGER NOT NULL,
                strength REAL NOT NULL,
                mentions INTEGER NOT NULL DEFAULT 1,
                created_at INTEGER NOT NULL,
                updated_at INTEGER NOT NULL,
                last_used_at INTEGER NOT NULL,
                event_at INTEGER,
                source_ids TEXT NOT NULL DEFAULT '[]',
                source TEXT NOT NULL,
                pinned INTEGER NOT NULL DEFAULT 0,
                never_forget INTEGER NOT NULL DEFAULT 0,
                protected INTEGER NOT NULL DEFAULT 0,
                derived_from TEXT NOT NULL DEFAULT '[]',
                embedding BLOB,
                embed_model TEXT,
                memory_type TEXT NOT NULL DEFAULT 'SEMANTIC',
                confidence TEXT NOT NULL DEFAULT 'ASSERTED',
                valid_from INTEGER,
                valid_until INTEGER,
                superseded_by INTEGER,
                tags_json TEXT NOT NULL DEFAULT '[]',
                entity_refs_json TEXT NOT NULL DEFAULT '[]',
                episode_id INTEGER,
                version INTEGER NOT NULL DEFAULT 1
            )"""
        )
        db.execSQL(
            """CREATE TABLE summaries (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                period TEXT NOT NULL,
                start INTEGER NOT NULL,
                end INTEGER NOT NULL,
                text TEXT NOT NULL,
                created_at INTEGER NOT NULL,
                needs_rewrite INTEGER NOT NULL DEFAULT 0,
                embedding BLOB,
                embed_model TEXT,
                scope_key TEXT NOT NULL DEFAULT '',
                source_msg_ids_json TEXT NOT NULL DEFAULT '[]',
                source_mem_ids_json TEXT NOT NULL DEFAULT '[]',
                content_hash TEXT NOT NULL DEFAULT ''
            )"""
        )
        db.execSQL(
            """CREATE TABLE tombstones (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                text TEXT NOT NULL,
                about TEXT NOT NULL DEFAULT '',
                deleted_at INTEGER NOT NULL,
                embedding BLOB,
                embed_model TEXT
            )"""
        )
    }

    private fun Cursor.str(c: String): String? = getColumnIndex(c).let { if (it < 0 || isNull(it)) null else getString(it) }
    private fun Cursor.long(c: String): Long? = getColumnIndex(c).let { if (it < 0 || isNull(it)) null else getLong(it) }

    private fun Cursor.blob(c: String): ByteArray? = getColumnIndex(c).let { if (it < 0 || isNull(it)) null else getBlob(it) }
    private fun Cursor.dbl(c: String): Double = getDouble(getColumnIndexOrThrow(c))

    private val longs = ListSerializer(Long.serializer())
    private val strings = ListSerializer(String.serializer())
    private val entityRefsSerializer = ListSerializer(EntityRef.serializer())
    private fun ids(s: String?): List<Long> = s?.let { runCatching { lenientJson.decodeFromString(longs, it) }.getOrNull() } ?: emptyList()
    private fun idsText(l: List<Long>) = lenientJson.encodeToString(longs, l)
    private fun stringList(s: String?): List<String> =
        s?.let { runCatching { lenientJson.decodeFromString(strings, it) }.getOrNull() } ?: emptyList()
    private fun stringListText(l: List<String>) = lenientJson.encodeToString(strings, l)
    private fun entityRefs(s: String?): List<EntityRef> =
        s?.let { runCatching { lenientJson.decodeFromString(entityRefsSerializer, it) }.getOrNull() } ?: emptyList()
    private fun entityRefsText(l: List<EntityRef>) = lenientJson.encodeToString(entityRefsSerializer, l)

    private fun Cursor.toMemory() = Memory(
        id = long("id")!!, kind = str("kind")!!, about = str("about") ?: "", text = str("text")!!,
        importance = (long("importance") ?: 3).toInt(), strength = dbl("strength"), mentions = (long("mentions") ?: 1).toInt(),
        createdAt = long("created_at")!!, updatedAt = long("updated_at")!!, lastUsedAt = long("last_used_at")!!,
        eventAt = long("event_at"), sourceIds = ids(str("source_ids")), source = str("source")!!,
        pinned = long("pinned") == 1L, neverForget = long("never_forget") == 1L, protected = long("protected") == 1L,
        derivedFrom = ids(str("derived_from")), embedding = blob("embedding")?.let { Vectors.fromBytes(it) }, embedModel = str("embed_model"),
        memoryType = runCatching { MemoryType.valueOf(str("memory_type") ?: "") }.getOrDefault(MemoryType.SEMANTIC),
        confidence = runCatching { Confidence.valueOf(str("confidence") ?: "") }.getOrDefault(Confidence.ASSERTED),
        validFrom = long("valid_from"),
        validUntil = long("valid_until"),
        supersededBy = long("superseded_by"),
        tags = stringList(str("tags_json")),
        entityRefs = entityRefs(str("entity_refs_json")),
        episodeId = long("episode_id"),
        version = (long("version") ?: 1L).toInt(),
    )

    private fun Memory.values() = ContentValues().apply {
        put("kind", kind); put("about", about); put("text", text); put("importance", importance); put("strength", strength)
        put("mentions", mentions); put("created_at", createdAt); put("updated_at", updatedAt); put("last_used_at", lastUsedAt)
        if (eventAt != null) put("event_at", eventAt) else putNull("event_at")
        put("source_ids", idsText(sourceIds)); put("source", source)
        put("pinned", if (pinned) 1 else 0); put("never_forget", if (neverForget) 1 else 0); put("protected", if (protected) 1 else 0)
        put("derived_from", idsText(derivedFrom))
        val e = embedding; if (e != null) put("embedding", Vectors.toBytes(e)) else putNull("embedding")
        put("embed_model", embedModel)
        put("memory_type", memoryType.name)
        put("confidence", confidence.name)
        if (validFrom != null) put("valid_from", validFrom) else putNull("valid_from")
        if (validUntil != null) put("valid_until", validUntil) else putNull("valid_until")
        if (supersededBy != null) put("superseded_by", supersededBy) else putNull("superseded_by")
        put("tags_json", stringListText(tags))
        put("entity_refs_json", entityRefsText(entityRefs))
        if (episodeId != null) put("episode_id", episodeId) else putNull("episode_id")
        put("version", version)
    }

    private fun Cursor.toSummary() = Summary(
        id = long("id")!!, period = str("period")!!, start = long("start")!!, end = long("end")!!, text = str("text")!!,
        createdAt = long("created_at")!!, needsRewrite = long("needs_rewrite") == 1L,
        embedding = blob("embedding")?.let { Vectors.fromBytes(it) }, embedModel = str("embed_model"),
        scopeKey = str("scope_key") ?: "",
        sourceMsgIds = ids(str("source_msg_ids_json")),
        sourceMemIds = ids(str("source_mem_ids_json")),
        contentHash = str("content_hash") ?: "",
    )

    private fun Summary.values() = ContentValues().apply {
        put("period", period); put("start", start); put("end", end); put("text", text); put("created_at", createdAt)
        put("needs_rewrite", if (needsRewrite) 1 else 0)
        val e = embedding; if (e != null) put("embedding", Vectors.toBytes(e)) else putNull("embedding")
        put("embed_model", embedModel)
        put("scope_key", scopeKey)
        put("source_msg_ids_json", idsText(sourceMsgIds))
        put("source_mem_ids_json", idsText(sourceMemIds))
        put("content_hash", contentHash)
    }

    private fun Cursor.toMessage() = Message(
        id = long("id")!!,
        role = Role.valueOf(str("role")!!),
        text = str("text")!!,
        createdAt = long("created_at")!!,
        deliverAt = long("deliver_at")!!,
        typingMs = long("typing_ms") ?: 0,
        seenAt = long("seen_at"),
        kind = str("kind") ?: Message.KIND_TEXT,
        exchangeId = long("exchange_id"),
        mark = str("mark"),
        editedAt = long("edited_at"),
        originalText = str("original_text"),
        deletedAt = long("deleted_at"),
        zoneId = str("zone_id"),
        localDate = str("local_date"),
        episodeId = long("episode_id"),
    )

    private fun Message.values() = ContentValues().apply {
        put("role", role.name)
        put("text", text)
        put("created_at", createdAt)
        put("deliver_at", deliverAt)
        put("typing_ms", typingMs)
        if (seenAt != null) put("seen_at", seenAt) else putNull("seen_at")
        put("kind", kind)
        if (exchangeId != null) put("exchange_id", exchangeId) else putNull("exchange_id")
        if (mark != null) put("mark", mark) else putNull("mark")
        put("edited_at", editedAt)
        put("original_text", originalText)
        put("deleted_at", deletedAt)
        if (zoneId != null) put("zone_id", zoneId) else putNull("zone_id")
        if (localDate != null) put("local_date", localDate) else putNull("local_date")
        if (episodeId != null) put("episode_id", episodeId) else putNull("episode_id")
    }

    private fun queryMessages(sql: String, args: Array<String>): List<Message> =
        readableDatabase.rawQuery(sql, args).use { c ->
            val out = ArrayList<Message>(c.count)
            while (c.moveToNext()) out += c.toMessage()
            out
        }

    override fun addMessage(m: Message): Long = transaction {
        val db = writableDatabase
        val id = db.insertOrThrow("messages", null, m.values())
        if (m.role == Role.USER && m.deletedAt == null) insertSharedUrls(db, id, m.text, m.createdAt)
        changed()
        id
    }

    override fun updateMessage(m: Message) {
        transaction {
            val db = writableDatabase
            db.update("messages", m.values(), "id = ?", arrayOf(m.id.toString()))
            replaceSharedUrls(db, m.id, m.role, m.deletedAt, m.text, m.createdAt)
            changed()
        }
    }

    private fun normalizedUrls(text: String): List<String> =
        LinkPreviewer.urlsIn(text).map { it.trim().trimEnd('/', '.', ',', ')').lowercase() }.distinct()

    private fun insertSharedUrls(db: SQLiteDatabase, msgId: Long, text: String, seenAt: Long) {
        for (url in normalizedUrls(text)) {
            db.execSQL(
                "INSERT OR IGNORE INTO shared_urls (url_norm, msg_id, seen_at) VALUES (?, ?, ?)",
                arrayOf<Any>(url, msgId, seenAt),
            )
        }
    }

    private fun replaceSharedUrls(db: SQLiteDatabase, msgId: Long, role: Role, deletedAt: Long?, text: String, seenAt: Long) {
        db.delete("shared_urls", "msg_id = ?", arrayOf(msgId.toString()))
        if (role == Role.USER && deletedAt == null) insertSharedUrls(db, msgId, text, seenAt)
    }

    override fun sharedUrls(): Set<String> {
        val dirty = index().indexState("shared_urls")?.dirtyCount ?: 0
        if (dirty > 0) return super.sharedUrls()
        return readableDatabase.rawQuery("SELECT DISTINCT url_norm FROM shared_urls", emptyArray()).use { c ->
            val out = HashSet<String>(c.count)
            while (c.moveToNext()) out += c.getString(0)
            out
        }
    }

    override fun message(id: Long): Message? =
        queryMessages("SELECT * FROM messages WHERE id = ?", arrayOf(id.toString())).firstOrNull()

    override fun messagesByIds(ids: Collection<Long>): List<Message> =
        ids.distinct().chunked(900).flatMap { batch ->
            val placeholders = batch.joinToString(",") { "?" }
            queryMessages("SELECT * FROM messages WHERE id IN ($placeholders)", batch.map { it.toString() }.toTypedArray())
        }

    override fun editMessage(id: Long, newText: String, at: Long): Message? =
        changeMessage(
            id,
            { before ->
                if (newText.isBlank() || newText == before.text) null else ContentValues().apply {
                    put("text", newText)
                    put("edited_at", at)
                    put("original_text", before.originalText ?: before.text)
                }
            },
            { db, before -> replaceSharedUrls(db, id, before.role, before.deletedAt, newText, before.createdAt) },
        )

    override fun deleteMessage(id: Long, at: Long): Message? =
        transaction {
            val current = message(id)?.takeIf { it.canDelete } ?: return@transaction null
            val update = ContentValues().apply { put("deleted_at", at) }
            val db = writableDatabase
            db.update("messages", update, "id = ?", arrayOf(id.toString()))
            db.delete("shared_urls", "msg_id = ?", arrayOf(id.toString()))
            changed()
            current
        }

    private fun changeMessage(
        id: Long,
        values: (Message) -> ContentValues?,
        after: ((SQLiteDatabase, Message) -> Unit)? = null,
    ): Message? =
        transaction {
            val current = message(id)?.takeIf { it.canEditOrDelete } ?: return@transaction null
            val update = values(current) ?: return@transaction null
            val db = writableDatabase
            db.update("messages", update, "id = ?", arrayOf(id.toString()))
            after?.invoke(db, current)
            changed()
            current
        }

    override fun recentMessages(limit: Int): List<Message> =
        queryMessages("SELECT * FROM messages WHERE deleted_at IS NULL ORDER BY deliver_at DESC, id DESC LIMIT ?",
            arrayOf(limit.toString())).reversed()

    override fun messagesAfter(id: Long): List<Message> =
        queryMessages("SELECT * FROM messages WHERE id > ? AND deleted_at IS NULL ORDER BY deliver_at, id", arrayOf(id.toString()))

    override fun deleteUndelivered(now: Long): Int =
        writableDatabase.delete("messages", "role = ? AND deliver_at > ?", arrayOf(Role.COMPANION.name, now.toString()))
            .also { if (it > 0) changed() }

    override fun markSeen(ids: List<Long>, at: Long) {
        if (ids.isEmpty()) return
        transaction {
            val db = writableDatabase
            for (id in ids) db.execSQL("UPDATE messages SET seen_at = ? WHERE id = ? AND seen_at IS NULL", arrayOf<Any>(at, id))
            changed()
        }
    }

    override fun setMark(id: Long, mark: String?) {
        writableDatabase.execSQL("UPDATE messages SET mark = ? WHERE id = ?", arrayOf<Any?>(mark, id))
        changed()
    }

    override fun addCost(c: CostEntry) {
        writableDatabase.insertOrThrow("cost_log", null, ContentValues().apply {
            put("at", c.at); put("job", c.job); put("model", c.model); put("provider", c.provider)
            put("prompt_tokens", c.promptTokens); put("completion_tokens", c.completionTokens)
            put("cached_tokens", c.cachedTokens); put("cost_usd", c.costUsd); put("latency_ms", c.latencyMs)
            put("ok", if (c.ok) 1 else 0); put("error", c.error)
            put("purpose", c.purpose); put("service", c.service); put("key_id", c.keyId)
        })
        changed()
    }

    override fun costSince(at: Long): Double =
        readableDatabase.rawQuery("SELECT COALESCE(SUM(cost_usd), 0) FROM cost_log WHERE at >= ?", arrayOf(at.toString())).use {
            if (it.moveToFirst()) it.getDouble(0) else 0.0
        }

    override fun costSinceForJob(at: Long, job: String): Double =
        readableDatabase.rawQuery(
            "SELECT COALESCE(SUM(cost_usd), 0) FROM cost_log WHERE at >= ? AND job = ?",
            arrayOf(at.toString(), job),
        ).use { if (it.moveToFirst()) it.getDouble(0) else 0.0 }

    override fun recentCosts(limit: Int): List<CostEntry> =
        readableDatabase.rawQuery("SELECT * FROM cost_log ORDER BY at DESC LIMIT ?", arrayOf(limit.toString())).use { c ->
            val out = ArrayList<CostEntry>()
            while (c.moveToNext()) out += CostEntry(
                id = c.long("id")!!, at = c.long("at")!!, job = c.str("job")!!, model = c.str("model")!!,
                provider = c.str("provider"), promptTokens = (c.long("prompt_tokens") ?: 0).toInt(),
                completionTokens = (c.long("completion_tokens") ?: 0).toInt(), cachedTokens = (c.long("cached_tokens") ?: 0).toInt(),
                costUsd = c.getDouble(c.getColumnIndexOrThrow("cost_usd")), latencyMs = c.long("latency_ms") ?: 0,
                ok = (c.long("ok") ?: 0) == 1L, error = c.str("error"),
                purpose = c.str("purpose").orEmpty(), service = c.str("service").orEmpty(), keyId = c.str("key_id"),
            )
            out
        }

    override fun get(key: String): String? =
        readableDatabase.rawQuery("SELECT value FROM kv WHERE key = ?", arrayOf(key)).use { if (it.moveToFirst()) it.getString(0) else null }

    override fun wipe(part: String) {
        transaction {
            val db = writableDatabase
            when (part) {
                "messages" -> {
                    db.delete("messages", null, null)
                    db.delete("conversation_episodes", null, null)
                    db.delete("shared_urls", null, null)
                    db.delete("exchange_provenance", null, null)
                    clearIndexedTypes(db, "item_type IN ('msg', 'episode')")
                }
                "memory" -> {
                    db.delete("memories", null, null)
                    db.delete("summaries", null, null)
                    db.delete("tombstones", null, null)
                    db.delete("exchange_provenance", null, null)
                    clearIndexedTypes(db, "item_type IN ('memory', 'summary')")
                }
                "life" -> {
                    db.delete("life", null, null)
                    db.delete("bond_events", null, null)
                }
                "bond_events" -> db.delete("bond_events", null, null)
                "costs" -> db.delete("cost_log", null, null)
            }
            changed()
        }
    }

    private fun clearIndexedTypes(db: SQLiteDatabase, selection: String) {
        db.delete("item_tags", selection, null)
        db.delete("item_entities", selection, null)
        db.delete("item_temporal", selection, null)
        runCatching { db.delete("search_fts", selection, null) }
        runCatching { db.delete("search_fts_fallback", selection, null) }
    }

    override fun deleteKvPrefix(prefix: String) {
        writableDatabase.delete("kv", "key LIKE ? ESCAPE '\\'", arrayOf(likePrefix(prefix)))
        changed()
    }

    override fun kvKeys(prefix: String): List<String> =
        readableDatabase.query("kv", arrayOf("key"), "key LIKE ? ESCAPE '\\'", arrayOf(likePrefix(prefix)), null, null, "key").use { c ->
            buildList { while (c.moveToNext()) add(c.getString(0)) }
        }

    private fun likePrefix(p: String) = p.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_") + "%"

    /** Writes a consistent copy of the whole database to [out], for a backup. */
    fun backupTo(out: OutputStream) {
        val db = writableDatabase
        val snapshot = File.createTempFile("backup-", ".db", cacheDir)
        try {
            try {
                db.execSQL("VACUUM INTO ?", arrayOf(snapshot.path))
            } catch (vacuumFailure: SQLiteException) {
                // Older Android SQLite versions don't support VACUUM INTO.
                try {
                    checkpointCopy(db, snapshot)
                } catch (checkpointFailure: Exception) {
                    checkpointFailure.addSuppressed(vacuumFailure)
                    throw checkpointFailure
                }
            }
            snapshot.inputStream().use { it.copyTo(out) }
        } finally {
            snapshot.delete()
        }
    }

    private fun checkpointCopy(db: SQLiteDatabase, snapshot: File) {
        val wal = File(db.path + "-wal")
        repeat(3) {
            val checkpointed = db.rawQuery("PRAGMA wal_checkpoint(TRUNCATE)", null).use { result ->
                result.moveToFirst() && result.getInt(0) == 0
            }
            if (checkpointed) {
                db.beginTransactionNonExclusive()
                try {
                    // A writer may have committed between the checkpoint and acquiring this lock.
                    // Copy only if there are still no frames outside the main database.
                    if (wal.length() == 0L) {
                        File(db.path).inputStream().use { input ->
                            snapshot.outputStream().use { input.copyTo(it) }
                        }
                        return
                    }
                } finally {
                    db.endTransaction()
                }
            }
        }
        error("The database was busy. Try backing up again.")
    }

    override fun put(key: String, value: String?) {
        if (value == null) writableDatabase.delete("kv", "key = ?", arrayOf(key))
        else check(writableDatabase.insertWithOnConflict("kv", null,
            ContentValues().apply { put("key", key); put("value", value) }, SQLiteDatabase.CONFLICT_REPLACE) != -1L)
        changed()
    }

    override fun nextId(counterKey: String): Long = transaction {
        val id = get(counterKey)?.toLongOrNull() ?: 1L
        check(id < Long.MAX_VALUE) { "ID counter exhausted: $counterKey" }
        put(counterKey, (id + 1).toString())
        id
    }

    override fun messagesBetween(start: Long, end: Long): List<Message> =
        queryMessages(
            "SELECT * FROM messages WHERE deleted_at IS NULL AND (CASE WHEN role = ? THEN deliver_at ELSE created_at END) >= ? " +
                "AND (CASE WHEN role = ? THEN deliver_at ELSE created_at END) < ? ORDER BY deliver_at, id",
            arrayOf(Role.COMPANION.name, start.toString(), Role.COMPANION.name, end.toString()),
        )

    override fun changeRevision(): Long = _changes.value

    private fun sharedKindsSql(): String = LinkV2.SHARED_MESSAGE_KINDS.joinToString(",") { "'" + it.replace("'", "''") + "'" }

    override fun sharedMessagesDescending(cutoff: Long, beforeDeliverAt: Long, beforeId: Long, limit: Int): List<Message> =
        queryMessages(
            "SELECT * FROM messages WHERE deleted_at IS NULL AND deliver_at <= ? AND role IN (?, ?) " +
                "AND kind IN (${sharedKindsSql()}) AND (deliver_at < ? OR (deliver_at = ? AND id < ?)) " +
                "ORDER BY deliver_at DESC, id DESC LIMIT ?",
            arrayOf(cutoff.toString(), Role.USER.name, Role.COMPANION.name,
                beforeDeliverAt.toString(), beforeDeliverAt.toString(), beforeId.toString(), limit.toString()),
        )

    override fun countSharedMessages(cutoff: Long): Int =
        readableDatabase.rawQuery(
            "SELECT COUNT(*) FROM messages WHERE deleted_at IS NULL AND deliver_at <= ? AND role IN (?, ?) " +
                "AND kind IN (${sharedKindsSql()})",
            arrayOf(cutoff.toString(), Role.USER.name, Role.COMPANION.name),
        ).use { c -> if (c.moveToFirst()) c.getInt(0) else 0 }

    override fun addMemory(m: Memory): Long = writableDatabase.insertOrThrow("memories", null, m.values()).also { changed() }

    override fun updateMemory(m: Memory) {
        writableDatabase.update("memories", m.values(), "id = ?", arrayOf(m.id.toString())); changed()
    }

    override fun restoreMemory(m: Memory) {
        writableDatabase.insertWithOnConflict("memories", null, m.values().apply { put("id", m.id) }, SQLiteDatabase.CONFLICT_REPLACE); changed()
    }

    override fun memory(id: Long): Memory? =
        readableDatabase.rawQuery("SELECT * FROM memories WHERE id = ? AND $ACTIVE_MEMORY", arrayOf(id.toString()))
            .use { if (it.moveToFirst()) it.toMemory() else null }

    override fun memories(): List<Memory> = queryMemories("SELECT * FROM memories WHERE $ACTIVE_MEMORY ORDER BY id")

    override fun memoriesIncludingPending(): List<Memory> = queryMemories("SELECT * FROM memories ORDER BY id")

    private fun queryMemories(sql: String): List<Memory> =
        readableDatabase.rawQuery(sql, emptyArray()).use { c ->
            val out = ArrayList<Memory>(c.count); while (c.moveToNext()) out += c.toMemory(); out
        }

    override fun deleteMemories(ids: Collection<Long>) {
        if (ids.isEmpty()) return
        transaction {
            val db = writableDatabase
            ids.forEach { db.delete("memories", "id = ?", arrayOf(it.toString())) }
            changed()
        }
    }

    override fun addSummary(s: Summary): Long = writableDatabase.insertOrThrow("summaries", null, s.values()).also { changed() }

    override fun updateSummary(s: Summary) {
        writableDatabase.update("summaries", s.values(), "id = ?", arrayOf(s.id.toString())); changed()
    }

    override fun summaries(): List<Summary> =
        readableDatabase.rawQuery("SELECT * FROM summaries ORDER BY start", emptyArray()).use { c ->
            val out = ArrayList<Summary>(c.count); while (c.moveToNext()) out += c.toSummary(); out
        }

    override fun deleteSummaries(ids: Collection<Long>) {
        if (ids.isEmpty()) return
        transaction {
            val db = writableDatabase
            ids.forEach { db.delete("summaries", "id = ?", arrayOf(it.toString())) }
            changed()
        }
    }

    override fun addTombstone(t: Tombstone): Long = writableDatabase.insertOrThrow("tombstones", null, ContentValues().apply {
        put("text", t.text); put("about", t.about); put("deleted_at", t.deletedAt)
        val e = t.embedding; if (e != null) put("embedding", Vectors.toBytes(e)) else putNull("embedding")
        put("embed_model", t.embedModel)
    }).also { changed() }

    override fun tombstones(): List<Tombstone> =
        readableDatabase.rawQuery("SELECT * FROM tombstones ORDER BY deleted_at", emptyArray()).use { c ->
            val out = ArrayList<Tombstone>(c.count)
            while (c.moveToNext()) out += Tombstone(id = c.long("id")!!, text = c.str("text")!!, about = c.str("about") ?: "",
                deletedAt = c.long("deleted_at")!!, embedding = c.blob("embedding")?.let { Vectors.fromBytes(it) }, embedModel = c.str("embed_model"))
            out
        }

    override fun deleteTombstone(id: Long) {
        writableDatabase.delete("tombstones", "id = ?", arrayOf(id.toString())); changed()
    }

    override fun putRecord(kind: String, key: String, json: String?) {
        val db = writableDatabase
        if (json == null) db.delete("life", "kind = ? AND key = ?", arrayOf(kind, key))
        else check(db.insertWithOnConflict("life", null, ContentValues().apply {
            put("kind", kind); put("key", key); put("json", json); put("updated", System.currentTimeMillis())
        }, SQLiteDatabase.CONFLICT_REPLACE) != -1L)
        changed()
    }

    override fun record(kind: String, key: String): String? =
        readableDatabase.rawQuery("SELECT json FROM life WHERE kind = ? AND key = ?", arrayOf(kind, key)).use {
            if (it.moveToFirst()) it.getString(0) else null
        }

    override fun records(kind: String): List<Pair<String, String>> =
        readableDatabase.rawQuery("SELECT key, json FROM life WHERE kind = ? ORDER BY key", arrayOf(kind)).use {
            val out = mutableListOf<Pair<String, String>>()
            while (it.moveToNext()) out += it.getString(0) to it.getString(1)
            out
        }
}
