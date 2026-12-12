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
import com.companionapp.core.DataWiper
import com.companionapp.core.Wellbeing
import kotlinx.coroutines.launch
import java.time.format.TextStyle
import java.util.Locale

/** How much you talked this week, and everything about what's kept on the phone: backup, export, import and deleting. */
@Composable
fun DataScreen(app: CompanionApp, onBack: () -> Unit) {
    val version by app.store.changes.collectAsState()
    val scope = rememberCoroutineScope()
    var note by remember { mutableStateOf<String?>(null) }
    var confirm by remember { mutableStateOf<Pair<String, () -> Unit>?>(null) }
    fun run(block: suspend () -> String) {
        note = "Working…"
        scope.launch { note = runCatching { block() }.getOrElse { "Couldn't: ${it.message}" } }
    }
    val today = remember { app.engine.life.dateOf(app.clock.now()) }

    val backup = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { uri ->
        if (uri != null) run { Backup.write(app, uri) }
    }
    val restore = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) confirm = ("Replace everything on this phone with that backup? What's here now is lost, and the app restarts." to {
            note = "Restoring…"
            scope.launch { runCatching { Backup.restore(app, uri) }.onFailure { note = "Couldn't restore: ${it.message}" } }
        })
    }
    val exportCard = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri != null) run { Backup.exportCard(app, uri) }
    }
    val importCard = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) confirm = ("Load this card into the studio in place of the current character? Its memories and life stay." to {
            run { Backup.importCard(app, uri) }
        })
    }
    val exportChat = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/plain")) { uri ->
        if (uri != null) run { Backup.exportChat(app, uri) }
    }

    Column(Modifier.fillMaxSize()) {
        TopBar("You and your data", onBack = onBack)
        Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = 40.dp)) {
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

            Section("Backup")
            Note("One file with the chat, memory, its life, the character, settings and the photos you sent. Keys aren't in it: " +
                "Android keeps them locked to this phone, so add them again after restoring somewhere else.")
            OutlinedButton(onClick = { backup.launch("companion-backup-$today.zip") }) { Text("Back up to a file") }
            OutlinedButton(onClick = { restore.launch(arrayOf("application/zip", "application/octet-stream")) }) { Text("Restore from a backup") }

            Section("Export and import")
            OutlinedButton(onClick = { exportCard.launch("${app.engine.name(app.engine.character())}-card.json") }) { Text("Save the character as a card") }
            Note("A chara_card_v2 file other apps can read; this app reads back everything, including its voice and samples.")
            OutlinedButton(onClick = { importCard.launch(arrayOf("application/json", "text/plain", "application/octet-stream")) }) {
                Text("Load a character card")
            }
            OutlinedButton(onClick = { exportChat.launch("chat-$today.txt") }) { Text("Save the chat as text") }

            Section("Delete")
            Note("Each of these is permanent. A backup first is a good idea.")
            listOf(
                Triple("Delete the chat", DataWiper.CHAT, "Delete every message, on both sides? Its memory of you stays."),
                Triple("Delete its memory of you", DataWiper.MEMORY, "Delete everything it remembers about you, its summaries included?"),
                Triple("Reset its life", DataWiper.LIFE, "Delete its routine, people, storylines, diary, closeness and shared history? It sets its life up again tonight."),
                Triple("Delete the cost log", DataWiper.COSTS, "Delete the record of what every call cost? Today's cap starts again from zero."),
            ).forEach { (label, part, question) ->
                OutlinedButton(onClick = { confirm = question to { DataWiper.wipe(app.store, part); note = "Done." } }) { Text(label) }
            }
            OutlinedButton(onClick = {
                confirm = ("Delete everything: chat, memory, its life, the character, settings, photos and all three keys? The app restarts empty." to {
                    Backup.deleteEverything(app)
                })
            }) { Text("Delete everything", color = MaterialTheme.colorScheme.error) }
        }
    }

    confirm?.let { (question, action) ->
        AlertDialog(
            onDismissRequest = { confirm = null },
            text = { Text(question) },
            confirmButton = { TextButton(onClick = { confirm = null; action() }) { Text("Yes") } },
            dismissButton = { TextButton(onClick = { confirm = null }) { Text("Cancel") } },
        )
    }
}
