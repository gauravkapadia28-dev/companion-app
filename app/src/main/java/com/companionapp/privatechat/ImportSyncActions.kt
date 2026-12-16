package com.companionapp.privatechat

import com.companion2.module.ImportResult
import com.companion2.module.ImportSyncService
import com.companion2.module.SyncResult

/*
 * What the Import and Sync buttons on the private area's top screen do, kept free of Android
 * so it can be tested on the JVM. The screen only draws the buttons and the confirm dialog.
 *
 * Sync is strictly manual: these two functions are the only callers of the module's import and
 * sync, and they run only on a tap (Import) or on the confirm dialog's answer (Sync). Nothing
 * here schedules, repeats or re-pulls the snapshot on its own.
 */
class ImportSyncActions(private val service: () -> ImportSyncService) {

    /** The Import button. */
    fun importNow(): String =
        runCatching { ImportSyncText.forImport(service().import()) }
            .getOrElse { "Could not import: ${it.message ?: "unknown error"}" }

    /**
     * The Sync confirm dialog's answer. Cancel returns null without touching the module, so no
     * snapshot is read; confirm passes the answer on as the operation's confirmed flag.
     */
    fun answerSyncDialog(confirmed: Boolean): String? {
        if (!confirmed) return null
        return runCatching { ImportSyncText.forSync(service().sync(confirmed = confirmed)) }
            .getOrElse { "Could not sync: ${it.message ?: "unknown error"}" }
    }

    /** One line on what has been imported so far, read from the module's own entries. */
    fun status(): String =
        runCatching { service().entries().firstOrNull { it.source == ImportSyncService.DEFAULT_SOURCE } }
            .getOrNull()
            ?.let { "Imported: ${it.snapshot.persona.name.ifBlank { "your companion" }}." }
            ?: "Nothing imported yet."
}

/** The messages the screen shows for each result the module can return. */
object ImportSyncText {

    /** The module's own lock message (AdultGate.requireOpen), as a sentence. */
    const val LOCKED = "The module is locked; confirm you are an adult and unlock it first."

    const val NO_COMPANION = "No companion yet. Set one up in the main app, then import."

    fun forImport(result: ImportResult): String = when (result) {
        is ImportResult.Imported -> {
            val name = result.entry.snapshot.persona.name.ifBlank { "your companion" }
            "Imported $name: persona, memories and recent chat."
        }
        is ImportResult.DuplicateSource -> result.message
        ImportResult.GateClosed -> LOCKED
        ImportResult.NoSnapshot -> NO_COMPANION
    }

    fun forSync(result: SyncResult): String = when (result) {
        is SyncResult.Synced -> {
            val name = result.entry.snapshot.persona.name.ifBlank { "your companion" }
            "Synced $name: persona, memories and recent chat refreshed."
        }
        SyncResult.NotConfirmed -> "Sync cancelled."
        SyncResult.GateClosed -> LOCKED
        is SyncResult.NoEntry -> result.message
        SyncResult.NoSnapshot -> NO_COMPANION
    }
}
