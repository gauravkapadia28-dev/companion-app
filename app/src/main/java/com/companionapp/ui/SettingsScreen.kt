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
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.companionapp.CompanionApp
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private val stamp = SimpleDateFormat("d MMM HH:mm", Locale.getDefault())

@Composable
fun SettingsScreen(app: CompanionApp, onBack: () -> Unit, onPhone: () -> Unit) {
    val version by app.store.changes.collectAsState()
    val scope = rememberCoroutineScope()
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
    var newKey by remember { mutableStateOf("") }
    var newWebKey by remember { mutableStateOf("") }
    var webPerDay by remember { mutableStateOf((s.webRequestsPerDay ?: app.behaviour.scout.requestsPerDay).toString()) }
    var neverSearch by remember { mutableStateOf(s.neverSearch) }
    var saved by remember { mutableStateOf<String?>(null) }
    var checks by remember { mutableStateOf<List<String>>(emptyList()) }
    var compareText by remember { mutableStateOf("") }
    var compare by remember { mutableStateOf<List<Pair<String, String>>>(emptyList()) }
    var comparing by remember { mutableStateOf(false) }

    Column(Modifier.fillMaxSize()) {
        TopBar("Settings", onBack = onBack) {
            Button(onClick = {
                s = s.copy(
                    replyModel = replyModel.trim().ifBlank { null },
                    readModel = readModel.trim().ifBlank { null },
                    dailyCapUsd = cap.toDoubleOrNull(),
                    slipOneIn = slip.toDoubleOrNull(),
                    wordsPerMinute = wpm.toDoubleOrNull(),
                    quietStart = quietStart.trim().takeIf { hhmmOk(it) } ?: s.quietStart,
                    quietEnd = quietEnd.trim().takeIf { hhmmOk(it) } ?: s.quietEnd,
                    openingsPerDay = perDay.trim().toIntOrNull()?.coerceIn(0, 10),
                    webRequestsPerDay = webPerDay.trim().toIntOrNull()?.coerceIn(0, 100),
                    neverSearch = neverSearch,
                )
                app.saveSettings(s)
                com.companionapp.OutreachAlarm.schedule(app)
                if (newKey.length > 10) { app.vault.set(newKey); newKey = "" }
                if (newWebKey.length > 10) { app.webVault.set(newWebKey); newWebKey = "" }
                saved = "Saved"
            }) { Text("Save") }
        }
        Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = 40.dp)) {
            saved?.let { Note(it) }

            Section("Reply model")
            Note("Try both for a while, then keep the voice you like. Every call asks for zero-retention providers only.")
            Row {
                trial.forEach { m ->
                    FilterChip(selected = replyModel == m, onClick = { replyModel = m }, label = { Text(m.substringAfter('/')) },
                        modifier = Modifier.padding(end = 8.dp))
                }
            }
            Field("Reply model (OpenRouter id)", replyModel, { replyModel = it })
            Field("Model that reads your messages", readModel, { readModel = it })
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
            SwitchRow("Show \"Seen\" under your messages", s.readReceipts) { s = s.copy(readReceipts = it) }
            SwitchRow("Pace replies like a person (off answers at once, for testing)", s.pacing) { s = s.copy(pacing = it) }
            Field("Typing slips: one in this many messages (0 is off)", slip, { slip = it })
            Field("Typing speed, words a minute", wpm, { wpm = it })
            SwitchRow("Let it get a little hurt when something you say gives it a reason (it fades, or you talk it through)", s.friction) {
                s = s.copy(friction = it)
            }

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
            SwitchRow("Apply small drifts by themselves", s.autoApplySmall) { s = s.copy(autoApplySmall = it) }
            SwitchRow("Allow a breakup of its own relationship", s.allowBreakup) { s = s.copy(allowBreakup = it) }
            SwitchRow("Allow a permanent move to another city", s.allowMove) { s = s.copy(allowMove = it) }

            Section("Spending")
            val spent = remember(version) { app.router.spentToday() }
            Note("Today: $" + "%.4f".format(spent) + " of a $" + cap + " cap. Background work will slow first as it nears the cap in later builds.")
            Field("Daily cap in dollars", cap, { cap = it })
            val costs = remember(version) { app.store.recentCosts(40) }
            costs.forEach { c ->
                Note("${stamp.format(Date(c.at))}  ${c.job}  ${c.model.substringAfter('/')}  ${c.provider ?: ""}  " +
                    "${c.promptTokens}+${c.completionTokens} tok  $" + "%.5f".format(c.costUsd) + "  ${c.latencyMs} ms" +
                    (if (!c.ok) "  failed: ${c.error}" else ""))
            }

            Section("OpenRouter key")
            Note(if (app.vault.hasKey()) "A key is saved on this phone." else "No key saved.")
            Field("Replace key", newKey, { newKey = it.trim() }, hint = "sk-or-…")

            Section("About")
            Note("Behaviour version ${app.behaviour.version}. App build ${com.companionapp.BuildConfig.VERSION_NAME}.")
        }
    }
}

private fun hhmmOk(t: String) = Regex("""^([01]?\d|2[0-3]):[0-5]\d$""").matches(t)
