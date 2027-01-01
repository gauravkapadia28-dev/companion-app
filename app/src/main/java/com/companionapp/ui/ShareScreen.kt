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
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.companionapp.CompanionApp
import com.companionapp.core.LinkSender
import com.companionapp.core.LinkSyncOutcome
import com.companionapp.core.LinkSyncPlan
import com.companionapp.core.LinkV2
import com.companionapp.share.LinkProviderStreams
import com.companionapp.share.linkPeerState
import com.companionapp.share.linkSyncIntent
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Round 4, A7: one screen under Your data for Companion 2. One Allow switch and one Sync button, one
 * explanation above the switch, closeable inline errors, destination name, last full success and the
 * documented states. Nothing here sends on open, schedules or shows provider settings or an approval inbox.
 */
@Composable
fun ShareScreen(app: CompanionApp, onBack: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val version by app.store.changes.collectAsState()
    var resumeTick by remember { mutableIntStateOf(0) }
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) resumeTick++
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    val peer = remember(version, resumeTick) { linkPeerState(context.applicationContext) }
    val ui = remember(version, peer) {
        LinkSender.uiState(app.store, app.installationGeneration, peer, app.clock.now())
    }
    var syncing by rememberSaveable { mutableStateOf(false) }
    var inFlightTransfer by rememberSaveable { mutableStateOf<String?>(null) }
    var inlineError by rememberSaveable { mutableStateOf<String?>(null) }
    val fmt = remember { SimpleDateFormat("d MMM, HH:mm", Locale.getDefault()) }

    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        val transfer = inFlightTransfer
        if (transfer != null) {
            val data = result.data
            val status = data?.takeIf { it.hasExtra(LinkV2.EXTRA_STATUS) }?.getStringExtra(LinkV2.EXTRA_STATUS)
            val omitted = data?.takeIf { it.hasExtra(LinkV2.EXTRA_OMITTED) }?.let {
                runCatching { it.getIntExtra(LinkV2.EXTRA_OMITTED, Int.MIN_VALUE) }.getOrNull()?.takeIf { v -> v != Int.MIN_VALUE }
            }
            val outcome = LinkSender.recordResult(
                app.store, app.linkStaging, app.installationGeneration, transfer,
                result.resultCode, status, omitted, app.clock.now(),
            )
            LinkProviderStreams.close(transfer)
            inlineError = when (outcome) {
                is LinkSyncOutcome.Accepted -> null
                is LinkSyncOutcome.Refused -> outcome.message
                is LinkSyncOutcome.Unknown -> outcome.message
                LinkSyncOutcome.Ignored -> null
            }
        }
        syncing = false
        inFlightTransfer = null
    }

    fun toggle(value: Boolean) {
        inlineError = null
        // Revocation closes open streams before the write and disables Sync until the grant is gone.
        syncing = true
        inFlightTransfer = null
        if (!value) LinkProviderStreams.closeAll()
        scope.launch {
            try {
                withContext(Dispatchers.IO) {
                    LinkSender.setAllowed(app.store, app.linkStaging, app.installationGeneration, value, app.clock.now())
                }
            } finally {
                syncing = false
            }
        }
    }

    // Runs only from the Sync button press below.
    fun tap() {
        if (syncing) return
        syncing = true
        inlineError = null
        scope.launch {
            val plan = withContext(Dispatchers.IO) {
                runCatching {
                    val p = linkPeerState(context.applicationContext)
                    LinkSender.planSync(
                        app.store, app.linkStaging, app.installationGeneration, p, app.clock.now(),
                        app.behaviour.options, app.behaviour.weekContent, app.behaviour.tags.tags,
                    )
                }.getOrElse { LinkSyncPlan.Blocked(null, "Couldn't get the companion ready: ${it.message ?: "unknown error"}") }
            }
            when (plan) {
                is LinkSyncPlan.Blocked -> {
                    inlineError = plan.message
                    syncing = false
                }
                is LinkSyncPlan.Launch -> {
                    inFlightTransfer = plan.transfer
                    try {
                        launcher.launch(linkSyncIntent(plan))
                    } catch (_: ActivityNotFoundException) {
                        LinkSender.discardAttempt(app.store, app.linkStaging, plan.transfer)
                        inlineError = LinkSender.NOT_INSTALLED
                        syncing = false
                        inFlightTransfer = null
                    } catch (_: SecurityException) {
                        LinkSender.discardAttempt(app.store, app.linkStaging, plan.transfer)
                        inlineError = LinkSender.INCOMPATIBLE
                        syncing = false
                        inFlightTransfer = null
                    }
                    app.scope.launch {
                        delay(LinkV2.ATTEMPT_TTL_MS + 1_000)
                        withContext(Dispatchers.IO) {
                            LinkSender.cleanupOnStartup(app.store, app.linkStaging, app.clock.now())
                        }
                        LinkProviderStreams.close(plan.transfer)
                    }
                }
            }
        }
    }

    Column(Modifier.fillMaxSize()) {
        TopBar("Companion 2", onBack = onBack)
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = 40.dp)) {
            Note(ui.explain)
            SwitchRow("Allow", ui.allowed, enabled = !syncing) { v -> toggle(v) }
            if (!ui.allowed) {
                Note(ui.offLine)
            } else {
                val peerLine = ui.peerLine
                if (peer != com.companionapp.core.LinkPeerState.READY && peerLine != null) {
                    Note(peerLine)
                } else {
                    Text("Destination: ${ui.destination}", modifier = Modifier.padding(top = 8.dp))
                    if (ui.lastFullSuccessAt > 0) {
                        Note("Last full sync: ${fmt.format(Date(ui.lastFullSuccessAt))}")
                    }
                    ui.partialMessage?.let { Note(it) }
                }
            }
            Row(Modifier.padding(top = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                Button(
                    enabled = ui.allowed && ui.canSync && !syncing,
                    onClick = { tap() },
                ) { Text(if (syncing) "Syncing…" else "Sync") }
            }
            inlineError?.let { error ->
                Row(Modifier.padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(error, modifier = Modifier.weight(1f))
                    TextButton(onClick = { inlineError = null }) { Text("Close") }
                }
            }
            if (inlineError == null) {
                ui.lastMessage?.let { Note(it) }
            }
        }
    }
}
