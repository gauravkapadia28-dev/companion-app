package com.companionapp.ui

import android.content.ActivityNotFoundException
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.companionapp.CompanionApp
import com.companionapp.core.CompanionShare
import com.companionapp.core.IntimacyBridge
import com.companionapp.core.ShareContract
import com.companionapp.core.ShareMode
import com.companionapp.core.SharePlan
import com.companionapp.share.receiverState
import com.companionapp.share.shareIntent
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Shares the companion with Companion 2, one way. Send hands it over once; Update replaces the
 * copy there after the user confirms. Nothing is sent from anywhere else in the app, and
 * nothing is sent automatically, on a schedule or when a screen opens.
 */
@Composable
fun ShareScreen(app: CompanionApp, onBack: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val messages = LocalBottomMessages.current
    val version by app.store.changes.collectAsState()
    val on = remember(version) { app.settings().intimacyModule }
    val share = remember {
        // Round 4, A5a: normal Sync sends the same resolved facts as export and replies.
        val bridge = IntimacyBridge(app.store, app.clock, { app.settings() },
            options = { app.behaviour.options }, weekContent = { app.behaviour.weekContent })
        CompanionShare(
            sharingOn = { app.settings().intimacyModule },
            receiver = { receiverState(context.applicationContext) },
            snapshot = { bridge.snapshotJson() },
        )
    }
    var message by rememberSaveable { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    var confirmingUpdate by remember { mutableStateOf(false) }
    // Which button started the request in flight, so its answer reads right even after a rotation.
    var inFlight by rememberSaveable { mutableStateOf<String?>(null) }

    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        val mode = ShareMode.entries.firstOrNull { it.name == inFlight } ?: ShareMode.SEND
        message = share.describe(
            mode,
            result.resultCode,
            result.data?.getStringExtra(ShareContract.EXTRA_RESULT),
            result.data?.getStringExtra(ShareContract.EXTRA_REASON),
        )
        if (result.resultCode == ShareContract.CODE_OK && result.data?.getStringExtra(ShareContract.EXTRA_RESULT) == ShareContract.RESULT_OK) {
            app.store.put(KEY_LAST_SHARED, app.clock.now().toString())
        }
        inFlight = null
        busy = false
    }

    // Runs only from a button press below.
    fun tap(mode: ShareMode, confirmed: Boolean) {
        busy = true
        message = null
        scope.launch {
            val plan = withContext(Dispatchers.IO) {
                runCatching { share.plan(mode, confirmed) }
                    .getOrElse { SharePlan.Blocked("Couldn't get the companion ready: ${it.message ?: "unknown error"}") }
            }
            when (plan) {
                is SharePlan.Blocked -> { message = plan.message; busy = false }
                is SharePlan.Launch -> {
                    inFlight = plan.mode.name
                    try {
                        launcher.launch(shareIntent(plan))
                    } catch (e: ActivityNotFoundException) {
                        message = CompanionShare.NOT_INSTALLED; inFlight = null; busy = false
                    } catch (e: SecurityException) {
                        message = "${ShareContract.APP_NAME} wouldn't open, so nothing was sent."; inFlight = null; busy = false
                    }
                }
            }
        }
    }

    Column(Modifier.fillMaxSize()) {
        TopBar("Share with ${ShareContract.APP_NAME}", onBack = onBack)
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = 40.dp)) {
            Note("Hands ${ShareContract.APP_NAME} your companion's persona, the relationship, their 40 most important memories " +
                "and your last 20 messages. Nothing comes back, and nothing is sent unless you tap.")
            SwitchRow("Share my companion with ${ShareContract.APP_NAME}", on) { v ->
                val before = app.settings()
                app.saveSettings(before.copy(intimacyModule = v))
                messages.show("Saved", "Undo") { app.saveSettings(before) }
            }
            Note(if (on) "Sharing is on. Turn it off to stop sharing at any time." else "Sharing is off. Nothing is sent while it's off.")
            if (on) {
                Row(Modifier.padding(top = 12.dp)) {
                    Button(enabled = !busy, onClick = { tap(ShareMode.SEND, confirmed = false) },
                        modifier = Modifier.padding(end = 8.dp)) { Text("Send") }
                    OutlinedButton(enabled = !busy, onClick = { confirmingUpdate = true }) { Text("Update") }
                }
                message?.let { Note(it) }
            }
        }
    }

    if (confirmingUpdate) {
        AlertDialog(
            onDismissRequest = { confirmingUpdate = false; message = CompanionShare.UPDATE_CANCELLED },
            title = { Text("Update ${ShareContract.APP_NAME}?") },
            text = { Text("This replaces the copy in ${ShareContract.APP_NAME} with your companion as it is now.") },
            confirmButton = {
                TextButton(onClick = { confirmingUpdate = false; tap(ShareMode.UPDATE, confirmed = true) }) { Text("Update") }
            },
            dismissButton = {
                TextButton(onClick = { confirmingUpdate = false; message = CompanionShare.UPDATE_CANCELLED }) { Text("Cancel") }
            },
        )
    }
}
