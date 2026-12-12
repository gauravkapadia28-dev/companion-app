package com.companionapp

import android.content.Context
import android.content.Intent
import android.net.Uri
import com.companionapp.core.CardExport
import com.companionapp.core.ChatExport
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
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
        val tmp = File(app.cacheDir, "restore").apply { deleteRecursively(); mkdirs() }
        withContext(Dispatchers.IO) {
            val input = app.contentResolver.openInputStream(uri) ?: error("Couldn't open the file")
            ZipInputStream(input.buffered()).use { zip ->
                while (true) {
                    val e = zip.nextEntry ?: break
                    val name = e.name
                    // Only the two kinds of entry a backup holds, and no paths that climb out of the folder.
                    val ok = !e.isDirectory && !name.contains("..") &&
                        (name == DB_ENTRY || (name.startsWith(IMAGES) && name.count { it == '/' } == 1))
                    if (ok) File(tmp, name).apply { parentFile?.mkdirs() }.outputStream().use { zip.copyTo(it) }
                }
            }
            val db = File(tmp, DB_ENTRY)
            require(db.exists()) { "This isn't a Companion backup (no database inside)." }
            val header = db.inputStream().use { s -> ByteArray(16).also { s.read(it) } }
            require(String(header, Charsets.US_ASCII).startsWith("SQLite format 3")) { "The database in this backup is damaged." }

            app.store.close()
            val live = app.getDatabasePath(DB_ENTRY)
            listOf("", "-wal", "-shm", "-journal").forEach { File(live.path + it).delete() }
            db.copyTo(live, overwrite = true)
            val images = Images.dir(app)
            images.deleteRecursively(); images.mkdirs()
            File(tmp, IMAGES.trimEnd('/')).listFiles()?.forEach { it.copyTo(File(images, it.name), overwrite = true) }
            tmp.deleteRecursively()
        }
        restart(app)
    }

    suspend fun exportCard(app: CompanionApp, uri: Uri): String = withContext(Dispatchers.IO) {
        val json = CardExport.toV2(app.engine.character())
        app.contentResolver.openOutputStream(uri)?.use { it.write(json.toByteArray()) } ?: error("Couldn't open the file to write")
        "Saved the character as a card file."
    }

    /** Reads a character card (this app's own, or a chara_card_v2 from another app) into the studio. */
    suspend fun importCard(app: CompanionApp, uri: Uri): String = withContext(Dispatchers.IO) {
        val text = app.contentResolver.openInputStream(uri)?.use { it.readBytes().toString(Charsets.UTF_8) } ?: error("Couldn't open the file")
        val card = CardExport.fromV2(text)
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
