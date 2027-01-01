package com.companionapp.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import com.companionapp.CompanionApp
import com.companionapp.core.CapReachedException
import com.companionapp.core.CharacterCard
import com.companionapp.core.Effect
import com.companionapp.core.HistoryText
import com.companionapp.core.ProviderRole
import com.companionapp.core.ProviderServices
import com.companionapp.core.ShapingDraft
import com.companionapp.core.SuggestFields
import com.companionapp.core.TextDiff
import com.companionapp.core.WhoDraftStore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private val whenFmt = SimpleDateFormat("d MMM, HH:mm", Locale.getDefault())

/** When something happened, for History and the messages a screen shows: "14 Dec, 10:05". */
internal fun whenText(at: Long) = whenFmt.format(Date(at))

/**
 * Describe a change (step 23, flow F15): one box and Propose. The work carries on in the app's scope if
 * you leave, and their page shows "A change is ready to apply" when it's done. An open draft is reviewed
 * on Check what this changes.
 */
@Composable
fun DescribeChangeScreen(app: CompanionApp, onBack: () -> Unit, onCheck: () -> Unit) {
    val version by app.store.changes.collectAsState()
    val ev = app.engine.evolution
    var request by remember { mutableStateOf("") }
    var working by remember { mutableStateOf(false) }
    var problem by remember { mutableStateOf<String?>(null) }
    var here by remember { mutableStateOf(true) }
    DisposableEffect(Unit) { onDispose { here = false } }
    val open = remember(version) { ev.drafts().firstOrNull { it.status == "open" } }
    val card = remember(version) { app.engine.character() }
    val name = app.engine.name(card)
    val helpService = app.roles.assignment(ProviderRole.HELP)?.let { ProviderServices.byId(it.service) }

    Column(Modifier.fillMaxSize()) {
        TopBar("Edit with AI", onBack = onBack)
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = 40.dp)) {
            if (open != null) {
                Card(Modifier.fillMaxWidth().padding(vertical = 8.dp).clickable { onCheck() }) {
                    Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("A change is ready to apply")
                            Note(if (open.summary.isNotBlank()) open.summary else "You asked: ${open.request}")
                        }
                        Text("›", style = MaterialTheme.typography.titleLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(start = 8.dp))
                    }
                }
            }
            Note("Say in your own words what you'd like different about $name: their job, a sibling's name, a habit, " +
                "how they talk. Nothing changes until you've seen every knock-on effect and pressed Apply.")
            Note("Edit with AI uses ${helpService?.name ?: "In-app help"} and makes a paid call that counts toward today's cap.")
            Field("Edit with AI", request, { request = it; problem = null }, minLines = 3,
                hint = "She's taken up climbing and goes twice a week")
            Button(enabled = request.isNotBlank() && !working, modifier = Modifier.padding(top = 8.dp), onClick = {
                val r = request
                working = true
                problem = null
                app.scope.launch {
                    val ok = try {
                        ev.shape(r)
                        true
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: CapReachedException) {
                        problem = "Today's cap of " + '$' + "%.2f".format(e.cap) + " is reached. It resets at midnight."
                        false
                    } catch (e: com.companionapp.core.NoProviderException) {
                        problem = e.message
                        false
                    } catch (_: Exception) {
                        problem = "Couldn't work that out. Try again."
                        false
                    } finally {
                        working = false
                    }
                    if (ok) {
                        request = ""
                        // Still on this screen: open the review. If you left, their page offers it instead.
                        if (here) onCheck()
                    }
                }
            }) { Text(if (working) "Working it out…" else "Propose") }
            problem?.let { Note(it) }
        }
    }
}

/**
 * Check what this changes (step 23, flows F14 and F15): the field changes first, each with Accept, Skip
 * and Edit, then the knock-on effects, each with its option chips, Confirm this choice and Explain or
 * correct this one. Apply sits in a bar pinned to the bottom ("Apply · 2 left to confirm") and stays
 * disabled until nothing is left to confirm; Drop draft sits in the overflow and asks first.
 */
@Composable
fun CheckDraftScreen(app: CompanionApp, onBack: () -> Unit, onHistory: () -> Unit, onApplied: () -> Unit) {
    val version by app.store.changes.collectAsState()
    val ev = app.engine.evolution
    val messages = LocalBottomMessages.current
    val d = remember(version) { ev.drafts().firstOrNull { it.status == "open" } }
    if (d == null) {
        LaunchedEffect(Unit) { onBack() }
        return
    }
    val card = remember(version) { app.engine.character() }
    var editing by remember(d.id) { mutableStateOf<String?>(null) }
    var input by remember(d.id) { mutableStateOf("") }
    var revising by remember(d.id) { mutableStateOf(false) }
    var askingBusy by remember(d.id) { mutableStateOf(false) }
    var dropping by remember(d.id) { mutableStateOf(false) }
    var problem by remember(d.id) { mutableStateOf<String?>(null) }
    // Round 4, A5a: saved paths that changed since the draft was made must be reviewed again, never overwritten.
    val conflicts = remember(d.id, version) { ev.draftConflicts(d.id) }

    Column(Modifier.fillMaxSize()) {
        TopBar("Review changes", onBack = onBack) {
            OverflowMenu(listOf("Drop draft" to { dropping = true }), enabled = !revising && !askingBusy)
        }
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = 24.dp)) {
            Section(d.summary.ifBlank { "Your edits" })
            d.notes.forEach { Note(it) }
            if (d.request.isNotBlank()) Note("You asked: ${d.request}")
            if (d.edits.isEmpty() && d.cardAfter.isBlank()) Note("No field would change. Drop this draft and try saying it another way.")
            if ((d.keptEdits().isNotEmpty() || (d.edits.isEmpty() && d.cardAfter.isNotBlank())) &&
                card.profileText.isNotBlank() && card.profileSource.isNotBlank()) {
                Note("Applying these changes will make the Shareable summary out of date. You can redraft it afterward.")
            }
            if (conflicts.isNotEmpty()) {
                Section("Changed since this draft was made")
                Note("These saved fields changed after the draft was made. Nothing is applied until you choose one for each.")
                conflicts.forEach { c ->
                    Card(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
                        Column(Modifier.padding(12.dp)) {
                            Text(HistoryText.fieldLabel(c.field), style = MaterialTheme.typography.labelLarge)
                            Note("Saved now: ${c.saved.ifBlank { "(empty)" }}")
                            Note("This draft: ${c.proposed.ifBlank { "(empty)" }}")
                            Row {
                                TextButton(enabled = !revising && !askingBusy, onClick = {
                                    problem = null
                                    ev.rebaseDraftField(d.id, c.field, keepProposed = true)
                                }) { Text("Keep my edit") }
                                TextButton(enabled = !revising && !askingBusy, onClick = {
                                    problem = null
                                    ev.rebaseDraftField(d.id, c.field, keepProposed = false)
                                }) { Text("Use saved value") }
                            }
                        }
                    }
                }
            }
            d.edits.forEach { (field, value) ->
                Card(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
                    Column(Modifier.padding(12.dp)) {
                        val label = HistoryText.fieldLabel(field)
                        Text(label, style = MaterialTheme.typography.labelLarge)
                        FieldDiff(d.before[field] ?: fieldValue(card, field), value)
                        val skipped = field in d.skipped
                        ChipGroup {
                            FilterChip(selected = !skipped, enabled = !revising, onClick = { ev.setFieldDecision(d.id, field, true) }, label = { Text("Accept") })
                            FilterChip(selected = skipped, enabled = !revising, onClick = { ev.setFieldDecision(d.id, field, false) }, label = { Text("Skip") })
                            TextButton(enabled = editing == null && !revising, onClick = { input = value; editing = field }) { Text("Edit") }
                        }
                        if (editing == field) {
                            Field("Proposed $label", input, { input = it }, minLines = 2)
                            Row {
                                TextButton(enabled = !revising, onClick = {
                                    val revised = input
                                    revising = true
                                    problem = null
                                    // The work carries on in the app's scope if you leave the screen.
                                    app.scope.launch {
                                        val got = try { ev.editDraftField(d.id, field, revised) } catch (e: CancellationException) { throw e } catch (e: Exception) { problem = com.companionapp.core.RoleText.callProblem(e); null }
                                        revising = false
                                        if (got == null) problem = problem ?: "The draft changed. Try saving again."
                                        else editing = null
                                    }
                                }) { Text(if (revising) "Working…" else "Save") }
                                TextButton(enabled = !revising, onClick = { editing = null }) { Text("Cancel") }
                            }
                        }
                    }
                }
            }
            if (d.extraLines.isNotEmpty()) {
                Section("What else changes")
                Note("Changed commitments, affected facts, and the values a changed tag sets or moves. They save with this change.")
                d.extraLines.forEach { Text(it, modifier = Modifier.padding(vertical = 2.dp)) }
            }
            val hasKeptEdits = d.keptEdits().isNotEmpty()
            val effects = if (hasKeptEdits) d.effects else emptyList()
            Section(if (effects.isEmpty()) "Knock-on effects: none to confirm" else "Knock-on effects (${effects.size})")
            if (effects.isNotEmpty()) Note("Pick what happens to each. Messages they already sent are never rewritten; you choose whether they treat them as always true or own them as a mix-up. To explain something, write it and press Ask again.")
            effects.forEach { e -> EffectCard(app, d, e, enabled = !revising && !askingBusy, onBusy = { askingBusy = it }, onProblem = { problem = it }) }
            if (d.edits.isNotEmpty() && !hasKeptEdits) Note("Accept a field to apply a change, or drop this draft.")
            problem?.let { Note(it) }
        }
        val hasKeptEdits = d.keptEdits().isNotEmpty() || (d.edits.isEmpty() && d.cardAfter.isNotBlank())
        val waiting = ev.unconfirmed(d).size
        val ready = hasKeptEdits && waiting == 0 && conflicts.isEmpty() && editing == null && !revising && !askingBusy
        Surface(tonalElevation = 3.dp) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Button(enabled = ready, onClick = {
                    val attempt = runCatching { ev.applyDraft(d.id) { WhoDraftStore.retireApplied(app.store, d) } }
                    val cs = attempt.getOrNull()
                    if (attempt.isFailure) {
                        // A persistence failure is distinct from an unavailable preview: the draft stays.
                        problem = "Couldn't save that. Your draft is still here; try again."
                    } else if (cs == null) {
                        problem = if (ev.draftConflicts(d.id).isNotEmpty())
                            "Some saved fields changed since this draft was made. Review them again before applying."
                        else "Nothing to apply."
                    } else {
                        messages.show("Changed", "See history") { onHistory() }
                        onApplied()
                    }
                }) { Text(if (waiting > 0) "Apply · $waiting left to confirm" else "Apply") }
            }
        }
    }
    if (dropping) {
        AlertDialog(
            onDismissRequest = { dropping = false },
            title = { Text("Drop this draft?") },
            text = { Text("Nothing in it is applied, and what you described is gone. You can always describe it again.") },
            confirmButton = {
                TextButton(onClick = {
                    var newerKept = false
                    val attempt = runCatching { ev.dropDraft(d.id) { newerKept = !WhoDraftStore.retireDropped(app.store, d) } }
                    dropping = false
                    if (attempt.isFailure) problem = "Couldn't drop that. Your draft is still here; try again."
                    else {
                        if (newerKept) messages.show("Dropped. What you typed since then is still under Who they are.")
                        onApplied()
                    }
                }) { Text("Drop draft") }
            },
            dismissButton = { TextButton(onClick = { dropping = false }) { Text("Keep it") } },
        )
    }
}

/** One knock-on effect: what it touches, what it says now, what would change, the choices to keep, replace or remove it. */
@Composable
private fun EffectCard(app: CompanionApp, d: ShapingDraft, e: Effect, enabled: Boolean,
                       onBusy: (Boolean) -> Unit, onProblem: (String?) -> Unit) {
    val ev = app.engine.evolution
    var clar by remember(e.id) { mutableStateOf(e.clarification) }
    Card(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
        Column(Modifier.padding(12.dp)) {
            Text(HistoryText.effectTarget(e.target), style = MaterialTheme.typography.labelLarge)
            Note(e.current)
            Text(e.what)
            ChipGroup {
                e.options.forEachIndexed { i, o ->
                    FilterChip(selected = e.chosen == i, enabled = enabled, onClick = { ev.choose(d.id, e.id, i) }, label = { Text(o.label) })
                }
            }
            e.options.getOrNull(e.chosen)?.takeIf { it.action == "replace" }?.let { o ->
                if (o.newText.isNotBlank()) Note("Becomes: ${o.newText}")
                if (o.fields.isNotEmpty()) Note("Becomes: " + o.fields.entries.joinToString("; ") { "${it.key}: ${it.value}" })
            }
            if (e.confirmed) Note("Confirmed: ${e.options.getOrNull(e.chosen)?.label ?: ""}")
            else TextButton(enabled = enabled, onClick = { ev.choose(d.id, e.id, e.chosen) }) { Text("Confirm this choice") }
            Field("Explain or correct this one", clar, { clar = it }, minLines = 1)
            OutlinedButton(enabled = clar.isNotBlank() && clar != e.clarification && enabled, onClick = {
                val c = clar
                onBusy(true)
                onProblem(null)
                app.scope.launch {
                    var why: String? = null
                    val got = try { ev.clarify(d.id, e.id, c) } catch (ex: CancellationException) { throw ex } catch (ex: Exception) {
                        why = com.companionapp.core.RoleText.callProblem(ex)
                        null
                    }
                    onBusy(false)
                    if (got == null) onProblem(why ?: "The draft or effect changed. Your clarification wasn't saved.")
                }
            }) { Text("Ask again") }
        }
    }
}

private const val DIFF_NEWLINE = "\u0001"

/** Before and after, word by word: removed words struck through, new words in bold, line breaks kept. */
@Composable
private fun FieldDiff(before: String, after: String) {
    fun marked(s: String) = s.replace("\r\n", "\n").replace('\r', '\n').replace("\n", " $DIFF_NEWLINE ")
    val words = remember(before, after) { TextDiff.words(marked(before), marked(after)) }
    val removed = SpanStyle(textDecoration = TextDecoration.LineThrough, color = MaterialTheme.colorScheme.error)
    val added = SpanStyle(fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.primary)

    Text(buildAnnotatedString {
        append("Before:")
        if (before.isBlank()) append(" (empty)")
        var lineStart = false
        words.forEach { (op, word) ->
            if (op != '+') {
                if (word == DIFF_NEWLINE) { append('\n'); lineStart = true }
                else {
                    if (!lineStart) append(' ')
                    if (op == '-') withStyle(removed) { append(word) } else append(word)
                    lineStart = false
                }
            }
        }
    })
    Text(buildAnnotatedString {
        append("After:")
        if (after.isBlank()) append(" (empty)")
        var lineStart = false
        words.forEach { (op, word) ->
            if (op != '-') {
                if (word == DIFF_NEWLINE) { append('\n'); lineStart = true }
                else {
                    if (!lineStart) append(' ')
                    if (op == '+') withStyle(added) { append(word) } else append(word)
                    lineStart = false
                }
            }
        }
    })
}

private fun fieldValue(c: CharacterCard, k: String): String = when (k) {
    "stage" -> c.stage
    "samples" -> c.samples
    "neverWords" -> c.neverWords
    "neverDo" -> c.neverDo
    "relationshipKind" -> c.relationshipKind
    "tags" -> c.tags
    "neverCallMe" -> c.neverCallMe
    "replyPace" -> c.replyPace
    "textsFirst" -> c.textsFirst
    "fixTypos" -> c.fixTypos
    "usualMood" -> c.usualMood
    else -> SuggestFields.value(c, k)
}
