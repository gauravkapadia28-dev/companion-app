package com.companion2.module

import java.util.concurrent.ConcurrentHashMap

/**
 * A plugin entry: the module's own record of an imported companion snapshot.
 *
 * Snapshot-derived fields ([snapshot]) are overwritten by [ImportSyncService.sync].
 * Plugin-private data ([privateData]) is never touched by Import or Sync — it
 * belongs to the module and survives every sync byte-for-byte.
 *
 * [createdAt] and [updatedAt] are the entry's own markers; they are the only
 * timestamps Import/Sync add to module state.
 */
data class PluginEntry(
    val entryId: Long,
    val source: String,
    val snapshot: SessionSnapshot,
    val privateData: String,
    val createdAt: Long,
    val updatedAt: Long,
)

/**
 * Storage for plugin entries. Deliberately separate from [ModuleStore]: an
 * entry is the module's record of an imported snapshot, not variant session
 * data, and it has its own lifecycle (Import creates, Sync updates).
 */
interface EntryStore {
    fun createEntry(source: String, snapshot: SessionSnapshot, privateData: String, at: Long): PluginEntry
    fun entry(entryId: Long): PluginEntry?
    fun entryBySource(source: String): PluginEntry?
    fun entries(): List<PluginEntry>
    fun updateSnapshot(entryId: Long, snapshot: SessionSnapshot, at: Long): PluginEntry?
    fun updatePrivateData(entryId: Long, privateData: String): PluginEntry?
}

class InMemoryEntryStore : EntryStore {
    private val entries = ConcurrentHashMap<Long, PluginEntry>()
    private var nextEntryId = 1L

    @Synchronized override fun createEntry(source: String, snapshot: SessionSnapshot, privateData: String, at: Long): PluginEntry {
        val id = nextEntryId++
        val entry = PluginEntry(id, source, snapshot, privateData, at, at)
        entries[id] = entry
        return entry
    }

    @Synchronized override fun entry(entryId: Long) = entries[entryId]
    @Synchronized override fun entryBySource(source: String) = entries.values.find { it.source == source }
    @Synchronized override fun entries() = entries.values.toList()

    @Synchronized override fun updateSnapshot(entryId: Long, snapshot: SessionSnapshot, at: Long): PluginEntry? {
        return entries[entryId]?.let {
            val updated = it.copy(snapshot = snapshot, updatedAt = at)
            entries[entryId] = updated
            updated
        }
    }

    @Synchronized override fun updatePrivateData(entryId: Long, privateData: String): PluginEntry? {
        return entries[entryId]?.let {
            val updated = it.copy(privateData = privateData)
            entries[entryId] = updated
            updated
        }
    }
}

sealed class ImportResult {
    data class Imported(val entry: PluginEntry) : ImportResult()
    data class DuplicateSource(val source: String) : ImportResult() {
        val message: String get() = "An entry for source '$source' already exists. Use Sync to update it."
    }
    object GateClosed : ImportResult()
    object NoSnapshot : ImportResult()
}

sealed class SyncResult {
    data class Synced(val entry: PluginEntry) : SyncResult()
    object NotConfirmed : SyncResult()
    object GateClosed : SyncResult()
    data class NoEntry(val source: String) : SyncResult() {
        val message: String get() = "No entry for source '$source'. Use Import to create one."
    }
    object NoSnapshot : SyncResult()
}

/**
 * Module-side Import and Sync for the companion-2 bridge.
 *
 * Import (D1): creates a NEW plugin entry from the current [CompanionPort]
 * snapshot. If an entry for that source already exists, refuses and points to
 * Sync. Nothing is overwritten silently.
 *
 * Sync (D2/D4): overwrites snapshot-derived fields only; plugin-private data
 * is untouched. STRICTLY MANUAL: the caller must pass [confirmed] = true after
 * its confirm dialog. There is no scheduled, background, or opportunistic
 * re-pull of the snapshot — the only triggers are a session open (the existing
 * session snapshot read) and an explicit tap on Import/Sync.
 *
 * Both operations check the gate BEFORE reading the port: a closed or lapsed
 * gate never reaches the snapshot provider at all.
 */
class ImportSyncService(
    private val port: CompanionPort,
    private val entryStore: EntryStore,
    private val gate: AdultGate,
    private val clock: () -> Long,
) {
    /**
     * Creates a new entry from the current snapshot. Refuses if an entry for
     * [source] already exists (pointing to [sync]). Never overwrites.
     */
    fun import(
        source: String = DEFAULT_SOURCE,
        privateData: String = "",
        now: Long = clock(),
    ): ImportResult {
        if (!gate.isOpen(now)) return ImportResult.GateClosed
        if (entryStore.entryBySource(source) != null) return ImportResult.DuplicateSource(source)
        val snapshot = port.snapshot(now) ?: return ImportResult.NoSnapshot
        val entry = entryStore.createEntry(source, snapshot, privateData, now)
        return ImportResult.Imported(entry)
    }

    /**
     * Explicit sync: overwrites the entry's snapshot-derived fields from a
     * fresh snapshot, leaving plugin-private data untouched.
     *
     * STRICTLY MANUAL (D4): this is the only sync entry point. There is no
     * scheduled, background, or opportunistic re-pull. The caller must pass
     * [confirmed] = true after its confirm dialog; a false value is a no-op.
     *
     * The host may call this once per session open (with [confirmed] = true
     * after its dialog) in addition to explicit taps; the module does not
     * track or limit that — it is a permission, not an automatic trigger.
     *
     * The snapshot is read at most once per call, and only after the gate is
     * confirmed open. A closed or lapsed gate never reaches the port.
     */
    fun sync(
        confirmed: Boolean,
        source: String = DEFAULT_SOURCE,
        now: Long = clock(),
    ): SyncResult {
        if (!confirmed) return SyncResult.NotConfirmed
        if (!gate.isOpen(now)) return SyncResult.GateClosed
        val existing = entryStore.entryBySource(source) ?: return SyncResult.NoEntry(source)
        val snapshot = port.snapshot(now) ?: return SyncResult.NoSnapshot
        val updated = entryStore.updateSnapshot(existing.entryId, snapshot, now)
            ?: return SyncResult.NoEntry(source)
        return SyncResult.Synced(updated)
    }

    fun entries(): List<PluginEntry> = entryStore.entries()

    fun setPrivateData(entryId: Long, privateData: String): Boolean =
        entryStore.updatePrivateData(entryId, privateData) != null

    companion object {
        /** The one companion's source key. There is exactly one companion. */
        const val DEFAULT_SOURCE = "companion"
    }
}