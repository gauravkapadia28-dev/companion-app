package com.companionapp.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Card
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.companionapp.CompanionApp
import com.companionapp.core.DayEdits
import com.companionapp.core.Emotion
import com.companionapp.core.LifeEngine
import com.companionapp.core.PlanBlock
import com.companionapp.core.correctionLines
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * Today (step 21, flow F11), a Their life screen: any day, one step at a time; Right now with Clear it when they are
 * hurt; the day's blocks as a timeline, each opening an edit sheet; What happened, each with Correct it; and the diary.
 * Browsing changes no date in Chat, and nothing that hasn't happened yet is shown.
 */
@Composable
fun TodayScreen(app: CompanionApp, onBack: () -> Unit, onEditVisit: (() -> Unit)? = null) {
    val version by app.store.changes.collectAsState()
    val life = app.engine.life
    val messages = LocalBottomMessages.current
    val scope = rememberCoroutineScope()
    val now = app.clock.now()
    val today = life.dateOf(now)
    var dayText by rememberSaveable { mutableStateOf(today.toString()) }
    val day = LocalDate.parse(dayText)
    val account = remember(version, day, now / 60_000) { life.account(day, now) }
    val plan = account.plan
    var editingIdx by rememberSaveable { mutableStateOf<Int?>(null) }
    var what by rememberSaveable { mutableStateOf("") }
    var where by rememberSaveable { mutableStateOf("") }
    var with by rememberSaveable { mutableStateOf("") }
    var phone by rememberSaveable { mutableStateOf("") }
    var note by rememberSaveable { mutableStateOf("") }
    var correctingId by rememberSaveable { mutableStateOf<String?>(null) }
    var correctDraft by rememberSaveable { mutableStateOf("") }
    var expanded by rememberSaveable { mutableStateOf<Int?>(null) }
    Column(Modifier.fillMaxSize()) {
        TopBar("Today", onBack = onBack)
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = 40.dp)) {
            ChipGroup {
                listOf(-1L to "Yesterday", 0L to "Today", 1L to "Tomorrow").forEach { (off, label) ->
                    FilterChip(selected = day == today.plusDays(off), onClick = { dayText = today.plusDays(off).toString() },
                        label = { Text(label) })
                }
                TextButton(onClick = { dayText = day.minusDays(1).toString() }) { Text("Earlier day") }
                TextButton(onClick = { dayText = day.plusDays(1).toString() }) { Text("Later day") }
                DateField("Jump to date", dayText, onChange = { if (it.isNotBlank()) dayText = it }, optional = false)
            }
            if (day == today) {
                Section("Right now")
                Text(remember(version, now / 60_000) { life.statusLine(now) })
                Note(remember(version, now / 60_000) { life.moodLine(now, false).ifBlank { "Feeling ordinary." } })
                val fr = remember(version, now / 60_000) { life.frictionNow(now) }
                if (fr != null) {
                    Note("Active hurt: ${fr.cause}.")
                    TextButton(onClick = {
                        val prev = fr
                        scope.launch(Dispatchers.IO) {
                            life.records.saveFriction(null)
                            app.engine.feelings.clearEmotion(Emotion.HURT)
                            withContext(Dispatchers.Main) {
                                messages.show("Cleared", "Undo") {
                                    scope.launch(Dispatchers.IO) { life.records.saveFriction(prev) }
                                }
                            }
                        }
                    }) { Text("Clear") }
                }
            }
            Section(day.format(DateTimeFormatter.ofPattern("EEEE d MMMM", Locale.getDefault())))
            val w = remember(version, day) { life.weather(day) }
            Note(listOfNotNull(
                plan.place.ifBlank { null }?.let { "In $it" },
                w?.let { "${it.conditions}, ${it.lowC.toInt()} to ${it.highC.toInt()}°C" + if (it.rain) ", rain" else "" },
                life.illnessOn(day)?.let { "under the weather: ${it.what}" },
                life.festivalsNear(day).filter { it.second == 0L }.joinToString { it.first.name }.ifBlank { null },
            ).joinToString(" · ").ifBlank { "No weather yet; it's guessed once the climate for their city is written." })
            Note(when {
                plan.source == "you" -> "Edited by you."
                account.ahead -> "What's planned so far. It can still change."
                plan.source == "nightly" -> "Planned by their overnight update."
                else -> "Worked out from their routine."
            })
            val startEdit: (Int, PlanBlock) -> Unit = { i, b ->
                what = b.what
                where = b.where
                with = b.with
                phone = b.phone
                note = b.note
                editingIdx = i
            }
            val toggle: (Int) -> Unit = { i -> expanded = if (expanded == i) null else i }
            if (day == today) {
                val (earlier, rest) = plan.blocks.withIndex().partition { it.value.end <= now }
                val (current, coming) = rest.partition { it.value.start > 0L && it.value.start <= now }
                if (current.isNotEmpty()) {
                    Section("Now")
                    current.forEach { (i, b) ->
                        PlanCard(life, b, expanded == i, { toggle(i) }, onEditVisit, { startEdit(i, b) })
                    }
                }
                if (coming.isNotEmpty()) {
                    Section("Coming up")
                    coming.forEach { (i, b) ->
                        PlanCard(life, b, expanded == i, { toggle(i) }, onEditVisit, { startEdit(i, b) })
                    }
                }
                if (earlier.isNotEmpty()) {
                    Section("Earlier")
                    earlier.forEach { (i, b) ->
                        PlanCard(life, b, expanded == i, { toggle(i) }, onEditVisit, { startEdit(i, b) })
                    }
                }
            } else {
                plan.blocks.forEachIndexed { i, b ->
                    PlanCard(life, b, expanded == i, { toggle(i) }, onEditVisit, { startEdit(i, b) })
                }
            }
            if (account.happened.isNotEmpty()) {
                Section("What happened")
                account.happened.forEach { e ->
                    Note("${life.hm(e.at)}  ${e.text}")
                    TextButton(onClick = {
                        correctingId = e.id
                        correctDraft = e.text
                    }, modifier = Modifier.spoken("Correct: ${e.text}")) { Text("Correct it") }
                }
            }
            if (day < today) {
                Section("Their diary")
                val entry = account.diary
                if (entry == null) Note("No entry yet.")
                else {
                    Text(entry.text)
                    entry.correctionLines().forEach { Note("Corrected since: $it") }
                }
            }
        }
    }
    editingIdx?.let { i ->
        val b = plan.blocks.getOrNull(i) ?: return@let
        val dirty = what != b.what || where != b.where || with != b.with || phone != b.phone || note != b.note
        EditSheet(
            title = "Edit this part of the day", onDismiss = { editingIdx = null }, dirty = dirty,
            onSave = {
                val nb = b.copy(what = what.ifBlank { b.what }, where = where, with = with,
                    phone = phone.lowercase().takeIf { it in LifeEngine.PHONES } ?: b.phone, note = note)
                DayEdits.apply(life.records.plan(day.toString()), plan, i, nb)?.let(life.records::savePlan)
                editingIdx = null
            },
            saveEnabled = what.isNotBlank(),
        ) {
            Field("What", what, { what = it })
            Field("Where", where, { where = it })
            Field("With", with, { with = it })
            Text("Phone")
            Choices(LifeEngine.PHONES.map { it to it }, phone.takeIf { it in LifeEngine.PHONES }) { phone = it }
            Field("Note", note, { note = it }, minLines = 2)
        }
    }
    correctingId?.let { id ->
        val e = account.happened.firstOrNull { it.id == id } ?: return@let
        EditSheet(
            title = "What really happened?", onDismiss = { correctingId = null }, dirty = correctDraft != e.text,
            onSave = {
                val done = app.engine.evolution.correctEvent(day, e.id, correctDraft)
                correctingId = null
                messages.show(if (done != null) "Corrected. You can undo it in History." else "Nothing was changed.")
            },
            saveEnabled = correctDraft.trim() != e.text,
        ) {
            Note("Only this part changes. Leave it empty if it didn't happen.")
            Field("What happened", correctDraft, { correctDraft = it }, minLines = 2)
        }
    }
}

@Composable
private fun PlanCard(
    life: LifeEngine,
    b: PlanBlock,
    expanded: Boolean,
    onToggle: () -> Unit,
    onEditVisit: (() -> Unit)?,
    onAddNote: () -> Unit,
) {
    Card(Modifier.fillMaxWidth().padding(vertical = 3.dp)
        .clickable(onClickLabel = "Show this part of the day", onClick = onToggle)) {
        Column(Modifier.padding(10.dp)) {
            Row {
                Column(Modifier.weight(1f)) {
                    val time = if (b.start <= 0L) "Ends at ${life.hm(b.end)} · Start unknown"
                        else "${life.hm(b.start)}–${life.hm(b.end)}"
                    Text("$time  ${b.what}")
                }
                Text(if (expanded) "⌄" else "›")
            }
            if (expanded) {
                Note(listOfNotNull(
                    b.with.ifBlank { null }?.let { "with $it" },
                    b.where.ifBlank { null },
                    "phone ${b.phone}",
                    b.note.ifBlank { null },
                ).joinToString(" · "))
                Row {
                    if (onEditVisit != null) {
                        TextButton(onClick = { onEditVisit?.invoke() }) { Text("Edit this visit") }
                    }
                    TextButton(onClick = onAddNote) { Text("Add today's note") }
                }
            }
        }
    }
}
