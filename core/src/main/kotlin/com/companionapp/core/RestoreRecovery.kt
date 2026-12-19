package com.companionapp.core

import kotlinx.serialization.Serializable
import java.io.File

/**
 * One restore across two destinations: the live database and the photo folder (Round 4, A1.3).
 *
 * A small installation-local record, kept outside the archive and outside the database, records the
 * transaction id, the prior and staged generations and the phase before any live file changes. Every
 * location is derived from the app-owned [Paths], never from archive metadata.
 *
 * Phases and restart decisions:
 *  - preview:      live data untouched; a cancelled or interrupted preview removes its stage only.
 *  - prepared:     install interrupted before commit; the previous database and photo set are restored
 *                  as a pair. A first install has an explicit empty prior generation.
 *  - committed:    both new destinations are live; finish the new generation, invalidate old grants
 *                  and saved routes (generation bump), then clean up. Never roll back on cleanup failure.
 *  - unverifiable: neither complete pair can be verified; stop writes, keep both generations, offer Retry
 *                  or another backup, and never create an empty database over either copy.
 */
object RestoreRecovery {
    const val DB_ENTRY = "companion.db"
    const val PHASE_PREVIEW = "preview"
    const val PHASE_PREPARED = "prepared"
    const val PHASE_ROLLING_BACK = "rolling_back"
    const val PHASE_COMMITTED = "committed"

    /** All locations are derived from these app-owned paths. */
    class Paths(
        val dbLive: File,
        val photosLive: File,
        val recordFile: File,
        val generationFile: File,
    ) {
        val dbDir: File get() = checkNotNull(dbLive.parentFile) { "The live database has no folder." }
        val dbStageRoot: File get() = File(dbDir, "restore-stage-db")
        val dbStageFile: File get() = File(dbStageRoot, DB_ENTRY)
        val dbOld: File get() = File(dbDir, "$DB_ENTRY.restore-old")
        val photosParent: File get() = checkNotNull(photosLive.parentFile) { "The photo folder has no parent." }
        val photoStageRoot: File get() = File(photosParent, "restore-stage-photos")
        val photosNew: File get() = File(photoStageRoot, "new")
        val photosOld: File get() = File(photoStageRoot, "old")
    }

    @Serializable
    data class Record(
        val txId: String,
        val phase: String,
        val priorDb: Boolean,
        val priorPhotos: Boolean,
        val generationBefore: Long,
        val generationAfter: Long,
    )

    sealed interface Outcome {
        /** No restore record: normal startup. */
        data object Clean : Outcome
        /** A preview was cancelled or interrupted: live data untouched, its stage removed. */
        data class PreviewCancelled(val txId: String) : Outcome
        /** Prepared but uncommitted: the prior database and photo set are restored as a pair. */
        data class RolledBack(val generation: Long) : Outcome
        /** Both new destinations were committed: the new generation is live and old grants are invalidated. */
        data class Committed(val generation: Long) : Outcome
        /** Neither complete pair can be verified: writes stopped, both generations preserved. */
        data class Unverifiable(val reason: String) : Outcome
    }

    /** What the scheduler may do after [outcome]. */
    enum class SchedulerPolicy { ORIGINAL_SCHEDULES, SUPPRESS_OLD_JOBS, STOPPED }

    fun schedulerPolicy(outcome: Outcome): SchedulerPolicy = when (outcome) {
        is Outcome.Clean, is Outcome.PreviewCancelled, is Outcome.RolledBack -> SchedulerPolicy.ORIGINAL_SCHEDULES
        is Outcome.Committed -> SchedulerPolicy.SUPPRESS_OLD_JOBS
        is Outcome.Unverifiable -> SchedulerPolicy.STOPPED
    }

    /** Test and crash-injection point: called immediately before and after each irreversible step. */
    fun interface StepHook { fun checkpoint(name: String) }

    val NoHook = StepHook { }

    /** Thrown by tests at a checkpoint to simulate process death after an irreversible step. */
    class ProcessDeath(val checkpoint: String) : RuntimeException("process died at $checkpoint")

    fun hasPendingRecord(paths: Paths): Boolean = paths.recordFile.exists()

    fun readRecord(paths: Paths): Record? =
        runCatching { lenientJson.decodeFromString(Record.serializer(), paths.recordFile.readText()) }.getOrNull()

    /** The installation generation, kept outside the backup so a restored database never carries the old one. */
    fun readGeneration(file: File): Long = file.takeIf { it.isFile }?.readText()?.trim()?.toLongOrNull() ?: 1L

    fun ensureGeneration(file: File): Long {
        val existing = readGeneration(file)
        if (!file.isFile) writeGeneration(file, existing)
        return existing
    }

    fun writeGeneration(file: File, generation: Long) {
        file.parentFile?.mkdirs()
        val tmp = File(file.parentFile, file.name + ".tmp")
        tmp.writeText(generation.toString())
        if (!tmp.renameTo(file)) {
            if (file.exists()) check(file.delete())
            check(tmp.renameTo(file)) { "Couldn't save the installation generation." }
        }
    }

    /**
     * Starts a preview: creates the deterministic stage folders and writes the preview record first, so an
     * interrupted unpack is cleaned on restart without touching live data.
     */
    fun beginPreview(paths: Paths, txId: String, hook: StepHook = NoHook) {
        paths.recordFile.parentFile?.mkdirs()
        paths.dbStageRoot.deleteRecursively()
        paths.photoStageRoot.deleteRecursively()
        check(paths.dbStageRoot.mkdirs()) { "Couldn't stage the database." }
        check(paths.photoStageRoot.mkdirs() && paths.photosNew.mkdirs()) { "Couldn't stage the photos." }
        val generation = readGeneration(paths.generationFile)
        hook.checkpoint("before:preview.record")
        writeRecord(paths, Record(txId, PHASE_PREVIEW, priorDb = false, priorPhotos = false,
            generationBefore = generation, generationAfter = generation))
        hook.checkpoint("after:preview.record")
    }

    /** A cancelled or failed preview removes its stage only; live data stays exactly as it was. */
    fun cancelPreview(paths: Paths) {
        paths.dbStageRoot.deleteRecursively()
        paths.photoStageRoot.deleteRecursively()
        if (paths.recordFile.exists()) check(paths.recordFile.delete()) { "Couldn't clear the restore record." }
    }

    /** True when the live photo folder is empty or absent: an explicit empty prior generation. */
    fun hasPriorPhotos(paths: Paths): Boolean = paths.photosLive.listFiles()?.isNotEmpty() == true

    fun hasPriorDb(paths: Paths): Boolean = paths.dbLive.isFile && paths.dbLive.length() > 0

    /**
     * Records the prepared phase before any live file changes. The staged bytes are validated once by the
     * caller; this verifies that both staged destinations exist and that the live state matches the flags.
     */
    fun prepare(paths: Paths, txId: String, priorDb: Boolean, priorPhotos: Boolean, hook: StepHook = NoHook) {
        check(paths.dbStageFile.isFile) { "The staged database is missing." }
        check(paths.photosNew.isDirectory) { "The staged photos are missing." }
        check(priorDb == hasPriorDb(paths)) { "The live database changed during the preview." }
        check(priorPhotos == hasPriorPhotos(paths)) { "The photo folder changed during the preview." }
        val before = readGeneration(paths.generationFile)
        hook.checkpoint("before:prepare.record")
        writeRecord(paths, Record(txId, PHASE_PREPARED, priorDb, priorPhotos, before, before + 1))
        hook.checkpoint("after:prepare.record")
    }

    /**
     * Installs the staged pair. A [ProcessDeath] or failure at any checkpoint leaves the record in place
     * for [recover] to roll back or finish. Returns the new installation generation.
     */
    fun commit(paths: Paths, hook: StepHook = NoHook): Long {
        val record = readRecord(paths) ?: error("No prepared restore to commit.")
        check(record.phase == PHASE_PREPARED) { "The restore is not prepared." }
        check(paths.dbStageFile.isFile) { "The staged database is missing." }

        hook.checkpoint("before:photos.old")
        if (record.priorPhotos) {
            check(!paths.photosOld.exists()) { "An old photo copy is already present." }
            check(rename(paths.photosLive, paths.photosOld)) { "Couldn't move the old photos." }
        } else if (paths.photosLive.exists()) {
            val children = paths.photosLive.listFiles()
            check(children != null && children.isEmpty()) { "The photo folder changed during the restore." }
            check(paths.photosLive.delete()) { "Couldn't prepare the photo folder." }
        }
        hook.checkpoint("after:photos.old")

        hook.checkpoint("before:photos.new")
        check(rename(paths.photosNew, paths.photosLive)) { "Couldn't install the new photos." }
        hook.checkpoint("after:photos.new")

        hook.checkpoint("before:db.old")
        if (record.priorDb) {
            check(!paths.dbOld.exists()) { "An old database copy is already present." }
            check(rename(paths.dbLive, paths.dbOld)) { "Couldn't keep the old database." }
        } else if (paths.dbLive.exists()) {
            check(paths.dbLive.length() == 0L) { "The live database changed during the restore." }
            check(paths.dbLive.delete()) { "Couldn't prepare the database." }
        }
        hook.checkpoint("after:db.old")

        hook.checkpoint("before:db.new")
        check(rename(paths.dbStageFile, paths.dbLive)) { "Couldn't install the new database." }
        hook.checkpoint("after:db.new")

        hook.checkpoint("before:commit.record")
        writeRecord(paths, record.copy(phase = PHASE_COMMITTED))
        hook.checkpoint("after:commit.record")

        finishCommit(paths, record, hook)
        return record.generationAfter
    }

    /**
     * Runs at startup before the store, engine or any worker is created. Idempotent: a crash during
     * recovery re-enters the same decision from the files left on disk.
     */
    fun recover(paths: Paths, hook: StepHook = NoHook): Outcome {
        if (!paths.recordFile.exists()) return Outcome.Clean
        val record = readRecord(paths)
            ?: return Outcome.Unverifiable("The restore record couldn't be read. Both copies are kept.")
        return when (record.phase) {
            PHASE_PREVIEW -> recoverPreview(paths, record)
            PHASE_PREPARED, PHASE_ROLLING_BACK -> recoverPrepared(paths, record, hook)
            PHASE_COMMITTED -> recoverCommitted(paths, record, hook)
            else -> Outcome.Unverifiable("The restore record has an unknown phase. Both copies are kept.")
        }
    }

    private fun recoverPreview(paths: Paths, record: Record): Outcome {
        val cleared = runCatching {
            paths.dbStageRoot.deleteRecursively() && !paths.dbStageRoot.exists() &&
                paths.photoStageRoot.deleteRecursively() && !paths.photoStageRoot.exists()
        }.getOrDefault(false)
        if (!cleared) return Outcome.Unverifiable("The staged restore couldn't be cleared. Live data is untouched.")
        runCatching { paths.recordFile.delete() }
        return Outcome.PreviewCancelled(record.txId)
    }

    private enum class DbRollback { RESTORE_OLD, LEAVE_LIVE, RESTORE_EMPTY, UNVERIFIABLE }
    private enum class PhotoRollback { RESTORE_OLD, LEAVE_LIVE, RESTORE_EMPTY, UNVERIFIABLE }

    private fun recoverPrepared(paths: Paths, record: Record, hook: StepHook): Outcome {
        val rollingBack = record.phase == PHASE_ROLLING_BACK
        val db = dbRollback(paths, record, rollingBack)
        val photos = photoRollback(paths, record, rollingBack)
        if (db == DbRollback.UNVERIFIABLE || photos == PhotoRollback.UNVERIFIABLE) {
            return Outcome.Unverifiable("The previous database or photos couldn't be verified. Both copies are kept.")
        }
        // Both destinations are verified before either changes, so a failed rollback never mixes pairs.
        // The rolling_back phase makes a crash during rollback idempotent on the next start.
        if (!rollingBack) {
            hook.checkpoint("before:rollback")
            writeRecord(paths, record.copy(phase = PHASE_ROLLING_BACK))
        }
        hook.checkpoint("before:rollback.db")
        when (db) {
            DbRollback.RESTORE_OLD -> {
                if (paths.dbLive.exists()) check(paths.dbLive.delete()) { "Couldn't remove the uncommitted database." }
                check(rename(paths.dbOld, paths.dbLive)) { "Couldn't restore the previous database." }
            }
            DbRollback.RESTORE_EMPTY -> {
                if (paths.dbLive.exists()) check(paths.dbLive.delete()) { "Couldn't clear the uncommitted database." }
            }
            DbRollback.LEAVE_LIVE, DbRollback.UNVERIFIABLE -> Unit
        }
        hook.checkpoint("after:rollback.db")
        hook.checkpoint("before:rollback.photos")
        when (photos) {
            PhotoRollback.RESTORE_OLD -> {
                if (paths.photosLive.exists()) check(paths.photosLive.deleteRecursively()) { "Couldn't remove the uncommitted photos." }
                check(rename(paths.photosOld, paths.photosLive)) { "Couldn't restore the previous photos." }
            }
            PhotoRollback.RESTORE_EMPTY -> {
                if (paths.photosLive.exists()) check(paths.photosLive.deleteRecursively()) { "Couldn't clear the uncommitted photos." }
            }
            PhotoRollback.LEAVE_LIVE, PhotoRollback.UNVERIFIABLE -> Unit
        }
        hook.checkpoint("after:rollback.photos")
        hook.checkpoint("after:rollback")
        paths.dbStageRoot.deleteRecursively()
        paths.photoStageRoot.deleteRecursively()
        runCatching { paths.recordFile.delete() }
        return Outcome.RolledBack(record.generationBefore)
    }

    private fun dbRollback(paths: Paths, record: Record, rollingBack: Boolean): DbRollback = when {
        rollingBack && record.priorDb -> when {
            paths.dbOld.isFile -> DbRollback.RESTORE_OLD
            paths.dbLive.isFile -> DbRollback.LEAVE_LIVE
            else -> DbRollback.UNVERIFIABLE
        }
        rollingBack -> DbRollback.RESTORE_EMPTY
        record.priorDb && paths.dbOld.isFile -> DbRollback.RESTORE_OLD
        record.priorDb && paths.dbLive.isFile && paths.dbStageFile.isFile -> DbRollback.LEAVE_LIVE
        record.priorDb -> DbRollback.UNVERIFIABLE
        // The prior generation is explicitly empty.
        paths.dbStageFile.isFile ->
            if (paths.dbLive.exists() && paths.dbLive.length() > 0) DbRollback.UNVERIFIABLE else DbRollback.LEAVE_LIVE
        else -> DbRollback.RESTORE_EMPTY
    }

    private fun photoRollback(paths: Paths, record: Record, rollingBack: Boolean): PhotoRollback = when {
        rollingBack && record.priorPhotos -> when {
            paths.photosOld.isDirectory -> PhotoRollback.RESTORE_OLD
            paths.photosLive.isDirectory -> PhotoRollback.LEAVE_LIVE
            else -> PhotoRollback.UNVERIFIABLE
        }
        rollingBack -> PhotoRollback.RESTORE_EMPTY
        record.priorPhotos && paths.photosOld.isDirectory -> PhotoRollback.RESTORE_OLD
        record.priorPhotos && paths.photosLive.isDirectory && paths.photosNew.isDirectory -> PhotoRollback.LEAVE_LIVE
        record.priorPhotos -> PhotoRollback.UNVERIFIABLE
        paths.photosNew.isDirectory ->
            if (paths.photosLive.exists() && paths.photosLive.listFiles()?.isNotEmpty() == true) PhotoRollback.UNVERIFIABLE
            else PhotoRollback.LEAVE_LIVE
        else -> PhotoRollback.RESTORE_EMPTY
    }

    private fun recoverCommitted(paths: Paths, record: Record, hook: StepHook): Outcome {
        val dbInstalled = paths.dbLive.isFile && !paths.dbStageFile.exists()
        val photosInstalled = paths.photosLive.isDirectory && !paths.photosNew.exists()
        if (!dbInstalled || !photosInstalled) {
            return Outcome.Unverifiable("The committed restore couldn't be verified. Both copies are kept.")
        }
        return finishCommit(paths, record, hook)
    }

    /**
     * Writes the new generation, then cleans up. Cleanup failure never rolls a committed restore back;
     * the new pair is already live and the record is only needed to finish again.
     */
    private fun finishCommit(paths: Paths, record: Record, hook: StepHook): Outcome {
        writeGeneration(paths.generationFile, record.generationAfter)
        hook.checkpoint("before:cleanup")
        runCatching {
            paths.dbStageRoot.deleteRecursively()
            paths.photoStageRoot.deleteRecursively()
            paths.dbOld.delete()
        }
        runCatching { paths.recordFile.delete() }
        hook.checkpoint("after:cleanup")
        return Outcome.Committed(record.generationAfter)
    }

    private fun writeRecord(paths: Paths, record: Record) {
        paths.recordFile.parentFile?.mkdirs()
        val tmp = File(paths.recordFile.parentFile, paths.recordFile.name + ".tmp")
        tmp.writeText(lenientJson.encodeToString(Record.serializer(), record))
        if (!tmp.renameTo(paths.recordFile)) {
            if (paths.recordFile.exists()) check(paths.recordFile.delete())
            check(tmp.renameTo(paths.recordFile)) { "Couldn't write the restore record." }
        }
    }

    private fun rename(from: File, to: File): Boolean {
        to.parentFile?.mkdirs()
        return from.renameTo(to)
    }
}
