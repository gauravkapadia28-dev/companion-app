package com.companionapp.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.companionapp.CompanionApp
import com.companionapp.core.CapReachedException
import com.companionapp.core.CharacterCard
import com.companionapp.core.FieldValue
import com.companionapp.core.SuggestFields
import com.companionapp.core.TagText
import com.companionapp.core.fillRest
import com.companionapp.core.optionSeeds
import com.companionapp.core.planTagPick
import com.companionapp.core.suggestField
import com.companionapp.core.writeFromPicks
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

/** The labels Fill the rest and Check what this changes use for the fields a model can fill. */
internal val whoFieldLabels = mapOf(
    "name" to "Name", "age" to "Age", "pronouns" to "Pronouns", "relationship" to "In your own words",
    "userName" to "What they call you", "city" to "City", "work" to "Work", "personality" to "Personality",
    "values" to "Values", "interests" to "Interests", "biography" to "Life so far", "home" to "Home",
    "family" to "Family", "friends" to "Friends",
)

/**
 * Who they are (step 20, flow F14): one Form with Basics, Personality and Their story. Every text field
 * has Suggest beside it (fitting everything on the form, saved or not); Fill the rest sits in the top
 * bar's overflow and offers each draft for Accept or Skip, applied only while its field is still empty.
 * Earlier versions sits under each field that has history. Save goes through Check what this changes when
 * the edits have knock-on effects (or, from part 2, when a tag picked here sets values or moves the hours).
 */
@Composable
fun WhoTheyAreScreen(app: CompanionApp, onBack: () -> Unit, onCheck: () -> Unit, onHistory: () -> Unit,
                     onShaping: (() -> Unit)? = null) {
    val version by app.store.changes.collectAsState()
    val engine = app.engine
    val saved = remember(version) { engine.character() }
    val history = remember(version) { engine.evolution.fieldHistoryAll() }
    val scope = rememberCoroutineScope()
    val messages = LocalBottomMessages.current
    var c by remember { mutableStateOf(saved) }
    val currentCard by rememberUpdatedState(c)
    // Tag effect provenance lives beside the card, not inside it (Round 4, A2.2).
    var tagLedger by remember { mutableStateOf(com.companionapp.core.TagEffects.read(app.store)) }
    val dirty = c != saved
    var saving by remember { mutableStateOf<String?>(null) }
    var overflow by remember { mutableStateOf(false) }
    var exampleAsk by remember { mutableStateOf(false) }
    var restDrafts by remember { mutableStateOf<Map<String, String>>(emptyMap()) }
    var restBusy by remember { mutableStateOf(false) }
    var restNote by remember { mutableStateOf<String?>(null) }

    fun fillRest() {
        if (restBusy) return
        restBusy = true
        restNote = null
        app.scope.launch {
            val got = try {
                engine.fillRest(currentCard)
            } catch (e: CancellationException) {
                throw e
            } catch (e: CapReachedException) {
                restNote = "Today's cap of " + '$' + "%.2f".format(e.cap) + " is reached. It resets at midnight."
                emptyMap()
            } catch (_: Exception) {
                emptyMap()
            }
            restBusy = false
            if (got.isNotEmpty()) {
                restDrafts = got
                restNote = null
            } else if (restNote == null) {
                restNote = if (SuggestFields.empty(currentCard).isEmpty()) "Every field is filled in already."
                    else "Couldn't draft the empty fields this time."
            }
        }
    }

    fun save() {
        if (saving != null || !dirty) return
        val before = saved
        val ev = engine.evolution
        // Tag picks go through applyTagSets: the values they set and the hours they move ride with the save.
        val beforeTags = engine.tagVocab.parse(before.tags)
        val afterTags = engine.tagVocab.parse(c.tags)
        val added = afterTags.filter { t -> beforeTags.none { it.equals(t, true) } }
        val removed = beforeTags.filter { t -> afterTags.none { it.equals(t, true) } }
        val ledgerBefore = tagLedger
        val plan = engine.planTagPick(before, c, added, removed, tagLedger)
        // Round 4, A3: the accepted save materializes a legacy week once and keeps only an accurate projection.
        val after = com.companionapp.core.WeekLegacy.prepareForSave(plan.card, app.behaviour.weekContent, app.behaviour.options)
        val line = plan.lines.joinToString("; ")
        val edits = ev.bibleEdits(before, after)
        fun keptLedger() { tagLedger = plan.ledger; com.companionapp.core.TagEffects.write(app.store, plan.ledger) }
        if (edits.isEmpty()) {
            val cs = runCatching { ev.saveCardAndRoutine(after, plan.routine, line, "Who they are") }.getOrNull()
            c = engine.character()
            if (cs == null) messages.show("Nothing to save.")
            else {
                keptLedger()
                messages.show("Saved", "Undo") {
                    if (ev.undo(cs.id)) {
                        c = engine.character(); tagLedger = ledgerBefore
                        com.companionapp.core.TagEffects.write(app.store, ledgerBefore)
                    }
                }
            }
            return
        }
        saving = "Working out what else this touches…"
        app.scope.launch {
            val result = try {
                Result.success(ev.draftFromEdits(edits, "Edited in Who they are", cardAfter = after,
                    routineAfter = plan.routine, extraLines = (plan.effectLines + plan.lines).distinct()))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Result.failure(e)
            }
            val draft = result.getOrNull()
            saving = null
            when {
                // Round 4, A5a: a failed consequence analysis is never a silent unconditional save. Keep the
                // form as it is, say nothing was saved, and offer Retry (the local edit is still on screen).
                result.isFailure -> messages.show("Couldn't check what this changes. Nothing was saved.", "Retry") { save() }
                draft == null -> {
                    val cs = runCatching { ev.saveCardAndRoutine(after, plan.routine, line, "Who they are") }.getOrNull()
                    if (cs == null) messages.show("Couldn't save that. Try again.")
                    else {
                        c = engine.character()
                        keptLedger()
                        messages.show("Saved", "Undo") {
                            if (ev.undo(cs.id)) {
                                c = engine.character(); tagLedger = ledgerBefore
                                com.companionapp.core.TagEffects.write(app.store, ledgerBefore)
                            }
                        }
                    }
                }
                // Check what this changes shows the effects, the values a tag set and the hours it moves.
                draft.effects.isNotEmpty() || plan.hasImplied -> onCheck()
                else -> {
                    val cs = runCatching { ev.applyDraft(draft.id) }.getOrNull()
                    if (cs == null) messages.show("Couldn't save that. Try again.")
                    else {
                        c = engine.character()
                        keptLedger()
                        messages.show("Saved", "Undo") {
                            if (ev.undo(cs.id)) {
                                c = engine.character(); tagLedger = ledgerBefore
                                com.companionapp.core.TagEffects.write(app.store, ledgerBefore)
                            }
                        }
                    }
                }
            }
        }
    }

    FormScreen(
        title = "Who they are",
        onBack = onBack,
        dirty = dirty,
        onSave = ::save,
        saveEnabled = c.name.isNotBlank() && saving == null,
        saving = saving != null,
        actions = {
            Box {
                IconButton(onClick = { overflow = true }) { Icon(Icons.Default.MoreVert, contentDescription = "More") }
                DropdownMenu(expanded = overflow, onDismissRequest = { overflow = false }) {
                    DropdownMenuItem(
                        text = { Text(if (restBusy) "Filling the rest…" else "Fill the rest") },
                        enabled = !restBusy && SuggestFields.empty(c).isNotEmpty(),
                        onClick = { overflow = false; fillRest() },
                    )
                    DropdownMenuItem(text = { Text("Start from an example") },
                        onClick = { overflow = false; exampleAsk = true })
                }
            }
        },
    ) {
        saving?.let { Note(it) }
        restNote?.let { Note(it) }
        if (restDrafts.isNotEmpty()) {
            RestDrafts(
                drafts = restDrafts,
                current = { field -> SuggestFields.value(c, field) },
                onAccept = { field, text ->
                    // Applied only if the field is still empty at the moment of accepting, using the current draft.
                    if (SuggestFields.value(currentCard, field).isBlank()) c = SuggestFields.apply(currentCard, field, text)
                    restDrafts = restDrafts - field
                },
                onSkip = { field -> restDrafts = restDrafts - field },
                onClose = { restDrafts = emptyMap() },
            )
        }
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = 40.dp)) {
            Fields(app, c, history, scope, onShaping, saved = saved, tagLedger = tagLedger) { c = it }
        }
    }
    if (exampleAsk) {
        AlertDialog(
            onDismissRequest = { exampleAsk = false },
            title = { Text("Start from an example?") },
            text = { Text("This replaces everything written here about them with a sample character you can rewrite. Nothing is saved until you save.") },
            confirmButton = {
                TextButton(onClick = {
                    exampleAsk = false
                    val ex = ExampleCharacter.card
                    c = c.copy(name = ex.name, age = ex.age, pronouns = ex.pronouns, relationship = ex.relationship,
                        relationshipKind = ex.relationshipKind, userName = ex.userName, city = ex.city, work = ex.work,
                        personality = ex.personality, values = ex.values, interests = ex.interests, biography = ex.biography,
                        home = ex.home, family = ex.family, friends = ex.friends)
                }) { Text("Use the example") }
            },
            dismissButton = { TextButton(onClick = { exampleAsk = false }) { Text("Cancel") } },
        )
    }
}

@Composable
private fun RestDrafts(drafts: Map<String, String>, current: (String) -> String,
                       onAccept: (String, String) -> Unit, onSkip: (String) -> Unit, onClose: () -> Unit) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(top = 8.dp)) {
        Section("Fill the rest")
        Note("Accept a draft to put it in its field, or Skip it. A draft only lands if its field is still empty when you accept it. Nothing is saved until you save.")
        drafts.forEach { (field, text) ->
            Card(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
                Column(Modifier.padding(12.dp)) {
                    Text(whoFieldLabels[field] ?: field, style = MaterialTheme.typography.labelLarge)
                    Text(text)
                    if (current(field).isNotBlank()) Note("This field has been filled since; accepting it won't overwrite what's there.")
                    Row {
                        TextButton(onClick = { onAccept(field, text) }) { Text("Accept") }
                        TextButton(onClick = { onSkip(field) }) { Text("Skip") }
                    }
                }
            }
        }
        TextButton(onClick = onClose) { Text("Close") }
    }
}

@Composable
private fun Fields(app: CompanionApp, card: CharacterCard, history: Map<String, List<FieldValue>>,
                   scope: kotlinx.coroutines.CoroutineScope, onShaping: (() -> Unit)? = null,
                   saved: CharacterCard, tagLedger: com.companionapp.core.TagLedger,
                   onCard: (CharacterCard) -> Unit) {
    val engine = app.engine
    val latest by rememberUpdatedState(card)
    fun set(updated: CharacterCard) = onCard(updated)
    fun suggest(field: String): suspend (List<String>) -> List<String> =
        { shown -> engine.suggestField(latest, field, shown, engine.optionSeeds(latest, field)) }

    Section("Basics")
    SuggestField("Name", card.name, { set(latest.copy(name = it)) }, scope = scope, suggest = suggest("name"))
    FieldHistory(history["name"].orEmpty()) { set(latest.copy(name = it)) }
    SuggestField("Age", card.age, { set(latest.copy(age = it)) }, scope = scope, suggest = suggest("age"))
    FieldHistory(history["age"].orEmpty()) { set(latest.copy(age = it)) }
    SuggestField("Pronouns", card.pronouns, { set(latest.copy(pronouns = it)) }, scope = scope, suggest = suggest("pronouns"))
    FieldHistory(history["pronouns"].orEmpty()) { set(latest.copy(pronouns = it)) }
    RelationshipChoice(card) { set(it) }
    FieldHistory(history["relationship"].orEmpty()) { set(latest.copy(relationship = it)) }
    SuggestField("What they call you", card.userName, { set(latest.copy(userName = it)) }, scope = scope, suggest = suggest("userName"))
    SuggestField("City", card.city, { set(latest.copy(city = it)) }, hint = "Where they live", scope = scope, suggest = suggest("city"))
    FieldHistory(history["city"].orEmpty()) { set(latest.copy(city = it)) }
    SuggestField("What fills their week? (in their own words)", card.work, { set(latest.copy(work = it)) }, minLines = 2,
        hint = "College, a job, caring, looking for work, or a mix", scope = scope, suggest = suggest("work"))
    if (app.behaviour.weekContent.isUsable) {
        // Round 4, A3: their week made of activities; prose above stays independent and is never rewritten.
        WeekSection(app = app, card = card, latest = { latest }, onCard = { set(it) })
    } else {
        PickedField("work", card, app.behaviour.options, { latest }, { set(it) }) { c, f -> engine.writeFromPicks(c, f) }
    }
    FieldHistory(history["work"].orEmpty()) { set(latest.copy(work = it)) }

    Section("How they look")
    SuggestField("How they look", card.appearance, { set(latest.copy(appearance = it)) }, minLines = 2, scope = scope,
        suggest = suggest("appearance"))
    PickedField("appearance", card, app.behaviour.options, { latest }, { set(it) }) { c, f -> engine.writeFromPicks(c, f) }
    FieldHistory(history["appearance"].orEmpty()) { set(latest.copy(appearance = it)) }

    Section("Personality")
    SuggestField("Personality", card.personality, { set(latest.copy(personality = it)) }, minLines = 3, scope = scope,
        suggest = suggest("personality"))
    PickedField("personality", card, app.behaviour.options, { latest }, { set(it) }) { c, f -> engine.writeFromPicks(c, f) }
    FieldHistory(history["personality"].orEmpty()) { set(latest.copy(personality = it)) }
    PersonalityTags(app, card) { update -> set(latest.copy(tags = update(latest.tags))) }
    // Same concrete preview as first run (A2 §6): what adding or removing the picked tags will change.
    run {
        val beforeTags = engine.tagVocab.parse(saved.tags)
        val afterTags = engine.tagVocab.parse(card.tags)
        val added = afterTags.filter { t -> beforeTags.none { it.equals(t, true) } }
        val removed = beforeTags.filter { t -> afterTags.none { it.equals(t, true) } }
        if (added.isNotEmpty() || removed.isNotEmpty()) {
            val preview = engine.planTagPick(saved, card, added, removed, tagLedger)
            preview.effectLines.forEach { Note(it) }
            if (preview.note.isNotBlank()) Note(preview.note)
        }
    }
    // A tag that sets a value says what it sets, under the picker.
    TagText.pickedLines(card, app.engine.behaviour().tags.tags).forEach { Note(it) }
    Note("A tag with no setting only guides how they write.")
    SuggestField("Values", card.values, { set(latest.copy(values = it)) }, minLines = 2, scope = scope, suggest = suggest("values"))
    PickedField("values", card, app.behaviour.options, { latest }, { set(it) }) { c, f -> engine.writeFromPicks(c, f) }
    FieldHistory(history["values"].orEmpty()) { set(latest.copy(values = it)) }
    SuggestField("Interests", card.interests, { set(latest.copy(interests = it)) }, minLines = 2, scope = scope,
        suggest = suggest("interests"))
    PickedField("interests", card, app.behaviour.options, { latest }, { set(it) }) { c, f -> engine.writeFromPicks(c, f) }
    FieldHistory(history["interests"].orEmpty()) { set(latest.copy(interests = it)) }

    Section("Their story")
    SuggestField("Life so far", card.biography, { set(latest.copy(biography = it)) }, minLines = 4, scope = scope,
        suggest = suggest("biography"))
    PickedField("biography", card, app.behaviour.options, { latest }, { set(it) }) { c, f -> engine.writeFromPicks(c, f) }
    if (onShaping != null && card.picks["biography"].orEmpty().isNotEmpty()) {
        Note("A chosen life event can shape how they are now: who was involved, how it was processed, and how often it still shows.")
        TextButton(onClick = onShaping) { Text("Open the shaping editor") }
    }
    FieldHistory(history["biography"].orEmpty()) { set(latest.copy(biography = it)) }
    SuggestField("Home", card.home, { set(latest.copy(home = it)) }, minLines = 2, scope = scope, suggest = suggest("home"),
        hint = "Where and how they live: flat, flatmates, plants, the noisy street")
    PickedField("home", card, app.behaviour.options, { latest }, { set(it) }) { c, f -> engine.writeFromPicks(c, f) }
    FieldHistory(history["home"].orEmpty()) { set(latest.copy(home = it)) }
    SuggestField("Family", card.family, { set(latest.copy(family = it)) }, minLines = 2, scope = scope, suggest = suggest("family"))
    PickedField("family", card, app.behaviour.options, { latest }, { set(it) }) { c, f -> engine.writeFromPicks(c, f) }
    FieldHistory(history["family"].orEmpty()) { set(latest.copy(family = it)) }
    SuggestField("Friends", card.friends, { set(latest.copy(friends = it)) }, minLines = 2, scope = scope, suggest = suggest("friends"),
        hint = "Names and a line each. Their people grow on People too.")
    PickedField("friends", card, app.behaviour.options, { latest }, { set(it) }) { c, f -> engine.writeFromPicks(c, f) }
    FieldHistory(history["friends"].orEmpty()) { set(latest.copy(friends = it)) }
    Note("Their usual hours live on Routine and hours.")
}

/** Friend, Close friend, Partner, or In your own words: text kept in relationship, what they talk like in relationshipKind. */
@Composable
internal fun RelationshipChoice(card: CharacterCard, onChange: (CharacterCard) -> Unit) {
    val kinds = listOf("friend" to "Friend", "close friend" to "Close friend", "partner" to "Partner")
    var ownWords by remember { mutableStateOf(card.relationship.isNotBlank()) }
    val kind = card.relationshipKind.trim().lowercase().takeIf { k -> kinds.any { it.first == k } } ?: "close friend"
    Text("What they are to you", style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(top = 8.dp))
    ChipGroup {
        kinds.forEach { (k, label) ->
            FilterChip(selected = !ownWords && kind == k, onClick = {
                onChange(card.copy(relationshipKind = k))
                if (card.relationship.isBlank()) ownWords = false
            }, label = { Text(label) })
        }
        FilterChip(selected = ownWords, onClick = { ownWords = true }, label = { Text("In your own words") })
    }
    if (ownWords) {
        Field("In your own words", card.relationship, { onChange(card.copy(relationship = it)) },
            hint = "best friend from college, flatmate of three years…")
        Text("Talks like", style = MaterialTheme.typography.labelLarge)
        ChipGroup {
            kinds.forEach { (k, label) ->
                FilterChip(selected = kind == k, onClick = { onChange(card.copy(relationshipKind = k)) }, label = { Text(label) })
            }
        }
        Note("Your words show on their page. Talks like picks how they talk to you. Clearing the words and picking one of the three drops them.")
    }
}
