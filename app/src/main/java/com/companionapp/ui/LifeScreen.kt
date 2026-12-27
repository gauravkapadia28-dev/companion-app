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
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.companionapp.CompanionApp
import com.companionapp.core.BlockRef
import com.companionapp.core.CastMember
import com.companionapp.core.Climate
import com.companionapp.core.DiaryEntry
import com.companionapp.core.Festival
import com.companionapp.core.HoursResult
import com.companionapp.core.LifeEngine
import com.companionapp.core.LocationPeriod
import com.companionapp.core.MonthClimate
import com.companionapp.core.OpenLoop
import com.companionapp.core.NoFixedPreview
import com.companionapp.core.Routine
import com.companionapp.core.RoutineBlock
import com.companionapp.core.RoutineCheck
import com.companionapp.core.RoutineDraft
import com.companionapp.core.RoutinePlanner
import com.companionapp.core.ShapingEvent
import com.companionapp.core.SimpleSchedule
import com.companionapp.core.StoryStep
import com.companionapp.core.Storyline
import com.companionapp.core.TheirPage
import com.companionapp.core.UsualHours
import com.companionapp.core.WeekKinds
import com.companionapp.core.WeekKindsHours
import com.companionapp.core.WeekLinks
import com.companionapp.core.WeekPlan
import com.companionapp.core.WeekRoutine
import com.companionapp.core.suggestPeople
import com.companionapp.core.suggestStorylines
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.util.Locale

private val timeRe = Regex("""^\d{1,2}:\d{2}$""")
private fun okTime(t: String) = timeRe.matches(t) && runCatching { LocalTime.parse(t.padStart(5, '0')) }.isSuccess
private fun okDate(t: String) = runCatching { LocalDate.parse(t) }.isSuccess
private fun normTime(t: String) = t.padStart(5, '0')

/** "Mon,Tue,Wed,Thu,Fri" reads as "Mon to Fri"; all seven as "Every day". */
internal fun daysWords(spec: String): String {
    val names = DayOfWeek.entries.associateBy { it.name.take(3).lowercase() }
    val picked = spec.split(',', ' ').mapNotNull { part -> names[part.trim().take(3).lowercase()] }.distinct()
        .sortedBy { it.value }
    val weekdays = listOf(DayOfWeek.MONDAY, DayOfWeek.TUESDAY, DayOfWeek.WEDNESDAY, DayOfWeek.THURSDAY, DayOfWeek.FRIDAY)
    return when {
        picked.isEmpty() || picked.size == 7 -> "Every day"
        picked == weekdays -> "Mon to Fri"
        picked.toSet() == setOf(DayOfWeek.SATURDAY, DayOfWeek.SUNDAY) -> "Sat and Sun"
        else -> picked.joinToString(", ") { it.getDisplayName(TextStyle.SHORT, Locale.ENGLISH) }
    }
}

/** "every week" down to "now and then", for the How often slider on a routine block. */
private fun chanceWords(c: Double): String = when {
    c >= 0.95 -> "every week"
    c >= 0.75 -> "most weeks"
    c >= 0.5 -> "some weeks"
    c >= 0.3 -> "now and then"
    else -> "rarely"
}

/** The chevron every card that opens an edit sheet carries. */
@Composable
private fun CardChevron() {
    Text("›", style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(start = 8.dp))
}

/**
 * Today (step 21, flow F11), a Their life screen: Yesterday, Today, Tomorrow; Right now with Clear it
 * when they are hurt; the day's blocks as a timeline, each opening an edit sheet; and What happened.
 */
@Composable
fun TodayScreen(app: CompanionApp, onBack: () -> Unit) {
    val version by app.store.changes.collectAsState()
    val life = app.engine.life
    val now = app.clock.now()
    val today = life.dateOf(now)
    var day by remember { mutableStateOf(today) }
    val plan = remember(version, day) { life.ensureDay(day) }
    val events = remember(version, day) { life.records.events(day.toString()).orEmpty() }
    var editing by remember { mutableStateOf<Int?>(null) }
    Column(Modifier.fillMaxSize()) {
        TopBar("Today", onBack = onBack)
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = 40.dp)) {
            ChipGroup {
                listOf(-1L to "Yesterday", 0L to "Today", 1L to "Tomorrow").forEach { (off, label) ->
                    FilterChip(selected = day == today.plusDays(off), onClick = { day = today.plusDays(off) }, label = { Text(label) })
                }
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
            Note(when (plan.source) {
                "nightly" -> "Planned by their overnight update."
                "you" -> "Edited by you."
                else -> "Worked out from their routine."
            })
            plan.blocks.forEachIndexed { i, b ->
                Card(Modifier.fillMaxWidth().padding(vertical = 3.dp).clickable { editing = i }) {
                    Row(Modifier.padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("${life.hm(b.start)}–${life.hm(b.end)}  ${b.what}")
                            Note(listOfNotNull(b.where.ifBlank { null }, b.with.ifBlank { null }?.let { "with $it" }, "phone ${b.phone}",
                                b.note.ifBlank { null }).joinToString(" · "))
                        }
                        CardChevron()
                    }
                }
            }
            if (events.isNotEmpty()) {
                Section("What happened")
                events.forEach { Note("${life.hm(it.at)}  ${it.text}") }
            }
        }
    }
    editing?.let { i ->
        val b = plan.blocks[i]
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
                life.records.savePlan(plan.copy(blocks = plan.blocks.toMutableList().also { it[i] = nb }, source = "you"))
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
}

/**
 * Routine and hours (step 21, flow F12; Round 4, A5b/A-D2): Sleep followed by each activity, grouped by
 * stable activity and block ids. Each activity offers Add hours, Varies or No fixed hours; a block is a
 * Regular commitment with Assign or Clear, and clearing detaches it without deleting it. Every edit is a
 * draft on this screen until the reviewed Save writes routine and links together and replans.
 */
@Composable
fun RoutineHoursScreen(app: CompanionApp, onBack: () -> Unit) {
    val version by app.store.changes.collectAsState()
    val life = app.engine.life
    val messages = LocalBottomMessages.current
    val typedWeek = remember(version) { app.engine.character().week }
    val plan = remember(version) { typedWeek ?: WeekPlan() }
    val saved = remember(version) { RoutinePlanner.start(life.routine(), WeekLinks.read(app.store)) }
    var draft by remember(version) { mutableStateOf(saved) }
    val dirty = RoutinePlanner.changed(saved, draft)
    var drafting by remember { mutableStateOf(false) }
    var blockEdit by remember { mutableStateOf<Pair<String?, String?>?>(null) }
    var noFixed by remember { mutableStateOf<NoFixedPreview?>(null) }
    var assignKey by remember { mutableStateOf<String?>(null) }
    var review by remember { mutableStateOf(false) }
    fun draftNow() {
        if (drafting) return
        drafting = true
        app.scope.launch { runCatching { life.draftLife() }; drafting = false }
    }
    Column(Modifier.fillMaxSize()) {
        TopBar("Routine and hours", onBack = onBack) {
            TextButton(enabled = !drafting, onClick = ::draftNow) { Text(if (drafting) "Drafting…" else "Draft routine") }
        }
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = 40.dp)) {
            if (dirty) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) { Note("Unsaved changes on this screen. Nothing is written until you save.") }
                    TextButton(onClick = { review = true }) { Text("Save changes") }
                    TextButton(onClick = { draft = saved }) { Text("Discard") }
                }
            } else {
                Note("Sleep followed by each activity. Every question here is optional; nothing is written until you review and save.")
            }
            RoutinePlanner.groups(plan, draft).forEach { group ->
                when {
                    group.isSleep -> {
                        Section("Sleep")
                        Note("Their sleep block or blocks. Edit the days, times or phone state; exact saved blocks carry no jitter.")
                        if (group.blocks.isEmpty()) Note("No sleep block yet.")
                        group.blocks.forEach { ref -> RoutineBlockCard(ref, false, { blockEdit = ref.key to null }, null, null) }
                    }
                    group.kind == "activity" -> {
                        Card(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
                            Column(Modifier.padding(12.dp)) {
                                Text(group.title, style = MaterialTheme.typography.titleSmall)
                                Note(WeekKinds.path(plan.activity(group.activityId)?.kind ?: "") + if (group.past) " · past period" else "")
                                ChipGroup {
                                    FilterChip(selected = group.mode == WeekKindsHours.REGULAR || group.blocks.isNotEmpty(),
                                        onClick = { blockEdit = null to group.activityId }, label = { Text("Add hours") })
                                    FilterChip(selected = group.mode == WeekKindsHours.VARIES,
                                        onClick = { draft = RoutinePlanner.setVaries(draft, group.activityId) }, label = { Text("Varies") })
                                    FilterChip(selected = group.mode == WeekKindsHours.NO_FIXED, onClick = {
                                        val pv = RoutinePlanner.noFixedPreview(plan, draft, group.activityId)
                                        if (pv.affected.isEmpty()) draft = RoutinePlanner.applyNoFixed(draft, group.activityId, true) else noFixed = pv
                                    }, label = { Text("No fixed hours") })
                                }
                                when {
                                    group.mode == WeekKindsHours.VARIES -> Note("Varies: no fixed timetable is added.")
                                    group.mode == WeekKindsHours.NO_FIXED -> Note("No fixed hours: flexible time, nothing invented.")
                                    group.blocks.isEmpty() -> Note("No hours added yet. Add hours, choose Varies, or No fixed hours.")
                                }
                                group.blocks.forEach { ref ->
                                    RoutineBlockCard(ref, true, { blockEdit = ref.key to group.activityId },
                                        { draft = RoutinePlanner.clearLink(draft, ref.key) }, null)
                                }
                            }
                        }
                    }
                    group.isUnlinked -> {
                        Section("Regular commitment")
                        Note("Blocks not attached to an activity. Assign one to an activity, or leave it as it is; clearing a link never deletes a block.")
                        group.blocks.forEach { ref ->
                            RoutineBlockCard(ref, false, { blockEdit = ref.key to null }, null, { assignKey = ref.key })
                        }
                    }
                }
            }
            if (typedWeek == null) Note("Their week is still read from an earlier setup. Save Their week to see each activity here; unlinked legacy blocks stay editable now.")
            else if (plan.activities.isEmpty()) Note("No activities yet. Add them in Their week (Who they are); unlinked legacy blocks stay editable here.")
        }
    }
    RoutineHoursDialogs(plan, draft, saved, dirty, life, messages, blockEdit, noFixed, assignKey, review,
        onDraft = { draft = it }, onBlockEdit = { blockEdit = it }, onNoFixed = { noFixed = it },
        onAssignKey = { assignKey = it }, onReview = { review = it })
}

@Composable
private fun RoutineHoursDialogs(
    plan: WeekPlan, draft: RoutineDraft, saved: RoutineDraft, dirty: Boolean,
    life: LifeEngine, messages: BottomMessages,
    blockEdit: Pair<String?, String?>?, noFixed: NoFixedPreview?, assignKey: String?, review: Boolean,
    onDraft: (RoutineDraft) -> Unit, onBlockEdit: (Pair<String?, String?>?) -> Unit,
    onNoFixed: (NoFixedPreview?) -> Unit, onAssignKey: (String?) -> Unit, onReview: (Boolean) -> Unit,
) {
    blockEdit?.let { (key, activityId) ->
        RoutineBlockSheet(plan, draft, key, activityId, onDraft = onDraft, onDismiss = { onBlockEdit(null) })
    }
    noFixed?.let { pv ->
        AlertDialog(onDismissRequest = { onNoFixed(null) }, title = { Text("Change to No fixed hours?") },
            text = { Column { pv.lines.forEach { Note(it) } } },
            confirmButton = {
                Row {
                    TextButton(onClick = { onDraft(RoutinePlanner.applyNoFixed(draft, pv.activityId, true)); onNoFixed(null) }) { Text("Keep unlinked") }
                    TextButton(onClick = { onDraft(RoutinePlanner.applyNoFixed(draft, pv.activityId, false)); onNoFixed(null) }) { Text("Remove blocks") }
                }
            },
            dismissButton = { TextButton(onClick = { onNoFixed(null) }) { Text("Cancel") } })
    }
    assignKey?.let { key ->
        AlertDialog(onDismissRequest = { onAssignKey(null) }, title = { Text("Assign this regular commitment?") },
            text = {
                Column {
                    Note("Choose the activity these hours belong to. The block keeps its id and wording.")
                    ChipGroup {
                        plan.activities.forEach { a ->
                            FilterChip(selected = false, onClick = { onDraft(RoutinePlanner.assign(draft, key, a.id)); onAssignKey(null) },
                                label = { Text(if (a.label.isBlank()) a.title else "${a.title} · ${a.label}") })
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { onAssignKey(null) }) { Text("Cancel") } })
    }
    if (review) {
        AlertDialog(onDismissRequest = { onReview(false) }, title = { Text("Save Routine and hours?") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    Note("Save writes their routine and activity hours, then replans today and upcoming days. Past events stay.")
                    val lines = RoutinePlanner.summaryLines(plan, draft)
                    if (lines.isEmpty()) Note("No blocks set: their days stay flexible.")
                    lines.forEach { Note(it) }
                }
            },
            confirmButton = {
                TextButton(enabled = dirty, onClick = {
                    val next = RoutinePlanner.normalized(draft)
                    onDraft(next)
                    life.applySchedule(next.routine, next.links)
                    onReview(false)
                    messages.show("Routine saved", "Undo") { life.applySchedule(saved.routine, saved.links) }
                }) { Text("Save") }
            },
            dismissButton = {
                Row {
                    TextButton(onClick = { onDraft(saved); onReview(false) }) { Text("Discard") }
                    TextButton(onClick = { onReview(false) }) { Text("Keep editing") }
                }
            })
    }
}

@Composable
private fun RoutineBlockCard(ref: BlockRef, linked: Boolean, onEdit: () -> Unit, onClear: (() -> Unit)?, onAssign: (() -> Unit)?) {
    val b = ref.block
    Card(Modifier.fillMaxWidth().padding(vertical = 3.dp)) {
        Column(Modifier.padding(10.dp)) {
            Text(WeekRoutine.label(b))
            Note(listOfNotNull(
                b.where.ifBlank { null }, b.with.ifBlank { null }?.let { "with $it" }, "phone ${b.phone}",
                if (b.chance < 1.0) chanceWords(b.chance) else null,
            ).joinToString(" · "))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) { Note(if (linked) "Regular commitment" else "Regular commitment · unlinked") }
                TextButton(onClick = onEdit) { Text("Edit") }
                if (linked && onClear != null) TextButton(onClick = onClear) { Text("Clear") }
                if (!linked && onAssign != null) TextButton(onClick = onAssign) { Text("Assign") }
            }
        }
    }
}

/** The draft block editor: day chips, local start/end and phone Nearby or Away; nothing is written until Save. */
@Composable
private fun RoutineBlockSheet(
    plan: WeekPlan, draft: RoutineDraft, key: String?, activityId: String?,
    onDraft: (RoutineDraft) -> Unit, onDismiss: () -> Unit,
) {
    val existing = key?.let { k -> draft.routine.blocks.firstOrNull { WeekRoutine.key(it) == k } }
    val activity = activityId?.let { plan.activity(it) }
    val weekdays = listOf("Mon", "Tue", "Wed", "Thu", "Fri", "Sat", "Sun")
    var days by remember(key, activityId) { mutableStateOf(existing?.days ?: "Mon,Wed") }
    var start by remember(key, activityId) { mutableStateOf(existing?.start ?: "10:00") }
    var end by remember(key, activityId) { mutableStateOf(existing?.end ?: "12:00") }
    var what by remember(key, activityId) { mutableStateOf(existing?.what ?: activity?.title.orEmpty()) }
    var where by remember(key, activityId) { mutableStateOf(existing?.where.orEmpty()) }
    var phone by remember(key, activityId) { mutableStateOf(existing?.phone ?: "nearby") }
    var error by remember(key, activityId) { mutableStateOf<String?>(null) }
    val selected = days.split(',', ' ').map { it.trim().take(3) }.filter { it.isNotEmpty() }.toSet()
    fun toggleDay(d: String) {
        val next = if (d in selected) selected - d else selected + d
        days = weekdays.filter { it in next }.joinToString(",")
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (existing != null) "Edit block" else "Add hours") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                if (activity != null) Note("For ${if (activity.label.isBlank()) activity.title else "${activity.title} · ${activity.label}"}.")
                Text("Days", style = MaterialTheme.typography.labelLarge)
                ChipGroup {
                    weekdays.forEach { d -> FilterChip(selected = d in selected, onClick = { toggleDay(d) }, label = { Text(d) }) }
                }
                Field("Starts", start, { start = it; error = null }, hint = "07:30")
                Field("Ends", end, { end = it; error = null })
                Field("What", what, { what = it; error = null })
                Field("Where", where, { where = it })
                Text("Phone", style = MaterialTheme.typography.labelLarge)
                ChipGroup {
                    listOf("nearby" to "Nearby", "away" to "Away").forEach { (p, label) ->
                        FilterChip(selected = phone == p, onClick = { phone = p }, label = { Text(label) })
                    }
                }
                if (phone !in setOf("nearby", "away")) Note("Phone: $phone")
                error?.let { Note(it) }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                val updated = RoutineBlock(
                    days = days, start = start, end = end, what = what, where = where,
                    with = existing?.with.orEmpty(), phone = phone, kind = existing?.kind.orEmpty(),
                    feel = existing?.feel.orEmpty(), chance = existing?.chance ?: 1.0, jitterMinutes = 0,
                    id = existing?.id.orEmpty(),
                )
                val res = if (existing != null) RoutinePlanner.editBlock(draft, key!!, updated)
                else RoutinePlanner.addHours(plan, draft, activityId.orEmpty(), days, start, end, what, where, phone, existing?.kind.orEmpty())
                if (res.ok) { onDraft(res.draft!!); onDismiss() } else error = res.problem
            }) { Text(if (existing != null) "Done" else "Add") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

/** People (step 21): the cast, + Add someone, Suggest people (from the one suggest context) each with Keep or Skip. */
@Composable
fun PeopleScreen(app: CompanionApp, onBack: () -> Unit) {
    val version by app.store.changes.collectAsState()
    val life = app.engine.life
    val messages = LocalBottomMessages.current
    val cast = remember(version) { life.records.cast().sortedBy { it.name } }
    var editing by remember { mutableStateOf<CastMember?>(null) }
    var proposals by remember { mutableStateOf<List<CastMember>>(emptyList()) }
    var suggesting by remember { mutableStateOf(false) }
    var note by remember { mutableStateOf<String?>(null) }
    fun suggest() {
        if (suggesting) return
        suggesting = true
        note = null
        app.scope.launch {
            val got = try {
                app.engine.suggestPeople()
            } catch (e: CancellationException) {
                throw e
            } catch (e: com.companionapp.core.CapReachedException) {
                note = "Today's cap of " + '$' + "%.2f".format(e.cap) + " is reached. It resets at midnight."
                emptyList()
            } catch (e: com.companionapp.core.NoProviderException) {
                note = e.message
                emptyList()
            } catch (_: Exception) {
                emptyList()
            }
            suggesting = false
            proposals = got
            if (got.isEmpty() && note == null) note = "No new people this time."
        }
    }
    Column(Modifier.fillMaxSize()) {
        TopBar("People", onBack = onBack) {
            TextButton(enabled = !suggesting, onClick = ::suggest) { Text(if (suggesting) "Thinking…" else "Suggest people") }
        }
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = 40.dp)) {
            Note("The people in their life. They talk about them as they would anyone they know; new ones appear now and then.")
            note?.let { Note(it) }
            if (proposals.isNotEmpty()) {
                Section("Suggested people")
                Note("Anyone Family and Friends mention who isn't on the list yet. Keep one to add them, or Skip it for this list. Skip filters the current proposals only.")
                proposals.forEach { p ->
                    Card(Modifier.fillMaxWidth().padding(vertical = 3.dp)) {
                        Column(Modifier.padding(10.dp)) {
                            Text(p.name + if (p.relation.isNotBlank()) ", ${p.relation}" else "")
                            if (p.traits.isNotBlank()) Note(p.traits)
                            if (p.notes.isNotBlank()) Note(p.notes)
                            Row {
                                TextButton(onClick = {
                                    life.records.saveCast(p.copy(id = life.records.newId("c")))
                                    proposals = proposals.filterNot { it === p }
                                }) { Text("Keep") }
                                TextButton(onClick = { proposals = proposals.filterNot { it === p } }) { Text("Skip") }
                            }
                        }
                    }
                }
            }
            OutlinedButton(onClick = { editing = CastMember("", "") }) { Text("Add someone") }
            if (cast.isEmpty()) Note("No one yet. Add someone they know, or tap Suggest people.")
            cast.forEach { c ->
                Card(Modifier.fillMaxWidth().padding(vertical = 3.dp).clickable { editing = c }) {
                    Row(Modifier.padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(c.name + if (c.relation.isNotBlank()) ", ${c.relation}" else "")
                            if (c.traits.isNotBlank()) Note(c.traits)
                            if (c.notes.isNotBlank()) Note(c.notes)
                        }
                        CardChevron()
                    }
                }
            }
        }
    }
    editing?.let { c -> PersonSheet(app, c, messages) { editing = null } }
}

@Composable
private fun PersonSheet(app: CompanionApp, c: CastMember, messages: BottomMessages, onDismiss: () -> Unit) {
    val life = app.engine.life
    var name by remember(c) { mutableStateOf(c.name) }
    var relation by remember(c) { mutableStateOf(c.relation) }
    var traits by remember(c) { mutableStateOf(c.traits) }
    var notes by remember(c) { mutableStateOf(c.notes) }
    val dirty = listOf(name, relation, traits, notes) != listOf(c.name, c.relation, c.traits, c.notes)
    EditSheet(
        title = if (c.id.isBlank()) "Add someone" else c.name.ifBlank { "Person" },
        onDismiss = onDismiss, dirty = dirty, saveEnabled = name.isNotBlank(),
        onDelete = if (c.id.isNotBlank()) ({
            life.records.deleteCast(c.id)
            onDismiss()
            messages.show("Deleted", "Undo") { life.records.saveCast(c) }
        }) else null,
        onSave = {
            life.records.saveCast(c.copy(id = c.id.ifBlank { life.records.newId("c") }, name = name.trim(),
                relation = relation.trim(), traits = traits.trim(), notes = notes.trim()))
            onDismiss()
        },
    ) {
        Field("Name", name, { name = it })
        Field("Who they are to them", relation, { relation = it }, hint = "sister, oldest friend, flatmate")
        Field("What they're like", traits, { traits = it }, minLines = 2)
        Field("Notes", notes, { notes = it }, minLines = 2)
    }
}

/** Places and trips (step 21): home city (opens Who they are) and the trips and stays, + Add a trip. */
@Composable
fun PlacesScreen(app: CompanionApp, onBack: () -> Unit, onWho: () -> Unit) {
    val version by app.store.changes.collectAsState()
    val life = app.engine.life
    val messages = LocalBottomMessages.current
    val places = remember(version) { life.records.places().sortedByDescending { it.start } }
    val city = remember(version) { app.engine.character().city.trim() }
    var editing by remember { mutableStateOf<LocationPeriod?>(null) }
    val today = life.dateOf(app.clock.now())
    Column(Modifier.fillMaxSize()) {
        TopBar("Places and trips", onBack = onBack)
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = 40.dp)) {
            Section("Home")
            Card(Modifier.fillMaxWidth().padding(vertical = 3.dp).clickable(onClick = onWho)) {
                Row(Modifier.padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(city.ifBlank { "No city yet" })
                        Note("Their home city is part of who they are; tap to change it.")
                    }
                    CardChevron()
                }
            }
            Section("Trips and stays")
            Note("A stretch somewhere else, like a work trip or a month at their parents'. Their routine pauses while they're away.")
            OutlinedButton(onClick = {
                editing = LocationPeriod("", "", today.plusDays(7).toString(), today.plusDays(10).toString())
            }) { Text("Add a trip") }
            if (places.isEmpty()) Note("No trips planned. Add one and their days follow it.")
            places.forEach { p ->
                Card(Modifier.fillMaxWidth().padding(vertical = 3.dp).clickable { editing = p }) {
                    Row(Modifier.padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("${p.place}, ${p.start} to ${p.end}")
                            if (p.reason.isNotBlank()) Note(p.reason)
                        }
                        CardChevron()
                    }
                }
            }
        }
    }
    editing?.let { p -> PlaceSheet(app, p, today, messages) { editing = null } }
}

@Composable
private fun PlaceSheet(app: CompanionApp, p: LocationPeriod, today: LocalDate, messages: BottomMessages, onDismiss: () -> Unit) {
    val life = app.engine.life
    var place by remember(p) { mutableStateOf(p.place) }
    var from by remember(p) { mutableStateOf(p.start) }
    var until by remember(p) { mutableStateOf(p.end) }
    var reason by remember(p) { mutableStateOf(p.reason) }
    var error by remember(p) { mutableStateOf<String?>(null) }
    val dirty = listOf(place, from, until, reason) != listOf(p.place, p.start, p.end, p.reason)
    EditSheet(
        title = if (p.id.isBlank()) "Add a trip" else "Trip to ${p.place}",
        onDismiss = onDismiss, dirty = dirty,
        onDelete = if (p.id.isNotBlank()) ({
            life.records.deletePlace(p.id)
            life.replanFrom(today)
            onDismiss()
            messages.show("Deleted", "Undo") {
                life.records.savePlace(p)
                life.replanFrom(life.dateOf(app.clock.now()))
            }
        }) else null,
        onSave = {
            when {
                place.isBlank() -> error = "Where are they going?"
                !okDate(from) || !okDate(until) -> error = "Dates look like 2026-12-20."
                LocalDate.parse(until).isBefore(LocalDate.parse(from)) -> error = "It ends before it starts."
                else -> {
                    life.records.savePlace(p.copy(id = p.id.ifBlank { life.records.newId("p") }, place = place.trim(),
                        start = from.trim(), end = until.trim(), reason = reason.trim()))
                    life.replanFrom(today)
                    onDismiss()
                }
            }
        },
    ) {
        Field("Place", place, { place = it })
        Field("From", from, { from = it }, hint = "2026-12-20")
        Field("Until (that day too)", until, { until = it }, hint = "2026-12-23")
        Field("Why", reason, { reason = it })
        error?.let { Note(it) }
    }
}

/** Storylines (step 21): threads running through their life, Start a storyline, Suggest one (Keep or Skip), End it. */
@Composable
fun StorylinesScreen(app: CompanionApp, onBack: () -> Unit) {
    val version by app.store.changes.collectAsState()
    val life = app.engine.life
    val messages = LocalBottomMessages.current
    val stories = remember(version) {
        life.records.storylines().sortedWith(compareByDescending<Storyline> { it.active }.thenBy { it.nextStepOn })
    }
    var editing by remember { mutableStateOf<Storyline?>(null) }
    var proposals by remember { mutableStateOf<List<Storyline>>(emptyList()) }
    var suggesting by remember { mutableStateOf(false) }
    var note by remember { mutableStateOf<String?>(null) }
    fun suggest() {
        if (suggesting) return
        suggesting = true
        note = null
        app.scope.launch {
            val got = try {
                app.engine.suggestStorylines()
            } catch (e: CancellationException) {
                throw e
            } catch (e: com.companionapp.core.CapReachedException) {
                note = "Today's cap of " + '$' + "%.2f".format(e.cap) + " is reached. It resets at midnight."
                emptyList()
            } catch (e: com.companionapp.core.NoProviderException) {
                note = e.message
                emptyList()
            } catch (_: Exception) {
                emptyList()
            }
            suggesting = false
            proposals = got
            if (got.isEmpty() && note == null) note = "No ideas this time."
        }
    }
    Column(Modifier.fillMaxSize()) {
        TopBar("Storylines", onBack = onBack) {
            TextButton(enabled = !suggesting, onClick = ::suggest) { Text(if (suggesting) "Thinking…" else "Suggest one") }
        }
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = 40.dp)) {
            Note("Threads running through their life, a few at a time. The overnight update moves one or two on, a step at a time. Big changes wait for your yes on Big changes.")
            note?.let { Note(it) }
            if (proposals.isNotEmpty()) {
                Section("Suggested storylines")
                proposals.forEach { s ->
                    Card(Modifier.fillMaxWidth().padding(vertical = 3.dp)) {
                        Column(Modifier.padding(10.dp)) {
                            Text(s.title)
                            Note("${if (s.who == "self") "their own" else s.who} · ${s.kind}")
                            s.steps.forEach { Note(it.text) }
                            Row {
                                TextButton(onClick = {
                                    life.records.saveStory(s.copy(id = life.records.newId("s")))
                                    proposals = proposals.filterNot { it === s }
                                }) { Text("Keep") }
                                TextButton(onClick = { proposals = proposals.filterNot { it === s } }) { Text("Skip") }
                            }
                        }
                    }
                }
            }
            OutlinedButton(onClick = {
                editing = Storyline("", "", nextStepOn = life.dateOf(app.clock.now()).plusDays(3).toString())
            }) { Text("Start a storyline") }
            if (stories.isEmpty()) Note("Nothing going on in their life right now. Start a storyline, or tap Suggest one.")
            stories.forEach { s ->
                Card(Modifier.fillMaxWidth().padding(vertical = 3.dp).clickable { editing = s }) {
                    Column(Modifier.padding(10.dp)) {
                        Text(s.title + if (!s.active) " (over)" else "")
                        Note("${if (s.who == "self") "their own" else s.who} · ${s.kind} · ${Storyline.STAGES.getOrElse(s.stage) { "" }}" +
                            if (s.active) " · next step around ${s.nextStepOn}" else "")
                        s.steps.forEach { Note("${it.date}: ${it.text}") }
                        if (s.active) TextButton(onClick = {
                            val before = s
                            life.records.saveStory(s.copy(active = false, stage = 4))
                            messages.show("Ended", "Undo") { life.records.saveStory(before) }
                        }) { Text("End it") }
                    }
                }
            }
        }
    }
    editing?.let { s -> StorySheet(app, s, messages) { editing = null } }
}

@Composable
private fun StorySheet(app: CompanionApp, s: Storyline, messages: BottomMessages, onDismiss: () -> Unit) {
    val life = app.engine.life
    val today = life.dateOf(app.clock.now()).toString()
    var title by remember(s) { mutableStateOf(s.title) }
    var who by remember(s) { mutableStateOf(s.who) }
    var kind by remember(s) { mutableStateOf(s.kind) }
    var next by remember(s) { mutableStateOf("") }
    val dirty = listOf(title, who, kind, next) != listOf(s.title, s.who, s.kind, "")
    EditSheet(
        title = if (s.id.isBlank()) "New storyline" else "Edit storyline",
        onDismiss = onDismiss, dirty = dirty, saveEnabled = title.isNotBlank(),
        onDelete = if (s.id.isNotBlank()) ({
            life.records.deleteStory(s.id)
            onDismiss()
            messages.show("Deleted", "Undo") { life.records.saveStory(s) }
        }) else null,
        onSave = {
            val steps = if (next.isNotBlank()) s.steps + StoryStep(today, s.stage, next.trim()) else s.steps
            life.records.saveStory(s.copy(id = s.id.ifBlank { life.records.newId("s") }, title = title.trim(),
                who = who.trim().ifBlank { "self" }, kind = kind.trim().ifBlank { "other" }, steps = steps))
            onDismiss()
        },
    ) {
        Field("Title", title, { title = it })
        Field("Whose (a person's name, or self)", who, { who = it })
        Field("Kind", kind, { kind = it }, hint = "work, friend, family, hobby, home, health")
        Field(if (s.id.isBlank()) "How it starts" else "Add what happened next (optional)", next, { next = it }, minLines = 2)
    }
}

private fun splitList(s: String): List<String> = s.split(',').map { it.trim() }.filter { it.isNotBlank() }

/** Their past (step 21): drafts found in their story (Keep, Edit, Skip), Find events in their story, + Add an event, Draft from a sentence. */
@Composable
fun TheirPastScreen(app: CompanionApp, onBack: () -> Unit) {
    val version by app.store.changes.collectAsState()
    val messages = LocalBottomMessages.current
    val events = remember(version) { app.engine.shaping.all() }
    var editing by remember { mutableStateOf<ShapingEvent?>(null) }
    var drafting by remember { mutableStateOf(false) }
    var sentence by remember { mutableStateOf("") }
    var draftBusy by remember { mutableStateOf(false) }
    var draftError by remember { mutableStateOf<String?>(null) }
    var seedBusy by remember { mutableStateOf(false) }
    var seedEmpty by remember { mutableStateOf(false) }
    var seedProblem by remember { mutableStateOf<String?>(null) }
    var seedDrafts by remember { mutableStateOf<List<ShapingEvent>>(emptyList()) }

    fun readStory() {
        if (seedBusy) return
        seedBusy = true
        seedEmpty = false
        seedProblem = null
        seedDrafts = emptyList()
        app.scope.launch {
            try {
                seedDrafts = app.engine.shapingAssist.seedFromBiography()
                seedEmpty = seedDrafts.isEmpty()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                seedProblem = com.companionapp.core.RoleText.callProblem(e)
                seedDrafts = emptyList()
                seedEmpty = seedProblem == null
            } finally {
                seedBusy = false
            }
        }
    }
    fun removeSeedDraft(draft: ShapingEvent) { seedDrafts = seedDrafts.filterNot { it === draft } }

    Column(Modifier.fillMaxSize()) {
        TopBar("Their past", onBack = onBack) {
            if (app.engine.character().biography.isNotBlank()) {
                TextButton(enabled = !seedBusy, onClick = ::readStory) {
                    Text(if (seedBusy) "Reading…" else if (app.engine.shapingAssist.seeded()) "Find events again" else "Find events in their story")
                }
            }
            TextButton(onClick = { sentence = ""; draftError = null; drafting = true }) { Text("Draft from a sentence") }
        }
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = 40.dp)) {
            if (seedEmpty) Note("Nothing found this time.")
            seedProblem?.let { Note(it) }
            if (seedDrafts.isNotEmpty()) Section("Drafts from their story")
            seedDrafts.forEach { draft ->
                Card(Modifier.fillMaxWidth().padding(vertical = 3.dp)) {
                    Column(Modifier.padding(10.dp)) {
                        Text(draft.title, style = MaterialTheme.typography.bodyLarge)
                        if (draft.whenText.isNotBlank()) Note(draft.whenText)
                        Text(draft.whatHappened)
                        if (draft.effectNow.isNotBlank()) Note(draft.effectNow)
                        Row {
                            TextButton(onClick = {
                                val now = app.clock.now()
                                app.engine.evolution.saveShapingEvent(draft.copy(
                                    id = app.engine.shaping.newId(), createdAt = now, updatedAt = now,
                                ))
                                removeSeedDraft(draft)
                            }) { Text("Keep") }
                            TextButton(onClick = { editing = draft }) { Text("Edit") }
                            TextButton(onClick = { removeSeedDraft(draft) }) { Text("Skip") }
                        }
                    }
                }
            }
            Note("Things that happened to them before you met, and how each still shows in the way they act. The 'how it shows now' line is always part of who they are; the full story only comes up when a conversation touches it, and they decide whether to tell it.")
            OutlinedButton(onClick = { editing = ShapingEvent(id = "") }) { Text("Add an event") }
            if (events.isEmpty() && seedDrafts.isEmpty()) Note("Nothing yet. Add one above, or find events in their story.")
            events.forEach { e ->
                Card(Modifier.fillMaxWidth().padding(vertical = 3.dp).clickable { editing = e }) {
                    Row(Modifier.padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(e.title.ifBlank { e.whatHappened.take(60) }, style = MaterialTheme.typography.bodyLarge)
                            Note(listOf(e.whenText, e.processed, "shows up ${e.showsUp}").filter { it.isNotBlank() }.joinToString(" · ") +
                                (if (e.sharedWithUser) " · they've told you" else ""))
                            if (e.effectNow.isNotBlank()) Note(e.effectNow)
                        }
                        CardChevron()
                    }
                }
            }
            Note("Every change here can be undone from History.")
        }
    }
    if (drafting) {
        AlertDialog(
            onDismissRequest = { if (!draftBusy) drafting = false },
            title = { Text("Draft from a sentence") },
            text = {
                Column {
                    Field("In one sentence", sentence, { sentence = it })
                    draftError?.let { Note(it) }
                }
            },
            confirmButton = {
                TextButton(enabled = !draftBusy && sentence.isNotBlank(), onClick = {
                    draftBusy = true
                    draftError = null
                    app.scope.launch {
                        val d = try {
                            app.engine.shapingAssist.draft(sentence)
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: com.companionapp.core.NoProviderException) {
                            draftError = e.message
                            null
                        } catch (_: Exception) {
                            null
                        }
                        draftBusy = false
                        if (d != null) {
                            drafting = false
                            editing = d
                        } else if (draftError == null) draftError = "Couldn't draft that one."
                    }
                }) { Text(if (draftBusy) "Drafting…" else "Draft") }
            },
            dismissButton = { TextButton(enabled = !draftBusy, onClick = { drafting = false }) { Text("Cancel") } },
        )
    }
    editing?.let { ev ->
        TheirPastSheet(app, ev, messages, onSaved = { removeSeedDraft(ev) }) { editing = null }
    }
}

@Composable
private fun TheirPastSheet(app: CompanionApp, ev: ShapingEvent, messages: BottomMessages, onSaved: () -> Unit, onDismiss: () -> Unit) {
    val engine = app.engine
    var title by remember(ev) { mutableStateOf(ev.title) }
    var whenText by remember(ev) { mutableStateOf(ev.whenText) }
    var whatHappened by remember(ev) { mutableStateOf(ev.whatHappened) }
    var people by remember(ev) { mutableStateOf(ev.people.joinToString(", ")) }
    var processed by remember(ev) { mutableStateOf(ev.processed) }
    var processedNotes by remember(ev) { mutableStateOf(ev.processedNotes) }
    var effectNow by remember(ev) { mutableStateOf(ev.effectNow) }
    var triggers by remember(ev) { mutableStateOf(ev.triggers.joinToString(", ")) }
    var showsUp by remember(ev) { mutableStateOf(ev.showsUp) }
    var error by remember(ev) { mutableStateOf<String?>(null) }
    fun currentDraft() = ShapingEvent(
        id = ev.id, title = title, whenText = whenText, whatHappened = whatHappened,
        people = splitList(people), processed = processed, processedNotes = processedNotes,
        effectNow = effectNow, triggers = splitList(triggers), showsUp = showsUp,
        sharedWithUser = ev.sharedWithUser, createdAt = ev.createdAt, updatedAt = ev.updatedAt,
    )
    val dirty = listOf(title, whenText, whatHappened, people, processed, processedNotes, effectNow, triggers, showsUp) !=
        listOf(ev.title, ev.whenText, ev.whatHappened, ev.people.joinToString(", "), ev.processed, ev.processedNotes,
            ev.effectNow, ev.triggers.joinToString(", "), ev.showsUp)
    EditSheet(
        title = if (ev.id.isBlank()) "Add an event" else "Their past",
        onDismiss = onDismiss, dirty = dirty,
        onDelete = if (ev.id.isNotBlank()) ({
            engine.evolution.deleteShapingEvent(ev.id)
            onDismiss()
            messages.show("Deleted", "Undo") { engine.evolution.saveShapingEvent(ev) }
        }) else null,
        onSave = {
            if (title.isBlank() && whatHappened.isBlank()) {
                error = "Give it a title or say what happened."
            } else {
                val p = processed.trim().lowercase().takeIf { it in setOf("raw", "working through it", "mostly at peace", "resolved") }
                    ?: "working through it"
                val s = showsUp.trim().lowercase().takeIf { it in setOf("rarely", "sometimes", "often") } ?: "sometimes"
                engine.evolution.saveShapingEvent(ev.copy(
                    title = title.trim(), whenText = whenText.trim(), whatHappened = whatHappened.trim(),
                    people = splitList(people), processed = p, processedNotes = processedNotes.trim(),
                    effectNow = effectNow.trim(), triggers = splitList(triggers), showsUp = s,
                ))
                onSaved()
                onDismiss()
            }
        },
    ) {
        SuggestField("Title", title, { title = it }, scope = app.scope,
            suggest = { engine.shapingAssist.suggest(currentDraft(), "title") })
        SuggestField("When", whenText, { whenText = it }, hint = "when she was 14, or a year", scope = app.scope,
            suggest = { engine.shapingAssist.suggest(currentDraft(), "whenText") })
        SuggestField("What happened", whatHappened, { whatHappened = it }, minLines = 3, scope = app.scope,
            suggest = { engine.shapingAssist.suggest(currentDraft(), "whatHappened") })
        SuggestField("People", people, { people = it }, hint = "names, comma separated", scope = app.scope,
            suggest = { engine.shapingAssist.suggest(currentDraft(), "people") })
        SuggestField("How far they've come with it", processed, { processed = it },
            hint = "raw, working through it, mostly at peace, resolved", scope = app.scope,
            suggest = { engine.shapingAssist.suggest(currentDraft(), "processed") })
        Field("Notes on that", processedNotes, { processedNotes = it })
        SuggestField("How it shows now", effectNow, { effectNow = it }, minLines = 2,
            hint = "a behaviour today, e.g. goes quiet when plans change last minute", scope = app.scope,
            suggest = { engine.shapingAssist.suggest(currentDraft(), "effectNow") })
        SuggestField("What brings it up", triggers, { triggers = it }, hint = "topics or situations, comma separated",
            scope = app.scope, suggest = { engine.shapingAssist.suggest(currentDraft(), "triggers") })
        Field("How often it surfaces", showsUp, { showsUp = it }, hint = "rarely, sometimes, often")
        error?.let { Note(it) }
    }
}

/** Diary (step 21): entries newest first; tapping one opens it to read with Correct it in the top bar. */
@Composable
fun DiaryScreen(app: CompanionApp, onBack: () -> Unit) {
    val version by app.store.changes.collectAsState()
    val life = app.engine.life
    val entries = remember(version) { life.records.diaryAll().sortedByDescending { it.date } }
    var reading by remember { mutableStateOf<DiaryEntry?>(null) }
    Column(Modifier.fillMaxSize()) {
        TopBar("Diary", onBack = onBack)
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = 40.dp)) {
            Note("Their own notes on each day, written overnight. They draw on the last couple when you ask how things have been. Tap one to read it; Correct it fixes what's off.")
            if (entries.isEmpty()) Note("They write a diary entry each night. The first one appears tomorrow morning.")
            entries.forEach { e ->
                Card(Modifier.fillMaxWidth().padding(vertical = 3.dp).clickable { reading = e }) {
                    Row(Modifier.padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(e.date, style = MaterialTheme.typography.labelMedium)
                            Text(e.text, maxLines = 4, overflow = TextOverflow.Ellipsis)
                        }
                        CardChevron()
                    }
                }
            }
        }
    }
    reading?.let { e -> DiaryReader(app, e) { reading = null } }
}

@Composable
private fun DiaryReader(app: CompanionApp, e: DiaryEntry, onDismiss: () -> Unit) {
    val life = app.engine.life
    var correcting by remember(e) { mutableStateOf(false) }
    var text by remember(e) { mutableStateOf(e.text) }
    Dialog(
        onDismissRequest = { if (correcting) correcting = false else onDismiss() },
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surface) {
            Column(Modifier.fillMaxSize()) {
                Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    TextButton(onClick = { if (correcting) correcting = false else onDismiss() }) { Text("Back") }
                    Text(e.date, style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f).padding(start = 8.dp))
                    if (!correcting) {
                        TextButton(onClick = { correcting = true }) { Text("Correct it") }
                    } else {
                        Button(enabled = text.isNotBlank(), onClick = {
                            life.records.saveDiary(e.copy(text = text.trim()))
                            onDismiss()
                        }) { Text("Save") }
                    }
                }
                Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = 32.dp)) {
                    if (correcting) Field("Entry", text, { text = it }, minLines = 8) else Text(text)
                }
            }
        }
    }
}

private val loopKinds = listOf("event", "decision", "waiting_on", "worry", "plan_together", "promise")
private val loopTimeFmt = DateTimeFormatter.ofPattern("EEE d MMM HH:mm", Locale.getDefault())
private fun fmtLoopTime(at: Long): String = loopTimeFmt.format(Instant.ofEpochMilli(at).atZone(ZoneId.systemDefault()))

@Composable
private fun StoryLoopNote(loop: OpenLoop) {
    if (loop.storyId.isBlank()) return
    val latest = loop.storyNote.takeIf { it.isNotBlank() }?.let { " · $it" }.orEmpty()
    Text("from their life$latest", style = MaterialTheme.typography.bodySmall, maxLines = 3, overflow = TextOverflow.Ellipsis)
}

/** Things to follow up (step 21): Your things and Their things, Done / Called off / Mute with Undo, Show closed, + Add one. */
@Composable
fun FollowUpsScreen(app: CompanionApp, onBack: () -> Unit) {
    val version by app.store.changes.collectAsState()
    val loops = app.engine.loops
    val messages = LocalBottomMessages.current
    val all = remember(version) { loops.all() }
    var editing by remember { mutableStateOf<OpenLoop?>(null) }
    var adding by remember { mutableStateOf(false) }
    var showClosedYours by remember { mutableStateOf(false) }
    var showClosedTheirs by remember { mutableStateOf(false) }

    fun act(l: OpenLoop, state: String, label: String) {
        loops.update(l.id, state, null, null, app.clock.now())
        messages.show(label, "Undo") { loops.save(l) }
    }

    @Composable
    fun section(title: String, owner: String, expanded: Boolean, onToggle: () -> Unit) {
        val mine = all.filter { it.owner == owner }
        val active = mine.filter { it.state == "open" || it.state == "muted" }
            .sortedWith(compareBy<OpenLoop> { it.dueAt == null }.thenBy { it.dueAt ?: Long.MAX_VALUE })
        val closed = mine.filter { it.state == "done" || it.state == "cancelled" || it.state == "lapsed" }
            .sortedByDescending { it.closedAt ?: it.updatedAt }
        Section(title)
        if (active.isEmpty()) Note("Nothing open. Add one, or wait for one to come up in your chats.")
        active.forEach { l ->
            Card(Modifier.fillMaxWidth().padding(vertical = 3.dp).clickable { editing = l }) {
                Column(Modifier.padding(10.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(l.what)
                            StoryLoopNote(l)
                            Note(listOfNotNull(
                                l.dueText.ifBlank { "no date" },
                                l.kind,
                                "importance ${l.importance}",
                                if (l.state == "muted") "(muted)" else null,
                            ).joinToString(" · "))
                            l.followUps.firstOrNull { !it.done }?.let { Note("Next check-in ${fmtLoopTime(it.at)}") }
                        }
                        CardChevron()
                    }
                    Row {
                        TextButton(onClick = { act(l, "done", "Done") }) { Text("Done") }
                        TextButton(onClick = { act(l, "cancelled", "Called off") }) { Text("Called off") }
                        TextButton(onClick = {
                            if (l.state == "muted") act(l, "open", "Unmuted") else act(l, "muted", "Muted")
                        }) { Text(if (l.state == "muted") "Unmute" else "Mute") }
                    }
                }
            }
        }
        if (closed.isNotEmpty()) {
            TextButton(onClick = onToggle) { Text(if (expanded) "Hide closed (${closed.size})" else "Show closed (${closed.size})") }
            if (expanded) closed.forEach { l ->
                Card(Modifier.fillMaxWidth().padding(vertical = 3.dp)) {
                    Column(Modifier.padding(10.dp)) {
                        Text(l.what)
                        StoryLoopNote(l)
                        Note(listOfNotNull(l.state, l.outcome.ifBlank { null }, l.dueText.ifBlank { null }).joinToString(" · "))
                        TextButton(onClick = {
                            loops.delete(l.id)
                            messages.show("Deleted", "Undo") { loops.save(l) }
                        }) { Text("Delete") }
                    }
                }
            }
        }
    }

    Column(Modifier.fillMaxSize()) {
        TopBar("Things to follow up", onBack = onBack)
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = 40.dp)) {
            Note("Unfinished things in your life and in theirs. It checks in when one falls due, once or twice, and lets go if nothing comes of it. Muted ones are never asked about.")
            OutlinedButton(onClick = { adding = true }) { Text("Add one") }
            section("Your things", "user", showClosedYours) { showClosedYours = !showClosedYours }
            section("Their things", "companion", showClosedTheirs) { showClosedTheirs = !showClosedTheirs }
        }
    }
    if (adding) LoopSheet(app, null, messages) { adding = false }
    editing?.let { l -> LoopSheet(app, l, messages) { editing = null } }
}

@Composable
private fun LoopSheet(app: CompanionApp, loop: OpenLoop?, messages: BottomMessages, onDismiss: () -> Unit) {
    val loops = app.engine.loops
    val isNew = loop == null
    var what by remember(loop) { mutableStateOf(loop?.what.orEmpty()) }
    var whenText by remember(loop) { mutableStateOf(loop?.dueText.orEmpty()) }
    var owner by remember(loop) { mutableStateOf(if (loop == null || loop.owner != "companion") "you" else "them") }
    var kind by remember(loop) { mutableStateOf(loop?.kind ?: "event") }
    var importance by remember(loop) { mutableStateOf((loop?.importance ?: 3).toString()) }
    var outcome by remember(loop) { mutableStateOf(loop?.outcome.orEmpty()) }
    val dirty = if (isNew) what.isNotBlank() || whenText.isNotBlank()
        else listOf(what, whenText, outcome) != listOf(loop?.what.orEmpty(), loop?.dueText.orEmpty(), loop?.outcome.orEmpty())
    EditSheet(
        title = if (isNew) "Add one" else "Edit loop",
        onDismiss = onDismiss, dirty = dirty, saveEnabled = what.isNotBlank(),
        onDelete = if (loop != null) ({
            loops.delete(loop.id)
            onDismiss()
            messages.show("Deleted", "Undo") { loops.save(loop) }
        }) else null,
        onSave = {
            if (what.isNotBlank()) {
                if (isNew) {
                    val o = if (owner.trim().lowercase().startsWith("t")) "companion" else "user"
                    val k = kind.trim().lowercase().takeIf { it in loopKinds } ?: "event"
                    val imp = importance.trim().toIntOrNull()?.coerceIn(1, 5) ?: 3
                    loops.add(o, what.trim(), k, whenText.trim(), imp, emptyList(), app.clock.now())
                    onDismiss()
                } else {
                    val now = app.clock.now()
                    // Each step re-reads the record, so a moved date isn't overwritten by the older copy.
                    if (whenText.trim() != loop.dueText.trim()) loops.update(loop.id, "moved", whenText.trim(), null, now)
                    if (what.trim() != loop.what) loops.get(loop.id)?.let { loops.save(it.copy(what = what.trim(), updatedAt = now)) }
                    if (outcome.trim() != loop.outcome) loops.update(loop.id, null, null, outcome.trim(), now)
                    onDismiss()
                }
            }
        },
    ) {
        if (isNew) Note("Kinds: " + loopKinds.joinToString(", ") + ". Whose: you or them.")
        Field("What", what, { what = it })
        Field("When (as you'd say it)", whenText, { whenText = it })
        if (isNew) {
            Field("Whose (you or them)", owner, { owner = it })
            Field("Kind", kind, { kind = it }, hint = loopKinds.joinToString(", "))
            Field("Importance 1 to 5", importance, { importance = it })
        } else {
            Field("Outcome", outcome, { outcome = it }, minLines = 2)
        }
    }
}

/** Seasons and holidays (step 21): weather by month for their city, and festivals and holidays for the year. */
@Composable
fun SeasonsScreen(app: CompanionApp, onBack: () -> Unit) {
    val version by app.store.changes.collectAsState()
    val life = app.engine.life
    val messages = LocalBottomMessages.current
    val city = remember(version) { app.engine.character().city.trim() }
    val year = remember { life.dateOf(app.clock.now()).year }
    val climates = remember(version) { life.records.climates() }
    val festivals = remember(version) { life.records.festivals(city, year).orEmpty() }
    var busy by remember { mutableStateOf<String?>(null) }
    var editClimate by remember { mutableStateOf<Climate?>(null) }
    var editFestival by remember { mutableStateOf<Int?>(null) }   // -1 adds
    fun runBusy(label: String, block: suspend () -> String) {
        busy = label
        app.scope.launch { busy = runCatching { block() }.getOrElse { "Failed: ${it.message}" } }
    }
    Column(Modifier.fillMaxSize()) {
        TopBar("Seasons and holidays", onBack = onBack) {
            if (city.isNotBlank()) {
                TextButton(enabled = busy == null, onClick = {
                    runBusy("Writing the climate for $city…") { if (life.writeClimate(city)) "Done." else "Couldn't write it this time." }
                }) { Text(if (life.records.climate(city) == null) "Write the climate" else "Rewrite") }
                TextButton(enabled = busy == null, onClick = {
                    runBusy("Listing festivals for $year…") { if (life.writeFestivals(year)) "Done." else "Couldn't list them this time." }
                }) { Text(if (festivals.isEmpty()) "List them" else "List again") }
            }
        }
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = 40.dp)) {
            busy?.let { Note(it) }
            Section("Weather")
            Note("Their weather is guessed day by day from a typical year for where they are. Correct any month that looks wrong.")
            if (city.isBlank()) Note("Add their city in Who they are, and their weather can be written.")
            if (climates.isEmpty() && city.isNotBlank()) Note("No climate yet. Write the climate for $city and their days get weather.")
            climates.forEach { c ->
                Card(Modifier.fillMaxWidth().padding(vertical = 3.dp).clickable { editClimate = c }) {
                    Row(Modifier.padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(c.place, style = MaterialTheme.typography.labelLarge)
                            c.months.forEachIndexed { i, m ->
                                Note("${java.time.Month.of(i + 1).getDisplayName(TextStyle.SHORT, Locale.getDefault())}: ${m.lowC.toInt()} to ${m.highC.toInt()}°C, " +
                                    "${m.rainDays.toInt()} rainy days, ${m.conditions.joinToString()}")
                            }
                            if (c.note.isNotBlank()) Note(c.note)
                        }
                        CardChevron()
                    }
                }
            }
            Section("Festivals and holidays, $year")
            Note("What they would mark or notice where they live. These come from the model's own knowledge, so check the dates.")
            OutlinedButton(onClick = { editFestival = -1 }) { Text("Add one") }
            if (festivals.isEmpty()) Note("No dates listed yet. Tap List them, or Add one.")
            festivals.forEachIndexed { i, f ->
                Card(Modifier.fillMaxWidth().padding(vertical = 3.dp).clickable { editFestival = i }) {
                    Row(Modifier.padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("${f.date}  ${f.name}")
                            if (f.note.isNotBlank()) Note(f.note)
                        }
                        CardChevron()
                    }
                }
            }
        }
    }
    editClimate?.let { c -> ClimateSheet(app, c, messages) { editClimate = null } }
    editFestival?.let { i -> FestivalSheet(app, city, year, festivals, i, messages) { editFestival = null } }
}

/** The month sheet for one climate: low, high, rainy days and conditions per month; months colds go round. */
@Composable
private fun ClimateSheet(app: CompanionApp, c: Climate, messages: BottomMessages, onDismiss: () -> Unit) {
    val life = app.engine.life
    val months12 = remember(c) {
        if (c.months.size == 12) c.months
        else List(12) { c.months.getOrElse(it) { MonthClimate(15.0, 28.0, 3.0, listOf("clear")) } }
    }
    fun lineOf(m: MonthClimate) = "${m.lowC.toInt()}, ${m.highC.toInt()}, ${m.rainDays.toInt()}, ${m.conditions.joinToString(" ")}"
    var lines by remember(c) { mutableStateOf(months12.map(::lineOf)) }
    var illness by remember(c) { mutableStateOf(c.illnessMonths.joinToString(", ")) }
    var error by remember(c) { mutableStateOf<String?>(null) }
    val dirty = lines != months12.map(::lineOf) || illness != c.illnessMonths.joinToString(", ")
    EditSheet(
        title = c.place, onDismiss = onDismiss, dirty = dirty,
        onSave = {
            val parsed = lines.map { line ->
                val p = line.split(',').map { it.trim() }
                val lo = p.getOrNull(0)?.toDoubleOrNull()
                val hi = p.getOrNull(1)?.toDoubleOrNull()
                if (lo == null || hi == null) null
                else MonthClimate(minOf(lo, hi), maxOf(lo, hi), p.getOrNull(2)?.toDoubleOrNull()?.coerceIn(0.0, 30.0) ?: 3.0,
                    p.getOrNull(3)?.split(' ')?.filter { it.isNotBlank() }?.ifEmpty { null } ?: listOf("clear"))
            }
            if (parsed.any { it == null }) {
                error = "Each month needs at least a low and a high, like 14, 30, 1, clear hazy."
            } else {
                life.records.saveClimate(c.copy(months = parsed.filterNotNull(),
                    illnessMonths = illness.split(',', ' ').mapNotNull { it.trim().toIntOrNull() }.filter { it in 1..12 }))
                onDismiss()
            }
        },
    ) {
        Note("Each month: low, high, rainy days, conditions. Like 14, 30, 1, clear hazy.")
        months12.indices.forEach { i ->
            Field(java.time.Month.of(i + 1).getDisplayName(TextStyle.FULL, Locale.getDefault()), lines.getOrElse(i) { "" },
                { v -> lines = lines.toMutableList().also { it[i] = v } }, hint = "low, high, rainy days, conditions")
        }
        Field("Months when colds go round (1 to 12, comma separated)", illness, { illness = it })
        error?.let { Note(it) }
    }
}

/** One festival or holiday: Date, Name, Note, with Delete in the overflow (with Undo). */
@Composable
private fun FestivalSheet(app: CompanionApp, city: String, year: Int, festivals: List<Festival>, index: Int,
                          messages: BottomMessages, onDismiss: () -> Unit) {
    val life = app.engine.life
    val f = if (index >= 0) festivals[index] else Festival("$year-", "")
    var date by remember(f) { mutableStateOf(f.date) }
    var name by remember(f) { mutableStateOf(f.name) }
    var note by remember(f) { mutableStateOf(f.note) }
    var error by remember(f) { mutableStateOf<String?>(null) }
    val dirty = listOf(date, name, note) != listOf(f.date, f.name, f.note)
    EditSheet(
        title = if (index >= 0) f.name.ifBlank { "Festival" } else "Add one",
        onDismiss = onDismiss, dirty = dirty, saveEnabled = true,
        onDelete = if (index >= 0) ({
            life.records.saveFestivals(city, year, festivals.filterIndexed { j, _ -> j != index })
            onDismiss()
            messages.show("Deleted", "Undo") { life.records.saveFestivals(city, year, festivals) }
        }) else null,
        onSave = {
            if (!okDate(date) || LocalDate.parse(date).year != year || name.isBlank()) {
                error = "Needs a date in $year, like $year-12-25, and a name."
            } else {
                val list = festivals.toMutableList()
                val nf = Festival(date.trim(), name.trim(), note.trim())
                if (index >= 0) list[index] = nf else list += nf
                life.records.saveFestivals(city, year, list)
                onDismiss()
            }
        },
    ) {
        Field("Date", date, { date = it }, hint = "$year-12-25")
        Field("Name", name, { name = it })
        Field("Note", note, { note = it })
        error?.let { Note(it) }
    }
}

