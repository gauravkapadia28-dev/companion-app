package com.companionapp.ui

import android.Manifest
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.companionapp.Backup
import com.companionapp.CompanionApp
import com.companionapp.Notifier
import com.companionapp.OutreachAlarm
import com.companionapp.core.CapReachedException
import com.companionapp.core.CardImport
import com.companionapp.core.CharacterCard
import com.companionapp.core.Creation
import com.companionapp.core.DraftWriter
import com.companionapp.core.Entry
import com.companionapp.core.Facts
import com.companionapp.core.FirstRun
import com.companionapp.core.ProfileLimits
import com.companionapp.core.SuggestFields
import com.companionapp.core.fillRest
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

/**
 * Creating someone: Welcome offers creating, importing a card or restoring a backup, and a saved draft leads
 * with Continue setup. Creation opens one topic at a time in the order [Creation] keeps, in any state of
 * completion. Start chatting is one atomic save that only needs a name and goes straight to the chat.
 */
@Composable
fun FirstRunScreen(app: CompanionApp, onDone: () -> Unit, onHelp: () -> Unit = {}) {
    val scope = rememberCoroutineScope()
    val initialDraft = remember { FirstRun.readDraft(app.store) }
    if (remember { app.engine.hasCharacter() }) {
        LaunchedEffect(Unit) { onDone() }
        return
    }
    var draftReading by remember { mutableStateOf(initialDraft) }
    var state by remember { mutableStateOf(initialDraft.state) }
    // Only the open page is kept here; the durable draft holds the topic, its way back and the card.
    var mode by rememberSaveable {
        mutableStateOf(if (initialDraft.real && Creation.topic(initialDraft.state) != null) CreateMode else WelcomeMode)
    }
    var finishing by remember { mutableStateOf(false) }
    var notice by remember { mutableStateOf<String?>(null) }
    var importPreview by remember { mutableStateOf<CardImport.Preview?>(null) }
    var stagedRestore by remember { mutableStateOf<Backup.StagedRestore?>(null) }
    var confirmCreate by remember { mutableStateOf(false) }
    var unsaved by remember { mutableStateOf(false) }
    var askName by remember { mutableIntStateOf(0) }
    val pages = rememberSaveableStateHolder()
    var tagPreview by remember { mutableStateOf<List<String>>(emptyList()) }
    // Round 4, A2: one ordered writer off the UI thread; typing coalesces for at most 250 ms.
    val writer = remember { DraftWriter<FirstRun.State>({ s -> FirstRun.write(app.store, s) }) }
    DisposableEffect(Unit) { onDispose { writer.flush() } }

    fun flushDraft(): Boolean {
        writer.flush()
        unsaved = writer.lastError != null
        return !unsaved
    }
    fun update(new: FirstRun.State) {
        if (finishing) return
        val typing = state.step == new.step && state.tagLedger == new.tagLedger && textOnlyChange(state.card, new.card)
        state = new
        writer.submit(new, typing)
        // Optimistic reading for the UI only; durability is confirmed by flush before navigation/Save/background.
        draftReading = FirstRun.DraftReading(new, present = true, corrupt = false, real = FirstRun.isRealDraft(new))
    }
    fun setCard(card: CharacterCard) = update(state.copy(card = card))
    /** Moves within creation, or to Welcome when [next] is null, keeping the draft. */
    fun go(next: FirstRun.State?) {
        notice = null
        askName = 0
        tagPreview = emptyList()
        if (next != null) update(next)
        flushDraft()
        mode = if (next == null) WelcomeMode else CreateMode
    }
    fun begin(card: CharacterCard = FirstRun.State().card) {
        state = Creation.start(card)
        writer.submit(state, typing = false)
        flushDraft()
        draftReading = FirstRun.DraftReading(state, present = true, corrupt = false, real = FirstRun.isRealDraft(state))
        notice = null
        mode = CreateMode
    }
    fun finishCharacter() {
        if (finishing) return
        val card = state.card.copy(name = state.card.name.trim())
        if (card.name.isEmpty()) {
            val asked = askName
            go(Creation.askForName(state))
            notice = "Add a name to start chatting."
            askName = asked + 1
            return
        }
        ProfileLimits.over(card)?.let { over ->
            if (Creation.atTopics(state) || Creation.topic(state) !in over.topics) go(Creation.openTopic(state, over.topics.first()))
            notice = over.message
            return
        }
        if (!flushDraft()) return
        finishing = true
        notice = null
        val ok = try {
            // Round 4, A3: the accepted save writes the typed week (materializing a legacy preview once) in
            // the same transaction that retires the draft.
            FirstRun.finish(app.store, { draft ->
                app.engine.saveCharacter(com.companionapp.core.WeekLegacy.prepareForSave(
                    draft, app.behaviour.weekContent, app.behaviour.options)) && run {
                    // Round 4, A-D1 (D10): tag provenance committed with the card, so a later removal can
                    // restore and a different-person import clears it with the rest of the old state.
                    com.companionapp.core.TagEffects.write(app.store, state.tagLedger)
                    true
                }
            }, card)
        } catch (_: Exception) {
            false
        }
        if (!ok) {
            finishing = false
            notice = "Couldn't save your companion. Your draft is still here; try Start chatting again."
            return
        }
        // Start chatting opens the chat directly: no life drafting, greeting or phone setup runs here.
        onDone()
    }

    val importPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) scope.launch {
            notice = null
            runCatching { Backup.readCard(app, uri) }
                .onSuccess { importPreview = it }
                .onFailure { notice = "Couldn't read that card: ${it.message}" }
        }
    }
    val restorePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) scope.launch {
            notice = "Checking the backup\u2026"
            runCatching { Backup.stage(app, uri) }
                .onSuccess { stagedRestore = it; notice = null }
                .onFailure { notice = "Couldn't restore: ${it.message}"; Backup.cancelStaged(app) }
        }
    }

    BackHandler(enabled = mode != WelcomeMode) { if (!finishing) go(Creation.back(state)) }
    if (mode == WelcomeMode) {
        WelcomeStep(
            draft = draftReading.state.takeIf { draftReading.real && !draftReading.corrupt },
            corruptDraft = draftReading.corrupt, notice = notice,
            unsaved = unsaved, onRetrySave = { flushDraft() },
            onContinue = {
                state = draftReading.state
                go(Creation.resume(state))
            },
            onCreate = { if (draftReading.real || draftReading.corrupt) confirmCreate = true else begin() },
            onReadAgain = {
                draftReading = FirstRun.readDraft(app.store)
                if (!draftReading.corrupt) state = draftReading.state
            },
            onImport = { importPicker.launch(arrayOf("application/json", "text/plain", "application/octet-stream")) },
            onRestore = { restorePicker.launch(arrayOf("application/zip", "application/octet-stream")) },
            onHelp = onHelp,
        )
    } else {
        val topic = if (Creation.atTopics(state)) null else Creation.topic(Creation.resume(state))
        val sideTrip = Creation.onSideTrip(state)
        pages.SaveableStateProvider(topic?.name ?: Creation.TOPICS) {
            CreationPage(
                title = topic?.title ?: "Edit details",
                notice = notice, unsaved = unsaved, finishing = finishing,
                onRetrySave = { flushDraft() }, onStart = ::finishCharacter,
                onBack = { go(Creation.back(state)) },
                skipSpoken = topic?.let { if (sideTrip) "Skip ${it.title} and go back" else "Skip ${it.title}" },
                nextLabel = topic?.let {
                    if (sideTrip) "Done"
                    else Creation.next(state).let { n -> "Next \u00b7 " + if (Creation.atTopics(n)) "More about them" else Creation.topic(n)?.title.orEmpty() }
                },
                onNext = { go(Creation.next(state)) }, onHelp = onHelp,
            ) {
                if (topic == null) {
                    Note("Open any topic in any order, or none. What you write is kept on this phone as you go.")
                    val first = "Start here" to Creation.GUIDED
                    val more = "If you like" to Creation.OPTIONAL
                    TopicList(if (sideTrip) listOf(first, more) else listOf(more, first)) { go(Creation.openTopic(state, it)) }
                } else {
                    val card = state.card
                    val options = app.behaviour.options
                    val conflicts = remember(card, options) { Facts.contradictions(card, options) }
                    val nameFocus = remember { FocusRequester() }
                    LaunchedEffect(askName) { if (askName > 0 && topic == Entry.Topic.BASICS) nameFocus.requestFocus() }
                    if (topic == Entry.Topic.BASICS) Note("Start with any of these. Only a name is needed to chat.")
                    if (topic == Entry.Topic.LIFE_SO_FAR) FillTheRest(app, card, ::setCard)
                    TopicContent(
                        app, topic, card, onCard = { new ->
                            if (new.name.isNotBlank()) notice = null
                            setCard(new)
                        },
                        onTags = { change ->
                            val vocab = app.engine.tagVocab
                            val before = vocab.parse(state.card.tags)
                            val tags = change(state.card.tags)
                            val after = vocab.parse(tags)
                            val plan = FirstRun.planTags(app.engine, state.card, state.card.copy(tags = tags),
                                added = after.filter { t -> before.none { it.equals(t, true) } },
                                removed = before.filter { t -> after.none { it.equals(t, true) } }, ledger = state.tagLedger)
                            update(state.copy(card = plan.card, tagLedger = plan.ledger))
                            tagPreview = plan.effectLines + listOfNotNull(plan.note.takeIf { it.isNotBlank() })
                        },
                        conflicts = conflicts, tagPreview = tagPreview, nameFocus = nameFocus,
                    )
                    SummaryRow("Edit details", "Choose any topic", onClick = { go(Creation.openTopics(state)) })
                }
            }
        }
    }

    confirmCreate.takeIf { it }?.let {
        NewCompanionConfirmDialog(draftName = draftReading.state.card.name.trim(),
            onCancel = { confirmCreate = false },
            onConfirm = {
                confirmCreate = false
                begin()
            })
    }
    importPreview?.let { p ->
        ImportPreviewDialog(preview = p, hasDraft = draftReading.real || draftReading.corrupt,
            draftName = draftReading.state.card.name.trim(),
            onDismiss = { importPreview = null },
            onOpen = { ok ->
                importPreview = null
                // The preview is the explicit replacement point; only a usable card reaches here.
                begin(checkNotNull(ok.card))
            })
    }
    stagedRestore?.let { s ->
        RestoreConfirmDialog(staged = s,
            onCancel = { stagedRestore = null; Backup.cancelStaged(app) },
            onConfirm = { st ->
                stagedRestore = null
                notice = "Restoring\u2026"
                scope.launch { runCatching { Backup.commit(app, st) }.onFailure { notice = "Couldn't restore: ${it.message}" } }
            })
    }
}

private const val WelcomeMode = "welcome"
private const val CreateMode = "create"

/** True when the only change is typing in one free-text field, so persistence can coalesce it. */
private fun textOnlyChange(a: CharacterCard, b: CharacterCard): Boolean {
    if (a == b) return false
    val changed = listOf(
        a.name != b.name, a.age != b.age, a.pronouns != b.pronouns, a.userName != b.userName, a.city != b.city,
        a.work != b.work, a.home != b.home, a.family != b.family, a.friends != b.friends, a.personality != b.personality,
        a.values != b.values, a.interests != b.interests, a.biography != b.biography, a.appearance != b.appearance,
        a.samples != b.samples, a.relationship != b.relationship, a.meeting != b.meeting, a.neverWords != b.neverWords, a.neverDo != b.neverDo,
    ).count { it }
    if (changed != 1) return false
    val merged = a.copy(
        name = b.name, age = b.age, pronouns = b.pronouns, userName = b.userName, city = b.city, work = b.work,
        home = b.home, family = b.family, friends = b.friends, personality = b.personality, values = b.values,
        interests = b.interests, biography = b.biography, appearance = b.appearance, samples = b.samples,
        neverWords = b.neverWords, neverDo = b.neverDo, relationship = b.relationship, meeting = b.meeting,
    )
    return merged == b
}

/** Says the draft isn't on the phone yet, with Retry; the words stay on screen either way. */
@Composable
private fun UnsavedNote(onRetry: () -> Unit) {
    Column(Modifier.semantics { liveRegion = LiveRegionMode.Polite }) {
        Note("Couldn\u2019t save your changes on this phone. Your words are still here; closing the app now would lose what you wrote since the last save.")
        TextButton(onClick = onRetry) { Text("Retry") }
    }
}

/** One page of creation: Back, the title and Skip on top, the topic, then Start chatting and the way on. */
@Composable
private fun CreationPage(
    title: String, notice: String?, unsaved: Boolean, finishing: Boolean, onRetrySave: () -> Unit, onStart: () -> Unit,
    onBack: () -> Unit, skipSpoken: String?, nextLabel: String?, onNext: () -> Unit, onHelp: () -> Unit, content: @Composable ColumnScope.() -> Unit,
) {
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            TextButton(enabled = !finishing, onClick = onBack) { Text("Back") }
            Text(title, style = MaterialTheme.typography.titleLarge,
                modifier = Modifier.weight(1f).padding(start = 8.dp).semantics { heading() })
            if (skipSpoken != null) TextButton(enabled = !finishing, onClick = onNext,
                modifier = Modifier.semantics { contentDescription = skipSpoken }) { Text("Skip") }
        }
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = 24.dp)) {
            if (unsaved) UnsavedNote(onRetrySave)
            notice?.let { Column(Modifier.semantics { liveRegion = LiveRegionMode.Polite }) { Note(it) } }
            content()
            TextButton(onClick = onHelp) { Text("Help") }
        }
        Column(Modifier.padding(horizontal = 16.dp, vertical = 6.dp)) {
            ChipGroup {
                Button(enabled = !finishing, onClick = onStart) { Text(if (finishing) "Saving\u2026" else "Start chatting") }
                if (nextLabel != null) TextButton(enabled = !finishing, onClick = onNext) { Text(nextLabel) }
            }
        }
    }
}

@Composable
private fun WelcomeStep(
    draft: FirstRun.State?, corruptDraft: Boolean, notice: String?, unsaved: Boolean, onRetrySave: () -> Unit,
    onContinue: () -> Unit, onReadAgain: () -> Unit, onCreate: () -> Unit, onImport: () -> Unit, onRestore: () -> Unit,
    onHelp: () -> Unit,
) {
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(24.dp)) {
        Text("Companion", style = MaterialTheme.typography.headlineMedium)
        Text("Text with someone who has a life of their own.", style = MaterialTheme.typography.bodyLarge,
            modifier = Modifier.padding(top = 8.dp, bottom = 12.dp))
        notice?.let { Note(it) }
        if (unsaved) UnsavedNote(onRetrySave)
        if (corruptDraft) {
            Note("A saved draft couldn't be read. It's still on this phone and stays until you replace it.")
            TextButton(onClick = onReadAgain) { Text("Try reading it again") }
        }
        if (draft != null) {
            val name = draft.card.name.trim()
            Button(onClick = onContinue, modifier = Modifier.fillMaxWidth()) {
                Text(if (name.isEmpty()) "Continue setup" else "Continue setting up $name")
            }
            Note("Opens the last topic with what you wrote.")
        }
        if (draft != null || corruptDraft) {
            OutlinedButton(onClick = onCreate, modifier = Modifier.fillMaxWidth()) { Text("Start over") }
        } else {
            Note("Start with just a name. Chat opens straight away; details can wait.")
            Button(onClick = onCreate, modifier = Modifier.fillMaxWidth()) { Text("Create someone") }
        }
        Text("Import character card (.json)", style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 12.dp))
        Note("Preview character details from a card before importing. A card doesn't restore chats.")
        OutlinedButton(onClick = onImport, modifier = Modifier.fillMaxWidth()) { Text("Import character card (.json)") }
        Text("Restore backup (.zip)", style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 12.dp))
        Note("Restore your chats and character together from a backup made on this phone. Review what will be replaced before confirming.")
        OutlinedButton(onClick = onRestore, modifier = Modifier.fillMaxWidth()) { Text("Restore backup (.zip)") }
        TextButton(onClick = onHelp) { Text("Help") }
    }
}

/** Drafts for the empty fields, only when asked; each one is accepted or skipped on its own. */
@Composable
private fun FillTheRest(app: CompanionApp, card: CharacterCard, onCard: (CharacterCard) -> Unit) {
    val engine = app.engine
    val latest by rememberUpdatedState(card)
    var restDrafts by remember { mutableStateOf<Map<String, String>>(emptyMap()) }
    var restBusy by remember { mutableStateOf(false) }
    var restNote by remember { mutableStateOf<String?>(null) }
    fun fillRest() {
        if (restBusy) return
        restBusy = true
        restNote = null
        app.scope.launch {
            val got = try {
                engine.fillRest(latest)
            } catch (e: CancellationException) {
                throw e
            } catch (e: CapReachedException) {
                restNote = "Today's cap of " + '$' + "%.2f".format(e.cap) + " is reached. It resets at midnight."
                emptyMap()
            } catch (e: com.companionapp.core.NoProviderException) {
                restNote = e.message
                emptyMap()
            } catch (_: Exception) {
                emptyMap()
            }
            restBusy = false
            if (got.isNotEmpty()) restDrafts = got
            else if (restNote == null) restNote = if (SuggestFields.empty(latest).isEmpty()) "Every field is filled in already." else "Couldn't draft the empty fields this time."
        }
    }
    TextButton(enabled = !restBusy, onClick = { fillRest() }) { Text(if (restBusy) "Filling\u2026" else "Fill the rest") }
    restNote?.let { Note(it) }
    if (restDrafts.isNotEmpty()) {
        RestDrafts(
            drafts = restDrafts,
            current = { field -> SuggestFields.value(latest, field) },
            onAccept = { field, text ->
                if (SuggestFields.value(latest, field).isBlank()) onCard(SuggestFields.apply(latest, field, text))
                restDrafts = restDrafts - field
            },
            onSkip = { field -> restDrafts = restDrafts - field },
            onClose = { restDrafts = emptyMap() },
        )
    }
}

/**
 * So they can text you first: only shown while Messages they start is on. The four phone setup steps,
 * with the notification permission asked here; Done and Skip for now both lead to the chat.
 */
@Composable
private fun PhoneFirstRunStep(app: CompanionApp, onBack: () -> Unit, onDone: () -> Unit) {
    val context = LocalContext.current
    val askNotify = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }
    LaunchedEffect(Unit) {
        if (Build.VERSION.SDK_INT >= 33 && !Notifier.canNotify(context)) askNotify.launch(Manifest.permission.POST_NOTIFICATIONS)
    }
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = onBack) { Text("Back") }
            Column(Modifier.weight(1f).padding(start = 8.dp)) {
                Text("So they can text you first", style = MaterialTheme.typography.titleLarge)
                Note("Optional, but this is what lets their messages arrive on time.")
            }
            Button(onClick = {
                app.store.put(KEY_PHONE_SETUP_DONE, "1")
                OutreachAlarm.schedule(app)
                onDone()
            }) { Text("Done") }
        }
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = 40.dp)) {
            PhoneSetupSteps(app)
            TextButton(onClick = onDone) { Text("Skip for now") }
            Note("Skip keeps a reminder at the top of the chat until it's set up.")
        }
    }
}
