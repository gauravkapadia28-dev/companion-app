package com.companionapp.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.companionapp.CompanionApp
import com.companionapp.OutreachAlarm
import com.companionapp.core.Interests
import com.companionapp.core.ModelNames
import com.companionapp.core.Outreach
import com.companionapp.core.PictureSettings
import com.companionapp.core.PressurePattern
import com.companionapp.core.SafetyFloor
import com.companionapp.core.SettingsText
import kotlinx.coroutines.delay
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale


/**
 * Settings > Pictures (round 2, step B6): the one switch that turns picture making on, what pictures cost
 * and how they are made, the stop notice with Turn back on, and today's count. Nothing is generated here.
 */
@Composable
fun PictureSettingsScreen(app: CompanionApp, onBack: () -> Unit) {
    val version by app.store.changes.collectAsState()
    val choices = rememberChoices(app)
    val messages = LocalBottomMessages.current
    val s = remember(version) { app.settings() }
    val base = app.behaviour.models.images
    val cfg = remember(version) { PictureSettings.config(s, base) }
    val on = cfg.enabled
    val maker = app.engine.imageMaker
    val stop = remember(version) { maker.stop() }
    val today = remember(version) { maker.sentToday(true) + maker.sentToday(false) }
    val costToday = remember(version) {
        val since = app.clock.startOfToday()
        app.store.costSinceForJob(since, "image_gen")
    }
    ChoicesScreen("Pictures", onBack = onBack) {
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = 40.dp)) {
            // The stop outlives the switch: it shows even while pictures are off.
            if (stop != null) {
                Card(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
                    Column(Modifier.padding(12.dp)) {
                        Text(maker.stopNotice(stop) ?: "", color = MaterialTheme.colorScheme.error)
                        Button(onClick = {
                            maker.resume()
                            messages.show("Picture making is back on.")
                        }) { Text("Turn back on") }
                    }
                }
            }
            SwitchRow("Requested pictures", on) { v ->
                choices.saveSettings { it.copy(imagesEnabled = v) }
            }
            SwitchRow("Spontaneous pictures of their day", s.spontaneousImagesEnabled ?: on) { v ->
                choices.saveSettings { it.copy(spontaneousImagesEnabled = v) }
            }
            if (on) {
                Note("They can send ${cfg.perDayMin} to ${cfg.perDayMax} pictures a day, and you can ask for one in the chat. Each picture is made twice and you keep one take; about $" + "%.2f".format(cfg.maxUsdPerImage) + " a picture.")
                Note("A picture service may keep what it receives.")
            } else {
                PicturesEnableOffer(
                    onEnable = {
                        choices.saveSettings { it.copy(imagesEnabled = true) }
                        messages.show("Pictures are on.")
                    },
                    perDayMin = cfg.perDayMin,
                    perDayMax = cfg.perDayMax,
                    maxUsdPerImage = cfg.maxUsdPerImage,
                )
            }
            Section("How they're made")
            Note("Two takes each: " + cfg.models.filter { it.isNotBlank() }.joinToString(", then ") { ModelNames.friendly(it) } + ". You keep one.")
            Note("Size ${cfg.resolution ?: "default"}, quality ${cfg.quality ?: "default"}.")
            Note("${cfg.perDayMin} to ${cfg.perDayMax} pictures a day, picked each morning.")
            Section("Spending")
            ChoiceNumberField("Per-picture limit in dollars (0.05 or less)",
                PictureSettings.config(s, base).maxUsdPerImage.toString()) { t ->
                t.trim().toDoubleOrNull()?.takeIf { it.isFinite() }?.let { v ->
                    choices.saveSettings { it.copy(imagesMaxUsdPerImage = v.coerceIn(0.005, 0.05)) }
                }
            }
            Note("The hard limit is $0.05 a picture; this can only make it lower.")
            Text("Today: $today pictures · $" + "%.2f".format(costToday), style = MaterialTheme.typography.titleMedium)
            if (today == 0) Note("No pictures made today.")
            Note("Each picture counts towards today's cap like any other call.")
        }
    }
}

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
            SwitchRow("Link previews in Chat", s.linkPreviews) { v ->
                choices.saveSettings { it.copy(linkPreviews = v) }
            }
            Note("Off shows a tappable host chip so links never load automatically.")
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
            Section("Reply context")
            SwitchRow("Use only the right details in each reply", s.selectiveContext) { v ->
                choices.saveSettings { it.copy(selectiveContext = v) }
            }
            Note("On keeps identity, voice and relationship always in view and picks the profile facts that fit the moment (with a small decision model when the choice is unclear). Off sends the whole profile every time.")
            Section("Guilt-trip scan")
            Note("Any sentence in a reply that matches a pattern is removed before it is sent. The compiled safety floor is always on and cannot be removed by a setting or behaviour update; the other patterns can be disabled, added to, or removed.")
            SwitchRow("Scan the editable patterns", s.pressureScanEnabled) { v ->
                choices.saveSettings { it.copy(pressureScanEnabled = v) }
            }
            Note("With this off, only the compiled safety floor is scanned.")
            Text("Always on (compiled safety floor)", style = MaterialTheme.typography.labelLarge)
            SafetyFloor.PRESSURE_PATTERNS.forEach { Note(it) }
            Text("Behaviour patterns from this release", style = MaterialTheme.typography.labelLarge,
                modifier = Modifier.padding(top = 8.dp))
            SafetyFloor.editablePressure(b.voice).forEach { pattern ->
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text(pattern, style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
                    TextButton(onClick = {
                        val off = pattern in s.pressureDisabledPatterns
                        choices.saveSettings {
                            it.copy(pressureDisabledPatterns = if (off) it.pressureDisabledPatterns - pattern
                                else (it.pressureDisabledPatterns + pattern).distinct())
                        }
                    }) { Text(if (pattern in s.pressureDisabledPatterns) "Enable" else "Disable") }
                }
            }
            Text("Your patterns", style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(top = 8.dp))
            s.pressureUserPatterns.forEach { pattern ->
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(pattern, style = MaterialTheme.typography.bodySmall)
                        PressurePattern.problem(pattern)?.let { why -> Note("Saved but not scanned: $why") }
                    }
                    TextButton(onClick = {
                        choices.saveSettings { it.copy(pressureUserPatterns = it.pressureUserPatterns - pattern) }
                    }) { Text("Remove") }
                }
            }
            if (s.pressureUserPatterns.isEmpty()) Note("None added.")
            var newPattern by remember { mutableStateOf("") }
            var asRegex by remember { mutableStateOf(false) }
            var patternProblem by remember { mutableStateOf<String?>(null) }
            OutlinedTextField(value = newPattern, onValueChange = { newPattern = it; patternProblem = null },
                label = { Text("Add a phrase or pattern") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            Row(verticalAlignment = Alignment.CenterVertically) {
                FilterChip(selected = !asRegex, onClick = { asRegex = false; patternProblem = null }, label = { Text("Plain phrase") })
                FilterChip(selected = asRegex, onClick = { asRegex = true; patternProblem = null },
                    label = { Text("Regular expression") }, modifier = Modifier.padding(start = 8.dp))
            }
            patternProblem?.let { Note(it) }
            TextButton(enabled = newPattern.isNotBlank(), onClick = {
                val typed = newPattern.trim()
                val p = if (asRegex) typed else PressurePattern.literal(typed)
                val problem = PressurePattern.problem(p)
                if (problem != null) {
                    patternProblem = problem
                } else if (p.isNotEmpty() && p !in s.pressureUserPatterns) {
                    choices.saveSettings { it.copy(pressureUserPatterns = (it.pressureUserPatterns + p).distinct()) }
                    newPattern = ""
                    patternProblem = null
                }
            }) { Text("Add pattern") }
            Note("Plain phrases are added as literal text matched against a sentence, ignoring case. Existing saved patterns are kept exactly as they were, and any that can't be scanned are marked above. The card's own Words they never use list stays add-only on How they text.")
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
            val bgAllowed = remember(version, tick) { app.backgroundAllowed() }
            SwitchRow("Background work", bgAllowed) { v ->
                if (v) app.enableBackgroundWork() else app.disableBackgroundWork()
                tick++
            }
            Note("When on, messages they start, memory capture, nightly life and spontaneous pictures may run while Companion is closed (within your daily cap). Turning this off stops scheduled calls immediately.")
            val lastDelivery = remember(version, tick) { app.store.get(Outreach.KEY_LAST)?.split("|") }
            Note(lastDelivery?.let { p ->
                "Last delivery check: " + (p.getOrNull(0)?.toLongOrNull()?.let { SimpleDateFormat("d MMM HH:mm", Locale.getDefault()).format(Date(it)) } ?: "?") + ", " + p.drop(1).joinToString(", ")
            } ?: "Last delivery check: not yet")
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
    val latestText by rememberUpdatedState(text)
    val latestInitial by rememberUpdatedState(initial)
    val latestCommit by rememberUpdatedState(onCommit)
    DisposableEffect(Unit) { onDispose { if (latestText != latestInitial) latestCommit(latestText) } }
    Column(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
        OutlinedTextField(
            value = text, onValueChange = { text = it; saved = false },
            label = { Text(label) }, minLines = minLines,
            modifier = Modifier.fillMaxWidth(),
        )
        if (text != initial) {
            TextButton(onClick = { onCommit(text); saved = true }) { Text("Save") }
        }
        if (saved) Note("Saved")
    }
}

/** Looking things up (step 24, flow F27), Choices: the web switch, the limits, the DeepSeek key and What they found. */
@Composable
fun LookingThingsUpScreen(app: CompanionApp, onBack: () -> Unit, onMessage: (Long) -> Unit = {}) {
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
            SwitchRow("Strict search blocklist", s.strictScoutBlocklist) { v ->
                choices.saveSettings { it.copy(strictScoutBlocklist = v) }
            }
            Note("Off allows ordinary hobby nouns while still strictly blocking your name, identifiers, Never search words and forgotten items. On blocks personal terms strictly.")
            Section("Excluded interests")
            val excludedInterests = remember(version) { Interests.of(app.engine.character()).filter { it.excluded } }
            if (excludedInterests.isEmpty()) {
                Note("None.")
            } else {
                excludedInterests.forEach { item ->
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text(item.text, modifier = Modifier.weight(1f))
                        TextButton(onClick = {
                            val before = app.engine.character()
                            Interests.setExcluded(before, item.id, excluded = false, now = app.clock.now())
                                ?.let { after -> app.engine.evolution.saveInterests(before, after) }
                        }) { Text("Allow again") }
                    }
                }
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
                KeyField(if (hasKey) "Replace DeepSeek key" else "DeepSeek key", keyField, { keyField = it.trim() }, hint = "sk-\u2026")
                if (keyField.isNotBlank() && keyField.trim().length <= 10) {
                    Note("Paste the full key (more than 10 characters).")
                }
                Row {
                    OutlinedButton(enabled = keyField.trim().length > 10, onClick = { saveKey() }) { Text("Save key") }
                    if (replacing) TextButton(onClick = { replacing = false; keyField = "" }) { Text("Cancel") }
                }
            }

            Section("What they found")
            FoundThings(app, finds, onMessage)
        }
    }
}
