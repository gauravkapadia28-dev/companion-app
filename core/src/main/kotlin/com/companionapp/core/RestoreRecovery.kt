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
    /** Round 4, A-D3: originals could not be put back after a failed recovery restore; they stay quarantined. */
    const val PHASE_QUARANTINED = "quarantined"

    /** Round 4, A-D3 (D16): room kept free for temporary copies, the durable record and filesystem overhead. */
    const val RESTORE_OVERHEAD_BYTES = 16L * 1024 * 1024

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
        /** Round 4, A-D3: a separate stage for restoring another backup from the unverifiable state. */
        val recoveryStageRoot: File get() = File(dbDir, "restore-recovery-stage")
        val recoveryStageDb: File get() = File(recoveryStageRoot, DB_ENTRY)
        val recoveryStagePhotos: File get() = File(recoveryStageRoot, "photos")
        /** Quarantined copies of an unverifiable recovery are preserved here, never deleted by a new restore. */
        val quarantineRoot: File get() = File(recordFile.parentFile ?: dbDir, "quarantine")
        /**
         * Round 4, A-D3: written when a swap commits and consumed once on the next start, so the restored
         * boundary (grant invalidation, store generation, pending review) runs on the freshly reopened store.
         */
        val restoredFile: File get() = File(recordFile.parentFile ?: dbDir, "restored")
    }

    /**
     * Round 4, A-D3: file operations the recovery transaction performs. Tests replace this to fail a
     * rename or report a full volume; the production default is plain java.io.File behaviour.
     */
    interface FileOps {
        fun rename(from: File, to: File): Boolean
        fun delete(file: File): Boolean
        fun deleteRecursively(dir: File): Boolean
        fun mkdirs(dir: File): Boolean
        fun writeText(file: File, text: String)
        fun usableSpace(dir: File): Long

        companion object {
            val Default: FileOps = object : FileOps {
                override fun rename(from: File, to: File): Boolean {
                    to.parentFile?.mkdirs()
                    return from.renameTo(to)
                }

                override fun delete(file: File): Boolean = file.delete()

                override fun deleteRecursively(dir: File): Boolean = dir.deleteRecursively()

                override fun mkdirs(dir: File): Boolean = dir.mkdirs() || dir.isDirectory

                override fun writeText(file: File, text: String) {
                    file.parentFile?.mkdirs()
                    file.writeText(text)
                }

                override fun usableSpace(dir: File): Long {
                    var target = dir
                    while (!target.exists() && target.parentFile != null) target = target.parentFile!!
                    return runCatching { target.getUsableSpace() }.getOrDefault(0L)
                }
            }
        }
    }

    /** Round 4, A-D3 (D16): the result of the free-space preflight before quiescing or unpacking. */
    data class SpaceCheck(val ok: Boolean, val neededBytes: Long, val availableBytes: Long, val message: String?)

    /** Round 4, A-D3: outcome of restoring another backup from the unverifiable state. */
    sealed interface RecoveryOutcome {
        /** The validated backup is live and its generation is written; the app restarts and reopens it. */
        data class Committed(val generation: Long) : RecoveryOutcome
        /** Free space on the target volume is below what the swap needs; nothing was changed. */
        data class NotEnoughSpace(val check: SpaceCheck) : RecoveryOutcome
        /**
         * The swap failed before commit. [originalsRestored] is true when the quarantined originals are
         * back in their original places (so Retry repeats the original recovery); false means they are
         * preserved in quarantine and the app still opens on recovery with both actions.
         */
        data class Failed(val reason: String, val originalsRestored: Boolean) : RecoveryOutcome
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

    fun ensureGeneration(file: File, ops: FileOps = FileOps.Default): Long {
        val existing = readGeneration(file)
        if (!file.isFile) writeGeneration(file, existing, ops)
        return existing
    }

    fun writeGeneration(file: File, generation: Long, ops: FileOps = FileOps.Default) {
        file.parentFile?.mkdirs()
        val tmp = File(file.parentFile, file.name + ".tmp")
        ops.writeText(tmp, generation.toString())
        if (!ops.rename(tmp, file)) {
            if (file.exists()) check(ops.delete(file))
            check(ops.rename(tmp, file)) { "Couldn't save the installation generation." }
        }
    }

    /**
     * Starts a preview: creates the deterministic stage folders and writes the preview record first, so an
     * interrupted unpack is cleaned on restart without touching live data.
     */
    fun beginPreview(paths: Paths, txId: String, hook: StepHook = NoHook, ops: FileOps = FileOps.Default) {
        paths.recordFile.parentFile?.mkdirs()
        ops.deleteRecursively(paths.dbStageRoot)
        ops.deleteRecursively(paths.photoStageRoot)
        check(ops.mkdirs(paths.dbStageRoot)) { "Couldn't stage the database." }
        check(ops.mkdirs(paths.photoStageRoot) && ops.mkdirs(paths.photosNew)) { "Couldn't stage the photos." }
        val generation = readGeneration(paths.generationFile)
        hook.checkpoint("before:preview.record")
        writeRecord(paths, Record(txId, PHASE_PREVIEW, priorDb = false, priorPhotos = false,
            generationBefore = generation, generationAfter = generation), ops)
        hook.checkpoint("after:preview.record")
    }

    /** A cancelled or failed preview removes its stage only; live data stays exactly as it was. */
    fun cancelPreview(paths: Paths, ops: FileOps = FileOps.Default) {
        ops.deleteRecursively(paths.dbStageRoot)
        ops.deleteRecursively(paths.photoStageRoot)
        if (paths.recordFile.exists()) check(ops.delete(paths.recordFile)) { "Couldn't clear the restore record." }
    }

    /** True when the live photo folder is empty or absent: an explicit empty prior generation. */
    fun hasPriorPhotos(paths: Paths): Boolean = paths.photosLive.listFiles()?.isNotEmpty() == true

    fun hasPriorDb(paths: Paths): Boolean = paths.dbLive.isFile && paths.dbLive.length() > 0

    /**
     * Records the prepared phase before any live file changes. The staged bytes are validated once by the
     * caller; this verifies that both staged destinations exist and that the live state matches the flags.
     */
    fun prepare(paths: Paths, txId: String, priorDb: Boolean, priorPhotos: Boolean, hook: StepHook = NoHook,
                ops: FileOps = FileOps.Default) {
        check(paths.dbStageFile.isFile) { "The staged database is missing." }
        check(paths.photosNew.isDirectory) { "The staged photos are missing." }
        check(priorDb == hasPriorDb(paths)) { "The live database changed during the preview." }
        check(priorPhotos == hasPriorPhotos(paths)) { "The photo folder changed during the preview." }
        val before = readGeneration(paths.generationFile)
        hook.checkpoint("before:prepare.record")
        writeRecord(paths, Record(txId, PHASE_PREPARED, priorDb, priorPhotos, before, before + 1), ops)
        hook.checkpoint("after:prepare.record")
    }

    /**
     * Installs the staged pair. A [ProcessDeath] or failure at any checkpoint leaves the record in place
     * for [recover] to roll back or finish. Returns the new installation generation.
     */
    fun commit(paths: Paths, hook: StepHook = NoHook, ops: FileOps = FileOps.Default): Long {
        val record = readRecord(paths) ?: error("No prepared restore to commit.")
        check(record.phase == PHASE_PREPARED) { "The restore is not prepared." }
        check(paths.dbStageFile.isFile) { "The staged database is missing." }

        hook.checkpoint("before:photos.old")
        if (record.priorPhotos) {
            check(!paths.photosOld.exists()) { "An old photo copy is already present." }
            check(rename(paths.photosLive, paths.photosOld, ops)) { "Couldn't move the old photos." }
        } else if (paths.photosLive.exists()) {
            val children = paths.photosLive.listFiles()
            check(children != null && children.isEmpty()) { "The photo folder changed during the restore." }
            check(ops.delete(paths.photosLive)) { "Couldn't prepare the photo folder." }
        }
        hook.checkpoint("after:photos.old")

        hook.checkpoint("before:photos.new")
        check(rename(paths.photosNew, paths.photosLive, ops)) { "Couldn't install the new photos." }
        hook.checkpoint("after:photos.new")

        hook.checkpoint("before:db.old")
        if (record.priorDb) {
            check(!paths.dbOld.exists()) { "An old database copy is already present." }
            check(rename(paths.dbLive, paths.dbOld, ops)) { "Couldn't keep the old database." }
        } else if (paths.dbLive.exists()) {
            check(paths.dbLive.length() == 0L) { "The live database changed during the restore." }
            check(ops.delete(paths.dbLive)) { "Couldn't prepare the database." }
        }
        hook.checkpoint("after:db.old")

        hook.checkpoint("before:db.new")
        check(rename(paths.dbStageFile, paths.dbLive, ops)) { "Couldn't install the new database." }
        hook.checkpoint("after:db.new")

        hook.checkpoint("before:commit.record")
        writeRecord(paths, record.copy(phase = PHASE_COMMITTED), ops)
        hook.checkpoint("after:commit.record")

        finishCommit(paths, record, hook, ops)
        return record.generationAfter
    }

    /**
     * Runs at startup before the store, engine or any worker is created. Idempotent: a crash during
     * recovery re-enters the same decision from the files left on disk.
     */
    fun recover(paths: Paths, hook: StepHook = NoHook, ops: FileOps = FileOps.Default): Outcome {
        if (!paths.recordFile.exists()) {
            // Nothing is quarantined: any leftover isolated recovery stage is disposable.
            runCatching { ops.deleteRecursively(paths.recoveryStageRoot) }
            return Outcome.Clean
        }
        val record = readRecord(paths)
            ?: return Outcome.Unverifiable("The restore record couldn't be read. Both copies are kept.")
        val result = when (record.phase) {
            PHASE_PREVIEW -> recoverPreview(paths, record, ops)
            PHASE_PREPARED, PHASE_ROLLING_BACK -> recoverPrepared(paths, record, hook, ops)
            PHASE_COMMITTED -> recoverCommitted(paths, record, hook, ops)
            PHASE_QUARANTINED -> Outcome.Unverifiable(
                "An earlier restore kept its original copies safely in quarantine. Retry or restore another backup.")
            else -> Outcome.Unverifiable("The restore record has an unknown phase. Both copies are kept.")
        }
        // Only a state that stays in recovery keeps the isolated stage; once resolved, it is disposable.
        if (result !is Outcome.Unverifiable) runCatching { ops.deleteRecursively(paths.recoveryStageRoot) }
        return result
    }

    private fun recoverPreview(paths: Paths, record: Record, ops: FileOps): Outcome {
        val cleared = runCatching {
            ops.deleteRecursively(paths.dbStageRoot) && !paths.dbStageRoot.exists() &&
                ops.deleteRecursively(paths.photoStageRoot) && !paths.photoStageRoot.exists()
        }.getOrDefault(false)
        if (!cleared) return Outcome.Unverifiable("The staged restore couldn't be cleared. Live data is untouched.")
        runCatching { ops.delete(paths.recordFile) }
        return Outcome.PreviewCancelled(record.txId)
    }

    private enum class DbRollback { RESTORE_OLD, LEAVE_LIVE, RESTORE_EMPTY, UNVERIFIABLE }
    private enum class PhotoRollback { RESTORE_OLD, LEAVE_LIVE, RESTORE_EMPTY, UNVERIFIABLE }

    private fun recoverPrepared(paths: Paths, record: Record, hook: StepHook, ops: FileOps): Outcome {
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
            writeRecord(paths, record.copy(phase = PHASE_ROLLING_BACK), ops)
        }
        hook.checkpoint("before:rollback.db")
        when (db) {
            DbRollback.RESTORE_OLD -> {
                if (paths.dbLive.exists()) check(ops.delete(paths.dbLive)) { "Couldn't remove the uncommitted database." }
                check(rename(paths.dbOld, paths.dbLive, ops)) { "Couldn't restore the previous database." }
            }
            DbRollback.RESTORE_EMPTY -> {
                if (paths.dbLive.exists()) check(ops.delete(paths.dbLive)) { "Couldn't clear the uncommitted database." }
            }
            DbRollback.LEAVE_LIVE, DbRollback.UNVERIFIABLE -> Unit
        }
        hook.checkpoint("after:rollback.db")
        hook.checkpoint("before:rollback.photos")
        when (photos) {
            PhotoRollback.RESTORE_OLD -> {
                if (paths.photosLive.exists()) check(ops.deleteRecursively(paths.photosLive)) { "Couldn't remove the uncommitted photos." }
                check(rename(paths.photosOld, paths.photosLive, ops)) { "Couldn't restore the previous photos." }
            }
            PhotoRollback.RESTORE_EMPTY -> {
                if (paths.photosLive.exists()) check(ops.deleteRecursively(paths.photosLive)) { "Couldn't clear the uncommitted photos." }
            }
            PhotoRollback.LEAVE_LIVE, PhotoRollback.UNVERIFIABLE -> Unit
        }
        hook.checkpoint("after:rollback.photos")
        hook.checkpoint("after:rollback")
        ops.deleteRecursively(paths.dbStageRoot)
        ops.deleteRecursively(paths.photoStageRoot)
        runCatching { ops.delete(paths.recordFile) }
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

    private fun recoverCommitted(paths: Paths, record: Record, hook: StepHook, ops: FileOps): Outcome {
        val dbInstalled = paths.dbLive.isFile && !paths.dbStageFile.exists()
        val photosInstalled = paths.photosLive.isDirectory && !paths.photosNew.exists()
        if (!dbInstalled || !photosInstalled) {
            return Outcome.Unverifiable("The committed restore couldn't be verified. Both copies are kept.")
        }
        return finishCommit(paths, record, hook, ops)
    }

    /**
     * Writes the new generation, then cleans up. Cleanup failure never rolls a committed restore back;
     * the new pair is already live and the record is only needed to finish again.
     */
    private fun finishCommit(paths: Paths, record: Record, hook: StepHook, ops: FileOps): Outcome {
        writeGeneration(paths.generationFile, record.generationAfter, ops)
        // The swap committed: keep recordFile intact unless the durable restored marker writes cleanly.
        markRestored(paths, record.generationAfter, ops)
        hook.checkpoint("before:cleanup")
        runCatching {
            ops.deleteRecursively(paths.dbStageRoot)
            ops.deleteRecursively(paths.photoStageRoot)
            ops.delete(paths.dbOld)
        }
        runCatching { ops.delete(paths.recordFile) }
        hook.checkpoint("after:cleanup")
        return Outcome.Committed(record.generationAfter)
    }

    private fun writeRecord(paths: Paths, record: Record, ops: FileOps = FileOps.Default) {
        paths.recordFile.parentFile?.mkdirs()
        val tmp = File(paths.recordFile.parentFile, paths.recordFile.name + ".tmp")
        ops.writeText(tmp, lenientJson.encodeToString(Record.serializer(), record))
        if (!ops.rename(tmp, paths.recordFile)) {
            if (paths.recordFile.exists()) check(ops.delete(paths.recordFile))
            check(ops.rename(tmp, paths.recordFile)) { "Couldn't write the restore record." }
        }
    }

    private fun rename(from: File, to: File, ops: FileOps): Boolean = ops.rename(from, to)

    // ---- Round 4, A-D3: the unverifiable state can restore another backup --------------------------

    private data class Moved(val name: String, val from: File, val to: File)

    private fun quarantineSources(paths: Paths): List<Pair<String, File>> = buildList {
        add("record" to paths.recordFile)
        for ((suffix, name) in listOf("" to "db-live", "-wal" to "db-live-wal", "-shm" to "db-live-shm", "-journal" to "db-live-journal"))
            add(name to File(paths.dbLive.path + suffix))
        for ((suffix, name) in listOf("" to "db-old", "-wal" to "db-old-wal", "-shm" to "db-old-shm", "-journal" to "db-old-journal"))
            add(name to File(paths.dbOld.path + suffix))
        for ((suffix, name) in listOf("" to "db-stage", "-wal" to "db-stage-wal", "-shm" to "db-stage-shm", "-journal" to "db-stage-journal"))
            add(name to File(paths.dbStageFile.path + suffix))
        add("photos-live" to paths.photosLive)
        add("photos-new" to paths.photosNew)
        add("photos-old" to paths.photosOld)
    }

    /** Moves every quarantined-state file into the preserved quarantine folder; stops at the first failure. */
    private fun quarantine(paths: Paths, txId: String, moved: MutableList<Moved>, hook: StepHook, ops: FileOps) {
        val dir = File(paths.quarantineRoot, txId)
        hook.checkpoint("before:recovery.quarantine")
        for ((name, source) in quarantineSources(paths)) {
            if (!source.exists()) continue
            hook.checkpoint("before:recovery.quarantine.$name")
            val dest = File(dir, name)
            check(ops.rename(source, dest)) { "Couldn't preserve ${source.name} before restoring another backup." }
            moved += Moved(name, source, dest)
            hook.checkpoint("after:recovery.quarantine.$name")
        }
        hook.checkpoint("after:recovery.quarantine")
    }

    private fun removePath(file: File, ops: FileOps): Boolean =
        if (file.isDirectory) ops.deleteRecursively(file) else (!file.exists() || ops.delete(file))

    /** Puts the preserved originals back exactly where they were; true only when every move succeeded. */
    private fun restoreQuarantine(moved: List<Moved>, hook: StepHook, ops: FileOps): Boolean {
        hook.checkpoint("before:recovery.restore")
        var ok = true
        for (m in moved.asReversed()) {
            if (!m.to.exists()) { ok = false; continue }
            if (m.from.exists() && !removePath(m.from, ops)) { ok = false; continue }
            if (!ops.rename(m.to, m.from)) ok = false
        }
        hook.checkpoint("after:recovery.restore")
        return ok
    }


    private fun dirBytes(dir: File): Long =
        if (!dir.isDirectory) 0L else dir.walkTopDown().filter { it.isFile }.sumOf { it.length() }

    /**
     * Round 4, A-D3 (D16): bytes the next restore step needs on the target volume: the additional
     * staged files, copies of the live database and photos kept for rollback, and recovery overhead.
     * [archiveBytes] covers an archive that has not been unpacked yet.
     */
    fun spaceNeeded(paths: Paths, archiveBytes: Long, stagedDbBytes: Long, stagedPhotoBytes: Long): Long =
        archiveBytes.coerceAtLeast(0L) + stagedDbBytes.coerceAtLeast(0L) + stagedPhotoBytes.coerceAtLeast(0L) +
            (if (paths.dbLive.isFile) paths.dbLive.length() else 0L) + dirBytes(paths.photosLive) +
            RESTORE_OVERHEAD_BYTES

    /** Marks a committed restore so the next start runs the restored boundary on the reopened store. */
    fun markRestored(paths: Paths, generation: Long, ops: FileOps = FileOps.Default) {
        writeGeneration(paths.restoredFile, generation, ops)
    }

    /** Reads the completed-restore marker without removing it, so crashes before finalization still re-enter the boundary. */
    fun peekRestored(paths: Paths): Long? {
        if (!paths.restoredFile.isFile) return null
        return runCatching { paths.restoredFile.readText().trim().toLongOrNull() }.getOrNull()
    }

    /** Consumes the completed-restore marker once: the restored generation, or null when none. */
    fun consumeRestored(paths: Paths, ops: FileOps = FileOps.Default): Long? =
        peekRestored(paths).also { if (paths.restoredFile.isFile) clearRestored(paths, ops) }

    /** Clears a completed-restore marker (reset/delete-everything): a fresh install is not a restore. */
    fun clearRestored(paths: Paths, ops: FileOps = FileOps.Default) {
        runCatching { ops.delete(paths.restoredFile) }
    }

    /** Round 4, A-D3 (D16): the free-space preflight. Never touches any file or worker. */
    fun preflightSpace(
        paths: Paths, archiveBytes: Long, stagedDbBytes: Long, stagedPhotoBytes: Long,
        ops: FileOps = FileOps.Default,
    ): SpaceCheck {
        val needed = spaceNeeded(paths, archiveBytes, stagedDbBytes, stagedPhotoBytes)
        val available = minOf(ops.usableSpace(paths.dbDir), ops.usableSpace(paths.photosParent))
        val ok = available >= needed
        val missingMb = ((needed - available) + (1024L * 1024L) - 1) / (1024L * 1024L)
        return SpaceCheck(ok, needed, available,
            if (ok) null else "Not enough free space to restore this backup. Free up about $missingMb MB and try again.")
    }

    /** Round 4, A-D3 (D16): preflight immediately before quiescing for a normal staged restore. */
    fun preflightCommitSpace(paths: Paths, ops: FileOps = FileOps.Default): SpaceCheck =
        preflightSpace(paths, 0L,
            if (paths.dbStageFile.isFile) paths.dbStageFile.length() else 0L,
            dirBytes(paths.photosNew), ops)

    /** Round 4, A-D3 (D16): preflight for restoring another backup from the unverifiable state. */
    fun preflightRecoverySpace(paths: Paths, ops: FileOps = FileOps.Default): SpaceCheck =
        preflightSpace(paths, 0L,
            if (paths.recoveryStageDb.isFile) paths.recoveryStageDb.length() else 0L,
            dirBytes(paths.recoveryStagePhotos), ops)

    /**
     * Round 4, A-D3 (D6): starts a preview of another backup while the live store is quarantined.
     * Only the isolated recovery stage is cleared and recreated; the quarantined record, staged,
     * live, old files, sidecars and quarantine folder are never touched.
     */
    fun beginRecoveryPreview(paths: Paths, txId: String, hook: StepHook = NoHook, ops: FileOps = FileOps.Default) {
        ops.deleteRecursively(paths.recoveryStageRoot)
        check(ops.mkdirs(paths.recoveryStageRoot)) { "Couldn't stage the backup." }
        check(ops.mkdirs(paths.recoveryStagePhotos)) { "Couldn't stage the backup's photos." }
        hook.checkpoint("after:recovery.stage")
    }

    /** Cancels a recovery preview: only its isolated stage is removed; the original stays recoverable. */
    fun cancelRecoveryPreview(paths: Paths, ops: FileOps = FileOps.Default) {
        runCatching { ops.deleteRecursively(paths.recoveryStageRoot) }
    }


    /**
     * Round 4, A-D3 (D6/D16): replaces the unverifiable state with the validated backup staged in the
     * isolated recovery stage. The quarantined originals, sidecars and record are moved into the
     * quarantine folder first (never deleted), then the existing prepared/commit/rollback machinery
     * installs the new pair. A failure before the commit record puts the originals back exactly and
     * reports [RecoveryOutcome.Failed]; a failure after it finishes the new pair. Free space is checked
     * before anything changes.
     */
    fun commitRecovery(paths: Paths, txId: String, hook: StepHook = NoHook, ops: FileOps = FileOps.Default): RecoveryOutcome {
        if (!paths.recordFile.exists()) {
            return RecoveryOutcome.Failed("There is no interrupted restore to replace.", originalsRestored = true)
        }
        if (!paths.recoveryStageDb.isFile || paths.recoveryStageDb.length() == 0L || !paths.recoveryStagePhotos.isDirectory) {
            return RecoveryOutcome.Failed("The staged backup is missing.", originalsRestored = true)
        }
        val space = preflightRecoverySpace(paths, ops)
        if (!space.ok) return RecoveryOutcome.NotEnoughSpace(space)
        val moved = mutableListOf<Moved>()
        var quarantined = false
        try {
            quarantine(paths, txId, moved, hook, ops)
            quarantined = true
            hook.checkpoint("before:recovery.stage.move")
            check(ops.mkdirs(paths.dbStageRoot) && ops.mkdirs(paths.photoStageRoot)) { "Couldn't prepare the restore stage." }
            check(rename(paths.recoveryStageDb, paths.dbStageFile, ops)) { "Couldn't prepare the staged database." }
            check(rename(paths.recoveryStagePhotos, paths.photosNew, ops)) { "Couldn't prepare the staged photos." }
            hook.checkpoint("after:recovery.stage.move")
            // The quarantined state is out of the live locations: this is an explicit empty prior generation.
            val before = readGeneration(paths.generationFile)
            hook.checkpoint("before:recovery.prepared")
            writeRecord(paths, Record(txId, PHASE_PREPARED, priorDb = false, priorPhotos = false,
                generationBefore = before, generationAfter = before + 1), ops)
            hook.checkpoint("after:recovery.prepared")
            val generation = commit(paths, hook, ops)
            runCatching { ops.deleteRecursively(paths.recoveryStageRoot) }
            return RecoveryOutcome.Committed(generation)
        } catch (failure: Throwable) {
            // A committed record is durable: finish the new pair instead of rolling it back.
            if (readRecord(paths)?.phase == PHASE_COMMITTED) {
                val out = runCatching { recover(paths, hook, ops) }.getOrNull()
                if (out is Outcome.Committed) {
                    runCatching { ops.deleteRecursively(paths.recoveryStageRoot) }
                    return RecoveryOutcome.Committed(out.generation)
                }
                return RecoveryOutcome.Failed(failure.message ?: "The restore couldn't finish.", originalsRestored = false)
            }
            // Before the quarantine completed, the live destinations still hold the originals: only
            // the files moved so far are restored. Once quarantined, remove everything this attempt
            // placed at the live destinations, its record and its stage, then restore the originals.
            val cleaned = if (!quarantined) true else runCatching {
                removePath(paths.recordFile, ops)
                runCatching { ops.delete(File(paths.recordFile.parentFile, paths.recordFile.name + ".tmp")) }
                removePath(File(paths.dbLive.path + "-wal"), ops)
                removePath(File(paths.dbLive.path + "-shm"), ops)
                removePath(File(paths.dbLive.path + "-journal"), ops)
                removePath(paths.dbLive, ops)
                removePath(paths.photosLive, ops)
                removePath(paths.dbStageRoot, ops)
                removePath(paths.photoStageRoot, ops)
                true
            }.getOrDefault(false)
            val restored = cleaned && runCatching { restoreQuarantine(moved, hook, ops) }.getOrDefault(false)
            runCatching { ops.deleteRecursively(paths.recoveryStageRoot) }
            if (restored) {
                return RecoveryOutcome.Failed(failure.message ?: "The restore couldn't finish.", originalsRestored = true)
            }
            // Originals stay preserved in quarantine (and any record already put back stays byte-identical).
            // Leave a durable recovery marker so the app still opens on recovery with Retry and Restore
            // another backup, never an empty store.
            if (!paths.recordFile.exists()) {
                val generation = readGeneration(paths.generationFile)
                runCatching {
                    writeRecord(paths, Record(txId, PHASE_QUARANTINED, priorDb = false, priorPhotos = false,
                        generationBefore = generation, generationAfter = generation), ops)
                }
            }
            return RecoveryOutcome.Failed(failure.message ?: "The restore couldn't finish.", originalsRestored = false)
        }
    }

}
