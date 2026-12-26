package com.companionapp.ui

import android.Manifest
import android.os.Build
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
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
 * First run (Round 4, A1): Welcome offers three genuine local choices (create, import a card, restore a
 * backup) with a saved draft leading with Continue. Create asks only for a trimmed name and a few optional
 * details; Add details opens topics in any order with the same primary action, Start chatting. Finishing is
 * one atomic save, never launches life drafting on its own, and returns straight to the chat.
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
    // Round 4, A-D1 (D8): the open mode and topic survive rotation as compact saved-state strings; the
    // durable first-run draft continues to hold the card itself.
    val resumeBasics = LocalEditorProbe.current != null && initialDraft.real && !initialDraft.corrupt
    var mode by rememberSaveable { mutableStateOf(if (resumeBasics) BasicsMode else WelcomeMode) }
    var topicName by rememberSaveable { mutableStateOf(Entry.Topic.BASICS.name) }
    val topic = Entry.Topic.entries.firstOrNull { it.name == topicName } ?: Entry.Topic.BASICS
    var finishing by remember { mutableStateOf(false) }
    var notice by remember { mutableStateOf<String?>(null) }
    var importPreview by remember { mutableStateOf<CardImport.Preview?>(null) }
    var stagedRestore by remember { mutableStateOf<Backup.StagedRestore?>(null) }
    var confirmCreate by remember { mutableStateOf(false) }
    var tagPreview by remember { mutableStateOf<List<String>>(emptyList()) }
    // Round 4, A2: one ordered writer off the UI thread; typing coalesces for at most 250 ms.
    val writer = remember { DraftWriter<FirstRun.State>({ s -> FirstRun.write(app.store, s) }) }
    DisposableEffect(Unit) { onDispose { writer.flush() } }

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
    fun openTopic(t: Entry.Topic) {
        topicName = t.name
        update(state.copy(step = t.legacyStep))
        flushDraft()
        mode = TopicMode
    }
    fun finishCharacter() {
        if (finishing) return
        val card = state.card.copy(name = state.card.name.trim())
        if (card.name.isEmpty()) { notice = "Add their name first."; return }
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

    when (mode) {
        WelcomeMode -> WelcomeStep(
            draft = draftReading.state.takeIf { draftReading.real && !draftReading.corrupt },
            corruptDraft = draftReading.corrupt, notice = notice,
            onContinue = {
                val st = draftReading.state
                val t = Entry.Topic.entries.firstOrNull { it.legacyStep == st.step }
                if (t != null) { topicName = t.name; state = st; mode = TopicMode }
                else { state = st.copy(step = FirstRun.STEP_BASICS); mode = BasicsMode }
            },
            onCreate = {
                if (draftReading.present) confirmCreate = true
                else { state = FirstRun.State(step = FirstRun.STEP_BASICS); mode = BasicsMode }
            },
            onImport = { importPicker.launch(arrayOf("application/json", "text/plain", "application/octet-stream")) },
            onRestore = { restorePicker.launch(arrayOf("application/zip", "application/octet-stream")) },
        )
        BasicsMode -> BasicsStep(
            app, scope, state.card, latestCard = { state.card }, onBack = { flushDraft(); mode = WelcomeMode }, onCard = ::setCard,
            onAddDetails = {
                notice = null
                if (state.card.name.isNotBlank()) {
                    update(state.copy(step = FirstRun.STEP_BASICS))
                    flushDraft()
                    mode = TopicsMode
                } else { notice = "Add their name first." }
            },
            onStart = ::finishCharacter,
            startEnabled = state.card.name.trim().isNotEmpty() && !finishing,
            finishing = finishing, notice = notice,
        )
        TopicsMode -> TopicsStep(
            name = state.card.name.trim(), notice = notice, finishing = finishing,
            onBack = { flushDraft(); mode = WelcomeMode }, onOpen = ::openTopic, onStart = ::finishCharacter,
        )
        else -> TopicEditor(
            app = app, scope = scope, card = state.card, topic = topic,
            onBack = { flushDraft(); notice = null; tagPreview = emptyList(); mode = TopicsMode }, onCard = ::setCard, onStart = ::finishCharacter,
            startEnabled = state.card.name.trim().isNotEmpty() && !finishing,
            finishing = finishing, notice = notice,
            ledger = state.tagLedger,
            previewLines = tagPreview,
            onTagsPicked = { newCard, newLedger, lines ->
                update(state.copy(card = newCard, tagLedger = newLedger))
                tagPreview = lines
            },
        )
    }

    confirmCreate.takeIf { it }?.let {
        NewCompanionConfirmDialog(draftName = draftReading.state.card.name.trim(),
            onCancel = { confirmCreate = false },
            onConfirm = {
                confirmCreate = false
                state = FirstRun.State(step = FirstRun.STEP_BASICS)
                writer.submit(state, typing = false)
                flushDraft()
                mode = BasicsMode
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
                mode = BasicsMode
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
private const val BasicsMode = "basics"
private const val TopicsMode = "topics"
private const val TopicMode = "topic"

/** True when the only change is typing in one free-text field, so persistence can coalesce it. */
private fun textOnlyChange(a: CharacterCard, b: CharacterCard): Boolean {
    if (a == b) return false
    val changed = listOf(
        a.name != b.name, a.age != b.age, a.pronouns != b.pronouns, a.userName != b.userName, a.city != b.city,
        a.work != b.work, a.home != b.home, a.family != b.family, a.friends != b.friends, a.personality != b.personality,
        a.values != b.values, a.interests != b.interests, a.biography != b.biography, a.appearance != b.appearance,
        a.samples != b.samples, a.neverWords != b.neverWords, a.neverDo != b.neverDo,
    ).count { it }
    if (changed != 1) return false
    val merged = a.copy(
        name = b.name, age = b.age, pronouns = b.pronouns, userName = b.userName, city = b.city, work = b.work,
        home = b.home, family = b.family, friends = b.friends, personality = b.personality, values = b.values,
        interests = b.interests, biography = b.biography, appearance = b.appearance, samples = b.samples,
        neverWords = b.neverWords, neverDo = b.neverDo,
    )
    return merged == b
}

/** One screen of first run: Back, the title and an optional action on the right. */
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
            if (startLabel != null && onStart != null) Button(enabled = startEnabled, onClick = onStart) { Text(startLabel) }
        }
        val scroll = rememberScrollState()
        // A first-run step holds at most one picker, which may defer what sits below its first choices.
        CompositionLocalProvider(LocalFormScroll provides scroll, LocalDeferPicker provides true) {
            Column(Modifier.weight(1f).verticalScroll(scroll).padding(horizontal = 16.dp).padding(bottom = 40.dp),
                content = content)
        }
    }
}

@Composable
private fun WelcomeStep(
    draft: FirstRun.State?, corruptDraft: Boolean, notice: String?,
    onContinue: () -> Unit, onCreate: () -> Unit, onImport: () -> Unit, onRestore: () -> Unit,
) {
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(24.dp)) {
        Text("Companion", style = MaterialTheme.typography.headlineMedium)
        Text("Text with someone who has a life of their own.", style = MaterialTheme.typography.bodyLarge,
            modifier = Modifier.padding(top = 8.dp, bottom = 12.dp))
        notice?.let { Note(it) }
        if (corruptDraft) Note("A saved draft couldn't be read. It is kept until you explicitly open a card, restore or start someone new.")
        if (draft != null) {
            val name = draft.card.name.trim().ifBlank { "them" }
            Button(onClick = onContinue, modifier = Modifier.fillMaxWidth()) { Text("Continue setting up $name") }
            Note("Resumes the last topic, position and what you typed.")
        }
        Text("Create someone", style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 12.dp))
        Note("Just a name to start. Chat opens straight away; details can wait.")
        OutlinedButton(onClick = onCreate, modifier = Modifier.fillMaxWidth()) { Text("Create someone") }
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
    onBack: () -> Unit, onOpen: (Entry.Topic) -> Unit, onStart: () -> Unit,
) {
    StepScaffold(title = if (name.isBlank()) "Add details" else "Add details for $name", onBack = onBack,
        startLabel = "Start chatting", startEnabled = name.isNotBlank() && !finishing, onStart = onStart) {
        Note("Open any topic in any order. Choices are kept as a draft on this phone as you go; nothing is finished or scored. Save commits the draft; before Save it remains a draft.")
        notice?.let { Note(it) }
        Entry.Topic.entries.forEach { t ->
            SummaryRow(t.title, t.example, onClick = { onOpen(t) })
        }
        TextButton(onClick = onStart, enabled = name.isNotBlank() && !finishing) { Text("Start chatting") }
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
 * Create someone (A1): only a trimmed name is required; pronouns, what they call you and relationship
 * (with Close friend default) are offered. Start chatting saves once; Add details opens topics.
 */
@Composable
private fun BasicsStep(app: CompanionApp, scope: kotlinx.coroutines.CoroutineScope, card: CharacterCard,
                       latestCard: () -> CharacterCard,
                       onBack: () -> Unit, onCard: (CharacterCard) -> Unit, onAddDetails: () -> Unit,
                       onStart: () -> Unit, startEnabled: Boolean, finishing: Boolean, notice: String?) {
    val engine = app.engine
    val latest by rememberUpdatedState(card)
    fun set(updated: CharacterCard) = onCard(updated)
    fun suggest(field: String): suspend (List<String>) -> List<String> =
        { shown -> engine.suggestField(latest, field, shown, engine.optionSeeds(latest, field)) }
    StepScaffold(title = "Create someone", onBack = onBack, nextLabel = "Add details", onNext = onAddDetails,
        startLabel = if (finishing) "Saving\u2026" else "Start chatting", startEnabled = startEnabled, onStart = onStart) {
        if (LocalEditorProbe.current?.fields(app, latestCard, onCard) == true) return@StepScaffold
        Note("Only a name is needed. Chat opens straight away; everything else can wait or be changed later.")
        notice?.let { Note(it) }
        SuggestField("Name", card.name, { set(latest.copy(name = it)) }, scope = scope, suggest = suggest("name"))
        SuggestField("Pronouns", card.pronouns, { set(latest.copy(pronouns = it)) }, scope = scope, suggest = suggest("pronouns"))
        RelationshipChoice(card) { set(it) }
        SuggestField("What they call you", card.userName, { set(latest.copy(userName = it)) }, scope = scope, suggest = suggest("userName"))
    }
}

@Composable
private fun BasicsTopic(app: CompanionApp, scope: kotlinx.coroutines.CoroutineScope, card: CharacterCard,
                        onBack: () -> Unit, onCard: (CharacterCard) -> Unit, onStart: () -> Unit,
                        startEnabled: Boolean, finishing: Boolean, notice: String?) {
    val engine = app.engine
    val latest by rememberUpdatedState(card)
    fun set(updated: CharacterCard) = onCard(updated)
    fun suggest(field: String): suspend (List<String>) -> List<String> =
        { shown -> engine.suggestField(latest, field, shown, engine.optionSeeds(latest, field)) }
    StepScaffold(title = "Basics", onBack = onBack, startLabel = if (finishing) "Saving\u2026" else "Start chatting",
        startEnabled = startEnabled, onStart = onStart) {
        notice?.let { Note(it) }
        SuggestField("Name", card.name, { set(latest.copy(name = it)) }, scope = scope, suggest = suggest("name"))
        SuggestField("Age", card.age, { set(latest.copy(age = it)) }, scope = scope, suggest = suggest("age"))
        SuggestField("Pronouns", card.pronouns, { set(latest.copy(pronouns = it)) }, scope = scope, suggest = suggest("pronouns"))
        RelationshipChoice(card) { set(it) }
        SuggestField("What they call you", card.userName, { set(latest.copy(userName = it)) }, scope = scope, suggest = suggest("userName"))
        SuggestField("City", card.city, { set(latest.copy(city = it)) }, hint = "Where they live", scope = scope, suggest = suggest("city"))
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
        SuggestField("What fills their week? (in their own words)", card.work, { set(latest.copy(work = it)) }, minLines = 2,
            hint = "College, a job, caring, looking for work, or a mix", scope = scope, suggest = suggest("work"))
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
    val engine = app.engine
    val latest by rememberUpdatedState(card)
    fun set(updated: CharacterCard) = onCard(updated)
    fun suggest(field: String): suspend (List<String>) -> List<String> =
        { shown -> engine.suggestField(latest, field, shown, engine.optionSeeds(latest, field)) }
    StepScaffold(title = "Looks", onBack = onBack, startLabel = if (finishing) "Saving\u2026" else "Start chatting",
        startEnabled = startEnabled, onStart = onStart) {
        notice?.let { Note(it) }
        Note("A line or two on how they look. It grounds their pictures later. Leaving it empty is fine.")
        SuggestField("How they look", card.appearance, { set(latest.copy(appearance = it)) }, minLines = 2, scope = scope,
            suggest = suggest("appearance"))
        PickedField("appearance", card, app.behaviour.options, { latest }, { set(it) }) { c, f -> engine.writeFromPicks(c, f) }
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
    fun suggest(field: String): suspend (List<String>) -> List<String> =
        { shown -> engine.suggestField(latest, field, shown, engine.optionSeeds(latest, field)) }
    StepScaffold(title = "Personality and tags", onBack = onBack, startLabel = if (finishing) "Saving\u2026" else "Start chatting",
        startEnabled = startEnabled, onStart = onStart) {
        notice?.let { Note(it) }
        SuggestField("Personality", card.personality, { set(latest.copy(personality = it)) }, minLines = 3, scope = scope,
            suggest = suggest("personality"))
        PickedField("personality", card, app.behaviour.options, { latest }, { set(it) }) { c, f -> engine.writeFromPicks(c, f) }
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
    val engine = app.engine
    val latest by rememberUpdatedState(card)
    fun set(updated: CharacterCard) = onCard(updated)
    fun suggest(field: String): suspend (List<String>) -> List<String> =
        { shown -> engine.suggestField(latest, field, shown, engine.optionSeeds(latest, field)) }
    StepScaffold(title = "Values", onBack = onBack, startLabel = if (finishing) "Saving\u2026" else "Start chatting",
        startEnabled = startEnabled, onStart = onStart) {
        notice?.let { Note(it) }
        SuggestField("Values", card.values, { set(latest.copy(values = it)) }, minLines = 2, scope = scope, suggest = suggest("values"))
        PickedField("values", card, app.behaviour.options, { latest }, { set(it) }) { c, f -> engine.writeFromPicks(c, f) }
    }
}

@Composable
private fun InterestsStep(app: CompanionApp, scope: kotlinx.coroutines.CoroutineScope, card: CharacterCard,
                          onBack: () -> Unit, onCard: (CharacterCard) -> Unit, onStart: () -> Unit,
                          startEnabled: Boolean, finishing: Boolean, notice: String?) {
    val engine = app.engine
    val latest by rememberUpdatedState(card)
    fun set(updated: CharacterCard) = onCard(updated)
    fun suggest(field: String): suspend (List<String>) -> List<String> =
        { shown -> engine.suggestField(latest, field, shown, engine.optionSeeds(latest, field)) }
    StepScaffold(title = "Interests", onBack = onBack, startLabel = if (finishing) "Saving\u2026" else "Start chatting",
        startEnabled = startEnabled, onStart = onStart) {
        notice?.let { Note(it) }
        SuggestField("Interests", card.interests, { set(latest.copy(interests = it)) }, minLines = 2, scope = scope, suggest = suggest("interests"))
        PickedField("interests", card, app.behaviour.options, { latest }, { set(it) }) { c, f -> engine.writeFromPicks(c, f) }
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
    fun suggest(field: String): suspend (List<String>) -> List<String> =
        { shown -> engine.suggestField(latest, field, shown, engine.optionSeeds(latest, field)) }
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
        SuggestField("Life so far", card.biography, { set(latest.copy(biography = it)) }, minLines = 4, scope = scope,
            suggest = suggest("biography"))
        PickedField("biography", card, app.behaviour.options, { latest }, { set(it) }) { c, f -> engine.writeFromPicks(c, f) }
    }
}

@Composable
private fun HomeStep(app: CompanionApp, scope: kotlinx.coroutines.CoroutineScope, card: CharacterCard,
                     onBack: () -> Unit, onCard: (CharacterCard) -> Unit, onStart: () -> Unit,
                     startEnabled: Boolean, finishing: Boolean, notice: String?) {
    val engine = app.engine
    val latest by rememberUpdatedState(card)
    fun set(updated: CharacterCard) = onCard(updated)
    fun suggest(field: String): suspend (List<String>) -> List<String> =
        { shown -> engine.suggestField(latest, field, shown, engine.optionSeeds(latest, field)) }
    StepScaffold(title = "Home", onBack = onBack, startLabel = if (finishing) "Saving\u2026" else "Start chatting",
        startEnabled = startEnabled, onStart = onStart) {
        notice?.let { Note(it) }
        SuggestField("Home", card.home, { set(latest.copy(home = it)) }, minLines = 2, scope = scope, suggest = suggest("home"),
            hint = "Where and how they live: flat, flatmates, plants, the noisy street")
        PickedField("home", card, app.behaviour.options, { latest }, { set(it) }) { c, f -> engine.writeFromPicks(c, f) }
    }
}

@Composable
private fun FamilyStep(app: CompanionApp, scope: kotlinx.coroutines.CoroutineScope, card: CharacterCard,
                       onBack: () -> Unit, onCard: (CharacterCard) -> Unit, onStart: () -> Unit,
                       startEnabled: Boolean, finishing: Boolean, notice: String?) {
    val engine = app.engine
    val latest by rememberUpdatedState(card)
    fun set(updated: CharacterCard) = onCard(updated)
    fun suggest(field: String): suspend (List<String>) -> List<String> =
        { shown -> engine.suggestField(latest, field, shown, engine.optionSeeds(latest, field)) }
    StepScaffold(title = "Family", onBack = onBack, startLabel = if (finishing) "Saving\u2026" else "Start chatting",
        startEnabled = startEnabled, onStart = onStart) {
        notice?.let { Note(it) }
        SuggestField("Family", card.family, { set(latest.copy(family = it)) }, minLines = 2, scope = scope, suggest = suggest("family"))
        PickedField("family", card, app.behaviour.options, { latest }, { set(it) }) { c, f -> engine.writeFromPicks(c, f) }
    }
}

@Composable
private fun FriendsStep(app: CompanionApp, scope: kotlinx.coroutines.CoroutineScope, card: CharacterCard,
                        onBack: () -> Unit, onCard: (CharacterCard) -> Unit, onStart: () -> Unit,
                        startEnabled: Boolean, finishing: Boolean, notice: String?) {
    val engine = app.engine
    val latest by rememberUpdatedState(card)
    fun set(updated: CharacterCard) = onCard(updated)
    fun suggest(field: String): suspend (List<String>) -> List<String> =
        { shown -> engine.suggestField(latest, field, shown, engine.optionSeeds(latest, field)) }
    StepScaffold(title = "Friends", onBack = onBack, startLabel = if (finishing) "Saving\u2026" else "Start chatting",
        startEnabled = startEnabled, onStart = onStart) {
        notice?.let { Note(it) }
        SuggestField("Friends", card.friends, { set(latest.copy(friends = it)) }, minLines = 2, scope = scope, suggest = suggest("friends"),
            hint = "Names and a line each")
        PickedField("friends", card, app.behaviour.options, { latest }, { set(it) }) { c, f -> engine.writeFromPicks(c, f) }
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
