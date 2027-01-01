package com.companionapp.ui

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.unit.dp
import com.companionapp.CompanionApp
import com.companionapp.core.ModelNames
import com.companionapp.core.ReplayRun
import com.companionapp.core.ReplayRunner
import com.companionapp.core.ProviderRole
import com.companionapp.core.ProviderUse
import com.companionapp.core.RoleText
import com.companionapp.core.SettingsText
import com.companionapp.core.SpendLedger
import com.companionapp.core.Wellbeing
import com.companionapp.core.wakeAfterCapRaise
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private val callFmt = SimpleDateFormat("d MMM HH:mm", Locale.getDefault())

/**
 * Models and spending (step 24, flows F24 to F26), Choices: the warning line when needed, today's spend
 * bar with charges still being checked, today by purpose, the week's cost, the daily cap, Recent calls, the reply model chooser, Try models on a message,
 * Keys, and under Advanced the Model pool row (round 2) and the model that reads your messages.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun ModelsSpendingScreen(app: CompanionApp, onBack: () -> Unit, onReplyModel: () -> Unit, onReadModel: () -> Unit,
                         onTryMessage: () -> Unit, onKeys: () -> Unit, onRecentCalls: () -> Unit, onPool: () -> Unit,
                         focus: String? = null) {
    val version by app.store.changes.collectAsState()
    val choices = rememberChoices(app)
    val s = remember(version) { app.settings() }
    val defaults = app.behaviour.models
    val cap = s.dailyCapUsd ?: defaults.dailyCapUsd
    val spent = remember(version) { runCatching { app.router.spentToday() }.getOrDefault(0.0) }
    val week = remember(version) { runCatching { Wellbeing.week(app.store, app.clock) }.getOrNull() }
    val warnings = remember(version) { runCatching { app.router.privacyWarnings() }.getOrDefault(emptyList()) }
    val recent = remember(version) { app.store.recentCosts(40) }
    val held = remember(version) { runCatching { app.router.ledger.beingChecked() }.getOrDefault(emptyList()) }
    val byUse = remember(version, held) { RoleText.spendByUse(app.store.recentCosts(5_000), held, app.clock.startOfToday()) }
    var checkingCharges by remember { mutableStateOf(false) }
    var chargeStatus by remember { mutableStateOf<String?>(null) }
    val scroll = rememberScrollState()
    val capFocus = remember { FocusRequester() }
    val capView = remember { BringIntoViewRequester() }
    var capText by remember(cap) { mutableStateOf(cap.toString()) }
    var capSaved by remember { mutableStateOf(false) }
    var savedCap by remember { mutableStateOf<Double?>(null) }
    val parsedCap = capText.trim().toDoubleOrNull()?.takeIf { it.isFinite() && it > 0.0 }?.coerceAtMost(50.0)
    val capDirty = parsedCap != null && parsedCap != cap
    LaunchedEffect(cap) {
        if (capSaved && savedCap != cap) capSaved = false
    }
    LaunchedEffect(focus) {
        if (focus == "cap") {
            delay(250)
            runCatching { capView.bringIntoView() }
            runCatching { capFocus.requestFocus() }
        }
    }
    fun saveCap() {
        val v = parsedCap ?: return
        if (v == cap) return
        choices.saveSettings { it.copy(dailyCapUsd = v) }
        // Raising the cap lets a reply the cap held back go out now, without waiting for midnight.
        app.engine.wakeAfterCapRaise(v)?.let { app.scheduler.schedule(it) }
        savedCap = v
        capSaved = true
    }
    val reply = s.replyModel ?: defaults.jobs["compose"]?.model.orEmpty()
    val read = s.readModel ?: defaults.jobs["read"]?.model.orEmpty()

    Column(Modifier.fillMaxSize()) {
        TopBar("Models and spending", onBack = onBack)
        Column(Modifier.weight(1f).verticalScroll(scroll).padding(horizontal = 16.dp).padding(bottom = 40.dp)) {
            if (warnings.isNotEmpty()) Note("No provider that keeps nothing was left for ${warnings.joinToString(", ")} in the last week, so those calls fell through to the next model.")
            Section("Spending")
            Text(SettingsText.dailySpend(spent, cap), style = MaterialTheme.typography.titleMedium)
            LinearProgressIndicator(progress = { (spent / cap).toFloat().coerceIn(0f, 1f) },
                modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp))
            RoleText.pending(held)?.let { waiting ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) { Note("$waiting. Counted in today's total until they're confirmed.") }
                    TextButton(enabled = !checkingCharges, onClick = {
                        checkingCharges = true
                        chargeStatus = null
                        app.scope.launch(Dispatchers.Main) {
                            chargeStatus = try {
                                withContext(Dispatchers.IO) { app.router.checkHeldCharges() }
                                val left = app.router.ledger.beingChecked().size
                                if (left == 0) "Every charge is confirmed." else "Some charges can't be confirmed yet."
                            } catch (e: CancellationException) {
                                throw e
                            } catch (_: Exception) {
                                "Couldn't check the charges. Try again."
                            } finally {
                                checkingCharges = false
                            }
                        }
                    }) { Text(if (checkingCharges) "Checking\u2026" else "Check again") }
                }
            }
            chargeStatus?.let { Note(it) }
            byUse.forEach { u ->
                Note("${RoleText.useLabel(u.use)}: ${u.calls} ${if (u.calls == 1) "call" else "calls"}, $" + "%.2f".format(u.usd) +
                    if (u.pendingUsd > 0) " (up to $" + "%.2f".format(u.pendingUsd) + " still being checked)" else "")
            }
            Note("This week: $" + "%.2f".format(week?.costUsd ?: 0.0))
            Column(Modifier.bringIntoViewRequester(capView)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(
                        value = capText, onValueChange = { capText = it; capSaved = false },
                        label = { Text("Daily cap in dollars") }, singleLine = true,
                        modifier = Modifier.weight(1f).padding(vertical = 4.dp).focusRequester(capFocus),
                    )
                    Button(enabled = capDirty, onClick = { saveCap() }, modifier = Modifier.padding(start = 8.dp)) { Text("Save cap") }
                }
                if (capText.isNotBlank() && parsedCap == null) Note("Enter a dollar amount above 0 (up to 50.00).")
                if (capSaved) Note("Saved (" + "$%.2f".format(cap) + "/day). Resets at midnight local time.")
            }
            Note("When it reaches the cap, replies pause until midnight.")
            SummaryRow("Recent calls", if (recent.isEmpty()) "No model calls yet today" else "${recent.size} in the last 40",
                onClick = onRecentCalls)

            Section("Reply model")
            SummaryRow("Reply model", ModelNames.friendly(reply), onClick = onReplyModel, summaryMaxLines = Int.MAX_VALUE)
            SummaryRow("Try models on a message", "See how each trial model answers, without sending", onClick = onTryMessage)
            ProviderRole.entries.joinToString("\n") { "${it.title}: ${RoleText.summary(app.roles, it)}" }
                .let { SummaryRow("Keys", it, onClick = onKeys, summaryMaxLines = Int.MAX_VALUE) }

            Section("Advanced")
            val poolChecked = remember(version) { app.router.poolKeeper.lastRun() }
            SummaryRow("Model pool",
                if (poolChecked == 0L) "Not checked yet" else "Checked " + callFmt.format(Date(poolChecked)),
                onClick = onPool)
            SummaryRow("Reading model", ModelNames.friendly(read), onClick = onReadModel, summaryMaxLines = Int.MAX_VALUE)
        }
    }
}

/**
 * The model chooser (step 24, flow F24): trial models one per line under their friendly name with the id
 * in small text, plus Other model. For the reply model, picking a different one opens Test before
 * switching: Run the test with a progress line, the sameness and style in plain words, the test replies
 * collapsed, then Switch to [model] or Keep [current model].
 */
@Composable
fun ModelChooserScreen(app: CompanionApp, onBack: () -> Unit, readModel: Boolean, onTry: () -> Unit) {
    val version by app.store.changes.collectAsState()
    val messages = LocalBottomMessages.current
    val s = remember(version) { app.settings() }
    val defaults = app.behaviour.models
    val trial = defaults.replyTrialModels
    val saved = if (readModel) s.readModel else s.replyModel
    val pinned = saved?.takeIf { it.isNotBlank() }
    val fallback = if (readModel) defaults.jobs["read"]?.model.orEmpty() else defaults.jobs["compose"]?.model.orEmpty()
    val current = pinned ?: fallback
    val state = remember(version, pinned) { pinned?.let { app.router.poolKeeper.state(it) } }
    val unavailable = pinned != null && state != null && !state.ok
    var other by remember { mutableStateOf(if (current in trial) "" else current) }
    var picking by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf<String?>(null) }
    var result by remember { mutableStateOf<ReplayRun?>(null) }
    var expanded by remember { mutableStateOf(emptySet<String>()) }
    val runner = remember { ReplayRunner(app.engine) }

    fun switchTo(model: String?, label: String) {
        val before = app.settings()
        val after = if (readModel) before.copy(readModel = model) else before.copy(replyModel = model)
        if (after == before) return
        app.saveSettings(after)
        messages.show(label, "Undo") { app.saveSettings(before) }
    }
    fun pick(model: String?) {
        if (busy) return
        if (model == null) {
            if (pinned == null) return
            switchTo(null, if (readModel) "Reading model set to automatic" else "Reply model set to automatic")
            picking = null
            result = null
            status = null
            expanded = emptySet()
            return
        }
        if (pinned != null && model == current) return
        if (readModel) switchTo(model, "Read model changed")
        else { picking = model; result = null; status = null; expanded = emptySet() }
    }

    Column(Modifier.fillMaxSize()) {
        TopBar(if (readModel) "Reading model" else "Reply model", onBack = onBack)
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = 40.dp)) {
            Note(if (readModel) "Reads each of your messages for what it means before they answer." else "This is the voice that answers you. Every call asks for providers that don't keep a copy.")
            Card(Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
                Column(Modifier.padding(12.dp)) {
                    Text("In use: " + ModelNames.friendly(current), style = MaterialTheme.typography.titleMedium)
                    Note(current)
                    if (pinned == null) {
                        Note("Picked automatically from the pool.")
                    } else {
                        Note("Pinned to this model.")
                        if (unavailable) Note("Unavailable at the last pool check: " + state.reason)
                    }
                }
            }
            Row(Modifier.fillMaxWidth().clickable(enabled = pinned != null && !busy) { pick(null) }.padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                RadioButton(selected = pinned == null, onClick = { pick(null) }, enabled = pinned != null && !busy)
                Column(Modifier.weight(1f).padding(start = 4.dp)) {
                    Text("Automatic (from pool)")
                    Note("Lets the pool pick a model for each call.")
                }
                if (pinned == null) Note("In use")
            }
            trial.forEach { m ->
                Row(Modifier.fillMaxWidth().clickable(enabled = !busy) { pick(m) }.padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    RadioButton(selected = pinned != null && m == current, onClick = { pick(m) }, enabled = !busy)
                    Column(Modifier.weight(1f).padding(start = 4.dp)) {
                        Text(ModelNames.friendly(m))
                        Note(m)
                    }
                    if (pinned != null && m == current) Note("In use (pinned)")
                }
            }
            Section("Other model")
            Field("Model id", other, { other = it.trim() })
            OutlinedButton(enabled = other.isNotBlank() && (pinned == null || other != current) && !busy, onClick = { pick(other) }) { Text("Use this model") }
            if (!readModel) {
                TextButton(onClick = onTry, enabled = !busy) { Text("Try it first") }
                Note("See how each one answers a message of yours, without sending it.")
            }
            picking?.let { model -> TestBeforeSwitching(app, model, current, runner, busy, status, result, expanded,
                onBusy = { busy = it }, onStatus = { status = it }, onResult = { result = it }, onExpanded = { expanded = it },
                onSwitch = { switchTo(model, "Reply model changed"); picking = null; result = null; status = null },
                onKeep = { picking = null; result = null; status = null }) }
        }
    }
}

@Composable
private fun TestBeforeSwitching(
    app: CompanionApp, model: String, current: String, runner: ReplayRunner,
    busy: Boolean, status: String?, result: ReplayRun?, expanded: Set<String>,
    onBusy: (Boolean) -> Unit, onStatus: (String?) -> Unit, onResult: (ReplayRun?) -> Unit,
    onExpanded: (Set<String>) -> Unit, onSwitch: () -> Unit, onKeep: () -> Unit,
) {
    val cfg = app.behaviour.testing
    val cases = remember { cfg.cases.associateBy { it.id } }
    var testJob by remember { mutableStateOf<Job?>(null) }
    Card(Modifier.fillMaxWidth().padding(top = 12.dp)) {
        Column(Modifier.padding(12.dp)) {
            Text("Test before switching", style = MaterialTheme.typography.titleMedium)
            Note("Before ${ModelNames.friendly(model)} takes over, the fixed test conversations are replayed on it and compared " +
                "with the last run. It counts against today's cap, about $0.01\u20130.03.")
            Button(enabled = !busy, modifier = Modifier.padding(top = 8.dp), onClick = {
                onBusy(true)
                onStatus("Starting\u2026")
                onResult(null)
                runner.progress = { onStatus(it) }
                testJob = app.scope.launch {
                    try {
                        val r = runner.run(model)
                        onResult(r)
                        onStatus("The test is done.")
                    } catch (e: CancellationException) {
                        onStatus("The test was cancelled.")
                        throw e
                    } catch (e: Exception) {
                        onStatus(RoleText.callProblem(e) ?: "Couldn't run the test. Try again.")
                    } finally {
                        onBusy(false)
                        testJob = null
                    }
                }
            }) { Text(if (busy) "Running the test\u2026" else "Run the test") }
            if (busy) TextButton(modifier = Modifier.padding(top = 8.dp), onClick = { testJob?.cancel() }) { Text("Cancel") }
            status?.let { Note(it) }
            result?.let { r ->
                val same = r.sameness
                val ok = same == null || same >= cfg.replaySameMin
                Text(if (same != null) "Same as the last run: ${(same * 100).toInt()}%" else "The first run, so nothing to compare with yet.",
                    style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(top = 8.dp))
                if (r.summary.isNotBlank()) Text(r.summary)
                r.styleNow.forEach { (k, v) ->
                    Note("$k: " + "%.2f".format(v) + (r.styleBefore[k]?.let { "  (was " + "%.2f".format(it) + ")" } ?: ""))
                }
                if (same != null) Note(if (ok) "Close enough to the last replies to switch." else "The replies changed a lot. Read them before switching.")
                r.results.forEach { res ->
                    val id = res.caseId
                    val open = id in expanded
                    TextButton(onClick = { onExpanded(if (open) expanded - id else expanded + id) }) {
                        Text((if (open) "\u25be " else "\u25b8 ") + "You: " + (cases[id]?.message ?: id), maxLines = 2, style = MaterialTheme.typography.bodySmall)
                    }
                    if (open) {
                        res.bubbles.forEach { Text("  $it") }
                        if (res.score != null || res.note.isNotBlank()) {
                            Note("  " + (res.score?.let { "${(it * 100).toInt()}% " } ?: "") + res.note)
                        }
                    }
                }
                Row(Modifier.padding(top = 8.dp)) {
                    Button(enabled = !busy, onClick = onSwitch) { Text("Switch to ${ModelNames.friendly(model)}") }
                    TextButton(enabled = !busy, onClick = onKeep) { Text("Keep ${ModelNames.friendly(current)}") }
                }
            }
        }
    }
}

/** Recent calls (step 24, flow F25): the last 40 calls with what each was for; tap one for provider and token counts. */
@Composable
fun RecentCallsScreen(app: CompanionApp, onBack: () -> Unit) {
    val version by app.store.changes.collectAsState()
    val costs = remember(version) { app.store.recentCosts(40) }
    val held = remember(version) { runCatching { app.router.ledger.beingChecked() }.getOrDefault(emptyList()) }
    var open by remember { mutableStateOf<Long?>(null) }
    var purpose by remember { mutableStateOf<ProviderUse?>(null) }
    val shownHeld = if (purpose == null) held else held.filter { RoleText.useOf(it.entry) == purpose }
    val shownCosts = if (purpose == null) costs else costs.filter { RoleText.useOf(it) == purpose }
    Column(Modifier.fillMaxSize()) {
        TopBar("Recent calls", onBack = onBack)
        Column(Modifier.padding(horizontal = 12.dp)) {
            ChipGroup {
                listOf<Pair<ProviderUse?, String>>(
                    null to "All",
                    ProviderUse.CHAT to "Chat",
                    ProviderUse.HELP to "Help",
                    ProviderUse.SEARCH to "Search",
                    ProviderUse.PICTURES to "Pictures",
                    ProviderUse.CHECK to "Check",
                ).forEach { (use, label) ->
                    FilterChip(selected = purpose == use, onClick = { purpose = use }, label = { Text(label) })
                }
            }
        }
        if (costs.isEmpty() && held.isEmpty()) Note("No model calls yet today.")
        else if (shownCosts.isEmpty() && shownHeld.isEmpty()) Note("No calls for this purpose.")
        LazyColumn(Modifier.weight(1f).padding(horizontal = 12.dp)) {
            items(shownHeld, key = { "held-${it.id}" }) { h ->
                Card(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
                    Column(Modifier.padding(12.dp)) {
                        Text(callFmt.format(Date(h.entry.at)) + "  " + RoleText.useLabel(RoleText.useOf(h.entry)) + "  " + ModelNames.friendly(h.entry.model) + "  · Late bill")
                        Note("Charge still being checked, up to $" + "%.4f".format(h.entry.costUsd))
                    }
                }
            }
            items(shownCosts, key = { it.id }) { c ->
                val tag = when {
                    c.ok -> null
                    c.error == SpendLedger.NO_ANSWER || c.error == SpendLedger.NEVER_CONFIRMED -> "Late bill"
                    else -> "Retry attempt"
                }
                Card(Modifier.fillMaxWidth().padding(vertical = 4.dp).clickable { open = if (open == c.id) null else c.id }) {
                    Column(Modifier.padding(12.dp)) {
                        Text(callFmt.format(Date(c.at)) + "  " + RoleText.useLabel(RoleText.useOf(c)) + "  " + ModelNames.friendly(c.model) + "  $" + "%.4f".format(c.costUsd) + if (tag != null) "  · $tag" else "")
                        if (!c.ok) c.error?.takeIf { it.isNotBlank() }?.let { Note(it) }
                        if (open == c.id) {
                            Note("Job: ${c.job}")
                            Note("Provider: ${c.provider ?: "unknown"}")
                            Note("Tokens: ${c.promptTokens} in, ${c.completionTokens} out")
                            Note("Took ${c.latencyMs} ms" + if (!c.ok) " · call failed" else "")
                        }
                    }
                }
            }
        }
    }
}

/** A price per million tokens, written plainly: 0.15, 0.075 or 1. */
private fun poolPrice(v: Double): String =
    if (v == Math.floor(v)) v.toLong().toString() else "%.3f".format(v).trimEnd('0').trimEnd('.')

/**
 * Model pool (round 2, step B9), a read-only page under Models and spending: what the nightly PoolKeeper check
 * found for each pool model — its state, provider, listed prices and when it was checked — and the last full
 * check. Nothing here changes routing; pinning one model stays on the Reply model page.
 */
@Composable
fun PoolStatusScreen(app: CompanionApp, onBack: () -> Unit) {
    val version by app.store.changes.collectAsState()
    val pool = app.behaviour.models.pool
    val keeper = app.router.poolKeeper
    val lastRun = remember(version) { keeper.lastRun() }
    Column(Modifier.fillMaxSize()) {
        TopBar("Model pool", onBack = onBack)
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = 40.dp)) {
            Note("This page only shows what the nightly check found. Nothing here changes which models are used; they rotate on their own. To pin one model, use Reply model.")
            var checking by remember { mutableStateOf(false) }
            var checkFailed by remember { mutableStateOf<String?>(null) }
            Button(enabled = !checking, onClick = {
                checking = true
                checkFailed = null
                app.scope.launch(Dispatchers.Main) {
                    try {
                        keeper.refresh(force = true)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        checkFailed = RoleText.callProblem(e) ?: "Couldn't check just now. The nightly check will try again."
                    } finally {
                        checking = false
                    }
                }
            }, modifier = Modifier.padding(vertical = 4.dp)) { Text(if (checking) "Checking…" else "Check now") }
            checkFailed?.let { Note(it) }
            if (!pool.enabled || pool.models.isEmpty()) {
                Note("The model pool isn't on in this behaviour release.")
            } else {
                pool.models.forEach { m ->
                    val state = remember(version, m.id) { keeper.state(m.id) }
                    Card(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
                        Column(Modifier.padding(12.dp)) {
                            Text(ModelNames.friendly(m.id), style = MaterialTheme.typography.titleMedium)
                            Note(m.id)
                            when {
                                state == null -> Note("Not checked yet.")
                                state.ok -> {
                                    val parts = mutableListOf("Up")
                                    state.provider?.takeIf { it.isNotBlank() }?.let { parts += "served by $it" }
                                    val inPrice = state.inUsdPerM
                                    val outPrice = state.outUsdPerM
                                    if (inPrice != null && outPrice != null) {
                                        parts += "$" + poolPrice(inPrice) + " in, $" + poolPrice(outPrice) + " out per million"
                                    }
                                    Text(parts.joinToString(" · "))
                                }
                                else -> Note(state.reason)
                            }
                            state?.let { Note("Checked " + callFmt.format(Date(it.checkedAt))) }
                        }
                    }
                }
            }
            Note(if (lastRun == 0L) "It has not run yet. It runs by itself every night."
                else "Last full check: " + callFmt.format(Date(lastRun)))
        }
    }
}
