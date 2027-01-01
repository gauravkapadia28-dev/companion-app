package com.companionapp.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import com.companionapp.Backup
import com.companionapp.CompanionApp
import com.companionapp.core.CardImport
import com.companionapp.core.CharacterCard
import com.companionapp.core.DataWiper
import com.companionapp.core.LinkState
import com.companionapp.core.SettingsText
import com.companionapp.core.Wellbeing
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.time.format.TextStyle
import java.util.Date
import java.util.Locale

private val sentFmt = SimpleDateFormat("d MMM", Locale.getDefault())

/**
 * Your data (step 24, flows F28 and F29): This week at the top, read-only; Back up now and Restore; the
 * character card and the chat as text; Share with [other app] (switch, Send and Update on its own
 * screen); then Delete under a red heading, each asking first and naming exactly what goes.
 */
@Composable
fun YourDataScreen(app: CompanionApp, onBack: () -> Unit, onShare: () -> Unit) {
    val version by app.store.changes.collectAsState()
    val scope = rememberCoroutineScope()
    var note by remember { mutableStateOf<String?>(null) }
    var confirm by remember { mutableStateOf<Pair<String, Pair<String, () -> Unit>>?>(null) }
    var stagedRestore by remember { mutableStateOf<Backup.StagedRestore?>(null) }
    var cardPreview by remember { mutableStateOf<CardImport.Preview?>(null) }
    var importDecisionCard by remember { mutableStateOf<CharacterCard?>(null) }
    var confirmFreshStart by remember { mutableStateOf<CharacterCard?>(null) }
    fun run(block: suspend () -> String) {
        note = "Working\u2026"
        scope.launch { note = runCatching { block() }.getOrElse { "Couldn't: ${it.message}" } }
    }
    val today = remember { app.engine.life.dateOf(app.clock.now()) }
    val lastBackup = remember(version) { lastBackupText(app) }

    val backup = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { uri ->
        if (uri != null) {
            note = "Backing up\u2026"
            scope.launch {
                val r = runCatching { Backup.write(app, uri) }
                note = r.getOrElse { "Couldn't back up: ${it.message}" }
                if (r.isSuccess) app.store.put(KEY_LAST_BACKUP, app.clock.now().toString())
            }
        }
    }
    val restore = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            note = "Checking the backup\u2026"
            scope.launch {
                runCatching { Backup.stage(app, uri) }
                    .onSuccess { stagedRestore = it; note = null }
                    .onFailure { note = "Couldn't restore: ${it.message}"; Backup.cancelStaged(app) }
            }
        }
    }
    val exportCard = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri != null) run { Backup.exportCard(app, uri) }
    }
    val importCard = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            note = "Reading the card\u2026"
            scope.launch {
                runCatching { Backup.readCard(app, uri) }
                    .onSuccess { cardPreview = it; note = null }
                    .onFailure { note = "Couldn't load a character card: ${it.message}" }
            }
        }
    }
    val exportChat = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/plain")) { uri ->
        if (uri != null) run { Backup.exportChat(app, uri) }
    }

    Column(Modifier.fillMaxSize()) {
        TopBar("Your data", onBack = onBack)
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = 40.dp)) {
            note?.let { Note(it) }

            Section("This week")
            val week = remember(version) { Wellbeing.week(app.store, app.clock) }
            val max = (week.days.maxOfOrNull { it.minutes } ?: 0).coerceAtLeast(30)
            week.days.forEach { d ->
                Row(Modifier.fillMaxWidth().padding(vertical = 3.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(d.date.dayOfWeek.getDisplayName(TextStyle.SHORT, Locale.getDefault()), Modifier.width(44.dp),
                        style = MaterialTheme.typography.bodySmall)
                    Box(Modifier.weight(1f).height(14.dp)) {
                        Box(Modifier.fillMaxHeight().fillMaxWidth(d.minutes.toFloat() / max).clip(RoundedCornerShape(4.dp))
                            .background(MaterialTheme.colorScheme.primary))
                    }
                    Text("${d.minutes} min", Modifier.width(64.dp).padding(start = 8.dp), style = MaterialTheme.typography.bodySmall)
                }
            }
            val change = week.minutes - week.previousWeekMinutes
            Note("About ${week.minutes} minutes over ${week.days.count { it.minutes > 0 }} days, " +
                (if (week.previousWeekMinutes == 0) "the first week counted." else if (change >= 0) "$change more than the week before." else "${-change} fewer than the week before.") +
                " You sent ${week.fromYou} messages.")
            val late = week.days.sumOf { it.lateNight }
            if (late > 0) Note("$late of your messages were after midnight and before 5 AM.")
            Note("It cost about $" + "%.2f".format(week.costUsd) + " this week.")
            Note("Minutes count back-and-forth with gaps under ten minutes. This stays on the phone and nothing about it is sent anywhere.")

            Section("Backup and restore")
            Note("One file with the chat, memory, their life, the character, settings and the photos you sent. Keys aren't in it: " +
                "Android keeps them locked to this phone, so add them again after restoring somewhere else.")
            OutlinedButton(onClick = { backup.launch("companion-backup-$today.zip") }) { Text("Back up now") }
            Note(SettingsText.yourData(lastBackup))
            OutlinedButton(onClick = { restore.launch(arrayOf("application/zip", "application/octet-stream")) }) { Text("Restore from a backup") }

            Section("Character card")
            OutlinedButton(onClick = { exportCard.launch("${runCatching { app.engine.name(app.engine.character()) }.getOrDefault("companion")}-card.json") }) { Text("Save as a character card") }
            Note("A character card file other apps can read; this app reads back all of their details, including their voice and samples.")
            OutlinedButton(onClick = { importCard.launch(arrayOf("application/json", "text/plain", "application/octet-stream")) }) {
                Text("Load a character card")
            }
            OutlinedButton(onClick = { exportChat.launch("chat-$today.txt") }) { Text("Save the chat as text") }

            Section("Companion 2")
            val linkAllowed = remember(version) { LinkState.allowed(app.store, app.installationGeneration) }
            val linkLast = remember(version) { LinkState.result(app.store).lastFullSuccessAt.takeIf { it > 0 }?.let { sentFmt.format(Date(it)) } }
            SummaryRow("Companion 2", SettingsText.link(linkAllowed, linkLast), onClick = onShare)

            Note("Each of these is permanent. A backup first is a good idea.")
            Text("Delete", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.error,
                modifier = Modifier.padding(top = 16.dp))
            listOf(
                Triple("Delete the chat", DataWiper.CHAT, "Delete every message on both sides and any reminders tied to chat? Their memory of you stays."),
                Triple("Delete their memory of you", DataWiper.MEMORY, "Delete everything they remember about you, their summaries included? Things you asked them to forget can be learned again."),
                Triple("Reset their life", DataWiper.LIFE, "Delete their routine, people, storylines, diary, closeness and shared history? They set their life up again tonight."),
                Triple("Delete the cost log", DataWiper.COSTS, "Delete the record of what every call cost, including any charges still being checked? Today's cap starts again from zero."),
            ).forEach { (label, part, question) ->
                OutlinedButton(onClick = { confirm = question to (label to {
                    DataWiper.wipe(app.store, part, { path -> app.engine.deleteImageFile(path) },
                        { app.engine.companionImages.all().map { it.path }.toSet() })
                    note = "Done."
                }) }) {
                    Text(label, color = MaterialTheme.colorScheme.error)
                }
            }
            OutlinedButton(onClick = {
                confirm = "Delete everything: chat, memory, their life, the character, settings, photos and all saved keys? The app restarts empty, and this can't be undone. A backup is the only way back." to
                    ("Delete everything" to { Backup.deleteEverything(app) })
            }) { Text("Delete everything", color = MaterialTheme.colorScheme.error) }
        }
    }

    stagedRestore?.let { s ->
        RestoreConfirmDialog(staged = s,
            onCancel = { stagedRestore = null; Backup.cancelStaged(app) },
            onConfirm = { st ->
                stagedRestore = null
                note = "Restoring\u2026"
                scope.launch { runCatching { Backup.commit(app, st) }.onFailure { note = "Couldn't restore: ${it.message}" } }
            })
    }
    cardPreview?.let { p ->
        val draftReading = remember(version) { com.companionapp.core.FirstRun.readDraft(app.store) }
        ImportPreviewDialog(
            preview = p,
            hasDraft = draftReading.real,
            draftName = draftReading.state.card.name.trim(),
            confirmLabel = "Continue",
            onDismiss = { cardPreview = null },
            onOpen = { ok ->
                cardPreview = null
                val card = checkNotNull(ok.card)
                if (card.name.isBlank()) {
                    note = "That card has no name. Add one in the file and try again."
                } else if (app.engine.hasCharacter()) {
                    importDecisionCard = card
                } else {
                    run { Backup.applyImportedCard(app, card, com.companionapp.core.Evolution.ImportMode.FRESH_START) }
                }
            })
    }
    importDecisionCard?.let { card ->
        val diff = remember(card, version) { app.engine.evolution.previewImportDiff(card) }
        AlertDialog(
            onDismissRequest = { importDecisionCard = null },
            title = { Text("Import ${card.name}?") },
            text = {
                Column {
                    Text("Current: ${diff.currentName.ifBlank { "Unnamed" }} · Incoming: ${diff.incomingName}")
                    if (diff.replacedFields.isNotEmpty()) {
                        Note("Update replaces: ${diff.replacedFields.joinToString(", ")}.")
                    }
                    if (diff.removedDetails > 0) {
                        Note("Update removes ${diff.removedDetails} saved ${if (diff.removedDetails == 1) "detail" else "details"} not in this card.")
                    }
                    Note("Update keeps identity, Chat, memories, photos, life history and valid associations.")
                    Note("Start fresh replaces the current companion with no inherited Chat, memories, photos, life history, grants, pending work or associations. Sharing stays off.")
                }
            },
            confirmButton = {
                Column {
                    TextButton(onClick = {
                        importDecisionCard = null
                        run { Backup.applyImportedCard(app, card, com.companionapp.core.Evolution.ImportMode.UPDATE) }
                    }) { Text("Update this companion") }
                    TextButton(onClick = {
                        importDecisionCard = null
                        confirmFreshStart = card
                    }) { Text("Start fresh") }
                }
            },
            dismissButton = { TextButton(onClick = { importDecisionCard = null }) { Text("Cancel") } },
        )
    }
    confirmFreshStart?.let { card ->
        AlertDialog(
            onDismissRequest = { confirmFreshStart = null },
            title = { Text("Start fresh with ${card.name}?") },
            text = {
                Column {
                    Text("This replaces your current companion. Chat, memories, photos, life history, grants, pending work and associations will not carry over. Sharing stays off.")
                    TextButton(onClick = { backup.launch("companion-backup-${today}.zip") }) { Text("Back up now") }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    confirmFreshStart = null
                    run { Backup.applyImportedCard(app, card, com.companionapp.core.Evolution.ImportMode.FRESH_START) }
                }) { Text("Replace companion", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton(onClick = { confirmFreshStart = null }) { Text("Cancel") } },
        )
    }
    confirm?.let { (question, action) ->
        AlertDialog(
            onDismissRequest = { confirm = null },
            text = { Text(question) },
            confirmButton = { TextButton(onClick = { confirm = null; action.second() }) { Text(action.first) } },
            dismissButton = { TextButton(onClick = { confirm = null }) { Text("Cancel") } },
        )
    }
}
