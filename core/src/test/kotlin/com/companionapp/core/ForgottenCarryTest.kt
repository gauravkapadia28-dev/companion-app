package com.companionapp.core

import java.io.File
import java.nio.file.Files
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Restoring a backup that is older than something forgotten on purpose. */
class ForgottenCarryTest {
    private val root = Files.createTempDirectory("carry-").toFile()
    @AfterTest fun clean() { root.deleteRecursively() }

    private val file = File(root, "restore/forgotten.json")
    private val clock = FixedClock(10_000)

    /** The same data twice: one copy goes on being used, the other is the backup. */
    private fun data() = InMemoryStore().apply {
        put(CompanionEngine.KEY_CHARACTER, """{"name":"Mina","userName":"Alex"}""")
        addMessage(Message(role = Role.USER, text = "My train leaves at 8:10 every day", createdAt = 100))
        addMessage(Message(role = Role.USER, text = "I play the piano", createdAt = 200))
        addMemory(Memory(text = "Alex takes the 8:10 train to work", createdAt = 100, sourceIds = listOf(1)))
        addMemory(Memory(text = "Alex plays the piano", createdAt = 200, sourceIds = listOf(2)))
        addMemory(Memory(text = "Alex has a cat called Biscuit", createdAt = 200))
        addMemory(Memory(text = "Alex is fond of animals", createdAt = 300, source = Memory.SOURCE_CURATOR, derivedFrom = listOf(3)))
        addMemory(Memory(text = "Alex works at the library", createdAt = 200))
        addSummary(Summary(period = "day", start = 0, end = 999, text = "Alex caught the 8:10 train.", createdAt = 999))
        putRecord(Loops.KIND, "loop1", lenientJson.encodeToString(OpenLoop.serializer(), OpenLoop("loop1", "user", "catch the train", dueText = "8:10")))
    }

    private fun keeper(store: Store) = CompanionEngine(store, Router(OpenRouterClient({ null }), store, { repoBehaviour() }, { UserSettings() }, clock),
        { repoBehaviour() }, { UserSettings() }, clock).memory

    private fun forgetTrain(store: Store): Long = DetailForgetting(store, clock).let { d ->
        d.forget(1, d.detailsOf(store.memory(1)!!).first { it.kind == DetailKind.TIME })!!
    }

    private fun restore(live: Store, backup: Store) = ForgottenCarry.save(live, file).let { ForgottenCarry.apply(backup, file, clock) }

    @Test fun aForgottenTimeIsForgottenInTheOlderBackupToo() {
        val live = data(); val backup = data()
        forgetTrain(live)
        assertEquals(ForgottenCarry.Result.KEPT, restore(live, backup))
        assertFalse(file.exists())
        assertFalse("8:10" in backup.memory(1)!!.text, backup.memory(1)!!.text)
        assertEquals("Alex plays the piano", backup.memory(2)!!.text)
        assertTrue(backup.summaries().single().needsRewrite)
        assertTrue("cancelled" in backup.record(Loops.KIND, "loop1")!!)
        assertTrue(Exclusions.guard(backup).states("the train is at 8:10"))
        // It can still be taken back, from what the backup itself says.
        val id = Exclusions.all(backup).single().id
        assertIs<UndoForget.Restored>(DetailForgetting(backup, clock).undo(id))
        assertEquals("Alex takes the 8:10 train to work", backup.memory(1)!!.text)
    }

    @Test fun aForgottenMemoryGoesWithWhatWasWorkedOutFromIt() {
        val live = data(); val backup = data()
        keeper(live).delete(3)
        restore(live, backup)
        assertEquals(listOf(1L, 2L, 5L), backup.memories().map { it.id })
        assertEquals(live.tombstones().map { it.text }, backup.tombstones().map { it.text })
        assertTrue(Exclusions.guard(backup).states("They have a cat called Biscuit"))
    }

    @Test fun aMistakePutRightStaysRight() {
        val live = data(); val backup = data()
        keeper(live).claims.wasWrong(5, "Alex works at the museum")
        restore(live, backup)
        assertEquals("Alex works at the museum", backup.memory(5)!!.text)
        assertTrue(Exclusions.guard(backup).states("Alex works at the library"))
    }

    @Test fun messageNumbersUsedAgainAfterTheRestoreDontUndoOrBlockAnything() {
        val live = data(); val backup = data()
        val id = forgetTrain(live)
        repeat(50) { live.addMessage(Message(role = Role.USER, text = "chat", createdAt = 400)) }
        DetailForgetting(live, clock).letLearnAgain(id)
        restore(live, backup)
        assertTrue(Exclusions.guard(backup).states("the train is at 8:10"), "what the backup says still doesn't count")
        backup.addMessage(Message(role = Role.USER, text = "my train is at 8:10 again", createdAt = 500))
        assertFalse(Exclusions.guard(backup).states("the train is at 8:10"), "a new message does, whatever its number")
    }

    @Test fun aRestoreThatWasRolledBackChangesNothing() {
        val live = data()
        val id = forgetTrain(live)
        keeper(live).delete(3)
        DetailForgetting(live, clock).letLearnAgain(id)
        live.addMessage(Message(role = Role.USER, text = "my train is at 8:10 again", createdAt = 500))
        val before = live.kvKeys("").associateWith(live::get)
        restore(live, live)
        assertEquals(before, live.kvKeys("").associateWith(live::get))
        assertEquals(2, live.tombstones().size)
    }

    @Test fun beingAppliedTwiceIsTheSameAsOnce() {
        val live = data(); val backup = data()
        forgetTrain(live); keeper(live).delete(3)
        restore(live, backup)
        val memories = backup.memories().map { it.id to it.text }
        restore(live, backup)
        assertEquals(memories, backup.memories().map { it.id to it.text })
        assertEquals(1, Exclusions.all(backup).size)
        assertEquals(live.tombstones().size, backup.tombstones().size)
    }

    @Test fun aFailurePartWayKeepsTheFileAndTheBackupAsItWas() {
        val live = data(); val backing = data()
        forgetTrain(live)
        ForgottenCarry.save(live, file)
        val failing = object : Store by backing {
            override fun updateSummary(s: Summary) = error("disk full")
        }
        assertFailsWith<IllegalStateException> { ForgottenCarry.apply(failing, file, clock) }
        assertTrue(file.isFile, "tried again at the next start")
        assertTrue("8:10" in backing.memory(1)!!.text)
        assertEquals(ForgottenCarry.Result.KEPT, ForgottenCarry.apply(backing, file, clock))
    }

    @Test fun anExclusionNobodyCanReadStillStopsRequests() {
        val live = data(); val backup = data()
        live.put("memory.exclusion.1", "{broken")
        restore(live, backup)
        assertFailsWith<LlmException> { Exclusions.guard(backup) }
    }

    @Test fun aDamagedFileIsReportedOnce() {
        file.parentFile.mkdirs(); file.writeText("{not json")
        assertEquals(ForgottenCarry.Result.LOST, ForgottenCarry.apply(data(), file, clock))
        assertEquals(ForgottenCarry.Result.NOTHING, ForgottenCarry.apply(data(), file, clock))
    }

    @Test fun itSurvivesARestoreCutOffAtAnyStep() {
        for (step in listOf("after:prepare.record", "after:photos.old", "after:db.old", "after:commit.record", "before:cleanup")) {
            val dir = File(root, step.replace(':', '-'))
            val paths = RestoreRecovery.Paths(File(dir, "db/companion.db"), File(dir, "files/images"), File(dir, "safe/restore/recovery.json"), File(dir, "safe/gen"))
            paths.dbLive.parentFile.mkdirs(); paths.dbLive.writeText("OLD"); paths.photosLive.mkdirs()
            RestoreRecovery.beginPreview(paths, "t"); paths.dbStageFile.writeText("NEW")
            ForgottenCarry.save(data().also { forgetTrain(it) }, ForgottenCarry.file(paths))
            val hook = RestoreRecovery.StepHook { if (it == step) throw RestoreRecovery.ProcessDeath(it) }
            assertFailsWith<RestoreRecovery.ProcessDeath>(step) {
                RestoreRecovery.prepare(paths, "t", priorDb = true, priorPhotos = false, hook = hook)
                RestoreRecovery.commit(paths, hook)
            }
            val out = RestoreRecovery.recover(paths)
            assertEquals(if (out is RestoreRecovery.Outcome.Committed) "NEW" else "OLD", paths.dbLive.readText(), step)
            assertTrue(ForgottenCarry.file(paths).isFile, step)
        }
    }

    @Test fun deletingAMemoryDoesNotLeaveItsWordsBehindForUndo() {
        val store = data()
        val id = forgetTrain(store)
        assertNotNull(Exclusions.get(store, id)!!.held.firstOrNull())
        DataWiper.wipe(store, DataWiper.MEMORY)
        val kept = Exclusions.all(store).single()
        assertTrue(kept.held.isEmpty() && kept.sources.isEmpty())
        assertTrue(Exclusions.guard(store).states("the train is at 8:10"))
        DetailForgetting(store, clock).undo(kept.id)
        assertTrue(store.memories().isEmpty())
        assertNull(Exclusions.get(store, kept.id))
    }
}
