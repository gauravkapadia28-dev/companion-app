package com.companionapp

import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import com.companionapp.core.CostEntry
import com.companionapp.core.Message
import com.companionapp.core.Role
import com.companionapp.core.Store
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/** Everything lives in this one SQLite file, so a backup is a copy of it. */
class SqliteStore(context: Context) : SQLiteOpenHelper(context, "companion.db", null, 1), Store {

    private val _changes = MutableStateFlow(0L)
    /** Bumps on every write, so screens can re-read. */
    val changes: StateFlow<Long> = _changes

    private fun changed() { _changes.value = _changes.value + 1 }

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
                mark TEXT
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
                error TEXT
            )"""
        )
        db.execSQL("CREATE INDEX cost_at ON cost_log(at)")
        db.execSQL("CREATE TABLE kv (key TEXT PRIMARY KEY, value TEXT NOT NULL)")
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        // Later phases add migrations here, one version at a time.
    }

    private fun Cursor.str(c: String): String? = getColumnIndex(c).let { if (it < 0 || isNull(it)) null else getString(it) }
    private fun Cursor.long(c: String): Long? = getColumnIndex(c).let { if (it < 0 || isNull(it)) null else getLong(it) }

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
    }

    private fun queryMessages(sql: String, args: Array<String>): List<Message> =
        readableDatabase.rawQuery(sql, args).use { c ->
            val out = ArrayList<Message>(c.count)
            while (c.moveToNext()) out += c.toMessage()
            out
        }

    override fun addMessage(m: Message): Long = writableDatabase.insertOrThrow("messages", null, m.values()).also { changed() }

    override fun updateMessage(m: Message) {
        writableDatabase.update("messages", m.values(), "id = ?", arrayOf(m.id.toString()))
        changed()
    }

    override fun recentMessages(limit: Int): List<Message> =
        queryMessages("SELECT * FROM messages ORDER BY deliver_at DESC, id DESC LIMIT ?", arrayOf(limit.toString())).reversed()

    override fun messagesAfter(id: Long): List<Message> =
        queryMessages("SELECT * FROM messages WHERE id > ? ORDER BY deliver_at, id", arrayOf(id.toString()))

    override fun deleteUndelivered(now: Long): Int =
        writableDatabase.delete("messages", "role = ? AND deliver_at > ?", arrayOf(Role.COMPANION.name, now.toString()))
            .also { if (it > 0) changed() }

    override fun markSeen(ids: List<Long>, at: Long) {
        if (ids.isEmpty()) return
        val db = writableDatabase
        db.beginTransaction()
        try {
            for (id in ids) db.execSQL("UPDATE messages SET seen_at = ? WHERE id = ? AND seen_at IS NULL", arrayOf<Any>(at, id))
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
        changed()
    }

    override fun setMark(id: Long, mark: String?) {
        writableDatabase.execSQL("UPDATE messages SET mark = ? WHERE id = ?", arrayOf<Any?>(mark, id))
        changed()
    }

    override fun addCost(c: CostEntry) {
        writableDatabase.insert("cost_log", null, ContentValues().apply {
            put("at", c.at); put("job", c.job); put("model", c.model); put("provider", c.provider)
            put("prompt_tokens", c.promptTokens); put("completion_tokens", c.completionTokens)
            put("cached_tokens", c.cachedTokens); put("cost_usd", c.costUsd); put("latency_ms", c.latencyMs)
            put("ok", if (c.ok) 1 else 0); put("error", c.error)
        })
        changed()
    }

    override fun costSince(at: Long): Double =
        readableDatabase.rawQuery("SELECT COALESCE(SUM(cost_usd), 0) FROM cost_log WHERE at >= ?", arrayOf(at.toString())).use {
            if (it.moveToFirst()) it.getDouble(0) else 0.0
        }

    override fun recentCosts(limit: Int): List<CostEntry> =
        readableDatabase.rawQuery("SELECT * FROM cost_log ORDER BY at DESC LIMIT ?", arrayOf(limit.toString())).use { c ->
            val out = ArrayList<CostEntry>()
            while (c.moveToNext()) out += CostEntry(
                id = c.long("id")!!, at = c.long("at")!!, job = c.str("job")!!, model = c.str("model")!!,
                provider = c.str("provider"), promptTokens = (c.long("prompt_tokens") ?: 0).toInt(),
                completionTokens = (c.long("completion_tokens") ?: 0).toInt(), cachedTokens = (c.long("cached_tokens") ?: 0).toInt(),
                costUsd = c.getDouble(c.getColumnIndexOrThrow("cost_usd")), latencyMs = c.long("latency_ms") ?: 0,
                ok = (c.long("ok") ?: 0) == 1L, error = c.str("error"),
            )
            out
        }

    override fun get(key: String): String? =
        readableDatabase.rawQuery("SELECT value FROM kv WHERE key = ?", arrayOf(key)).use { if (it.moveToFirst()) it.getString(0) else null }

    override fun put(key: String, value: String?) {
        if (value == null) writableDatabase.delete("kv", "key = ?", arrayOf(key))
        else writableDatabase.insertWithOnConflict("kv", null, ContentValues().apply { put("key", key); put("value", value) },
            SQLiteDatabase.CONFLICT_REPLACE)
        changed()
    }
}
