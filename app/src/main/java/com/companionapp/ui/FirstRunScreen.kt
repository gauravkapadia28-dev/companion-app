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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.companionapp.CompanionApp
import com.companionapp.Notifier
import com.companionapp.OutreachAlarm
import com.companionapp.core.CapReachedException
import com.companionapp.core.CharacterCard
import com.companionapp.core.FirstRun
import com.companionapp.core.KeyCheckText
import com.companionapp.core.SuggestFields
import com.companionapp.core.fillRest
import com.companionapp.core.optionSeeds
import com.companionapp.core.suggestField
import com.companionapp.core.writeFromPicks
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

/**
 * First run (step 25, flow F1): Welcome, Your key, the five character steps (The basics, How they look,
 * Their personality, Their story, Their hours), How they text and So they can text you first. Back works on
 * every step and keeps what was typed; leaving the app comes back to the same step. Finish creates the
 * companion and drafts its first routine from the hours given; Set up notifications is asked in the last
 * step only.
 */
@Composable
fun FirstRunScreen(app: CompanionApp, onDone: () -> Unit) {
    val version by app.store.changes.collectAsState()
    val messages = LocalBottomMessages.current
    val scope = rememberCoroutineScope()
    // Where the person was, unless the key is already saved (then the key step is behind them).
    // A companion that already exists is never built again here (see FirstRun.resumeStep).
    val resume = remember {
        FirstRun.read(app.store).let { st ->
            FirstRun.resumeStep(st, app.vault.hasKey(), app.engine.hasCharacter())?.let { st.copy(step = it) }
        }
    }
    if (resume == null) {
        LaunchedEffect(Unit) { FirstRun.clear(app.store); onDone() }
        return
    }
    var state by remember { mutableStateOf(resume) }
    fun leave() { FirstRun.clear(app.store); onDone() }

    val outreach = remember(version) { app.settings().outreach }
    fun update(new: FirstRun.State) {
        state = new
        FirstRun.write(app.store, new)
    }
    fun setCard(card: CharacterCard) = update(state.copy(card = card))
    fun back() = update(state.copy(step = FirstRun.back(state.step, outreach)))

    fun finishCharacter() {
        val card = state.card
        FirstRun.finish(app.store, { app.engine.saveCharacter(it) }, card)
        // The hours given seed the routine through life setup; it runs in the background.
        app.scope.launch { runCatching { app.engine.life.draftLife() } }
        if (outreach) {
            update(FirstRun.State(step = FirstRun.STEP_PHONE, card = card))
        } else {
            onDone()
        }
    }

    when (state.step) {
        FirstRun.STEP_WELCOME -> WelcomeStep(onStart = { update(state.copy(step = FirstRun.STEP_KEY)) })
        FirstRun.STEP_KEY -> KeyStep(app = app, messages = messages,
            onDone = { if (app.engine.hasCharacter()) leave() else update(state.copy(step = FirstRun.STEP_BASICS)) })
        FirstRun.STEP_BASICS -> BasicsStep(app, scope, state.card, outreach, onBack = ::back,
            onCard = ::setCard, onNext = { update(state.copy(step = FirstRun.STEP_LOOKS)) })
        FirstRun.STEP_LOOKS -> LooksStep(app, scope, state.card, onBack = ::back,
            onCard = ::setCard, onNext = { update(state.copy(step = FirstRun.STEP_PERSONALITY)) })
        FirstRun.STEP_PERSONALITY -> PersonalityStep(app, scope, state.card, outreach, onBack = ::back,
            onCard = ::setCard, onNext = { update(state.copy(step = FirstRun.STEP_STORY)) })
        FirstRun.STEP_STORY -> StoryStep(app, scope, state.card, outreach, onBack = ::back,
            onCard = ::setCard, onNext = { update(state.copy(step = FirstRun.STEP_HOURS)) })
        FirstRun.STEP_HOURS -> HoursStep(state.card, outreach, onBack = ::back,
            onCard = ::setCard, onNext = { update(state.copy(step = FirstRun.STEP_HOW_TEXT)) })
        FirstRun.STEP_HOW_TEXT -> HowTheyTextStep(state.card, outreach, onBack = ::back,
            onCard = ::setCard, onFinish = ::finishCharacter)
        else -> PhoneFirstRunStep(app = app, onBack = ::back, onDone = ::leave)
    }
}

/** One screen of first run: Back (when there is one), the title with the step count under it, an action and Next. */
@Composable
private fun StepScaffold(
    title: String, count: String?, onBack: (() -> Unit)?, nextLabel: String, nextEnabled: Boolean = true,
    onNext: () -> Unit, extra: @Composable () -> Unit = {}, content: @Composable ColumnScope.() -> Unit,
) {
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            if (onBack != null) TextButton(onClick = onBack) { Text("Back") }
            Column(Modifier.weight(1f).padding(start = 8.dp)) {
                Text(title, style = MaterialTheme.typography.titleLarge)
                if (count != null) Note(count)
            }
            extra()
            Button(enabled = nextEnabled, onClick = onNext) { Text(nextLabel) }
        }
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = 40.dp),
            content = content)
    }
}

@Composable
private fun WelcomeStep(onStart: () -> Unit) {
    Column(Modifier.fillMaxSize().padding(24.dp), verticalArrangement = androidx.compose.foundation.layout.Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally) {
        Text("Companion", style = MaterialTheme.typography.headlineMedium)
        Text("Text with someone who has a life of their own.", style = MaterialTheme.typography.bodyLarge,
            modifier = Modifier.padding(top = 8.dp, bottom = 24.dp))
        Button(onClick = onStart) { Text("Get started") }
    }
}

/** Your key: Save and check asks OpenRouter about the key, then the reply model, and moves on by itself once the key works; a refusal shows why, with Continue anyway. */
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
        app.vault.set(k)
        app.scope.launch {
            // Round 2 item 1: the key is checked on its own first (free), then the reply model with reasoning off.
            val r = app.router.checkKey()
            checking = false
            if (KeyCheckText.accepted(r)) {
                messages.show(KeyCheckText.summary(r))
                onDone()
            } else problem = KeyCheckText.summary(r)
        }
    }

    StepScaffold(title = "Your key", count = null, onBack = null,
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

/** Step 1 of 5, The basics: Name, Age, Pronouns, What they are to you, What they call you, City, Work, each with Suggest. */
@Composable
private fun BasicsStep(app: CompanionApp, scope: kotlinx.coroutines.CoroutineScope, card: CharacterCard, outreachOn: Boolean,
                       onBack: () -> Unit, onCard: (CharacterCard) -> Unit, onNext: () -> Unit) {
    val engine = app.engine
    val latest by rememberUpdatedState(card)
    fun set(updated: CharacterCard) = onCard(updated)
    fun suggest(field: String): suspend (List<String>) -> List<String> =
        { shown -> engine.suggestField(latest, field, shown, engine.optionSeeds(latest, field)) }
    StepScaffold(title = "The basics", count = "1 of 5", onBack = onBack, nextLabel = "Next",
        nextEnabled = FirstRun.canGoNext(FirstRun.STEP_BASICS, card), onNext = onNext) {
        TextButton(onClick = {
            // Every step is filled with a sample character to rewrite.
            onCard(ExampleCharacter.card.copy(relationship = "", relationshipKind = "close friend"))
        }) { Text("Start from an example") }
        SuggestField("Name", card.name, { set(latest.copy(name = it)) }, scope = scope, suggest = suggest("name"))
        SuggestField("Age", card.age, { set(latest.copy(age = it)) }, scope = scope, suggest = suggest("age"))
        SuggestField("Pronouns", card.pronouns, { set(latest.copy(pronouns = it)) }, scope = scope, suggest = suggest("pronouns"))
        RelationshipChoice(card) { set(it) }
        SuggestField("What they call you", card.userName, { set(latest.copy(userName = it)) }, scope = scope, suggest = suggest("userName"))
        SuggestField("City", card.city, { set(latest.copy(city = it)) }, hint = "Where they live", scope = scope, suggest = suggest("city"))
        SuggestField("Work", card.work, { set(latest.copy(work = it)) }, minLines = 2, scope = scope, suggest = suggest("work"))
        PickedField("work", card, app.behaviour.options, { latest }, { set(it) }) { c, f -> engine.writeFromPicks(c, f) }
    }
}

/**
 * Step 2 of 5, How they look: a line or two on how they look, with Suggest, the appearance option picker
 * and Write it from my picks. It grounds their pictures later, and Skip for now is fine.
 */
@Composable
private fun LooksStep(app: CompanionApp, scope: kotlinx.coroutines.CoroutineScope, card: CharacterCard,
                      onBack: () -> Unit, onCard: (CharacterCard) -> Unit, onNext: () -> Unit) {
    val engine = app.engine
    val latest by rememberUpdatedState(card)
    fun set(updated: CharacterCard) = onCard(updated)
    fun suggest(field: String): suspend (List<String>) -> List<String> =
        { shown -> engine.suggestField(latest, field, shown, engine.optionSeeds(latest, field)) }
    StepScaffold(title = "How they look", count = "2 of 5", onBack = onBack, nextLabel = "Next", onNext = onNext) {
        Note("A line or two on how they look. It grounds their pictures later. You can skip this and fill it in from their page.")
        SuggestField("How they look", card.appearance, { set(latest.copy(appearance = it)) }, minLines = 2, scope = scope,
            suggest = suggest("appearance"))
        PickedField("appearance", card, app.behaviour.options, { latest }, { set(it) }) { c, f -> engine.writeFromPicks(c, f) }
        TextButton(onClick = onNext) { Text("Skip for now") }
    }
}

/** Step 3 of 5, Their personality: Personality, the tag picker (a tag says what it sets), Values and Interests. */
@Composable
private fun PersonalityStep(app: CompanionApp, scope: kotlinx.coroutines.CoroutineScope, card: CharacterCard, outreachOn: Boolean,
                            onBack: () -> Unit, onCard: (CharacterCard) -> Unit, onNext: () -> Unit) {
    val engine = app.engine
    val latest by rememberUpdatedState(card)
    fun set(updated: CharacterCard) = onCard(updated)
    fun suggest(field: String): suspend (List<String>) -> List<String> =
        { shown -> engine.suggestField(latest, field, shown, engine.optionSeeds(latest, field)) }
    StepScaffold(title = "Their personality", count = "3 of 5", onBack = onBack, nextLabel = "Next", onNext = onNext) {
        SuggestField("Personality", card.personality, { set(latest.copy(personality = it)) }, minLines = 3, scope = scope,
            suggest = suggest("personality"))
        PickedField("personality", card, app.behaviour.options, { latest }, { set(it) }) { c, f -> engine.writeFromPicks(c, f) }
        PersonalityTags(app, card) { update ->
            val before = engine.tagVocab.parse(card.tags)
            val newTags = update(card.tags)
            val after = engine.tagVocab.parse(newTags)
            val added = after.filter { t -> before.none { it.equals(t, true) } }
            val removed = before.filter { t -> after.none { it.equals(t, true) } }
            // First run writes directly: the tag's values and the hours it moves land straight in the draft.
            val picked = FirstRun.pickTags(engine, FirstRun.State().card, card.copy(tags = newTags), added, removed)
            set(picked)
            picked.tags
        }
        // A tag that sets a value says what it sets, under the picker.
        com.companionapp.core.TagText.pickedLines(card, app.behaviour.tags.tags).forEach { Note(it) }
        SuggestField("Values", card.values, { set(latest.copy(values = it)) }, minLines = 2, scope = scope, suggest = suggest("values"))
        PickedField("values", card, app.behaviour.options, { latest }, { set(it) }) { c, f -> engine.writeFromPicks(c, f) }
        SuggestField("Interests", card.interests, { set(latest.copy(interests = it)) }, minLines = 2, scope = scope, suggest = suggest("interests"))
        PickedField("interests", card, app.behaviour.options, { latest }, { set(it) }) { c, f -> engine.writeFromPicks(c, f) }
    }
}

/** Step 4 of 5, Their story: Life so far, Home, Family, Friends; Skip for now; Fill the rest, each draft Accept or Skip. */
@Composable
private fun StoryStep(app: CompanionApp, scope: kotlinx.coroutines.CoroutineScope, card: CharacterCard, outreachOn: Boolean,
                      onBack: () -> Unit, onCard: (CharacterCard) -> Unit, onNext: () -> Unit) {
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
    StepScaffold(title = "Their story", count = "4 of 5", onBack = onBack, nextLabel = "Next", onNext = onNext, extra = {
        TextButton(enabled = !restBusy, onClick = { fillRest() }) { Text(if (restBusy) "Filling\u2026" else "Fill the rest") }
    }) {
        Note("This step can wait: these can be filled in later from their page.")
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
        SuggestField("Home", card.home, { set(latest.copy(home = it)) }, minLines = 2, scope = scope, suggest = suggest("home"),
            hint = "Where and how they live: flat, flatmates, plants, the noisy street")
        PickedField("home", card, app.behaviour.options, { latest }, { set(it) }) { c, f -> engine.writeFromPicks(c, f) }
        SuggestField("Family", card.family, { set(latest.copy(family = it)) }, minLines = 2, scope = scope, suggest = suggest("family"))
        PickedField("family", card, app.behaviour.options, { latest }, { set(it) }) { c, f -> engine.writeFromPicks(c, f) }
        SuggestField("Friends", card.friends, { set(latest.copy(friends = it)) }, minLines = 2, scope = scope, suggest = suggest("friends"),
            hint = "Names and a line each")
        PickedField("friends", card, app.behaviour.options, { latest }, { set(it) }) { c, f -> engine.writeFromPicks(c, f) }
        TextButton(onClick = onNext) { Text("Skip for now") }
    }
}

/** Step 5 of 5, Their hours: time pickers for waking, sleeping and work, work days and the phone, seeding the routine. */
@Composable
private fun HoursStep(card: CharacterCard, outreachOn: Boolean, onBack: () -> Unit, onCard: (CharacterCard) -> Unit, onNext: () -> Unit) {
    val s = card.schedule
    fun setSchedule(updated: com.companionapp.core.SimpleSchedule) = onCard(card.copy(schedule = updated))
    StepScaffold(title = "Their hours", count = "5 of 5", onBack = onBack, nextLabel = "Next", onNext = onNext) {
        Note("These become their routine, which can be changed later in Routine and hours. A night owl or early bird tag has already moved them.")
        TimeField("Wakes at", s.wake) { setSchedule(s.copy(wake = it)) }
        TimeField("Sleeps at", s.sleep) { setSchedule(s.copy(sleep = it)) }
        Field("Work days", s.workDays, { setSchedule(s.copy(workDays = it)) }, hint = "Mon,Tue,Wed,Thu,Fri")
        TimeField("Work starts", s.workStart) { setSchedule(s.copy(workStart = it)) }
        TimeField("Work ends", s.workEnd) { setSchedule(s.copy(workEnd = it)) }
        Text("Phone at work", style = MaterialTheme.typography.labelLarge)
        ChipGroup {
            listOf("nearby" to "Phone nearby at work", "away" to "Phone away at work").forEach { (p, label) ->
                FilterChip(selected = s.workPhone == p, onClick = { setSchedule(s.copy(workPhone = p)) }, label = { Text(label) })
            }
        }
        Note("Leave Work days blank if they don't work. The times above seed their first routine, drafted from these hours.")
    }
}

/** How they text: the defaults already chosen, with Add more (optional) for samples and the two Never fields; Finish creates the companion. */
@Composable
private fun HowTheyTextStep(card: CharacterCard, outreachOn: Boolean, onBack: () -> Unit, onCard: (CharacterCard) -> Unit, onFinish: () -> Unit) {
    val v = card.voice
    fun setVoice(updated: com.companionapp.core.VoiceProfile) = onCard(card.copy(voice = updated))
    var more by remember { mutableStateOf(false) }
    StepScaffold(title = "How they text", count = null, onBack = onBack, nextLabel = "Finish", onNext = onFinish) {
        Note("Use these: everything has a sensible start picked. Change anything you like; it can all be changed later on How they text.")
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
