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
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.companionapp.CompanionApp
import com.companionapp.core.DayEdits
import com.companionapp.core.LifeEngine
import com.companionapp.core.LifeEvent
import com.companionapp.core.correctionLines
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * Today (step 21, flow F11), a Their life screen: any day, one step at a time; Right now with Clear it when they are
 * hurt; the day's blocks as a timeline, each opening an edit sheet; What happened, each with Correct it; and the diary.
 * Browsing changes no date in Chat, and nothing that hasn't happened yet is shown.
 */
@Composable
fun TodayScreen(app: CompanionApp, onBack: () -> Unit) {
    val version by app.store.changes.collectAsState()
    val life = app.engine.life
    val messages = LocalBottomMessages.current
    val now = app.clock.now()
    val today = life.dateOf(now)
    var dayText by rememberSaveable { mutableStateOf(today.toString()) }
    val day = LocalDate.parse(dayText)
    val account = remember(version, day, now / 60_000) { life.account(day, now) }
    val plan = account.plan
    var editing by remember { mutableStateOf<Int?>(null) }
    var correcting by remember { mutableStateOf<LifeEvent?>(null) }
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
            }
            if (day == today) {
                Section("Right now")
                Text(remember(version, now / 60_000) { life.statusLine(now) })
                Note(remember(version, now / 60_000) { life.moodLine(now, false).ifBlank { "Feeling ordinary." } })
                val fr = remember(version, now / 60_000) { life.frictionNow(now) }
                if (fr != null) {
                    Note("Still on their mind: ${fr.cause}.")
                    TextButton(onClick = { life.records.saveFriction(null) }) { Text("Clear it") }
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
            plan.blocks.forEachIndexed { i, b ->
                Card(Modifier.fillMaxWidth().padding(vertical = 3.dp)
                    .clickable(onClickLabel = "Edit this part of the day") { editing = i }) {
                    Row(Modifier.padding(10.dp)) {
                        Column(Modifier.weight(1f)) {
                            Text("${life.hm(b.start)}–${life.hm(b.end)}  ${b.what}")
                            Note(listOfNotNull(b.where.ifBlank { null }, b.with.ifBlank { null }?.let { "with $it" }, "phone ${b.phone}",
                                b.note.ifBlank { null }).joinToString(" · "))
                        }
                        Text("›")
                    }
                }
            }
            if (account.happened.isNotEmpty()) {
                Section("What happened")
                account.happened.forEach { e ->
                    Note("${life.hm(e.at)}  ${e.text}")
                    TextButton(onClick = { correcting = e }, modifier = Modifier.spoken("Correct: ${e.text}")) { Text("Correct it") }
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
    editing?.let { i ->
        val b = plan.blocks.getOrNull(i) ?: return@let
        var what by remember(i) { mutableStateOf(b.what) }
        var where by remember(i) { mutableStateOf(b.where) }
        var with by remember(i) { mutableStateOf(b.with) }
        var phone by remember(i) { mutableStateOf(b.phone) }
        var note by remember(i) { mutableStateOf(b.note) }
        val dirty = what != b.what || where != b.where || with != b.with || phone != b.phone || note != b.note
        EditSheet(
            title = "Edit this part of the day", onDismiss = { editing = null }, dirty = dirty,
            onSave = {
                val nb = b.copy(what = what.ifBlank { b.what }, where = where, with = with,
                    phone = phone.lowercase().takeIf { it in LifeEngine.PHONES } ?: b.phone, note = note)
                DayEdits.apply(life.records.plan(day.toString()), plan, i, nb)?.let(life.records::savePlan)
                editing = null
            },
            saveEnabled = what.isNotBlank(),
        ) {
            Field("What", what, { what = it })
            Field("Where", where, { where = it })
            Field("With", with, { with = it })
            Field("Phone", phone, { phone = it }, hint = LifeEngine.PHONES.joinToString(", "))
            Field("Note", note, { note = it }, minLines = 2)
        }
    }
    correcting?.let { e ->
        var text by remember(e) { mutableStateOf(e.text) }
        EditSheet(
            title = "What really happened?", onDismiss = { correcting = null }, dirty = text != e.text,
            onSave = {
                val done = app.engine.evolution.correctEvent(day, e.id, text)
                correcting = null
                messages.show(if (done != null) "Corrected. You can undo it in History." else "Nothing was changed.")
            },
            saveEnabled = text.trim() != e.text,
        ) {
            Note("Only this part changes. Leave it empty if it didn't happen.")
            Field("What happened", text, { text = it }, minLines = 2)
        }
    }
}
