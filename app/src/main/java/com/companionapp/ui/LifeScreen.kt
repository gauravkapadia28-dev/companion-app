package com.companionapp.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.companionapp.CompanionApp
import com.companionapp.core.CastMember
import com.companionapp.core.Climate
import com.companionapp.core.DiaryEntry
import com.companionapp.core.Festival
import com.companionapp.core.LifeEngine
import com.companionapp.core.LocationPeriod
import com.companionapp.core.MonthClimate
import com.companionapp.core.OpenLoop
import com.companionapp.core.Routine
import com.companionapp.core.RoutineBlock
import com.companionapp.core.ShapingEvent
import com.companionapp.core.Storyline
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

/** One field of an edit dialog: its label, its current text, and how many lines it gets. */
private data class F(val label: String, val value: String, val lines: Int = 1, val hint: String? = null)

/** A small form in a dialog: Save gets the edited values in order. */
@Composable
private fun FormDialog(title: String, fields: List<F>, onDismiss: () -> Unit, onDelete: (() -> Unit)? = null,
                       error: String? = null, onSave: (List<String>) -> Unit) {
    // Kept for as long as the dialog is open, so a parent redraw (an error showing) doesn't wipe what's typed.
    val values = remember { fields.map { mutableStateOf(it.value) } }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                fields.forEachIndexed { i, f -> Field(f.label, values[i].value, { values[i].value = it }, minLines = f.lines, hint = f.hint) }
                error?.let { Note(it) }
            }
        },
        confirmButton = { TextButton(onClick = { onSave(values.map { it.value.trim() }) }) { Text("Save") } },
        dismissButton = {
            Row {
                if (onDelete != null) TextButton(onClick = onDelete) { Text("Delete") }
                TextButton(onClick = onDismiss) { Text("Cancel") }
            }
        },
    )
}

private val timeRe = Regex("""^\d{1,2}:\d{2}$""")
private fun okTime(t: String) = timeRe.matches(t) && runCatching { LocalTime.parse(t.padStart(5, '0')) }.isSuccess
private fun okDate(t: String) = runCatching { LocalDate.parse(t) }.isSuccess
private fun normTime(t: String) = t.padStart(5, '0')

/** Its life as the app keeps it: today, its weekly routine, its people, what's going on, where it is, its diary, its calendar. */
@Composable
fun LifeScreen(app: CompanionApp, onBack: () -> Unit, initialTab: Int = 0) {
    val version by app.store.changes.collectAsState()
    val life = app.engine.life
    var tab by remember { mutableStateOf(initialTab) }
    var busy by remember { mutableStateOf<String?>(null) }
    fun runBusy(label: String, block: suspend () -> String) {
        busy = label
        app.scope.launch { busy = runCatching { block() }.getOrElse { "Failed: ${it.message}" } }
    }

    Column(Modifier.fillMaxSize()) {
        TopBar("Life", onBack = onBack)
        Row(Modifier.padding(horizontal = 12.dp).horizontalScroll(rememberScrollState())) {
            listOf("Today", "Routine", "People", "Shaped them", "Going on", "Loops", "Places", "Diary", "Calendar").forEachIndexed { i, label ->
                FilterChip(selected = tab == i, onClick = { tab = i; busy = null }, label = { Text(label) },
                    modifier = Modifier.padding(end = 8.dp))
            }
        }
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = 40.dp)) {
            busy?.let { Note(it) }
            when (tab) {
                0 -> TodayTab(app, version)
                1 -> RoutineTab(app, version) { runBusy("Drafting from the card…") { if (life.draftLife()) "Drafted. Check it over and fix anything that's off." else "Couldn't draft a routine this time." } }
                2 -> PeopleTab(app, version)
                3 -> ShapedTab(app, version)
                4 -> StoriesTab(app, version)
                5 -> LoopsTab(app, version)
                6 -> PlacesTab(app, version)
                7 -> DiaryTab(app, version)
                else -> CalendarTab(app, version) { l, b -> runBusy(l, b) }
            }
        }
    }
}

@Composable
private fun TodayTab(app: CompanionApp, version: Long) {
    val life = app.engine.life
    val now = app.clock.now()
    val d = life.dateOf(now)
    var day by remember { mutableStateOf(d) }
    val plan = remember(version, day) { life.ensureDay(day) }
    val events = remember(version, day) { life.records.events(day.toString()).orEmpty() }
    var editing by remember { mutableStateOf<Int?>(null) }

    Row(Modifier.horizontalScroll(rememberScrollState())) {
        listOf(-1L to "Yesterday", 0L to "Today", 1L to "Tomorrow").forEach { (off, label) ->
            FilterChip(selected = day == d.plusDays(off), onClick = { day = d.plusDays(off) }, label = { Text(label) },
                modifier = Modifier.padding(end = 8.dp))
        }
    }
    if (day == d) {
        Section("Right now")
        Text(remember(version, now / 60_000) { life.statusLine(now) })
        Note(remember(version, now / 60_000) { life.moodLine(now, false).ifBlank { "Feeling ordinary." } })
        life.frictionNow(now)?.let { fr ->
            Note("Still on its mind: ${fr.cause}.")
            TextButton(onClick = { life.records.saveFriction(null) }) { Text("Clear it") }
        }
    }
    Section(day.format(java.time.format.DateTimeFormatter.ofPattern("EEEE d MMMM", Locale.getDefault())))
    val w = remember(version, day) { life.weather(day) }
    Note(listOfNotNull(
        plan.place.ifBlank { null }?.let { "In $it" },
        w?.let { "${it.conditions}, ${it.lowC.toInt()} to ${it.highC.toInt()}°C" + if (it.rain) ", rain" else "" },
        life.illnessOn(day)?.let { "under the weather: ${it.what}" },
        life.festivalsNear(day).filter { it.second == 0L }.joinToString { it.first.name }.ifBlank { null },
    ).joinToString(" · ").ifBlank { "No weather yet; it's guessed once the climate for its city is written." })
    Note(when (plan.source) { "nightly" -> "Planned by its nightly pass."; "you" -> "Edited by you."; else -> "Worked out from its routine." })
    plan.blocks.forEachIndexed { i, b ->
        Card(Modifier.fillMaxWidth().padding(vertical = 3.dp).clickable { editing = i }) {
            Column(Modifier.padding(10.dp)) {
                Text("${life.hm(b.start)}–${life.hm(b.end)}  ${b.what}")
                Note(listOfNotNull(b.where.ifBlank { null }, b.with.ifBlank { null }?.let { "with $it" }, "phone ${b.phone}",
                    b.note.ifBlank { null }).joinToString(" · "))
            }
        }
    }
    if (events.isNotEmpty()) {
        Section("What happened")
        events.forEach { Note("${life.hm(it.at)}  ${it.text}") }
    }
    editing?.let { i ->
        val b = plan.blocks[i]
        FormDialog("Edit this part of the day", listOf(
            F("What", b.what), F("Where", b.where), F("With", b.with),
            F("Phone", b.phone, hint = LifeEngine.PHONES.joinToString(", ")), F("Note", b.note, 2),
        ), onDismiss = { editing = null }) { v ->
            val nb = b.copy(what = v[0].ifBlank { b.what }, where = v[1], with = v[2],
                phone = v[3].lowercase().takeIf { it in LifeEngine.PHONES } ?: b.phone, note = v[4])
            life.records.savePlan(plan.copy(blocks = plan.blocks.toMutableList().also { it[i] = nb }, source = "you"))
            editing = null
        }
    }
}

@Composable
private fun RoutineTab(app: CompanionApp, version: Long, onDraft: () -> Unit) {
    val life = app.engine.life
    val own = remember(version) { life.hasOwnRoutine() }
    val routine = remember(version) { life.routine() }
    var editing by remember { mutableStateOf<Int?>(null) }   // -1 adds a block
    var error by remember { mutableStateOf<String?>(null) }

    Note(if (own) "Its own weekly routine. Each night its day is worked out from this, with small variations and whatever comes up."
         else "For now its days come from the usual hours in the studio. Draft a fuller routine from its card, or add blocks yourself.")
    Row {
        OutlinedButton(onClick = onDraft, modifier = Modifier.padding(end = 8.dp)) { Text("Draft from the card") }
        OutlinedButton(onClick = { error = null; editing = -1 }) { Text("Add a block") }
    }
    DayOfWeek.values().forEach { dow ->
        val name = dow.getDisplayName(TextStyle.SHORT, Locale.ENGLISH)
        val blocks = routine.blocks.withIndex().filter { (_, b) -> b.days.split(',', ' ').any { it.trim().take(3).equals(name, true) } }
            .sortedBy { normTime(it.value.start) }
        Section(dow.getDisplayName(TextStyle.FULL, Locale.getDefault()))
        if (blocks.isEmpty()) Note("Nothing set; it's free.")
        blocks.forEach { (i, b) ->
            Text("${b.start}–${b.end}  ${b.what}" + (if (b.chance < 1.0) "  (some weeks, ${(b.chance * 100).toInt()}%)" else "") +
                "  · phone ${b.phone}",
                modifier = Modifier.fillMaxWidth().clickable { error = null; editing = i }.padding(vertical = 4.dp))
        }
    }
    editing?.let { i ->
        val b = if (i >= 0) routine.blocks[i] else RoutineBlock(days = "Mon,Tue,Wed,Thu,Fri", start = "18:00", end = "19:00", what = "")
        FormDialog(if (i >= 0) "Edit block" else "New block", listOf(
            F("Days", b.days, hint = "Mon,Tue,Wed"), F("Starts", b.start, hint = "07:30"), F("Ends", b.end),
            F("What", b.what), F("Where", b.where), F("With", b.with),
            F("Phone", b.phone, hint = LifeEngine.PHONES.joinToString(", ")),
            F("Kind", b.kind, hint = "sleep, work, commute, meal, exercise, social, errand, home"),
            F("How often it happens on those days, 0 to 1", b.chance.toString()),
        ), error = error, onDismiss = { editing = null },
            onDelete = if (i >= 0) ({
                life.records.saveRoutine(Routine(routine.blocks.filterIndexed { j, _ -> j != i }))
                life.replanFrom(life.dateOf(app.clock.now()))
                editing = null
            }) else null,
        ) { v ->
            when {
                !okTime(v[1]) || !okTime(v[2]) -> error = "Times need to look like 07:30."
                v[3].isBlank() -> error = "Say what it's doing."
                else -> {
                    val nb = RoutineBlock(days = v[0].ifBlank { b.days }, start = normTime(v[1]), end = normTime(v[2]), what = v[3],
                        where = v[4], with = v[5], phone = v[6].lowercase().takeIf { it in LifeEngine.PHONES } ?: "nearby",
                        kind = v[7].lowercase(), feel = b.feel, chance = v[8].toDoubleOrNull()?.coerceIn(0.05, 1.0) ?: 1.0,
                        jitterMinutes = b.jitterMinutes)
                    // Editing the studio's stand-in routine makes it its own from here on.
                    val list = routine.blocks.toMutableList()
                    if (i >= 0) list[i] = nb else list += nb
                    life.records.saveRoutine(Routine(list))
                    life.replanFrom(life.dateOf(app.clock.now()))
                    editing = null
                }
            }
        }
    }
}

@Composable
private fun PeopleTab(app: CompanionApp, version: Long) {
    val life = app.engine.life
    val cast = remember(version) { life.records.cast().sortedBy { it.name } }
    var editing by remember { mutableStateOf<CastMember?>(null) }
    Note("The people in its life. It talks about them as it would anyone it knows; new ones appear now and then.")
    OutlinedButton(onClick = { editing = CastMember("", "") }) { Text("Add someone") }
    cast.forEach { c ->
        Card(Modifier.fillMaxWidth().padding(vertical = 3.dp).clickable { editing = c }) {
            Column(Modifier.padding(10.dp)) {
                Text(c.name + if (c.relation.isNotBlank()) ", ${c.relation}" else "")
                if (c.traits.isNotBlank()) Note(c.traits)
                if (c.notes.isNotBlank()) Note(c.notes)
            }
        }
    }
    editing?.let { c ->
        FormDialog(if (c.id.isBlank()) "New person" else c.name, listOf(
            F("Name", c.name), F("Who they are to it", c.relation), F("What they're like", c.traits, 2), F("Notes", c.notes, 2),
        ), onDismiss = { editing = null }, onDelete = if (c.id.isNotBlank()) ({ life.records.deleteCast(c.id); editing = null }) else null) { v ->
            if (v[0].isNotBlank()) {
                life.records.saveCast(c.copy(id = c.id.ifBlank { life.records.newId("c") }, name = v[0], relation = v[1], traits = v[2], notes = v[3]))
                editing = null
            }
        }
    }
}

private fun splitList(s: String): List<String> = s.split(',').map { it.trim() }.filter { it.isNotBlank() }

@Composable
private fun ShapedTab(app: CompanionApp, version: Long) {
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

    fun removeSeedDraft(draft: ShapingEvent) {
        seedDrafts = seedDrafts.filterNot { it === draft }
    }

    if (app.engine.character().biography.isNotBlank()) {
        when {
            seedBusy -> Note("Reading their story…")
            !app.engine.shapingAssist.seeded() && events.isEmpty() -> {
                Note("Their story may already hold the events that shaped them.")
                Button(onClick = ::readStory) { Text("Find events in their story") }
            }
            else -> TextButton(onClick = ::readStory) { Text("Look again in their story") }
        }
        if (seedEmpty) Note("Nothing found this time.")
    }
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
    Row {
        OutlinedButton(onClick = { editing = ShapingEvent(id = "") }, modifier = Modifier.padding(end = 8.dp)) { Text("Add one") }
        OutlinedButton(onClick = { sentence = ""; draftError = null; drafting = true }) { Text("Draft from a sentence") }
    }
    events.forEach { e ->
        Card(Modifier.fillMaxWidth().padding(vertical = 3.dp).clickable { editing = e }) {
            Column(Modifier.padding(10.dp)) {
                Text(e.title.ifBlank { e.whatHappened.take(60) }, style = MaterialTheme.typography.bodyLarge)
                Note(listOf(e.whenText, e.processed, "shows up ${e.showsUp}").filter { it.isNotBlank() }.joinToString(" · ") +
                    if (e.sharedWithUser) " · they've told you" else "")
                if (e.effectNow.isNotBlank()) Note(e.effectNow)
            }
        }
    }
    Note("Every save can be undone from Growing → Changes.")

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
                        } catch (e: kotlinx.coroutines.CancellationException) {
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

        AlertDialog(
            onDismissRequest = { editing = null },
            title = { Text("What shaped them") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    SuggestField("Title", title, { title = it }, scope = app.scope,
                        suggest = { app.engine.shapingAssist.suggest(currentDraft(), "title") })
                    SuggestField("When", whenText, { whenText = it }, hint = "when she was 14, or a year", scope = app.scope,
                        suggest = { app.engine.shapingAssist.suggest(currentDraft(), "whenText") })
                    SuggestField("What happened", whatHappened, { whatHappened = it }, minLines = 3, scope = app.scope,
                        suggest = { app.engine.shapingAssist.suggest(currentDraft(), "whatHappened") })
                    SuggestField("People", people, { people = it }, hint = "names, comma separated", scope = app.scope,
                        suggest = { app.engine.shapingAssist.suggest(currentDraft(), "people") })
                    SuggestField("How far they've come with it", processed, { processed = it },
                        hint = "raw, working through it, mostly at peace, resolved", scope = app.scope,
                        suggest = { app.engine.shapingAssist.suggest(currentDraft(), "processed") })
                    Field("Notes on that", processedNotes, { processedNotes = it })
                    SuggestField("How it shows now", effectNow, { effectNow = it }, minLines = 2,
                        hint = "a behaviour today, e.g. goes quiet when plans change last minute", scope = app.scope,
                        suggest = { app.engine.shapingAssist.suggest(currentDraft(), "effectNow") })
                    SuggestField("What brings it up", triggers, { triggers = it }, hint = "topics or situations, comma separated",
                        scope = app.scope, suggest = { app.engine.shapingAssist.suggest(currentDraft(), "triggers") })
                    Field("How often it surfaces", showsUp, { showsUp = it }, hint = "rarely, sometimes, often")
                    error?.let { Note(it) }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    if (title.isBlank() && whatHappened.isBlank()) {
                        error = "Give it a title or say what happened."
                    } else {
                        val p = processed.trim().lowercase().takeIf { it in setOf("raw", "working through it", "mostly at peace", "resolved") }
                            ?: "working through it"
                        val s = showsUp.trim().lowercase().takeIf { it in setOf("rarely", "sometimes", "often") } ?: "sometimes"
                        app.engine.evolution.saveShapingEvent(ev.copy(
                            title = title.trim(), whenText = whenText.trim(), whatHappened = whatHappened.trim(),
                            people = splitList(people), processed = p, processedNotes = processedNotes.trim(),
                            effectNow = effectNow.trim(), triggers = splitList(triggers), showsUp = s,
                        ))
                        removeSeedDraft(ev)
                        editing = null
                    }
                }) { Text("Save") }
            },
            dismissButton = {
                Row {
                    if (ev.id.isNotBlank()) TextButton(onClick = {
                        app.engine.evolution.deleteShapingEvent(ev.id)
                        editing = null
                    }) { Text("Delete") }
                    TextButton(onClick = { editing = null }) { Text("Cancel") }
                }
            },
        )
    }
}

@Composable
private fun StoriesTab(app: CompanionApp, version: Long) {
    val life = app.engine.life
    val stories = remember(version) { life.records.storylines().sortedWith(compareByDescending<Storyline> { it.active }.thenBy { it.nextStepOn }) }
    var editing by remember { mutableStateOf<Storyline?>(null) }
    Note("Threads running through its life, a few at a time. The nightly pass moves one or two on, a step at a time. Big changes to its own life wait for your yes in a later build.")
    OutlinedButton(onClick = { editing = Storyline("", "", nextStepOn = life.dateOf(app.clock.now()).plusDays(3).toString()) }) { Text("Start one") }
    stories.forEach { s ->
        Card(Modifier.fillMaxWidth().padding(vertical = 3.dp).clickable { editing = s }) {
            Column(Modifier.padding(10.dp)) {
                Text(s.title + if (!s.active) " (over)" else "")
                Note("${if (s.who == "self") "its own" else s.who} · ${s.kind} · ${Storyline.STAGES.getOrElse(s.stage) { "" }}" +
                    if (s.active) " · next step around ${s.nextStepOn}" else "")
                s.steps.forEach { Note("${it.date}: ${it.text}") }
                if (s.active) TextButton(onClick = { life.records.saveStory(s.copy(active = false, stage = 4)) }) { Text("End it") }
            }
        }
    }
    editing?.let { s ->
        val today = life.dateOf(app.clock.now()).toString()
        FormDialog(if (s.id.isBlank()) "New storyline" else "Edit storyline", listOf(
            F("Title", s.title), F("Whose (a person's name, or self)", s.who), F("Kind", s.kind, hint = "work, friend, family, hobby, home, health"),
            F(if (s.id.isBlank()) "How it starts" else "Add what happened next (optional)", "", 2),
        ), onDismiss = { editing = null },
            onDelete = if (s.id.isNotBlank()) ({ life.records.deleteStory(s.id); editing = null }) else null,
        ) { v ->
            if (v[0].isNotBlank()) {
                val steps = if (v[3].isNotBlank()) s.steps + com.companionapp.core.StoryStep(today, s.stage, v[3]) else s.steps
                life.records.saveStory(s.copy(id = s.id.ifBlank { life.records.newId("s") }, title = v[0], who = v[1].ifBlank { "self" },
                    kind = v[2].ifBlank { "other" }, steps = steps))
                editing = null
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

@Composable
private fun LoopsTab(app: CompanionApp, version: Long) {
    val loops = app.engine.loops
    val all = remember(version) { loops.all() }
    var editing by remember { mutableStateOf<OpenLoop?>(null) }
    var adding by remember { mutableStateOf(false) }
    var showClosedYours by remember { mutableStateOf(false) }
    var showClosedTheirs by remember { mutableStateOf(false) }

    Note("Unfinished things in your life and in theirs. It checks in when one falls due, once or twice, and lets go if nothing comes of it. Muted ones are never asked about.")
    OutlinedButton(onClick = { adding = true }) { Text("Add one") }

    @Composable
    fun section(title: String, owner: String, expanded: Boolean, onToggle: () -> Unit) {
        val mine = all.filter { it.owner == owner }
        val active = mine.filter { it.state == "open" || it.state == "muted" }
            .sortedWith(compareBy<OpenLoop> { it.dueAt == null }.thenBy { it.dueAt ?: Long.MAX_VALUE })
        val closed = mine.filter { it.state == "done" || it.state == "cancelled" || it.state == "lapsed" }
            .sortedByDescending { it.closedAt ?: it.updatedAt }
        Text(title, style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(top = 8.dp))
        if (active.isEmpty()) Note("Nothing open.")
        active.forEach { l ->
            Card(Modifier.fillMaxWidth().padding(vertical = 3.dp).clickable { editing = l }) {
                Column(Modifier.padding(10.dp)) {
                    Text(l.what)
                    StoryLoopNote(l)
                    Note(listOfNotNull(
                        l.dueText.ifBlank { "no date" },
                        l.kind,
                        if (l.state == "muted") "(muted)" else null,
                    ).joinToString(" · "))
                    l.followUps.firstOrNull { !it.done }?.let { Note("Next check-in ${fmtLoopTime(it.at)}") }
                    Row {
                        TextButton(onClick = { loops.update(l.id, "done", null, null, app.clock.now()) }) { Text("Done") }
                        TextButton(onClick = { loops.update(l.id, "cancelled", null, null, app.clock.now()) }) { Text("Called off") }
                        TextButton(onClick = { loops.update(l.id, if (l.state == "muted") "open" else "muted", null, null, app.clock.now()) }) {
                            Text(if (l.state == "muted") "Unmute" else "Mute")
                        }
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
                        TextButton(onClick = { loops.delete(l.id) }) { Text("Delete") }
                    }
                }
            }
        }
    }

    section("Yours", "user", showClosedYours) { showClosedYours = !showClosedYours }
    section("Theirs", "companion", showClosedTheirs) { showClosedTheirs = !showClosedTheirs }

    if (adding) {
        FormDialog("New loop", listOf(
            F("What", ""), F("When (as you'd say it)", ""), F("Whose (you or them)", "you"),
            F("Kind", "event", hint = loopKinds.joinToString(", ")), F("Importance 1-5", "3"),
        ), onDismiss = { adding = false }) { v ->
            if (v[0].isNotBlank()) {
                val owner = if (v[2].trim().lowercase().startsWith("t")) "companion" else "user"
                val kind = v[3].trim().lowercase().takeIf { it in loopKinds } ?: "event"
                val importance = v[4].trim().toIntOrNull()?.coerceIn(1, 5) ?: 3
                loops.add(owner, v[0], kind, v[1], importance, emptyList(), app.clock.now())
                adding = false
            }
        }
    }

    editing?.let { l ->
        FormDialog("Edit loop", listOf(
            F("What", l.what), F("When", l.dueText), F("Outcome", l.outcome, 2),
        ), onDismiss = { editing = null }, onDelete = { loops.delete(l.id); editing = null }) { v ->
            val now = app.clock.now()
            if (v[0].isNotBlank()) {
                // Each step re-reads the record, so a moved date isn't overwritten by the older copy.
                if (v[1].trim() != l.dueText.trim()) loops.update(l.id, "moved", v[1], null, now)
                if (v[0].trim() != l.what) loops.get(l.id)?.let { loops.save(it.copy(what = v[0].trim(), updatedAt = now)) }
                if (v[2].trim() != l.outcome) loops.update(l.id, null, null, v[2].trim(), now)
                editing = null
            }
        }
    }
}

@Composable
private fun PlacesTab(app: CompanionApp, version: Long) {
    val life = app.engine.life
    val places = remember(version) { life.records.places().sortedByDescending { it.start } }
    var editing by remember { mutableStateOf<LocationPeriod?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    val today = life.dateOf(app.clock.now())
    Note("Home is ${app.engine.character().city.ifBlank { "the city in the studio" }}. Add a stretch somewhere else, like a work trip or a month at its parents'. Its routine pauses while it's away.")
    OutlinedButton(onClick = { error = null; editing = LocationPeriod("", "", today.plusDays(7).toString(), today.plusDays(10).toString()) }) { Text("Add a trip or stay") }
    places.forEach { p ->
        Card(Modifier.fillMaxWidth().padding(vertical = 3.dp).clickable { error = null; editing = p }) {
            Column(Modifier.padding(10.dp)) {
                Text("${p.place}, ${p.start} to ${p.end}")
                if (p.reason.isNotBlank()) Note(p.reason)
            }
        }
    }
    editing?.let { p ->
        FormDialog(if (p.id.isBlank()) "New stay" else "Edit stay", listOf(
            F("Place", p.place), F("From", p.start, hint = "2026-12-20"), F("Until (inclusive)", p.end), F("Why", p.reason),
        ), error = error, onDismiss = { editing = null },
            onDelete = if (p.id.isNotBlank()) ({ life.records.deletePlace(p.id); life.replanFrom(today); editing = null }) else null,
        ) { v ->
            when {
                v[0].isBlank() -> error = "Where is it going?"
                !okDate(v[1]) || !okDate(v[2]) -> error = "Dates need to look like 2026-12-20."
                LocalDate.parse(v[2]).isBefore(LocalDate.parse(v[1])) -> error = "It ends before it starts."
                else -> {
                    life.records.savePlace(p.copy(id = p.id.ifBlank { life.records.newId("p") }, place = v[0], start = v[1], end = v[2], reason = v[3]))
                    life.replanFrom(today)
                    editing = null
                }
            }
        }
    }
}

@Composable
private fun DiaryTab(app: CompanionApp, version: Long) {
    val life = app.engine.life
    val entries = remember(version) { life.records.diaryAll().sortedByDescending { it.date } }
    var editing by remember { mutableStateOf<DiaryEntry?>(null) }
    Note("Its own notes on each day, written overnight. It draws on the last couple when you ask how things have been. Tap one to correct it.")
    if (entries.isEmpty()) Note("Nothing yet; the first entry is written the night after its first full day.")
    entries.forEach { e ->
        Card(Modifier.fillMaxWidth().padding(vertical = 3.dp).clickable { editing = e }) {
            Column(Modifier.padding(10.dp)) {
                Text(e.date, style = MaterialTheme.typography.labelMedium)
                Text(e.text)
            }
        }
    }
    editing?.let { e ->
        FormDialog(e.date, listOf(F("Entry", e.text, 6)), onDismiss = { editing = null }) { v ->
            if (v[0].isNotBlank()) life.records.saveDiary(e.copy(text = v[0]))
            editing = null
        }
    }
}

@Composable
private fun CalendarTab(app: CompanionApp, version: Long, runBusy: (String, suspend () -> String) -> Unit) {
    val life = app.engine.life
    val city = app.engine.character().city.trim()
    val year = life.dateOf(app.clock.now()).year
    val climates = remember(version) { life.records.climates() }
    val festivals = remember(version) { life.records.festivals(city, year).orEmpty() }
    var editClimate by remember { mutableStateOf<Climate?>(null) }
    var editFestival by remember { mutableStateOf<Int?>(null) }  // -1 adds
    var error by remember { mutableStateOf<String?>(null) }

    Section("Weather")
    Note("Its weather is guessed day by day from a typical year for where it is. Correct any month that looks wrong.")
    if (city.isNotBlank()) OutlinedButton(onClick = {
        runBusy("Writing the climate for $city…") { if (life.writeClimate(city)) "Done." else "Couldn't write it this time." }
    }) { Text(if (life.records.climate(city) == null) "Write the climate for $city" else "Rewrite the climate for $city") }
    climates.forEach { c ->
        Card(Modifier.fillMaxWidth().padding(vertical = 3.dp).clickable { error = null; editClimate = c }) {
            Column(Modifier.padding(10.dp)) {
                Text(c.place)
                c.months.forEachIndexed { i, m ->
                    Note("${java.time.Month.of(i + 1).getDisplayName(TextStyle.SHORT, Locale.getDefault())}: ${m.lowC.toInt()} to ${m.highC.toInt()}°C, " +
                        "${m.rainDays.toInt()} rainy days, ${m.conditions.joinToString()}")
                }
                if (c.note.isNotBlank()) Note(c.note)
            }
        }
    }
    editClimate?.let { c ->
        FormDialog(c.place, c.months.mapIndexed { i, m ->
            F(java.time.Month.of(i + 1).getDisplayName(TextStyle.FULL, Locale.getDefault()),
                "${m.lowC.toInt()}, ${m.highC.toInt()}, ${m.rainDays.toInt()}, ${m.conditions.joinToString(" ")}",
                hint = "low, high, rainy days, conditions")
        } + F("Months when colds go round", c.illnessMonths.joinToString(", ")), error = error, onDismiss = { editClimate = null }) { v ->
            val months = v.take(12).map { line ->
                val p = line.split(',').map { it.trim() }
                val lo = p.getOrNull(0)?.toDoubleOrNull(); val hi = p.getOrNull(1)?.toDoubleOrNull()
                if (lo == null || hi == null) null
                else MonthClimate(minOf(lo, hi), maxOf(lo, hi), p.getOrNull(2)?.toDoubleOrNull()?.coerceIn(0.0, 30.0) ?: 3.0,
                    p.getOrNull(3)?.split(' ')?.filter { it.isNotBlank() }?.ifEmpty { null } ?: listOf("clear"))
            }
            if (months.any { it == null }) error = "Each month needs at least a low and a high, like 14, 30, 1, clear hazy."
            else {
                life.records.saveClimate(c.copy(months = months.filterNotNull(),
                    illnessMonths = v[12].split(',', ' ').mapNotNull { it.trim().toIntOrNull() }.filter { it in 1..12 }))
                editClimate = null
            }
        }
    }

    Section("Festivals and holidays, $year")
    Note("What it would mark or notice where it lives. These come from the model's own knowledge, so check the dates.")
    Row {
        if (city.isNotBlank()) OutlinedButton(onClick = {
            runBusy("Listing festivals for $year…") { if (life.writeFestivals(year)) "Done." else "Couldn't list them this time." }
        }, modifier = Modifier.padding(end = 8.dp)) { Text(if (festivals.isEmpty()) "List them" else "List again") }
        OutlinedButton(onClick = { error = null; editFestival = -1 }) { Text("Add one") }
    }
    festivals.forEachIndexed { i, f ->
        Text("${f.date}  ${f.name}" + if (f.note.isNotBlank()) " · ${f.note}" else "",
            modifier = Modifier.fillMaxWidth().clickable { error = null; editFestival = i }.padding(vertical = 4.dp))
    }
    editFestival?.let { i ->
        val f = if (i >= 0) festivals[i] else Festival("$year-", "")
        FormDialog(if (i >= 0) f.name else "New date", listOf(F("Date", f.date, hint = "$year-12-25"), F("Name", f.name), F("Note", f.note)),
            error = error, onDismiss = { editFestival = null },
            onDelete = if (i >= 0) ({ life.records.saveFestivals(city, year, festivals.filterIndexed { j, _ -> j != i }); editFestival = null }) else null,
        ) { v ->
            if (!okDate(v[0]) || LocalDate.parse(v[0]).year != year || v[1].isBlank()) error = "Needs a date in $year, like $year-12-25, and a name."
            else {
                val list = festivals.toMutableList()
                val nf = Festival(v[0], v[1], v[2])
                if (i >= 0) list[i] = nf else list += nf
                life.records.saveFestivals(city, year, list)
                editFestival = null
            }
        }
    }
}
