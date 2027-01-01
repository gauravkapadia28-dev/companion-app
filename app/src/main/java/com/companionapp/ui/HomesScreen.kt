package com.companionapp.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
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
import com.companionapp.core.Home
import com.companionapp.core.HomeDetail
import com.companionapp.core.HomePerson
import com.companionapp.core.Homes
import com.companionapp.core.HomesResult
import com.companionapp.core.LocationPeriod
import com.companionapp.core.StayPlan
import com.companionapp.core.WeekRoutine
import java.time.LocalDate

private const val NEW = "new"

/** Places and trips: the homes, what came along after a move, and temporary stays. */
@Composable
fun PlacesScreen(app: CompanionApp, onBack: () -> Unit, onWho: () -> Unit) {
    val version by app.store.changes.collectAsState()
    val life = app.engine.life
    val card = remember(version) { app.engine.character() }
    val places = remember(version) { life.records.places().sortedByDescending { it.start } }
    val today = life.dateOf(app.clock.now())
    val homes = Homes.of(card)
    val messages = LocalBottomMessages.current
    var home by rememberSaveable { mutableStateOf("") }
    var moving by rememberSaveable { mutableStateOf("") }
    var stay by rememberSaveable { mutableStateOf("") }
    fun save(result: HomesResult) {
        if (result.ok) app.engine.evolution.saveHomes(app.engine.character(), result)
    }
    Column(Modifier.fillMaxSize()) {
        TopBar("Places and trips", onBack = onBack)
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = 40.dp)) {
            Homes.linesOn(card, life.awayOn(today), today).forEach { Text(it) }
            Section("Homes")
            if (homes.isEmpty()) Note("No home yet.")
            val people = remember(version) { life.records.people() }
            homes.forEach { h ->
                Boxed {
                    val former = h.former || h.end.isNotBlank() && (StayPlan.day(h.end)?.let { it < today } ?: false)
                    Text(h.name + if (former) " (former home)" else "")
                    val whoNames = h.people.filterNot { it.left }.joinToString(", ") { p ->
                        people.firstOrNull { p.personId.isNotBlank() && p.personId in it.allIds }?.name ?: p.name
                    }
                    Note(listOf(h.city.takeIf { it != h.name }.orEmpty(), h.whenText,
                        whoNames.let { if (it.isBlank()) "" else "with $it" },
                        h.details.filter { it.movedTo.isBlank() && !it.unsure }.joinToString("; ") { it.text })
                        .filter { it.isNotBlank() }.joinToString(" · "))
                    ChipGroup {
                        NamedButton("Change", "Change ${h.name}") { home = h.id }
                        if (!former) NamedButton("They moved", "They moved from ${h.name}") { moving = h.id }
                    }
                    h.details.filter { it.unsure }.forEach { d ->
                        Text("Did this come along: ${d.text}?")
                        ChipGroup {
                            homes.filter { it.id != h.id && !it.former && it.end.isBlank() }.forEach { to ->
                                NamedButton("Came to ${to.name}", "${d.text} came to ${to.name}") { save(Homes.settle(app.engine.character(), h.id, d.id, to.id)) }
                            }
                            NamedButton("Stayed behind", "${d.text} stayed behind") { save(Homes.settle(app.engine.character(), h.id, d.id, null)) }
                        }
                    }
                }
            }
            OutlinedButton(onClick = { home = NEW }) { Text("Add another home") }
            NamedButton("Edit the city in Homes & city", onClick = onWho)

            Section("Trips and stays")
            Note("A stretch somewhere else, like a work trip or a month at their parents'. Their routine pauses while they're away.")
            OutlinedButton(onClick = { stay = NEW }) { Text("Add a temporary stay") }
            if (places.isEmpty()) Note("No trips planned. Add one and their days follow it.")
            places.forEach { p ->
                Boxed {
                    Text("${p.place}, ${p.start} to ${p.end}")
                    if (p.reason.isNotBlank()) Note(p.reason)
                    NamedButton("Change", "Change the stay in ${p.place}") { stay = p.id }
                }
            }
        }
    }
    if (home.isNotEmpty()) HomeSheet(app, homes.firstOrNull { it.id == home }, today, messages) { home = "" }
    homes.firstOrNull { it.id == moving }?.let { MoveSheet(app, it, today, messages) { moving = "" } }
    if (stay.isNotEmpty()) {
        val existing = places.firstOrNull { it.id == stay }
        StaySheet(app, existing ?: LocationPeriod("", "", today.plusDays(7).toString(), today.plusDays(10).toString()), today, messages) { stay = "" }
    }
}

/** A new home, or a correction of one: nobody moved. */
@Composable
private fun HomeSheet(app: CompanionApp, existing: Home?, today: LocalDate, messages: BottomMessages, onDismiss: () -> Unit) {
    val ev = app.engine.evolution
    val start = existing ?: Home("")
    var home by rememberSaveable(start.id, stateSaver = jsonSaver(Home.serializer())) { mutableStateOf(start) }
    var personName by rememberSaveable(start.id) { mutableStateOf("") }
    var detail by rememberSaveable(start.id) { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    val cast = app.engine.life.records.people()
    EditSheet(
        title = if (existing == null) "Add another home" else "Change ${existing.name}",
        onDismiss = onDismiss, dirty = home != start || personName.isNotBlank() || detail.isNotBlank(),
        onSave = {
            val before = app.engine.character()
            // Anything still in a box is meant.
            val typed = home.copy(
                people = home.people + listOfNotNull(personName.trim().takeIf { it.isNotEmpty() }?.let { HomePerson(name = it) }),
                details = home.details + listOfNotNull(detail.trim().takeIf { it.isNotEmpty() }?.let { HomeDetail("", it) }))
            val result = if (existing == null) Homes.add(app.store, before, typed, today)
                else Homes.correct(before, existing.id, today) { typed }
            when {
                !result.ok -> error = result.problem
                ev.saveHomes(before, result) == null && result.after != before -> error = "Couldn't save that. Please try again."
                else -> { messages.show("Saved. Undo is in History."); onDismiss() }
            }
        },
    ) {
        if (existing != null) Note("This corrects the home. If they moved, use They moved instead.")
        Field("Your description", home.label, { home = home.copy(label = it) }, hint = "the flat above the market")
        Field("City", home.city, { home = home.copy(city = it) })
        Field("When they're there (optional)", home.whenText, { home = home.copy(whenText = it) }, hint = "in the holidays")
        DateField("First day (optional)", home.start, onChange = { home = home.copy(start = it); error = null })
        DateField("Last day (optional)", home.end, onChange = { home = home.copy(end = it); error = null })
        TickRow("They no longer live here", home.former) { home = home.copy(former = it) }
        error?.let { Note(it) }

        Section("Who shares it")
        home.people.forEachIndexed { i, p ->
            fun change(next: HomePerson) { home = home.copy(people = home.people.toMutableList().also { it[i] = next }) }
            val name = cast.firstOrNull { p.personId.isNotBlank() && p.personId in it.allIds }?.name ?: p.name
            Boxed {
                Text(name.ifBlank { "Someone" })
                TickRow("$name moved out", p.left) { change(p.copy(left = it)) }
                if (p.left) DateField("Their last day (optional)", p.until, onChange = { change(p.copy(until = it)) })
                if (cast.isNotEmpty()) {
                    Note("A different person?")
                    val selectedPersonId = cast.firstOrNull { p.personId.isNotBlank() && p.personId in it.allIds }?.id.orEmpty()
                    Choices(cast.map { it.id to it.name }, selectedPersonId) { id ->
                        cast.firstOrNull { it.id == id }?.let { picked -> change(p.copy(personId = id, name = picked.name)) }
                    }
                }
                NamedButton("Never lived here", "$name never lived here") { home = home.copy(people = home.people.filterIndexed { j, _ -> j != i }) }
            }
        }
        if (cast.isNotEmpty()) ChipGroup {
            cast.filter { m -> home.people.none { it.personId in m.allIds } }.forEach { m ->
                NamedButton("Add ${m.name}") { home = home.copy(people = home.people + HomePerson(m.id, m.name)) }
            }
        }
        Field("Someone else (name or description)", personName, { personName = it })

        Section("What's there")
        home.details.filter { it.movedTo.isBlank() }.forEach { d ->
            Boxed {
                Field("Detail", d.text, { text -> home = home.copy(details = home.details.map { if (it.id == d.id) it.copy(text = text) else it }) })
                NamedButton("Remove", "Remove ${d.text}") { home = home.copy(details = home.details.filterNot { it.id == d.id }) }
            }
        }
        Field("Add a detail", detail, { detail = it }, hint = "a balcony, a pot of basil")
    }
}

@Composable
private fun MoveSheet(app: CompanionApp, from: Home, today: LocalDate, messages: BottomMessages, onDismiss: () -> Unit) {
    var date by rememberSaveable(from.id) { mutableStateOf(today.toString()) }
    var label by rememberSaveable(from.id) { mutableStateOf("") }
    var city by rememberSaveable(from.id) { mutableStateOf("") }
    var came by rememberSaveable(from.id) { mutableStateOf(listOf<String>()) }
    var stayed by rememberSaveable(from.id) { mutableStateOf(listOf<String>()) }
    var error by remember { mutableStateOf<String?>(null) }
    val cameSet = came.toSet()
    val stayedSet = stayed.toSet()
    val day = StayPlan.day(date)
    val result = remember(date, label, city, cameSet, stayedSet, from.id) {
        day?.let { Homes.move(app.store, app.engine.character(), from.id, it, Home("", label.trim(), city.trim()), today, cameSet, stayedSet) }
    }
    EditSheet(
        title = "Moved from ${from.name}", onDismiss = onDismiss,
        dirty = label.isNotBlank() || city.isNotBlank() || cameSet.isNotEmpty() || stayedSet.isNotEmpty() || date != today.toString(),
        onSave = {
            val before = app.engine.character()
            when {
                day == null -> error = Homes.BAD_DATE
                label.isBlank() && city.isBlank() -> error = "Say where they moved to."
                result?.ok != true -> error = result?.problem
                app.engine.evolution.saveHomes(before, result) == null -> error = "Couldn't save that. Please try again."
                else -> { messages.show("Saved. Undo is in History."); onDismiss() }
            }
        },
    ) {
        DateField("First day in the new home", date, onChange = { date = it; error = null })
        Field("Your description of the new home", label, { label = it })
        Field("City", city, { city = it; error = null })
        val open = from.details.filter { it.movedTo.isBlank() }
        if (open.isNotEmpty()) Note("What came with them? Leave it if you don't know.")
        open.forEach { d ->
            Text(d.text)
            Choices(listOf("came" to "Came along", "stayed" to "Stayed behind", "open" to "Not sure"),
                when (d.id) { in cameSet -> "came"; in stayedSet -> "stayed"; else -> "open" }) { pick ->
                came = if (pick == "came") (came + d.id).distinct() else came - d.id
                stayed = if (pick == "stayed") (stayed + d.id).distinct() else stayed - d.id
            }
        }
        Section("What changes")
        if (label.isNotBlank() || city.isNotBlank()) result?.lines?.forEach { Note(it) }
        (error ?: result?.problem)?.let { Note(it) }
    }
}

@Composable
private fun StaySheet(app: CompanionApp, p: LocationPeriod, today: LocalDate, messages: BottomMessages, onDismiss: () -> Unit) {
    val life = app.engine.life
    var place by rememberSaveable(p.id) { mutableStateOf(p.place) }
    var from by rememberSaveable(p.id) { mutableStateOf(p.start) }
    var until by rememberSaveable(p.id) { mutableStateOf(p.end) }
    var reason by rememberSaveable(p.id) { mutableStateOf(p.reason) }
    val typed = p.copy(place = place.trim(), start = from.trim(), end = until.trim(), reason = reason.trim())
    val problem = Homes.stayProblem(typed)
    val table = life.timetable()
    val visits = if (problem == null) StayPlan.visits(typed, table) else emptyList()
    val kept = visits.filter { it.keep }.map { it.visit.key }.toSet()
    // Only the choices made here; the rest stay as they were saved.
    var flipped by rememberSaveable(p.id) { mutableStateOf(listOf<String>()) }
    val flips = flipped.toSet()
    var error by remember { mutableStateOf<String?>(null) }
    EditSheet(
        title = if (p.id.isBlank()) "Add a temporary stay" else "Stay in ${p.place}",
        onDismiss = onDismiss, dirty = typed != p || flips.isNotEmpty(),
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
            if (problem != null) error = problem else {
                val before = life.timetable()
                val after = StayPlan.apply(typed, before, (kept - flips) + (flips - kept))
                if (app.engine.evolution.saveStay(typed, before, after) == null && (typed != p || before != after)) {
                    error = "Couldn't save that. Please try again."
                } else onDismiss()
            }
        },
    ) {
        Field("Place", place, { place = it; error = null })
        DateField("From", from, onChange = { from = it; error = null })
        DateField("Until (that day too)", until, onChange = { until = it; error = null })
        Field("Why", reason, { reason = it })
        (error ?: problem.takeIf { place.isNotBlank() })?.let { Note(it) }
        if (visits.isNotEmpty()) {
            Section("What they'd miss")
            Note("Tick what they still do from there.")
            visits.forEach { v ->
                val key = v.visit.key
                TickRow("${v.visit.date}: ${WeekRoutine.label(v.visit.block)}", v.keep != (key in flips)) {
                    flipped = if (key in flips) flipped - key else (flipped + key).distinct()
                }
            }
        }
    }
}
