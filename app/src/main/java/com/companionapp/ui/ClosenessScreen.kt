package com.companionapp.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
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
import com.companionapp.core.UsNote
import com.companionapp.core.UsNotes
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

private val STAGES = listOf(
    Triple("early", "Early", "Still getting to know each other."),
    Triple("middle", "Middle", "Comfortable with shared history."),
    Triple("close", "Close", "Deeply familiar shorthand."),
)

private fun stageLabel(key: String) = STAGES.firstOrNull { it.first == key }?.second
    ?: key.replaceFirstChar { it.uppercase() }

private fun reading(value: Double) = String.format(Locale.US, "%.1f", value * 100)

/**
 * Closeness (step 20, flow F20), a Choices screen: the stage in words, the four readings with a sentence
 * each, How fast you can get close (moved from Settings) and Start over from a stage (moved from the
 * Studio), which asks first because closeness restarts from there.
 */
@Composable
fun ClosenessScreen(app: CompanionApp, onBack: () -> Unit) {
    val version by app.store.changes.collectAsState()
    val choices = rememberChoices(app)
    val messages = LocalBottomMessages.current
    val ev = app.engine.evolution
    val b = remember(version) { ev.bond() }
    val stage = remember(version) { ev.stage() }
    val settings = remember(version) { app.settings() }
    val closeness = settings.maxDailyCloseness ?: app.behaviour.evolution.maxDailyGain
    var customCap by remember(closeness) { mutableStateOf(closeness.coerceIn(0.0, 0.05)) }
    fun atStart(st: String): Boolean {
        val start = ev.startFor(st)
        fun same(v: Double) = abs(v - start) < 1e-6
        return same(b.familiarity) && same(b.trust) && same(b.warmth) && same(b.playfulness)
    }
    fun resetIsNoOp(st: String) = stage == st && b.fromStage == st && atStart(st)
    var asking by rememberSaveable { mutableStateOf<String?>(null) }
    var editingNote by remember { mutableStateOf<UsNote?>(null) }
    var removingNote by remember { mutableStateOf<UsNote?>(null) }
    var noteText by rememberSaveable { mutableStateOf("") }
    ChoicesScreen("Closeness", onBack) {
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = 40.dp)) {
            Section("How close you are: $stage")
            Note("Closeness grows from real conversations, more when something personal is shared or a joke lands, and cools a little when you're apart for a while. It is never shown to them as numbers; it only picks how they talk to you.")
            Reading("Familiarity", b.familiarity, "How much of each other's everyday life you know.")
            Reading("Trust", b.trust, "Whether you'd tell them something you wouldn't tell anyone else.")
            Reading("Warmth", b.warmth, "How fond of you they are right now.")
            Reading("Playfulness", b.playfulness, "How much you joke around together.")
            Note("Started from: ${b.fromStage}" + if (b.updatedOn.isNotBlank()) " · last moved ${b.updatedOn}" else "")

            // Round 4, A8: approved relationship notes live here as separate dated entries, editable and removable.
            Section("About us")
            val notes = remember(version) { UsNotes.all(app.store) }
            if (notes.isEmpty()) Note("Notes you approve in Companion 2 about the two of you appear here.")
            val dayFmt = remember { SimpleDateFormat("d MMM yyyy", Locale.getDefault()) }
            notes.forEach { note ->
                androidx.compose.foundation.layout.Column(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
                    Text(note.text)
                    Note(dayFmt.format(Date(note.at)))
                    Row {
                        TextButton(onClick = { editingNote = note; noteText = note.text }) { Text("Edit") }
                        TextButton(onClick = { removingNote = note }) { Text("Remove") }
                    }
                }
            }

            Section("How fast you can get close")
            ChipGroup {
                listOf("Freeze (0)" to 0.0, "Slow" to 0.006, "Normal" to 0.012, "Fast" to 0.024).forEach { (label, v) ->
                    FilterChip(selected = abs(closeness - v) < 0.0005,
                        onClick = { choices.saveSettings { it.copy(maxDailyCloseness = v) } }, label = { Text(label) })
                }
            }
            Text("Custom daily cap: ${String.format(Locale.US, "%.3f", customCap)}",
                style = MaterialTheme.typography.labelLarge)
            Slider(
                value = customCap.toFloat(),
                onValueChange = { x ->
                    customCap = (x.toDouble() * 1000).roundToInt().coerceIn(0, 50) / 1000.0
                },
                onValueChangeFinished = {
                    choices.saveSettings { it.copy(maxDailyCloseness = customCap.coerceIn(0.0, 0.05)) }
                },
                valueRange = 0f..0.05f,
                modifier = Modifier.fillMaxWidth(),
            )
            Note("How much the four readings can rise in one day. Changing this leaves today's closeness as it is; 0 freezes growth.")

            Section("Start over from a stage")
            Note("Closeness restarts from the stage you pick, and it asks first.")
            ChipGroup {
                STAGES.forEach { (st, label, _) ->
                    FilterChip(
                        selected = stage == st,
                        enabled = !resetIsNoOp(st),
                        onClick = { asking = st },
                        label = { Text(label) },
                    )
                }
            }
            STAGES.forEach { (_, label, description) -> Note("$label: $description") }
        }
    }
    editingNote?.let { note ->
        AlertDialog(
            onDismissRequest = { editingNote = null },
            title = { Text("Edit this note?") },
            text = { OutlinedTextField(value = noteText, onValueChange = { if (it.length <= 240) noteText = it },
                label = { Text("About us") }, modifier = Modifier.fillMaxWidth()) },
            confirmButton = {
                TextButton(enabled = noteText.isNotBlank(), onClick = {
                    val prev = UsNotes.get(app.store, note.id) ?: note
                    UsNotes.edit(app.store, note.id, noteText, app.clock.now())
                    editingNote = null
                    messages.show("Saved", "Undo") { UsNotes.restore(app.store, prev) }
                }) { Text("Save") }
            },
            dismissButton = { TextButton(onClick = { editingNote = null }) { Text("Cancel") } },
        )
    }
    removingNote?.let { note ->
        AlertDialog(
            onDismissRequest = { removingNote = null },
            title = { Text("Remove this note?") },
            text = { Text("It leaves About us and the replies that use it. Messages already sent stay as they are.") },
            confirmButton = {
                TextButton(onClick = {
                    val prev = UsNotes.get(app.store, note.id) ?: note
                    UsNotes.remove(app.store, note.id)
                    removingNote = null
                    messages.show("Removed", "Undo") { UsNotes.restore(app.store, prev) }
                }) { Text("Remove") }
            },
            dismissButton = { TextButton(onClick = { removingNote = null }) { Text("Cancel") } },
        )
    }
    asking?.let { st ->
        val label = stageLabel(st)
        AlertDialog(
            onDismissRequest = { asking = null },
            title = { Text("Start over from $label?") },
            text = {
                Column {
                    Text("Closeness restarts from the $label stage: the four readings go back to where that stage starts. This applies at once, and Undo puts it back.")
                    Note("Familiarity ${reading(b.familiarity)} → ${reading(ev.startFor(st))}")
                }
            },
            confirmButton = {
                TextButton(enabled = !resetIsNoOp(st), onClick = {
                    asking = null
                    choices.saveCard { it.copy(stage = st) }
                }) { Text("Start over from $label") }
            },
            dismissButton = { TextButton(onClick = { asking = null }) { Text("Cancel") } },
        )
    }
}

@Composable
private fun Reading(label: String, value: Double, meaning: String) {
    Column(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
        Text("$label: ${reading(value)} of 100")
        LinearProgressIndicator(progress = { value.toFloat().coerceIn(0f, 1f) }, modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp))
        Note(meaning)
    }
}
