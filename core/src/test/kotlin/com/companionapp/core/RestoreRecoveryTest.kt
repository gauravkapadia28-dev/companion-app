package com.companionapp.core

import java.io.File
import java.nio.file.Files
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Round 4, A1.3: one restore across the database and the photo folder, with a durable record outside
 * the archive. Every crash point is simulated by throwing at a hook and then recovering from disk.
 */
class RestoreRecoveryTest {
    private val roots = mutableListOf<File>()
    @AfterTest fun clean() { roots.forEach { it.deleteRecursively() } }

    private fun workspace(prior: Boolean = true): Pair<RestoreRecovery.Paths, File> {
        val root = Files.createTempDirectory("restore-a1").toFile().also { roots += it }
        val dbDir = File(root, "databases").apply { mkdirs() }
        val filesDir = File(root, "files").apply { mkdirs() }
        val db = File(dbDir, RestoreRecovery.DB_ENTRY)
        val images = File(filesDir, "images").apply { mkdirs() }
        if (prior) {
            db.writeText("OLD")
            File(images, "p.jpg").writeText("OLD")
        }
        val paths = RestoreRecovery.Paths(
            dbLive = db,
            photosLive = images,
            recordFile = File(root, "nobackup/restore/recovery.json"),
            generationFile = File(root, "nobackup/install-generation"),
        )
        RestoreRecovery.writeGeneration(paths.generationFile, 1)
        return paths to root
    }

    private fun stage(paths: RestoreRecovery.Paths, dbBody: String = "NEW") {
        RestoreRecovery.beginPreview(paths, "tx-1")
        paths.dbStageFile.writeText(dbBody)
        File(paths.photosNew, "p.jpg").writeText("NEW")
    }

    private fun dbMarker(paths: RestoreRecovery.Paths): String? =
        paths.dbLive.takeIf { it.isFile }?.readText()

    private fun photoMarker(paths: RestoreRecovery.Paths): String? =
        paths.photosLive.takeIf { it.isDirectory }?.listFiles()?.sortedBy { it.name }?.firstOrNull()?.readText()

    private fun crashAt(step: String) = RestoreRecovery.StepHook { name ->
        if (name == step) throw RestoreRecovery.ProcessDeath(name)
    }

    @Test fun previewOnlyNeverTouchesLiveDataAndIsCleanedOnRestart() {
        val (paths, _) = workspace()
        stage(paths)
        val out = RestoreRecovery.recover(paths)
        assertIs<RestoreRecovery.Outcome.PreviewCancelled>(out)
        assertEquals("OLD", dbMarker(paths))
        assertEquals("OLD", photoMarker(paths))
        assertEquals(1L, RestoreRecovery.readGeneration(paths.generationFile))
        assertFalse(paths.recordFile.exists())
        assertFalse(paths.dbStageRoot.exists())
        assertFalse(paths.photoStageRoot.exists())
        assertEquals(RestoreRecovery.SchedulerPolicy.ORIGINAL_SCHEDULES, RestoreRecovery.schedulerPolicy(out))
        // After a cancelled preview, normal startup sees a clean machine.
        assertEquals(RestoreRecovery.Outcome.Clean, RestoreRecovery.recover(paths))
    }

    @Test fun interruptedPreviewBeforeRecordOrDuringStagingLeavesLiveUntouched() {
        val (paths, _) = workspace()
        assertFailsWith<RestoreRecovery.ProcessDeath> {
            RestoreRecovery.beginPreview(paths, "tx-1", crashAt("before:preview.record"))
        }
        assertEquals(RestoreRecovery.Outcome.Clean, RestoreRecovery.recover(paths))
        assertEquals("OLD", dbMarker(paths)); assertEquals("OLD", photoMarker(paths))
        // Crash after the preview record but before the stage is complete: the stage is cleared.
        val (paths2, _) = workspace()
        assertFailsWith<RestoreRecovery.ProcessDeath> {
            RestoreRecovery.beginPreview(paths2, "tx-2", crashAt("after:preview.record"))
        }
        val out = RestoreRecovery.recover(paths2)
        assertIs<RestoreRecovery.Outcome.PreviewCancelled>(out)
        assertEquals("OLD", dbMarker(paths2)); assertEquals("OLD", photoMarker(paths2))
        assertFalse(paths2.recordFile.exists())
    }

    @Test fun cancelPreviewRemovesOnlyTheStage() {
        val (paths, _) = workspace()
        stage(paths)
        RestoreRecovery.cancelPreview(paths)
        assertEquals("OLD", dbMarker(paths)); assertEquals("OLD", photoMarker(paths))
        assertFalse(paths.dbStageRoot.exists()); assertFalse(paths.photoStageRoot.exists())
        assertFalse(paths.recordFile.exists())
        assertEquals(1L, RestoreRecovery.readGeneration(paths.generationFile))
    }

    @Test fun preparedBeforeAnySwapRollsBackToTheOldPairAndCleansUp() {
        val (paths, _) = workspace()
        stage(paths)
        RestoreRecovery.prepare(paths, "tx-1", priorDb = true, priorPhotos = true)
        val out = RestoreRecovery.recover(paths)
        assertEquals(RestoreRecovery.Outcome.RolledBack(1L), out)
        assertEquals("OLD", dbMarker(paths)); assertEquals("OLD", photoMarker(paths))
        assertFalse(paths.dbStageRoot.exists()); assertFalse(paths.photoStageRoot.exists())
        assertFalse(paths.recordFile.exists()); assertFalse(paths.dbOld.exists())
        assertEquals(1L, RestoreRecovery.readGeneration(paths.generationFile))
        assertEquals(RestoreRecovery.SchedulerPolicy.ORIGINAL_SCHEDULES, RestoreRecovery.schedulerPolicy(out))
        assertEquals(RestoreRecovery.Outcome.Clean, RestoreRecovery.recover(paths), "original schedules resume once")
    }

    @Test fun processDeathAtEveryPreCommitStepRestoresTheOldDatabaseAndPhotosAsAPair() {
        val steps = listOf(
            "before:photos.old", "after:photos.old", "before:photos.new", "after:photos.new",
            "before:db.old", "after:db.old", "before:db.new", "after:db.new", "before:commit.record",
        )
        for (step in steps) {
            val (paths, _) = workspace()
            stage(paths)
            RestoreRecovery.prepare(paths, "tx-1", priorDb = true, priorPhotos = true)
            assertFailsWith<RestoreRecovery.ProcessDeath>("crash at $step") {
                RestoreRecovery.commit(paths, crashAt(step))
            }
            val out = RestoreRecovery.recover(paths)
            assertEquals(RestoreRecovery.Outcome.RolledBack(1L), out, "recover after $step")
            assertEquals("OLD", dbMarker(paths), "chat marker after $step")
            assertEquals("OLD", photoMarker(paths), "photo marker after $step")
            assertFalse(paths.dbStageRoot.exists(), "database stage removed after $step")
            assertFalse(paths.photoStageRoot.exists(), "photo stage removed after $step")
            assertFalse(paths.recordFile.exists(), "record removed after $step")
            assertEquals(1L, RestoreRecovery.readGeneration(paths.generationFile), "generation kept after $step")
            assertEquals(RestoreRecovery.Outcome.Clean, RestoreRecovery.recover(paths), "idempotent after $step")
        }
    }

    @Test fun crashDuringRollbackIsIdempotentOnTheNextStart() {
        val (paths, _) = workspace()
        stage(paths)
        RestoreRecovery.prepare(paths, "tx-1", priorDb = true, priorPhotos = true)
        assertFailsWith<RestoreRecovery.ProcessDeath> {
            RestoreRecovery.commit(paths, crashAt("after:db.new"))
        }
        // The rollback dies right after the old database was put back, before the photos were.
        assertFailsWith<RestoreRecovery.ProcessDeath> {
            RestoreRecovery.recover(paths, crashAt("after:rollback.db"))
        }
        assertEquals("OLD", dbMarker(paths), "database already rolled back")
        assertEquals("NEW", photoMarker(paths), "photos still uncommitted at that point")
        val out = RestoreRecovery.recover(paths)
        assertEquals(RestoreRecovery.Outcome.RolledBack(1L), out)
        assertEquals("OLD", dbMarker(paths)); assertEquals("OLD", photoMarker(paths))
        assertFalse(paths.recordFile.exists())
    }

    @Test fun firstInstallHasAnExplicitEmptyPriorGenerationAndRollsBackToEmpty() {
        for (step in listOf("after:photos.new", "after:db.new")) {
            val (paths, _) = workspace(prior = false)
            assertFalse(RestoreRecovery.hasPriorDb(paths))
            assertFalse(RestoreRecovery.hasPriorPhotos(paths))
            stage(paths)
            RestoreRecovery.prepare(paths, "tx-1", priorDb = false, priorPhotos = false)
            assertFailsWith<RestoreRecovery.ProcessDeath> { RestoreRecovery.commit(paths, crashAt(step)) }
            val out = RestoreRecovery.recover(paths)
            assertEquals(RestoreRecovery.Outcome.RolledBack(1L), out, step)
            assertNull(dbMarker(paths), "no database after rolling an empty prior back at $step")
            assertNull(photoMarker(paths), "no photos after rolling an empty prior back at $step")
            assertFalse(paths.recordFile.exists())
        }
    }

    @Test fun preparedBeforeAnySwapWithEmptyPriorLeavesLiveEmpty() {
        val (paths, _) = workspace(prior = false)
        stage(paths)
        RestoreRecovery.prepare(paths, "tx-1", priorDb = false, priorPhotos = false)
        assertEquals(RestoreRecovery.Outcome.RolledBack(1L), RestoreRecovery.recover(paths))
        assertNull(dbMarker(paths))
        assertNull(photoMarker(paths))
        assertFalse(paths.dbStageRoot.exists()); assertFalse(paths.photoStageRoot.exists())
    }

    @Test fun committedRestoreFinishesTheNewGenerationAndInvalidatesOldPermission() {
        val (paths, _) = workspace()
        val store = InMemoryStore()
        Entry.enableBackground(store, 1)
        stage(paths)
        RestoreRecovery.prepare(paths, "tx-1", priorDb = true, priorPhotos = true)
        assertEquals(2L, RestoreRecovery.commit(paths))
        assertEquals("NEW", dbMarker(paths)); assertEquals("NEW", photoMarker(paths))
        assertEquals(2L, RestoreRecovery.readGeneration(paths.generationFile))
        assertFalse(paths.recordFile.exists()); assertFalse(paths.dbOld.exists())
        assertFalse(paths.dbStageRoot.exists()); assertFalse(paths.photoStageRoot.exists())
        // The app revokes the old installation's permission for the bumped generation.
        Entry.onRestoredInstallation(store)
        assertFalse(Entry.backgroundAllowed(store, 1))
        assertFalse(Entry.backgroundAllowed(store, 2))
        val out = RestoreRecovery.Outcome.Committed(2L)
        assertEquals(RestoreRecovery.SchedulerPolicy.SUPPRESS_OLD_JOBS, RestoreRecovery.schedulerPolicy(out))
        assertEquals(RestoreRecovery.Outcome.Clean, RestoreRecovery.recover(paths))
    }

    @Test fun processDeathAfterCommitRecordFinishesTheNewPairRatherThanRollingBack() {
        val (paths, _) = workspace()
        stage(paths)
        RestoreRecovery.prepare(paths, "tx-1", priorDb = true, priorPhotos = true)
        assertFailsWith<RestoreRecovery.ProcessDeath> {
            RestoreRecovery.commit(paths, crashAt("after:commit.record"))
        }
        // At this point the commit record is durable: the new pair is live and the old copies remain.
        assertTrue(paths.dbOld.exists()); assertTrue(paths.photosOld.exists())
        assertEquals("NEW", dbMarker(paths)); assertEquals("NEW", photoMarker(paths))
        val out = RestoreRecovery.recover(paths)
        assertEquals(RestoreRecovery.Outcome.Committed(2L), out)
        assertEquals("NEW", dbMarker(paths)); assertEquals("NEW", photoMarker(paths))
        assertEquals(2L, RestoreRecovery.readGeneration(paths.generationFile))
        assertFalse(paths.recordFile.exists()); assertFalse(paths.dbOld.exists())
        assertFalse(paths.photoStageRoot.exists())
    }

    @Test fun crashBeforeCleanupStillFinishesCommittedWithoutRollback() {
        val (paths, _) = workspace()
        stage(paths)
        RestoreRecovery.prepare(paths, "tx-1", priorDb = true, priorPhotos = true)
        assertFailsWith<RestoreRecovery.ProcessDeath> {
            RestoreRecovery.commit(paths, crashAt("before:cleanup"))
        }
        assertEquals("NEW", dbMarker(paths)); assertEquals("NEW", photoMarker(paths))
        assertEquals(RestoreRecovery.Outcome.Committed(2L), RestoreRecovery.recover(paths))
        assertEquals("NEW", dbMarker(paths), "cleanup never rolls a committed restore back")
        assertFalse(paths.recordFile.exists())
    }

    @Test fun unverifiablePreparedRestoreStopsWritesAndPreservesBothCopies() {
        val (paths, _) = workspace()
        stage(paths)
        RestoreRecovery.prepare(paths, "tx-1", priorDb = true, priorPhotos = true)
        // The prior database vanishes: neither a complete old pair nor a complete new pair can be verified.
        assertTrue(paths.dbLive.delete())
        val out = RestoreRecovery.recover(paths)
        assertIs<RestoreRecovery.Outcome.Unverifiable>(out)
        assertEquals(RestoreRecovery.SchedulerPolicy.STOPPED, RestoreRecovery.schedulerPolicy(out))
        assertFalse(paths.dbLive.exists(), "no empty database is created over a missing copy")
        assertTrue(paths.dbStageFile.exists(), "the new database is preserved")
        assertEquals("OLD", photoMarker(paths), "live photos are untouched")
        assertTrue(paths.photosNew.isDirectory, "the staged photos are preserved")
        assertTrue(paths.recordFile.exists(), "the record is kept for a retry")
        assertEquals(1L, RestoreRecovery.readGeneration(paths.generationFile))
    }

    @Test fun unverifiableCommittedRestoreStopsWithoutBumpingGeneration() {
        val (paths, _) = workspace()
        stage(paths)
        RestoreRecovery.prepare(paths, "tx-1", priorDb = true, priorPhotos = true)
        assertFailsWith<RestoreRecovery.ProcessDeath> { RestoreRecovery.commit(paths, crashAt("after:commit.record")) }
        assertTrue(paths.dbLive.delete(), "the committed database is unaccountably gone")
        val out = RestoreRecovery.recover(paths)
        assertIs<RestoreRecovery.Outcome.Unverifiable>(out)
        assertEquals(1L, RestoreRecovery.readGeneration(paths.generationFile))
        assertTrue(paths.recordFile.exists())
        assertEquals("NEW", photoMarker(paths), "new photos stay in place")
        assertTrue(paths.photosOld.isDirectory, "old photos stay preserved")
    }

    @Test fun corruptOrUnknownRecordIsUnverifiableAndPreservesEverything() {
        val bodies = listOf("{broken",
            "{\"txId\":\"x\",\"phase\":\"weird\",\"priorDb\":true,\"priorPhotos\":true,\"generationBefore\":1,\"generationAfter\":2}")
        for (body in bodies) {
            val (paths, _) = workspace()
            paths.recordFile.parentFile.mkdirs()
            paths.recordFile.writeText(body)
            assertIs<RestoreRecovery.Outcome.Unverifiable>(RestoreRecovery.recover(paths))
            assertEquals("OLD", dbMarker(paths)); assertEquals("OLD", photoMarker(paths))
            assertTrue(paths.recordFile.exists())
        }
    }

    @Test fun prepareRefusesALiveStateThatDoesNotMatchThePriorFlags() {
        val (paths, _) = workspace()
        stage(paths)
        // The caller believed the prior photo generation was empty; the live folder is not empty.
        assertFailsWith<IllegalStateException> {
            RestoreRecovery.prepare(paths, "tx-1", priorDb = true, priorPhotos = false)
        }
        assertEquals("OLD", dbMarker(paths))
        assertEquals(RestoreRecovery.PHASE_PREVIEW, RestoreRecovery.readRecord(paths)?.phase,
            "nothing is prepared from a changed live state; the preview record stays until a new preview")
        // A first install with a database that appeared between preview and prepare is refused too.
        val (empty, _) = workspace(prior = false)
        RestoreRecovery.beginPreview(empty, "tx-2")
        empty.dbStageFile.writeText("NEW")
        File(empty.photosNew, "p.jpg").writeText("NEW")
        empty.dbLive.writeText("APPEARED")
        assertFailsWith<IllegalStateException> {
            RestoreRecovery.prepare(empty, "tx-2", priorDb = false, priorPhotos = false)
        }
        assertEquals(RestoreRecovery.PHASE_PREVIEW, RestoreRecovery.readRecord(empty)?.phase)
    }

    @Test fun peekRestoredSurvivesCrashUntilClearRestoredRuns() {
        val (paths, _) = workspace()
        RestoreRecovery.markRestored(paths, 7L)
        assertEquals(7L, RestoreRecovery.peekRestored(paths))
        assertEquals(7L, RestoreRecovery.peekRestored(paths), "marker persists until startup finalization clears it")
        RestoreRecovery.clearRestored(paths)
        assertEquals(null, RestoreRecovery.peekRestored(paths))
    }

    @Test fun unresolvedWorkDetectsPendingOutreachReminderHoldAndUnsavedPicture() {
        val b = repoBehaviour()
        val settings = UserSettings(slipOneIn = 0.0, pacing = false)
        val clock = FixedClock(1_800_000_000_000L)
        fun engine(s: Store) = CompanionEngine(s, Router(FakeClient { _, _ -> "{}" }, s, { b }, { settings }, clock), { b }, { settings }, clock)

        val s1 = InMemoryStore()
        assertFalse(engine(s1).unresolvedWork())
        s1.put(SpendLedger.KEY_HELD + "1", "{}")
        assertTrue(engine(s1).unresolvedWork(), "held charge requires review")

        val s2 = InMemoryStore()
        s2.put(PictureMoments.KEY_UNSAVED + "chat_1", "{}")
        assertTrue(engine(s2).unresolvedWork(), "unsaved picture requires review")

        val s3 = InMemoryStore()
        val e3 = engine(s3)
        e3.outreach.saveOpening(Opening("o1", "2027-01-15", clock.now(), clock.now() + 60_000, "hi", "note", "why", listOf("hey"), 0.5, clock.now()))
        assertTrue(e3.unresolvedWork(), "pending outreach opening requires review")

        val s4 = InMemoryStore()
        s4.putRecord(Reminder.KIND, "r1", lenientJson.encodeToString(Reminder.serializer(),
            Reminder(id = "r1", planId = "p1", about = "check in", text = "check in", at = clock.now() + 60_000, usefulUntil = clock.now() + 120_000)))
        assertTrue(engine(s4).unresolvedWork(), "active reminder requires review")
    }

    @Test fun zipFileRejectsArchiveTruncatedAtEntryBoundary() {
        val dir = Files.createTempDirectory("zip-trunc-").toFile()
        val full = File(dir, "full.zip")
        var cutAfterDb = 0L
        java.io.FileOutputStream(full).use { raw ->
            java.util.zip.ZipOutputStream(raw).use { zip ->
                zip.putNextEntry(java.util.zip.ZipEntry("companion.db"))
                zip.write("DB-MARKER-B".toByteArray())
                zip.closeEntry()
                zip.flush()
                raw.flush()
                cutAfterDb = raw.channel.position()
                zip.putNextEntry(java.util.zip.ZipEntry("images/p1.jpg"))
                zip.write("PHOTO-MARKER-B".toByteArray())
                zip.closeEntry()
            }
        }
        val truncated = File(dir, "truncated.zip")
        truncated.writeBytes(full.readBytes().copyOf(cutAfterDb.toInt()))
        assertFailsWith<java.util.zip.ZipException> {
            java.util.zip.ZipFile(truncated).use { it.entries() }
        }
    }
}
