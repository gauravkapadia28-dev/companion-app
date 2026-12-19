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
import com.companionapp.core.CastMember
import com.companionapp.core.Climate
import com.companionapp.core.DiaryEntry
import com.companionapp.core.Festival
import com.companionapp.core.HoursResult
import com.companionapp.core.LifeEngine
import com.companionapp.core.LocationPeriod
import com.companionapp.core.MonthClimate
import com.companionapp.core.OpenLoop
import com.companionapp.core.Routine
import com.companionapp.core.RoutineBlock
import com.companionapp.core.RoutineCheck
import com.companionapp.core.ShapingEvent
import com.companionapp.core.SimpleSchedule
import com.companionapp.core.StoryStep
import com.companionapp.core.Storyline
import com.companionapp.core.TheirPage
import com.companionapp.core.UsualHours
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
 * Routine and hours (step 21, flow F12): the Usual hours card first, one card per usualHours() group
 * labelled by its days, edited through setUsualHours (a returned clash is shown on the field that caused
 * it; with no routine yet it edits the seed), then the weekly routine by day. No other screen edits hours.
 */
@Composable
fun RoutineHoursScreen(app: CompanionApp, onBack: () -> Unit) {
    val version by app.store.changes.collectAsState()
    val life = app.engine.life
    val messages = LocalBottomMessages.current
    val groups = remember(version) { life.usualHours() }
    val own = remember(version) { life.hasOwnRoutine() }
    val routine = remember(version) { life.routine() }
    val seed = remember(version) { app.engine.character().schedule }
    var drafting by remember { mutableStateOf(false) }
    var editGroup by remember { mutableStateOf<UsualHours?>(null) }
    var editing by remember { mutableStateOf<Int?>(null) }   // -1 adds a block
    fun draftNow() {
        if (drafting) return
        drafting = true
        app.scope.launch {
            runCatching { life.draftLife() }
            drafting = false
        }
    }
    Column(Modifier.fillMaxSize()) {
        TopBar("Routine and hours", onBack = onBack) {
            TextButton(enabled = !drafting, onClick = ::draftNow) { Text(if (drafting) "Drafting…" else "Draft routine") }
        }
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = 40.dp)) {
            Section("Usual hours")
            Note("These are the routine's own sleep and work blocks: editing them here changes the blocks, and editing the blocks changes them.")
            if (!own) {
                Note("Their routine is drafted from these hours tonight. Until then these are their hours.")
                TextButton(enabled = !drafting, onClick = ::draftNow) { Text("Draft it now") }
            }
            groups.forEach { g ->
                Card(Modifier.fillMaxWidth().padding(vertical = 3.dp).clickable { editGroup = g }) {
                    Row(Modifier.padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(daysWords(g.days), style = MaterialTheme.typography.labelLarge)
                            Text("Wakes at ${TheirPage.clockWord(g.wake.ifBlank { seed.wake })}, asleep by ${TheirPage.clockWord(g.sleep.ifBlank { seed.sleep })}")
                            if (g.workDays.isNotBlank()) {
                                Note("Works ${daysWords(g.workDays)}, ${g.workStart} to ${g.workEnd}; phone ${g.workPhone.ifBlank { "nearby" }}")
                            } else {
                                Note("No work hours on these days.")
                            }
                        }
                        CardChevron()
                    }
                }
            }
            Section("Weekly routine")
            Note(if (own) "Their own weekly routine. Each night their day is worked out from this, with small variations and whatever comes up."
                 else "For now their days come from the usual hours above. Draft a fuller routine, or add blocks yourself.")
            OutlinedButton(onClick = { editing = -1 }) { Text("Add a block") }
            DayOfWeek.values().forEach { dow ->
                val name = dow.getDisplayName(TextStyle.SHORT, Locale.ENGLISH)
                val blocks = routine.blocks.withIndex().filter { (_, b) -> b.days.split(',', ' ').any { it.trim().take(3).equals(name, true) } }
                    .sortedBy { normTime(it.value.start) }
                Text(dow.getDisplayName(TextStyle.FULL, Locale.getDefault()), style = MaterialTheme.typography.titleSmall,
                    modifier = Modifier.padding(top = 10.dp))
                if (blocks.isEmpty()) Note("Nothing set; they're free.")
                blocks.forEach { (i, b) ->
                    Card(Modifier.fillMaxWidth().padding(vertical = 3.dp).clickable { editing = i }) {
                        Row(Modifier.padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text("${b.start}–${b.end}  ${b.what}")
                                Note(listOfNotNull(
                                    b.where.ifBlank { null }, b.with.ifBlank { null }?.let { "with $it" }, "phone ${b.phone}",
                                    if (b.chance < 1.0) chanceWords(b.chance) else null,
                                ).joinToString(" · "))
                            }
                            CardChevron()
                        }
                    }
                }
            }
        }
    }
    editGroup?.let { g -> UsualHoursSheet(app, g, seed) { editGroup = null } }
    editing?.let { i -> BlockSheet(app, routine, i, messages) { editing = null } }
}

/** The Usual hours form sheet: edits one group through setUsualHours, showing a clash on the field that caused it. */
@Composable
private fun UsualHoursSheet(app: CompanionApp, g: UsualHours, seed: SimpleSchedule, onDismiss: () -> Unit) {
    val life = app.engine.life
    var wake by remember(g) { mutableStateOf(g.wake.ifBlank { seed.wake }) }
    var sleep by remember(g) { mutableStateOf(g.sleep.ifBlank { seed.sleep }) }
    var workDays by remember(g) { mutableStateOf(g.workDays) }
    var workStart by remember(g) { mutableStateOf(g.workStart.ifBlank { seed.workStart }) }
    var workEnd by remember(g) { mutableStateOf(g.workEnd.ifBlank { seed.workEnd }) }
    var phone by remember(g) { mutableStateOf(g.workPhone.ifBlank { "nearby" }) }
    var clash by remember(g) { mutableStateOf<String?>(null) }
    var clashField by remember(g) { mutableStateOf<String?>(null) }
    val initial = remember(g) { listOf(wake, sleep, workDays, workStart, workEnd, phone) }
    val dirty = listOf(wake, sleep, workDays, workStart, workEnd, phone) != initial
    EditSheet(
        title = "Usual hours (${daysWords(g.days)})", onDismiss = onDismiss, dirty = dirty,
        saveEnabled = okTime(wake) && okTime(sleep) && (workDays.isBlank() || (okTime(workStart) && okTime(workEnd))),
        onSave = {
            val result = life.setUsualHours(g.copy(
                wake = normTime(wake), sleep = normTime(sleep), workDays = workDays.trim(),
                workStart = if (workDays.isBlank()) g.workStart else normTime(workStart),
                workEnd = if (workDays.isBlank()) g.workEnd else normTime(workEnd),
                workPhone = phone,
            ))
            when (result) {
                is HoursResult.Ok -> onDismiss()
                is HoursResult.Clash -> {
                    clashField = when {
                        wake != initial[0] -> "wake"
                        sleep != initial[1] -> "sleep"
                        workStart != initial[3] || workEnd != initial[4] -> "work"
                        workDays != initial[2] -> "workDays"
                        else -> "phone"
                    }
                    clash = "These hours clash with \"${result.what}\". Nothing was changed."
                }
                is HoursResult.Invalid -> {
                    clashField = when {
                        wake != initial[0] -> "wake"
                        sleep != initial[1] -> "sleep"
                        else -> "work"
                    }
                    clash = result.reason + " Nothing was changed."
                }
            }
        },
    ) {
        Note("Times look like 07:30. Work days look like Mon,Tue,Wed and can be left blank.")
        Field("Wakes at", wake, { wake = it; clash = null })
        if (clashField == "wake") clash?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        Field("Sleeps at", sleep, { sleep = it; clash = null })
        if (clashField == "sleep") clash?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        Field("Work days", workDays, { workDays = it; clash = null }, hint = "Mon,Tue,Wed,Thu,Fri")
        if (clashField == "workDays") clash?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        Field("Work starts", workStart, { workStart = it; clash = null })
        if (clashField == "work") clash?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        Field("Work ends", workEnd, { workEnd = it; clash = null })
        Text("Phone at work", style = MaterialTheme.typography.labelLarge)
        ChipGroup {
            listOf("nearby" to "Phone nearby at work", "away" to "Phone away at work").forEach { (p, label) ->
                FilterChip(selected = phone == p, onClick = { phone = p; clash = null }, label = { Text(label) })
            }
        }
        if (clashField == "phone") clash?.let { Text(it, color = MaterialTheme.colorScheme.error) }
    }
}

/** The block edit sheet: Days, Starts, Ends, What, Where, With, Phone, Kind, How often, with Delete in the overflow. */
@Composable
private fun BlockSheet(app: CompanionApp, routine: Routine, index: Int, messages: BottomMessages, onDismiss: () -> Unit) {
    val life = app.engine.life
    val b = if (index >= 0) routine.blocks[index]
        else RoutineBlock(days = "Mon,Tue,Wed,Thu,Fri", start = "18:00", end = "19:00", what = "")
    var days by remember(index) { mutableStateOf(b.days) }
    var start by remember(index) { mutableStateOf(b.start) }
    var end by remember(index) { mutableStateOf(b.end) }
    var what by remember(index) { mutableStateOf(b.what) }
    var where by remember(index) { mutableStateOf(b.where) }
    var with by remember(index) { mutableStateOf(b.with) }
    var phone by remember(index) { mutableStateOf(b.phone) }
    var kind by remember(index) { mutableStateOf(b.kind) }
    var chance by remember(index) { mutableFloatStateOf(if (index >= 0) b.chance.toFloat() else 1f) }
    var error by remember(index) { mutableStateOf<String?>(null) }
    val initial = remember(index) { listOf(b.days, b.start, b.end, b.what, b.where, b.with, b.phone, b.kind, if (index >= 0) b.chance.toFloat() else 1f) }
    val dirty = listOf(days, start, end, what, where, with, phone, kind, chance) != initial
    EditSheet(
        title = if (index >= 0) "Edit block" else "New block",
        onDismiss = onDismiss, dirty = dirty,
        onDelete = if (index >= 0) ({
            val before = routine
            life.records.saveRoutine(Routine(routine.blocks.filterIndexed { j, _ -> j != index }))
            life.replanFrom(life.dateOf(app.clock.now()))
            onDismiss()
            messages.show("Deleted", "Undo") {
                life.records.saveRoutine(before)
                life.replanFrom(life.dateOf(app.clock.now()))
            }
        }) else null,
        onSave = {
            when {
                !okTime(start) || !okTime(end) -> error = "Times need to look like 07:30."
                what.isBlank() -> error = "Say what they're doing."
                else -> {
                    // Round 4, A5b: one shared check rejects equal endpoints, unreadable times and overlaps
                    // (including overnight blocks) with a named clash instead of silently painting over them.
                    val nextId = if (index >= 0 && b.id.isNotBlank()) b.id else
                        "blk_" + ((routine.blocks.mapNotNull { it.id.removePrefix("blk_").toIntOrNull() }.maxOrNull() ?: 0) + 1)
                    val nb = RoutineBlock(days = days.ifBlank { b.days }, start = normTime(start), end = normTime(end), what = what.trim(),
                        where = where, with = with, phone = phone.lowercase().takeIf { it in LifeEngine.PHONES } ?: "nearby",
                        kind = kind.trim().lowercase(), feel = b.feel, chance = chance.toDouble().coerceIn(0.05, 1.0),
                        jitterMinutes = b.jitterMinutes, id = nextId)
                    val problem = RoutineCheck.timeProblem(nb.start, nb.end)
                        ?: RoutineCheck.clash(routine.blocks, nb, index).let { c ->
                            if (c == null) null else "These times clash with \"$c\". Nothing was changed."
                        }
                    if (problem != null) error = problem
                    else {
                        val list = routine.blocks.toMutableList()
                        if (index >= 0) list[index] = nb else list += nb
                        life.records.saveRoutine(Routine(list))
                        life.replanFrom(life.dateOf(app.clock.now()))
                        onDismiss()
                    }
                }
            }
        },
    ) {
        Field("Days", days, { days = it }, hint = "Mon,Tue,Wed")
        Field("Starts", start, { start = it }, hint = "07:30")
        Field("Ends", end, { end = it })
        Field("What", what, { what = it })
        Field("Where", where, { where = it })
        Field("With", with, { with = it })
        Field("Phone", phone, { phone = it }, hint = LifeEngine.PHONES.joinToString(", "))
        Field("Kind", kind, { kind = it }, hint = "sleep, work, commute, meal, exercise, social, errand, home, evening")
        Text("How often: " + chanceWords(chance.toDouble()), style = MaterialTheme.typography.labelLarge)
        Slider(value = chance, onValueChange = { chance = it }, valueRange = 0.05f..1f)
        error?.let { Note(it) }
    }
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
                Note("Anyone Family and Friends mention who isn't on the list yet. Keep one to add them, or Skip it.")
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
    var seedDrafts by remember { mutableStateOf<List<ShapingEvent>>(emptyList()) }

    fun readStory() {
        if (seedBusy) return
        seedBusy = true
        seedEmpty = false
        seedDrafts = emptyList()
        app.scope.launch {
            try {
                seedDrafts = app.engine.shapingAssist.seedFromBiography()
                seedEmpty = seedDrafts.isEmpty()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                seedDrafts = emptyList()
                seedEmpty = true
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
                        } catch (_: Exception) {
                            null
                        }
                        draftBusy = false
                        if (d != null) {
                            drafting = false
                            editing = d
                        } else draftError = "Couldn't draft that one."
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

