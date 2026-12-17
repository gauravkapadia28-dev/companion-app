package com.companionapp.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.companionapp.CompanionApp
import com.companionapp.core.Memory
import com.companionapp.core.Recollection
import com.companionapp.core.Words
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private val day = SimpleDateFormat("d MMM yyyy", Locale.getDefault())

/** Everything it remembers, where each came from, and your corrections, pins and deletions. */
@Composable
fun MemoryScreen(app: CompanionApp, onBack: () -> Unit, focus: String? = null) {
    val version by app.store.changes.collectAsState()
    var tab by remember { mutableStateOf(0) }
    var query by remember { mutableStateOf(focus.orEmpty()) }
    var editing by remember { mutableStateOf<Memory?>(null) }
    var adding by remember { mutableStateOf(false) }
    val keeper = app.engine.memory
    fun reembed() = app.scope.launch { runCatching { keeper.embedMissing() } }

    Column(Modifier.fillMaxSize()) {
        TopBar("Memory", onBack = onBack) {
            TextButton(onClick = { adding = true }) { Text("Add") }
        }
        Row(Modifier.padding(horizontal = 12.dp).horizontalScroll(rememberScrollState())) {
            listOf("What it knows", "Conversations", "Deleted").forEachIndexed { i, label ->
                FilterChip(selected = tab == i, onClick = { tab = i }, label = { Text(label) }, modifier = Modifier.padding(end = 8.dp))
            }
        }
        if (tab == 0) Column(Modifier.padding(horizontal = 12.dp)) { Field("Search", query, { query = it }) }

        when (tab) {
            0 -> {
                val now = app.clock.now()
                val mems = remember(version) { app.store.memories() }
                val shown = mems.filter { query.isBlank() || Words.overlap(query, it.about + " " + it.text) > 0 ||
                        (it.about + " " + it.text).contains(query, ignoreCase = true) }
                    .sortedWith(compareByDescending<Memory> { it.pinned }.thenByDescending { it.updatedAt })
                LazyColumn(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                    if (shown.isEmpty()) item {
                        Note(if (mems.isEmpty()) "Nothing yet. It writes down what matters after a conversation has been quiet for half an hour, and tidies up overnight." else "Nothing matches.")
                    }
                    items(shown, key = { it.id }) { m ->
                        val r = keeper.forgetting.recollection(m, now, app.clock.zone())
                        Card(Modifier.fillMaxWidth().padding(vertical = 4.dp).clickable { editing = m }) {
                            Column(Modifier.padding(12.dp)) {
                                Text(m.text)
                                Note(listOfNotNull(
                                    m.kind + (if (m.about.isNotBlank()) " · ${m.about}" else ""),
                                    "learned ${day.format(Date(m.createdAt))} " + when (m.source) {
                                        Memory.SOURCE_YOU -> "from you, here"
                                        Memory.SOURCE_CURATOR -> "worked out overnight"
                                        else -> "from your chat"
                                    },
                                    "importance ${m.importance}",
                                    m.eventAt?.let { "on ${day.format(Date(it))}" },
                                ).joinToString(" · "))
                                Note(listOfNotNull(
                                    when (r) {
                                        Recollection.SURE -> "remembers this clearly"
                                        Recollection.HEDGE -> "would check this lightly"
                                        Recollection.ASK_AGAIN -> "would ask you again today"
                                    },
                                    "pinned".takeIf { m.pinned }, "never forget".takeIf { m.neverForget },
                                    "protected".takeIf { m.protected && app.settings().protectSensitiveMemories },
                                ).joinToString(" · "))
                            }
                        }
                    }
                }
            }
            1 -> {
                val sums = remember(version) { app.store.summaries().sortedByDescending { it.start } }
                LazyColumn(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                    if (sums.isEmpty()) item { Note("Daily summaries appear after the nightly pass; weekly and monthly ones follow as weeks and months end.") }
                    items(sums, key = { it.id }) { s ->
                        Card(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
                            Column(Modifier.padding(12.dp)) {
                                Text(when (s.period) {
                                    "day" -> day.format(Date(s.start))
                                    else -> "${s.period.replaceFirstChar { it.uppercase() }} of ${day.format(Date(s.start))}"
                                }, style = MaterialTheme.typography.labelLarge)
                                if (s.needsRewrite) Note("Left out of its memory until it's rewritten tonight, because it mentions something you deleted.")
                                else Text(s.text)
                            }
                        }
                    }
                }
            }
            else -> {
                val tombs = remember(version) { app.store.tombstones().sortedByDescending { it.deletedAt } }
                LazyColumn(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                    item { Note("Things you deleted. It won't learn these, or anything like them, again unless you allow it.") }
                    items(tombs, key = { it.id }) { t ->
                        Card(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
                            Column(Modifier.padding(12.dp)) {
                                Text(t.text)
                                Note("deleted ${day.format(Date(t.deletedAt))}")
                                TextButton(onClick = { keeper.allowAgain(t.id) }) { Text("Let it learn this again") }
                            }
                        }
                    }
                }
            }
        }
    }

    editing?.let { m -> EditMemory(app, m, onDone = { editing = null; reembed() }) }
    if (adding) AddMemory(app, onDone = { adding = false; reembed() })
}

@Composable
private fun EditMemory(app: CompanionApp, m: Memory, onDone: () -> Unit) {
    val keeper = app.engine.memory
    var text by remember { mutableStateOf(m.text) }
    var importance by remember { mutableStateOf(m.importance.toString()) }
    var pinned by remember { mutableStateOf(m.pinned) }
    var never by remember { mutableStateOf(m.neverForget) }
    var confirmDelete by remember { mutableStateOf(false) }
    val sources = remember(m.id) {
        val ids = m.sourceIds.toSet()
        if (ids.isEmpty()) emptyList() else app.store.messagesAfter((ids.min()) - 1).filter { it.id in ids }.take(4)
    }
    val derived = remember(m.id) { keeper.withDerived(m.id).size - 1 }

    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("Delete this memory?") },
            text = {
                Text("It will forget \"${m.text}\"" +
                    (if (derived > 0) " and $derived thing${if (derived == 1) "" else "s"} it worked out from it" else "") +
                    ", and won't learn it again from your chats. Summaries that mention it are rewritten tonight. This can't be undone.")
            },
            confirmButton = { TextButton(onClick = { keeper.delete(m.id); confirmDelete = false; onDone() }) { Text("Delete") } },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("Keep it") } },
        )
        return
    }
    AlertDialog(
        onDismissRequest = onDone,
        title = { Text("Memory") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Field("What it remembers", text, { text = it }, minLines = 2)
                Field("Importance, 1 to 10", importance, { importance = it.filter(Char::isDigit).take(2) })
                SwitchRow("Pin it (always in mind)", pinned) { pinned = it }
                SwitchRow("Never forget this", never) { never = it }
                if (sources.isNotEmpty()) {
                    Text("Where it came from", style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(top = 8.dp))
                    sources.forEach { Note("${day.format(Date(it.createdAt))}: \"${it.text}\"") }
                }
                OutlinedButton(onClick = { confirmDelete = true }, modifier = Modifier.padding(top = 8.dp)) { Text("Delete…") }
            }
        },
        confirmButton = {
            Button(onClick = {
                keeper.edit(m.id, text, importance.toIntOrNull() ?: m.importance, pinned, never)
                onDone()
            }, enabled = text.isNotBlank()) { Text("Save") }
        },
        dismissButton = { TextButton(onClick = onDone) { Text("Cancel") } },
    )
}

@Composable
private fun AddMemory(app: CompanionApp, onDone: () -> Unit) {
    var text by remember { mutableStateOf("") }
    var about by remember { mutableStateOf("") }
    var kind by remember { mutableStateOf(Memory.KIND_FACT) }
    var importance by remember { mutableStateOf("6") }
    AlertDialog(
        onDismissRequest = onDone,
        title = { Text("Tell it something to remember") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Field("What to remember (about you, in the third person)", text, { text = it }, minLines = 2,
                    hint = "Their sister Meera lives in Pune")
                Field("Who or what it concerns", about, { about = it })
                Row(Modifier.horizontalScroll(rememberScrollState())) {
                    Memory.KINDS.filter { it != Memory.KIND_SHARED }.forEach { k ->
                        FilterChip(selected = kind == k, onClick = { kind = k }, label = { Text(k) }, modifier = Modifier.padding(end = 6.dp))
                    }
                }
                Field("Importance, 1 to 10", importance, { importance = it.filter(Char::isDigit).take(2) })
            }
        },
        confirmButton = {
            Button(enabled = text.isNotBlank(), onClick = {
                app.engine.memory.addByYou(text, kind, about, importance.toIntOrNull() ?: 6)
                onDone()
            }) { Text("Save") }
        },
        dismissButton = { TextButton(onClick = onDone) { Text("Cancel") } },
    )
}
