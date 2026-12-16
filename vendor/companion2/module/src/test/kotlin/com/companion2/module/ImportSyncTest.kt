package com.companion2.module

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.lang.reflect.Modifier

class ImportSyncTest {

    private class FakePort(var snapshot: SessionSnapshot?, var calls: Int = 0) : CompanionPort {
        override fun snapshot(now: Long): SessionSnapshot? {
            calls++
            return snapshot
        }
        override fun applyDigest(digest: DigestV3): Boolean = false
    }

    private fun openGate(at: Long = 1_000L): AdultGate {
        val gate = AdultGate(InMemoryGateStorage()) { at }
        gate.confirmAdult(at)
        return gate
    }

    @Test
    fun `import creates entry from snapshot`() {
        val snapshot = SessionSnapshot(persona = PersonaSnapshot(name = "Aria"), takenAt = 1_000L)
        val port = FakePort(snapshot)
        val gate = openGate()
        val store = InMemoryEntryStore()
        val service = ImportSyncService(port, store, gate) { 1_000L }

        val result = service.import(source = "companion", privateData = "secret", now = 1_000L)

        assertTrue(result is ImportResult.Imported)
        val entry = (result as ImportResult.Imported).entry
        assertEquals(snapshot, entry.snapshot)
        assertEquals("companion", entry.source)
        assertEquals("secret", entry.privateData)
        assertEquals(1, port.calls)
    }

    @Test
    fun `duplicate-source import refuses and points to Sync`() {
        val snapshot = SessionSnapshot(takenAt = 1_000L)
        val port = FakePort(snapshot)
        val gate = openGate()
        val store = InMemoryEntryStore()
        val service = ImportSyncService(port, store, gate) { 1_000L }

        val first = service.import(source = "companion", now = 1_000L)
        assertTrue(first is ImportResult.Imported)

        val second = service.import(source = "companion", now = 2_000L)
        assertTrue(second is ImportResult.DuplicateSource)
        val dup = second as ImportResult.DuplicateSource
        assertEquals("companion", dup.source)
        assertTrue(dup.message.contains("Sync"))
        // Refused before reading the snapshot again.
        assertEquals(1, port.calls)
    }

    @Test
    fun `sync overwrites snapshot-derived fields only`() {
        val snapshotA = SessionSnapshot(persona = PersonaSnapshot(name = "Aria"), takenAt = 1_000L)
        val snapshotB = SessionSnapshot(persona = PersonaSnapshot(name = "Aria Updated"), takenAt = 2_000L)
        val port = FakePort(snapshotA)
        val gate = openGate()
        val store = InMemoryEntryStore()
        val service = ImportSyncService(port, store, gate) { 1_000L }

        val imported = (service.import(source = "companion", privateData = "secret", now = 1_000L) as ImportResult.Imported).entry
        port.snapshot = snapshotB

        val result = service.sync(confirmed = true, source = "companion", now = 2_000L)
        assertTrue(result is SyncResult.Synced)
        val synced = (result as SyncResult.Synced).entry
        assertEquals(snapshotB, synced.snapshot)
        assertEquals("secret", synced.privateData)
        assertEquals(imported.entryId, synced.entryId)
        assertEquals(imported.createdAt, synced.createdAt)
        assertEquals(2_000L, synced.updatedAt)
    }

    @Test
    fun `private data untouched byte-for-byte`() {
        val privateBytes = "private-\u0000-\u00ff-\u4e2d\u6587"
        val snapshotA = SessionSnapshot(takenAt = 1_000L)
        val snapshotB = SessionSnapshot(takenAt = 2_000L)
        val port = FakePort(snapshotA)
        val gate = openGate()
        val store = InMemoryEntryStore()
        val service = ImportSyncService(port, store, gate) { 1_000L }

        service.import(source = "companion", privateData = privateBytes, now = 1_000L)
        port.snapshot = snapshotB
        service.sync(confirmed = true, source = "companion", now = 2_000L)

        val entry = store.entryBySource("companion")!!
        assertEquals(privateBytes, entry.privateData)
        assertArrayEquals(privateBytes.toByteArray(Charsets.UTF_8), entry.privateData.toByteArray(Charsets.UTF_8))
    }

    @Test
    fun `sync without confirm is a no-op`() {
        val snapshotA = SessionSnapshot(takenAt = 1_000L)
        val snapshotB = SessionSnapshot(takenAt = 2_000L)
        val port = FakePort(snapshotA)
        val gate = openGate()
        val store = InMemoryEntryStore()
        val service = ImportSyncService(port, store, gate) { 1_000L }

        service.import(source = "companion", now = 1_000L)
        port.snapshot = snapshotB

        val result = service.sync(confirmed = false, source = "companion", now = 2_000L)
        assertTrue(result is SyncResult.NotConfirmed)
        assertEquals(snapshotA, store.entryBySource("companion")!!.snapshot)
        assertEquals(1, port.calls)
    }

    @Test
    fun `no automatic re-pull - no scheduling API exists`() {
        val clazz = ImportSyncService::class.java
        val forbidden = listOf("schedule", "timer", "auto", "background", "periodic", "poll", "alarm", "cron")
        val methodNames = clazz.declaredMethods
            .filter { Modifier.isPublic(it.modifiers) && !it.isSynthetic }
            .map { it.name.lowercase() }
        for (name in methodNames) {
            for (bad in forbidden) {
                assertFalse("ImportSyncService must not expose a scheduling method: $name", name.contains(bad))
            }
        }
        val fieldTypes = clazz.declaredFields.map { it.type.name }
        val forbiddenTypes = listOf("Timer", "ScheduledExecutorService", "Handler", "AlarmManager", "WorkManager")
        for (type in fieldTypes) {
            for (bad in forbiddenTypes) {
                assertFalse("ImportSyncService must not hold a scheduling field: $type", type.contains(bad))
            }
        }
    }

    @Test
    fun `gate closed prevents snapshot read on import`() {
        val port = FakePort(SessionSnapshot(takenAt = 1_000L))
        val gate = AdultGate(InMemoryGateStorage()) { 1_000L } // not confirmed
        val store = InMemoryEntryStore()
        val service = ImportSyncService(port, store, gate) { 1_000L }

        val result = service.import(source = "companion", now = 1_000L)
        assertTrue(result is ImportResult.GateClosed)
        assertEquals(0, port.calls)
    }

    @Test
    fun `gate closed prevents snapshot read on sync`() {
        val port = FakePort(SessionSnapshot(takenAt = 1_000L))
        val gate = openGate()
        val store = InMemoryEntryStore()
        val service = ImportSyncService(port, store, gate) { 1_000L }
        service.import(source = "companion", now = 1_000L)
        gate.lock()
        val callsBefore = port.calls

        val result = service.sync(confirmed = true, source = "companion", now = 2_000L)
        assertTrue(result is SyncResult.GateClosed)
        assertEquals(callsBefore, port.calls)
    }

    @Test
    fun `sync with no entry returns NoEntry`() {
        val port = FakePort(SessionSnapshot(takenAt = 1_000L))
        val gate = openGate()
        val store = InMemoryEntryStore()
        val service = ImportSyncService(port, store, gate) { 1_000L }

        val result = service.sync(confirmed = true, source = "companion", now = 1_000L)
        assertTrue(result is SyncResult.NoEntry)
        assertEquals(0, port.calls)
    }

    @Test
    fun `import with no snapshot returns NoSnapshot`() {
        val port = FakePort(null)
        val gate = openGate()
        val store = InMemoryEntryStore()
        val service = ImportSyncService(port, store, gate) { 1_000L }

        val result = service.import(source = "companion", now = 1_000L)
        assertTrue(result is ImportResult.NoSnapshot)
        assertEquals(1, port.calls)
    }
}