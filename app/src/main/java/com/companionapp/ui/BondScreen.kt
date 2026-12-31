package com.companionapp.ui

import androidx.compose.foundation.layout.Column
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
import com.companionapp.core.BondHistory

/** What the two of them have been to each other, and the nicknames that go with it. Closeness never moves here. */
@Composable
fun BondScreen(app: CompanionApp, onBack: () -> Unit) {
    val version by app.store.changes.collectAsState()
    val card = remember(version) { app.engine.character() }
    val choices = rememberChoices(app)
    var words by rememberSaveable { mutableStateOf("") }
    var since by rememberSaveable { mutableStateOf("") }
    var alongside by rememberSaveable { mutableStateOf(false) }
    var editing by rememberSaveable { mutableStateOf("") }
    var fixWords by rememberSaveable { mutableStateOf("") }
    var fixFrom by rememberSaveable { mutableStateOf("") }
    var fixUntil by rememberSaveable { mutableStateOf("") }
    var removing by rememberSaveable { mutableStateOf("") }
    var nick by rememberSaveable { mutableStateOf("") }
    var nickWhen by rememberSaveable { mutableStateOf("") }
    var nickPeriod by rememberSaveable { mutableStateOf("") }
    var nickEditing by rememberSaveable { mutableStateOf("") }
    fun newId() = BondHistory.nextId(app.store, app.engine.character())

    val typing = listOf(words, since, nick, nickWhen, editing, nickEditing).any { it.isNotBlank() }
    FormScreen("You two over time", onBack = onBack, dirty = typing, onSave = null) {
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = 40.dp)) {
            Text(card.relationship.ifBlank { "Nothing said about what you are to each other now." })

            Section("It changed")
            Field("What are you now?", words, { words = it }, hint = "dating, flatmates, old friends")
            Field("Since (roughly, optional)", since, { since = it }, hint = "June")
            TickRow("As well as what you were, not instead", alongside) { alongside = it }
            OutlinedButton(enabled = words.isNotBlank(), onClick = {
                if (choices.keepTyped { BondHistory.changed(it, words, ::newId, since, alongside) }) {
                    words = ""; since = ""; alongside = false
                }
            }) { Text("Save the change") }

            if (card.bondPeriods.isNotEmpty()) Section("History")
            card.bondPeriods.asReversed().forEach { p ->
                Boxed {
                    Text(p.words + if (p.current) " (now)" else " (earlier)")
                    listOfNotNull(p.from.takeIf { it.isNotBlank() }?.let { "from $it" }, p.until.takeIf { it.isNotBlank() }?.let { "until $it" })
                        .takeIf { it.isNotEmpty() }?.let { Note(it.joinToString(" ")) }
                    ChipGroup {
                        NamedButton("It was wrong", "${p.words} was wrong, correct it") {
                            editing = p.id; fixWords = p.words; fixFrom = p.from; fixUntil = p.until
                        }
                        if (p.current) NamedButton("It ended", "${p.words} ended") { choices.saveCard { BondHistory.end(it, p.id) } }
                        NamedButton("It never happened", "${p.words} never happened") { removing = p.id }
                    }
                    if (editing == p.id) {
                        Field("In your words", fixWords, { fixWords = it })
                        Field("From", fixFrom, { fixFrom = it })
                        Field("Until", fixUntil, { fixUntil = it })
                        ChipGroup {
                            NamedButton("Save correction", enabled = fixWords.isNotBlank()) {
                                if (choices.keepTyped { BondHistory.correct(it, p.id, fixWords, fixFrom, fixUntil) }) editing = ""
                            }
                            NamedButton("Cancel", "Cancel the correction") { editing = "" }
                        }
                    }
                }
            }

            Section("What they call you")
            card.userNicknames.forEach { n ->
                Boxed {
                    val period = card.bondPeriods.firstOrNull { it.id == n.periodId }
                    Text(n.name)
                    listOfNotNull(n.whenText.takeIf { it.isNotBlank() }, period?.let { "only while ${it.words}" })
                        .takeIf { it.isNotEmpty() }?.let { Note(it.joinToString(" · ")) }
                    ChipGroup {
                        NamedButton("Change", "Change the nickname ${n.name}") {
                            nickEditing = n.id; nick = n.name; nickWhen = n.whenText; nickPeriod = n.periodId
                        }
                        NamedButton("Remove", "Remove the nickname ${n.name}") { choices.saveCard { BondHistory.removeNickname(it, n.id) } }
                    }
                }
            }
            Field("Nickname", nick, { nick = it })
            Field("When it fits (optional)", nickWhen, { nickWhen = it }, hint = "when you're joking")
            if (card.bondPeriods.isNotEmpty()) {
                Note("Only during one time?")
                Choices(listOf("" to "Any time") + card.bondPeriods.map { it.id to it.words }, nickPeriod) { nickPeriod = it }
            }
            ChipGroup {
                NamedButton(if (nickEditing.isEmpty()) "Add nickname" else "Save nickname", enabled = nick.isNotBlank()) {
                    val period = nickPeriod.takeIf { id -> app.engine.character().bondPeriods.any { it.id == id } }.orEmpty()
                    val saved = if (nickEditing.isEmpty()) {
                        val id = newId()
                        choices.keepTyped { BondHistory.addNickname(it, id, nick, nickWhen, period) }
                    } else {
                        val target = nickEditing
                        choices.keepTyped { c -> BondHistory.changeNickname(c, target) { it.copy(name = nick.trim(), whenText = nickWhen.trim(), periodId = period) } }
                    }
                    if (saved) { nick = ""; nickWhen = ""; nickPeriod = ""; nickEditing = "" }
                }
                if (nickEditing.isNotEmpty()) NamedButton("Cancel", "Cancel changing the nickname") {
                    nick = ""; nickWhen = ""; nickPeriod = ""; nickEditing = ""
                }
            }
        }
    }
    BondHistory.removal(card, removing)?.let { r ->
        AlertDialog(
            onDismissRequest = { removing = "" },
            title = { Text("It never happened?") },
            text = {
                Column {
                    Note("\"${r.period.words}\" is removed from your history.")
                    if (r.nicknames.isNotEmpty()) Note("These nicknames go too: ${r.nicknames.joinToString(", ") { it.name }}.")
                    if (r.leavesOpen) Note("Nothing will say what you are to each other now.")
                }
            },
            confirmButton = { TextButton(onClick = { choices.saveCard { BondHistory.neverTrue(it, r.period.id) }; removing = "" }) { Text("Remove it") } },
            dismissButton = { TextButton(onClick = { removing = "" }) { Text("Cancel") } },
        )
    }
}
