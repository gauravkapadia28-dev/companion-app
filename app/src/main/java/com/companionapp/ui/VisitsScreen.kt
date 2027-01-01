package com.companionapp.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedButton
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
import com.companionapp.core.KeptTime
import com.companionapp.core.Occurrence
import com.companionapp.core.Occurrences
import com.companionapp.core.RoutineBlock
import com.companionapp.core.StayPlan
import com.companionapp.core.Timetable
import com.companionapp.core.TimetableEdit
import com.companionapp.core.TimetableResult
import com.companionapp.core.VisitForm
import com.companionapp.core.WeekRoutine
import java.time.LocalDate
import java.time.format.DateTimeFormatter

/** Saves a reviewed change to the timetable. Returns why not, or null when saved. */
private fun saveVisits(
    app: CompanionApp, messages: BottomMessages, before: Timetable, result: TimetableResult,
): String? {
    val after = result.after ?: return result.problem
    if (after == before) return null
    val saved = app.engine.evolution.saveTimetable(before, after, lines = result.lines)
        ?: return "Something changed while you were editing. Please look again."
    messages.show("Saved", "Undo") { app.engine.evolution.undoWithResult(saved.id) }
    return null
}

private fun dayName(d: LocalDate) = d.format(DateTimeFormatter.ofPattern("EEEE d MMMM"))

/** Jobs that end or were a mistake, hours nobody knows yet, and one visit that differs from the usual week. */
@Composable
fun VisitsScreen(app: CompanionApp, onBack: () -> Unit) {
    val version by app.store.changes.collectAsState()
    val life = app.engine.life
    val messages = LocalBottomMessages.current
    val table = remember(version) { life.timetable() }
    val now = app.clock.zoned(app.clock.now()).toLocalDateTime()
    var date by rememberSaveable { mutableStateOf(now.toLocalDate().toString()) }
    var activity by rememberSaveable { mutableStateOf("") }
    var visit by rememberSaveable { mutableStateOf("") }
    var adding by rememberSaveable { mutableStateOf(false) }
    var ending by remember { mutableStateOf<RoutineBlock?>(null) }
    val day = StayPlan.day(date)
    fun save(change: (Timetable) -> TimetableResult) {
        val before = life.timetable()
        saveVisits(app, messages, before, change(before))?.let { messages.show(it) }
    }

    Column(Modifier.fillMaxSize()) {
        TopBar("Schedule changes & exceptions", onBack = onBack)
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = 40.dp)) {
            Section("Jobs and activities")
            if (table.week.activities.isEmpty()) Note("No activities yet. Add them in Their week.")
            table.week.activities.forEach { a ->
                val name = if (a.label.isBlank()) a.title else "${a.title} (${a.label})"
                Boxed {
                    val past = TimetableEdit.isPastAt(table, a.id, now)
                    Text(name + if (past) " (past)" else "")
                    if (a.lastDay.isNotBlank() && !past) Note("Last day ${a.lastDay}.")
                    NamedButton("Something changed", "Something changed about $name") { activity = a.id }
                }
            }

            Section("One date")
            DateField("Date", date, onChange = { date = it }, optional = false)
            ChipGroup {
                NamedButton("Day before", enabled = day != null) { date = day!!.minusDays(1).toString() }
                NamedButton("Day after", enabled = day != null) { date = day!!.plusDays(1).toString() }
            }
            if (day == null) Note("Dates look like 2026-12-20.") else {
                Note(dayName(day))
                val visits = table.startingOn(day)
                if (visits.isEmpty()) Note("Nothing fixed that day.")
                visits.forEach { o ->
                    Boxed {
                        Text(o.block.what + ": " + (if (o.startUnknown) "ends ${o.block.end}, start unknown" else "${o.block.start} to ${o.block.end}"))
                        val notes = listOfNotNull(if (o.undecided) "Undecided" else null, if (o.block.check) "Hours to check" else null,
                            if (o.changed) "Changed for this date. Usually ${WeekRoutine.label(o.usual)}" else null)
                        if (notes.isNotEmpty()) Note(notes.joinToString(" · "))
                        if (o.key.isNotBlank()) NamedButton("Change", "Change ${o.block.what} on ${dayName(day)}") { visit = o.key }
                    }
                }
                Occurrences.overlaps(day, table.routine, table.changes).forEach { clash ->
                    Boxed {
                        Text("${clash.first.block.what} and ${clash.second.block.what} are both on from " +
                            "${clash.from.toLocalTime()} to ${clash.to.toLocalTime()}.")
                        Note("Change either one above, keep both, or leave it undecided.")
                        if (!(clash.first.undecided && clash.second.undecided) && clash.first.key.isNotBlank() && clash.second.key.isNotBlank()) {
                            NamedButton("Leave undecided", "Leave ${clash.first.block.what} or ${clash.second.block.what} undecided") {
                                save { TimetableEdit.undecided(it, clash) }
                            }
                        }
                    }
                }
                // Skipped visits no longer show, so they are listed to be put back.
                table.changes.filter { it.skipped && it.date == day.toString() }.forEach { c ->
                    val what = table.block(c.blockId)?.what ?: return@forEach
                    NamedButton("Put $what back") { save { TimetableEdit.changeOne(it, com.companionapp.core.OccurrenceChange(c.blockId, c.date)) } }
                }
                OutlinedButton(onClick = { adding = true }) { Text("Add a one-off visit") }
            }

            Section("Weekly hours")
            table.routine.blocks.filter { it.kind != "sleep" && !Occurrences.isExtra(it) && !Occurrences.ended(it, now.toLocalDate()) }.forEach { b ->
                val label = WeekRoutine.label(b)
                Boxed {
                    Text(label)
                    if (b.check) {
                        Note("Hours to check.")
                        NamedButton("These hours are right", "$label is right") { save { TimetableEdit.settle(it, b.id) } }
                    }
                    TickRow("Carries on during trips", b.anywhere) { on -> save { TimetableEdit.setAnywhere(it, b.id, on) } }
                    NamedButton("End these hours today", "End $label after today") { ending = b }
                }
            }
        }
    }
    ending?.let { b ->
        AlertDialog(
            onDismissRequest = { ending = null },
            title = { Text("End these hours today") },
            text = { Column { Note("End ${WeekRoutine.label(b)} after today? Past days stay as they are.") } },
            confirmButton = {
                TextButton(onClick = {
                    ending = null
                    save { TimetableEdit.endBlock(it, b.id, now.toLocalDate()) }
                }) { Text("End today") }
            },
            dismissButton = { TextButton(onClick = { ending = null }) { Text("Cancel") } },
        )
    }
    if (activity.isNotEmpty()) ActivitySheet(app, table, activity, messages) { activity = "" }
    if (day != null) {
        table.startingOn(day).firstOrNull { it.key == visit && visit.isNotEmpty() }?.let { VisitSheet(app, table, it, messages) { visit = "" } }
        if (adding) OnceSheet(app, table, day, messages) { adding = false }
    }
}

@Composable
private fun ActivitySheet(app: CompanionApp, table: Timetable, activityId: String, messages: BottomMessages, onDismiss: () -> Unit) {
    val a = table.week.activity(activityId) ?: return
    val today = app.engine.life.dateOf(app.clock.now())
    var kind by rememberSaveable(activityId) { mutableStateOf("") }
    var last by rememberSaveable(activityId) { mutableStateOf(today.toString()) }
    var note by rememberSaveable(activityId) { mutableStateOf("") }
    // "blockId=what it's for now", one to a line.
    var keeping by rememberSaveable(activityId) { mutableStateOf("") }
    val kept = keeping.lines().filter { '=' in it }.associate { it.substringBefore('=') to it.substringAfter('=') }
    fun keep(next: Map<String, String>) { keeping = next.entries.joinToString("\n") { "${it.key}=${it.value}" } }
    var error by remember { mutableStateOf<String?>(null) }
    val keptTimes = kept.map { KeptTime(it.key, it.value) }
    val lastDay = StayPlan.day(last)
    val result = when (kind) {
        "ended" -> lastDay?.let { TimetableEdit.end(table, activityId, it, today, note, keptTimes) }
        "mistake" -> TimetableEdit.mistake(table, activityId, today,
            app.engine.character().let { listOf(it.work, it.biography).filter(String::isNotBlank).joinToString(" ") }, keptTimes)
        "check" -> TimetableEdit.hold(table, activityId)
        else -> null
    }
    EditSheet(
        title = a.title, onDismiss = onDismiss, dirty = kind.isNotEmpty(), saveEnabled = result?.ok == true,
        onSave = {
            val checked = result
            if (checked != null) {
                error = saveVisits(app, messages, table, checked)
                if (error == null) onDismiss()
            }
        },
    ) {
        Note("What happened?")
        Choices(listOf("ended" to "It ended", "mistake" to "I entered it by mistake", "check" to "Hours changed, not sure how"), kind) {
            kind = it; error = null
        }
        if (kind == "ended") {
            DateField("Last day", last, onChange = { last = it }, optional = false)
            if (lastDay == null) Note("Dates look like 2026-12-20.")
            Field("Anything to remember (optional)", note, { note = it })
        }
        if (kind == "ended" || kind == "mistake") {
            WeekRoutine.refs(activityId, table.routine, table.links).map { it.block }.filter { it.id.isNotBlank() }.forEach { b ->
                TickRow("Keep ${WeekRoutine.label(b)} for something else", b.id in kept) { on -> keep(if (on) kept + (b.id to "") else kept - b.id) }
                if (b.id in kept) Field("What it's for now", kept.getValue(b.id), { keep(kept + (b.id to it.replace('\n', ' '))) })
            }
        }
        if (result != null) {
            Section("What changes")
            result.lines.forEach { Note(it) }
            result.problem?.let { Note(it) }
        }
        error?.let { Note(it) }
    }
}

@Composable
private fun VisitSheet(app: CompanionApp, table: Timetable, o: Occurrence, messages: BottomMessages, onDismiss: () -> Unit) {
    val start = VisitForm.of(o)
    var from by rememberSaveable(o.key) { mutableStateOf(start.start) }
    var until by rememberSaveable(o.key) { mutableStateOf(start.end) }
    var what by rememberSaveable(o.key) { mutableStateOf(start.what) }
    var where by rememberSaveable(o.key) { mutableStateOf(start.where) }
    var on by rememberSaveable(o.key) { mutableStateOf(start.on) }
    var skipped by rememberSaveable(o.key) { mutableStateOf(false) }
    var undecided by rememberSaveable(o.key) { mutableStateOf(start.undecided) }
    var future by rememberSaveable(o.key) { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val form = VisitForm(from, until, what, where, on, skipped && !future, undecided && !future, future)
    val dirty = form.copy(future = false) != start
    val result = if (dirty) form.apply(table, o) else null
    EditSheet(
        title = o.block.what, onDismiss = onDismiss, dirty = dirty, saveEnabled = result?.ok == true,
        onSave = {
            val checked = result
            if (checked != null) {
                error = saveVisits(app, messages, table, checked)
                if (error == null) onDismiss()
            }
        },
    ) {
        Note("Usually ${WeekRoutine.label(o.usual)}")
        if (!Occurrences.isExtra(o.usual)) {
            Choices(listOf(false to "Just this visit", true to "This and future visits"), future) { future = it; error = null }
        }
        DateField("Day", on, onChange = { on = it }, optional = false)
        TimeField("Starts", from, onChange = { from = it })
        TimeField("Ends", until, onChange = { until = it })
        Field("What", what, { what = it })
        Field("Where", where, { where = it })
        if (!future) {
            TickRow("Skip this visit", skipped) { skipped = it; if (it) undecided = false }
            TickRow("Undecided", undecided) { undecided = it; if (it) skipped = false }
            if (o.changed) NamedButton("Back to usual") {
                error = saveVisits(app, messages, table,
                    TimetableEdit.changeOne(table, com.companionapp.core.OccurrenceChange(o.usual.id, o.patternDate.toString())))
                if (error == null) onDismiss()
            }
        }
        if (result != null) {
            Section("What changes")
            result.lines.forEach { Note(it) }
            result.problem?.let { Note(it) }
        }
        error?.let { Note(it) }
    }
}

@Composable
private fun OnceSheet(app: CompanionApp, table: Timetable, day: LocalDate, messages: BottomMessages, onDismiss: () -> Unit) {
    var what by rememberSaveable { mutableStateOf("") }
    var where by rememberSaveable { mutableStateOf("") }
    var with by rememberSaveable { mutableStateOf("") }
    var phone by rememberSaveable { mutableStateOf("") }
    var from by rememberSaveable { mutableStateOf("") }
    var until by rememberSaveable { mutableStateOf("") }
    var activity by rememberSaveable { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    // Cover for a job or class behaves like its usual hours.
    val like = WeekRoutine.refs(activity, table.routine, table.links).firstOrNull()?.block
    val chosenPhone = phone.ifBlank { like?.phone ?: "away" }
    val result = if (from.isBlank() || until.isBlank()) null else TimetableEdit.addOnce(table, day,
        RoutineBlock(start = from.trim(), end = until.trim(), what = what.trim(),
            where = where.trim(), with = with.trim(), phone = chosenPhone,
            kind = like?.kind.orEmpty()), activity.ifEmpty { null })
    EditSheet(
        title = "One-off visit", onDismiss = onDismiss, saveEnabled = result?.ok == true,
        dirty = what.isNotBlank() || where.isNotBlank() || with.isNotBlank() || phone.isNotBlank() ||
            from.isNotBlank() || until.isNotBlank() || activity.isNotBlank(),
        onSave = {
            val checked = result
            if (checked != null) {
                error = saveVisits(app, messages, table, checked)
                if (error == null) onDismiss()
            }
        },
    ) {
        Note("On ${dayName(day)} only.")
        if (table.week.activities.isNotEmpty()) {
            Choices(listOf("" to "Something else") + table.week.activities.map { it.id to it.title }, activity) { activity = it }
        }
        Field("What", what, { what = it })
        Field("Where", where, { where = it })
        Field("With", with, { with = it })
        Text("Phone")
        Choices(listOf("nearby" to "Nearby", "away" to "Away"),
            chosenPhone.takeIf { it in setOf("nearby", "away") }) { phone = it }
        if (chosenPhone !in setOf("nearby", "away")) Note("Phone: $chosenPhone")
        TimeField("Starts", from, onChange = { from = it })
        TimeField("Ends", until, onChange = { until = it })
        result?.after?.let { after ->
            Occurrences.overlaps(day, after.routine, after.changes).forEach {
                Note("Overlaps: ${it.first.block.what} and ${it.second.block.what}. You can leave it undecided after saving.")
            }
        }
        result?.problem?.let { Note(it) }
        error?.let { Note(it) }
    }
}
