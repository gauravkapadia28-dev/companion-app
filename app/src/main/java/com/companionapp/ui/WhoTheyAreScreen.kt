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
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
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
import com.companionapp.core.LinkState
import com.companionapp.core.ProfileEditSession
import com.companionapp.core.SuggestFields
import com.companionapp.core.TagText
import com.companionapp.core.fillRest
import com.companionapp.core.optionSeeds
import com.companionapp.core.planTagPick
import com.companionapp.core.suggestField
import com.companionapp.core.writeFromPicks
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

/** Round 4, A5a: what a failed consequence analysis can still show locally: known direct changes only. */
private data class LocalPreview(val edits: Map<String, String>, val lines: List<String>)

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
                     onShaping: (() -> Unit)? = null, initialScroll: Int = 0, onScroll: (Int) -> Unit = {}) {
    val version by app.store.changes.collectAsState()
    val engine = app.engine
    val saved = remember(version) { engine.character() }
    val history = remember(version) { engine.evolution.fieldHistoryAll() }
    val scope = rememberCoroutineScope()
    val messages = LocalBottomMessages.current
    // Round 4, A-D1 (D8): one draft owner per person and visit; the draft card is persisted privately and
    // restored after rotation or a child editor, while saved-state bundles carry compact navigation only.
    val personKey = remember { runCatching { LinkState.person(app.store) }.getOrNull().orEmpty().ifBlank { "local" } }
    val session = remember(personKey) {
        ProfileEditSession(app.store, personKey, saved, app.clock::now, engine.evolution::dropEditReviews)
    }
    val restRequest = remember(personKey) { java.util.concurrent.atomic.AtomicLong(0) }
    DisposableEffect(personKey) {
        onDispose {
            restRequest.incrementAndGet()
            session.leave()
        }
    }
    var c by remember(personKey) { mutableStateOf(session.draft.card) }
    // Round 4, A8: the card as this editor's base. A return accepted elsewhere while this screen is
    // dirty must never be overwritten silently by saving the old base.
    var openedCard by remember(personKey) { mutableStateOf(session.draft.base) }
    var restoreConflict by remember(personKey) { mutableStateOf(session.draft.restoreConflicts) }
    fun showDraft() {
        c = session.draft.card
        openedCard = session.draft.base
        restoreConflict = session.draft.restoreConflicts
    }
    LaunchedEffect(saved) {
        if (!session.draft.dirty && saved != session.draft.base && session.retire(saved)) showDraft()
    }
    fun setCard(next: CharacterCard) {
        session.edit(next)
        showDraft()
    }
    fun settleConflict(choose: (Set<String>) -> Boolean) {
        if (!choose(restoreConflict)) return
        // Nothing private is left once every difference went to the saved values.
        if (!session.draft.dirty) session.retire(session.draft.base)
        showDraft()
    }
    fun nothingToSave(now: CharacterCard) {
        if (session.retire(now)) {
            showDraft()
            messages.show("Nothing to save.")
        } else messages.show("Couldn't clear the private draft. It's still here; try again.")
    }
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
    var failedPreview by remember { mutableStateOf<LocalPreview?>(null) }
    val scroll = rememberScrollState(initial = initialScroll)
    LaunchedEffect(scroll.value) { onScroll(scroll.value) }

    fun fillRest() {
        if (restBusy) return
        restBusy = true
        restNote = null
        val generation = session.generation
        val request = restRequest.incrementAndGet()
        app.scope.launch {
            val got = try {
                engine.fillRest(currentCard)
            } catch (e: CancellationException) {
                throw e
            } catch (e: CapReachedException) {
                if (session.generation == generation && restRequest.get() == request) {
                    restNote = "Today's cap of " + '$' + "%.2f".format(e.cap) + " is reached. It resets at midnight."
                }
                emptyMap()
            } catch (e: com.companionapp.core.NoProviderException) {
                if (session.generation == generation && restRequest.get() == request) restNote = e.message
                emptyMap()
            } catch (_: Exception) {
                emptyMap()
            }
            if (restRequest.get() != request) return@launch
            restBusy = false
            if (session.generation != generation) return@launch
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
        if (restoreConflict.isNotEmpty()) {
            messages.show("A newer saved edit conflicts with your private draft. Choose which to keep before saving; your words are still here.")
            return
        }
        if (saving != null || !dirty) return
        // Recheck the persisted version before planning (Round 4, A-D1: never overwrite an accepted external change).
        if (engine.character() != openedCard) {
            messages.show("This person changed elsewhere since you opened this screen. Your edits are still here; nothing was saved. Close and reopen to see the change.")
            return
        }
        val before = openedCard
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
        val tagLines = (plan.effectLines + plan.lines + listOfNotNull(plan.note.takeIf { it.isNotBlank() })).distinct()
        // Round 4, A-D1 (D3): one consequence review combining text edits and structural changes; a no-op
        // skips review, mechanical edits need no model, and the review opens before anything is saved.
        val savePlan = ev.planStudioSave(
            before = before, after = after, options = app.behaviour.options, weekContent = app.behaviour.weekContent,
            routineChanged = plan.routine != null, provenanceChanged = plan.ledger != ledgerBefore, tagLines = tagLines,
        )
        if (savePlan.noOp) {
            nothingToSave(before)
            return
        }
        // The review is tied to the exact copy on the phone, so that copy has to be up to date before it opens.
        if (!session.persist()) {
            messages.show("Couldn't save the private draft. Your edits are still here; try again.")
            return
        }
        val request = session.beginSave() ?: return
        saving = "Working out what else this touches…"
        app.scope.launch {
            val result = try {
                // Mechanical change: no model call, the local review lines carry the whole review.
                Result.success(ev.draftFromEdits(if (savePlan.requiresModel) savePlan.textEdits else emptyMap(),
                    "Edited in Who they are", cardAfter = after,
                    routineAfter = plan.routine, extraLines = savePlan.lines, tagLedgerAfter = plan.ledger,
                    editId = request.editId, editRevision = request.editRevision,
                    whileCurrent = { save -> session.whileCurrent(request, save) }))
            } catch (e: CancellationException) {
                session.finish(request)
                saving = null
                throw e
            } catch (e: Exception) {
                Result.failure(e)
            }
            val current = session.finish(request)
            saving = null
            if (!current) {
                if (!session.left) messages.show("You changed something while this was being checked. Press Save again when you're ready.")
                return@launch
            }
            val draft = result.getOrNull()
            when {
                // A failed consequence analysis is never a silent unconditional save and is distinct from a
                // failed persistence: the draft stays on screen and Retry or the local preview is offered.
                result.isFailure -> {
                    failedPreview = LocalPreview(savePlan.textEdits, savePlan.lines)
                    messages.show("Couldn't check what this changes. Nothing was saved.", "Retry") { save() }
                }
                draft == null -> nothingToSave(engine.character())
                // Every real change goes through Check what this changes; Cancel leaves the persisted state
                // intact and returning to this screen restores the saved editing draft.
                else -> onCheck()
            }
        }
    }

    FormScreen(
        title = "Who they are",
        onBack = onBack,
        dirty = dirty,
        onDiscard = {
            if (session.retire(engine.character())) {
                restDrafts = emptyMap()
                failedPreview = null
                showDraft()
                true
            } else {
                messages.show("Couldn't discard that. Your draft is still here; try again.")
                false
            }
        },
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
        CompositionLocalProvider(LocalFormScroll provides scroll) {
        saving?.let { Note(it) }
        restNote?.let { Note(it) }
        if (restDrafts.isNotEmpty()) {
            RestDrafts(
                drafts = restDrafts,
                current = { field -> SuggestFields.value(c, field) },
                onAccept = { field, text ->
                    // Applied only if the field is still empty at the moment of accepting, using the current draft.
                    if (SuggestFields.value(currentCard, field).isBlank()) setCard(SuggestFields.apply(currentCard, field, text))
                    restDrafts = restDrafts - field
                },
                onSkip = { field -> restDrafts = restDrafts - field },
                onClose = { restDrafts = emptyMap() },
            )
        }
        Column(Modifier.weight(1f).verticalScroll(scroll).padding(horizontal = 16.dp).padding(bottom = 40.dp)) {
            if (restoreConflict.isNotEmpty()) {
                Card(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
                    Column(Modifier.padding(12.dp)) {
                        Text("Your draft needs a conflict check", style = MaterialTheme.typography.titleSmall)
                        Note("A newer saved edit changed ${restoreConflict.joinToString(", ") { whoFieldLabels[it] ?: it }}. Your private words are still here; nothing was overwritten.")
                        Row {
                            TextButton(onClick = { settleConflict(session::keepSaved) }) { Text("Use saved values") }
                            TextButton(onClick = { settleConflict(session::keepMine) }) { Text("Keep mine") }
                        }
                    }
                }
            }
            failedPreview?.let { p ->
                Card(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
                    Column(Modifier.padding(12.dp)) {
                        Text("Couldn't check what this changes. Nothing was saved.", style = MaterialTheme.typography.titleSmall)
                        Note("Known direct changes only; knock-on effects weren't checked:")
                        p.edits.keys.sorted().forEach { key -> Note("• ${whoFieldLabels[key] ?: key} changes") }
                        p.lines.forEach { Note(it) }
                        Row {
                            TextButton(onClick = { failedPreview = null; save() }) { Text("Retry") }
                            TextButton(onClick = { failedPreview = null }) { Text("Close preview") }
                        }
                    }
                }
            }
            Fields(app, c, history, scope, onShaping, saved = openedCard, tagLedger = tagLedger) { setCard(it) }
        }
        }
    }
    if (exampleAsk) {
        AlertDialog(
            onDismissRequest = { exampleAsk = false },
            title = { Text("Start from an example?") },
            text = { Text("This replaces name, age, pronouns, relationship/kind, userName, city, work, personality, values, interests, biography, home, family, and friends with a sample character you can rewrite. Other settings stay unchanged. Nothing is saved until you save.") },
            confirmButton = {
                TextButton(onClick = {
                    exampleAsk = false
                    val ex = ExampleCharacter.card
                    setCard(currentCard.copy(name = ex.name, age = ex.age, pronouns = ex.pronouns, relationship = ex.relationship,
                        relationshipKind = ex.relationshipKind, userName = ex.userName, city = ex.city, work = ex.work,
                        personality = ex.personality, values = ex.values, interests = ex.interests, biography = ex.biography,
                        home = ex.home, family = ex.family, friends = ex.friends))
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
        Note("Accept a draft to put it in its field, or Skip it. A draft only lands if its field is still empty when you accept it. Save commits the current form or choices; before Save, they remain a draft on this phone.")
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
    val options = app.behaviour.options
    val conflicts = remember(card, options) {
        com.companionapp.core.Facts.contradictions(card, options)
    }
    @Composable
    fun picked(field: String) {
        PickedField(field, card, options, { latest }, { set(it) }, conflicts) { c, f ->
            engine.writeFromPicks(c, f)
        }
    }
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
        AdditionalDetails("work", card, { set(it) })
    } else {
        picked("work")
    }
    FieldHistory(history["work"].orEmpty()) { set(latest.copy(work = it)) }

    Section("How they look")
    SuggestField("How they look", card.appearance, { set(latest.copy(appearance = it)) }, minLines = 2, scope = scope,
        suggest = suggest("appearance"))
    picked("appearance")
    FieldHistory(history["appearance"].orEmpty()) { set(latest.copy(appearance = it)) }

    Section("Personality")
    SuggestField("Personality", card.personality, { set(latest.copy(personality = it)) }, minLines = 3, scope = scope,
        suggest = suggest("personality"))
    picked("personality")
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
    picked("values")
    FieldHistory(history["values"].orEmpty()) { set(latest.copy(values = it)) }
    SuggestField("Interests", card.interests, { set(latest.copy(interests = it)) }, minLines = 2, scope = scope,
        suggest = suggest("interests"))
    picked("interests")
    FieldHistory(history["interests"].orEmpty()) { set(latest.copy(interests = it)) }

    Section("Their story")
    SuggestField("Life so far", card.biography, { set(latest.copy(biography = it)) }, minLines = 4, scope = scope,
        suggest = suggest("biography"))
    picked("biography")
    if (onShaping != null && card.picks["biography"].orEmpty().isNotEmpty()) {
        Note("A chosen life event can shape how they are now: who was involved, how it was processed, and how often it still shows.")
        TextButton(onClick = onShaping) { Text("Open the shaping editor") }
    }
    FieldHistory(history["biography"].orEmpty()) { set(latest.copy(biography = it)) }
    SuggestField("Home", card.home, { set(latest.copy(home = it)) }, minLines = 2, scope = scope, suggest = suggest("home"),
        hint = "Where and how they live: flat, flatmates, plants, the noisy street")
    picked("home")
    FieldHistory(history["home"].orEmpty()) { set(latest.copy(home = it)) }
    SuggestField("Family", card.family, { set(latest.copy(family = it)) }, minLines = 2, scope = scope, suggest = suggest("family"))
    picked("family")
    FieldHistory(history["family"].orEmpty()) { set(latest.copy(family = it)) }
    SuggestField("Friends", card.friends, { set(latest.copy(friends = it)) }, minLines = 2, scope = scope, suggest = suggest("friends"),
        hint = "Names and a line each. Their people grow on People too.")
    picked("friends")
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
