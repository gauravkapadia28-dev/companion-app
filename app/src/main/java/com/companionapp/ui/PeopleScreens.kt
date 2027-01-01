package com.companionapp.ui

import androidx.compose.foundation.layout.Column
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
import com.companionapp.CompanionApp
import com.companionapp.core.CastMember
import com.companionapp.core.Evolution
import com.companionapp.core.HistoryText
import com.companionapp.core.JoinResult
import com.companionapp.core.People
import com.companionapp.core.PeopleBook
import com.companionapp.core.PersonForm
import com.companionapp.core.PersonRole
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer

private fun called(m: CastMember) = m.name + if (m.relation.isBlank()) "" else ", ${m.relation}"

@Composable
private fun MissingPersonDialog(onClose: () -> Unit) {
    AlertDialog(
        onDismissRequest = onClose,
        text = { Text("This person was removed or separated.") },
        confirmButton = { TextButton(onClick = onClose) { Text("Close") } },
    )
}

/** Saves one change to people and offers Undo. False when nothing could be saved. */
internal fun savePeopleChange(
    app: CompanionApp, messages: BottomMessages, title: String, done: String, change: (PeopleBook) -> PeopleBook,
): Boolean = when (val result = app.engine.evolution.editPeople(title, change)) {
    is Evolution.PeopleSave.Saved -> {
        messages.show(done, "Undo") { undoPeople(app, messages, result.changeId) }
        true
    }
    Evolution.PeopleSave.Unchanged -> true
    Evolution.PeopleSave.Stale -> {
        messages.show("Something changed while you were editing. Please try again.")
        false
    }
}

private fun undoPeople(app: CompanionApp, messages: BottomMessages, changeId: String) {
    // Undoing a join needs the same questions as separating; History asks them.
    if (app.engine.evolution.separationForUndo(changeId) != null) {
        messages.show("To undo a join, use Separate again or History.")
        return
    }
    val result = app.engine.evolution.undoWithResult(changeId)
    val note = HistoryText.skippedNote(result.skippedFields)
    messages.show(if (!result.undone) "Couldn't undo that one." else if (note != null) "Undone. $note" else "Undone")
}

/** People who share a name and haven't been joined or kept separate. */
@Composable
internal fun SameNameCards(app: CompanionApp, onCompare: (String, String) -> Unit) {
    val version by app.store.changes.collectAsState()
    val pairs = remember(version) { People.sameNamePairs(app.engine.evolution.peopleBook()) }
    pairs.forEach { (a, b) ->
        Boxed {
            Text("Two people go by ${a.name}: ${called(a)} and ${called(b)}.")
            NamedButton("Same person?", "Compare the two people called ${a.name}") { onCompare(a.id, b.id) }
        }
    }
}

/** One person: what is typed waits for Save; roles, joining and removing take effect when tapped and can be undone. */
@Composable
internal fun PersonScreen(
    app: CompanionApp, personId: String, messages: BottomMessages,
    onOpen: (String) -> Unit, onCompare: (String, String) -> Unit, onDismiss: () -> Unit,
) {
    val version by app.store.changes.collectAsState()
    val ev = app.engine.evolution
    val book = remember(version) { ev.peopleBook() }
    val person = People.find(People.everyone(book), personId)
    val isNew = personId.isBlank()
    if (!isNew && person == null) {
        MissingPersonDialog(onDismiss)
        return
    }
    val id = person?.id.orEmpty()
    val joined = !isNew && PersonForm.join(book, id) != null
    // As it was when opened, so Save can leave alone what changed elsewhere since.
    val start = rememberSaveable(personId, saver = jsonSaver(PersonForm.serializer())) {
        if (isNew) PersonForm() else PersonForm.of(book, id)
    }
    var name by rememberSaveable(personId) { mutableStateOf(start.name) }
    var typo by rememberSaveable(personId) { mutableStateOf(false) }
    var relation by rememberSaveable(personId) { mutableStateOf("") }
    var traits by rememberSaveable(personId) { mutableStateOf(start.traits) }
    var notes by rememberSaveable(personId) { mutableStateOf(start.notes) }
    var nickname by rememberSaveable(personId) { mutableStateOf(start.nickname) }
    var forThem by rememberSaveable(personId) { mutableStateOf(start.nicknameForThem) }
    var from by rememberSaveable(personId) { mutableStateOf("") }
    var until by rememberSaveable(personId) { mutableStateOf("") }
    var editRole by rememberSaveable(personId) { mutableStateOf("") }
    var roleWords by rememberSaveable(personId) { mutableStateOf("") }
    var roleFrom by rememberSaveable(personId) { mutableStateOf("") }
    var roleUntil by rememberSaveable(personId) { mutableStateOf("") }
    var removing by rememberSaveable(personId) { mutableStateOf(false) }
    var separating by rememberSaveable(personId) { mutableStateOf(false) }
    var comparing by rememberSaveable(personId) { mutableStateOf(false) }
    val form = PersonForm(name, typo, traits, notes, nickname, forThem)
    val dirty = form.copy(typo = false) != start || relation.isNotBlank()

    // A new role still in its boxes is saved with the rest, so Save never drops it.
    fun withTypedRoles(book: PeopleBook): PeopleBook {
        var out = book
        if (relation.isNotBlank()) out = People.addRole(out, PersonForm.target(out, id),
            PersonRole(app.engine.life.records.newId("r"), relation.trim(), from = from.trim(), until = until.trim()))
        return out
    }

    EditSheet(
        title = if (isNew) "Add someone" else person!!.name,
        onDismiss = onDismiss, dirty = dirty, saveEnabled = name.isNotBlank(),
        onSave = {
            val saved = if (isNew) {
                val newId = app.engine.life.records.newId("c")
                savePeopleChange(app, messages, "People", "Added") {
                    People.add(it, CastMember(newId, name.trim(), relation.trim(), traits.trim(), notes.trim(),
                        nickname = nickname.trim(), nicknameForThem = forThem.trim()))
                }
            } else savePeopleChange(app, messages, "People", "Saved") { withTypedRoles(form.apply(it, id, start)) }
            if (saved) onDismiss()
        },
    ) {
        Field("Name", name, { name = it })
        if (isNew) {
            val matches = People.matching(People.everyone(book), name)
            if (matches.isNotEmpty()) {
                Note("Is this the same person? Open them, or keep writing to add someone else.")
                matches.take(4).forEach { m -> OutlinedButton(onClick = { onOpen(m.id) }) { Text(called(m)) } }
            }
            Field("Who they are to them", relation, { relation = it }, hint = "sister, oldest friend, flatmate")
        } else if (name.trim() != start.name) {
            TickRow("The old name was a typo", typo) { typo = it }
        }
        Field(if (joined) "Anything else they're like" else "What they're like", traits, { traits = it }, minLines = 2)
        Field(if (joined) "Other notes" else "Notes", notes, { notes = it }, minLines = 2)
        Field("What they call this person", nickname, { nickname = it })
        Field("What this person calls them", forThem, { forThem = it })
        if (isNew) return@EditSheet

        Section("Everything known")
        People.facts(book, id).forEach { Note(it.text) }
        if (person!!.formerNames.isNotEmpty()) Note("Used to go by ${person.formerNames.joinToString(", ")}.")

        Section("Roles")
        val roles = PersonForm.roles(book, id)
        if (roles.isEmpty()) Note("No role said yet.")
        roles.forEach { (source, role) ->
            val key = "$source ${role.id}"
            val words = role.label + (if (role.ended) " (in the past)" else "")
            Boxed {
                Text(words)
                listOfNotNull(role.from.takeIf { it.isNotBlank() }?.let { "from $it" },
                    role.until.takeIf { it.isNotBlank() }?.let { "until $it" }).takeIf { it.isNotEmpty() }?.let { Note(it.joinToString(" ")) }
                ChipGroup {
                    NamedButton("Change", "Change the role ${role.label}") {
                        editRole = key; roleWords = role.label; roleFrom = role.from; roleUntil = role.until
                    }
                    if (!role.ended) NamedButton("It ended", "The role ${role.label} ended") {
                        savePeopleChange(app, messages, "People", "Role ended") { People.changeRole(it, source, role.id) { r -> r.copy(ended = true) } }
                    }
                    NamedButton("Entered by mistake", "Remove the role ${role.label}, it was a mistake") {
                        savePeopleChange(app, messages, "People", "Role removed") { People.changeRole(it, source, role.id) { null } }
                    }
                }
            }
        }
        Field("Another role", relation, { relation = it }, hint = "cousin, colleague, flatmate")
        if (relation.isNotBlank()) {
            Field("Since (roughly, optional)", from, { from = it })
            Field("Until (optional)", until, { until = it })
        }
        NamedButton("Add this role", enabled = relation.isNotBlank()) {
            val roleId = app.engine.life.records.newId("r")
            if (savePeopleChange(app, messages, "People", "Role added") {
                    People.addRole(it, PersonForm.target(it, id),
                        PersonRole(roleId, relation.trim(), from = from.trim(), until = until.trim()))
                }) { relation = ""; from = ""; until = "" }
        }

        Section("Same person twice?")
        if (joined) OutlinedButton(onClick = { separating = true }) { Text("Separate again") }
        OutlinedButton(onClick = { comparing = !comparing }) { Text("Compare with someone") }
        if (comparing) {
            val others = People.everyone(book).filter { it.id != id }
            if (others.isEmpty()) Note("There's nobody else to compare with.")
            others.forEach { other -> OutlinedButton(onClick = { comparing = false; onCompare(id, other.id) }) { Text(called(other)) } }
        }

        Section("Remove")
        OutlinedButton(onClick = { removing = true }) { Text("Remove ${person.name}") }
    }

    val roleBeingEdited = if (isNew) null else PersonForm.roles(book, id).firstOrNull { "${it.first} ${it.second.id}" == editRole }
    if (roleBeingEdited != null) {
        val (source, role) = roleBeingEdited
        AlertDialog(
            onDismissRequest = { editRole = "" },
            title = { Text("Change the role ${role.label}") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    Field("Role", roleWords, { roleWords = it })
                    Field("From (roughly)", roleFrom, { roleFrom = it })
                    Field("Until (roughly)", roleUntil, { roleUntil = it })
                }
            },
            confirmButton = {
                NamedButton("Save role", "Save the role", roleWords.isNotBlank()) {
                    if (savePeopleChange(app, messages, "People", "Role saved") {
                            People.changeRole(it, source, role.id) { r ->
                                r.copy(label = roleWords.trim(), from = roleFrom.trim(), until = roleUntil.trim())
                            }
                        }) editRole = ""
                }
            },
            dismissButton = { TextButton(onClick = { editRole = "" }) { Text("Cancel") } },
        )
    }

    if (removing) {
        AlertDialog(
            onDismissRequest = { removing = false },
            title = { Text("Remove ${person?.name}?") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    Note("Stories, plans and details stay in their own words but are no longer linked to this person. To end just one role, go back and tap It ended.")
                    People.facts(book, id).forEach { Note(it.text) }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    removing = false
                    if (savePeopleChange(app, messages, "Removed someone", "Removed") { People.remove(it, id) }) onDismiss()
                }) { Text("Remove") }
            },
            dismissButton = { TextButton(onClick = { removing = false }) { Text("Keep them") } },
        )
    }
    if (separating && joined) {
        SeparateDialog(app, id, "Separate again", onDismiss = { separating = false }) { assign ->
            separating = false
            val ids = ev.peopleIds()
            if (savePeopleChange(app, messages, "Separated", "Separated") { People.separate(it, id, ids, assign) }) onDismiss()
        }
    }
}

/** Two people side by side: join them, keep them separate, or leave it undecided. */
@Composable
internal fun CompareScreen(app: CompanionApp, x: String, y: String, messages: BottomMessages, onDismiss: () -> Unit) {
    val version by app.store.changes.collectAsState()
    val ev = app.engine.evolution
    val book = remember(version) { ev.peopleBook() }
    val people = People.everyone(book)
    val a = People.find(people, x)
    val b = People.find(people, y)
    if (a == null || b == null || a.id == b.id) {
        MissingPersonDialog(onDismiss)
        return
    }
    var name by rememberSaveable(x, y) { mutableStateOf(a.name) }
    var keptApart by rememberSaveable(x, y) { mutableStateOf(false) }

    fun join(evenIfKeptApart: Boolean) {
        val ids = ev.peopleIds()
        val before = ev.peopleBook()
        when (val result = People.join(before, a.id, b.id, name, ids, evenIfKeptApart)) {
            is JoinResult.KeptApart -> keptApart = true
            is JoinResult.Joined -> when (ev.savePeople(before, result.book, "Joined two people")) {
                is Evolution.PeopleSave.Stale -> messages.show("Something changed while you were looking. Please try again.")
                else -> { messages.show("Joined. Separate again is on their page."); onDismiss() }
            }
        }
    }

    EditSheet(title = "Same person?", onDismiss = onDismiss) {
        listOf(a, b).forEach { p ->
            Section(called(p))
            val facts = People.facts(book, p.id)
            if (facts.isEmpty()) Note("Nothing else known.")
            facts.forEach { Note(it.text) }
        }
        if (a.name != b.name) {
            Note("Which name should show?")
            Choices(listOf(a.name to a.name, b.name to b.name), name) { name = it }
        }
        OutlinedButton(onClick = { join(false) }) { Text("Join into one person") }
        OutlinedButton(onClick = {
            if (savePeopleChange(app, messages, "People kept separate", "Kept separate") { People.keepSeparate(it, a.id, b.id) }) onDismiss()
        }) { Text("Keep separate") }
        OutlinedButton(onClick = onDismiss) { Text("Decide later") }
    }
    if (keptApart) {
        AlertDialog(
            onDismissRequest = { keptApart = false },
            title = { Text("Join them after all?") },
            text = { Text("You chose Keep separate for these two before.") },
            confirmButton = { TextButton(onClick = { keptApart = false; join(true) }) { Text("Join") } },
            dismissButton = { TextButton(onClick = { keptApart = false }) { Text("Keep separate") } },
        )
    }
}

/**
 * What Separate again will do, with a question for anything that fits neither. Also shown before History
 * undoes a join. [onConfirm] gets who each answered fact belongs to; the rest is left open.
 */
@Composable
internal fun SeparateDialog(
    app: CompanionApp, personId: String, title: String, onDismiss: () -> Unit, onConfirm: (Map<String, String>) -> Unit,
) {
    val book = app.engine.evolution.peopleBook()
    if (PersonForm.join(book, personId) == null) return
    val plan = People.separation(book, personId)
    var assign by rememberSaveable(personId, stateSaver = jsonSaver(MapSerializer(String.serializer(), String.serializer()))) {
        mutableStateOf(emptyMap<String, String>())
    }
    val labels = numbered(plan.parts.map { part ->
        part.first() to book.cast.filter { it.id in part }.joinToString(" and ") { called(it) }
    }).values.toList()
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                plan.parts.indices.forEach { i ->
                    Section(labels[i])
                    plan.kept[i].forEach { Note(it.text) }
                }
                if (plan.loose.isNotEmpty()) {
                    Section("Which one?")
                    Note("Anything you leave open is kept once and not said about either of them.")
                    plan.loose.forEach { fact ->
                        Text(fact.text)
                        Choices(plan.parts.indices.map { plan.parts[it].first() to labels[it] } + ("" to "Leave open"),
                            assign[fact.key].orEmpty()) { who -> assign = if (who.isEmpty()) assign - fact.key else assign + (fact.key to who) }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = { onConfirm(assign) }) { Text("Separate") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}
