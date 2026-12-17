package com.companionapp.ui

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.unit.dp
import com.companionapp.CompanionApp
import com.companionapp.core.EditStyle
import com.companionapp.core.ShareContract
import com.companionapp.core.wakeAfterCapRaise
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private val stamp = SimpleDateFormat("d MMM HH:mm", Locale.getDefault())

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun SettingsScreen(app: CompanionApp, onBack: () -> Unit, onPhone: () -> Unit, onData: () -> Unit = {}, onTesting: () -> Unit = {}, onShare: () -> Unit = {},
                   focus: String? = null) {
    val version by app.store.changes.collectAsState()
    val scope = rememberCoroutineScope()
    val messages = LocalBottomMessages.current
    val scroll = rememberScrollState()
    val capFocus = remember { FocusRequester() }
    val capView = remember { BringIntoViewRequester() }
    // Opened from the cap notice (F9): the daily cap field is brought into view and focused.
    LaunchedEffect(focus) {
        if (focus == "cap") {
            delay(250)
            runCatching { capView.bringIntoView() }
            runCatching { capFocus.requestFocus() }
        }
    }
    var s by remember { mutableStateOf(app.settings()) }
    val defaults = app.behaviour.models
    val trial = defaults.replyTrialModels
    var replyModel by remember { mutableStateOf(s.replyModel ?: defaults.jobs["compose"]?.model.orEmpty()) }
    var readModel by remember { mutableStateOf(s.readModel ?: defaults.jobs["read"]?.model.orEmpty()) }
    var cap by remember { mutableStateOf((s.dailyCapUsd ?: defaults.dailyCapUsd).toString()) }
    var slip by remember { mutableStateOf((s.slipOneIn ?: app.behaviour.voice.slips.oneInMessages).toString()) }
    var wpm by remember { mutableStateOf((s.wordsPerMinute ?: app.behaviour.timing.wordsPerMinute).toString()) }
    var quietStart by remember { mutableStateOf(s.quietStart) }
    var quietEnd by remember { mutableStateOf(s.quietEnd) }
    var perDay by remember { mutableStateOf((s.openingsPerDay ?: app.behaviour.outreach.perDay).toString()) }
    var mildHours by remember { mutableStateOf((s.frictionMildHours ?: app.behaviour.life.friction.mildHours).toString()) }
    var maxHours by remember { mutableStateOf((s.frictionMaxHours ?: app.behaviour.life.friction.maxHours).toString()) }
    var afterglowHours by remember { mutableStateOf((s.frictionAfterglowHours ?: app.behaviour.life.friction.afterglowHours).toString()) }
    var bigPerYear by remember { mutableStateOf((s.bigChangesPerYear ?: app.behaviour.evolution.bigPerYear).toString()) }
    var newKey by remember { mutableStateOf("") }
    var newWebKey by remember { mutableStateOf("") }
    var webPerDay by remember { mutableStateOf((s.webRequestsPerDay ?: app.behaviour.scout.requestsPerDay).toString()) }
    var neverSearch by remember { mutableStateOf(s.neverSearch) }
    var saved by remember { mutableStateOf<String?>(null) }
    var checks by remember { mutableStateOf<List<String>>(emptyList()) }
    var compareText by remember { mutableStateOf("") }
    var compare by remember { mutableStateOf<List<Pair<String, String>>>(emptyList()) }
    var comparing by remember { mutableStateOf(false) }
    var newGithub by remember { mutableStateOf("") }
    var syncRepo by remember { mutableStateOf(s.syncRepo) }
    var updateSource by remember { mutableStateOf(s.updateSource) }
    var updateServer by remember { mutableStateOf(s.updateServer) }
    var showJobs by remember { mutableStateOf(false) }
    var jobModels by remember { mutableStateOf(s.jobModels) }
    var cycles by remember { mutableStateOf(s.cycleModels.mapValues { it.value.joinToString(", ") }) }
    val pinnedReply = s.replyModel ?: defaults.jobs["compose"]?.model.orEmpty()

    Column(Modifier.fillMaxSize()) {
        TopBar("Settings", onBack = onBack) {
            Button(onClick = {
                // The reply model is pinned: a new one needs a replay of the test conversations first.
                val wanted = replyModel.trim().ifBlank { defaults.jobs["compose"]?.model.orEmpty() }
                val tested = wanted == pinnedReply || com.companionapp.core.ReplayRunner(app.engine).runs()
                    .any { it.model == wanted && app.clock.now() - it.at < 7 * 86_400_000L }
                if (!tested) replyModel = pinnedReply
                s = s.copy(
                    replyModel = if (tested) replyModel.trim().ifBlank { null } else s.replyModel,
                    jobModels = jobModels.filterValues { it.isNotBlank() }.mapValues { it.value.trim() },
                    cycleModels = cycles.mapValues { (_, v) -> v.split(',', '\n').map { it.trim() }.filter { it.isNotEmpty() } }
                        .filterValues { it.size >= 2 },
                    syncRepo = syncRepo.trim().ifBlank { s.syncRepo },
                    updateSource = updateSource,
                    updateServer = updateServer.trim(),
                    readModel = readModel.trim().ifBlank { null },
                    // A cap that isn't a positive number would mean no cap at all, so it keeps the last good one.
                    dailyCapUsd = cap.trim().toDoubleOrNull()?.takeIf { it.isFinite() && it > 0 }?.coerceAtMost(50.0) ?: s.dailyCapUsd,
                    slipOneIn = slip.trim().toDoubleOrNull()?.takeIf { it.isFinite() && it >= 0 } ?: s.slipOneIn,
                    wordsPerMinute = wpm.trim().toDoubleOrNull()?.takeIf { it.isFinite() && it in 5.0..200.0 } ?: s.wordsPerMinute,
                    bigChangesPerYear = bigPerYear.trim().toDoubleOrNull()?.takeIf { it.isFinite() }?.coerceIn(0.0, 12.0) ?: s.bigChangesPerYear,
                    quietStart = quietStart.trim().takeIf { hhmmOk(it) } ?: s.quietStart,
                    quietEnd = quietEnd.trim().takeIf { hhmmOk(it) } ?: s.quietEnd,
                    openingsPerDay = perDay.trim().toIntOrNull()?.coerceIn(0, 10),
                    webRequestsPerDay = webPerDay.trim().toIntOrNull()?.coerceIn(0, 100),
                    neverSearch = neverSearch,
                    frictionMildHours = mildHours.trim().toDoubleOrNull()?.takeIf { it.isFinite() }?.coerceIn(1.0, 24.0),
                    frictionMaxHours = maxHours.trim().toDoubleOrNull()?.takeIf { it.isFinite() }?.coerceIn(6.0, 72.0),
                    frictionAfterglowHours = afterglowHours.trim().toDoubleOrNull()?.takeIf { it.isFinite() }?.coerceIn(0.0, 12.0),
                )
                app.saveSettings(s)
                // Raising the cap lets a reply the cap held back go out now, without waiting for midnight.
                app.engine.wakeAfterCapRaise(s.dailyCapUsd ?: defaults.dailyCapUsd)?.let { app.scheduler.schedule(it) }
                com.companionapp.OutreachAlarm.schedule(app)
                if (newKey.length > 10) { app.vault.set(newKey); newKey = "" }
                if (newWebKey.length > 10) { app.webVault.set(newWebKey); newWebKey = "" }
                if (newGithub.length > 10) { app.githubVault.set(newGithub); newGithub = "" }
                saved = if (tested) "Saved" else "Saved, but the reply model stays $pinnedReply until $wanted passes the test conversations (Testing)."
            }) { Text("Save") }
        }
        Column(Modifier.verticalScroll(scroll).padding(horizontal = 16.dp).padding(bottom = 40.dp)) {
            saved?.let { Note(it) }
            Row {
                OutlinedButton(onClick = onData, modifier = Modifier.padding(end = 8.dp)) { Text("You and your data") }
                OutlinedButton(onClick = onTesting) { Text("Testing") }
            }
            // Takes effect at once, without Save, so turning sharing off can't wait on the rest of the form.
            SwitchRow("Share my companion with ${ShareContract.APP_NAME}", s.intimacyModule) { on ->
                val before = app.settings()
                s = s.copy(intimacyModule = on)
                app.saveSettings(before.copy(intimacyModule = on))
                messages.show("Saved", "Undo") {
                    app.saveSettings(before)
                    s = before
                }
            }
            if (s.intimacyModule) {
                OutlinedButton(onClick = onShare, modifier = Modifier.padding(end = 8.dp)) { Text("Send or update in ${ShareContract.APP_NAME}") }
            }
            val warnings = remember(version) { app.router.privacyWarnings() }
            if (warnings.isNotEmpty()) Note("No provider that keeps nothing was left for ${warnings.joinToString(", ")} in the last week, " +
                "so those calls fell through to the next model. Pick another model for the jobs that use them.")

            Section("Reply model")
            Note("Try both for a while, then keep the voice you like. Every call asks for zero-retention providers only. " +
                "A new reply model only takes over after it passes the test conversations under Testing.")
            ChipGroup {
                trial.forEach { m ->
                    FilterChip(selected = replyModel == m, onClick = { replyModel = m }, label = { Text(m.substringAfter('/')) })
                }
            }
            Field("Reply model (OpenRouter id)", replyModel, { replyModel = it })
            Field("Model that reads your messages", readModel, { readModel = it })
            OutlinedButton(onClick = { showJobs = !showJobs }) { Text(if (showJobs) "Hide the model for every job" else "Show the model for every job") }
            if (showJobs) {
                Note("Leave a box empty to use the behaviour layer's choice. To take turns, list two or more models separated by commas; " +
                    "each falls back to the job's own models if it fails. The reply model never takes turns.")
                Row {
                    listOf("day" to "Turns each day", "call" to "Turns each call").forEach { (v, label) ->
                        FilterChip(selected = s.cycleEach == v, onClick = { s = s.copy(cycleEach = v) }, label = { Text(label) },
                            modifier = Modifier.padding(end = 8.dp))
                    }
                }
                defaults.jobs.filterKeys { it != "compose" && it != "read" }.toSortedMap().forEach { (job, cfg) ->
                    val chain = (listOfNotNull(cfg.model, cfg.fallback) + cfg.fallbacks).joinToString(" → ") { it.substringAfter('/') }
                    Text(job, style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(top = 8.dp))
                    Note(chain)
                    Field("Model", jobModels[job].orEmpty(), { v -> jobModels = jobModels + (job to v) })
                    if (job != "embed") Field("Take turns between", cycles[job].orEmpty(), { v -> cycles = cycles + (job to v) })
                }
            }
            OutlinedButton(onClick = {
                checks = listOf("Checking…")
                scope.launch {
                    val models = (trial + replyModel + readModel).filter { it.isNotBlank() }.distinct()
                    checks = models.map { m -> async { m to app.router.ping(m) } }.awaitAll().map { (m, r) ->
                        r.fold({ "$m: ok via ${it.provider ?: "?"} in ${it.latencyMs} ms" }, { "$m: ${it.message}" })
                    }
                }
            }) { Text("Check these models") }
            checks.forEach { Note(it) }

            Section("Compare replies")
            Note("Type a message to see how each trial model would answer it. Nothing is sent to the chat.")
            Field("Message", compareText, { compareText = it })
            OutlinedButton(enabled = compareText.isNotBlank() && !comparing, onClick = {
                comparing = true
                scope.launch {
                    compare = trial.map { m ->
                        async { m to runCatching { app.engine.preview(compareText, m).joinToString("\n") }.getOrElse { "Failed: ${it.message}" } }
                    }.awaitAll()
                    comparing = false
                }
            }) { Text(if (comparing) "Writing…" else "Compare") }
            compare.forEach { (m, text) ->
                Card(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
                    Column(Modifier.padding(12.dp)) {
                        Text(m.substringAfter('/'), style = MaterialTheme.typography.labelMedium)
                        Text(text)
                    }
                }
            }

            Section("Feel")
            Text("Edits teach its style", style = MaterialTheme.typography.labelLarge)
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                EditStyle.values().forEach { strength ->
                    FilterChip(selected = s.editsTeachStyle == strength, onClick = { s = s.copy(editsTeachStyle = strength) },
                        label = { Text(strength.label) })
                }
            }
            SwitchRow("Show \"Seen\" under your messages", s.readReceipts) { s = s.copy(readReceipts = it) }
            SwitchRow("Pace replies like a person (off answers at once, for testing)", s.pacing) { s = s.copy(pacing = it) }
            Field("Typing slips: one in this many messages (0 is off)", slip, { slip = it })
            Field("Typing speed, words a minute", wpm, { wpm = it })
            SwitchRow("Let it get a little hurt when something you say gives it a reason (it fades, or you talk it through)", s.friction) {
                s = s.copy(friction = it)
            }
            Field("Mild hurt fades after (hours)", mildHours, { mildHours = it })
            Field("Longest any hurt lasts (hours)", maxHours, { maxHours = it })
            Field("Afterglow after making up (hours)", afterglowHours, { afterglowHours = it })

            Section("Memory")
            Note("How often it asks again about things. Minor details are always re-asked more than big ones.")
            Row {
                listOf("Less" to 0.5, "Normal" to 1.0, "More" to 2.0).forEach { (label, v) ->
                    FilterChip(selected = s.reaskScale == v, onClick = { s = s.copy(reaskScale = v) }, label = { Text(label) },
                        modifier = Modifier.padding(end = 8.dp))
                }
            }
            SwitchRow("Let it occasionally forget something bigger", s.forgetBigThings) { s = s.copy(forgetBigThings = it) }
            SwitchRow("Never forget things that would hurt to forget (allergies, a loss, health)", s.protectSensitiveMemories) {
                s = s.copy(protectSensitiveMemories = it)
            }
            val last = remember(version) { app.store.get(com.companionapp.NightlyWorker.LAST_NIGHTLY) }
            last?.split("|")?.let { p ->
                Note("Last nightly pass: ${p.getOrNull(0)?.toLongOrNull()?.let { stamp.format(Date(it)) } ?: "?"}, " +
                    "${p.getOrNull(1) ?: 0} summaries, ${p.getOrNull(2) ?: 0} tidy-ups" +
                    (p.getOrNull(3)?.takeIf { it.isNotBlank() }?.let { ". Problems: $it" } ?: ""))
            }
            var running by remember { mutableStateOf<String?>(null) }
            OutlinedButton(enabled = running != "Running…", onClick = {
                running = "Running…"
                scope.launch {
                    val r = app.engine.memory.nightly()
                    com.companionapp.runLife(app)
                    app.memoryScheduler.schedule()
                    val life = app.store.get(com.companionapp.core.LifeEngine.KEY_LAST)?.split("|")
                    running = "Captured ${r.capture.added} new, updated ${r.capture.updated}; ${r.summaries} summaries; " +
                        "${r.curated} tidy-ups" + (if (r.errors.isNotEmpty()) ". Problems: ${r.errors.joinToString("; ")}" else "") +
                        ". Its life: " + (life?.getOrNull(1)?.ifBlank { null } ?: "nothing new") +
                        (life?.getOrNull(2)?.takeIf { it.isNotBlank() }?.let { ". Problems: $it" } ?: "")
                }
            }) { Text("Run the nightly pass now") }
            running?.let { Note(it) }

            Section("Texting first")
            Note("It plans what it might bring up each night and again at midday, writes those messages ahead, and sends them when its day allows. " +
                "Long-press one of them to see why it wrote. It stops after two in a row go unanswered, until you reply.")
            SwitchRow("Let it text you first now and then", s.outreach) { s = s.copy(outreach = it) }
            Field("Quiet hours start (24-hour, e.g. 23:00)", quietStart, { quietStart = it })
            Field("Quiet hours end", quietEnd, { quietEnd = it })
            Field("At most this many a day", perDay, { perDay = it })
            OutlinedButton(onClick = onPhone) { Text("Phone setup") }
            val lastPlan = remember(version) { app.store.get(com.companionapp.OutreachAlarm.KEY_LAST_PLAN)?.split("|") }
            lastPlan?.let { p ->
                Note("Last plan: ${p.getOrNull(0)?.toLongOrNull()?.let { stamp.format(Date(it)) } ?: "?"} (${p.getOrNull(1)}): ${p.getOrNull(2)}")
            }
            val lastSend = remember(version) { app.store.get(com.companionapp.core.Outreach.KEY_LAST)?.split("|") }
            lastSend?.let { p ->
                Note("Last delivery check: ${p.getOrNull(0)?.toLongOrNull()?.let { stamp.format(Date(it)) } ?: "?"}, ${p.drop(1).joinToString(", ")}")
            }
            var planning by remember { mutableStateOf<String?>(null) }
            OutlinedButton(enabled = planning != "Planning…", onClick = {
                planning = "Planning…"
                scope.launch { planning = com.companionapp.runOutreachPlan(app, midday = false) }
            }) { Text("Plan today's now") }
            planning?.let { Note(it) }
            var peek by remember { mutableStateOf(false) }
            OutlinedButton(onClick = { peek = !peek }) { Text(if (peek) "Hide what's planned" else "Show what's planned (spoils the surprise)") }
            if (peek) {
                val recent = remember(version) { app.engine.outreach.openings().takeLast(12).reversed() }
                if (recent.isEmpty()) Note("Nothing planned yet.")
                recent.forEach { o ->
                    Note("${stamp.format(Date(o.sentAt ?: o.sendAt))}  ${o.status}  ${o.topic}" +
                        (if (o.note.isNotBlank()) " (${o.note})" else "") + "\n  why: ${o.why}")
                }
            }

            Section("Web")
            Note("Every couple of days it looks up a few things about its own interests through DeepSeek Search, opens one page per search " +
                "to check it's real, and keeps what it read in its own words. Searches come only from its interests and its own life, never " +
                "from your chats, and anything naming you, your city or the people and places in its memory of you is held back on the phone. " +
                "It can only send you links it actually found. Links and photos you send are read from the phone itself, not searched.")
            SwitchRow("Let it look things up", s.web) { s = s.copy(web = it) }
            SwitchRow("Allow its city in searches (for local events)", s.allowCityInSearch) { s = s.copy(allowCityInSearch = it) }
            Field("Searches and page reads a day, at most", webPerDay, { webPerDay = it })
            Field("Never search for (one word or name per line)", neverSearch, { neverSearch = it }, minLines = 3)
            Note(if (app.webVault.hasKey()) "A DeepSeek key is saved on this phone." else "No DeepSeek key yet, so it doesn't search.")
            Field(if (app.webVault.hasKey()) "Replace DeepSeek key" else "DeepSeek key", newWebKey, { newWebKey = it.trim() }, hint = "sk-…")
            val lastScout = remember(version) { app.store.get(com.companionapp.core.Scout.KEY_LAST)?.split("|", limit = 2) }
            lastScout?.let { p -> Note("Last look: ${p.getOrNull(0)?.toLongOrNull()?.let { stamp.format(Date(it)) } ?: "?"}, ${p.getOrNull(1)}") }
            var scouting by remember { mutableStateOf<String?>(null) }
            OutlinedButton(enabled = scouting != "Looking…", onClick = {
                scouting = "Looking…"
                scope.launch { scouting = com.companionapp.runScout(app, force = true) }
            }) { Text("Look now") }
            scouting?.let { Note(it) }
            val finds = remember(version) { app.engine.scout.finds() }
            if (finds.isNotEmpty()) Note("What it came across (tap Forget to drop one):")
            finds.take(20).forEach { f ->
                Row(Modifier.fillMaxWidth()) {
                    Column(Modifier.weight(1f)) {
                        Note("${stamp.format(Date(f.foundAt))}  ${f.topic.ifBlank { f.title }}" + (if (f.sharedAt != null) "  (sent to you)" else ""))
                        Note("  ${f.gist}  ${f.site}")
                    }
                    androidx.compose.material3.TextButton(onClick = { app.engine.scout.deleteFind(f.id) }) { Text("Forget") }
                }
            }

            Section("Change over time")
            Note("Closeness grows from your conversations, it keeps inside jokes and rituals, and once a week its life is reviewed the way " +
                "time changes a person. Big changes wait for your yes in the studio under Shape and grow; every change can be undone there.")
            SwitchRow("Let it change over time", s.evolution) { s = s.copy(evolution = it) }
            Text("How fast you can get close", style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(top = 8.dp))
            Row {
                val closeness = s.maxDailyCloseness ?: app.behaviour.evolution.maxDailyGain
                listOf("Slow" to 0.006, "Normal" to 0.012, "Fast" to 0.024).forEach { (label, v) ->
                    FilterChip(selected = kotlin.math.abs(closeness - v) < 0.0005, onClick = { s = s.copy(maxDailyCloseness = v) },
                        label = { Text(label) }, modifier = Modifier.padding(end = 8.dp))
                }
            }
            SwitchRow("Apply small drifts by themselves", s.autoApplySmall) { s = s.copy(autoApplySmall = it) }
            SwitchRow("Allow a breakup of its own relationship", s.allowBreakup) { s = s.copy(allowBreakup = it) }
            SwitchRow("Allow a permanent move to another city", s.allowMove) { s = s.copy(allowMove = it) }
            Field("Big changes in its life, roughly per year", bigPerYear, { bigPerYear = it },
                hint = "1 is about a job change every few years plus the odd move or family event; 0 means none")

            Section("Spending")
            val spent = remember(version) { app.router.spentToday() }
            Note("Today: $" + "%.4f".format(spent) + " of a $" + cap + " cap. When it reaches the cap, it stops calling models until midnight.")
            Column(Modifier.bringIntoViewRequester(capView)) {
                OutlinedTextField(
                    value = cap, onValueChange = { cap = it },
                    label = { Text("Daily cap in dollars") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp).focusRequester(capFocus),
                )
            }
            val costs = remember(version) { app.store.recentCosts(40) }
            costs.forEach { c ->
                Note("${stamp.format(Date(c.at))}  ${c.job}  ${c.model.substringAfter('/')}  ${c.provider ?: ""}  " +
                    "${c.promptTokens}+${c.completionTokens} tok  $" + "%.5f".format(c.costUsd) + "  ${c.latencyMs} ms" +
                    (if (!c.ok) "  failed: ${c.error}" else ""))
            }

            Section("OpenRouter key")
            Note(if (app.vault.hasKey()) "A key is saved on this phone." else "No key saved.")
            Field("Replace key", newKey, { newKey = it.trim() }, hint = "sk-or-…")

            Section("Behaviour updates")
            Note("The prompts and settings that shape how it behaves come from the app itself, or from a newer release, either tagged in the " +
                "GitHub repo or published to your update server. A release is checked before it's used, and if replies keep failing in the two days after a switch it goes back to the " +
                "last good one. It looks when the app opens and each night. The GitHub repo needs a read-only token, which stays on this phone.")
            val syncState = remember(version) { app.sync.state() }
            Note("In use: ${app.sync.describe()}." + (syncState.lastResult.takeIf { it.isNotBlank() }?.let { " Last check" +
                (syncState.lastCheck?.let { t -> " ${stamp.format(Date(t))}" } ?: "") + ": $it" } ?: ""))
            if (syncState.bad.isNotEmpty()) Note("Releases it won't use: ${syncState.bad.joinToString(", ")}")
            Row {
                FilterChip(selected = updateSource != "server", onClick = { updateSource = "github" }, label = { Text("GitHub repo") },
                    modifier = Modifier.padding(end = 8.dp))
                FilterChip(selected = updateSource == "server", onClick = { updateSource = "server" }, label = { Text("Update server") })
            }
            if (updateSource == "server") {
                Note("Signed releases from your update server. Each one is checked against the key built into this app before it's used, " +
                    "so the server can't change how it behaves on its own. Save, then Check now." +
                    (if (app.updateKeys.isEmpty()) " This build carries no update key yet, so it will keep using its own copy." else ""))
                Field("Server address", updateServer, { updateServer = it.trim() },
                    hint = com.companionapp.BuildConfig.UPDATE_SERVER.ifBlank { "https://…/behaviour" })
            } else {
                Field("Repo (owner/name)", syncRepo, { syncRepo = it })
                Note(if (app.githubVault.hasKey()) "A GitHub token is saved on this phone." else "No GitHub token yet, so it uses the app's own copy.")
                Field(if (app.githubVault.hasKey()) "Replace GitHub token" else "GitHub token (read-only)", newGithub, { newGithub = it.trim() },
                    hint = "github_pat_…")
            }
            var syncing by remember { mutableStateOf<String?>(null) }
            Row {
                OutlinedButton(enabled = syncing != "Checking…", onClick = {
                    syncing = "Checking…"
                    scope.launch { syncing = app.checkBehaviour() }
                }, modifier = Modifier.padding(end = 8.dp)) { Text("Check now") }
                if (syncState.active != null) OutlinedButton(onClick = { syncing = app.rollBackBehaviour() }) { Text("Roll back") }
            }
            syncing?.let { Note(it) }

            Section("About")
            Note("Behaviour version ${app.behaviour.version}. App build ${com.companionapp.BuildConfig.VERSION_NAME}.")
        }
    }
}

private fun hhmmOk(t: String) = Regex("""^([01]?\d|2[0-3]):[0-5]\d$""").matches(t)
