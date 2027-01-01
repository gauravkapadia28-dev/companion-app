package com.companionapp.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Card
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.dp
import com.companionapp.CompanionApp
import com.companionapp.core.CharacterCard
import com.companionapp.core.ConflictLedger
import com.companionapp.core.DraftState
import com.companionapp.core.Facts
import com.companionapp.core.ImageSanitiser
import com.companionapp.core.OptionCatalog
import com.companionapp.core.OptionFile
import com.companionapp.core.OptionFit
import com.companionapp.core.OptionItem
import com.companionapp.core.PreviewCompletion
import com.companionapp.core.PreviewGate
import com.companionapp.core.SuggestFields
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import kotlin.random.Random

/** How many options a section shows at once. */
private const val SECTION_SIZE = 8

/** How many search matches to show at most (round 3, B5: many more, aka included). */
private const val SEARCH_MAX = 100

/** One section's spread: the seed the window is drawn with, and the ids the window before it showed. */
private data class SectionSpread(val seed: Long, val earlier: List<String>)

@Composable
private fun OptionChip(option: OptionItem, selected: Boolean, enabled: Boolean, onToggle: (String) -> Unit) {
    FilterChip(selected = selected, onClick = { onToggle(option.id) }, enabled = enabled,
        label = { Text(option.label) })
}

/**
 * The option picker: the catalogue of [field] as chips, with consistency left entirely to [OptionFit]. It shows
 * what [OptionFit.fitting] and [OptionFit.roomIn] allow, explains hidden conflicts with an explicit resolution
 * (never automatic), and never writes the card or fills the text field on a chip tap.
 */
@Composable
fun OptionPicker(
    field: String,
    file: OptionFile?,                       // behaviour().options[field]; null hides the whole picker
    all: Map<String, OptionFile>,             // behaviour().options, for cross-file near and far
    picks: Map<String, List<String>>,         // eligibility and conflicts can span multiple fields
    age: Int?,                               // ImageSanitiser.ageOf(card.age)
    relationshipKind: String,                // card.relationshipKind
    onToggle: (String) -> Unit,              // add or remove one option id in card.picks[field]
    onClear: () -> Unit,                     // clear card.picks[field]
    onWriteFromPicks: (suspend () -> String)?, // wired to engine.writeFromPicks in step B3
    prose: String = "",                      // the field's own words, so Work doesn't re-ask a covered industry
    onReplacePick: ((part: String, id: String) -> Unit)? = null, // explicit replacement in a single-pick part
) {
    if (file == null) return
    val picked = picks[field].orEmpty()
    val pickedSet = picked.toSet()
    val allPicked = remember(picks) { picks.values.flatten().toSet() }
    val partOrder = file.parts.map { it.id }
    fun inPartOrder(items: List<OptionItem>) =
        items.sortedBy { partOrder.indexOf(it.part).let { i -> if (i < 0) Int.MAX_VALUE else i } }

    var query by remember(field, file) { mutableStateOf("") }
    var spreads by remember(field, file) { mutableStateOf(emptyMap<String, SectionSpread>()) }
    var exhausted by remember(field, file) { mutableStateOf(emptySet<String>()) }
    var undoRemoved by remember(field, file) { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    var writing by remember { mutableStateOf(false) }
    val hidden = OptionCatalog.hiddenParts(field, file, pickedSet, prose)
    val conflicts = remember(file, allPicked, age, relationshipKind, all) {
        OptionFit.conflicts(file, allPicked, age, relationshipKind, allOptions = all)
    }
    val storedConflicts = remember(allPicked, field, all) {
        OptionFit.pickedConflicts(allPicked, all).filter { (a, b) -> a in pickedSet || b in pickedSet }
    }
    fun labelOf(id: String) = all.values.firstNotNullOfOrNull { it.byId(id) }?.label ?: id
    fun removeBlocking(id: String) {
        undoRemoved = id
        exhausted = emptySet()
        onToggle(id)
    }
    fun choose(option: OptionItem) {
        if (option.id in pickedSet) { exhausted = exhausted - option.part; onToggle(option.id); return }
        exhausted = exhausted - option.part
        if (OptionFit.roomIn(file, option.part, pickedSet)) { onToggle(option.id); return }
        if (file.part(option.part)?.max == 1) onReplacePick?.invoke(option.part, option.id)
    }
    @Composable
    fun conflictChip(conflict: OptionFit.OptionConflict) {
        Note("“${conflict.option.label}” may conflict with ${conflict.blocking.joinToString(" and ") { "'${labelOf(it)}'" }}.")
        ChipGroup {
            conflict.blocking.forEach { b -> TextButton(onClick = { removeBlocking(b) }) { Text("Remove ${labelOf(b)}") } }
            if (conflict.blocking.all { it !in pickedSet } && OptionFit.roomIn(file, conflict.option.part, pickedSet)) {
                TextButton(onClick = { choose(conflict.option) }) { Text("Keep both") }
            }
        }
    }

    Column(Modifier.fillMaxWidth()) {
        Field(OptionCatalog.searchLabel(field), query, { query = it }, hint = OptionCatalog.searchHint(field))
        if (field == "work") {
            Note("In their own words: write anything in the field above. Picks below are ideas only and never replace your words. Usual hours live on Routine and hours.")
        }
        val q = query.trim()
        if (q.isNotEmpty()) {
            val fitting = OptionFit.fitting(file, allPicked, age, relationshipKind, allOptions = all)
                .filter { it.part !in hidden }
            val pickedMatches = inPartOrder(file.options.filter { it.id in pickedSet && OptionFit.matches(it, q) })
            val fitMatches = inPartOrder(fitting.filter { OptionFit.matches(it, q) })
            val chips = (pickedMatches + fitMatches).distinctBy { it.id }.take(SEARCH_MAX)
            val matchingConflicts = conflicts.filter { OptionFit.matches(it.option, q) }
            if (chips.isEmpty() && matchingConflicts.isEmpty()) {
                Note("Nothing matches that. Try another word, or write your own in the field above.")
            }
            if (chips.isNotEmpty()) ChipGroup {
                chips.forEach { option ->
                    val replaceable = onReplacePick != null && file.part(option.part)?.max == 1
                    OptionChip(option, option.id in pickedSet,
                        enabled = option.id in pickedSet || OptionFit.roomIn(file, option.part, pickedSet) || replaceable,
                        onToggle = { choose(option) })
                }
            }
            // A search for a hidden option explains the conflict and offers an explicit resolution (F-07).
            matchingConflicts.take(6).forEach { conflictChip(it) }
        } else {
            if (picked.isNotEmpty()) {
                val pickedItems = inPartOrder(file.options.filter { it.id in pickedSet })
                Text("Selected (${pickedItems.size})", style = MaterialTheme.typography.labelLarge,
                    modifier = Modifier.padding(top = 8.dp))
                ChipGroup {
                    pickedItems.forEach { option -> OptionChip(option, selected = true, enabled = true,
                        onToggle = { exhausted = exhausted - option.part; onToggle(option.id) }) }
                }
                // A stored/imported card can already hold a contradictory pair: explain it, never auto-resolve.
                storedConflicts.forEach { (a, b) ->
                    Note("Check whether both apply: “${labelOf(a)}” and “${labelOf(b)}”.")
                    Row {
                        TextButton(onClick = { removeBlocking(a) }) { Text("Remove ${labelOf(a)}") }
                        TextButton(onClick = { removeBlocking(b) }) { Text("Remove ${labelOf(b)}") }
                    }
                }
            }
            for (part in file.parts) {
                if (part.id in hidden) continue
                val partConflicts = conflicts.filter { it.option.part == part.id }
                val pickedInPart = file.options.any { it.id in pickedSet && it.part == part.id }
                val spread = spreads[part.id] ?: SectionSpread(0L, emptyList())
                val fitting = OptionFit.fitting(file, allPicked, age, relationshipKind, part = part.id,
                    seed = spread.seed, allOptions = all)
                val window = fitting.filter { it.id !in spread.earlier && it.id !in pickedSet }.take(SECTION_SIZE)
                // Nothing to offer, nothing picked and no conflict to explain: skip the section completely
                // (e.g. per-interest depth before any interest is picked).
                if (fitting.isEmpty() && partConflicts.isEmpty() && !pickedInPart) continue
                val room = OptionFit.roomIn(file, part.id, pickedSet)
                val replaceable = part.max == 1 && onReplacePick != null

                Text(part.label, style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(top = 8.dp))
                if (field == "interests" && part.id == "depth") {
                    Note("Choose a frequency for each interest. A new frequency replaces the old one.")
                }
                if (part.min > 0) Note("Suggested minimum: ${part.min}")
                if (replaceable && pickedInPart) Note("Choosing another here replaces the current pick.")
                ChipGroup {
                    window.forEach { option -> OptionChip(option, selected = false, enabled = room || replaceable,
                        onToggle = { choose(option) }) }
                }
                if (!room && !replaceable) Note("That's the most for this part.")
                partConflicts.take(4).forEach { conflictChip(it) }
                TextButton(onClick = {
                    val current = window.map { it.id }
                    val nextSeed = Random.nextLong()
                    val next = OptionFit.fitting(file, allPicked, age, relationshipKind, part = part.id,
                        seed = nextSeed, allOptions = all).filter { it.id !in current }.take(SECTION_SIZE)
                    // When nothing is left to show, the window stays as it is and the note says so.
                    if (next.isNotEmpty()) {
                        spreads = spreads + (part.id to SectionSpread(nextSeed, current))
                        exhausted = exhausted - part.id
                    } else {
                        exhausted = exhausted + part.id
                    }
                }) { Text("More") }
                if (part.id in exhausted) Note("That's everything for this part.")
            }
        }
        undoRemoved?.takeUnless { it in allPicked }?.let { removed ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Note("Removed “${labelOf(removed)}”.")
                TextButton(onClick = { undoRemoved = null; onToggle(removed) }) { Text("Undo") }
            }
        }

        if (picked.isNotEmpty()) {
            Row(Modifier.fillMaxWidth().padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("${picked.size} picked", modifier = Modifier.weight(1f))
                TextButton(onClick = { exhausted = emptySet(); onClear() }) { Text("Clear") }
            }
        }
        if (onWriteFromPicks != null && picked.isNotEmpty()) {
            OutlinedButton(
                onClick = {
                    if (writing) return@OutlinedButton
                    writing = true
                    scope.launch {
                        try {
                            onWriteFromPicks()
                        } catch (e: CancellationException) {
                            throw e
                        } finally {
                            writing = false
                        }
                    }
                },
                enabled = !writing,
                modifier = Modifier.padding(vertical = 4.dp),
            ) { Text(if (writing) "Writing…" else "Write it from my picks") }
        }
    }
}

/**
 * [OptionPicker] wired to a draft card, the same way on every screen: a chip tap changes `picks` only, Clear
 * empties it, and "Write it from my picks" fills the text box only while it still holds what it held at the tap.
 * Nothing here is saved; the screen's own save path records the card.
 */
@Composable
fun PickedField(
    field: String,
    card: CharacterCard,
    all: Map<String, OptionFile>,
    latest: () -> CharacterCard,
    onCard: (CharacterCard) -> Unit,
    formConflicts: List<Facts.Contradiction>? = null,
    writeResult: (suspend (CharacterCard, String) -> com.companionapp.core.FieldDraftResult)? = null,
    write: suspend (CharacterCard, String) -> String,
) {
    var keptOwnWords by remember(field) { mutableStateOf(false) }
    // An AI draft is a preview (round 3, B6): accept it, edit it, or discard it. Nothing is written to the
    // field or the card until the person chooses; a stale preview is kept visible rather than lost (F-18).
    var preview by remember(field) { mutableStateOf<String?>(null) }
    var previewBase by remember(field) { mutableStateOf("") }
    var previewPicks by remember(field) { mutableStateOf<List<String>>(emptyList()) }
    var previewStale by remember(field) { mutableStateOf(false) }
    var previewMessage by remember(field) { mutableStateOf<String?>(null) }
    var editingDraft by remember(field) { mutableStateOf<String?>(null) }
    val clipboard = LocalClipboardManager.current
    val appContext = LocalContext.current.applicationContext as? CompanionApp
    val scope = rememberCoroutineScope()
    val trace = LocalEditorProbe.current
    val personKey = remember {
        trace.timed("person_read") {
            appContext?.let { runCatching { com.companionapp.core.LinkState.person(it.store) }.getOrNull() }.orEmpty().ifBlank { "local" }
        }
    }
    // Round 4, A-D1 (D13): previews are bound to the person, the draft revision and a request id captured
    // at the tap. Every card mutation — including edit-away-and-back — advances the revision.
    val previewGate = remember(field, personKey) { PreviewGate(personKey) }
    var lastSeenCard by remember(field) { mutableStateOf(card) }
    LaunchedEffect(card) {
        if (card != lastSeenCard) {
            previewGate.mutate()
            lastSeenCard = card
        }
    }
    // One explicit "write from choices" action: it never changes picks or accepted types, and a late reply
    // never overwrites newer edits (F-18 / A5a "protect newer edits from late drafts").
    val writeDraft: suspend () -> String = writeDraft@{
        val atTap = latest()
        val typedBefore = SuggestFields.value(atTap, field)
        val picksBefore = atTap.picks[field].orEmpty()
        previewMessage = null
        val request = previewGate.begin()
        val result = try {
            if (writeResult != null) writeResult(atTap, field)
            else com.companionapp.core.FieldDraftResult(write(atTap, field))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            when (val done = previewGate.timeout(request)) {
                is PreviewCompletion.TimedOut -> previewMessage = com.companionapp.core.RoleText.callProblem(e) ?: done.message
                else -> Unit
            }
            return@writeDraft ""
        }
        val text = result.text
        // With no service the choices are only joined up on the phone; say why nothing was written.
        appContext?.roles?.problem(com.companionapp.core.ProviderRole.HELP)?.let { previewMessage = "$it. For now this only joins the choices." }
        if (result.usedFallback || result.notice != null) {
            result.notice?.let { previewMessage = it }
        }
        val now = latest()
        val valuesChanged = SuggestFields.value(now, field) != typedBefore || now.picks[field].orEmpty() != picksBefore
        when (val done = previewGate.complete(request, text)) {
            is PreviewCompletion.Fresh -> if (text.isNotEmpty()) {
                preview = text; previewBase = typedBefore; previewPicks = picksBefore
                previewStale = valuesChanged; editingDraft = null; keptOwnWords = false
            }
            is PreviewCompletion.Stale -> if (text.isNotEmpty()) {
                // Kept readable with one-tap overwrite disabled; Copy or refresh is offered.
                preview = text; previewBase = typedBefore; previewPicks = picksBefore
                previewStale = true; editingDraft = null
            }
            is PreviewCompletion.Ignored -> Unit
            is PreviewCompletion.TimedOut -> previewMessage = done.message
        }
        text
    }
    // Round 4, A-D1 (D4): conflicts include durable "Keep as written" resolutions from the ledger.
    var keptConflicts by remember(field) {
        mutableStateOf(trace.timed("ledger_read") { appContext?.let { ConflictLedger.read(it.store) } ?: emptySet() })
    }
    val crossRules = appContext?.behaviour?.optionRules ?: com.companionapp.core.CrossOptionRules()
    val fieldConflicts = remember(field, card, all, keptConflicts, formConflicts, crossRules) {
        val notes = Facts.sentences(SuggestFields.value(card, field))
        (formConflicts ?: trace.timed("picked_conflicts") { Facts.contradictions(card, all, crossRules = crossRules) }).filter { c ->
            Facts.conflictKey(c) !in keptConflicts && when (c.kind) {
                "exclusive_picks" -> card.picks[field].orEmpty().any { it == c.a || it == c.b } ||
                    c.field == field
                "note_and_pick" -> c.a.substringBefore(':') == field || notes.any { it.trim() == c.b.trim() }
                "note_and_note" -> notes.any { it.trim() == c.a.trim() } || notes.any { it.trim() == c.b.trim() }
                else -> false
            }
        }
    }
    StableOptionPicker(
        field = field,
        file = all[field],
        all = all,
        picks = card.picks,
        age = ImageSanitiser.ageOf(card.age),
        relationshipKind = card.relationshipKind,
        prose = SuggestFields.value(card, field),
        latestPicks = { latest().picks },
        onPicksChange = { next -> previewGate.mutate(); onCard(latest().copy(picks = next)) },
        frequency = card.interestFrequency,
        onFrequencyChange = { next -> previewGate.mutate(); onCard(latest().copy(interestFrequency = next)) },
        preferNotToSay = card.preferNotToSay,
        onPreferNotToSay = { next -> previewGate.mutate(); onCard(latest().copy(preferNotToSay = next)) },
        ownNotes = Facts.notes(latest(), field, all),
        conflicts = fieldConflicts,
        onKeepConflict = { c ->
            val key = Facts.conflictKey(c)
            appContext?.let { ConflictLedger.keep(it.store, key) }
            keptConflicts = keptConflicts + key
        },
        onArchiveNote = { note -> previewGate.mutate(); onCard(Facts.archiveNote(latest(), field, note)) },
        onEditNote = { old, new -> previewGate.mutate(); onCard(Facts.replaceNote(latest(), field, old, new)) },
        onUseMyWords = { source -> if (source.contains(":pick:")) { previewGate.mutate(); onCard(Facts.removePick(latest(), field, source.substringAfter(":pick:"))) } },
        linkedEventsFor = { id ->
            val realId = if (id.contains(":pick:")) id.substringAfter(":pick:") else id
            val events = runCatching { appContext?.engine?.shaping?.linkedTo(realId) }.getOrNull().orEmpty()
            events.map { ev -> ev.id to (ev.title.ifBlank { ev.whatHappened.ifBlank { "Past event" } }) }
        },
        onRemoveLinkedEvent = { eventId -> runCatching { appContext?.engine?.evolution?.deleteShapingEvent(eventId) } },
        onClear = {
            keptOwnWords = false
            previewGate.mutate()
            val cur = latest()
            onCard(cur.copy(picks = cur.picks + (field to emptyList())))
        },
        onWriteFromPicks = writeDraft,
    )
    previewMessage?.let { Note(it) }
    preview?.let { draft ->
        val now = latest()
        val stale = previewStale || SuggestFields.value(now, field) != previewBase ||
            now.picks[field].orEmpty() != previewPicks
        Card(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
            Column(Modifier.padding(12.dp)) {
                Text("Draft for ${field}", style = MaterialTheme.typography.labelLarge)
                val editing = editingDraft
                if (editing == null) {
                    Text(draft)
                } else {
                    OutlinedTextField(value = editing, onValueChange = { editingDraft = it },
                        modifier = Modifier.fillMaxWidth(), label = { Text("Edit the draft") })
                }
                if (stale) {
                    Note("The field or picks changed since this draft was made; it is kept here as a readable preview but won't overwrite what's there. Refresh the draft, copy it, or discard this one.")
                }
                val omitted = all[field]?.let { OptionFit.omittedPicks(it, previewPicks, draft) }.orEmpty()
                if (omitted.isNotEmpty()) {
                    Note("A short summary can leave saved details out. Still kept for replies: " +
                        omitted.joinToString(", ") { it.label } + ".")
                }
                Row {
                    TextButton(
                        onClick = {
                            if (!stale) {
                                // Round 4, A5a: store the accepted draft's source IDs and meaning revision.
                                onCard(Facts.acceptDraft(latest(), field, draft, previewPicks, all))
                                preview = null
                                previewStale = false
                                editingDraft = null
                            }
                        },
                        enabled = !stale,
                    ) { Text("Use") }
                    TextButton(
                        onClick = { editingDraft = editing ?: draft },
                        enabled = !stale,
                    ) { Text("Edit") }
                    TextButton(onClick = { preview = null; previewStale = false; editingDraft = null }) { Text("Discard") }
                    TextButton(onClick = {
                        clipboard.setText(AnnotatedString(draft))
                    }) { Text("Copy") }
                    if (stale) {
                        TextButton(onClick = { scope.launch { writeDraft() } }) { Text("Refresh draft") }
                    }
                }
                if (editing != null) {
                    Row {
                        TextButton(
                            onClick = {
                                if (!stale) {
                                    onCard(Facts.acceptDraft(latest(), field, editing, previewPicks, all, edited = true))
                                    preview = null
                                    editingDraft = null
                                }
                            },
                            enabled = !stale,
                        ) { Text("Use edited draft") }
                        TextButton(onClick = { editingDraft = null }) { Text("Cancel edit") }
                        TextButton(onClick = {
                            onCard(Facts.keepAsOwnWords(latest(), field))
                            preview = null
                            editingDraft = null
                        }) { Text("Keep as my words") }
                    }
                }
            }
        }
    }
    // Round 4, A5a: an accepted draft states its source link, omitted selections, and what happens if its
    // choices changed since (stale generated text stays in history, never used as an active fact).
    if (preview == null) {
        val state = Facts.draftState(card, field, all)
        if (state == DraftState.CURRENT) {
            val stored = card.fieldDrafts[field]
            Note("Drafted from these choices. Edit it, or keep it as your own words.")
            val omitted = all[field]?.let { OptionFit.omittedPicks(it, stored?.sourceIds.orEmpty(), SuggestFields.value(card, field)) }.orEmpty()
            if (omitted.isNotEmpty()) {
                Note("Omitted selections, still kept: " + omitted.joinToString(", ") { it.label } + ".")
            }
            Row {
                TextButton(onClick = { onCard(Facts.keepAsOwnWords(latest(), field)) }) { Text("Keep as my words") }
            }
        } else if (state == DraftState.STALE) {
            Note("These words were drafted from choices that have since changed. The old text is kept separately as a generated draft, not as your own words and not as an active fact, until you write a new draft or keep it as your own words.")
            Facts.generatedDraft(card, field, all)?.let { old ->
                Note("Old generated draft (not used as a fact): \u201c" + old.replace(Regex("\\s+"), " ").take(160) + "\u201d")
            }
            Row {
                TextButton(onClick = { scope.launch { writeDraft() } }) { Text("Update draft") }
                TextButton(onClick = { onCard(Facts.keepAsOwnWords(latest(), field)) }) { Text("Edit as my words") }
            }
        }
    }
    if (keptOwnWords) Note("Your own words are still there; the draft wasn't used.")
    // Round 4, A8: returned or local supplemental details are stand-alone editable lines under this topic.
    if (field in com.companionapp.core.LinkV2.ADD_TOPICS) AdditionalDetails(field, card, onCard)
}
