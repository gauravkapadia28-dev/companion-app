package com.companionapp

import android.content.Context
import android.content.Intent
import android.database.sqlite.SQLiteDatabase
import android.net.Uri
import android.system.Os
import com.companionapp.core.CardExport
import com.companionapp.core.ChatExport
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
import kotlin.system.exitProcess

/**
 * A backup is one zip: the database (chat, memory, its life, settings, costs) and the photos you sent.
 * Keys are not in it, because Android's keystore keeps them on this phone only; add them again after a restore.
 */
object Backup {
    private const val DB_ENTRY = "companion.db"
    private const val IMAGES = "images/"
    private const val MAX_ENTRIES = 2_000
    private const val MAX_ENTRY_BYTES = 50L * 1024 * 1024
    private const val MAX_BACKUP_BYTES = 500L * 1024 * 1024
    private const val MAX_CARD_BYTES = 5L * 1024 * 1024

    suspend fun write(app: CompanionApp, uri: Uri): String = withContext(Dispatchers.IO) {
        val out = app.contentResolver.openOutputStream(uri) ?: error("Couldn't open the file to write")
        var photos = 0
        ZipOutputStream(out.buffered()).use { zip ->
            zip.putNextEntry(ZipEntry(DB_ENTRY))
            app.store.backupTo(zip)
            zip.closeEntry()
            Images.dir(app).listFiles()?.filter { it.isFile }?.forEach { f ->
                zip.putNextEntry(ZipEntry(IMAGES + f.name))
                f.inputStream().use { it.copyTo(zip) }
                zip.closeEntry()
                photos++
            }
        }
        "Backed up the chat, memory, its life and settings" + (if (photos > 0) ", and $photos photos" else "") + "."
    }

    /** Checks the zip, then replaces everything on the phone with it and restarts the app. */
    suspend fun restore(app: CompanionApp, uri: Uri) {
        withContext(Dispatchers.IO) {
            val live = app.getDatabasePath(DB_ENTRY)
            val parent = checkNotNull(live.parentFile)
            check(parent.isDirectory || parent.mkdirs()) { "Couldn't open the database folder." }
            // Stage next to each destination so that installing it only requires a rename.
            val dbStage = stagingDir(parent)
            try {
                val db = File(dbStage, DB_ENTRY)
                val images = Images.dir(app)
                val photoStage = stagingDir(checkNotNull(images.parentFile))
                val oldPhotos = File(photoStage, "old")
                val newPhotos = File(photoStage, "new")
                var installed = false
                try {
                    check(newPhotos.mkdir()) { "Couldn't stage the photos." }
                    unpack(app, uri, db, newPhotos)
                    validateDatabase(db)
                    synchronized(app.store) {
                        app.store.close()
                        // Don't discard a recovery journal or a WAL that might still hold live data.
                        for (suffix in listOf("-wal", "-journal", "-shm")) {
                            val sidecar = File(live.path + suffix)
                            if (sidecar.exists()) {
                                check(suffix == "-shm" || sidecar.length() == 0L) { "The live database is still in use." }
                                check(sidecar.delete()) { "Couldn't prepare the live database for restore." }
                            }
                        }
                        var photosMoved = false
                        try {
                            if (images.exists()) Os.rename(images.path, oldPhotos.path)
                            Os.rename(newPhotos.path, images.path)
                            photosMoved = true
                            // Atomic replacement: a failed rename leaves the original database in place.
                            Os.rename(db.path, live.path)
                            installed = true
                        } catch (e: Exception) {
                            try {
                                if (photosMoved) Os.rename(images.path, newPhotos.path)
                                if (oldPhotos.exists()) Os.rename(oldPhotos.path, images.path)
                            } catch (rollback: Exception) {
                                e.addSuppressed(rollback)
                            }
                            throw e
                        }
                    }
                } finally {
                    // If rollback itself failed, don't delete the only remaining copy of the old photos.
                    if (installed || !oldPhotos.exists()) photoStage.deleteRecursively()
                    else newPhotos.deleteRecursively()
                }
            } finally {
                dbStage.deleteRecursively()
            }
        }
        restart(app)
    }

    private fun stagingDir(parent: File): File =
        File.createTempFile("restore-", null, parent).apply {
            check(delete() && mkdir()) { "Couldn't create a restore folder." }
        }

    private fun unpack(app: CompanionApp, uri: Uri, db: File, photos: File) {
        val input = app.contentResolver.openInputStream(uri) ?: error("Couldn't open the file")
        var entries = 0
        var remaining = MAX_BACKUP_BYTES
        val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
        ZipInputStream(input.buffered()).use { zip ->
            while (true) {
                val e = zip.nextEntry ?: break
                require(++entries <= MAX_ENTRIES) { "This backup contains too many entries." }
                val name = e.name
                val target = when {
                    e.isDirectory || name.contains("..") -> null
                    name == DB_ENTRY -> db
                    name.startsWith(IMAGES) && name.count { it == '/' } == 1 -> File(photos, name.removePrefix(IMAGES))
                    else -> null
                }
                val limit = minOf(MAX_ENTRY_BYTES, remaining)
                val tooLarge = "This backup expands beyond the restore size limit."
                require(e.size <= limit) { tooLarge }
                // Count ignored entries too: advancing the ZIP stream would otherwise inflate them unbounded.
                remaining -= if (target == null) {
                    copyBounded(zip, null, limit, buffer, tooLarge)
                } else {
                    require(!target.exists()) { "This backup contains duplicate files." }
                    target.outputStream().use { copyBounded(zip, it, limit, buffer, tooLarge) }
                }
            }
        }
    }

    private fun validateDatabase(db: File) {
        require(db.isFile) { "This isn't a Companion backup (no database inside)." }
        SQLiteDatabase.openDatabase(db.path, null, SQLiteDatabase.OPEN_READONLY).use { staged ->
            staged.rawQuery("PRAGMA integrity_check", null).use { result ->
                require(result.moveToFirst() && result.getString(0) == "ok" && !result.moveToNext()) {
                    "The database in this backup is damaged."
                }
            }
            val version = staged.version
            require(version in 1..SqliteStore.SCHEMA_VERSION) { "This backup uses an unsupported database version." }
            val required = mutableSetOf("messages", "cost_log", "kv")
            if (version >= 2) required.addAll(listOf("memories", "summaries", "tombstones"))
            if (version >= 3) required += "life"
            staged.rawQuery("SELECT name FROM sqlite_master WHERE type = 'table'", null).use { tables ->
                while (tables.moveToNext()) required.remove(tables.getString(0))
            }
            require(required.isEmpty()) { "The database in this backup is missing required tables." }
        }
    }

    private fun copyBounded(input: InputStream, out: OutputStream?, limit: Long, buffer: ByteArray, tooLarge: String): Long {
        var written = 0L
        while (true) {
            val count = input.read(buffer, 0, minOf(buffer.size.toLong(), limit - written + 1).toInt())
            if (count < 0) return written
            require(count <= limit - written) { tooLarge }
            out?.write(buffer, 0, count)
            written += count
        }
    }

    suspend fun exportCard(app: CompanionApp, uri: Uri): String = withContext(Dispatchers.IO) {
        val json = CardExport.toV2(app.engine.character())
        app.contentResolver.openOutputStream(uri)?.use { it.write(json.toByteArray()) } ?: error("Couldn't open the file to write")
        "Saved the character as a card file."
    }

    /** Reads a character card (this app's own, or a chara_card_v2 from another app) into the studio. */
    suspend fun importCard(app: CompanionApp, uri: Uri): String = withContext(Dispatchers.IO) {
        val asset = app.contentResolver.openAssetFileDescriptor(uri, "r") ?: error("Couldn't open the file")
        val text = asset.use {
            val tooLarge = "Character cards must be 5 MB or smaller."
            require(it.length <= MAX_CARD_BYTES) { tooLarge }
            val bytes = ByteArrayOutputStream()
            // Providers may not know the file size, so enforce the same limit on the stream.
            it.createInputStream().use { stream ->
                copyBounded(stream, bytes, MAX_CARD_BYTES, ByteArray(DEFAULT_BUFFER_SIZE), tooLarge)
            }
            bytes.toByteArray().toString(Charsets.UTF_8)
        }
        val card = CardExport.fromV2(text, app.engine.behaviour().tags.tags)
        require(card.name.isNotBlank()) { "No character found in that file." }
        val before = runCatching { app.engine.character() }.getOrNull()
        app.engine.saveCharacter(card)
        if (before != null) app.engine.evolution.recordStudioEdit(before, card)
        "Loaded ${card.name} into the studio. The old card can be put back under Shape and grow, Changes."
    }

    suspend fun exportChat(app: CompanionApp, uri: Uri): String = withContext(Dispatchers.IO) {
        val text = ChatExport.text(app.store, app.clock, app.engine.character())
        app.contentResolver.openOutputStream(uri)?.use { it.write(text.toByteArray()) } ?: error("Couldn't open the file to write")
        "Saved the chat as text."
    }

    /** Deletes everything this app keeps: the database, photos, keys and the settings, then restarts it. */
    fun deleteEverything(app: CompanionApp) {
        app.store.close()
        val live = app.getDatabasePath(DB_ENTRY)
        listOf("", "-wal", "-shm", "-journal").forEach { File(live.path + it).delete() }
        Images.dir(app).deleteRecursively()
        app.cacheDir.deleteRecursively()
        app.vault.set(null); app.webVault.set(null); app.githubVault.set(null)
        androidx.work.WorkManager.getInstance(app).cancelAllWork()
        OutreachAlarm.cancelAll(app)
        restart(app)
    }

    private fun restart(context: Context) {
        val intent = context.packageManager.getLaunchIntentForPackage(context.packageName)
        if (intent != null) context.startActivity(Intent.makeRestartActivityTask(intent.component))
        exitProcess(0)
    }
}
