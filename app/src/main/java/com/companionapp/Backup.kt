package com.companionapp

import android.content.Context
import android.content.Intent
import android.database.sqlite.SQLiteDatabase
import android.net.Uri
import android.system.Os
import com.companionapp.core.CardExport
import com.companionapp.core.CardImport
import com.companionapp.core.CharacterCard
import com.companionapp.core.ChatExport
import com.companionapp.core.ForgottenCarry
import com.companionapp.core.RestoreRecovery
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream
import kotlin.system.exitProcess

/**
 * A backup is one zip: the database (chat, memory, its life, settings, costs) and the photos you sent.
 * Keys are not in it, because Android's keystore keeps them on this phone only; add them again after a restore.
 */
object Backup {
    private const val DB_ENTRY = "companion.db"
    private const val IMAGES = "images/"
    private const val MAX_ENTRIES = 20_000
    private const val MAX_ENTRY_BYTES = 50L * 1024 * 1024
    private const val MAX_BACKUP_BYTES = 500L * 1024 * 1024
    private const val MAX_CARD_BYTES = 5L * 1024 * 1024

    suspend fun write(app: CompanionApp, uri: Uri): String = withContext(Dispatchers.IO) {
        val out = app.contentResolver.openOutputStream(uri) ?: error("Couldn't open the file to write")
        var photos = 0
        ZipOutputStream(out.buffered()).use { zip ->
            val database = ZipEntry(DB_ENTRY)
            zip.putNextEntry(database)
            app.store.backupTo(zip)
            zip.closeEntry()
            val files = Images.dir(app).listFiles()?.filter { it.isFile }.orEmpty()
            // A backup that Restore would refuse is no backup, so say so now.
            check(files.size < MAX_ENTRIES && database.size + files.sumOf { it.length() } <= MAX_BACKUP_BYTES) {
                "There's more here than one backup can hold, so it can't be used."
            }
            files.forEach { f ->
                zip.putNextEntry(ZipEntry(IMAGES + f.name))
                f.inputStream().use { it.copyTo(zip) }
                zip.closeEntry()
                photos++
            }
        }
        "Backed up the chat, memory, its life and settings" + (if (photos > 0) ", and $photos photos" else "") + "."
    }

    /** What a staged backup will replace, shown before anything live changes. */
    data class StagedRestore(
        val txId: String,
        val databaseOk: Boolean,
        val photoCount: Int,
        val missingPhotos: List<String>,
        /** False when what was forgotten since the backup can't be read, so the backup may bring it back. */
        val keepsForgotten: Boolean = true,
    )

    /**
     * Validates the zip and stages it next to its destinations behind a durable preview record.
     * Live data is untouched; a failure or cancel removes the stage only. Round 4, A-D3 (D16): free
     * space for staged files, rollback copies and recovery overhead is checked before unpacking or
     * quiescing; an actual write failure is still handled by the existing rollback path.
     */
    suspend fun stage(app: CompanionApp, uri: Uri): StagedRestore = withContext(Dispatchers.IO) {
        val paths = app.recoveryPaths
        val txId = java.util.UUID.randomUUID().toString()
        RestoreRecovery.preflightSpace(paths, archiveBytes(app, uri), 0L, 0L)
            .let { check(it.ok) { it.message ?: "Not enough free space to restore this backup." } }
        RestoreRecovery.beginPreview(paths, txId)
        try {
            unpack(app, uri, paths.dbStageFile, paths.photosNew)
            validateDatabase(paths.dbStageFile)
            RestoreRecovery.preflightCommitSpace(paths)
                .let { check(it.ok) { it.message ?: "Not enough free space to restore this backup." } }
            val photos = paths.photosNew.listFiles()?.count { it.isFile } ?: 0
            StagedRestore(txId, databaseOk = true, photoCount = photos,
                missingPhotos = missingPhotos(paths.dbStageFile, paths.photosNew))
        } catch (failure: Throwable) {
            runCatching { RestoreRecovery.cancelPreview(paths) }
            throw failure
        }
    }

    /** Cancels a preview: the live database and photos are left exactly as they were. */
    fun cancelStaged(app: CompanionApp) {
        runCatching { RestoreRecovery.cancelPreview(app.recoveryPaths) }
    }

    /**
     * Round 4, A-D3 (D6): stages another backup into the isolated recovery stage while the live store
     * is still quarantined. The existing record, staged/live/old copies, sidecars and quarantine are
     * never touched; a failure, cancel or invalid input removes only this isolated stage.
     * The archive format is an unencrypted zip (there is no passphrase); its format, bounded entry
     * sizes and SQLite integrity/version are validated here, and an encrypted or unsupported archive
     * fails extraction and changes nothing.
     */
    suspend fun stageForRecovery(app: CompanionApp, uri: Uri): StagedRestore = withContext(Dispatchers.IO) {
        val paths = app.recoveryPaths
        val txId = java.util.UUID.randomUUID().toString()
        RestoreRecovery.preflightSpace(paths, archiveBytes(app, uri), 0L, 0L)
            .let { check(it.ok) { it.message ?: "Not enough free space to restore this backup." } }
        RestoreRecovery.beginRecoveryPreview(paths, txId)
        try {
            unpack(app, uri, paths.recoveryStageDb, paths.recoveryStagePhotos)
            validateDatabase(paths.recoveryStageDb)
            RestoreRecovery.preflightRecoverySpace(paths)
                .let { check(it.ok) { it.message ?: "Not enough free space to restore this backup." } }
            val photos = paths.recoveryStagePhotos.listFiles()?.count { it.isFile } ?: 0
            StagedRestore(txId, databaseOk = true, photoCount = photos,
                missingPhotos = missingPhotos(paths.recoveryStageDb, paths.recoveryStagePhotos),
                keepsForgotten = ForgottenCarry.file(paths).isFile)
        } catch (failure: Throwable) {
            runCatching { RestoreRecovery.cancelRecoveryPreview(paths) }
            throw failure
        }
    }

    /** Cancels a recovery preview: only the isolated stage goes; the quarantined original stays. */
    fun cancelRecoveryStaged(app: CompanionApp) {
        runCatching { RestoreRecovery.cancelRecoveryPreview(app.recoveryPaths) }
    }

    /**
     * Round 4, A-D3 (D6): installs a validated recovery stage over the unverifiable state through the
     * same quiesce/join, marker, swap and rollback machinery, then restarts. Secrets are never reset;
     * a failure leaves the app in recovery with Retry and Restore another backup both available.
     */
    suspend fun commitFromRecovery(app: CompanionApp, staged: StagedRestore) {
        withContext(Dispatchers.IO) {
            val paths = app.recoveryPaths
            val space = RestoreRecovery.preflightRecoverySpace(paths)
            check(space.ok) { space.message ?: "Not enough free space to restore this backup." }
            var installed = false
            var failureMessage: String? = null
            withContext(NonCancellable) {
                try {
                    app.backgroundJobs.stopForRestore {
                        when (val out = RestoreRecovery.commitRecovery(paths, staged.txId)) {
                            is RestoreRecovery.RecoveryOutcome.Committed -> installed = true
                            is RestoreRecovery.RecoveryOutcome.NotEnoughSpace ->
                                throw IllegalStateException(out.check.message ?: "Not enough free space to restore this backup.")
                            is RestoreRecovery.RecoveryOutcome.Failed -> throw IllegalStateException(out.reason)
                        }
                    }
                } catch (failure: Throwable) {
                    failureMessage = failure.message ?: "The restore couldn't finish. Both copies are kept."
                }
            }
            if (installed) {
                restart(app)
                return@withContext
            }
            throw IllegalStateException(failureMessage ?: "The restore couldn't finish. Both copies are kept.")
        }
    }

    /** The backup archive's size when the provider knows it; 0 otherwise (still bounded on unpack). */
    private fun archiveBytes(app: CompanionApp, uri: Uri): Long =
        runCatching { app.contentResolver.openAssetFileDescriptor(uri, "r")?.use { it.length } }.getOrNull()
            ?.takeIf { it > 0L } ?: 0L

    /**
     * Pauses workers, records the prepared phase, then swaps photos and database as one recoverable pair
     * and restarts. A failure before the commit record rolls the previous pair back; cleanup never rolls
     * a committed restore back. Process death at any step is finished by RestoreRecovery on next start.
     */
    suspend fun commit(app: CompanionApp, staged: StagedRestore) {
        withContext(Dispatchers.IO) {
            val paths = app.recoveryPaths
            // Round 4, A-D3 (D16): check free space for the additional staged files, rollback copies
            // and recovery overhead before writing the prepared marker or quiescing workers.
            RestoreRecovery.preflightCommitSpace(paths)
                .let { check(it.ok) { it.message ?: "Not enough free space to restore this backup." } }
            RestoreRecovery.prepare(paths, staged.txId, RestoreRecovery.hasPriorDb(paths), RestoreRecovery.hasPriorPhotos(paths))
            var installed = false
            var storeClosed = false
            withContext(NonCancellable) {
                try {
                    app.backgroundJobs.stopForRestore {
                        runCatching { androidx.work.WorkManager.getInstance(app).cancelAllWork().result.get(30, TimeUnit.SECONDS) }
                        OutreachAlarm.cancelAll(app)
                        synchronized(app.store) {
                            if (app.readiness() is com.companionapp.core.Readiness.Ready) {
                                ForgottenCarry.save(app.store, ForgottenCarry.file(paths))
                            } else {
                                runCatching { ForgottenCarry.save(app.store, ForgottenCarry.file(paths)) }
                            }
                            app.store.close()
                            storeClosed = true
                            // Don't discard a recovery journal or a WAL that might still hold live data.
                            for (suffix in listOf("-wal", "-journal", "-shm")) {
                                val sidecar = File(paths.dbLive.path + suffix)
                                if (sidecar.exists()) {
                                    check(suffix == "-shm" || sidecar.length() == 0L) { "The live database is still in use." }
                                    check(sidecar.delete()) { "Couldn't prepare the live database for restore." }
                                }
                            }
                            RestoreRecovery.commit(paths)
                            installed = true
                        }
                    }
                } catch (failure: Throwable) {
                    val outcome = runCatching { RestoreRecovery.recover(paths) }.getOrNull()
                    if (outcome is RestoreRecovery.Outcome.Committed) {
                        restart(app)
                        return@withContext
                    }
                    // Before commit the original pair is back; resume the original schedules only if the store is still open.
                    if (outcome is RestoreRecovery.Outcome.RolledBack) runCatching { ForgottenCarry.file(paths).delete() }
                    if (!storeClosed) {
                        runCatching {
                            app.engine.dueAt()?.let { app.scheduler.schedule(it) }
                            app.engine.pendingDelete()?.let { app.scheduler.scheduleDeleteCommit(it.second) }
                            app.memoryScheduler.schedule()
                            OutreachAlarm.schedule(app)
                        }.exceptionOrNull()?.let { failure.addSuppressed(it) }
                    }
                    throw failure
                }
            }
            if (installed) restart(app)
        }
    }

    /** Checks the zip, then replaces everything on the phone with it and restarts the app. */
    suspend fun restore(app: CompanionApp, uri: Uri) {
        val staged = stage(app, uri)
        commit(app, staged)
    }

    /** Photos the backup's messages refer to that aren't inside it, when the keys make that detectable. */
    private fun missingPhotos(dbFile: File, photosDir: File): List<String> {
        val present = photosDir.listFiles()?.filter { it.isFile }?.map { it.name }?.toSet().orEmpty()
        val referenced = mutableSetOf<String>()
        runCatching {
            SQLiteDatabase.openDatabase(dbFile.path, null, SQLiteDatabase.OPEN_READONLY).use { staged ->
                staged.rawQuery("SELECT value FROM kv WHERE key LIKE 'image.path.%' OR key LIKE 'picture\\_kept.%' ESCAPE '\\'", null).use { rows ->
                    while (rows.moveToNext()) {
                        val value = rows.getString(0) ?: continue
                        val name = value.substringAfterLast('/').substringAfterLast('\\')
                        if (name.isNotBlank()) referenced += name
                    }
                }
            }
        }
        return referenced.filter { it !in present }.sorted()
    }

    private fun unpack(app: CompanionApp, uri: Uri, db: File, photos: File) {
        val input = app.contentResolver.openInputStream(uri) ?: error("Couldn't open the file")
        val tempZip = File(db.parentFile ?: app.cacheDir, "restore-archive.zip")
        val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
        try {
            input.buffered().use { src ->
                tempZip.outputStream().use { dst ->
                    copyBounded(src, dst, MAX_BACKUP_BYTES, buffer, "This backup exceeds the restore size limit.")
                }
            }
            var entries = 0
            var remaining = MAX_BACKUP_BYTES
            // ZipFile validates the ZIP End-of-Central-Directory and Central Directory, rejecting entry-boundary truncation.
            ZipFile(tempZip).use { zip ->
                val list = zip.entries()
                while (list.hasMoreElements()) {
                    val e = list.nextElement()
                    require(++entries <= MAX_ENTRIES) { "This backup contains too many entries." }
                    val name = e.name
                    val fileName = name.removePrefix(IMAGES)
                    val target = when {
                        e.isDirectory || name.contains("..") -> null
                        name == DB_ENTRY -> db
                        name.startsWith(IMAGES) && name.count { it == '/' } == 1 && fileName.isNotEmpty() -> File(photos, fileName)
                        else -> null
                    }
                    val limit = if (target == db) remaining else minOf(MAX_ENTRY_BYTES, remaining)
                    val tooLarge = "This backup expands beyond the restore size limit."
                    require(e.size >= -1L && e.size <= limit) { tooLarge }
                    remaining -= zip.getInputStream(e).use { entryStream ->
                        if (target == null) {
                            copyBounded(entryStream, null, limit, buffer, tooLarge)
                        } else {
                            require(!target.exists()) { "This backup contains duplicate files." }
                            target.outputStream().use { copyBounded(entryStream, it, limit, buffer, tooLarge) }
                        }
                    }
                }
            }
        } finally {
            runCatching { tempZip.delete() }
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
            if (version >= 6) required.addAll(listOf("conversation_episodes", "exchange_provenance", "bond_events", "index_state", "shared_urls"))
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
        val json = CardExport.toV2(app.engine.character(),
            options = app.behaviour.options, weekContent = app.behaviour.weekContent)
        app.contentResolver.openOutputStream(uri)?.use { it.write(json.toByteArray()) } ?: error("Couldn't open the file to write")
        "Saved the character as a card file."
    }

    /** Decodes a character card without saving anything, for the import preview (A1 Import). */
    suspend fun readCard(app: CompanionApp, uri: Uri): CardImport.Preview = withContext(Dispatchers.IO) {
        val asset = app.contentResolver.openAssetFileDescriptor(uri, "r") ?: error("Couldn't open the file")
        val text = asset.use {
            val tooLarge = "Character cards must be 5 MB or smaller."
            require(it.length in 0..MAX_CARD_BYTES) { tooLarge }
            val bytes = ByteArrayOutputStream()
            // Providers may not know the file size, so enforce the same limit on the stream.
            it.createInputStream().use { stream ->
                copyBounded(stream, bytes, MAX_CARD_BYTES, ByteArray(DEFAULT_BUFFER_SIZE), tooLarge)
            }
            bytes.toByteArray().toString(Charsets.UTF_8)
        }
        CardImport.preview(text, app.behaviour.tags.tags)
    }

    private fun validateCardIds(card: CharacterCard) {
        val duplicates = com.companionapp.core.SupplementalDetails.duplicateIds(card)
        require(duplicates.isEmpty()) {
            "That card has more than one detail with the same ID (" + duplicates.joinToString(", ") + "), so it wasn't loaded."
        }
        val activityDuplicates = card.week?.let { com.companionapp.core.WeekEdit.duplicateActivityIds(it) }.orEmpty()
        require(activityDuplicates.isEmpty()) {
            "That card has more than one activity with the same ID (" + activityDuplicates.joinToString(", ") + "), so it wasn't loaded."
        }
        val profileDuplicates = com.companionapp.core.ProfileDetails.duplicateIds(card)
        require(profileDuplicates.isEmpty()) {
            "That card has more than one saved detail with the same ID (" + profileDuplicates.joinToString(", ") + "), so it wasn't loaded."
        }
        val bondDuplicates = com.companionapp.core.BondHistory.duplicateIds(card)
        require(bondDuplicates.isEmpty()) {
            "That card has more than one bond period with the same ID (" + bondDuplicates.joinToString(", ") + "), so it wasn't loaded."
        }
        val interestDuplicates = card.interestEntries.groupingBy { it.id }.eachCount().filterValues { it > 1 }.keys
        require(interestDuplicates.isEmpty()) {
            "That card has more than one interest with the same ID (" + interestDuplicates.joinToString(", ") + "), so it wasn't loaded."
        }
    }

    /**
     * Applies a previewed card with an explicit [mode] (UPDATE or FRESH_START).
     * FRESH_START cancels prior workers/alarms, closes sharing streams/staging, wipes local Chat/Memory/Life/photos,
     * revokes background permission, bumps store generation, and writes a fresh identity with zero inherited history.
     */
    suspend fun applyImportedCard(app: CompanionApp, card: CharacterCard, mode: com.companionapp.core.Evolution.ImportMode): String =
        withContext(Dispatchers.IO) {
            require(card.name.isNotBlank()) { "No character found in that file." }
            validateCardIds(card)
            if (mode == com.companionapp.core.Evolution.ImportMode.FRESH_START) {
                val filesToDelete = mutableListOf<String>()
                app.backgroundJobs.stopForRestore {
                    runCatching { androidx.work.WorkManager.getInstance(app).cancelAllWork().result.get(30, TimeUnit.SECONDS) }
                    OutreachAlarm.cancelAll(app)
                    com.companionapp.share.LinkProviderStreams.closeAll()
                    app.linkStaging.clear()
                    app.store.transaction {
                        com.companionapp.core.DataWiper.wipe(app.store, com.companionapp.core.DataWiper.CHAT, deleteFile = { filesToDelete += it })
                        com.companionapp.core.DataWiper.wipe(app.store, com.companionapp.core.DataWiper.MEMORY, deleteFile = { filesToDelete += it })
                        com.companionapp.core.DataWiper.wipe(app.store, com.companionapp.core.DataWiper.LIFE, deleteFile = { filesToDelete += it })
                        app.store.put(com.companionapp.core.Entry.KEY_BACKGROUND_OPTIN, null)
                        com.companionapp.core.Readiness.bumpStoreGeneration(app.store)
                        app.engine.adoptStoreGeneration()
                        app.engine.evolution.importCard(card, com.companionapp.core.Evolution.ImportMode.FRESH_START)
                    }
                }
                filesToDelete.forEach { runCatching { Images.delete(app, it) } }
                runCatching { Images.dir(app).listFiles()?.filter { it.isFile }?.forEach { it.delete() } }
                return@withContext "Started fresh with ${card.name}."
            }
            try {
                app.engine.evolution.importCard(card, com.companionapp.core.Evolution.ImportMode.UPDATE)
            } catch (failure: IllegalStateException) {
                throw failure
            } catch (failure: Exception) {
                throw IllegalStateException("The card couldn't be saved, so nothing was changed.", failure)
            }
            "Updated ${card.name}. The old card can be put back from History."
        }

    /**
     * Backward-compatible overload mapping [sameCharacter] to explicit [Evolution.ImportMode].
     */
    suspend fun applyImportedCard(app: CompanionApp, card: CharacterCard, sameCharacter: Boolean? = null): String {
        val evolution = app.engine.evolution
        val same = sameCharacter ?: !evolution.importAsksAboutLink(card)
        val sameName = app.engine.character().name.trim() == card.name.trim()
        val mode = if (same && sameName) com.companionapp.core.Evolution.ImportMode.UPDATE
        else com.companionapp.core.Evolution.ImportMode.FRESH_START
        return applyImportedCard(app, card, mode)
    }

    /** Reads a character card (this app's own, or a chara_card_v2 from another app) into the studio. */
    suspend fun importCard(app: CompanionApp, uri: Uri): String {
        val preview = readCard(app, uri)
        require(preview.usable) { preview.error ?: "That file isn't a character card." }
        return applyImportedCard(app, checkNotNull(preview.card))
    }

    suspend fun exportChat(app: CompanionApp, uri: Uri): String = withContext(Dispatchers.IO) {
        val text = ChatExport.text(app.store, app.clock, app.engine.character())
        app.contentResolver.openOutputStream(uri)?.use { it.write(text.toByteArray()) } ?: error("Couldn't open the file to write")
        "Saved the chat as text."
    }

    /** Deletes everything this app keeps: the database, photos, keys and the settings, then restarts it. */
    fun deleteEverything(app: CompanionApp) {
        com.companionapp.share.LinkProviderStreams.closeAll()
        runCatching { app.linkStaging.clear() }
        app.store.close()
        val live = app.getDatabasePath(DB_ENTRY)
        listOf("", "-wal", "-shm", "-journal").forEach { File(live.path + it).delete() }
        Images.dir(app).deleteRecursively()
        app.cacheDir.deleteRecursively()
        Notifier.clear(app)
        app.roles.forgetAll(); app.githubVault.set(null)
        androidx.work.WorkManager.getInstance(app).cancelAllWork()
        OutreachAlarm.cancelAll(app)
        // A fresh install has a new generation: no saved route, old grant or restore stage survives.
        runCatching {
            val paths = app.recoveryPaths
            RestoreRecovery.cancelPreview(paths)
            RestoreRecovery.clearRestored(paths)
            ForgottenCarry.file(paths).delete()
            RestoreRecovery.cancelRecoveryPreview(paths)
            // Delete everything also removes preserved quarantine copies: they hold old chat and photos.
            paths.quarantineRoot.deleteRecursively()
            paths.dbOld.delete()
            paths.dbStageRoot.deleteRecursively()
            paths.photoStageRoot.deleteRecursively()
            RestoreRecovery.writeGeneration(paths.generationFile, RestoreRecovery.readGeneration(paths.generationFile) + 1)
        }
        restart(app)
    }

    private fun restart(context: Context) {
        val intent = context.packageManager.getLaunchIntentForPackage(context.packageName)
        if (intent != null) context.startActivity(Intent.makeRestartActivityTask(intent.component))
        exitProcess(0)
    }
}
