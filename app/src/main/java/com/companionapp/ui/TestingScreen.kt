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
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.companionapp.CompanionApp
import com.companionapp.core.ModelNames
import com.companionapp.core.ReplayRunner
import com.companionapp.core.Simulation
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private val devFmt = SimpleDateFormat("d MMM HH:mm", Locale.getDefault())
private fun pct(v: Double?) = v?.let { "${(it * 100).toInt()}%" } ?: "\u2013"

/**
 * Developer (step 24, flow F31), the last row of Settings, one page in five groups: Testing (test
 * conversations and a simulated week), Run it now (overnight update, plan today's messages, look things
 * up now, each with its last result in one line), Peek (show what's planned), Models (models for each job,
 * turns each day or each call, check models) and Behaviour (version, where updates come from, Check now,
 * Roll back). Nothing on this page is needed for everyday use.
 */
@Composable
fun DeveloperScreen(app: CompanionApp, onBack: () -> Unit) {
    val version by app.store.changes.collectAsState()
    val choices = rememberChoices(app)
    val s = remember(version) { app.settings() }
    var busy by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxSize()) {
        TopBar("Developer", onBack = onBack)
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = 40.dp)) {
            CollapsibleSection("Testing") { TestingGroup(app, version, busy) { busy = it } }
            CollapsibleSection("Run it now") { RunNowGroup(app, version, busy) { busy = it } }
            CollapsibleSection("Peek") { PeekGroup(app, version) }
            CollapsibleSection("Models") { ModelsGroup(app, version, choices, s) }
            CollapsibleSection("Behaviour") { BehaviourGroup(app, version, choices, s) }
        }
    }
}

/** A section header that opens and closes its content, closed by default. */
@Composable
private fun CollapsibleSection(title: String, content: @Composable () -> Unit) {
    var open by rememberSaveable { mutableStateOf(false) }
    TextButton(onClick = { open = !open }, modifier = Modifier.fillMaxWidth().padding(top = 12.dp)) {
        Text((if (open) "\u25be " else "\u25b8 ") + title, style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold, modifier = Modifier.fillMaxWidth())
    }
    if (open) content()
}

/** Testing: the fixed test conversations and a simulated week. Switching the reply model lives only in its chooser. */
@Composable
private fun TestingGroup(app: CompanionApp, version: Long, busy: Boolean, onBusy: (Boolean) -> Unit) {
    val runner = remember { ReplayRunner(app.engine) }
    val sim = remember { Simulation(app.engine, app.client) }
    val cfg = app.behaviour.testing
    val current = app.router.jobConfig("compose").model
    var model by remember { mutableStateOf(current) }
    var replayStatus by remember { mutableStateOf<String?>(null) }
    var simStatus by remember { mutableStateOf<String?>(null) }
    var activeJob by remember { mutableStateOf<Job?>(null) }
    var showChat by remember { mutableStateOf(false) }
    var expanded by remember { mutableStateOf(emptySet<String>()) }
    val cases = remember { cfg.cases.associateBy { it.id } }

    if (busy) TextButton(onClick = { activeJob?.cancel() }) { Text("Cancel") }
    Note("${cfg.cases.size} fixed messages are answered without touching the chat, then compared with the last run by a reviewer model. About $0.01\u20130.03 a run.")
    Field("Model to test", model, { model = it.trim() })
    OutlinedButton(enabled = !busy && model.isNotBlank(), onClick = {
        onBusy(true)
        replayStatus = "Starting\u2026"
        runner.progress = { replayStatus = it }
        activeJob = app.scope.launch {
            replayStatus = runCatching { runner.run(model) }.fold({ "Done." }, {
                if (it is CancellationException) "Cancelled." else
                    "Couldn't: " + (com.companionapp.core.RoleText.callProblem(it) ?: "Try again.")
            })
            activeJob = null
            onBusy(false)
        }
    }) { Text("Run the test conversations") }
    val runs = remember(version) { runner.runs() }
    runs.firstOrNull()?.let { r ->
        Card(Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
            Column(Modifier.padding(12.dp)) {
                Text("${devFmt.format(Date(r.at))}  ${ModelNames.friendly(r.model)}  (behaviour ${r.behaviourVersion})", style = MaterialTheme.typography.labelMedium)
                if (r.sameness != null) {
                    Text("Same as the last run: ${pct(r.sameness)}", style = MaterialTheme.typography.titleSmall)
                    if (r.summary.isNotBlank()) Text(r.summary)
                } else Note("The first run, so nothing to compare with yet.")
                r.styleNow.forEach { (k, v) ->
                    val before = r.styleBefore[k]
                    Note("$k: " + "%.2f".format(v) + (before?.let { "  (was " + "%.2f".format(it) + ")" } ?: ""))
                }
                r.results.forEach { res ->
                    val id = res.caseId
                    val open = id in expanded
                    TextButton(onClick = { expanded = if (open) expanded - id else expanded + id }) {
                        Text((if (open) "\u25be " else "\u25b8 ") + "You: " + (cases[id]?.message ?: id), maxLines = 2, style = MaterialTheme.typography.bodySmall)
                    }
                    if (open) {
                        res.bubbles.forEach { Text("  $it") }
                        if (res.score != null || res.note.isNotBlank()) Note("  ${pct(res.score)} ${res.note}")
                    }
                }
            }
        }
    }
    replayStatus?.let { Note(it) }

    Note("A simulated week: a copy of them lives a week in a few minutes on ${ModelNames.friendly(cfg.simModel)}, with a stand-in " +
        "texting ${cfg.simSessions.size} times a day, then a reviewer reads the week. Your chat, memory and life are not touched. " +
        "The run spends at most $" + "%.2f".format(cfg.simBudgetUsd) + ", which counts against today's cap.")
    OutlinedButton(enabled = !busy, onClick = {
        onBusy(true)
        simStatus = "Starting\u2026"
        sim.progress = { simStatus = it }
        activeJob = app.scope.launch {
            simStatus = runCatching { sim.run() }.fold({ "Week done${it.stopped?.let { s -> ", $s" } ?: ""}." }, {
                if (it is CancellationException) "Cancelled." else
                    "Couldn't: " + (com.companionapp.core.RoleText.callProblem(it) ?: "Try again.")
            })
            activeJob = null
            onBusy(false)
        }
    }) { Text("Simulate a week") }
    simStatus?.let { Note(it) }
    val reports = remember(version) { sim.reports() }
    reports.firstOrNull()?.let { r ->
        Card(Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
            Column(Modifier.padding(12.dp)) {
                Text("${devFmt.format(Date(r.at))}  ${r.days} days, ${r.messages} messages, $" + "%.3f".format(r.costUsd),
                    style = MaterialTheme.typography.labelMedium)
                Text("Realism: ${pct(r.score)}", style = MaterialTheme.typography.titleSmall)
                if (r.summary.isNotBlank()) Text(r.summary)
                r.flags.forEach { f -> Note("\u2022 ${f.what}: ${f.detail}") }
            }
        }
        OutlinedButton(onClick = { showChat = !showChat }) { Text(if (showChat) "Hide the week's chat" else "Read the week's chat") }
        if (showChat) {
            Text(r.transcript, style = MaterialTheme.typography.bodySmall)
            if (r.diary.isNotBlank()) { Section("Their diary that week"); Text(r.diary, style = MaterialTheme.typography.bodySmall) }
        }
    }
}

/** Run it now: the overnight update, planning today's messages and looking things up, each with its last result in a line. */
@Composable
private fun RunNowGroup(app: CompanionApp, version: Long, busy: Boolean, onBusy: (Boolean) -> Unit) {
    var result by remember { mutableStateOf<String?>(null) }
    val lastNightly = remember(version) { app.store.get(com.companionapp.NightlyWorker.LAST_NIGHTLY)?.split("|") }
    Note("Overnight update: " + (lastNightly?.let { p ->
        "last ran " + (p.getOrNull(0)?.toLongOrNull()?.let { devFmt.format(Date(it)) } ?: "?") + ", ${p.getOrNull(1) ?: 0} summaries, " +
            "${p.getOrNull(2) ?: 0} tidy-ups" + (p.getOrNull(3)?.takeIf { it.isNotBlank() }?.let { ". Problems: $it" } ?: "")
    } ?: "not run yet"))
    OutlinedButton(enabled = !busy, onClick = {
        onBusy(true)
        result = "Running\u2026"
        app.scope.launch {
            result = try {
                val r = app.engine.memory.nightly()
                com.companionapp.runLife(app)
                app.memoryScheduler.schedule()
                "Captured ${r.capture.added} new, updated ${r.capture.updated}; ${r.summaries} summaries; ${r.curated} tidy-ups" +
                    (if (r.errors.isNotEmpty()) ". Problems: ${r.errors.joinToString("; ")}" else "")
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                com.companionapp.core.RoleText.callProblem(e) ?: "Couldn't run it. Try again."
            } finally {
                onBusy(false)
            }
        }
    }) { Text("Overnight update") }
    val lastPlan = remember(version) { app.store.get(com.companionapp.OutreachAlarm.KEY_LAST_PLAN)?.split("|") }
    Note("Plan today's messages: " + (lastPlan?.let { p ->
        "last planned " + (p.getOrNull(0)?.toLongOrNull()?.let { devFmt.format(Date(it)) } ?: "?") + " (${p.getOrNull(1)}): ${p.getOrNull(2)}"
    } ?: "not planned yet"))
    OutlinedButton(enabled = !busy, onClick = {
        onBusy(true)
        result = "Planning\u2026"
        app.scope.launch {
            result = runCatching { com.companionapp.runOutreachPlan(app, midday = false) }.getOrElse {
                "Couldn't plan: " + (com.companionapp.core.RoleText.callProblem(it) ?: "Try again.")
            }
            onBusy(false)
        }
    }) { Text("Plan today's messages") }
    val lastSend = remember(version) { app.store.get(com.companionapp.core.Outreach.KEY_LAST)?.split("|") }
    lastSend?.let { p ->
        Note("Last delivery check: " + (p.getOrNull(0)?.toLongOrNull()?.let { devFmt.format(Date(it)) } ?: "?") + ", " + p.drop(1).joinToString(", "))
    }
    val lastScout = remember(version) { app.store.get(com.companionapp.core.Scout.KEY_LAST)?.split("|", limit = 2) }
    Note("Look things up now: " + (lastScout?.let { p ->
        "last looked " + (p.getOrNull(0)?.toLongOrNull()?.let { devFmt.format(Date(it)) } ?: "?") + ", ${p.getOrNull(1)}"
    } ?: "not looked yet"))
    OutlinedButton(enabled = !busy, onClick = {
        onBusy(true)
        result = "Looking\u2026"
        app.scope.launch {
            result = runCatching { com.companionapp.runScout(app, force = true) }.getOrElse {
                "Couldn't look: " + (com.companionapp.core.RoleText.callProblem(it) ?: "Try again.")
            }
            onBusy(false)
        }
    }) { Text("Look things up now") }
    result?.let { Note(it) }
}

/** Peek: show what's planned (spoils the surprise). */
@Composable
private fun PeekGroup(app: CompanionApp, version: Long) {
    var peek by remember { mutableStateOf(false) }
    OutlinedButton(onClick = { peek = !peek }) { Text(if (peek) "Hide what's planned" else "Show what's planned") }
    if (peek) {
        Note("Spoils the surprise.")
        val recent = remember(version) { app.engine.outreach.openings().takeLast(12).reversed() }
        if (recent.isEmpty()) Note("Nothing planned yet.")
        recent.forEach { o ->
            Note(devFmt.format(Date(o.sentAt ?: o.sendAt)) + "  ${o.status}  ${o.topic}" +
                (if (o.note.isNotBlank()) " (${o.note})" else "") + "\n  why: ${o.why}")
        }
    }
}

/** Models for each job (model and take turns list, Turns each day or each call) and Check models. */
@Composable
private fun ModelsGroup(app: CompanionApp, version: Long, choices: Choices, s: com.companionapp.core.UserSettings) {
    Note("Leave a box empty to use the behaviour layer's choice. To take turns, list two or more models separated by commas; each falls back to the job's own models if it fails. The reply model never takes turns.")
    ChipGroup {
        listOf("day" to "Turns each day", "call" to "Turns each call").forEach { (v, label) ->
            FilterChip(selected = s.cycleEach == v, onClick = { choices.saveSettings { it.copy(cycleEach = v) } }, label = { Text(label) })
        }
    }
    val defaults = app.behaviour.models
    defaults.jobs.filterKeys { it != "compose" && it != "read" }.toSortedMap().forEach { (job, cfg) ->
        val chain = (listOfNotNull(cfg.model, cfg.fallback) + cfg.fallbacks).joinToString(" \u2192 ") { ModelNames.friendly(it) }
        Text(job, style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(top = 8.dp))
        Note(chain)
        CommitField("Model", s.jobModels[job].orEmpty()) { v ->
            choices.saveSettings { cur ->
                cur.copy(jobModels = if (v.isBlank()) cur.jobModels - job else cur.jobModels + (job to v.trim()))
            }
        }
        if (job != "embed") {
            CommitField("Take turns between", s.cycleModels[job]?.joinToString(", ").orEmpty()) { v ->
                val models = v.split(',', '\n').map { it.trim() }.filter { it.isNotEmpty() }
                choices.saveSettings { cur ->
                    cur.copy(cycleModels = if (models.size >= 2) cur.cycleModels + (job to models) else cur.cycleModels - job)
                }
            }
        }
    }
    var checks by remember { mutableStateOf<List<String>>(emptyList()) }
    var checking by remember { mutableStateOf(false) }
    Note("Sends a live ping to each listed model (may count slightly toward today's cap).")
    OutlinedButton(enabled = !checking, modifier = Modifier.padding(top = 8.dp), onClick = {
        checking = true
        checks = listOf("Checking\u2026")
        app.scope.launch {
            val models = (defaults.replyTrialModels + listOfNotNull(s.replyModel, s.readModel)).filter { it.isNotBlank() }.distinct()
            checks = models.map { m -> async { m to app.router.ping(m) } }.awaitAll().map { (m, r) ->
                r.fold({ "${ModelNames.friendly(m)}: ok via ${it.provider ?: "?"} in ${it.latencyMs} ms" }, {
                    "${ModelNames.friendly(m)}: " + (com.companionapp.core.RoleText.callProblem(it) ?: "Couldn't reach the model.")
                })
            }
            checking = false
        }
    }) { Text(if (checking) "Checking\u2026" else "Check models") }
    checks.forEach { Note(it) }
}

/** A field that saves when the person leaves it, the way a Choices screen's text field does. */
@Composable
private fun CommitField(label: String, initial: String, onCommit: (String) -> Unit) {
    var text by remember(initial) { mutableStateOf(initial) }
    var saved by remember(initial) { mutableStateOf(false) }
    val latestText by rememberUpdatedState(text)
    val latestInitial by rememberUpdatedState(initial)
    val latestCommit by rememberUpdatedState(onCommit)
    DisposableEffect(Unit) {
        onDispose { if (latestText != latestInitial) latestCommit(latestText) }
    }
    OutlinedTextField(
        value = text, onValueChange = { text = it; saved = false },
        label = { Text(label) }, singleLine = true,
        trailingIcon = {
            if (text != initial && !saved) {
                TextButton(onClick = { onCommit(text); saved = true }) { Text("Save") }
            }
        },
        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
    )
}

/** Behaviour: the version in use, where updates come from (GitHub or update server), Check now and Roll back. */
@Composable
private fun BehaviourGroup(app: CompanionApp, version: Long, choices: Choices, s: com.companionapp.core.UserSettings) {
    val messages = LocalBottomMessages.current
    Note("The prompts and settings that shape how they behave come from the app itself, or from a newer release, either tagged in the GitHub repo or published to your update server. A release is checked before it's used, and if replies keep failing in the two days after a switch it goes back to the last good one. It looks when the app opens and each night. The GitHub repo needs a read-only token, which stays on this phone.")
    val syncState = remember(version) { app.sync.state() }
    Note("In use: ${app.sync.describe()}." + (syncState.lastResult.takeIf { it.isNotBlank() }?.let { " Last check" +
        (syncState.lastCheck?.let { t -> " ${devFmt.format(Date(t))}" } ?: "") + ": $it" } ?: ""))
    if (syncState.bad.isNotEmpty()) Note("Releases it won't use: ${syncState.bad.joinToString(", ")}")
    Text("Where updates come from", style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(top = 8.dp))
    ChipGroup {
        FilterChip(selected = s.updateSource != "server", onClick = { choices.saveSettings { it.copy(updateSource = "github") } },
            label = { Text("GitHub repo") })
        FilterChip(selected = s.updateSource == "server", onClick = { choices.saveSettings { it.copy(updateSource = "server") } },
            label = { Text("Update server") })
    }
    if (s.updateSource == "server") {
        Note("Signed releases from your update server. Each one is checked against the key built into this app before it's used, so the server can't change how it behaves on its own." +
            (if (app.updateKeys.isEmpty()) " This build carries no update key yet, so it will keep using its own copy." else ""))
        CommitField("Server address", s.updateServer) { v -> choices.saveSettings { it.copy(updateServer = v.trim()) } }
    } else {
        CommitField("Repo (owner/name)", s.syncRepo) { v ->
            val repo = v.trim()
            if (repo.isNotBlank()) choices.saveSettings { it.copy(syncRepo = repo) }
        }
        var tokenTick by remember { mutableIntStateOf(0) }
        val hasToken = remember(version, tokenTick) { app.githubVault.hasKey() }
        Note(if (hasToken) "A GitHub token is saved on this phone." else "No GitHub token yet, so it uses the app's own copy.")
        var token by remember { mutableStateOf("") }
        Field(if (hasToken) "Replace GitHub token" else "GitHub token (read-only)", token, { token = it.trim() }, hint = "github_pat_\u2026")
        OutlinedButton(enabled = token.length > 10, onClick = {
            app.githubVault.set(token)
            token = ""
            tokenTick++
            messages.show("Token saved")
        }) { Text("Save token") }
        if (hasToken) TextButton(onClick = { app.githubVault.set(null); tokenTick++; messages.show("Token removed") }) { Text("Remove token") }
    }
    var syncing by remember { mutableStateOf<String?>(null) }
    Row(Modifier.padding(top = 8.dp)) {
        OutlinedButton(enabled = syncing != "Checking\u2026", onClick = {
            syncing = "Checking\u2026"
            app.scope.launch { syncing = app.checkBehaviour() }
        }, modifier = Modifier.padding(end = 8.dp)) { Text("Check now") }
        if (syncState.active != null) OutlinedButton(onClick = { syncing = app.rollBackBehaviour() }) { Text("Roll back") }
    }
    syncing?.let { Note(it) }
}
