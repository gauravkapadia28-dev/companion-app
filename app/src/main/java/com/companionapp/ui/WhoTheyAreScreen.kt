package com.companionapp.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.Card
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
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
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.companionapp.CompanionApp
import com.companionapp.core.CapReachedException
import com.companionapp.core.CharacterCard
import com.companionapp.core.CompanionEngine
import com.companionapp.core.Entry
import com.companionapp.core.Facts
import com.companionapp.core.FieldValue
import com.companionapp.core.HelpProfile
import com.companionapp.core.LinkState
import com.companionapp.core.ProfileEditSession
import com.companionapp.core.helpCatalogue
import com.companionapp.core.ProfileLimits
import com.companionapp.core.SuggestFields
import com.companionapp.core.TagLedger
import com.companionapp.core.fillRest
import com.companionapp.core.planTagPick
import com.companionapp.core.tagOffers
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

/** Round 4, A5a: what a failed consequence analysis can still show locally: known direct changes only. */
private data class LocalPreview(val edits: Map<String, String>, val lines: List<String>)

/** The labels Fill the rest and Check what this changes use for the fields a model can fill. */
internal val whoFieldLabels = mapOf(
    "name" to "Name", "age" to "Age", "gender" to "Gender", "pronouns" to "Pronouns", "relationship" to "Who they are to you",
    "relationshipKind" to "Talks to you like", "meeting" to "How you met",
    "userName" to "What they call you", "city" to "City", "work" to "Work & study", "personality" to "Personality",
    "values" to "Values", "interests" to "Interests", "biography" to "Bio", "home" to "Homes & city",
    "family" to "Family", "friends" to "Friends",
)

/** The words shown for one field in the conflict card, so saved and draft values can be compared. */
private fun whoFieldValue(card: CharacterCard, field: String): String = when (field) {
    "name" -> card.name; "age" -> card.age; "gender" -> card.gender; "pronouns" -> card.pronouns
    "relationship" -> card.relationship; "relationshipKind" -> card.relationshipKind
    "meeting" -> card.meeting; "userName" -> card.userName; "city" -> card.city
    "work" -> card.work; "personality" -> card.personality; "values" -> card.values
    "interests" -> card.interests; "biography" -> card.biography; "home" -> card.home
    "family" -> card.family; "friends" -> card.friends; "appearance" -> card.appearance
    "samples" -> card.samples; "neverWords" -> card.neverWords; "neverCallMe" -> card.neverCallMe
    "neverDo" -> card.neverDo; "tags" -> card.tags
    else -> ""
}.ifBlank { "(empty)" }

/**
 * Who they are: a list of topics that open one at a time, sharing one private draft and one Save. Back from a
 * topic keeps the draft; leaving the list asks. How they text and Routines have screens of their own. Fill the
 * rest sits in the overflow and offers each draft for Accept or Skip, applied only while its field is empty.
 * Save goes through Check what this changes when the edits have knock-on effects.
 */
@Composable
fun WhoTheyAreScreen(app: CompanionApp, onBack: () -> Unit, onCheck: () -> Unit, onHistory: () -> Unit,
                     onShaping: (() -> Unit)? = null, onHowTheyText: () -> Unit = {}, onRoutine: () -> Unit = {},
                     initialSearch: Boolean = false, initialTopic: String = "", onTopic: (String) -> Unit = {},
                     scrollOf: (String) -> Int = { 0 }, onScroll: (String, Int) -> Unit = { _, _ -> },
                     onHelp: () -> Unit = {}, onOpenGuide: () -> Unit = {}, onOpenKeys: () -> Unit = {}) {
    val version by app.store.changes.collectAsState()
    val engine = app.engine
    val saved = remember(version) { engine.character() }
    val profileBook = remember(version) { engine.life.records.profileBook() }
    val events = remember(version) { engine.shaping.all() }
    val cast = remember(profileBook) { com.companionapp.core.People.profileChoices(profileBook) }
    val history = remember(version) { engine.evolution.fieldHistoryAll() }
    val memories = remember(version) { app.store.memories() }
    val messages = LocalBottomMessages.current
    val context = LocalContext.current
    // Round 4, A-D1 (D8): one draft owner per person and visit; the draft card is persisted privately and
    // restored after rotation or a child editor, while saved-state bundles carry compact navigation only.
    val personKey = remember { runCatching { LinkState.person(app.store) }.getOrNull().orEmpty().ifBlank { "local" } }
    val helperReviews = remember(personKey) {
        com.companionapp.core.HelperReviews(app.store, personKey, engine::helpCatalogue, app.clock::now)
    }
    val helperPending = helperReviews.rows.size
    val session = remember(personKey) {
        ProfileEditSession(app.store, personKey, saved, app.clock::now, engine.evolution::dropEditReviews, helperReviews)
    }
    val restRequest = remember(personKey) { java.util.concurrent.atomic.AtomicLong(0) }
    DisposableEffect(personKey) {
        onDispose {
            restRequest.incrementAndGet()
            session.leave()
        }
    }
    var topicId by remember(personKey) { mutableStateOf(session.draft.topicId.ifBlank { initialTopic }) }
    val topic = Entry.Topic.of(topicId)
    fun openTopic(next: Entry.Topic?) {
        topicId = next?.name.orEmpty()
        session.openTopic(topicId)
        onTopic(topicId)
    }
    LaunchedEffect(personKey) { if (topicId != session.draft.topicId || topicId != initialTopic) openTopic(topic) }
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
    var acceptedTags by rememberSaveable(personKey) { mutableStateOf(listOf<String>()) }
    var pendingPortraitPath by rememberSaveable(personKey) { mutableStateOf<String?>(null) }
    val dirty = c != saved
    var saving by remember { mutableStateOf<String?>(null) }
    var overflow by remember { mutableStateOf(false) }
    var showHelper by remember { mutableStateOf(false) }
    var showPresets by remember { mutableStateOf(false) }
    var restDrafts by remember { mutableStateOf<Map<String, String>>(emptyMap()) }
    var restBusy by remember { mutableStateOf(false) }
    var restNote by remember { mutableStateOf<String?>(null) }
    var failedPreview by remember { mutableStateOf<LocalPreview?>(null) }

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
        ProfileLimits.over(c, openedCard)?.let { over ->
            if (topic !in over.topics) openTopic(over.topics.first())
            messages.show(over.message)
            return
        }
        val before = openedCard
        val ev = engine.evolution
        // Tag picks go through applyTagSets: the values they set and the hours they move ride with the save.
        val beforeTags = engine.tagVocab.parse(before.tags)
        val afterTags = engine.tagVocab.parse(c.tags)
        val approvedAdded = com.companionapp.core.TagOffers
            .accepted(c, acceptedTags.toSet(), engine.tagVocab)
            .filter { t -> beforeTags.none { it.equals(t, true) } }
        val removed = beforeTags.filter { t -> afterTags.none { it.equals(t, true) } }
        val ledgerBefore = tagLedger
        val plan = engine.planTagPick(before, c, approvedAdded, removed, tagLedger)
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
                else -> {
                    pendingPortraitPath?.let {
                        engine.companionImages.add(it)
                        pendingPortraitPath = null
                    }
                    onCheck()
                }
            }
        }
    }

    // Keep one editing session under search. Only the passage and its target field
    // alternate, so returning never pops the editor or creates another draft owner.
    val searches = rememberSaveableStateHolder()
    var searchOrigin by rememberSaveable(personKey) { mutableStateOf("") }
    var searching by rememberSaveable(personKey) { mutableStateOf(initialSearch) }
    var unfiled by rememberSaveable(personKey) { mutableStateOf(false) }
    var target by rememberSaveable(personKey) { mutableStateOf("") }
    var detail by remember(personKey) { mutableStateOf(session.draft.detail) }
    val focus = remember(target) { FieldFocus(target) {} }
    if (searching && target.isEmpty()) {
        fun closeSearch() {
            searches.removeState("profile")
            searching = false
            if (topicId != searchOrigin) openTopic(Entry.Topic.of(searchOrigin))
        }
        BackHandler { closeSearch() }
        searches.SaveableStateProvider("profile") {
            ProfileSearchScreen(c, cast, profileBook = profileBook, events = events,
                onBack = ::closeSearch, onEdit = ::setCard, initialUnfiled = unfiled,
                nextEntryId = { com.companionapp.core.ProfileDetails.nextEntryId(app.store, c) }, onGoTo = { field ->
                com.companionapp.core.EditorFields.topicFor(field)?.let {
                    target = field
                    openTopic(it)
                }
            })
        }
        return
    }
    fun leaveTopic() {
        target = ""
        openTopic(null)
    }
    Box(Modifier.fillMaxSize()) {
    FormScreen(
        title = topic?.title ?: "Who they are",
        onBack = if (topic != null) (::leaveTopic) else onBack,
        dirty = dirty,
        askBeforeLeaving = dirty && topic == null,
        onDiscard = {
            if (session.retire(engine.character())) {
                restDrafts = emptyMap()
                failedPreview = null
                pendingPortraitPath?.let { com.companionapp.Images.delete(context, it) }
                pendingPortraitPath = null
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
            TextButton(onClick = onHelp) { Text("Help") }
            Box {
                IconButton(onClick = { overflow = true }) { Icon(Icons.Default.MoreVert, contentDescription = "More") }
                DropdownMenu(expanded = overflow, onDismissRequest = { overflow = false }) {
                    DropdownMenuItem(
                        text = { Text(if (restBusy) "Filling the rest…" else "Fill the rest") },
                        enabled = !restBusy && SuggestFields.empty(c).isNotEmpty(),
                        onClick = { overflow = false; fillRest() },
                    )
                    DropdownMenuItem(text = { Text("Start from an example") },
                        onClick = { overflow = false; showPresets = true })
                    DropdownMenuItem(text = { Text("Ask helper") },
                        onClick = { overflow = false; showHelper = true })
                }
            }
        },
    ) {
        BackHandler(enabled = topic != null) { leaveTopic() }
        key(topicId) {
        val scroll = rememberScrollState(initial = scrollOf(topicId))
        LaunchedEffect(scroll.value) { onScroll(topicId, scroll.value) }
        CompositionLocalProvider(LocalFormScroll provides scroll, LocalFieldFocus provides focus,
            LocalDetailHost provides DetailHost(detail) {
                session.editDetail(it)
                detail = it
            }) {
        saving?.let { Note(it) }
        restNote?.let { Note(it) }
        if (c.name.isBlank()) Note("Save is disabled until they have a name.")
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
                        restoreConflict.sorted().forEach { field ->
                            val label = whoFieldLabels[field] ?: field
                            Note("• $label — Saved: ${whoFieldValue(saved, field)} · Draft: ${whoFieldValue(c, field)}")
                        }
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
            if (LocalEditorProbe.current?.fields(app, { c }, ::setCard) == true) return@Column
            ProfileDetailDialog(c, cast, events) { edit ->
                session.finishDetail(edit, cast).also { finished ->
                    if (finished) {
                        detail = null
                        showDraft()
                    }
                }
            }
            ProfileDetailActions(c, onEdit = ::setCard, topic = topic,
                nextFieldId = { com.companionapp.core.ProfileDetails.nextFieldId(app.store, c) },
                onSearch = {
                    if (!searching) searchOrigin = topicId
                    target = ""
                    unfiled = it
                    searching = true
                })
            if (topic == null) {
                TopicList(listOf("" to Entry.Topic.entries)) { t ->
                    when (t) {
                        Entry.Topic.HOW_THEY_TEXT -> onHowTheyText()
                        Entry.Topic.ROUTINE -> onRoutine()
                        else -> openTopic(t)
                    }
                }
            } else {
                val options = app.behaviour.options
                val conflicts = remember(c, options, app.behaviour.optionRules) {
                    Facts.contradictions(c, options, crossRules = app.behaviour.optionRules)
                }
                TopicContent(
                    app, topic, c, onCard = { setCard(it) },
                    onTags = { change -> setCard(currentCard.copy(tags = change(currentCard.tags))) },
                    conflicts = conflicts, history = history, onShaping = onShaping, onRoutine = onRoutine,
                    tagPreview = if (topic == Entry.Topic.PERSONALITY)
                        tagPreview(engine, openedCard, c, tagLedger, acceptedTags.toSet()) else emptyList(),
                    tagOffers = engine.tagOffers(c, acceptedTags.toSet(), tagLedger),
                    onAcceptTagOffer = { tag -> acceptedTags = (acceptedTags + tag).distinct() },
                )
            }
        }
        }
        }
    }
    HelperFab(
        onClick = { showHelper = true },
        modifier = Modifier.align(Alignment.BottomEnd).padding(end = 16.dp, bottom = 88.dp),
        badgeCount = helperPending,
    )
    }
    if (showHelper) {
        HelperSheet(
            app = app,
            reviews = helperReviews,
            profile = { HelpProfile(currentCard) },
            currentTopic = topic,
            memories = memories,
            onAccept = { ids -> session.acceptHelp(ids).also { showDraft() } },
            onOpenGuide = onOpenGuide,
            onOpenKeys = onOpenKeys,
            onDismiss = { showHelper = false },
        )
    }
    if (showPresets) {
        PresetPickerDialog(app,
            onDismiss = { showPresets = false },
            onSelect = { presetCard, keptPortraitPath ->
                showPresets = false
                if (keptPortraitPath != null) {
                    pendingPortraitPath?.takeIf { it != keptPortraitPath }?.let {
                        com.companionapp.Images.delete(context, it)
                    }
                    pendingPortraitPath = keptPortraitPath
                } else {
                    pendingPortraitPath?.let { com.companionapp.Images.delete(context, it) }
                    pendingPortraitPath = null
                }
                setCard(currentCard.copy(
                    name = presetCard.name,
                    age = presetCard.age,
                    pronouns = presetCard.pronouns,
                    gender = presetCard.gender,
                    heightCm = presetCard.heightCm,
                    appearance = presetCard.appearance,
                    relationship = presetCard.relationship,
                    relationshipKind = presetCard.relationshipKind,
                    meeting = presetCard.meeting,
                    userName = presetCard.userName,
                    city = presetCard.city,
                    work = presetCard.work,
                    home = presetCard.home,
                    family = presetCard.family,
                    friends = presetCard.friends,
                    personality = presetCard.personality,
                    values = presetCard.values,
                    interests = presetCard.interests,
                    biography = presetCard.biography,
                    tags = presetCard.tags,
                    voice = presetCard.voice,
                    samples = presetCard.samples,
                    schedule = presetCard.schedule,
                ))
            })
    }
}

@Composable
internal fun RestDrafts(drafts: Map<String, String>, current: (String) -> String,
                       onAccept: (String, String) -> Unit, onSkip: (String) -> Unit, onClose: () -> Unit) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(top = 8.dp)) {
        Section("Fill the rest")
        Note("Accept a draft to put it in its field, or Skip it. A draft only lands if its field is still empty when you accept it. Save commits the current form or choices; before Save, they remain a draft on this phone.")
        drafts.forEach { (field, text) ->
            val filled = current(field).isNotBlank()
            Card(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
                Column(Modifier.padding(12.dp)) {
                    Text(whoFieldLabels[field] ?: field, style = MaterialTheme.typography.labelLarge)
                    Text(text)
                    if (filled) Note("This field has been filled since; this draft won't overwrite what's there.")
                    Row {
                        TextButton(enabled = !filled, onClick = { onAccept(field, text) }) {
                            Text(if (filled) "Already filled" else "Accept")
                        }
                        TextButton(onClick = { onSkip(field) }) { Text("Skip") }
                    }
                }
            }
        }
        TextButton(onClick = onClose) { Text("Close") }
    }
}

/** What saving the tags picked or removed here will change besides the tags. */
private fun tagPreview(engine: CompanionEngine, saved: CharacterCard, card: CharacterCard, ledger: TagLedger,
                       acceptedTags: Set<String>): List<String> {
    val before = engine.tagVocab.parse(saved.tags)
    val after = engine.tagVocab.parse(card.tags)
    val approvedAdded = com.companionapp.core.TagOffers
        .accepted(card, acceptedTags, engine.tagVocab)
        .filter { t -> before.none { it.equals(t, true) } }
    val removed = before.filter { t -> after.none { it.equals(t, true) } }
    if (approvedAdded.isEmpty() && removed.isEmpty()) return emptyList()
    val plan = engine.planTagPick(saved, card, approvedAdded, removed, ledger)
    return plan.effectLines + listOfNotNull(plan.note.takeIf { it.isNotBlank() })
}
