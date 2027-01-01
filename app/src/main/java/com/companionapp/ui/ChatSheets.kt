package com.companionapp.ui

import android.content.ContentValues
import android.os.Environment
import android.provider.MediaStore
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.semantics.Role as Role_
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.companionapp.CompanionApp
import com.companionapp.ExchangeScheduler
import com.companionapp.Images
import com.companionapp.core.EditStyle
import com.companionapp.core.ExchangeOutcome
import com.companionapp.core.FeedbackScope
import com.companionapp.core.ForgottenDraft
import com.companionapp.core.NoteScope
import com.companionapp.core.PreferenceText
import com.companionapp.core.RetryText
import com.companionapp.core.Message
import com.companionapp.core.Role
import com.companionapp.core.isSingleEmoji
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** True for a message that must never be edited, deleted, reacted to or retried: a crisis message. */
internal fun crisisMessage(app: CompanionApp, m: Message): Boolean =
    m.kind == Message.KIND_CRISIS || (m.role == Role.USER && app.engine.guardrails.crisisByRule(m.text))

/** Copies a photo you sent, kept in the app's folder, into the phone's Pictures. */
internal fun savePhotoToPictures(app: CompanionApp, path: String): Boolean {
    val bytes = Images.read(app, path) ?: return false
    return runCatching {
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, "companion-${System.currentTimeMillis()}.jpg")
            put(MediaStore.MediaColumns.MIME_TYPE, "image/jpeg")
            put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_PICTURES)
        }
        val uri = app.contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values) ?: return@runCatching false
        app.contentResolver.openOutputStream(uri)?.use { it.write(bytes) } ?: return@runCatching false
        true
    }.getOrDefault(false)
}

/**
 * The long-press sheet for one bubble: the reaction row with + for any single emoji, then Reply, Copy
 * (or Save to phone for a photo), Edit and Delete, and for their messages Retry and the why action.
 * A crisis message only offers the actions the engine allows (never react, edit, delete or retry).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun MessageSheet(
    app: CompanionApp,
    m: Message,
    now: Long,
    onDismiss: () -> Unit,
    onReply: (() -> Unit)?,
    onCopy: (() -> Unit)?,
    onSavePhoto: (() -> Unit)?,
    onEdit: (() -> Unit)?,
    onDelete: (() -> Unit)?,
    onRetry: (() -> Unit)?,
    onWhy: (() -> Unit)?,
    whyLabel: String = "Why they said this",
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val crisis = crisisMessage(app, m)
    // A picture bubble offers no actions unless its picture was kept; even then it offers no react, copy, edit or retry.
    val picture = m.kind == Message.KIND_PICTURE
    val keptPicture = picture && app.engine.pictureMoments.keptPath(m.id.toString()) != null
    var customOpen by remember(m.id) { mutableStateOf(false) }
    var custom by remember(m.id) { mutableStateOf("") }
    val existing = remember(m.id, now / 500) { app.engine.reactions.on(m.id, now).firstOrNull { it.role == "user" }?.emoji }
    fun react(emoji: String?) {
        app.engine.reactAsUser(m.id, emoji)
        app.engine.dueAt()?.let { app.scheduler.schedule(it) }
        onDismiss()
    }
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheetState) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(bottom = 24.dp)) {
            if (!crisis && !picture) {
                ChipGroup {
                    listOf("❤️", "😂", "😮", "😢", "👍", "🙏").forEach { emoji ->
                        FilterChip(selected = existing == emoji, onClick = { react(if (existing == emoji) null else emoji) },
                            label = { Text(emoji) })
                    }
                    FilterChip(selected = customOpen, onClick = { customOpen = !customOpen }, label = { Text("+") })
                }
                if (customOpen) {
                    Row(Modifier.fillMaxWidth().padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        OutlinedTextField(
                            value = custom,
                            onValueChange = { custom = it.take(16) },
                            placeholder = { Text("Pick one emoji") },
                            singleLine = true,
                            isError = custom.isNotBlank() && !isSingleEmoji(custom),
                            modifier = Modifier.weight(1f),
                        )
                        Button(enabled = isSingleEmoji(custom), onClick = { react(custom.trim()) },
                            modifier = Modifier.padding(start = 8.dp)) { Text("Done") }
                    }
                    if (custom.isNotBlank() && !isSingleEmoji(custom)) Note("Pick one emoji.")
                }
            }
            Column(Modifier.fillMaxWidth().padding(top = 8.dp)) {
                val actions = if (picture && !keptPicture) emptyList() else listOfNotNull(
                    onReply?.let { "Reply" to it },
                    if (!picture) onCopy?.let { "Copy" to it } else null,
                    onSavePhoto?.let { "Save to phone" to it },
                    if (!picture) onEdit?.let { "Edit" to it } else null,
                    if (m.canDelete) onDelete?.let { "Delete" to it } else null,
                    if (!picture) onRetry?.let { "Retry" to it } else null,
                    onWhy?.let { whyLabel to it },
                )
                actions.forEach { (label, action) ->
                    TextButton(onClick = action, modifier = Modifier.fillMaxWidth()) {
                        Row(Modifier.fillMaxWidth()) { Text(label) }
                    }
                }
            }
        }
    }
}

/** Edit a bubble in a full-height sheet; on their messages, a line says the edit also teaches their voice. */
@Composable
internal fun EditMessageSheet(
    app: CompanionApp,
    m: Message,
    teachStrength: String,
    onDismiss: () -> Unit,
    onSaved: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    var replacement by remember(m.id) { mutableStateOf(m.text) }
    var unavailable by remember(m.id) { mutableStateOf(false) }
    var saving by remember(m.id) { mutableStateOf(false) }
    var restoreBlocked by remember(m.id) { mutableStateOf(false) }
    var asking by remember { mutableStateOf(false) }
    val dirty = replacement != m.text
    fun save(text: String) {
        saving = true
        scope.launch {
            try {
                if (app.engine.editMessage(m.id, text)) {
                    onSaved()
                    onDismiss()
                } else {
                    unavailable = true
                }
            } finally {
                saving = false
            }
        }
    }

    // A full-height sheet over the chat. The dialog stays put on Back until the discard question is answered.
    Dialog(onDismissRequest = { if (dirty) asking = true else onDismiss() }, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surface) {
            Column(Modifier.fillMaxSize().padding(16.dp)) {
                Text("Edit message", style = MaterialTheme.typography.titleLarge)
                OutlinedTextField(
                    value = replacement,
                    onValueChange = { replacement = it; unavailable = false; restoreBlocked = false },
                    enabled = !saving,
                    isError = unavailable,
                    modifier = Modifier.fillMaxWidth().weight(1f).padding(vertical = 8.dp),
                )
                if (m.role == Role.COMPANION) {
                    Note("Editing their message also teaches how they text ($teachStrength). Change this in How they text.")
                }
                if (unavailable) Note("This edit couldn't be saved. Close the editor and reopen the message to try again.")
                if (restoreBlocked) Note("This original message mentions something you asked them to forget.")
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    m.originalText?.let { original ->
                        TextButton(enabled = !saving, onClick = {
                            if (ForgottenDraft.states(app.store, original)) {
                                restoreBlocked = true
                            } else {
                                restoreBlocked = false
                                save(original)
                            }
                        }) { Text("Restore original") }
                    }
                    TextButton(enabled = !saving, onClick = { if (dirty) asking = true else onDismiss() }) { Text("Cancel") }
                    Button(enabled = !saving && !unavailable && replacement.isNotBlank() && dirty, onClick = {
                        save(replacement)
                    }, modifier = Modifier.padding(start = 8.dp)) { Text("Save") }
                }
            }
        }
    }
    if (asking) {
        AlertDialog(
            onDismissRequest = { asking = false },
            title = { Text("Discard your changes?") },
            text = { Text("Your edit to this message hasn't been saved.") },
            confirmButton = { TextButton(onClick = { asking = false; onDismiss() }) { Text("Discard") } },
            dismissButton = { TextButton(onClick = { asking = false }) { Text("Keep editing") } },
        )
    }
}

private val sheetTime = SimpleDateFormat("HH:mm", Locale.getDefault())
private val reminderTime = SimpleDateFormat("d MMM, HH:mm", Locale.getDefault())

/**
 * Retry one of their replies, from flow F6: the sheet names exactly what goes (the whole reply and anything
 * after it), takes an optional note and "Also teach their voice", and answers again straight away. The old
 * messages stay until the new answer is saved, so if it fails, or the chat changes meanwhile, nothing is lost
 * and the note is still here for another try.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun RetrySheet(app: CompanionApp, m: Message, version: Long, onDismiss: () -> Unit, onPlans: (() -> Unit)? = null) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val scope = rememberCoroutineScope()
    val plan = remember(m.id, version) { app.engine.retryPlan(m.id) }
    val kept = remember(m.id) { app.engine.retryDraft(m.id) }
    var note by rememberSaveable(m.id) { mutableStateOf(kept?.note.orEmpty()) }
    var teach by rememberSaveable(m.id) { mutableStateOf(kept?.teachVoice ?: true) }
    var chosenScopeName by rememberSaveable(m.id) { mutableStateOf<String?>(null) }
    val chosenScope = NoteScope.entries.firstOrNull { it.name == chosenScopeName }
    val learning = remember(version) { app.settings().editsTeachStyle != EditStyle.OFF }
    val apology = remember(m.id, version) { app.engine.retryRemovesApology(m.id) }
    val reminders = remember(m.id, version) { app.engine.retryReminders(m.id) }
    val forgotten = remember(note, version) { ForgottenDraft.states(app.store, note) }
    var running by remember(m.id) { mutableStateOf(false) }
    var failure by remember(m.id) { mutableStateOf<String?>(null) }
    var tryAgain by remember(m.id) { mutableStateOf(false) }
    val own = plan?.filter { it.role == Role.COMPANION && it.exchangeId == m.exchangeId }.orEmpty()
    val after = (plan?.size ?: 0) - own.size
    fun finish(out: ExchangeOutcome?) {
        running = false
        tryAgain = out is ExchangeOutcome.Failed
        when (out) {
            null -> failure = "This reply can't be retried any more."
            is ExchangeOutcome.Failed -> failure = when {
                out.answerReady -> "The new reply is ready but couldn't be saved. Try again to save it. That won't cost anything more."
                out.capped -> "Today's spending cap is reached, so nothing was replaced. Your note is kept."
                else -> "Couldn't get a new reply, so nothing was replaced. Your note is kept."
            }
            is ExchangeOutcome.ReviewChanges -> failure = when (out.what) {
                ExchangeOutcome.Changed.MESSAGES ->
                    "The chat changed before the new reply was in, so nothing was replaced. Check what this would remove, then retry."
                ExchangeOutcome.Changed.CHAT_SERVICE ->
                    "Your Chat provider changed while the new reply was being written, so nothing was replaced. Retry to ask the new one."
                ExchangeOutcome.Changed.FORGOTTEN ->
                    "You asked them to forget something while the new reply was being written, so nothing was replaced. Retry to write it without that."
                ExchangeOutcome.Changed.REMINDERS ->
                    "A reminder this reply is about changed while the new one was being written, so nothing was replaced. Retry to write it again."
            }
            else -> onDismiss()
        }
    }
    // Closing the sheet keeps the note for next time.
    fun close() {
        app.engine.keepRetryNote(m.id, note, teach)
        onDismiss()
    }
    ModalBottomSheet(onDismissRequest = { if (!running) close() }, sheetState = sheetState) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = 24.dp)) {
            Text("Retry this reply", style = MaterialTheme.typography.titleLarge)
            if (plan == null) {
                Note("This reply can't be retried any more.")
                TextButton(onClick = onDismiss) { Text("Close") }
                return@Column
            }
            if (own.size > 1) {
                Text("Replaces their ${own.size} messages from ${sheetTime.format(Date(own.minOf { it.deliverAt }))}.")
            }
            if (after > 0) {
                Text("This also removes the $after messages after it, yours included, and anything they learned from them.")
            }
            val theirs = app.engine.name(app.engine.character())
            plan.forEach { old ->
                Note(sheetTime.format(Date(if (old.role == Role.COMPANION) old.deliverAt else old.createdAt)) + "  " +
                    RetryText.line(old, if (old.role == Role.USER) "You" else theirs))
            }
            if (apology) Text(RetryText.APOLOGY, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(top = 8.dp))
            reminders.forEach { Note(RetryText.reminder(it, reminderTime.format(Date(it.reminder.at)))) }
            if (reminders.isNotEmpty() && onPlans != null) {
                TextButton(enabled = !running, onClick = { close(); onPlans() }) { Text("Change it in Things to follow up") }
            }
            Note("The old messages stay until the new reply is ready.")
            OutlinedTextField(
                value = note,
                onValueChange = { note = it },
                enabled = !running,
                placeholder = { Text("What should be different?") },
                modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
            )
            if (forgotten) {
                Note("Your note mentions something you asked them to forget. Change the wording to retry.")
            }
            if (note.isNotBlank() && !learning) Note("This reply only. Learning from feedback is off.")
            if (note.isNotBlank() && learning) {
                Row(Modifier.fillMaxWidth().toggleable(value = teach, enabled = !running, role = Role_.Checkbox) { teach = it },
                    verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(checked = teach, enabled = !running, onCheckedChange = null)
                    Text("Also teach their voice", Modifier.padding(start = 8.dp))
                }
                if (teach) {
                    val picked = chosenScope ?: FeedbackScope.suggest(note)
                    if (note.isNotBlank() && learning && teach && chosenScope == null &&
                        note.trim().split(Regex("\\s+")).size <= 3) {
                        Note("Apply just to this reply, or usually?")
                    }
                    Note("How long should it last?")
                    ChipGroup {
                        NoteScope.entries.forEach { s ->
                            FilterChip(selected = picked == s, enabled = !running, onClick = { chosenScopeName = s.name },
                                label = { Text(PreferenceText.label(s, app.clock.zone())) })
                        }
                    }
                }
            }
            failure?.let { Text(it, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(top = 8.dp)) }
            Row(Modifier.fillMaxWidth().padding(top = 12.dp), horizontalArrangement = Arrangement.End) {
                TextButton(enabled = !running, onClick = { close() }) { Text("Cancel") }
                Button(enabled = !running && !forgotten, onClick = {
                    running = true
                    failure = null
                    val n = note.trim()
                    scope.launch {
                        // On the app's scope, so leaving the chat mid-retry can't cut the exchange off halfway.
                        val out = app.scope.async(Dispatchers.Default) {
                            ExchangeScheduler.runRetryAndDeliver(app, m.id, n, teach, plan, chosenScope)
                        }.await()
                        finish(out)
                    }
                }, modifier = Modifier.padding(start = 8.dp)) {
                    Text(if (running) "Retrying…" else if (tryAgain) "Try again" else "Retry")
                }
            }
        }
    }
}
