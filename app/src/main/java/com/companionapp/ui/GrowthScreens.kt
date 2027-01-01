package com.companionapp.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.companionapp.CompanionApp
import com.companionapp.core.ChangeSet
import com.companionapp.core.HistoryText
import com.companionapp.core.ModelNames
import com.companionapp.core.Proposal
import com.companionapp.core.ProposalCheck
import java.time.LocalDate
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/**
 * Try a message (step 23, flow F16), merged with the old Compare replies: say how they would answer,
 * without anything being sent or remembered. A waiting change shows a second answer, "After the waiting
 * change"; Compare models adds one answer per trial model, labelled with its friendly name.
 */
@Composable
fun TryMessageScreen(app: CompanionApp, onBack: () -> Unit, compareInitially: Boolean = false) {
    val version by app.store.changes.collectAsState()
    val ev = app.engine.evolution
    val open = remember(version) { ev.drafts().firstOrNull { it.status == "open" && it.edits.isNotEmpty() } }
    val trial = remember { app.behaviour.models.replyTrialModels }
    val model = app.engine.settings().replyModel ?: app.behaviour.models.jobs["compose"]?.model ?: "z-ai/glm-5.3-flash"
    var text by rememberSaveable { mutableStateOf("Hi, it was nice meeting you at the reading club. Want to grab a coffee this weekend?") }
    var compare by rememberSaveable { mutableStateOf(compareInitially) }
    var running by remember { mutableStateOf(false) }
    var job by remember { mutableStateOf<Job?>(null) }
    var answer by remember { mutableStateOf<String?>(null) }
    var after by remember { mutableStateOf<String?>(null) }
    var compared by remember { mutableStateOf<List<Triple<String, String, String?>>>(emptyList()) }

    val recipients: List<String> = if (compare) trial else listOf(model)
    val estimatedUsd: Double = remember(text, recipients, version) { app.router.estimatePreview(text, recipients.size) }

    Column(Modifier.fillMaxSize()) {
        TopBar("Try a message", onBack = onBack)
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = 40.dp)) {
            Note("Standard Try sends ONLY the sample text above. 'Preview with waiting change' also sends your draft character card and voice (separate cost). Nothing is remembered.")
            Field("Your message", text, { text = it }, minLines = 2)
            SwitchRow("Compare models", compare) { if (it && !compare) { after = null }; compare = it }
            if (compare) Note("One answer from each trial model: " + trial.joinToString(", ") { ModelNames.friendly(it) } + ".")
            Note("Recipients: " + recipients.joinToString(", ") + ".")
            Note("Estimated cost for this sample: $" + String.format("%.4f", estimatedUsd) + " USD. This is only an estimate shown before sending; it has not been charged or reserved.")
            Row {
                Button(enabled = text.isNotBlank() && !running, modifier = Modifier.padding(top = 8.dp), onClick = {
                    val t = text
                    running = true
                    answer = null; after = null; compared = emptyList()
                    job = app.scope.launch {
                        suspend fun ask(tryModel: String, card: com.companionapp.core.CharacterCard? = null): Pair<String?, String?> =
                            runCatching { app.engine.preview(t, tryModel, card).joinToString("\n") to null }.getOrElse {
                                if (it is CancellationException) throw it
                                null to (com.companionapp.core.RoleText.callProblem(it) ?: "Couldn't get an answer.")
                            }
                        try {
                            if (compare) compared = trial.map { m ->
                                val (got, problem) = ask(m)
                                Triple(m, got ?: "", problem)
                            } else {
                                val (got, problem) = ask(model)
                                answer = got ?: problem ?: "Couldn't get an answer."
                            }
                        } catch (e: CancellationException) {
                            throw e
                        } finally {
                            running = false
                        }
                    }
                }) { Text(if (running) "Writing…" else "Try it") }
                if (running) TextButton(modifier = Modifier.padding(top = 8.dp), onClick = {
                    job?.cancel()
                    running = false
                }) { Text("Cancel") }
            }
            if (open != null && !compare && text.isNotBlank() && !running) {
                OutlinedButton(modifier = Modifier.padding(top = 8.dp), onClick = {
                    val t = text
                    running = true
                    after = null
                    job = app.scope.launch {
                        try {
                            after = runCatching { app.engine.preview(t, model, ev.cardWith(open.edits)).joinToString("\n") }.getOrElse {
                                if (it is CancellationException) throw it
                                com.companionapp.core.RoleText.callProblem(it) ?: "Couldn't get an answer."
                            }
                        } catch (e: CancellationException) {
                            throw e
                        } finally {
                            running = false
                        }
                    }
                }) { Text("Preview with waiting change") }
            }
            answer?.let { Section(if (compared.isEmpty()) "As it is now" else "As it is now, on " + ModelNames.friendly(model)); Text(it) }
            after?.let { Section("After the waiting change"); Text(it) }
            compared.forEach { (m, got, problem) ->
                Section(ModelNames.friendly(m))
                if (problem != null) Text(problem) else {
                    Text(got)
                    if (got.isNotBlank()) {
                        Button(onClick = {
                            val current = app.settings()
                            app.saveSettings(current.copy(replyModel = m))
                        }) { Text("Use this reply model") }
                    }
                }
            }
        }
    }
}
/**
 * Big changes (step 23, flow F17): each proposal waiting for your yes with what would change, why and the
 * lead-up, and Yes or No that act at once and show the outcome with Undo; then Coming up, Review now, and
 * the settings for how their life can change, which save at once.
 */
@Composable
fun BigChangesScreen(app: CompanionApp, onBack: () -> Unit) {
    val version by app.store.changes.collectAsState()
    val ev = app.engine.evolution
    val choices = rememberChoices(app)
    val messages = LocalBottomMessages.current
    val s = remember(version) { app.settings() }
    val all = remember(version) { ev.proposals() }
    val pending = all.filter { it.status == "pending" }
    val approved = all.filter { it.status == "approved" }
    val held = all.filter { it.status == ProposalCheck.REVIEW }
    var reviewing by remember { mutableStateOf(false) }
    var problem by remember { mutableStateOf<String?>(null) }

    fun decide(p: Proposal, yes: Boolean, startsOn: LocalDate? = null) {
        if (!yes) ev.decline(p.id)
        else if (!ev.approve(p.id, startsOn ?: ev.offeredStart(p))) {
            messages.show(ev.needingReview().firstOrNull { it.id == p.id }?.reviewReason ?: "Couldn't approve that one.")
            return
        }
        val now = ev.proposals().firstOrNull { it.id == p.id }
        val outcome = when {
            !yes -> "No: ${p.title}"
            now?.changeId != null -> "Yes, and it's done: ${p.title}"
            else -> "Yes: ${p.title}" + (now?.startsOn?.let { " starts on $it" } ?: "")
        }
        messages.show(outcome, "Undo") { ev.undoDecision(p.id) }
    }

    Column(Modifier.fillMaxSize()) {
        TopBar("Big changes", onBack = onBack)
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = 40.dp)) {
            Section("Waiting for you")
            if (pending.isEmpty()) Note("Nothing waiting. The weekly review may suggest changes in their life.")
            pending.forEach { p ->
                var startOverride by rememberSaveable(p.id) { mutableStateOf("") }
                Card(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
                    Column(Modifier.padding(12.dp)) {
                        Text(p.title, style = MaterialTheme.typography.titleSmall)
                        Note((if (p.size == "small") "Small" else "Big") + " · ${p.category}" + (p.startsOn?.let { " · from $it" } ?: ""))
                        if (p.why.isNotBlank()) Text(p.why)
                        p.edits.forEach { (k, v) -> Note(HistoryText.fieldLabel(k) + " becomes: $v") }
                        p.place?.let { Note("Stays in ${it.place} from ${it.start} to ${it.end}") }
                        p.story?.let { Note("Lead-up: $it") }
                        ev.offeredStart(p)?.let {
                            Note("That date has passed. Yes starts it on $it instead.")
                            DateField("Start date for Yes", startOverride, onChange = { startOverride = it })
                        }
                        Row(Modifier.padding(top = 4.dp)) {
                            Button(onClick = {
                                decide(p, true, runCatching { LocalDate.parse(startOverride) }.getOrNull())
                            }, modifier = Modifier.spoken("Yes to ${p.title}")) { Text("Yes") }
                            TextButton(onClick = { decide(p, false) }, modifier = Modifier.spoken("No to ${p.title}")) { Text("No") }
                        }
                    }
                }
            }

            if (held.isNotEmpty()) Section("Needs review")
            held.forEach { p ->
                Text(p.title, style = MaterialTheme.typography.titleSmall)
                Note(p.reviewReason)
                ChipGroup {
                    TextButton(modifier = Modifier.spoken("Check ${p.title} again"), onClick = {
                        if (ev.reconsider(p.id)) messages.show("It's waiting for your yes again.")
                        else messages.show("It still doesn't fit their life as it is now.")
                    }) { Text("Check again") }
                    TextButton(onClick = { decide(p, false) }, modifier = Modifier.spoken("No to ${p.title}")) { Text("No") }
                }
            }

            Section("Coming up")
            if (approved.isEmpty()) Note("Nothing coming up yet.")
            approved.forEach { Note("${it.title}, from ${it.startsOn}") }

            Section("Review now")
            Note("The weekly review runs by itself once a week. Running it now uses the model and counts against today's cap.")
            OutlinedButton(enabled = !reviewing, onClick = {
                reviewing = true
                problem = null
                app.scope.launch {
                    problem = try {
                        ev.review()
                        null
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        com.companionapp.core.RoleText.callProblem(e) ?: "Couldn't run the review this time. Try again."
                    } finally {
                        reviewing = false
                    }
                }
            }) { Text(if (reviewing) "Reviewing…" else "Review now") }
            problem?.let { Note(it) }

            Section("How their life can change")
            SwitchRow("Let them change over time", s.evolution) { v -> choices.saveSettings { it.copy(evolution = v) } }
            Note("Closeness, shared history, the weekly review and the monthly check.")
            SwitchRow("Apply small changes by themselves", s.autoApplySmall) { v -> choices.saveSettings { it.copy(autoApplySmall = v) } }
            Note("Small drifts apply at once, each one undoable in History. Off makes them wait for your yes too.")
            SwitchRow("Allow a breakup of their own relationship", s.allowBreakup) { v -> choices.saveSettings { it.copy(allowBreakup = v) } }
            SwitchRow("Allow a permanent move to another city", s.allowMove) { v -> choices.saveSettings { it.copy(allowMove = v) } }
            ChoiceNumberField("Big changes per year", (s.bigChangesPerYear ?: app.behaviour.evolution.bigPerYear).toString()) { t ->
                t.trim().toDoubleOrNull()?.takeIf { it.isFinite() }?.let { v ->
                    choices.saveSettings { it.copy(bigChangesPerYear = v.coerceIn(0.0, 12.0)) }
                }
            }
            Note("Roughly how many big changes of their own life a year. 0 means none.")
        }
    }
}

/** Yours together (step 23): inside jokes, rituals and firsts they noticed, each with Forget and Undo. */
@Composable
fun YoursTogetherScreen(app: CompanionApp, onBack: () -> Unit) {
    val version by app.store.changes.collectAsState()
    val ev = app.engine.evolution
    val messages = LocalBottomMessages.current
    val items = remember(version) { ev.sharedThings() }
    Column(Modifier.fillMaxSize()) {
        TopBar("Yours together", onBack = onBack)
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = 40.dp)) {
            Note("Inside jokes, rituals and firsts they noticed in your chats. They bring one back only when it fits. Forget any that don't feel right.")
            if (items.isEmpty()) Note("Nothing yet. These are picked up from your chats each night.")
            items.forEach { s ->
                Card(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
                    Column(Modifier.padding(12.dp)) {
                        Text(s.text)
                        Note(listOfNotNull(
                            s.type,
                            s.cue.takeIf { it.isNotBlank() }?.let { "\"$it\"" },
                            s.whenText.takeIf { it.isNotBlank() },
                            "since ${s.firstOn}",
                            if (s.times > 1) "${s.times} times" else null,
                        ).joinToString(" · "))
                        TextButton(onClick = {
                            ev.deleteShared(s.id)
                            messages.show("Forgotten", "Undo") { ev.saveShared(s) }
                        }) { Text("Forget") }
                    }
                }
            }
        }
    }
}

/**
 * History (step 23, flow F18): every change newest first, saying what changed, when, and where it came
 * from; Undo asks only when it would roll back a later change too, naming them, and otherwise undoes at
 * once and shows Undone (with what it kept, where a field had changed shape since).
 */
@Composable
fun HistoryScreen(app: CompanionApp, onBack: () -> Unit) {
    val version by app.store.changes.collectAsState()
    val ev = app.engine.evolution
    val messages = LocalBottomMessages.current
    val list = remember(version) { ev.history() }
    var asking by remember { mutableStateOf<Pair<ChangeSet, List<ChangeSet>>?>(null) }
    var separating by remember { mutableStateOf<ChangeSet?>(null) }
    var expandedIds by rememberSaveable { mutableStateOf(emptyList<String>()) }

    fun doUndo(cs: ChangeSet, assign: Map<String, String> = emptyMap()) {
        val r = ev.undoWithResult(cs.id, assign)
        val notes = listOfNotNull(HistoryText.skippedNote(r.skippedFields), HistoryText.skippedItemsNote(r.skippedItems))
            .joinToString(" ")
        when {
            !r.undone -> messages.show("Couldn't undo that one.")
            notes.isNotEmpty() -> messages.show("Undone. $notes")
            else -> messages.show("Undone")
        }
    }

    fun undo(cs: ChangeSet) {
        // Undoing a join separates two people, so it asks the same questions first.
        if (ev.separationForUndo(cs.id) != null) { separating = cs; return }
        val also = ev.undoAlsoUndoes(cs.id)
        if (also.isNotEmpty()) asking = cs to also else doUndo(cs)
    }

    Column(Modifier.fillMaxSize()) {
        TopBar("History", onBack = onBack)
        LazyColumn(Modifier.weight(1f).padding(horizontal = 12.dp)) {
            if (list.isEmpty()) item {
                Note("No changes yet. Changes from you, Describe a change and the weekly review appear here.")
            }
            items(list, key = { it.id }) { cs ->
                Card(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
                    Column(Modifier.padding(12.dp)) {
                        Text(cs.title, style = MaterialTheme.typography.titleSmall)
                        Note(whenText(cs.at) + " · " + HistoryText.sourceLabel(cs.source) + if (cs.undone) " · undone" else "")
                        val expanded = cs.id in expandedIds
                        (if (expanded) cs.lines else cs.lines.take(8)).forEach { Note(HistoryText.line(it)) }
                        if (cs.lines.size > 8) {
                            TextButton(onClick = {
                                expandedIds = if (expanded) expandedIds - cs.id else expandedIds + cs.id
                            }) { Text(if (expanded) "Show fewer" else "Show all ${cs.lines.size}") }
                        }
                        if (!cs.undone) TextButton(onClick = { undo(cs) }) { Text("Undo") }
                    }
                }
            }
        }
    }
    separating?.let { cs ->
        val joined = ev.separationForUndo(cs.id)?.parts?.firstOrNull()?.firstOrNull()
        if (joined != null) SeparateDialog(app, joined, "Undo this join?", onDismiss = { separating = null }) { assign ->
            separating = null
            doUndo(cs, assign)
        }
    }
    asking?.let { (cs, also) ->
        AlertDialog(
            onDismissRequest = { asking = null },
            title = { Text("Undo this change?") },
            text = {
                Text("Undoing \"${cs.title}\" also undoes later changes that depend on it: " +
                    also.joinToString("; ") { it.title } + ".")
            },
            confirmButton = { TextButton(onClick = { asking = null; doUndo(cs) }) { Text("Undo") } },
            dismissButton = { TextButton(onClick = { asking = null }) { Text("Keep them") } },
        )
    }
}
