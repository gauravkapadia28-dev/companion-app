package com.companionapp.core

import kotlinx.coroutines.runBlocking
import java.io.File
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalTime
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class StartupTest {
    private val fixture = File("src/test/resources/fixtures/card-v1.json").readText()

    private class TestStore(private val backing: InMemoryStore = InMemoryStore()) : Store by backing {
        var writes = 0
        var failVersionWrite = false
        override fun put(key: String, value: String?) {
            writes++
            if (failVersionWrite && key == CardMigration.KEY_DATA_VERSION) error("test interruption")
            backing.put(key, value)
        }
        override fun putRecord(kind: String, key: String, json: String?) {
            writes++
            backing.putRecord(kind, key, json)
        }
    }

    private fun engine(store: Store): CompanionEngine {
        val clock = FixedClock(FixedClock(0).at(LocalDate.of(2026, 12, 12), LocalTime.of(20, 0)))
        val b = repoBehaviour()
        val s = UserSettings()
        val client = FakeClient { _, _ -> error("unexpected provider call") }
        return CompanionEngine(store, Router(client, store, { b }, { s }, clock), { b }, { s }, clock, Random(7))
    }

    private var resumed = 0
    private fun run(store: Store, e: CompanionEngine = engine(store)) =
        StartupRun(e, store, restoreInterrupted = { false }) { resumed++ }

    private fun v2Card() = CardMigration.migrate(fixture, repoBehaviour().tags.tags).card.toString()

    private fun sleep(id: String = "") = Routine(listOf(RoutineBlock(
        id = id, days = "Sat,Sun", start = "00:45", end = "09:30", what = "asleep",
        phone = "asleep", kind = "sleep", jitterMinutes = 0)))

    private fun sleepDays(e: CompanionEngine) = RoutineCheck.daysOf(e.life.records.routine()!!.blocks.single().days)

    @Test fun aRestoredOldSaveWithPendingWorkIsUpdatedAfterARestartBeforeReview() {
        val store = TestStore()
        store.put(CompanionEngine.KEY_CHARACTER, fixture)
        Entry.markReviewPending(store)
        val e = engine(store)
        assertEquals(Readiness.PendingReview, e.readiness())
        val start = run(store, e)
        assertEquals(Startup.Step.CONVERT, start.step())
        start.convert()
        assertEquals("2", store.get(CardMigration.KEY_DATA_VERSION))
        assertEquals(Startup.Step.REVIEW, start.step())
        assertTrue(Entry.reviewPending(store), "updating never answers the review")
    }

    @Test fun aFailedUpdateStaysHeldEvenWithAReviewWaiting() {
        val store = TestStore()
        store.put(CompanionEngine.KEY_CHARACTER, fixture)
        Entry.markReviewPending(store)
        store.failVersionWrite = true
        val start = run(store)
        start.convert()
        assertNotNull(start.migrationProblem)
        assertEquals(Startup.Step.HOLD, start.step())
    }

    @Test fun anInterruptedRestoreComesFirstAndAnUnsupportedSaveIsNeverUpdated() {
        val legacy = CardMigration.ProfileDecision.Legacy(1)
        assertEquals(Startup.Step.RECOVER_RESTORE,
            Startup.firstStep(Readiness.Ready, legacy, reviewPending = true, restoreInterrupted = true))
        val future = TestStore()
        future.put(CompanionEngine.KEY_CHARACTER, fixture)
        future.put(CardMigration.KEY_DATA_VERSION, "99")
        future.writes = 0
        val start = run(future)
        start.convert()
        start.resume()
        assertEquals(Startup.Step.HOLD, start.step())
        assertEquals(0, future.writes)
        assertEquals(0, resumed)
    }

    @Test fun retryRunsTheStepsAfterTheUpdateExactlyOnce() {
        val store = TestStore()
        store.put(CompanionEngine.KEY_CHARACTER, fixture)
        store.failVersionWrite = true
        val start = run(store)
        start.convert()
        start.resume()
        assertEquals(0, resumed)
        store.failVersionWrite = false
        start.retry()
        assertNull(start.migrationProblem)
        assertEquals(1, resumed)
        start.retry()
        start.resume()
        assertEquals(1, resumed)
    }

    @Test fun aVersionTwoSaveStillGetsItsOldSleepDaysTranslatedOnce() {
        val store = TestStore()
        store.put(CompanionEngine.KEY_CHARACTER, v2Card())
        store.put(CardMigration.KEY_DATA_VERSION, "2")
        val e = engine(store)
        e.life.records.saveRoutine(sleep())
        run(store, e).convert()
        assertEquals(setOf(DayOfWeek.SUNDAY, DayOfWeek.MONDAY), sleepDays(e))
        store.writes = 0
        run(store, e).convert()
        assertEquals(0, store.writes)
    }

    @Test fun aRoutineSavedWithBlockIdsKeepsItsDaysAndNothingIsWritten() {
        val store = TestStore()
        store.put(CompanionEngine.KEY_CHARACTER, v2Card())
        store.put(CardMigration.KEY_DATA_VERSION, "2")
        val e = engine(store)
        e.life.records.saveRoutine(sleep(id = "blk_sleep"))
        store.writes = 0
        run(store, e).convert()
        assertEquals(setOf(DayOfWeek.SATURDAY, DayOfWeek.SUNDAY), sleepDays(e))
        assertEquals(0, store.writes)
    }

    @Test fun aNewCompanionsRoutineIsNeverTranslated() {
        val store = TestStore()
        val e = engine(store)
        assertTrue(FirstRun.finish(store, e::saveCharacter, CharacterCard(name = "Ada")))
        // A drafted routine can be saved without block IDs.
        e.life.records.saveRoutine(sleep())
        run(store, e).convert()
        assertEquals(setOf(DayOfWeek.SATURDAY, DayOfWeek.SUNDAY), sleepDays(e))
    }

    @Test fun theStoreIsOnlyKeptWhenNothingWasClosed() = runBlocking {
        val jobs = BackgroundJobs()
        assertEquals(Startup.Handover.KeptOpen("no"),
            Startup.handOver(jobs, quiet = { error("no") }, close = {}, recover = {}))
        assertEquals(Startup.Handover.Restart,
            Startup.handOver(jobs, quiet = {}, close = {}, recover = { error("swap failed") }))
    }
}
