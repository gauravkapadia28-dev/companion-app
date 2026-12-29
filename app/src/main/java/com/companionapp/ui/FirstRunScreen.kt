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
import androidx.compose.material3.Card
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.companionapp.Backup
import com.companionapp.CompanionApp
import com.companionapp.Notifier
import com.companionapp.OutreachAlarm
import com.companionapp.core.CapReachedException
import com.companionapp.core.CardImport
import com.companionapp.core.CharacterCard
import com.companionapp.core.DraftWriter
import com.companionapp.core.EditorFields
import com.companionapp.core.Entry
import com.companionapp.core.FirstRun
import com.companionapp.core.KeyCheckText
import com.companionapp.core.KeyPromotion
import com.companionapp.core.TagLedger
import com.companionapp.core.PictureSettings
import com.companionapp.core.SuggestFields
import com.companionapp.core.WorkHoursCopy
import com.companionapp.core.fillRest
import com.companionapp.core.optionSeeds
import com.companionapp.core.suggestField
import com.companionapp.core.writeFromPicks
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

/**
 * First run (Round 4, A1; B04): Welcome offers create or skip, import a card or restore a backup, and a
 * saved draft leads with Continue. Character needs only a name, and only to start chatting. Next and Skip
 * follow a guided path, Edit details opens any topic, and reopening the app returns to the screen in use.
 * Finishing is one atomic save, never launches life drafting on its own, and returns straight to the chat.
 */
@Composable
fun FirstRunScreen(app: CompanionApp, onDone: () -> Unit) {
    val scope = rememberCoroutineScope()
    val initialDraft = remember { FirstRun.readDraft(app.store) }
    if (remember { app.engine.hasCharacter() }) {
        LaunchedEffect(Unit) { onDone() }
        return
    }
    var draftReading by remember { mutableStateOf(initialDraft) }
    var state by remember { mutableStateOf(if (initialDraft.real && !initialDraft.corrupt) initialDraft.state else FirstRun.State()) }
    // Round 4, A-D1 (D8) and B04: the open screen survives rotation as compact saved-state strings, and the
    // durable first-run draft holds it too, so reopening the app goes straight back to it.
    val resumable = initialDraft.real && !initialDraft.corrupt && FirstRun.hasContent(initialDraft.state)
    val initialPlace = remember { FirstRun.place(initialDraft.state) }
    var welcome by rememberSaveable { mutableStateOf(!resumable) }
    var screen by rememberSaveable {
        mutableStateOf(if (resumable) initialPlace.screen else FirstRun.SCREEN_CHARACTER)
    }
    // On Character, a topic here is the one to go back to once the missing name is in.
    var topicName by rememberSaveable { mutableStateOf(if (resumable) initialPlace.topic?.name.orEmpty() else "") }
    var returnTo by rememberSaveable { mutableStateOf(if (resumable) initialPlace.returnTo else "") }
    val topic = Entry.Topic.entries.firstOrNull { it.name == topicName }
    var wantName by remember { mutableStateOf(false) }
    var guide by rememberSaveable { mutableStateOf(false) }
    val nameFocus = remember { FocusRequester() }
    val screens = rememberSaveableStateHolder()
    var unfiled by rememberSaveable { mutableStateOf(false) }
    var finishing by remember { mutableStateOf(false) }
    var notice by remember { mutableStateOf<String?>(null) }
    var importPreview by remember { mutableStateOf<CardImport.Preview?>(null) }
    var stagedRestore by remember { mutableStateOf<Backup.StagedRestore?>(null) }
    var confirmCreate by remember { mutableStateOf(false) }
    var tagPreview by remember { mutableStateOf<List<String>>(emptyList()) }
    // Round 4, A2: one ordered writer off the UI thread; typing coalesces for at most 250 ms.
    val writer = remember { DraftWriter<FirstRun.State>({ s -> FirstRun.write(app.store, s) }) }
    val lifecycle = androidx.lifecycle.compose.LocalLifecycleOwner.current.lifecycle
    DisposableEffect(lifecycle) {
        val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
            if (event == androidx.lifecycle.Lifecycle.Event.ON_STOP) writer.flush()
        }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }
    DisposableEffect(writer) { onDispose { writer.close() } }

    fun flushDraft(): Boolean {
        writer.flush()
        val error = writer.lastError
        if (error != null) {
            notice = "Couldn't save the draft: ${error.message ?: "unknown error"}. Your words are still on screen; try again."
            return false
        }
        return true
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
    val fieldFocus = remember {
        FieldFocus(if (resumable) initialDraft.state.field else "") { id ->
            if (!finishing && state.field != id && !draftReading.corrupt) {
                // Focus precedes the first keystroke. Keep it for the first edit without
                // creating a durable draft merely because an empty field was tapped.
                val focused = state.copy(field = id)
                if (draftReading.present || FirstRun.hasContent(state)) update(focused)
                else state = focused
            }
        }
    }
    /** Opens a creation screen. Only a draft that exists or holds something is written. */
    fun go(to: String, t: Entry.Topic? = null, from: String = "") {
        screen = to
        topicName = t?.name.orEmpty()
        returnTo = from
        tagPreview = emptyList()
        fieldFocus.expect("")
        state = state.copy(step = t?.legacyStep ?: FirstRun.STEP_BASICS, screen = to, topic = topicName,
            returnTo = from, field = "", topicId = "", trail = emptyList())
        if (!draftReading.corrupt && (draftReading.present || FirstRun.hasContent(state))) {
            writer.submit(state, typing = false)
            flushDraft()
            draftReading = FirstRun.DraftReading(state, present = true, corrupt = false, real = FirstRun.isRealDraft(state))
        }
    }
    fun startNew() {
        state = FirstRun.State(step = FirstRun.STEP_BASICS)
        notice = null
        welcome = false
        go(FirstRun.SCREEN_CHARACTER)
    }
    fun continueDraft() {
        val saved = draftReading.state
        val place = FirstRun.place(saved)
        state = saved
        screen = place.screen
        topicName = place.topic?.name.orEmpty()
        returnTo = place.returnTo
        fieldFocus.expect(saved.field)
        notice = null
        welcome = false
    }
    fun goBack() {
        notice = null
        val t = topic
        when (screen) {
            FirstRun.SCREEN_CHARACTER -> when {
                t != null -> go(FirstRun.SCREEN_TOPIC, t, returnTo)
                returnTo == FirstRun.SCREEN_TOPICS -> go(FirstRun.SCREEN_TOPICS)
                else -> { flushDraft(); welcome = true }
            }
            FirstRun.SCREEN_TOPICS -> go(FirstRun.SCREEN_CHARACTER)
            FirstRun.SCREEN_SEARCH -> {
                val origin = Entry.Topic.of(state.searchTopic)
                if (origin == null) go(FirstRun.SCREEN_TOPICS)
                else go(FirstRun.SCREEN_TOPIC, origin, state.searchReturn)
            }
            else -> when (returnTo) {
                // On the guided path Back retraces one topic at a time.
                ReturnGuided -> t?.let { EditorFields.guidedPrevious(it) }
                    ?.let { go(FirstRun.SCREEN_TOPIC, it, ReturnGuided) } ?: go(FirstRun.SCREEN_CHARACTER)
                FirstRun.SCREEN_CHARACTER -> go(FirstRun.SCREEN_CHARACTER)
                FirstRun.SCREEN_SEARCH -> go(FirstRun.SCREEN_SEARCH)
                else -> go(FirstRun.SCREEN_TOPICS)
            }
        }
    }
    /** Keeps what's written and moves on: along the guided path, or back where a side trip started. */
    fun skip() {
        notice = null
        val t = topic
        if (screen == FirstRun.SCREEN_CHARACTER) {
            when {
                t != null -> go(FirstRun.SCREEN_TOPIC, t, returnTo)
                returnTo == FirstRun.SCREEN_TOPICS -> go(FirstRun.SCREEN_TOPICS)
                else -> go(FirstRun.SCREEN_TOPIC, Entry.Topic.RELATIONSHIP, ReturnGuided)
            }
            return
        }
        when (returnTo) {
            ReturnGuided -> t?.let { EditorFields.guidedNext(it) }
                ?.let { go(FirstRun.SCREEN_TOPIC, it, ReturnGuided) } ?: go(FirstRun.SCREEN_TOPICS)
            FirstRun.SCREEN_CHARACTER -> go(FirstRun.SCREEN_CHARACTER)
            FirstRun.SCREEN_SEARCH -> go(FirstRun.SCREEN_SEARCH)
            else -> go(FirstRun.SCREEN_TOPICS)
        }
    }
    /** Search names a field; creation shows it on one topic. */
    fun openField(field: String) {
        val spot = when (field) {
            "name", "age", "gender", "pronouns", "city" -> Entry.Topic.BASICS
            "relationship", "userName", "meeting" -> Entry.Topic.RELATIONSHIP
            "work" -> Entry.Topic.WEEK
            "appearance" -> Entry.Topic.LOOKS
            "personality" -> Entry.Topic.PERSONALITY
            "values" -> Entry.Topic.VALUES
            "interests" -> Entry.Topic.INTERESTS
            "biography" -> Entry.Topic.LIFE_SO_FAR
            "home" -> Entry.Topic.HOME
            "family" -> Entry.Topic.FAMILY
            "friends" -> Entry.Topic.FRIENDS
            else -> null
        } ?: return
        go(FirstRun.SCREEN_TOPIC, spot, FirstRun.SCREEN_SEARCH)
        fieldFocus.expect(field)
    }
    fun finishCharacter() {
        if (finishing) return
        val card = state.card.copy(name = state.card.name.trim())
        if (card.name.isEmpty()) {
            when (screen) {
                // Name it on Character; Back or Skip then returns to where they were.
                FirstRun.SCREEN_TOPIC -> go(FirstRun.SCREEN_CHARACTER, topic, returnTo)
                FirstRun.SCREEN_TOPICS -> go(FirstRun.SCREEN_CHARACTER, from = FirstRun.SCREEN_TOPICS)
            }
            notice = "Add a name to start chatting."
            wantName = true
            return
        }
        com.companionapp.core.ProfileLimits.over(card)?.let { over ->
            if (topic !in over.topics) go(FirstRun.SCREEN_TOPIC, over.topics.first(), FirstRun.SCREEN_TOPICS)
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

    BackHandler(enabled = !welcome) { goBack() }
    val draftContent = draftReading.real && !draftReading.corrupt && FirstRun.hasContent(draftReading.state)
    if (welcome) {
        WelcomeStep(
            draft = draftReading.state.takeIf { draftContent },
            corruptDraft = draftReading.corrupt, notice = notice,
            onContinue = ::continueDraft,
            // Skip resumes a draft; an unreadable one is only replaced after asking.
            onSkip = {
                when {
                    draftReading.corrupt -> confirmCreate = true
                    draftContent -> continueDraft()
                    else -> startNew()
                }
            },
            onCreate = { if (draftReading.corrupt || draftContent) confirmCreate = true else startNew() },
            onRetry = { draftReading = FirstRun.readDraft(app.store) },
            onImport = { importPicker.launch(arrayOf("application/json", "text/plain", "application/octet-stream")) },
            onRestore = { restorePicker.launch(arrayOf("application/zip", "application/octet-stream")) },
        )
    } else {
        // Each screen keeps its own scroll position while the others are open.
        val actions: @Composable () -> Unit = {
            ProfileDetailActions(state.card, onEdit = ::setCard,
                nextFieldId = { com.companionapp.core.ProfileDetails.nextFieldId(app.store, state.card) },
                topic = topic.takeIf { screen == FirstRun.SCREEN_TOPIC },
                onSearch = {
                    notice = null
                    unfiled = it
                    screens.removeState("${FirstRun.SCREEN_SEARCH}:")
                    if (returnTo != FirstRun.SCREEN_SEARCH) {
                        state = state.copy(searchTopic = if (screen == FirstRun.SCREEN_TOPIC) topicName else "",
                            searchReturn = returnTo)
                    }
                    go(FirstRun.SCREEN_SEARCH)
                })
        }
        screens.SaveableStateProvider("$screen:$topicName") {
            CompositionLocalProvider(LocalFieldFocus provides fieldFocus,
                LocalDetailHost provides DetailHost(state.detail) { update(state.copy(detail = it)) },
                LocalStepHelp provides { guide = true }) {
                ProfileDetailDialog(state.card) { edit ->
                    if (state.detail != edit || finishing) false else {
                        val next = com.companionapp.core.ProfileDetails.addFromDraft(
                            app.store, state.card, edit, app.clock.now())
                        update(state.copy(card = next, detail = null))
                        true
                    }
                }
                when (screen) {
                    FirstRun.SCREEN_CHARACTER -> CompositionLocalProvider(
                        LocalStepNav provides StepNav(::skip, "Next \u00b7 Relationship") {
                            notice = null
                            go(FirstRun.SCREEN_TOPIC, Entry.Topic.RELATIONSHIP, ReturnGuided)
                        }) {
                        CharacterStep(app, scope, state.card, latestCard = { state.card },
                            onBack = ::goBack, onCard = ::setCard,
                            onEditDetails = { notice = null; go(FirstRun.SCREEN_TOPICS) },
                            onPhysical = {
                                notice = null
                                go(FirstRun.SCREEN_TOPIC, Entry.Topic.LOOKS, FirstRun.SCREEN_CHARACTER)
                            },
                            onStart = ::finishCharacter, finishing = finishing, notice = notice,
                            nameFocus = nameFocus, wantName = wantName, onNameFocused = { wantName = false })
                    }
                    FirstRun.SCREEN_TOPICS -> TopicsStep(
                        name = state.card.name.trim(), notice = notice, finishing = finishing,
                        onBack = ::goBack, onStart = ::finishCharacter,
                        onOpen = { notice = null; go(FirstRun.SCREEN_TOPIC, it, FirstRun.SCREEN_TOPICS) },
                        details = actions,
                    )
                    FirstRun.SCREEN_SEARCH -> ProfileSearchScreen(state.card, emptyList(), onBack = ::goBack,
                        onGoTo = ::openField, onEdit = ::setCard, initialUnfiled = unfiled,
                        nextEntryId = { com.companionapp.core.ProfileDetails.nextEntryId(app.store, state.card) })
                    else -> {
                        val open = topic ?: Entry.Topic.BASICS
                        val next = EditorFields.guidedNext(open).takeIf { returnTo == ReturnGuided }
                        CompositionLocalProvider(
                            LocalTopicDetails provides actions,
                            LocalStepNav provides StepNav(::skip, next?.let { "Next \u00b7 ${it.title}" }, ::skip)) {
                            TopicEditor(
                                app = app, scope = scope, card = state.card, topic = open,
                                onBack = ::goBack, onCard = ::setCard, onStart = ::finishCharacter,
                                startEnabled = !finishing, finishing = finishing, notice = notice,
                                ledger = state.tagLedger,
                                previewLines = tagPreview,
                                onTagsPicked = { newCard, newLedger, lines ->
                                    update(state.copy(card = newCard, tagLedger = newLedger))
                                    tagPreview = lines
                                },
                            )
                        }
                    }
                }
            }
        }
    }

    if (guide) GuideDialog(onDismiss = { guide = false }, onOpen = null, start = "details")

    confirmCreate.takeIf { it }?.let {
        NewCompanionConfirmDialog(draftName = draftReading.state.card.name.trim(),
            onCancel = { confirmCreate = false },
            onConfirm = {
                confirmCreate = false
                state = FirstRun.State(step = FirstRun.STEP_BASICS)
                writer.submit(state, typing = false)
                flushDraft()
                draftReading = FirstRun.readDraft(app.store)
                startNew()
            })
    }
    importPreview?.let { p ->
        ImportPreviewDialog(preview = p, hasDraft = draftReading.present,
            draftName = draftReading.state.card.name.trim(),
            onDismiss = { importPreview = null },
            onOpen = { ok ->
                importPreview = null
                // The preview is the explicit replacement point; only a usable card reaches here.
                state = FirstRun.State(step = FirstRun.STEP_BASICS, card = checkNotNull(ok.card))
                writer.submit(state, typing = false)
                flushDraft()
                draftReading = FirstRun.readDraft(app.store)
                notice = null
                welcome = false
                go(FirstRun.SCREEN_CHARACTER)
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

/** A topic reached by Next or Skip from Character. */
private const val ReturnGuided = "guided"

private class StepNav(val onSkip: () -> Unit, val nextLabel: String?, val onNext: () -> Unit)

private val LocalTopicDetails = compositionLocalOf<(@Composable () -> Unit)?> { null }
private val LocalStepNav = compositionLocalOf<StepNav?> { null }
private val LocalStepHelp = compositionLocalOf<(() -> Unit)?> { null }

/** True when the only change is typing in one free-text field, so persistence can coalesce it. */
private fun textOnlyChange(a: CharacterCard, b: CharacterCard): Boolean {
    if (a == b) return false
    val changed = listOf(
        a.name != b.name, a.age != b.age, a.gender != b.gender, a.pronouns != b.pronouns, a.userName != b.userName, a.city != b.city,
        a.work != b.work, a.home != b.home, a.family != b.family, a.friends != b.friends, a.personality != b.personality,
        a.values != b.values, a.interests != b.interests, a.biography != b.biography, a.appearance != b.appearance,
        a.samples != b.samples, a.neverWords != b.neverWords, a.neverDo != b.neverDo,
    ).count { it }
    if (changed != 1) return false
    val merged = a.copy(
        name = b.name, age = b.age, gender = b.gender, pronouns = b.pronouns, userName = b.userName, city = b.city, work = b.work,
        home = b.home, family = b.family, friends = b.friends, personality = b.personality, values = b.values,
        interests = b.interests, biography = b.biography, appearance = b.appearance, samples = b.samples,
        neverWords = b.neverWords, neverDo = b.neverDo,
    )
    return merged == b
}

/** One screen of first run: Back, the title, Skip, and Start chatting held above the keyboard. */
@Composable
private fun StepScaffold(
    title: String, onBack: (() -> Unit)? = null, nextLabel: String? = null, nextEnabled: Boolean = true,
    onNext: (() -> Unit)? = null, startLabel: String? = null, startEnabled: Boolean = true,
    onStart: (() -> Unit)? = null, extra: @Composable () -> Unit = {}, content: @Composable ColumnScope.() -> Unit,
) {
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            if (onBack != null) TextButton(onClick = onBack) { Text("Back") }
            Column(Modifier.weight(1f).padding(start = 8.dp)) {
                Text(title, style = MaterialTheme.typography.titleLarge)
            }
            extra()
            if (nextLabel != null && onNext != null) OutlinedButton(enabled = nextEnabled, onClick = onNext) { Text(nextLabel) }
            LocalStepHelp.current?.let { help -> TextButton(onClick = help) { Text("Help") } }
            LocalStepNav.current?.let { nav -> TextButton(onClick = nav.onSkip) { Text("Skip") } }
        }
        val scroll = rememberScrollState()
        // A first-run step holds at most one picker, which may defer what sits below its first choices.
        CompositionLocalProvider(LocalFormScroll provides scroll, LocalDeferPicker provides true) {
            Column(Modifier.weight(1f).verticalScroll(scroll).padding(horizontal = 16.dp).padding(bottom = 24.dp)) {
                LocalTopicDetails.current?.invoke()
                content()
            }
        }
        if (startLabel != null && onStart != null) {
            Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp)) {
                Button(enabled = startEnabled, onClick = onStart, modifier = Modifier.fillMaxWidth()) { Text(startLabel) }
                val nav = LocalStepNav.current
                if (nav?.nextLabel != null) {
                    TextButton(onClick = nav.onNext, modifier = Modifier.fillMaxWidth()) { Text(nav.nextLabel) }
                }
            }
        }
    }
}

@Composable
private fun WelcomeStep(
    draft: FirstRun.State?, corruptDraft: Boolean, notice: String?,
    onContinue: () -> Unit, onSkip: () -> Unit, onCreate: () -> Unit, onRetry: () -> Unit,
    onImport: () -> Unit, onRestore: () -> Unit,
) {
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(24.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text("Companion", style = MaterialTheme.typography.headlineMedium, modifier = Modifier.weight(1f))
            TextButton(onClick = onSkip,
                modifier = Modifier.semantics { contentDescription = "Skip connection and start creating" }) { Text("Skip") }
        }
        Text("Text with someone who has a life of their own.", style = MaterialTheme.typography.bodyLarge,
            modifier = Modifier.padding(top = 8.dp, bottom = 12.dp))
        notice?.let { Note(it) }
        if (corruptDraft) {
            Note("A saved draft couldn't be read. It's still on this phone and is kept unless you replace it.")
            TextButton(onClick = onRetry) { Text("Try again") }
        }
        if (draft != null) {
            val name = draft.card.name.trim()
            Button(onClick = onContinue, modifier = Modifier.fillMaxWidth()) {
                Text(if (name.isEmpty()) "Continue setup" else "Continue setting up $name")
            }
            Note("Opens where you left off, with what you typed.")
            TextButton(onClick = onCreate) { Text("Start over") }
        } else {
            Button(onClick = onCreate, modifier = Modifier.fillMaxWidth()) { Text("Create someone") }
            Note("Start with any detail. A name is enough to chat, and no key is needed yet.")
        }
        Text("Import character card (.json)", style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 12.dp))
        Note("Preview character details from a card before importing. A card doesn't restore chats.")
        OutlinedButton(onClick = onImport, modifier = Modifier.fillMaxWidth()) { Text("Import character card (.json)") }
        Text("Restore backup (.zip)", style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 12.dp))
        Note("Restore your chats and character together from a backup made on this phone. Review what will be replaced before confirming.")
        OutlinedButton(onClick = onRestore, modifier = Modifier.fillMaxWidth()) { Text("Restore backup (.zip)") }
    }
}

/** Your key: Save and check asks OpenRouter about the key, then the reply model, and moves on by itself once the key works; a refusal shows why, with Continue anyway. */
/** Add details: a short list of topics in any order, each with what it changes; same primary action. */
@Composable
private fun TopicsStep(
    name: String, notice: String?, finishing: Boolean,
    onBack: () -> Unit, onOpen: (Entry.Topic) -> Unit, onStart: () -> Unit, details: @Composable () -> Unit,
) {
    StepScaffold(title = if (name.isBlank()) "Edit details" else "Details for $name", onBack = onBack,
        startLabel = "Start chatting", startEnabled = !finishing, onStart = onStart) {
        Note("Open any topic in any order. What you write is kept on this phone as you go; nothing is scored. Start chatting saves it.")
        notice?.let { Note(it) }
        details()
        Entry.Topic.entries.forEach { t ->
            SummaryRow(t.title, t.example, onClick = { onOpen(t) })
        }
    }
}

@Composable
private fun TopicEditor(
    app: CompanionApp, scope: kotlinx.coroutines.CoroutineScope, card: CharacterCard, topic: Entry.Topic,
    onBack: () -> Unit, onCard: (CharacterCard) -> Unit, onStart: () -> Unit,
    startEnabled: Boolean, finishing: Boolean, notice: String?,
    ledger: TagLedger, previewLines: List<String>,
    onTagsPicked: (CharacterCard, TagLedger, List<String>) -> Unit,
) {
    when (topic) {
        Entry.Topic.BASICS -> BasicsTopic(app, scope, card, onBack, onCard, onStart, startEnabled, finishing, notice)
        Entry.Topic.RELATIONSHIP -> RelationshipTopic(app, scope, card, onBack, onCard, onStart, startEnabled, finishing, notice)
        Entry.Topic.WEEK -> WeekTopic(app, scope, card, onBack, onCard, onStart, startEnabled, finishing, notice)
        Entry.Topic.LOOKS -> LooksStep(app, scope, card, onBack, onCard, onStart, startEnabled, finishing, notice)
        Entry.Topic.PERSONALITY -> PersonalityStep(app, scope, card, onBack, onCard, onStart, startEnabled, finishing, notice,
            ledger, previewLines, onTagsPicked)
        Entry.Topic.VALUES -> ValuesStep(app, scope, card, onBack, onCard, onStart, startEnabled, finishing, notice)
        Entry.Topic.INTERESTS -> InterestsStep(app, scope, card, onBack, onCard, onStart, startEnabled, finishing, notice)
        Entry.Topic.LIFE_SO_FAR -> LifeSoFarStep(app, scope, card, onBack, onCard, onStart, startEnabled, finishing, notice)
        Entry.Topic.HOME -> HomeStep(app, scope, card, onBack, onCard, onStart, startEnabled, finishing, notice)
        Entry.Topic.FAMILY -> FamilyStep(app, scope, card, onBack, onCard, onStart, startEnabled, finishing, notice)
        Entry.Topic.FRIENDS -> FriendsStep(app, scope, card, onBack, onCard, onStart, startEnabled, finishing, notice)
        Entry.Topic.ROUTINE -> HoursStep(card, onBack, onCard, onStart, startEnabled, finishing, notice)
        Entry.Topic.HOW_THEY_TEXT -> HowTheyTextStep(app, card, onBack, onCard, onStart, startEnabled, finishing, notice)
    }
}

@Composable
private fun KeyStep(app: CompanionApp, messages: BottomMessages, onDone: () -> Unit) {
    var key by remember { mutableStateOf("") }
    var checking by remember { mutableStateOf(false) }
    var problem by remember { mutableStateOf<String?>(null) }

    fun saveAndCheck() {
        val k = key.trim()
        if (k.length <= 10 || checking) return
        checking = true
        problem = null
        app.scope.launch {
            // Round 2 item 1: the key is checked on its own first (free), then the reply model with reasoning off.
            // Round 4, A-D3 (D7): the candidate is checked without changing the working vault/client and is
            // only saved after it verifies and the durable write succeeds; a failure keeps the old key.
            val outcome = app.keyPromotion.attempt(k)
            checking = false
            when (outcome) {
                is KeyPromotion.Outcome.Promoted -> {
                    messages.show(KeyCheckText.summary(outcome.check))
                    onDone()
                }
                is KeyPromotion.Outcome.Refused -> problem = KeyCheckText.summary(outcome.check)
                is KeyPromotion.Outcome.SaveFailed -> problem = "OpenRouter accepted the key, but it couldn't be saved. Try again."
                is KeyPromotion.Outcome.Stale -> problem = "A newer key check replaced this one. Try again."
                is KeyPromotion.Outcome.Abandoned -> problem = null
            }
        }
    }

    StepScaffold(title = "Your key", onBack = null,
        nextLabel = if (checking) "Checking\u2026" else "Save and check",
        nextEnabled = key.trim().length > 10 && !checking, onNext = { saveAndCheck() }) {
        Note("Paste your OpenRouter key. It stays on this phone, locked by Android, and is only sent to OpenRouter. " +
            "Every call asks for providers that don't keep a copy of your messages.")
        Field("OpenRouter key", key, { key = it.trim() }, hint = "sk-or-\u2026")
        problem?.let { Note(it) }
        if (problem != null) {
            Note("Save and check tries again. Or carry on and sort the key out later in Settings > Models and spending > Keys.")
            OutlinedButton(onClick = onDone) { Text("Continue anyway") }
        }
        Note("A DeepSeek key isn't needed here: add one later in Settings for Looking things up.")
    }
}

/**
 * Character (B04, S01): a name and the Bio first, everything optional. The name is only needed to start
 * chatting, and asking for it keeps the person on this screen.
 */
@Composable
private fun CharacterStep(app: CompanionApp, scope: kotlinx.coroutines.CoroutineScope, card: CharacterCard,
                          latestCard: () -> CharacterCard,
                          onBack: () -> Unit, onCard: (CharacterCard) -> Unit, onEditDetails: () -> Unit,
                          onPhysical: () -> Unit, onStart: () -> Unit, finishing: Boolean, notice: String?,
                          nameFocus: FocusRequester, wantName: Boolean, onNameFocused: () -> Unit) {
    var more by rememberSaveable {
        mutableStateOf(card.age.isNotBlank() || card.gender.isNotBlank() || card.pronouns.isNotBlank() || card.appearance.isNotBlank())
    }
    StepScaffold(title = "Character", onBack = onBack, startLabel = if (finishing) "Saving\u2026" else "Start chatting",
        startEnabled = !finishing, onStart = onStart) {
        if (LocalEditorProbe.current?.fields(app, latestCard, onCard) == true) return@StepScaffold
        LaunchedEffect(wantName) {
            if (wantName) {
                withFrameNanos { }
                runCatching { nameFocus.requestFocus() }
                onNameFocused()
            }
        }
        notice?.let { Note(it) }
        SharedField(app, EditorFields.NAME, card, latestCard, scope, onCard,
            modifier = Modifier.focusRequester(nameFocus), hint = "Only needed to start chatting")
        SharedField(app, EditorFields.BIO, card, latestCard, scope, onCard, label = "Bio",
            hint = "Write or paste their story\u2026", choices = false)
        TextButton(onClick = { more = !more }) { Text(if (more) "Less about them" else "More about them") }
        if (more) {
            SharedField(app, EditorFields.AGE, card, latestCard, scope, onCard)
            SharedField(app, EditorFields.GENDER, card, latestCard, scope, onCard)
            SharedField(app, EditorFields.PRONOUNS, card, latestCard, scope, onCard)
            SharedField(app, EditorFields.APPEARANCE, card, latestCard, scope, onCard, choices = false)
            TextButton(onClick = onPhysical) { Text("Choices for how they look") }
        } else {
            Note("Age, gender, pronouns and appearance")
        }
        TextButton(onClick = onEditDetails) { Text("Edit details \u00b7 Choose any topic") }
    }
}

@Composable
private fun BasicsTopic(app: CompanionApp, scope: kotlinx.coroutines.CoroutineScope, card: CharacterCard,
                        onBack: () -> Unit, onCard: (CharacterCard) -> Unit, onStart: () -> Unit,
                        startEnabled: Boolean, finishing: Boolean, notice: String?) {
    val latest by rememberUpdatedState(card)
    @Composable
    fun field(spec: EditorFields.Spec) = SharedField(app, spec, card, { latest }, scope, onCard)
    StepScaffold(title = "Basics", onBack = onBack, startLabel = if (finishing) "Saving\u2026" else "Start chatting",
        startEnabled = startEnabled, onStart = onStart) {
        notice?.let { Note(it) }
        field(EditorFields.NAME)
        field(EditorFields.AGE)
        field(EditorFields.GENDER)
        field(EditorFields.PRONOUNS)
        RelationshipChoice(card) { onCard(it) }
        field(EditorFields.USER_NAME)
        field(EditorFields.CITY)
    }
}

@Composable
private fun RelationshipTopic(app: CompanionApp, scope: kotlinx.coroutines.CoroutineScope, card: CharacterCard,
                              onBack: () -> Unit, onCard: (CharacterCard) -> Unit, onStart: () -> Unit,
                              startEnabled: Boolean, finishing: Boolean, notice: String?) {
    val latest by rememberUpdatedState(card)
    StepScaffold(title = "Relationship", onBack = onBack, startLabel = if (finishing) "Saving\u2026" else "Start chatting",
        startEnabled = startEnabled, onStart = onStart) {
        notice?.let { Note(it) }
        RelationshipChoice(card) { onCard(it) }
        SharedField(app, EditorFields.USER_NAME, card, { latest }, scope, onCard)
        FocusField("meeting") {
            Field("How you met", card.meeting, { onCard(latest.copy(meeting = it)) }, minLines = 2)
        }
        WordCount("meeting", card.meeting)
    }
}

/** Their week: the free-text week and work picks, before the structured two-activity editor (A3). */
@Composable
private fun WeekTopic(app: CompanionApp, scope: kotlinx.coroutines.CoroutineScope, card: CharacterCard,
                      onBack: () -> Unit, onCard: (CharacterCard) -> Unit, onStart: () -> Unit,
                      startEnabled: Boolean, finishing: Boolean, notice: String?) {
    val engine = app.engine
    val latest by rememberUpdatedState(card)
    fun set(updated: CharacterCard) = onCard(updated)
    fun suggest(field: String): suspend (List<String>) -> List<String> =
        { shown -> engine.suggestField(latest, field, shown, engine.optionSeeds(latest, field)) }
    StepScaffold(title = "Their week", onBack = onBack, startLabel = if (finishing) "Saving\u2026" else "Start chatting",
        startEnabled = startEnabled, onStart = onStart) {
        notice?.let { Note(it) }
        Note("What fills their week, in your words. No employer or explanation is assumed.")
        SharedField(app, EditorFields.WORK, card, { latest }, scope, onCard)
        if (app.behaviour.weekContent.isUsable) {
            // Round 4, A3: their week made of activities; prose above stays independent and is never rewritten.
            WeekSection(app = app, card = card, latest = { latest }, onCard = { set(it) })
            AdditionalDetails("work", card, { set(it) })
        } else {
            PickedField("work", card, app.behaviour.options, { latest }, { set(it) }) { c, f -> engine.writeFromPicks(c, f) }
        }
    }
}

/** Looks: a line or two for their pictures; empty is a real answer and never marked overdue. */
@Composable
private fun LooksStep(app: CompanionApp, scope: kotlinx.coroutines.CoroutineScope, card: CharacterCard,
                      onBack: () -> Unit, onCard: (CharacterCard) -> Unit, onStart: () -> Unit,
                      startEnabled: Boolean, finishing: Boolean, notice: String?) {
    val latest by rememberUpdatedState(card)
    fun set(updated: CharacterCard) = onCard(updated)
    StepScaffold(title = "Looks", onBack = onBack, startLabel = if (finishing) "Saving\u2026" else "Start chatting",
        startEnabled = startEnabled, onStart = onStart) {
        notice?.let { Note(it) }
        Note("A line or two on how they look. It grounds their pictures later. Leaving it empty is fine.")
        SharedField(app, EditorFields.APPEARANCE, card, { latest }, scope, { set(it) })
    }
}

/** Personality and tags: the personality text and the tag picker (a tag says what it sets). */
@Composable
private fun PersonalityStep(app: CompanionApp, scope: kotlinx.coroutines.CoroutineScope, card: CharacterCard,
                            onBack: () -> Unit, onCard: (CharacterCard) -> Unit, onStart: () -> Unit,
                            startEnabled: Boolean, finishing: Boolean, notice: String?,
                            ledger: TagLedger, previewLines: List<String>,
                            onTagsPicked: (CharacterCard, TagLedger, List<String>) -> Unit) {
    val engine = app.engine
    val latest by rememberUpdatedState(card)
    fun set(updated: CharacterCard) = onCard(updated)
    StepScaffold(title = "Personality and tags", onBack = onBack, startLabel = if (finishing) "Saving\u2026" else "Start chatting",
        startEnabled = startEnabled, onStart = onStart) {
        notice?.let { Note(it) }
        SharedField(app, EditorFields.PERSONALITY, card, { latest }, scope, { set(it) })
        PersonalityTags(app, card) { update ->
            val before = engine.tagVocab.parse(card.tags)
            val newTags = update(card.tags)
            val after = engine.tagVocab.parse(newTags)
            val added = after.filter { t -> before.none { it.equals(t, true) } }
            val removed = before.filter { t -> after.none { it.equals(t, true) } }
            // Same preview and plan as the later editor (A2 §6): the ledger records prior values and source.
            val plan = FirstRun.planTags(engine, card, card.copy(tags = newTags), added, removed, ledger)
            onTagsPicked(plan.card, plan.ledger, plan.effectLines + listOfNotNull(plan.note.takeIf { it.isNotBlank() }))
            plan.card.tags
        }
        previewLines.forEach { Note(it) }
        com.companionapp.core.TagText.pickedLines(card, app.behaviour.tags.tags).forEach { Note(it) }
        Note("A tag with no setting only guides how they write.")
    }
}

@Composable
private fun ValuesStep(app: CompanionApp, scope: kotlinx.coroutines.CoroutineScope, card: CharacterCard,
                       onBack: () -> Unit, onCard: (CharacterCard) -> Unit, onStart: () -> Unit,
                       startEnabled: Boolean, finishing: Boolean, notice: String?) {
    val latest by rememberUpdatedState(card)
    fun set(updated: CharacterCard) = onCard(updated)
    StepScaffold(title = "Values", onBack = onBack, startLabel = if (finishing) "Saving\u2026" else "Start chatting",
        startEnabled = startEnabled, onStart = onStart) {
        notice?.let { Note(it) }
        SharedField(app, EditorFields.VALUES, card, { latest }, scope, { set(it) })
    }
}

@Composable
private fun InterestsStep(app: CompanionApp, scope: kotlinx.coroutines.CoroutineScope, card: CharacterCard,
                          onBack: () -> Unit, onCard: (CharacterCard) -> Unit, onStart: () -> Unit,
                          startEnabled: Boolean, finishing: Boolean, notice: String?) {
    val latest by rememberUpdatedState(card)
    fun set(updated: CharacterCard) = onCard(updated)
    StepScaffold(title = "Interests", onBack = onBack, startLabel = if (finishing) "Saving\u2026" else "Start chatting",
        startEnabled = startEnabled, onStart = onStart) {
        notice?.let { Note(it) }
        SharedField(app, EditorFields.INTERESTS, card, { latest }, scope, { set(it) })
    }
}

/** Life so far: the story, with Fill the rest drafting only empty fields and each draft Accept or Skip. */
@Composable
private fun LifeSoFarStep(app: CompanionApp, scope: kotlinx.coroutines.CoroutineScope, card: CharacterCard,
                          onBack: () -> Unit, onCard: (CharacterCard) -> Unit, onStart: () -> Unit,
                          startEnabled: Boolean, finishing: Boolean, notice: String?) {
    val engine = app.engine
    val latest by rememberUpdatedState(card)
    fun set(updated: CharacterCard) = onCard(updated)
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
            } catch (_: Exception) {
                emptyMap()
            }
            restBusy = false
            if (got.isNotEmpty()) restDrafts = got
            else if (restNote == null) restNote = if (SuggestFields.empty(latest).isEmpty()) "Every field is filled in already." else "Couldn't draft the empty fields this time."
        }
    }
    StepScaffold(title = "Life so far", onBack = onBack, startLabel = if (finishing) "Saving\u2026" else "Start chatting",
        startEnabled = startEnabled, onStart = onStart, extra = {
            TextButton(enabled = !restBusy, onClick = { fillRest() }) { Text(if (restBusy) "Filling\u2026" else "Fill the rest") }
        }) {
        notice?.let { Note(it) }
        Note("A few lines of their story. Leaving this empty is fine; nothing is marked overdue.")
        restNote?.let { Note(it) }
        if (restDrafts.isNotEmpty()) {
            Section("Fill the rest")
            Note("Accept a draft to put it in its field, or Skip it. A draft only lands if its field is still empty when you accept it.")
            restDrafts.forEach { (field, text) ->
                Card(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
                    Column(Modifier.padding(12.dp)) {
                        Text(com.companionapp.core.HistoryText.fieldLabel(field), style = MaterialTheme.typography.labelLarge)
                        Text(text)
                        if (SuggestFields.value(latest, field).isNotBlank()) Note("This field has been filled since; accepting it won't overwrite what's there.")
                        Row {
                            TextButton(onClick = {
                                if (SuggestFields.value(latest, field).isBlank()) set(SuggestFields.apply(latest, field, text))
                                restDrafts = restDrafts - field
                            }) { Text("Accept") }
                            TextButton(onClick = { restDrafts = restDrafts - field }) { Text("Skip") }
                        }
                    }
                }
            }
            TextButton(onClick = { restDrafts = emptyMap() }) { Text("Close") }
        }
        SharedField(app, EditorFields.BIO, card, { latest }, scope, { set(it) })
    }
}

@Composable
private fun HomeStep(app: CompanionApp, scope: kotlinx.coroutines.CoroutineScope, card: CharacterCard,
                     onBack: () -> Unit, onCard: (CharacterCard) -> Unit, onStart: () -> Unit,
                     startEnabled: Boolean, finishing: Boolean, notice: String?) {
    val latest by rememberUpdatedState(card)
    fun set(updated: CharacterCard) = onCard(updated)
    StepScaffold(title = "Home", onBack = onBack, startLabel = if (finishing) "Saving\u2026" else "Start chatting",
        startEnabled = startEnabled, onStart = onStart) {
        notice?.let { Note(it) }
        SharedField(app, EditorFields.HOME, card, { latest }, scope, { set(it) })
    }
}

@Composable
private fun FamilyStep(app: CompanionApp, scope: kotlinx.coroutines.CoroutineScope, card: CharacterCard,
                       onBack: () -> Unit, onCard: (CharacterCard) -> Unit, onStart: () -> Unit,
                       startEnabled: Boolean, finishing: Boolean, notice: String?) {
    val latest by rememberUpdatedState(card)
    fun set(updated: CharacterCard) = onCard(updated)
    StepScaffold(title = "Family", onBack = onBack, startLabel = if (finishing) "Saving\u2026" else "Start chatting",
        startEnabled = startEnabled, onStart = onStart) {
        notice?.let { Note(it) }
        SharedField(app, EditorFields.FAMILY, card, { latest }, scope, { set(it) })
    }
}

@Composable
private fun FriendsStep(app: CompanionApp, scope: kotlinx.coroutines.CoroutineScope, card: CharacterCard,
                        onBack: () -> Unit, onCard: (CharacterCard) -> Unit, onStart: () -> Unit,
                        startEnabled: Boolean, finishing: Boolean, notice: String?) {
    val latest by rememberUpdatedState(card)
    fun set(updated: CharacterCard) = onCard(updated)
    StepScaffold(title = "Friends", onBack = onBack, startLabel = if (finishing) "Saving\u2026" else "Start chatting",
        startEnabled = startEnabled, onStart = onStart) {
        notice?.let { Note(it) }
        SharedField(app, EditorFields.FRIENDS, card, { latest }, scope, { set(it) })
    }
}

/** Routine and hours: time pickers for waking, sleeping and work, work days and the phone, seeding the routine. */
@Composable
private fun HoursStep(card: CharacterCard, onBack: () -> Unit, onCard: (CharacterCard) -> Unit,
                      onStart: () -> Unit, startEnabled: Boolean, finishing: Boolean, notice: String?) {
    val s = card.schedule
    val copy = WorkHoursCopy.forCard(card)
    fun setSchedule(updated: com.companionapp.core.SimpleSchedule) = onCard(card.copy(schedule = updated))
    StepScaffold(title = "Routine and hours", onBack = onBack, startLabel = if (finishing) "Saving\u2026" else "Start chatting",
        startEnabled = startEnabled, onStart = onStart) {
        notice?.let { Note(it) }
        Note("These seed their routine, which can be changed later in Routine and hours. A night owl or early bird tag has already moved them.")
        TimeField("Wakes at", s.wake) { setSchedule(s.copy(wake = it)) }
        TimeField("Sleeps at", s.sleep) { setSchedule(s.copy(sleep = it)) }
        Field(copy.daysLabel, s.workDays, { setSchedule(s.copy(workDays = it)) }, hint = "Mon,Tue,Wed,Thu,Fri")
        TimeField(copy.startLabel, s.workStart) { setSchedule(s.copy(workStart = it)) }
        TimeField(copy.endLabel, s.workEnd) { setSchedule(s.copy(workEnd = it)) }
        Text(copy.phoneLabel, style = MaterialTheme.typography.labelLarge)
        ChipGroup {
            listOf("nearby" to "Phone nearby", "away" to "Phone away").forEach { (p, label) ->
                FilterChip(selected = s.workPhone == p, onClick = { setSchedule(s.copy(workPhone = p)) }, label = { Text(label) })
            }
        }
        Note(copy.note)
    }
}

/** How they text: the defaults already chosen, with Add more (optional) for samples and the two Never fields. */
@Composable
private fun HowTheyTextStep(app: CompanionApp, card: CharacterCard, onBack: () -> Unit, onCard: (CharacterCard) -> Unit,
                            onStart: () -> Unit, startEnabled: Boolean, finishing: Boolean, notice: String?) {
    val v = card.voice
    fun setVoice(updated: com.companionapp.core.VoiceProfile) = onCard(card.copy(voice = updated))
    var more by remember { mutableStateOf(false) }
    val version by app.store.changes.collectAsState()
    val choices = rememberChoices(app)
    val picturesOn = remember(version) { PictureSettings.config(app.settings(), app.behaviour.models.images).enabled }
    var offerDismissed by remember { mutableStateOf(false) }
    StepScaffold(title = "How they text", onBack = onBack, startLabel = if (finishing) "Saving\u2026" else "Start chatting",
        startEnabled = startEnabled, onStart = onStart) {
        notice?.let { Note(it) }
        Note("Use these: everything has a sensible start picked. Change anything you like; it can all be changed later on How they text.")
        if (card.appearance.isNotBlank() && !picturesOn && !offerDismissed) {
            PicturesEnableOffer(
                onEnable = { choices.saveSettings { it.copy(imagesEnabled = true) } },
                onDismiss = { offerDismissed = true },
            )
        }
        Text("Casing", style = MaterialTheme.typography.labelLarge)
        ChipGroup {
            listOf("normal", "mostly-lowercase", "lowercase").forEach { cs ->
                FilterChip(selected = v.casing == cs, onClick = { setVoice(v.copy(casing = cs)) }, label = { Text(cs) })
            }
        }
        Field("Usual words per message, fewest", v.usualWordsMin.toString(),
            { t -> t.toIntOrNull()?.let { n -> setVoice(v.copy(usualWordsMin = n.coerceIn(1, 60))) } })
        Field("Usual words per message, most", v.usualWordsMax.toString(),
            { t -> t.toIntOrNull()?.let { n -> setVoice(v.copy(usualWordsMax = n.coerceIn(1, 120))) } })
        Field("Emoji they use", v.emoji, { setVoice(v.copy(emoji = it)) }, hint = "\ud83d\ude2d \ud83d\ude44 \u2728")
        Field("How they laugh", v.laugh, { setVoice(v.copy(laugh = it)) }, hint = "haha, lol, hahaha")
        TextButton(onClick = { more = !more }) { Text(if (more) "Show less" else "Add more (optional)") }
        if (more) {
            Section("Sample messages (optional)")
            Note("A dozen is a fine start, one per line. Add [banter], [comfort], [annoyed] and the like to show when each one fits.")
            Field("Sample messages", card.samples, { onCard(card.copy(samples = it)) }, minLines = 6)
            Section("Words they never use")
            Note("Any sentence holding one of these words is dropped before it's sent. One per line.")
            Field("Words they never use", card.neverWords, { onCard(card.copy(neverWords = it)) }, minLines = 2)
            Section("Things they don't do")
            Note("Guidance they follow, never a filter. One per line.")
            Field("Things they don't do", card.neverDo, { onCard(card.copy(neverDo = it)) }, minLines = 3)
        }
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
