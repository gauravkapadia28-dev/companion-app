package com.companionapp.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.companionapp.CompanionApp
import com.companionapp.OutreachAlarm
import com.companionapp.core.SettingsText
import kotlinx.coroutines.delay
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private val stampFmt = SimpleDateFormat("d MMM HH:mm", Locale.getDefault())

/** Chat (step 24, F24 to F31 pages), a Choices screen: Show Seen, pace replies like a person, typing slips and speed. */
@Composable
fun ChatSettingsScreen(app: CompanionApp, onBack: () -> Unit) {
    val version by app.store.changes.collectAsState()
    val choices = rememberChoices(app)
    val s = remember(version) { app.settings() }
    val b = app.behaviour
    ChoicesScreen("Chat", onBack = onBack) {
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = 40.dp)) {
            SwitchRow("Show \"Seen\" under your messages", s.readReceipts) { v ->
                choices.saveSettings { it.copy(readReceipts = v) }
            }
            SwitchRow("Pace replies like a person", s.pacing) { v ->
                choices.saveSettings { it.copy(pacing = v) }
            }
            Note("Switching this off overrides their pace: replies come at once, which is useful for testing.")
            ChoiceNumberField("Typing slips: one in this many messages (0 is off)",
                (s.slipOneIn ?: b.voice.slips.oneInMessages).toString()) { t ->
                t.trim().toDoubleOrNull()?.takeIf { it.isFinite() && it >= 0 }?.let { v ->
                    choices.saveSettings { it.copy(slipOneIn = v) }
                }
            }
            Note("A slip is a small typo now and then, like a real texter's. 0 turns slips off.")
            ChoiceNumberField("Typing speed, words a minute", (s.wordsPerMinute ?: b.timing.wordsPerMinute).toString()) { t ->
                t.trim().toDoubleOrNull()?.takeIf { it.isFinite() && it in 5.0..200.0 }?.let { v ->
                    choices.saveSettings { it.copy(wordsPerMinute = v) }
                }
            }
            Note("How fast the typing dots turn into a message.")
        }
    }
}

/** Messages they start (step 24, F24 to F31 pages), Choices: the app's limits, quiet hours, phone setup and notifications. */
@Composable
fun MessagesStartSettingsScreen(app: CompanionApp, onBack: () -> Unit, onPhone: () -> Unit) {
    val version by app.store.changes.collectAsState()
    val choices = rememberChoices(app)
    val s = remember(version) { app.settings() }
    val context = LocalContext.current
    var tick by remember { mutableIntStateOf(0) }
    LaunchedEffect(Unit) { while (true) { delay(2000); tick++ } }
    val stepsLeft = remember(tick) { phoneSetupStepsLeft(app) }
    val canNotify = remember(tick) { com.companionapp.Notifier.canNotify(context) }
    ChoicesScreen("Messages they start", onBack = onBack) {
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = 40.dp)) {
            Note("How often they like to text first is theirs, set on How they text. This page sets the app's limits: the cap and quiet hours below.")
            SwitchRow("Let them text you first now and then", s.outreach) { v ->
                choices.saveSettings { it.copy(outreach = v) }
                OutreachAlarm.schedule(app)
            }
            Note("They plan what they might bring up each night and again at midday, write those messages ahead, and send them when their day allows. Two in a row unanswered pause them until you reply.")
            TimeField("Quiet hours from", s.quietStart) { v -> choices.saveSettings { it.copy(quietStart = v) } }
            TimeField("Quiet hours until", s.quietEnd) { v -> choices.saveSettings { it.copy(quietEnd = v) } }
            Note("Nothing they send first arrives between these times.")
            ChoiceNumberField("At most this many a day", (s.openingsPerDay ?: app.behaviour.outreach.perDay).toString()) { t ->
                t.trim().toIntOrNull()?.coerceIn(0, 10)?.let { v ->
                    choices.saveSettings { it.copy(openingsPerDay = v) }
                    OutreachAlarm.schedule(app)
                }
            }
            Section("Phone setup")
            SummaryRow("Phone setup", SettingsText.phoneSetup(stepsLeft), onClick = onPhone)
            Note("The one-time setup that lets their messages arrive on time with the app closed.")
            Section("Notifications")
            OutlinedButton(onClick = { openAppNotificationSettings(context) }) { Text("Notification settings") }
            Note(if (canNotify) "Notifications are on." else "Notifications are off, so their messages wait silently in the chat.")
        }
    }
}

/** A multiline choices field: saves when the person leaves it and shows a small Saved under it. */
@Composable
private fun ChoiceTextField(label: String, initial: String, minLines: Int = 1, onCommit: (String) -> Unit) {
    var text by remember(initial) { mutableStateOf(initial) }
    var saved by remember(initial) { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
        OutlinedTextField(
            value = text, onValueChange = { text = it; saved = false },
            label = { Text(label) }, minLines = minLines,
            modifier = Modifier.fillMaxWidth().onFocusChanged { state ->
                if (!state.isFocused && text != initial) {
                    onCommit(text)
                    saved = true
                }
            },
        )
        if (saved) Note("Saved")
    }
}

/** Looking things up (step 24, flow F27), Choices: the web switch, the limits, the DeepSeek key and What they found. */
@Composable
fun LookingThingsUpScreen(app: CompanionApp, onBack: () -> Unit) {
    val version by app.store.changes.collectAsState()
    val choices = rememberChoices(app)
    val messages = LocalBottomMessages.current
    val s = remember(version) { app.settings() }
    val hasKey = remember(version) { app.webVault.hasKey() }
    var keyField by remember { mutableStateOf("") }
    var replacing by remember { mutableStateOf(false) }
    val scout = app.engine.scout
    val finds = remember(version) { scout.finds() }
    fun saveKey() {
        val key = keyField.trim()
        if (key.length <= 10) return
        app.webVault.set(key)
        keyField = ""
        replacing = false
        messages.show("Key saved")
    }
    ChoicesScreen("Looking things up", onBack = onBack) {
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = 40.dp)) {
            Note("Every couple of days they look up a few things about their own interests through DeepSeek Search, open one page per search to check it's real, and keep what they read in their own words. Searches come only from their interests and their own life, never from your chats; anything naming you, your city or the people and places in their memory of you is held back on the phone.")
            if (!hasKey) Note("Add a DeepSeek key to let them look things up.")
            SwitchRow("Let them look things up", s.web && hasKey, enabled = hasKey) { v ->
                choices.saveSettings { it.copy(web = v) }
            }
            SwitchRow("Allow their city in searches", s.allowCityInSearch, enabled = hasKey) { v ->
                choices.saveSettings { it.copy(allowCityInSearch = v) }
            }
            Note("For local events.")
            ChoiceNumberField("Searches and page reads a day", (s.webRequestsPerDay ?: app.behaviour.scout.requestsPerDay).toString()) { t ->
                t.trim().toIntOrNull()?.coerceIn(0, 100)?.let { v -> choices.saveSettings { it.copy(webRequestsPerDay = v) } }
            }
            ChoiceTextField("Never search for (one word or name per line)", s.neverSearch, minLines = 3) { v ->
                choices.saveSettings { it.copy(neverSearch = v) }
            }

            Section("DeepSeek key")
            Note("For Looking things up only: the key finds pages about their own interests and checks one per search.")
            if (hasKey && !replacing) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Saved, ends in \u2026" + (app.webVault.get()?.takeLast(4) ?: ""), modifier = Modifier.weight(1f))
                    TextButton(onClick = { replacing = true }) { Text("Replace") }
                    TextButton(onClick = {
                        app.webVault.set(null)
                        messages.show("Key removed")
                    }) { Text("Remove") }
                }
            } else {
                Field(if (hasKey) "Replace DeepSeek key" else "DeepSeek key", keyField, { keyField = it.trim() }, hint = "sk-\u2026")
                Row {
                    OutlinedButton(enabled = keyField.trim().length > 10, onClick = { saveKey() }) { Text("Save key") }
                    if (replacing) TextButton(onClick = { replacing = false; keyField = "" }) { Text("Cancel") }
                }
            }

            Section("What they found")
            if (finds.isEmpty()) Note("Nothing yet. When they look something up, what they found and kept appears here.")
            finds.take(20).forEach { f ->
                Row(Modifier.fillMaxWidth()) {
                    Column(Modifier.weight(1f)) {
                        Note(stampFmt.format(Date(f.foundAt)) + "  " + f.topic.ifBlank { f.title } + (if (f.sharedAt != null) "  (sent to you)" else ""))
                        Note("  ${f.gist}  ${f.site}")
                    }
                    TextButton(onClick = {
                        scout.deleteFind(f.id)
                        messages.show("Forgotten", "Undo") { scout.saveFind(f) }
                    }) { Text("Forget") }
                }
            }
        }
    }
}
