package com.companionapp.core

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import java.io.File
import java.nio.file.Files
import kotlin.random.Random
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Round 4, A-D3 (D6/D16): restoring another backup from the unverifiable state on a minimal host,
 * free-space preflight before quiescing, and failure boundaries (each rename, reopen, disk-full and
 * a late image callback across the restore boundary) with synthetic stores.
 */
class AD3RecoveryTest {
    private val roots = mutableListOf<File>()
    @AfterTest fun clean() { roots.forEach { it.deleteRecursively() } }

    private val baseNow = 1_800_000_000_000L

    private fun workspace(prior: Boolean = true): RestoreRecovery.Paths {
        val root = Files.createTempDirectory("ad3-restore").toFile().also { roots += it }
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
        return paths
    }

    private fun stage(paths: RestoreRecovery.Paths) {
        RestoreRecovery.beginPreview(paths, "tx-old")
        paths.dbStageFile.writeText("NEW")
        File(paths.photosNew, "p.jpg").writeText("NEW")
    }

    private fun recoveryStage(paths: RestoreRecovery.Paths, dbBody: String = "RECOVERED", photo: String = "RECOVERED-PHOTO") {
        RestoreRecovery.beginRecoveryPreview(paths, "tx-new")
        paths.recoveryStageDb.writeText(dbBody)
        File(paths.recoveryStagePhotos, "p.jpg").writeText(photo)
    }

    /** An unverifiable state with every original copy and sidecar present and the preview record kept. */
    private fun unverifiableWithAllCopies(): RestoreRecovery.Paths {
        val paths = workspace()
        stage(paths)
        paths.dbOld.writeText("OLD-DB-COPY")
        File(paths.dbOld.path + "-wal").writeText("OLD-WAL")
        File(paths.photosOld, "p.jpg").apply { parentFile.mkdirs(); writeText("OLD-PHOTO-COPY") }
        File(paths.dbLive.path + "-wal").writeText("LIVE-WAL")
        File(paths.dbLive.path + "-shm").writeText("LIVE-SHM")
        File(paths.dbLive.path + "-journal").writeText("LIVE-JOURNAL")
        paths.recordFile.parentFile.mkdirs()
        paths.recordFile.writeText(
            """{"txId":"tx-old","phase":"weird","priorDb":true,"priorPhotos":true,"generationBefore":1,"generationAfter":2}""",
        )
        assertIs<RestoreRecovery.Outcome.Unverifiable>(RestoreRecovery.recover(paths))
        return paths
    }

    private fun photoMarker(paths: RestoreRecovery.Paths): String? =
        paths.photosLive.takeIf { it.isDirectory }?.listFiles()?.sortedBy { it.name }?.firstOrNull()?.readText()

    private class FailingOps(private val fail: (from: File, to: File) -> Boolean) :
        RestoreRecovery.FileOps by RestoreRecovery.FileOps.Default {
        var failedRenames = 0
        override fun rename(from: File, to: File): Boolean {
            if (fail(from, to)) { failedRenames++; return false }
            return RestoreRecovery.FileOps.Default.rename(from, to)
        }
        override fun usableSpace(dir: File): Long = 1L shl 40
    }

    @Test fun d6RecoveryRestoreInstallsValidatedBackupAndPreservesQuarantine() {
        val paths = unverifiableWithAllCopies()
        val recordBefore = paths.recordFile.readText()
        recoveryStage(paths)
        val out = RestoreRecovery.commitRecovery(paths, "tx-new")
        val committed = assertIs<RestoreRecovery.RecoveryOutcome.Committed>(out)
        assertEquals(2L, committed.generation)
        assertEquals("RECOVERED", paths.dbLive.readText())
        assertEquals("RECOVERED-PHOTO", photoMarker(paths))
        assertEquals(2L, RestoreRecovery.readGeneration(paths.generationFile))
        assertFalse(paths.recordFile.exists())
        assertFalse(paths.recoveryStageRoot.exists())
        assertEquals(RestoreRecovery.Outcome.Clean, RestoreRecovery.recover(paths))

        // The quarantined originals, sidecars and old record are preserved, never deleted.
        val q = File(paths.quarantineRoot, "tx-new")
        assertEquals(recordBefore, File(q, "record").readText())
        assertEquals("OLD", File(q, "db-live").readText())
        assertEquals("LIVE-WAL", File(q, "db-live-wal").readText())
        assertEquals("LIVE-SHM", File(q, "db-live-shm").readText())
        assertEquals("LIVE-JOURNAL", File(q, "db-live-journal").readText())
        assertEquals("OLD-DB-COPY", File(q, "db-old").readText())
        assertEquals("OLD-WAL", File(q, "db-old-wal").readText())
        assertEquals("NEW", File(q, "db-stage").readText())
        assertEquals("OLD", File(File(q, "photos-live"), "p.jpg").readText())
        assertEquals("NEW", File(File(q, "photos-new"), "p.jpg").readText())
        assertEquals("OLD-PHOTO-COPY", File(File(q, "photos-old"), "p.jpg").readText())
    }

    @Test fun d16LowFreeSpaceStopsRecoveryRestoreBeforeAnyChangeOrQuiesce() {
        val paths = unverifiableWithAllCopies()
        val recordBefore = paths.recordFile.readText()
        recoveryStage(paths)
        val low = object : RestoreRecovery.FileOps by RestoreRecovery.FileOps.Default {
            override fun usableSpace(dir: File): Long = 1_000L
        }
        val out = RestoreRecovery.commitRecovery(paths, "tx-new", ops = low)
        val noSpace = assertIs<RestoreRecovery.RecoveryOutcome.NotEnoughSpace>(out)
        assertFalse(noSpace.check.ok)
        assertTrue(noSpace.check.neededBytes >= RestoreRecovery.RESTORE_OVERHEAD_BYTES)
        assertNotNull(noSpace.check.message)
        // Nothing moved, nothing removed, no quarantine folder created, generation untouched.
        assertEquals(recordBefore, paths.recordFile.readText())
        assertEquals("OLD", paths.dbLive.readText())
        assertEquals("OLD", photoMarker(paths))
        assertEquals("RECOVERED", paths.recoveryStageDb.readText())
        assertFalse(File(paths.quarantineRoot, "tx-new").exists())
        assertEquals(1L, RestoreRecovery.readGeneration(paths.generationFile))
        assertIs<RestoreRecovery.Outcome.Unverifiable>(RestoreRecovery.recover(paths))

        // Healthy control: enough space passes both preflights.
        val fine = object : RestoreRecovery.FileOps by RestoreRecovery.FileOps.Default {
            override fun usableSpace(dir: File): Long = 1L shl 40
        }
        assertTrue(RestoreRecovery.preflightRecoverySpace(paths, fine).ok)
        assertTrue(RestoreRecovery.preflightCommitSpace(paths, fine).ok)
        // The normal staged restore is checked before quiescing too: low space refuses and touches nothing.
        val normal = workspace()
        stage(normal)
        assertFalse(RestoreRecovery.preflightCommitSpace(normal, low).ok)
        assertEquals("OLD", normal.dbLive.readText())
        assertEquals("OLD", photoMarker(normal))
    }

    private fun failingCase(name: String, paths: RestoreRecovery.Paths): (File, File) -> Boolean = when (name) {
        "quarantine-record" -> { _, to -> to.path == File(File(paths.quarantineRoot, "tx-new"), "record").path }
        "quarantine-db-live" -> { _, to -> to.path == File(File(paths.quarantineRoot, "tx-new"), "db-live").path }
        "quarantine-photos-live" -> { _, to -> to.path == File(File(paths.quarantineRoot, "tx-new"), "photos-live").path }
        "move-stage-db" -> { from, _ -> from.path == paths.recoveryStageDb.path }
        "move-stage-photos" -> { from, _ -> from.path == paths.recoveryStagePhotos.path }
        "commit-photos-install" -> { from, to -> from.path == paths.photosNew.path && to.path == paths.photosLive.path }
        "commit-db-install-and-rollback" -> { _, to -> to.path == paths.dbLive.path }
        else -> { _, _ -> false }
    }

    @Test fun d6RenameFailureAtEachRecoveryBoundaryRestoresOriginals() {
        val names = listOf("quarantine-record", "quarantine-db-live", "quarantine-photos-live",
            "move-stage-db", "move-stage-photos", "commit-photos-install", "commit-db-install-and-rollback")
        for (name in names) {
            val paths = unverifiableWithAllCopies()
            val recordBefore = paths.recordFile.readText()
            recoveryStage(paths)
            val ops = FailingOps(failingCase(name, paths))
            val out = RestoreRecovery.commitRecovery(paths, "tx-new", ops = ops)
            val failed = assertIs<RestoreRecovery.RecoveryOutcome.Failed>(out, name)
            assertTrue(ops.failedRenames >= 1, "$name never hit its failing rename")
            if (name == "commit-db-install-and-rollback") {
                // The final install and its rollback rename both failed: the original database stays
                // preserved in quarantine and the app opens on recovery with Retry and Restore.
                assertFalse(failed.originalsRestored, name)
                assertTrue(paths.recordFile.exists(), name)
                assertIs<RestoreRecovery.Outcome.Unverifiable>(RestoreRecovery.recover(paths), name)
                assertEquals("OLD", File(File(paths.quarantineRoot, "tx-new"), "db-live").readText(), name)
                assertEquals("LIVE-WAL", File(File(paths.quarantineRoot, "tx-new"), "db-live-wal").let {
                    if (it.exists()) it.readText() else File(paths.dbLive.path + "-wal").readText()
                }, name)
                assertEquals("OLD", photoMarker(paths), name)
                // Restore another backup still works from this recovery state.
                recoveryStage(paths)
                assertIs<RestoreRecovery.RecoveryOutcome.Committed>(RestoreRecovery.commitRecovery(paths, "tx-second"), name)
                assertEquals("RECOVERED", paths.dbLive.readText(), name)
                assertEquals("OLD", File(File(paths.quarantineRoot, "tx-new"), "db-live").readText(), name)
            } else {
                assertTrue(failed.originalsRestored, name)
                assertEquals(recordBefore, paths.recordFile.readText(), name)
                assertEquals("OLD", paths.dbLive.readText(), name)
                assertEquals("OLD", photoMarker(paths), name)
                assertEquals("LIVE-WAL", File(paths.dbLive.path + "-wal").readText(), name)
                assertEquals("LIVE-SHM", File(paths.dbLive.path + "-shm").readText(), name)
                assertEquals("LIVE-JOURNAL", File(paths.dbLive.path + "-journal").readText(), name)
                assertEquals("OLD-DB-COPY", paths.dbOld.readText(), name)
                assertEquals("OLD-PHOTO-COPY", File(paths.photosOld, "p.jpg").readText(), name)
                assertEquals("NEW", paths.dbStageFile.readText(), name)
                assertEquals("NEW", File(paths.photosNew, "p.jpg").readText(), name)
                assertEquals(1L, RestoreRecovery.readGeneration(paths.generationFile), name)
                assertIs<RestoreRecovery.Outcome.Unverifiable>(RestoreRecovery.recover(paths), name)
            }
        }
    }

    @Test fun d6ProcessDeathBeforeTheCommitRecordRestoresOriginalsAndAfterItFinishes() {
        for (step in listOf("after:photos.new", "after:db.new", "before:commit.record")) {
            val paths = unverifiableWithAllCopies()
            val recordBefore = paths.recordFile.readText()
            recoveryStage(paths)
            val hook = RestoreRecovery.StepHook { name -> if (name == step) throw RestoreRecovery.ProcessDeath(name) }
            val out = RestoreRecovery.commitRecovery(paths, "tx-new", hook = hook)
            val failed = assertIs<RestoreRecovery.RecoveryOutcome.Failed>(out, step)
            assertTrue(failed.originalsRestored, step)
            assertEquals(recordBefore, paths.recordFile.readText(), step)
            assertEquals("OLD", paths.dbLive.readText(), step)
            assertEquals("OLD", photoMarker(paths), step)
            assertIs<RestoreRecovery.Outcome.Unverifiable>(RestoreRecovery.recover(paths), step)
        }
        // Dying after the commit record is durable finishes the new pair instead of rolling it back.
        val paths = unverifiableWithAllCopies()
        recoveryStage(paths)
        val hook = RestoreRecovery.StepHook { name ->
            if (name == "after:commit.record") throw RestoreRecovery.ProcessDeath(name)
        }
        val out = assertIs<RestoreRecovery.RecoveryOutcome.Committed>(RestoreRecovery.commitRecovery(paths, "tx-new", hook = hook))
        assertEquals(2L, out.generation)
        assertEquals("RECOVERED", paths.dbLive.readText())
        assertEquals("RECOVERED-PHOTO", photoMarker(paths))
        assertEquals(RestoreRecovery.Outcome.Clean, RestoreRecovery.recover(paths))
    }

    @Test fun d6CancelAndInvalidInputLeaveTheOriginalRecoverable() {
        val paths = unverifiableWithAllCopies()
        val recordBefore = paths.recordFile.readText()
        // A preserved quarantine folder from an earlier attempt is never touched by staging or cancelling.
        val sentinel = File(File(paths.quarantineRoot, "tx-earlier"), "db-live").apply {
            parentFile.mkdirs(); writeText("EARLIER-ORIGINAL")
        }
        fun snapshot() = listOf(
            recordBefore == paths.recordFile.readText(),
            paths.dbLive.readText() == "OLD",
            photoMarker(paths) == "OLD",
            File(paths.dbLive.path + "-wal").readText() == "LIVE-WAL",
            paths.dbOld.readText() == "OLD-DB-COPY",
            paths.dbStageFile.readText() == "NEW",
            sentinel.readText() == "EARLIER-ORIGINAL",
            RestoreRecovery.readGeneration(paths.generationFile) == 1L,
        )
        assertTrue(snapshot().all { it })

        // A cancelled preview removes only its isolated stage.
        RestoreRecovery.beginRecoveryPreview(paths, "tx-new")
        paths.recoveryStageDb.writeText("PARTIAL")
        RestoreRecovery.cancelRecoveryPreview(paths)
        assertFalse(paths.recoveryStageRoot.exists())
        assertTrue(snapshot().all { it }, "cancel changed something outside the isolated stage")
        assertIs<RestoreRecovery.Outcome.Unverifiable>(RestoreRecovery.recover(paths))

        // A missing or empty staged backup is refused before anything moves.
        val missing = RestoreRecovery.commitRecovery(paths, "tx-new")
        assertTrue(assertIs<RestoreRecovery.RecoveryOutcome.Failed>(missing).originalsRestored)
        assertTrue(snapshot().all { it })
        RestoreRecovery.beginRecoveryPreview(paths, "tx-new")
        paths.recoveryStageDb.writeText("")
        val empty = RestoreRecovery.commitRecovery(paths, "tx-new")
        assertTrue(assertIs<RestoreRecovery.RecoveryOutcome.Failed>(empty).originalsRestored)
        assertTrue(snapshot().all { it })
        assertIs<RestoreRecovery.Outcome.Unverifiable>(RestoreRecovery.recover(paths))
    }

    @Test fun d6ReopenVerifiesTheCommittedPairBeforeAnyStoreOpens() {
        // Healthy reopen: a committed record left by a crash is verified and finished on next start.
        val good = unverifiableWithAllCopies()
        recoveryStage(good)
        assertIs<RestoreRecovery.RecoveryOutcome.Committed>(RestoreRecovery.commitRecovery(good, "tx-new"))
        good.recordFile.parentFile.mkdirs()
        good.recordFile.writeText(
            """{"txId":"tx-new","phase":"committed","priorDb":false,"priorPhotos":false,"generationBefore":1,"generationAfter":2}""",
        )
        val reopened = RestoreRecovery.recover(good)
        assertEquals(RestoreRecovery.Outcome.Committed(2L), reopened)
        assertEquals(RestoreRecovery.Outcome.Clean, RestoreRecovery.recover(good))
        assertEquals(2L, RestoreRecovery.readGeneration(good.generationFile))

        // Unverifiable reopen: the new database is gone at the reopen boundary. No empty database is
        // created, the generation is not bumped and the record stays for Retry or Restore another backup.
        val bad = unverifiableWithAllCopies()
        recoveryStage(bad)
        assertIs<RestoreRecovery.RecoveryOutcome.Committed>(RestoreRecovery.commitRecovery(bad, "tx-new"))
        bad.dbLive.delete()
        bad.recordFile.parentFile.mkdirs()
        bad.recordFile.writeText(
            """{"txId":"tx-new","phase":"committed","priorDb":false,"priorPhotos":false,"generationBefore":1,"generationAfter":2}""",
        )
        val out = RestoreRecovery.recover(bad)
        assertIs<RestoreRecovery.Outcome.Unverifiable>(out)
        assertFalse(bad.dbLive.exists(), "no empty database is created at the reopen boundary")
        assertEquals(2L, RestoreRecovery.readGeneration(bad.generationFile))
        assertTrue(bad.recordFile.exists())
        assertEquals("RECOVERED-PHOTO", photoMarker(bad))
    }


    @Test fun d6CompletedRecoveryRestoreMarksTheRestoreBoundaryAndInvalidatesTheDisplacedStore() {
        val paths = unverifiableWithAllCopies()
        recoveryStage(paths)
        assertIs<RestoreRecovery.RecoveryOutcome.Committed>(RestoreRecovery.commitRecovery(paths, "tx-new"))
        // The process restarts: recover sees no pending record, and the one-shot marker turns this start
        // into the restore boundary without reopening or writing anything before initialize().
        assertEquals(RestoreRecovery.Outcome.Clean, RestoreRecovery.recover(paths))
        assertEquals(2L, RestoreRecovery.consumeRestored(paths))
        assertNull(RestoreRecovery.consumeRestored(paths), "the restored marker is consumed exactly once")

        // The boundary applied on the fresh store: old permission, grant, attempts and late work are gone.
        val store = InMemoryStore()
        val clock = FixedClock(baseNow)
        val b = repoBehaviour()
        val settings = UserSettings(slipOneIn = 0.0, pacing = false, outreach = false, web = false)
        val staging = LinkStaging(Files.createTempDirectory("ad3-boundary-").toFile().also { roots += it })
        val engine = CompanionEngine(store, Router(FakeClient { _, _ -> "{}" }, store, { b }, { settings }, clock),
            { b }, { settings }, clock, Random(6))
        assertTrue(engine.saveCharacter(CharacterCard(name = "Mira", stage = "middle")))
        Entry.enableBackground(store, 1)
        assertTrue(LinkSender.setAllowed(store, staging, 1, true, baseNow))
        assertNotNull(LinkState.activeGrant(store, 1))
        Entry.markReviewPending(store)
        Entry.onRestoredInstallation(store)
        Readiness.bumpStoreGeneration(store)
        engine.adoptStoreGeneration()
        LinkSender.onRestoredOrReset(store, staging)
        assertFalse(Entry.backgroundAllowed(store, 1))
        assertNull(LinkState.activeGrant(store, 1), "the displaced store's grant is revoked")
        assertFalse(Entry.reviewPending(store), "the displaced store's markers do not carry over")
        assertEquals(Readiness.Ready, engine.readiness())
        assertTrue(engine.generationIsCurrent(), "the engine adopts the bumped store generation")
    }

    private class GatedClient : OpenRouterClient({ "k" }) {
        val started = CompletableDeferred<Unit>()
        val gate = CompletableDeferred<Unit>()
        override suspend fun chat(
            model: String, messages: List<ChatMessage>, maxTokens: Int, temperature: Double,
            policy: ProviderPolicy, reasoning: kotlinx.serialization.json.JsonObject?,
        ): LlmResult {
            started.complete(Unit)
            gate.await()
            return LlmResult("a late image description", model, "P", 10, 5, 0, 0.0, 1)
        }
    }

    @Test fun d3LateImageCallbackAndStaleEngineWriteNothingAfterTheRestoreBoundary() = runBlocking {
        val store = InMemoryStore()
        val clock = FixedClock(baseNow)
        val b = repoBehaviour()
        val settings = UserSettings(slipOneIn = 0.0, pacing = false, outreach = false, web = false, imagesEnabled = true)
        val client = GatedClient()
        val engine = CompanionEngine(store, Router(client, store, { b }, { settings }, clock), { b }, { settings }, clock, Random(5))
        assertTrue(engine.saveCharacter(CharacterCard(name = "Mira", city = "Pune", appearance = "dark hair")))
        engine.imageBytes = { byteArrayOf(1) }
        val image = assertNotNull(engine.companionImages.add("p.jpg"))

        var described: String? = "unset"
        val job = launch { described = engine.companionImages.describe(image.id) }
        client.started.await()
        // The restore boundary replaces the store while the image callback is still in flight.
        Readiness.bumpStoreGeneration(store)
        assertFalse(engine.generationIsCurrent())
        client.gate.complete(Unit)
        job.join()
        assertNull(described, "the late image description is dropped")
        assertEquals("", engine.companionImages.all().single().description)
        // Late work from the old generation writes nothing either; the pending evidence stays intact.
        store.put(CompanionEngine.KEY_FORCE, "1")
        assertNull(engine.recoverPendingWork())
        assertEquals(ExchangeOutcome.Nothing, engine.runDueExchange())
        assertEquals("1", store.get(CompanionEngine.KEY_FORCE))
        // After the restore boundary is adopted, the same engine is current again.
        engine.adoptStoreGeneration()
        assertTrue(engine.generationIsCurrent())
    }

    @Test fun d3LatePictureMakerResultAfterTheRestoreBoundarySavesNoTake() = runBlocking {
        val store = InMemoryStore()
        val clock = FixedClock(baseNow)
        val model = "m1"
        store.put(ImageMaker.KEY_PRICE + model, "${clock.now()}|0.01")
        val started = CompletableDeferred<Unit>()
        val gate = CompletableDeferred<Unit>()
        val maker = ImageMaker(store, clock, { ImageGenConfig(enabled = true, models = listOf(model), takes = 1) },
            generate = { _, _, _ ->
                started.complete(Unit)
                gate.await()
                ImageResult(byteArrayOf(1), model, "P", 0.01, null, 3)
            },
            generationCost = { null },
            endpoints = { emptyList() })
        var current = true
        val saved = mutableListOf<ByteArray>()
        val moments = PictureMoments(store, clock, maker,
            { CharacterCard(name = "Mira", age = "29", appearance = "dark hair") }, { emptyMap() },
            save = { bytes -> saved += bytes; "gen_chat_1.jpg" },
            delete = {},
            current = { current })
        var picture: ImagePicture? = null
        val job = launch { picture = moments.make("chat_1", "this evening, free time", asked = true) }
        started.await()
        current = false // the restore boundary landed while the provider was making the picture
        gate.complete(Unit)
        job.join()
        val result = assertNotNull(picture)
        assertTrue(result.usable.isEmpty())
        assertNotNull(result.notTried)
        assertTrue(saved.isEmpty(), "no take file is saved after the restore boundary")
        assertTrue(PictureTakes.load(store, "chat_1").isEmpty(), "no take record is written after the boundary")
    }
}
