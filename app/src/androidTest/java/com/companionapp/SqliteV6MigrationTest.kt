package com.companionapp

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.companionapp.core.Confidence
import com.companionapp.core.IndexItemType
import com.companionapp.core.MemoryType
import com.companionapp.core.Message
import com.companionapp.core.Role
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

@RunWith(AndroidJUnit4::class)
class SqliteV6MigrationTest {

    private lateinit var context: Context
    private val stores = mutableListOf<SqliteStore>()

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext<Context>()
        closeStores()
        deleteDatabaseFiles()
    }

    @After
    fun tearDown() {
        closeStores()
        deleteDatabaseFiles()
    }

    @Test
    fun upgradesV5DatabaseToV6AndIsIdempotent() {
        createV5Database()
        val store = newStore()
        val db = store.writableDatabase

        val firstRow = store.message(1L)
        assertNotNull(firstRow)
        val first = firstRow!!
        assertEquals(Role.USER, first.role)
        assertEquals("legacy hello", first.text)
        assertEquals(1_000L, first.createdAt)
        assertNull(first.zoneId)
        assertNull(first.localDate)
        assertNull(first.episodeId)

        val secondRow = store.message(2L)
        assertNotNull(secondRow)
        val second = secondRow!!
        assertEquals(Role.COMPANION, second.role)
        assertEquals("legacy reply", second.text)
        assertEquals(listOf("legacy hello", "legacy reply"), store.recentMessages(10).map { it.text })

        val memoryRow = store.memory(1L)
        assertNotNull(memoryRow)
        val memory = memoryRow!!
        assertEquals("legacy memory", memory.text)
        assertEquals("legacy", memory.about)
        assertEquals(MemoryType.SEMANTIC, memory.memoryType)
        assertEquals(Confidence.ASSERTED, memory.confidence)
        assertNull(memory.validFrom)
        assertNull(memory.validUntil)
        assertNull(memory.supersededBy)
        assertTrue(memory.tags.isEmpty())
        assertTrue(memory.entityRefs.isEmpty())
        assertNull(memory.episodeId)
        assertEquals(1, memory.version)

        val summaries = store.summaries()
        assertEquals(1, summaries.size)
        val summary = summaries.single()
        assertEquals("legacy summary", summary.text)
        assertEquals("day", summary.period)
        assertEquals("", summary.scopeKey)
        assertTrue(summary.sourceMsgIds.isEmpty())
        assertTrue(summary.sourceMemIds.isEmpty())
        assertEquals("", summary.contentHash)

        val tables = tableNames(db)
        for (table in listOf(
            "conversation_episodes",
            "item_tags",
            "item_entities",
            "item_temporal",
            "exchange_provenance",
            "bond_events",
            "index_state",
            "shared_urls",
        )) {
            assertTrue("missing table $table", table in tables)
        }
        assertTrue("missing FTS table", "search_fts" in tables || "search_fts_fallback" in tables)

        val messageColumns = columnNames(db, "messages")
        for (column in listOf("zone_id", "local_date", "episode_id")) {
            assertTrue("missing messages.$column", column in messageColumns)
        }
        val memoryColumns = columnNames(db, "memories")
        for (column in listOf(
            "memory_type",
            "confidence",
            "valid_from",
            "valid_until",
            "superseded_by",
            "tags_json",
            "entity_refs_json",
            "episode_id",
            "version",
        )) {
            assertTrue("missing memories.$column", column in memoryColumns)
        }
        val summaryColumns = columnNames(db, "summaries")
        for (column in listOf("scope_key", "source_msg_ids_json", "source_mem_ids_json", "content_hash")) {
            assertTrue("missing summaries.$column", column in summaryColumns)
        }

        val index = store.index()
        val indexedNames = listOf("search_fts", "item_tags", "item_entities", "item_temporal", "shared_urls")
        for (name in indexedNames) {
            val stateRow = index.indexState(name)
            assertNotNull("missing index_state $name", stateRow)
            val state = stateRow!!
            assertEquals(6, state.schemaRev)
            assertTrue("$name should be dirty", state.dirtyCount > 0)
        }

        // Re-running the v6 upgrade on an already upgraded database must be safe.
        store.onUpgrade(db, 5, 6)
        store.onUpgrade(db, 5, 6)

        assertEquals("legacy hello", store.message(1L)!!.text)
        assertEquals("legacy reply", store.message(2L)!!.text)
        assertEquals("legacy memory", store.memory(1L)!!.text)
        assertEquals("legacy summary", store.summaries().single().text)

        for (name in indexedNames) {
            val stateRow = index.indexState(name)
            assertNotNull("missing index_state $name after rerun", stateRow)
            val state = stateRow!!
            assertEquals(6, state.schemaRev)
            assertTrue("$name should remain dirty", state.dirtyCount > 0)
        }
        val stateCount = db.rawQuery("SELECT COUNT(*) FROM index_state", null).use { cursor ->
            cursor.moveToFirst()
            cursor.getInt(0)
        }
        assertEquals(indexedNames.size, stateCount)
    }

    @Test
    fun ftsSearchReturnsPositiveDescendingScoresAndNoDuplicates() {
        val store = newStore()
        val index = store.index()

        // Upserting the same item twice must leave a single indexed row.
        index.upsertFts(IndexItemType.MEMORY, 42L, "Pune train", "Pune train commute", "commute")
        index.upsertFts(IndexItemType.MEMORY, 42L, "Pune train", "Pune train train commute", "commute")
        index.upsertFts(IndexItemType.MEMORY, 43L, "Pune weather", "Pune weather note", "weather")

        val hits = index.searchFts("Pune train", setOf(IndexItemType.MEMORY), 10)

        assertEquals(2, hits.size)
        assertEquals(1, hits.count { it.itemId == 42L })
        assertEquals(1, hits.count { it.itemId == 43L })
        assertTrue(hits.all { it.bm25Score >= 0.0 })
        assertEquals(42L, hits.first().itemId)
        assertTrue(hits.zipWithNext().all { (a, b) -> a.bm25Score >= b.bm25Score })
    }

    @Test
    fun sharedUrlsRemovesDeletedAndEditedUrls() {
        val store = newStore()

        val first = store.addMessage(
            Message(
                role = Role.USER,
                text = "see https://example.org/secret",
                createdAt = 1_000L,
                deliverAt = 1_000L,
            ),
        )
        assertTrue("https://example.org/secret" in store.sharedUrls())

        assertNotNull(store.editMessage(first, "link removed", 2_000L))
        assertFalse("https://example.org/secret" in store.sharedUrls())

        val second = store.addMessage(
            Message(
                role = Role.USER,
                text = "another https://example.org/second",
                createdAt = 3_000L,
                deliverAt = 3_000L,
            ),
        )
        assertTrue("https://example.org/second" in store.sharedUrls())

        assertNotNull(store.deleteMessage(second, 4_000L))
        assertFalse("https://example.org/second" in store.sharedUrls())
    }

    private fun newStore(): SqliteStore = SqliteStore(context).also { stores += it }

    private fun closeStores() {
        stores.forEach { runCatching { it.close() } }
        stores.clear()
    }

    private fun databaseFile(): File = context.getDatabasePath("companion.db")

    private fun deleteDatabaseFiles() {
        val file = databaseFile()
        listOf(
            file,
            File(file.path + "-wal"),
            File(file.path + "-shm"),
            File(file.path + "-journal"),
        ).forEach { it.delete() }
    }

    private fun createV5Database() {
        val file = databaseFile()
        file.parentFile?.mkdirs()
        val db = SQLiteDatabase.openOrCreateDatabase(file, null)
        try {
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
                    deleted_at INTEGER
                )""",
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
                )""",
            )
            db.execSQL("CREATE INDEX cost_at ON cost_log(at)")
            db.execSQL("CREATE TABLE kv (key TEXT PRIMARY KEY, value TEXT NOT NULL)")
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
                    embed_model TEXT
                )""",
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
                    embed_model TEXT
                )""",
            )
            db.execSQL(
                """CREATE TABLE tombstones (
                    id INTEGER PRIMARY KEY AUTOINCREMENT,
                    text TEXT NOT NULL,
                    about TEXT NOT NULL DEFAULT '',
                    deleted_at INTEGER NOT NULL,
                    embedding BLOB,
                    embed_model TEXT
                )""",
            )
            db.execSQL(
                """CREATE TABLE life (
                    kind TEXT NOT NULL,
                    key TEXT NOT NULL,
                    json TEXT NOT NULL,
                    updated INTEGER NOT NULL,
                    PRIMARY KEY (kind, key)
                )""",
            )

            db.execSQL(
                "INSERT INTO messages (id, role, text, created_at, deliver_at, typing_ms, kind) " +
                    "VALUES (1, 'USER', 'legacy hello', 1000, 1000, 0, 'text')",
            )
            db.execSQL(
                "INSERT INTO messages (id, role, text, created_at, deliver_at, typing_ms, kind) " +
                    "VALUES (2, 'COMPANION', 'legacy reply', 2000, 2000, 0, 'text')",
            )
            db.execSQL(
                "INSERT INTO memories (id, kind, about, text, importance, strength, mentions, " +
                    "created_at, updated_at, last_used_at, source) " +
                    "VALUES (1, 'fact', 'legacy', 'legacy memory', 3, 2.5, 2, 1000, 2000, 2000, 'chat')",
            )
            db.execSQL(
                "INSERT INTO summaries (id, period, start, end, text, created_at) " +
                    "VALUES (1, 'day', 0, 1000, 'legacy summary', 1000)",
            )

            db.version = 5
        } finally {
            db.close()
        }
    }

    private fun tableNames(db: SQLiteDatabase): Set<String> =
        db.rawQuery("SELECT name FROM sqlite_master WHERE type = 'table'", null).use { cursor ->
            buildSet {
                while (cursor.moveToNext()) add(cursor.getString(0))
            }
        }

    private fun columnNames(db: SQLiteDatabase, table: String): Set<String> =
        db.rawQuery("PRAGMA table_info($table)", null).use { cursor ->
            buildSet {
                while (cursor.moveToNext()) add(cursor.getString(cursor.getColumnIndexOrThrow("name")))
            }
        }
}
