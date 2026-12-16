package com.companionapp.privatechat

import com.companion2.module.AdultGate
import com.companion2.module.CompanionPort
import com.companion2.module.DigestV3
import com.companion2.module.ImportSyncService
import com.companion2.module.InMemoryEntryStore
import com.companion2.module.InMemoryGateStorage
import com.companion2.module.MemoryLine
import com.companion2.module.PersonaSnapshot
import com.companion2.module.SessionSnapshot
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ImportSyncActionsTest {

    private class CountingPort(var snapshot: SessionSnapshot?) : CompanionPort {
        var reads = 0
        override fun snapshot(now: Long): SessionSnapshot? { reads++; return snapshot }
        override fun applyDigest(digest: DigestV3): Boolean = false
    }

    private var now = 1_000_000L

    private fun snapshot(name: String, memory: String) = SessionSnapshot(
        persona = PersonaSnapshot(name = name),
        memories = listOf(MemoryLine(memory)),
        takenAt = now,
    )

    private fun setUp(snap: SessionSnapshot?, open: Boolean = true): Triple<ImportSyncActions, CountingPort, ImportSyncService> {
        val gate = AdultGate(InMemoryGateStorage()) { now }
        if (open) gate.confirmAdult(now)
        val port = CountingPort(snap)
        val service = ImportSyncService(port, InMemoryEntryStore(), gate) { now }
        return Triple(ImportSyncActions { service }, port, service)
    }

    @Test
    fun `import creates an entry and confirms it`() {
        val (actions, _, service) = setUp(snapshot("Aria", "likes rain"))
        assertEquals("Nothing imported yet.", actions.status())
        assertEquals("Imported Aria: persona, memories and recent chat.", actions.importNow())
        assertEquals(1, service.entries().size)
        assertEquals("Imported: Aria.", actions.status())
    }

    @Test
    fun `second import points to Sync and creates nothing`() {
        val (actions, _, service) = setUp(snapshot("Aria", "likes rain"))
        actions.importNow()
        val message = actions.importNow()
        assertTrue(message.contains("Use Sync"), message)
        assertEquals(1, service.entries().size)
    }

    @Test
    fun `import with the gate closed shows the lock message and reads nothing`() {
        val (actions, port, _) = setUp(snapshot("Aria", "likes rain"), open = false)
        assertEquals(ImportSyncText.LOCKED, actions.importNow())
        assertEquals(0, port.reads)
    }

    @Test
    fun `import with no companion shows the no-companion message`() {
        val (actions, _, service) = setUp(null)
        assertEquals(ImportSyncText.NO_COMPANION, actions.importNow())
        assertTrue(service.entries().isEmpty())
    }

    @Test
    fun `cancelling the sync dialog does not sync or read the snapshot`() {
        val (actions, port, service) = setUp(snapshot("Aria", "likes rain"))
        actions.importNow()
        val readsAfterImport = port.reads
        port.snapshot = snapshot("Aria", "now likes snow")

        assertNull(actions.answerSyncDialog(false))

        assertEquals(readsAfterImport, port.reads)
        assertEquals("likes rain", service.entries().single().snapshot.memories.single().text)
    }

    @Test
    fun `confirming the sync dialog refreshes the entry and keeps private data`() {
        val (actions, port, service) = setUp(snapshot("Aria", "likes rain"))
        actions.importNow()
        val entry = service.entries().single()
        service.setPrivateData(entry.entryId, "my notes")

        now += 60_000
        port.snapshot = snapshot("Aria", "now likes snow")
        port.reads = 0

        assertEquals("Synced Aria: persona, memories and recent chat refreshed.", actions.answerSyncDialog(true))
        val after = service.entries().single()
        assertEquals("now likes snow", after.snapshot.memories.single().text)
        assertEquals("my notes", after.privateData)
        assertEquals(entry.createdAt, after.createdAt)
        assertEquals(now, after.updatedAt)
        assertEquals(1, port.reads)
    }

    @Test
    fun `sync before any import points to Import`() {
        val (actions, _, _) = setUp(snapshot("Aria", "likes rain"))
        val message = actions.answerSyncDialog(true)!!
        assertTrue(message.contains("Use Import"), message)
    }

    @Test
    fun `sync with the gate closed shows the lock message and reads nothing`() {
        val (actions, port, _) = setUp(snapshot("Aria", "likes rain"), open = false)
        assertEquals(ImportSyncText.LOCKED, actions.answerSyncDialog(true))
        assertEquals(0, port.reads)
    }

    @Test
    fun `a failing module is reported, not thrown`() {
        val actions = ImportSyncActions { error("store unavailable") }
        assertEquals("Could not import: store unavailable", actions.importNow())
        assertEquals("Could not sync: store unavailable", actions.answerSyncDialog(true))
        assertEquals("Nothing imported yet.", actions.status())
    }

    @Test
    fun `nothing reads the snapshot without a tap`() {
        val (actions, port, _) = setUp(snapshot("Aria", "likes rain"))
        actions.status()
        assertEquals(0, port.reads)
    }
}
