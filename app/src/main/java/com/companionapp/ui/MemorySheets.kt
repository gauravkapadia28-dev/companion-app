package com.companionapp.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.companionapp.CompanionApp
import com.companionapp.core.DetailKind
import com.companionapp.core.Exclusion
import com.companionapp.core.Memory
import com.companionapp.core.MemoryDetail
import com.companionapp.core.UndoForget
import com.companionapp.core.Vectors
import com.companionapp.core.Words

private fun kindName(kind: DetailKind) = when (kind) {
    DetailKind.TIME -> "time"
    DetailKind.PLACE -> "place"
    DetailKind.NAME -> "name"
}

private fun detailKey(detail: MemoryDetail) = "${detail.kind.name}:${detail.value}"

private fun summaryMentionsFact(summary: String, fact: String): Boolean {
    val factTokens = Words.tokens(fact).toSet()
    if (factTokens.isEmpty()) return false
    val summaryTokens = Words.tokens(summary).toSet()
    return factTokens.intersect(summaryTokens).size.toDouble() / factTokens.size >= 0.5
}

private fun summaryNamesAbout(summary: String, about: String): Boolean {
    val name = about.trim()
    if (name.isEmpty() || !name.first().isUpperCase()) return false
    return Regex("\\b" + Regex.escape(name) + "\\b", RegexOption.IGNORE_CASE).containsMatchIn(summary)
}

/** A choice in a short list, read out as one item with its state. */
@Composable
private fun Choice(label: String, selected: Boolean, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().selectable(selected = selected, role = Role.RadioButton, onClick = onClick).padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically) {
        RadioButton(selected = selected, onClick = null)
        Text(label, Modifier.padding(start = 8.dp))
    }
}

/**
 * Forget a whole memory or one detail of it, showing what stays and what stops first. All of it happens on the
 * phone. Opened from the memory, and from Chat when what was typed there asks for it ([onSendAnyway]).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ForgetSheet(
    app: CompanionApp, memories: List<Memory>, kind: DetailKind?, onDismiss: () -> Unit,
    onSendAnyway: (() -> Unit)? = null, onForgotten: () -> Unit = {},
) {
    val keeper = app.engine.memory
    val messages = LocalBottomMessages.current
    val who = app.engine.name(app.engine.character())
    val opening = memories.singleOrNull()
    var selectedMemoryId by rememberSaveable { mutableStateOf<Long?>(opening?.id) }
    var selectedDetailKey by rememberSaveable {
        mutableStateOf<String?>(
            opening?.let { m -> kind?.let { k -> keeper.details.detailsOf(m).firstOrNull { it.kind == k } } }
                ?.let(::detailKey),
        )
    }
    var failed by remember { mutableStateOf(false) }
    val memory = memories.firstOrNull { it.id == selectedMemoryId }
    val parts = remember(memory?.id) { memory?.let { keeper.details.detailsOf(it) }.orEmpty() }
    val detail = parts.firstOrNull { detailKey(it) == selectedDetailKey }

    fun forget(m: Memory, part: MemoryDetail?) {
        failed = false
        val done = runCatching {
            if (part == null) {
                val gone = keeper.holdForget(m.id) ?: return@runCatching
                messages.show("Forgotten", "Undo") { keeper.undoForget(gone) }
            } else {
                val id = keeper.details.forget(m.id, part) ?: return@runCatching
                messages.show("Forgotten", "Undo") { undoMessage(messages, keeper.details.undo(id)) }
            }
        }
        if (done.isFailure) failed = true
        else {
            onDismiss()
            onForgotten()
        }
    }

    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = 24.dp)) {
            val m = memory
            if (m == null) {
                Text("Which one should they forget?", style = MaterialTheme.typography.titleLarge)
                memories.forEach { option ->
                    Choice(option.text, false) {
                        selectedMemoryId = option.id
                        selectedDetailKey = kind?.let { k -> keeper.details.detailsOf(option).firstOrNull { it.kind == k } }
                            ?.let(::detailKey)
                    }
                }
            } else {
                Text(detail?.let { "Forget the ${kindName(it.kind)}?" } ?: "Forget this memory?",
                    style = MaterialTheme.typography.titleLarge)
                Note(m.text)
                Choice("The whole memory", detail == null) { selectedDetailKey = null }
                parts.forEach { part ->
                    Choice("Only the ${kindName(part.kind)}: ${part.shown}", detail == part) {
                        selectedDetailKey = detailKey(part)
                    }
                }
                val part = detail
                if (part == null) {
                    Note("This memory goes, with any guesses made from it.")
                    val terms = remember(m.id, m.text, m.about) { Words.tokens("${m.about} ${m.text}").toSet() }
                    val reminders = remember(m.id, terms) {
                        if (terms.isEmpty()) emptyList() else app.engine.reminders.active().filter { r ->
                            Words.tokens("${r.about} ${r.text} ${r.timeWords} ${r.condition}").any { it in terms }
                        }
                    }
                    val openings = remember(m.id, terms) {
                        if (terms.isEmpty()) emptyList() else app.engine.outreach.pending().filter { o ->
                            Words.tokens((listOf(o.topic, o.why) + o.bubbles).joinToString(" ")).any { it in terms }
                        }
                    }
                    val summaries = remember(m.id, m.text, m.about) {
                        val gone = keeper.withDerived(m.id)
                        app.store.summaries().filter { s ->
                            !s.needsRewrite && gone.any { g ->
                                val summaryEmbedding = s.embedding
                                val memoryEmbedding = g.embedding
                                summaryMentionsFact(s.text, g.text) || summaryNamesAbout(s.text, g.about) ||
                                    (summaryEmbedding != null && memoryEmbedding != null && s.embedModel == g.embedModel &&
                                        Vectors.cosine(summaryEmbedding, memoryEmbedding) >= 0.8)
                            }
                        }
                    }
                    if (reminders.isNotEmpty() || openings.isNotEmpty()) Section("Stop")
                    reminders.forEach { Text("Reminder: ${it.about.ifBlank { it.text }}") }
                    if (openings.isNotEmpty()) Text("Messages they had planned to send first: ${openings.size}")
                    openings.forEach { Text(it.bubbles.firstOrNull()?.takeIf { b -> b.isNotBlank() } ?: it.topic) }
                    if (summaries.isNotEmpty()) {
                        Section("Waiting for an update")
                        Note("${summaries.size} ${if (summaries.size == 1) "summary mentions" else "summaries mention"} " +
                            "this memory and will be marked “Waiting for an update” until rewritten.")
                    }
                } else {
                    val preview = remember(m.id, part) { keeper.details.preview(m.id, part) }
                    if (preview == null) Note("This part can't be forgotten on its own. You can forget the whole memory.")
                    else {
                        if (preview.keep.isNotEmpty()) Section("Keep")
                        preview.keep.forEach { Text(it) }
                        if (preview.drop.isNotEmpty()) Section("Also forget")
                        preview.drop.forEach { Text(it) }
                        if (preview.reminders.isNotEmpty() || preview.requested.isNotEmpty() || preview.plannedMessages > 0) Section("Stop")
                        preview.reminders.forEach { Text(it.what) }
                        preview.requested.forEach { Text("Reminder: ${it.about}") }
                        if (preview.plannedMessages > 0) Text("Messages they had planned to send first: ${preview.plannedMessages}")
                    }
                }
                Note("You can still read the original messages in Chat. $who won't use this or ask you for it again. " +
                    "Anything already sent to a service can't be taken back.")
                if (failed) Text("Couldn't save that, so nothing was forgotten.", color = MaterialTheme.colorScheme.error)
            }
            ChipGroup {
                TextButton(onClick = onDismiss) { Text("Cancel") }
                if (onSendAnyway != null) TextButton(onClick = onSendAnyway) { Text("Just send my message") }
                if (m != null) Button(onClick = { forget(m, detail) }) {
                    Text(if (failed) "Try again" else detail?.let { "Forget the ${kindName(it.kind)}" } ?: "Forget it")
                }
            }
        }
    }
}

private fun undoMessage(messages: BottomMessages, result: UndoForget) {
    messages.show(when (result) {
        is UndoForget.Restored -> "Restored. Cancelled reminders stay cancelled."
        is UndoForget.Review, UndoForget.SourceGone -> "The message has changed. Check it under Forgotten on purpose."
        UndoForget.NotForgotten -> "That was already restored."
    })
}

/** One detail on Forgotten on purpose, with Undo and Let them learn this again. */
@Composable
internal fun ForgottenDetail(app: CompanionApp, e: Exclusion) {
    val details = app.engine.memory.details
    val messages = LocalBottomMessages.current
    // Undo found the message changed or gone: the person settles the wording before anything comes back.
    var review by rememberSaveable(e.id) { mutableStateOf<String?>(null) }
    var wording by rememberSaveable(e.id) { mutableStateOf("") }
    Card(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
        Column(Modifier.padding(12.dp)) {
            Text("The ${kindName(e.kind)} in: ${e.about}")
            if (e.canLearnAgain) Note("They can learn this again from what you say from now on.")
            ChipGroup {
                TextButton(onClick = {
                    when (val result = details.undo(e.id)) {
                        is UndoForget.Review -> { review = "Your message now says: “${result.text}”"; wording = result.text }
                        UndoForget.SourceGone -> review = "The message it came from is gone. You can tell them yourself."
                        else -> undoMessage(messages, result)
                    }
                }) { Text("Undo") }
                if (!e.canLearnAgain) TextButton(onClick = {
                    details.letLearnAgain(e.id)
                    messages.show("They can learn it again from new messages.")
                }) { Text("Let them learn this again") }
            }
        }
    }
    review?.let { why ->
        AlertDialog(
            onDismissRequest = { review = null },
            title = { Text("What should they remember?") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    Text(why)
                    Field("What to remember", wording, { wording = it }, minLines = 2)
                }
            },
            confirmButton = {
                TextButton(enabled = wording.isNotBlank(), onClick = {
                    if (details.settle(e.id, wording) != null) { messages.show("Saved"); review = null }
                    else messages.show("Couldn't save that. Try again.")
                }) { Text("Save") }
            },
            dismissButton = { TextButton(onClick = { review = null }) { Text("Cancel") } },
        )
    }
}

/** Saving a changed memory: was the old wording wrong, or true until something changed? */
@Composable
internal fun WrongOrChangedDialog(app: CompanionApp, id: Long, text: String, onDismiss: () -> Unit, onSaved: () -> Unit) {
    val claims = app.engine.memory.claims
    var wrong by rememberSaveable { mutableStateOf<Boolean?>(null) }
    var date by rememberSaveable { mutableStateOf("") }
    var failed by remember { mutableStateOf(false) }
    val since = runCatching {
        java.time.LocalDate.parse(date.trim()).atStartOfDay(app.clock.zone()).toInstant().toEpochMilli()
    }.getOrNull()
    val badDate = wrong == false && date.isNotBlank() && since == null
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Was this wrong, or did it change?") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Choice("It was wrong", wrong == true) { wrong = true }
                Choice("It changed", wrong == false) { wrong = false }
                if (wrong == false) DateField("Since when (optional)", date, onChange = { date = it })
                if (badDate) Note("Write the date like 2026-03-14, or leave it empty.")
                wrong?.let { was ->
                    claims.preview(id, text, was)?.let { p ->
                        Note("They will remember: ${p.now}")
                        if (p.past.isNotEmpty()) Note("Kept as the past: ${p.past.joinToString("; ")}")
                        if (p.summariesToRewrite > 0) Note("Summaries to be rewritten: ${p.summariesToRewrite}")
                        if (p.guessesDropped.isNotEmpty()) Note("Guesses that go: ${p.guessesDropped.joinToString("; ")}")
                    }
                }
                if (failed) Text("Couldn't save that. Your edit is still here.", color = MaterialTheme.colorScheme.error)
            }
        },
        confirmButton = {
            TextButton(enabled = wrong != null && !badDate, onClick = {
                val saved = runCatching { if (wrong == true) claims.wasWrong(id, text) else claims.changed(id, text, since) }.getOrNull()
                if (saved != null) onSaved() else failed = true
            }) { Text("Save") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}
