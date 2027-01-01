package com.companionapp.ui

import android.content.Intent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.dp
import com.companionapp.CompanionApp
import com.companionapp.core.CardMigration
import com.companionapp.core.HistoryText
import com.companionapp.core.ProfileLength
import com.companionapp.core.ProfileVoice
import com.companionapp.core.ProviderRole
import com.companionapp.core.ProviderServices
import kotlinx.coroutines.launch

/**
 * Profile (step 20, flow F23): display only, for their page and sharing. Save sits in the top bar; Share
 * and Redraft in the overflow. When a field it was drafted from has changed it says Out of date and offers
 * Redraft. Typed edits offer Turn my edits into changes (through Check what this changes) or Just save.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ProfileScreen(app: CompanionApp, onBack: () -> Unit, onCheck: () -> Unit) {
    val version by app.store.changes.collectAsState()
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val messages = LocalBottomMessages.current
    val saved = remember(version) { app.engine.character() }
    var text by remember { mutableStateOf(saved.profileText) }
    var source by remember { mutableStateOf(saved.profileSource) }
    var handEdited by remember { mutableStateOf(false) }
    val dirty = text != saved.profileText || source != saved.profileSource
    LaunchedEffect(saved) {
        if (!dirty) {
            text = saved.profileText
            source = saved.profileSource
        }
    }
    var overflow by remember { mutableStateOf(false) }
    var redraftOpen by remember { mutableStateOf(false) }
    var asking by remember { mutableStateOf(false) }
    var working by remember { mutableStateOf<String?>(null) }
    val outOfDate = remember(version) { app.engine.profileOutOfDate(saved) }
    // Shown once to anyone whose profile was in use before the migration: it no longer reaches replies.
    var migrationNote by remember { mutableStateOf(app.store.get(CardMigration.KEY_PROFILE_NOTE)) }

    fun share() {
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_TEXT, app.engine.name(saved) + "\n\n" + text.trim())
        }
        context.startActivity(Intent.createChooser(intent, null))
    }

    fun applySave(shape: Boolean) {
        val newText = text.trim()
        val after = saved.copy(profileText = newText, profileSource = source)
        if (after == saved) return
        val id = app.engine.evolution.saveStudioEdit(after)
        val nowSaved = app.engine.character()
        text = nowSaved.profileText
        source = nowSaved.profileSource
        handEdited = false
        if (!shape) {
            messages.show(if (id == null) "Nothing to save." else "Saved", if (id == null) null else "Undo") {
                id?.let {
                    val result = app.engine.evolution.undoWithResult(it)
                    val note = HistoryText.skippedNote(result.skippedFields)
                    messages.show(when {
                        !result.undone -> "Couldn't undo that one."
                        note != null -> "Undone. $note"
                        else -> "Undone"
                    })
                }
            }
            return
        }
        working = "Working out what to change…"
        app.scope.launch {
            val result = runCatching {
                app.engine.evolution.shape("Their profile now says: " + newText +
                    ". Update whatever in Who they are no longer fits it.")
            }
            val draft = result.getOrNull()
            working = null
            if (draft == null) messages.show((result.exceptionOrNull()?.let(com.companionapp.core.RoleText::callProblem) ?: "Couldn't work that out.") +
                " The profile was saved; try Describe a change instead.")
            else onCheck()
        }
    }
    FormScreen(
        title = "Shareable summary",
        onBack = onBack,
        dirty = dirty,
        onSave = {
            if (handEdited) asking = true else applySave(shape = false)
        },
        saveEnabled = working == null && text.isNotBlank(),
        saving = working != null,
        actions = {
            Box {
                IconButton(onClick = { overflow = true }, enabled = working == null) {
                    Icon(Icons.Default.MoreVert, contentDescription = "More")
                }
                DropdownMenu(expanded = overflow, onDismissRequest = { overflow = false }) {
                    DropdownMenuItem(text = { Text("Share") }, enabled = text.isNotBlank(),
                        onClick = { overflow = false; share() })
                    DropdownMenuItem(text = { Text("Copy") }, enabled = text.isNotBlank(), onClick = {
                        overflow = false
                        clipboard.setText(AnnotatedString(text))
                        messages.show("Copied")
                    })
                    DropdownMenuItem(text = { Text("Redraft") }, onClick = { overflow = false; redraftOpen = true })
                }
            }
        },
    ) {
        working?.let { Note(it) }
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = 40.dp)) {
            Note("Display & sharing only — edit facts in Edit details.")
            Note("For their page and for sharing. What they know about themselves comes from Who they are.")
            if (migrationNote != null) {
                Card(Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
                    Column(Modifier.padding(12.dp)) {
                        Text("Their profile no longer goes into replies.")
                        Note("Replies now go by the fields in Who they are, so nothing in the profile can drift out of date or contradict them. The profile stays here for their page and for sharing.")
                        TextButton(onClick = {
                            app.store.put(CardMigration.KEY_PROFILE_NOTE, null)
                            migrationNote = null
                        }) { Text("Got it") }
                    }
                }
            }
            if (outOfDate) {
                Card(Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
                    Column(Modifier.padding(12.dp)) {
                        Text("Out of date: a field in Who they are changed", style = MaterialTheme.typography.labelLarge)
                        TextButton(onClick = { redraftOpen = true }) { Text("Redraft") }
                    }
                }
            }
            Field("Profile", text, { text = it; handEdited = it != saved.profileText }, minLines = 8)
        }
    }
    if (asking) {
        AlertDialog(
            onDismissRequest = { asking = false },
            title = { Text("Turn your edits into changes?") },
            text = { Text("Anything new you wrote in the profile can also become part of Who they are, through Check what this changes. Or keep it in the profile only.") },
            confirmButton = {
                TextButton(onClick = { asking = false; applySave(shape = true) }) { Text("Turn my edits into changes") }
            },
            dismissButton = {
                Row {
                    TextButton(onClick = { asking = false }) { Text("Keep editing") }
                    TextButton(onClick = { asking = false; applySave(shape = false) }) { Text("Just save") }
                }
            },
        )
    }
    if (redraftOpen) RedraftSheet(app, saved, onDismiss = { redraftOpen = false }) { drafted ->
        text = drafted.first
        source = drafted.second
        handEdited = false
        redraftOpen = false
    }
}

/** The Redraft sheet: length, voice and Draft. The draft lands in the form unsaved, so Back or Discard keeps the old profile. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun RedraftSheet(app: CompanionApp, card: com.companionapp.core.CharacterCard, onDismiss: () -> Unit,
                         onDrafted: (Pair<String, String>) -> Unit) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val scope = rememberCoroutineScope()
    var length by remember { mutableStateOf(ProfileLength.ONE) }
    var voice by remember { mutableStateOf(ProfileVoice.THIRD) }
    var drafting by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    val helpService = app.roles.assignment(ProviderRole.HELP)?.let { ProviderServices.byId(it.service) }
    ModalBottomSheet(onDismissRequest = { if (!drafting) onDismiss() }, sheetState = sheetState) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(bottom = 24.dp)) {
            Text("Redraft the profile", style = MaterialTheme.typography.titleLarge)
            Text("Length", style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(top = 8.dp))
            ChipGroup {
                ProfileLength.entries.forEach { option ->
                    FilterChip(selected = length == option, enabled = !drafting, onClick = { length = option }, label = { Text(option.label) })
                }
            }
            Text("Voice", style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(top = 8.dp))
            ChipGroup {
                ProfileVoice.entries.forEach { option ->
                    FilterChip(selected = voice == option, enabled = !drafting, onClick = { voice = option }, label = { Text(option.label) })
                }
            }
            if (failed) Note("Couldn't draft this time.")
            Note(helpService?.let { "Drafts use ${it.name}. ${it.mayKeep}" }
                ?: "No provider is chosen for In-app help. Choose one under Keys in Settings.")
            Note("Drafting replaces the text in the form without saving, so Back or Discard keeps the old one.")
            Row(Modifier.fillMaxWidth().padding(top = 12.dp), horizontalArrangement = Arrangement.End) {
                TextButton(enabled = !drafting, onClick = onDismiss) { Text("Cancel") }
                Button(enabled = !drafting && card.name.isNotBlank(), onClick = {
                    drafting = true
                    failed = false
                    scope.launch {
                        val result = runCatching { app.engine.profileDraft.draft(card, length, voice) }.getOrNull()
                        drafting = false
                        if (result == null) failed = true
                        else onDrafted(result to app.engine.profileDraft.sourceHash(card))
                    }
                }, modifier = Modifier.padding(start = 8.dp)) { Text(if (drafting) "Drafting…" else "Draft") }
            }
        }
    }
}
