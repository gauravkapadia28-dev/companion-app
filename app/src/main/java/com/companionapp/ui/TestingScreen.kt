package com.companionapp.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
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
import com.companionapp.core.ReplayRunner
import com.companionapp.core.Simulation
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private val when_ = SimpleDateFormat("d MMM HH:mm", Locale.getDefault())
private fun pct(v: Double?) = v?.let { "${(it * 100).toInt()}%" } ?: "–"

/**
 * The two checks behind a change: the fixed test conversations replayed and compared with the last run,
 * and a simulated week on a fast clock scored by a reviewer. The reply model only changes after a replay.
 */
@Composable
fun TestingScreen(app: CompanionApp, onBack: () -> Unit) {
    val version by app.store.changes.collectAsState()
    val scope = rememberCoroutineScope()
    val runner = remember { ReplayRunner(app.engine) }
    val sim = remember { Simulation(app.engine, app.client) }
    val current = app.router.jobConfig("compose").model
    var model by remember { mutableStateOf(current) }
    var status by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    var showChat by remember { mutableStateOf(false) }
    val cfg = app.behaviour.testing

    Column(Modifier.fillMaxSize()) {
        TopBar("Testing", onBack = onBack)
        Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = 40.dp)) {
            status?.let { Note(it) }

            Section("Test conversations")
            Note("${cfg.cases.size} fixed messages are answered without touching the chat, then compared with the last run by a " +
                "reviewer model. Run it after a behaviour update, and before switching the reply model. About $0.01–0.03 a run.")
            Note("Reply model now: $current")
            Field("Model to test (OpenRouter id)", model, { model = it.trim() })
            OutlinedButton(enabled = !busy && model.isNotBlank(), onClick = {
                busy = true; status = "Replaying…"
                scope.launch {
                    status = runCatching { runner.run(model) }.fold({ "Done." }, { "Couldn't: ${it.message}" })
                    busy = false
                }
            }) { Text("Run the test conversations") }

            val runs = remember(version) { runner.runs() }
            runs.firstOrNull()?.let { r ->
                Card(Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
                    Column(Modifier.padding(12.dp)) {
                        Text("${when_.format(Date(r.at))}  ${r.model}  (behaviour ${r.behaviourVersion})", style = MaterialTheme.typography.labelMedium)
                        if (r.sameness != null) {
                            Text("Same as the last run: ${pct(r.sameness)}", style = MaterialTheme.typography.titleSmall)
                            if (r.summary.isNotBlank()) Text(r.summary)
                        } else Note("The first run, so nothing to compare with yet.")
                        r.styleNow.forEach { (k, v) ->
                            val before = r.styleBefore[k]
                            Note("$k: ${"%.2f".format(v)}" + (before?.let { "  (was ${"%.2f".format(it)})" } ?: ""))
                        }
                    }
                }
                val cases = cfg.cases.associateBy { it.id }
                r.results.forEach { res ->
                    Column(Modifier.padding(vertical = 4.dp)) {
                        Text("You: ${cases[res.caseId]?.message ?: res.caseId}", style = MaterialTheme.typography.bodySmall)
                        res.bubbles.forEach { Text("  $it") }
                        if (res.score != null || res.note.isNotBlank()) Note("  ${pct(res.score)} ${res.note}")
                    }
                }
                val reply = app.settings().replyModel ?: app.behaviour.models.jobs["compose"]?.model
                if (r.model != reply) {
                    val ok = (r.sameness ?: 0.0) >= cfg.replaySameMin || r.sameness == null
                    Note(if (ok) "This run looks safe to switch to." else "This run changed the replies a lot. Read them before switching.")
                    Button(onClick = {
                        app.saveSettings(app.settings().copy(replyModel = r.model))
                        status = "Reply model is now ${r.model}."
                    }) { Text(if (ok) "Switch the reply model to ${r.model.substringAfter('/')}" else "Switch anyway") }
                }
            }

            Section("A simulated week")
            Note("A copy of it lives a week in a few minutes on ${cfg.simModel}, with a stand-in texting it ${cfg.simSessions.size} times a day, " +
                "then a reviewer reads the week for replies at impossible times, repeated phrases, forgotten details and assistant-speak. " +
                "Your chat, memory and life are not touched. It spends at most $" + "%.2f".format(cfg.simBudgetUsd) +
                ", which counts against today's cap.")
            OutlinedButton(enabled = !busy, onClick = {
                busy = true; status = "Starting…"
                sim.progress = { status = "Simulating: $it" }
                scope.launch {
                    status = runCatching { sim.run() }.fold({ "Week done${it.stopped?.let { s -> ", $s" } ?: ""}." }, { "Couldn't: ${it.message}" })
                    busy = false
                }
            }) { Text("Simulate a week") }
            val reports = remember(version) { sim.reports() }
            reports.firstOrNull()?.let { r ->
                Card(Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
                    Column(Modifier.padding(12.dp)) {
                        Text("${when_.format(Date(r.at))}  ${r.days} days, ${r.messages} messages, $" + "%.3f".format(r.costUsd),
                            style = MaterialTheme.typography.labelMedium)
                        Text("Realism: ${pct(r.score)}", style = MaterialTheme.typography.titleSmall)
                        if (r.summary.isNotBlank()) Text(r.summary)
                        r.flags.forEach { f -> Note("• ${f.what}: ${f.detail}") }
                    }
                }
                OutlinedButton(onClick = { showChat = !showChat }) { Text(if (showChat) "Hide the week's chat" else "Read the week's chat") }
                if (showChat) {
                    Text(r.transcript, style = MaterialTheme.typography.bodySmall)
                    if (r.diary.isNotBlank()) { Section("Its diary that week"); Text(r.diary, style = MaterialTheme.typography.bodySmall) }
                }
            }
        }
    }
}
