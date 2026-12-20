package com.companionapp.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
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
    var note by remember { mutableStateOf<String?>(null) }
    var staged by remember { mutableStateOf<Backup.StagedRestore?>(null) }
    val scope = rememberCoroutineScope()
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            busy = true
            note = "Checking the backup\u2026"
            problem = app.startupProblem
            scope.launch {
                runCatching { Backup.stageForRecovery(app, uri) }
                    .onSuccess { staged = it; note = null; problem = app.startupProblem }
                    .onFailure {
                        note = "Couldn't use that backup: ${it.message}"
                        Backup.cancelRecoveryStaged(app)
                        problem = app.startupProblem
                    }
                busy = false
            }
        }
    }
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
        note?.let { Note(it) }
        Button(enabled = !busy, onClick = {
            busy = true
            val ok = app.retryStartupRecovery()
            busy = false
            problem = app.startupProblem
            note = null
            if (ok) onReady()
        }) { Text(if (busy) "Checking\u2026" else "Retry") }
        Row2 {
            OutlinedButton(enabled = !busy, onClick = {
                pick.launch(arrayOf("application/zip", "application/octet-stream"))
            }) { Text("Restore another backup") }
        }
        Note("Restoring another backup replaces the data on this phone only after the file has been checked. " +
            "The copies kept for the interrupted restore are preserved, not overwritten. Cancel keeps everything as it is.")
    }
    staged?.let { s ->
        RestoreConfirmDialog(staged = s,
            onCancel = { staged = null; Backup.cancelRecoveryStaged(app) },
            onConfirm = { st ->
                staged = null
                busy = true
                note = "Restoring\u2026"
                scope.launch {
                    runCatching { Backup.commitFromRecovery(app, st) }
                        .onFailure {
                            note = "Couldn't restore: ${it.message}"
                            problem = app.startupProblem
                        }
                    busy = false
                }
            })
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
    Column(
        Modifier.fillMaxSize().padding(24.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text("Finishing a restore", style = MaterialTheme.typography.headlineSmall)
        Note("A restore was interrupted. Recovery is checked before the live data, schedules or any worker run.")
        Row2 {
            Button(onClick = { app.retryStartupRecovery(); onRetry() }) { Text("Retry") }
            OutlinedButton(onClick = onRestore) { Text("Restore") }
        }
    }
}
