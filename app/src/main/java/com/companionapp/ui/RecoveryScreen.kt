package com.companionapp.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.companionapp.Backup
import com.companionapp.CompanionApp
import com.companionapp.core.CardMigration
import com.companionapp.core.Readiness
import com.companionapp.core.RestoreRecovery
import kotlinx.coroutines.launch

/**
 * A restore was interrupted and could not be verified (Round 4, A1.1/A1.3, A-D3/D6). Nothing on the
 * live store is opened until it is: only recovery progress, a safe Retry, and Restore another backup.
 * Restoring here runs on a minimal host (no store, scheduler or normal navigation): the backup is
 * checked in an isolated stage, the quarantined originals are preserved, and invalid input or Cancel
 * leaves the original recoverable.
 */
@Composable
fun StartupRecoveryScreen(app: CompanionApp, onReady: () -> Unit) {
    var problem by remember { mutableStateOf(app.startupProblem) }
    var busy by remember { mutableStateOf(false) }
    Column(
        Modifier.fillMaxSize().padding(24.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text("Recovering the last backup", style = MaterialTheme.typography.headlineSmall)
        Text(
            "The app stopped partway through a restore, so it hasn't opened the live data yet. Both copies are kept.",
            style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(top = 8.dp, bottom = 12.dp),
        )
        problem?.let { Note(it) }
        Button(enabled = !busy, onClick = {
            busy = true
            val ok = app.retryStartupRecovery()
            busy = false
            problem = app.startupProblem
            if (ok) onReady()
        }) { Text(if (busy) "Checking\u2026" else "Retry") }
        IsolatedRestoreAction(
            app,
            useRecoveryStage = true,
            buttonLabel = "Restore another backup",
            onProblem = { problem = it },
            onBusy = { busy = it },
        )
        Note("Restoring another backup replaces the data on this phone only after the file has been checked. " +
            "The copies kept for the interrupted restore are preserved, not overwritten. Cancel keeps everything as it is.")
    }
}

/**
 * The isolated backup picker, check, confirmation and commit shared by recovery screens. It only
 * stages and commits through Backup and never reads the live store, character or Wellbeing.
 */
@Composable
internal fun IsolatedRestoreAction(
    app: CompanionApp,
    useRecoveryStage: Boolean = !app.initialized || RestoreRecovery.hasPendingRecord(app.recoveryPaths),
    buttonLabel: String = "Restore another backup",
    onProblem: (String?) -> Unit = {},
    onBusy: (Boolean) -> Unit = {},
) {
    val pending = RestoreRecovery.hasPendingRecord(app.recoveryPaths)
    val handoff = app.initialized && pending
    val recoveryStage = !handoff && !app.initialized && useRecoveryStage
    var busy by remember { mutableStateOf(false) }
    var note by remember { mutableStateOf<String?>(null) }
    var staged by remember { mutableStateOf<Backup.StagedRestore?>(null) }
    val scope = rememberCoroutineScope()
    fun setBusy(value: Boolean) {
        busy = value
        onBusy(value)
    }
    fun reportProblem() {
        onProblem(app.startupProblem)
    }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null && !handoff) {
            setBusy(true)
            note = "Checking the backup\u2026"
            reportProblem()
            scope.launch {
                if (recoveryStage) {
                    runCatching { Backup.stageForRecovery(app, uri) }
                        .onSuccess { staged = it; note = null; reportProblem() }
                        .onFailure {
                            note = "Couldn't use that backup: ${it.message}"
                            Backup.cancelRecoveryStaged(app)
                            reportProblem()
                        }
                } else {
                    runCatching { Backup.stage(app, uri) }
                        .onSuccess { staged = it; note = null; reportProblem() }
                        .onFailure {
                            note = "Couldn't use that backup: ${it.message}"
                            Backup.cancelStaged(app)
                            reportProblem()
                        }
                }
                setBusy(false)
            }
        }
    }
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        if (handoff) {
            Note("Finish the interrupted restore before restoring another backup. Finishing recovery may briefly show a spinner and restart Companion.")
            Row2 {
                Button(enabled = !busy, onClick = {
                    setBusy(true)
                    app.retryInterruptedRestore()
                    reportProblem()
                    setBusy(false)
                }) { Text(if (busy) "Finishing\u2026" else "Finish recovery") }
            }
        } else {
            note?.let { Note(it) }
            Row2 {
                OutlinedButton(enabled = !busy, onClick = {
                    pick.launch(arrayOf("application/zip", "application/octet-stream"))
                }) { Text(buttonLabel) }
            }
            staged?.let { s ->
                RestoreConfirmDialog(staged = s,
                    onCancel = {
                        staged = null
                        if (recoveryStage) Backup.cancelRecoveryStaged(app) else Backup.cancelStaged(app)
                    },
                    onConfirm = { st ->
                        staged = null
                        setBusy(true)
                        note = "Restoring\u2026"
                        scope.launch {
                            runCatching {
                                if (recoveryStage) Backup.commitFromRecovery(app, st)
                                else Backup.commit(app, st)
                            }.onFailure {
                                note = "Couldn't restore: ${it.message}"
                                reportProblem()
                            }
                            setBusy(false)
                        }
                    })
            }
        }
    }
}

/** Isolated backup-restore screen for any recovery state: never reads the live store, character or Wellbeing. */
@Composable
fun IsolatedRestoreScreen(app: CompanionApp, onBack: () -> Unit) {
    var problem by remember { mutableStateOf(app.startupProblem) }
    Column(Modifier.fillMaxSize()) {
        TopBar("Restore backup", onBack = onBack)
        Column(
            Modifier.fillMaxWidth().weight(1f).padding(24.dp),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(
                "Choose a backup file to check before replacing anything. The saved data on this phone is not opened until a restore finishes.",
                style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(bottom = 12.dp),
            )
            problem?.let { Note(it) }
            IsolatedRestoreAction(app, onProblem = { problem = it })
        }
    }
}

/**
 * Recovery for a stored card that can't be decoded (A1.1): Retry decode or Restore a backup. The original
 * bytes stay untouched; Create is not offered and background work stays suspended.
 */
@Composable
fun UnreadableCardScreen(app: CompanionApp, onRetry: () -> Unit, onRestore: () -> Unit) {
    Column(
        Modifier.fillMaxSize().padding(24.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text("Can't read the saved companion", style = MaterialTheme.typography.headlineSmall)
        Note("The saved person is still on this phone, but its record couldn't be decoded. Nothing has been overwritten " +
            "and nothing is being generated. Retry reads it again; restoring a backup replaces it.")
        Row2 {
            Button(onClick = onRetry) { Text("Retry") }
            OutlinedButton(onClick = onRestore) { Text("Restore") }
        }
    }
}

/** A readable card whose independent data version is not supported by this build. */
@Composable
fun UnsupportedVersionScreen(
    app: CompanionApp,
    unsupported: Readiness.UnsupportedVersion,
    onRetry: () -> Unit,
    onRestore: () -> Unit,
) {
    val future = unsupported.reason == CardMigration.UnsupportedReason.FUTURE
    Column(
        Modifier.fillMaxSize().padding(24.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(if (future) "This save needs a newer version of Companion" else "This save's format can't be recognised",
            style = MaterialTheme.typography.headlineSmall)
        Note(if (future) {
            "The saved companion is unchanged. Update Companion, then choose Check again. You can also restore a backup."
        } else {
            "The saved companion is unchanged. Retry after checking the save, or restore a backup."
        })
        Row2 {
            Button(onClick = onRetry) { Text(if (future) "Check again" else "Retry") }
            OutlinedButton(onClick = onRestore) { Text("Restore") }
        }
    }
}

/** A supported conversion was interrupted or failed; the original remains available for retry or restore. */
@Composable
fun MigrationFailedScreen(app: CompanionApp, reason: String, onRetry: () -> Unit, onRestore: () -> Unit) {
    Column(
        Modifier.fillMaxSize().padding(24.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text("Couldn't update the saved companion", style = MaterialTheme.typography.headlineSmall)
        Note("The original data is preserved. Retry the conversion, or restore a backup. ${reason.takeIf { it.isNotBlank() }.orEmpty()}")
        Row2 {
            Button(onClick = onRetry) { Text("Retry") }
            OutlinedButton(onClick = onRestore) { Text("Restore") }
        }
    }
}

@Composable
private fun Row2(content: @Composable () -> Unit) {
    androidx.compose.foundation.layout.Row(
        modifier = Modifier.padding(top = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) { content() }
}

/**
 * An interrupted restore marker found after the app had already opened (A1.1): a safe retry that re-runs
 * recovery, or Restore another backup. Live data is never overwritten from here.
 */
@Composable
fun InterruptedRestoreScreen(app: CompanionApp, onRetry: () -> Unit, onRestore: () -> Unit) {
    var problem by remember { mutableStateOf(app.startupProblem) }
    Column(
        Modifier.fillMaxSize().padding(24.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text("Finishing a restore", style = MaterialTheme.typography.headlineSmall)
        Note("A restore was interrupted. Recovery is checked before the live data, schedules or any worker run.")
        problem?.let { Note(it) }
        Row2 {
            Button(onClick = {
                // When the store has to close, RestoreBusyScreen takes over until the app restarts.
                val retried = app.retryInterruptedRestore()
                problem = app.startupProblem
                if (retried) onRetry()
            }) { Text("Retry") }
            OutlinedButton(onClick = onRestore) { Text("Restore") }
        }
        Note("Finishing recovery may briefly show a spinner and restart Companion.")
    }
}

/** Shown while background work stops and the restore is finished; nothing here reads the store. */
@Composable
fun RestoreBusyScreen() {
    Column(
        Modifier.fillMaxSize().padding(24.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text("Finishing a restore", style = MaterialTheme.typography.headlineSmall)
        CircularProgressIndicator(Modifier.padding(top = 16.dp))
        Note("This can take up to half a minute. The app restarts when it's done.")
    }
}
