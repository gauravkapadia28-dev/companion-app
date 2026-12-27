package com.companionapp.core

import kotlinx.serialization.Serializable
import java.io.File

/**
 * What was forgotten on purpose, taken across a restore. The backup may be older than some of it, so it is written
 * beside the restore record before the swap and kept to in the restored data before anything else reads that.
 */
object ForgottenCarry {
    @Serializable
    private data class Whole(val text: String, val about: String, val at: Long)

    @Serializable
    private data class Bundle(
        /** Details and wrong claims exactly as they were stored, so one that can't be read still blocks. */
        val details: List<String> = emptyList(),
        val wrong: List<String> = emptyList(),
        val whole: List<Whole> = emptyList(),
        val revision: Long = 0,
    )

    enum class Result { NOTHING, KEPT, LOST }

    fun file(paths: RestoreRecovery.Paths): File = File(paths.recordFile.parentFile ?: paths.dbDir, "forgotten.json")

    /** Saves what [store] keeps to now. Throws when it can't, so the restore stops before it changes anything. */
    fun save(store: Store, file: File) {
        val (details, wrong) = Exclusions.raw(store)
        val bundle = Bundle(details, wrong, store.tombstones().map { Whole(it.text, it.about, it.deletedAt) }, Exclusions.revision(store))
        file.parentFile?.mkdirs()
        val tmp = File(file.parentFile, file.name + ".tmp")
        tmp.writeText(lenientJson.encodeToString(Bundle.serializer(), bundle))
        if (!tmp.renameTo(file)) {
            check(!file.exists() || file.delete()) { SAVE_FAILED }
            check(tmp.renameTo(file)) { SAVE_FAILED }
        }
    }

    /**
     * Keeps [store] to what [file] holds, then removes the file. Running it twice, or on the data it came from after
     * a restore that was rolled back, changes nothing. [Result.LOST] means the file couldn't be read.
     */
    fun apply(store: Store, file: File, clock: Clock): Result {
        if (!file.isFile) return Result.NOTHING
        val bundle = runCatching { lenientJson.decodeFromString(Bundle.serializer(), file.readText()) }.getOrNull()
        if (bundle != null) store.transaction { keep(store, bundle, clock) }
        file.delete()
        return if (bundle == null) Result.LOST else Result.KEPT
    }

    private fun keep(store: Store, b: Bundle, clock: Clock) {
        val (details, wrong) = Exclusions.raw(store)
        // Everything in the backup was said before now, whatever its message numbers are.
        val newest = store.messagesAfter(0).maxOfOrNull { it.id } ?: 0L
        var changed = false

        for (json in b.wrong - wrong.toSet()) {
            changed = true
            val claim = runCatching { lenientJson.decodeFromString(WrongClaim.serializer(), json) }.getOrNull()
            if (claim == null) { Exclusions.saveUnreadable(store, json); continue }
            // The messages that corrected it aren't in the backup, and their numbers will be used again.
            Exclusions.addWrong(store, claim.copy(afterMessage = newest, by = emptyList()))
            store.memoriesIncludingPending().filter { same(it.text, claim.old) }.forEach {
                store.updateMemory(it.copy(text = claim.new, source = Memory.SOURCE_YOU, updatedAt = claim.at, embedding = null, embedModel = null))
            }
        }

        val had = store.tombstones().map { Whole(it.text, it.about, it.deletedAt) }.toSet()
        for (w in b.whole) if (w !in had) {
            changed = true
            store.addTombstone(Tombstone(text = w.text, about = w.about, deletedAt = w.at))
            drop(store, w)
        }

        val present = details.mapNotNull { runCatching { lenientJson.decodeFromString(Exclusion.serializer(), it) }.getOrNull() }
        for (json in b.details - details.toSet()) {
            changed = true
            val e = runCatching { lenientJson.decodeFromString(Exclusion.serializer(), json) }.getOrNull()
            if (e == null) { Exclusions.saveUnreadable(store, json); continue }
            val here = present.firstOrNull { it.at == e.at && it.kind == e.kind && it.subject == e.subject }
            // Undo and its sources name rows of the replaced data, so they are worked out again from this data.
            DetailForgetting(store, clock).keepTo(e.copy(
                id = here?.id ?: Exclusions.nextId(store), values = e.values + here?.values.orEmpty(),
                held = here?.held.orEmpty(), sources = here?.sources.orEmpty(), summariesFlagged = here?.summariesFlagged.orEmpty(),
                learnAfterMessage = e.learnAfterMessage?.let { newest },
            ))
        }

        if (!changed) return
        // One that can't be read already stops every request, so there is nothing to work out from it here.
        runCatching { Exclusions.guard(store) }.getOrNull()?.let { guard ->
            store.summaries().filter { !it.needsRewrite && guard.states(it.text) }
                .forEach { store.updateSummary(it.copy(needsRewrite = true, embedding = null, embedModel = null)) }
        }
        while (Exclusions.revision(store) <= b.revision) Exclusions.bump(store)
    }

    /** The same memory and what was worked out from it. One that is only like it stays, held back by its tombstone. */
    private fun drop(store: Store, w: Whole) {
        val all = store.memoriesIncludingPending()
        val gone = all.filter { same(it.text, w.text) && it.createdAt <= w.at }.map { it.id }.toMutableSet()
        while (true) {
            val next = all.filter { m -> m.id !in gone && m.derivedFrom.any { it in gone } }
            if (next.isEmpty()) break
            gone += next.map { it.id }
        }
        if (gone.isNotEmpty()) store.deleteMemories(gone)
    }

    private fun same(a: String, b: String) = a.trim().equals(b.trim(), ignoreCase = true)

    private const val SAVE_FAILED = "Couldn't keep what you asked them to forget, so nothing was restored."
}
