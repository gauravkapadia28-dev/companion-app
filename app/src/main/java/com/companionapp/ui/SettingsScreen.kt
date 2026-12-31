package com.companionapp.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.companionapp.CompanionApp
import com.companionapp.Notifier
import com.companionapp.OutreachAlarm
import com.companionapp.core.PictureSettings
import com.companionapp.core.SettingsText
import kotlinx.coroutines.delay
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private val backupFmt = SimpleDateFormat("d MMM, HH:mm", Locale.getDefault())

/** The saved time of the last backup, as shown on Your data and in Settings. */
fun lastBackupText(app: CompanionApp): String? = app.store.get(KEY_LAST_BACKUP)?.toLongOrNull()?.let { backupFmt.format(Date(it)) }

const val KEY_LAST_BACKUP = "data.last_backup"
const val KEY_LAST_SHARED = "share.last_sent"

/** How many of the phone setup steps are still not in place: battery, on-time alarms, notifications. */
fun phoneSetupStepsLeft(app: CompanionApp): Int {
    val context = app.applicationContext
    return listOf(batteryUnrestricted(context), OutreachAlarm.canExact(context), Notifier.canNotify(context)).count { !it }
}

/**
 * Settings (step 24, flows F24 to F31): a plain list of seven rows (Chat, Messages they start, Looking things
 * up, Pictures, Models and spending, Your data, Developer), each opening its own page, with a warning row at
 * the top only when something needs attention, and the behaviour version and app build at the bottom.
 */
@Composable
fun SettingsScreen(
    app: CompanionApp, onBack: () -> Unit, onChat: () -> Unit, onMessages: () -> Unit,
    onLooking: () -> Unit, onPictures: () -> Unit, onModels: () -> Unit, onData: () -> Unit, onDeveloper: () -> Unit,
    onHelp: () -> Unit = {},
) {
    val version by app.store.changes.collectAsState()
    val s = remember(version) { app.settings() }
    val defaults = app.behaviour.models
    var tick by remember { mutableIntStateOf(0) }
    LaunchedEffect(Unit) { while (true) { delay(2000); tick++ } }
    val stepsLeft = remember(tick) { phoneSetupStepsLeft(app) }
    val cap = s.dailyCapUsd ?: defaults.dailyCapUsd
    val spent = remember(version, tick) { runCatching { app.router.spentToday() }.getOrDefault(0.0) }
    val noZero = remember(version, tick) { runCatching { app.router.privacyWarnings().isNotEmpty() }.getOrDefault(false) }
    val setupIncomplete = s.outreach && stepsLeft > 0 && app.store.get(KEY_PHONE_SETUP_DONE) == null
    val warnings = SettingsText.warnings(noZero, spent >= cap, setupIncomplete)
    val sharedOn = remember(version) { com.companionapp.core.LinkState.allowed(app.store, app.installationGeneration) }
    val picturesOn = remember(version) { PictureSettings.config(s, defaults.images).enabled }
    val picturesToday = remember(version, tick) {
        runCatching { app.engine.imageMaker.sentToday(true) + app.engine.imageMaker.sentToday(false) }.getOrDefault(0)
    }
    val picturesCost = remember(version, tick) {
        val since = app.clock.startOfToday()
        app.store.recentCosts(200).filter { it.job == "image_gen" && it.at >= since }.sumOf { it.costUsd }
    }
    val lastShared = remember(version) { com.companionapp.core.LinkState.result(app.store).lastFullSuccessAt.takeIf { it > 0 }?.let { SimpleDateFormat("d MMM", Locale.getDefault()).format(Date(it)) } }

    Column(Modifier.fillMaxSize()) {
        TopBar("Settings", onBack = onBack) { TextButton(onClick = onHelp) { Text("Help") } }
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = 40.dp)) {
            // Round 4, A1.2: background life needs an explicit enable for this installation generation.
            if (!app.backgroundAllowed()) {
                Card(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
                    Column(Modifier.padding(12.dp)) {
                        Text("Background life", style = MaterialTheme.typography.titleMedium)
                        Note("Messages it starts, memory capture, nightly life and pictures while the app is closed are off until you turn them on. Sending, Suggest and Write still work while the app is open. Keys and chats stay on this phone.")
                        androidx.compose.material3.Button(onClick = { app.enableBackgroundWork() }) { Text("Turn on background life") }
                    }
                }
            }
            warnings.forEachIndexed { i, w ->
                Card(Modifier.fillMaxWidth().padding(vertical = 4.dp).clickable {
                    when {
                        w.startsWith("Phone setup") -> onMessages()
                        else -> onModels()
                    }
                }) {
                    Text(w, modifier = Modifier.padding(12.dp), color = MaterialTheme.colorScheme.error)
                }
            }
            SummaryRow("Chat", SettingsText.chat(s), onClick = onChat)
            SummaryRow("Messages they start", SettingsText.messages(s, stepsLeft), onClick = onMessages)
            SummaryRow("Looking things up", SettingsText.looking(s, app.webVault.hasKey()), onClick = onLooking)
            SummaryRow("Pictures", SettingsText.pictures(picturesOn, picturesToday, picturesCost), onClick = onPictures)
            SummaryRow("Models and spending",
                SettingsText.models(s, defaults.jobs["compose"]?.model.orEmpty()) + " · " + SettingsText.dailySpend(spent, cap),
                onClick = onModels)
            SummaryRow("Your data",
                SettingsText.yourData(lastBackupText(app)) + " · Companion 2 " + SettingsText.link(sharedOn, lastShared).replaceFirstChar { it.lowercaseChar() },
                onClick = onData)
            SummaryRow("Developer", SettingsText.DEVELOPER, onClick = onDeveloper)
            Note("Behaviour version ${app.behaviour.version} · App build ${com.companionapp.BuildConfig.VERSION_NAME}")
        }
    }
}
