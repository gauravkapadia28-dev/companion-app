package com.companionapp.ui

import android.content.Intent
import android.graphics.Bitmap
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.InputChip
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.companionapp.CompanionApp
import com.companionapp.Images
import com.companionapp.core.AvatarCycle
import com.companionapp.core.CharacterCard
import com.companionapp.core.CompanionImages
import com.companionapp.core.CompanionNeed
import com.companionapp.core.Emotion
import com.companionapp.core.FeelingStrength
import com.companionapp.core.FeelingsConfig
import com.companionapp.core.FeelingsOverrides
import com.companionapp.core.FieldValue
import com.companionapp.core.InnerState
import com.companionapp.core.ProfileLength
import com.companionapp.core.ProfileVoice
import com.companionapp.core.SimpleSchedule
import com.companionapp.core.VoiceProfile
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

@Composable
fun StudioScreen(app: CompanionApp, onDone: () -> Unit, onGrowing: () -> Unit = {}) {
    val existing = remember { app.engine.hasCharacter() }
    val history = remember { app.engine.evolution.fieldHistoryAll() }
    val version by app.store.changes.collectAsState()
    val messages = LocalBottomMessages.current
    var c by remember { mutableStateOf(app.engine.character()) }
    var cardGeneration by remember { mutableStateOf(0) }
    var v by remember { mutableStateOf(c.voice) }
    var s by remember { mutableStateOf(c.schedule) }
    var saving by remember { mutableStateOf<String?>(null) }
    val savedCard = remember(version) { app.engine.character() }
    val dirty = c.copy(voice = v, schedule = s) != savedCard

    fun save() {
        val before = app.engine.character()
        val after = c.copy(voice = v, schedule = s)
        if (!existing) { app.engine.saveCharacter(after); onDone(); return }
        // Its voice and routine save at once, with Undo; edits to who it is go through the knock-on list first.
        val bible = app.engine.evolution.bibleEdits(before, after)
        val rest = app.engine.evolution.withBible(after, before)
        val restId = if (rest != before && app.engine.saveCharacter(rest)) {
            app.engine.evolution.recordStudioEdit(before, rest)
        } else null
        if (bible.isEmpty()) {
            if (restId != null) messages.show("Saved", "Undo") { app.engine.evolution.undo(restId) }
            onDone()
            return
        }
        saving = "Working out what else this touches…"
        app.scope.launch {
            val r = runCatching { app.engine.evolution.draftFromEdits(bible) }
            saving = null
            r.onSuccess { d -> if (d == null) onDone() else onGrowing() }
                .onFailure { saving = "Couldn't work out the knock-on effects (${it.message}). Nothing about who they are changed yet." }
        }
    }

    FormScreen(
        title = "Studio",
        onBack = if (existing) onDone else null,
        dirty = dirty,
        onSave = ::save,
        saveEnabled = c.name.isNotBlank() && saving == null,
        saving = saving != null,
        actions = {
            if (existing) TextButton(onClick = onGrowing) { Text("Shape and grow") }
        },
    ) {
        if (c.name.isNotBlank() && c.profileText.isNotBlank()) {
            Column(Modifier.padding(horizontal = 16.dp)) { Note(c.profileText.take(200)) }
        }
        saving?.let { Note(it) }
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = 40.dp)) {
            if (!existing && c.name.isBlank()) {
                Note("Describe who you'll be texting. You can change any of this later. To see how the form works, start from an example and rewrite it.")
                OutlinedButton(onClick = {
                    cardGeneration += 1
                    c = ExampleCharacter.card; v = c.voice; s = c.schedule
                }) { Text("Start from an example") }
            }

            Section("Who they are")
            Field("Name", c.name, { c = c.copy(name = it) })
            FieldHistory(history["name"].orEmpty()) { c = c.copy(name = it) }
            Field("Age", c.age, { c = c.copy(age = it) })
            FieldHistory(history["age"].orEmpty()) { c = c.copy(age = it) }
            Field("Pronouns", c.pronouns, { c = c.copy(pronouns = it) })
            FieldHistory(history["pronouns"].orEmpty()) { c = c.copy(pronouns = it) }
            Field("What they are to you", c.relationship, { c = c.copy(relationship = it) }, hint = "close friend, partner, best friend…")
            FieldHistory(history["relationship"].orEmpty()) { c = c.copy(relationship = it) }
            Field("Your name, as they call you", c.userName, { c = c.copy(userName = it) })
            Field("City", c.city, { c = c.copy(city = it) }, hint = "Your city; it lives where you do")
            FieldHistory(history["city"].orEmpty()) { c = c.copy(city = it) }
            Field("Work", c.work, { c = c.copy(work = it) }, minLines = 2)
            FieldHistory(history["work"].orEmpty()) { c = c.copy(work = it) }
            Field("Personality", c.personality, { c = c.copy(personality = it) }, minLines = 3)
            FieldHistory(history["personality"].orEmpty()) { c = c.copy(personality = it) }
            PersonalityTags(app, c) { update -> c = c.copy(tags = update(c.tags)) }
            Field("Values", c.values, { c = c.copy(values = it) }, minLines = 2)
            FieldHistory(history["values"].orEmpty()) { c = c.copy(values = it) }
            Field("Interests", c.interests, { c = c.copy(interests = it) }, minLines = 2)
            FieldHistory(history["interests"].orEmpty()) { c = c.copy(interests = it) }
            Field("Life so far", c.biography, { c = c.copy(biography = it) }, minLines = 4)
            FieldHistory(history["biography"].orEmpty()) { c = c.copy(biography = it) }
            Field("Home", c.home, { c = c.copy(home = it) }, minLines = 2, hint = "Where and how they live: flat, flatmates, plants, the noisy street")
            FieldHistory(history["home"].orEmpty()) { c = c.copy(home = it) }
            Field("Family", c.family, { c = c.copy(family = it) }, minLines = 2)
            FieldHistory(history["family"].orEmpty()) { c = c.copy(family = it) }
            Field("Friends", c.friends, { c = c.copy(friends = it) }, minLines = 2,
                hint = "Names and a line each. Their people grow on the Life screen too.")
            FieldHistory(history["friends"].orEmpty()) { c = c.copy(friends = it) }
            val profileCardGeneration = cardGeneration
            key(profileCardGeneration) {
                ProfileSection(app, c) {
                    if (profileCardGeneration == cardGeneration) c = it
                }
                CompanionImagesSection(app, c) { updated ->
                    if (profileCardGeneration == cardGeneration) {
                        c = c.copy(imagePrompt = updated.imagePrompt)
                        if (existing) {
                            val saved = app.engine.character()
                            app.engine.saveCharacter(saved.copy(imagePrompt = updated.imagePrompt))
                        }
                    }
                }
            }

            if (existing) FeelingsSection(app)

            Section("How close you are")
            Row {
                listOf("early", "middle", "close").forEach { st ->
                    FilterChip(selected = c.stage == st, onClick = { c = c.copy(stage = st) }, label = { Text(st) },
                        modifier = Modifier.padding(end = 8.dp))
                }
            }
            Note("Early is friendly but careful; middle teases and has opinions; close is shorthand, comfortable silence, bluntness. " +
                "This is where it starts; closeness then grows from your conversations (see Shape and grow). Changing it here starts again from the stage you pick.")

            Section("How they text")
            Row {
                listOf("normal", "mostly-lowercase", "lowercase").forEach { cs ->
                    FilterChip(selected = v.casing == cs, onClick = { v = v.copy(casing = cs) }, label = { Text(cs) },
                        modifier = Modifier.padding(end = 8.dp))
                }
            }
            Field("Usual words per message, fewest", v.usualWordsMin.toString(), { t -> t.toIntOrNull()?.let { v = v.copy(usualWordsMin = it) } })
            Field("Usual words per message, most", v.usualWordsMax.toString(), { t -> t.toIntOrNull()?.let { v = v.copy(usualWordsMax = it) } })
            Field("Most bubbles in a row", v.maxBubbles.toString(), { t -> t.toIntOrNull()?.let { v = v.copy(maxBubbles = it) } })
            Field("How they laugh in text", v.laugh, { v = v.copy(laugh = it) }, hint = "haha, lol, hahaha, 😂")
            Field("Emoji they use", v.emoji, { v = v.copy(emoji = it) })
            Field("Share of messages with an emoji (0 to 1)", v.emojiRate.toString(), { t -> t.toDoubleOrNull()?.let { v = v.copy(emojiRate = it) } })
            Field("Phrases that are theirs (comma separated)", v.petPhrases, { v = v.copy(petPhrases = it) }, minLines = 2)
            SwitchRow("Ends messages with a full stop", v.endsWithFullStop) { v = v.copy(endsWithFullStop = it) }
            Field("Anything else about how they write", v.notes, { v = v.copy(notes = it) }, minLines = 2)

            Section("Sample messages")
            Note("Forty to sixty is ideal; a dozen is a fine start. One per line. Tag a line with its situation, like [banter], [comfort], [annoyed], [affection], [busy], [goodnight].")
            Field("Samples", c.samples, { c = c.copy(samples = it) }, minLines = 8)

            Section("Never")
            Note("Words they never use, one per line: anything matching is taken out of what they send.")
            Field("Words they never use", c.neverWords, { c = c.copy(neverWords = it) }, minLines = 2)
            Note("Things they don't do, one per line. These guide them; they never cut words out.")
            Field("Things they don't do", c.neverDo, { c = c.copy(neverDo = it) }, minLines = 3)

            Section("Their usual hours")
            Note("A starting timetable, 24-hour. Their first nightly pass drafts a fuller weekly routine from this card; after that, edit the routine on the Life screen.")
            Field("Wakes at", s.wake, { s = s.copy(wake = it) })
            Field("Sleeps at", s.sleep, { s = s.copy(sleep = it) })
            Field("Work days", s.workDays, { s = s.copy(workDays = it) }, hint = "Mon,Tue,Wed,Thu,Fri")
            Field("Work starts", s.workStart, { s = s.copy(workStart = it) })
            Field("Work ends", s.workEnd, { s = s.copy(workEnd = it) })
            Row {
                listOf("nearby", "away").forEach { p ->
                    FilterChip(selected = s.workPhone == p, onClick = { s = s.copy(workPhone = p) },
                        label = { Text("phone $p at work") }, modifier = Modifier.padding(end = 8.dp))
                }
            }
        }
    }
}

@Composable
private fun FeelingsSection(app: CompanionApp) {
    val engine = app.engine
    val version by app.store.changes.collectAsState()
    val snapshot by produceState<Result<Pair<FeelingsConfig, InnerState>>?>(null, engine, version) {
        while (true) {
            value = try {
                Result.success(withContext(Dispatchers.IO) { engine.feelingsConfig() to engine.feelings.current() })
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Result.failure(e)
            }
            delay(30_000L)
        }
    }
    val scope = rememberCoroutineScope()
    val writes = remember(engine) { Mutex() }
    var selected by remember { mutableStateOf<Emotion?>(null) }
    var reason by remember { mutableStateOf("") }
    var rejected by remember { mutableStateOf(false) }
    var writeFailed by remember { mutableStateOf(false) }

    fun <T> write(change: () -> T, onSaved: (T) -> Unit = {}) {
        scope.launch {
            writes.withLock {
                writeFailed = false
                try {
                    onSaved(withContext(Dispatchers.IO) { change() })
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    writeFailed = true
                }
            }
        }
    }

    fun save(change: (FeelingsOverrides) -> FeelingsOverrides) {
        write({
            engine.saveFeelingsOverrides(change(engine.feelingsOverrides() ?: FeelingsOverrides()))
        })
    }

    Section("Feelings")
    Note("These describe your companion, not you. Changes here save right away.")
    if (writeFailed) Note("Couldn't save that feelings change. Try again.")
    val loaded = snapshot?.getOrNull()
    if (loaded == null) {
        Note(if (snapshot == null) "Loading feelings…" else "Couldn't load feelings yet. Trying again shortly.")
        return
    }
    val (config, state) = loaded
    val currentEmotions = state.emotions.keys.sortedBy { it.ordinal }.joinToString(", ") { it.word }
    Note("Current emotions: " + if (!config.emotionsOn) "off" else currentEmotions.ifBlank { "none right now" })
    Note("Underlying mood: " + state.moodWord(config).ifBlank { "off" })
    if (!config.needsOn) {
        Note("Needs: off")
    } else if (config.enabledNeeds.isEmpty()) {
        Note("Needs: none enabled")
    } else {
        config.enabledNeeds.sortedBy { it.ordinal }.forEach { need ->
            val level = state.needs[need] ?: 0.0
            val description = when {
                level >= config.needStrength.threshold -> "noticeable"
                level >= 0.25 -> "building"
                else -> "low"
            }
            Note("${need.word.replaceFirstChar { it.uppercase() }}: $description")
        }
    }

    SwitchRow("Short-lived emotions", config.emotionsOn) { on -> save { it.copy(emotionsOn = on) } }
    if (config.emotionsOn) {
        FeelingChoices("Emotion strength", FeelingStrength.entries, config.emotionStrength, { it.word }) { strength ->
            save { it.copy(emotionStrength = strength) }
        }
        FeelingChoices("Emotion fade (half-life)", listOf(1.0, 3.0, 6.0, 12.0), config.emotionHalfLifeHours,
            { "${it.toInt()} h" }) { hours -> save { it.copy(emotionHalfLifeHours = hours) } }
        Note("Allowed emotions")
        Row(Modifier.horizontalScroll(rememberScrollState())) {
            Emotion.entries.forEach { emotion ->
                val allowed = emotion in config.allowedEmotions
                FilterChip(selected = allowed, onClick = {
                    save {
                        val current = engine.feelingsConfig().allowedEmotions
                        it.copy(allowedEmotions = if (emotion in current) current - emotion else current + emotion)
                    }
                }, label = { Text(emotion.word) }, modifier = Modifier.padding(end = 8.dp))
            }
        }
        if (config.allowedEmotions.isNotEmpty()) {
            val choice = selected?.takeIf { it in config.allowedEmotions } ?: config.allowedEmotions.minBy { it.ordinal }
            FeelingChoices("Set or clear an emotion", config.allowedEmotions.sortedBy { it.ordinal }, choice,
                { it.word }) { selected = it; rejected = false }
            Field("Reason (optional)", reason, { reason = it; rejected = false }, minLines = 2)
            Note("When the emotion is included in a reply, the reason can guide it. Describe your companion or what happened, without addressing or blaming the other person.")
            Row {
                OutlinedButton(onClick = {
                    val submitted = reason
                    val selection = selected
                    rejected = false
                    write({ engine.feelings.setEmotion(choice, submitted) }) { saved ->
                        if (reason == submitted && selected == selection) {
                            rejected = !saved
                            if (saved) reason = ""
                        }
                    }
                }) { Text("Set emotion") }
                TextButton(enabled = choice in state.emotions, onClick = {
                    rejected = false
                    write({ engine.feelings.clearEmotion(choice) })
                }) { Text("Clear emotion") }
            }
            if (rejected) Note("Couldn't set that emotion. Try describing what happened without blame or pressure, or leave the reason blank.")
        }
    }

    SwitchRow("Underlying mood", config.moodOn) { on -> save { it.copy(moodOn = on) } }
    if (config.moodOn) {
        FeelingChoices("Mood strength", FeelingStrength.entries, config.moodStrength, { it.word }) { strength ->
            save { it.copy(moodStrength = strength) }
        }
    }
    SwitchRow("Needs", config.needsOn) { on -> save { it.copy(needsOn = on) } }
    if (config.needsOn) {
        FeelingChoices("Need strength", FeelingStrength.entries, config.needStrength, { it.word }) { strength ->
            save { it.copy(needStrength = strength) }
        }
        FeelingChoices("How quickly needs build", listOf(0.5, 1.0, 2.0), config.needBuildScale,
            { if (it < 1.0) "slower" else if (it > 1.0) "faster" else "usual" }) { scale ->
            save { it.copy(needBuildScale = scale) }
        }
        CompanionNeed.entries.forEach { need ->
            SwitchRow(need.word.replaceFirstChar { it.uppercase() }, need in config.enabledNeeds) { on ->
                save {
                    val current = engine.feelingsConfig().enabledNeeds
                    it.copy(enabledNeeds = if (on) current + need else current - need)
                }
            }
        }
    }
    TextButton(onClick = { write({ engine.saveFeelingsOverrides(null) }) }) { Text("Restore feelings defaults") }
}

@Composable
private fun <T> FeelingChoices(label: String, options: List<T>, selected: T, word: (T) -> String, onPick: (T) -> Unit) {
    Text(label)
    Row(Modifier.horizontalScroll(rememberScrollState())) {
        options.forEach { option ->
            FilterChip(selected = selected == option, onClick = { onPick(option) }, label = { Text(word(option)) },
                modifier = Modifier.padding(end = 8.dp))
        }
    }
}

@Composable
internal fun FieldHistory(values: List<FieldValue>, onUse: (String) -> Unit) {
    if (values.isEmpty()) return
    var expanded by remember { mutableStateOf(false) }
    TextButton(onClick = { expanded = !expanded }) {
        Text(if (expanded) "Hide earlier versions" else "Earlier versions (${values.size})")
    }
    if (expanded) {
        val locale = Locale.getDefault()
        val zone = ZoneId.systemDefault()
        val formatter = remember(locale, zone) { DateTimeFormatter.ofPattern("d MMM", locale).withZone(zone) }
        values.forEach { earlier ->
            Row(Modifier.padding(start = 8.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(earlier.value, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    val date = formatter.format(Instant.ofEpochMilli(earlier.at))
                    Note("was until $date · ${earlier.source}")
                }
                TextButton(onClick = { onUse(earlier.value) }) { Text("Use this") }
            }
        }
    }
}

@Composable
private fun ProfileSection(app: CompanionApp, c: CharacterCard, onChange: (CharacterCard) -> Unit) {
    val context = LocalContext.current
    val currentCard by rememberUpdatedState(c)
    val updateCard by rememberUpdatedState(onChange)
    var length by remember { mutableStateOf(ProfileLength.ONE) }
    var voice by remember { mutableStateOf(ProfileVoice.THIRD) }
    var drafting by remember { mutableStateOf(false) }
    var confirmReplace by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    var previous by remember { mutableStateOf<String?>(null) }
    var request by remember { mutableStateOf(0) }

    DisposableEffect(Unit) {
        onDispose { request += 1 }
    }

    fun draft() {
        if (drafting || c.name.isBlank()) return
        val id = ++request
        val pickedLength = length
        val pickedVoice = voice
        drafting = true
        confirmReplace = false
        failed = false
        app.scope.launch(Dispatchers.Main) {
            try {
                val result = app.engine.profileDraft.draft(c, pickedLength, pickedVoice)
                if (id != request) return@launch
                if (result == null) {
                    failed = true
                } else {
                    val latest = currentCard
                    previous = latest.profileText
                    // Remember the fields this draft was written from, so Profile can say when it goes stale.
                    updateCard(latest.copy(profileText = result, profileSource = app.engine.profileDraft.sourceHash(c)))
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                if (id == request) failed = true
            } finally {
                if (id == request) drafting = false
            }
        }
    }

    Section("Profile")
    Note("A short write-up of them for you to read or share. Drafted from the fields above; edit it freely.")
    Row(Modifier.horizontalScroll(rememberScrollState())) {
        ProfileLength.entries.forEach { option ->
            FilterChip(selected = length == option, onClick = { length = option }, label = { Text(option.label) },
                modifier = Modifier.padding(end = 8.dp))
        }
    }
    Row(Modifier.horizontalScroll(rememberScrollState())) {
        ProfileVoice.entries.forEach { option ->
            FilterChip(selected = voice == option, onClick = { voice = option }, label = { Text(option.label) },
                modifier = Modifier.padding(end = 8.dp))
        }
    }
    Button(enabled = !drafting && !confirmReplace && c.name.isNotBlank(), onClick = {
        if (c.profileText.isBlank()) draft() else {
            failed = false
            confirmReplace = true
        }
    }) { Text(if (drafting) "Drafting…" else "Draft profile") }
    if (confirmReplace) {
        Note("Replace your current profile?")
        Row {
            TextButton(enabled = c.name.isNotBlank(), onClick = { draft() }) { Text("Replace") }
            TextButton(onClick = { confirmReplace = false }) { Text("Keep mine") }
        }
    }
    if (failed) Note("Couldn't draft this time.")
    previous?.let { old ->
        TextButton(enabled = !drafting, onClick = {
            onChange(c.copy(profileText = old))
            previous = null
        }) { Text("Undo") }
    }
    Field("Profile", c.profileText, { onChange(c.copy(profileText = it)) }, minLines = 5)
    Note("For show and sharing. Replies always go by the fields above.")
    TextButton(enabled = c.profileText.isNotBlank(), onClick = {
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_TEXT, c.name + "\n\n" + c.profileText)
        }
        context.startActivity(Intent.createChooser(intent, null))
    }) { Text("Share") }
}

@Composable
private fun CompanionImagesSection(app: CompanionApp, c: CharacterCard, onChange: (CharacterCard) -> Unit) {
    val images = app.engine.companionImages
    val version by app.store.changes.collectAsState()
    val pictures = remember(images, version) { images.all() }
    val cycle = remember(images, version) { images.cycle }
    val clipboard = LocalClipboardManager.current
    val scope = rememberCoroutineScope()
    val currentCard by rememberUpdatedState(c)
    val updateCard by rememberUpdatedState(onChange)
    var importing by remember { mutableStateOf(false) }
    var describing by remember { mutableStateOf(emptySet<String>()) }
    var pictureError by remember { mutableStateOf<String?>(null) }
    var building by remember { mutableStateOf(false) }
    var buildFailed by remember { mutableStateOf(false) }

    suspend fun describe(id: String) {
        describing = describing + id
        try {
            images.describe(id)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            pictureError = "Couldn't describe that picture."
        } finally {
            describing = describing - id
        }
    }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null && !importing) {
            importing = true
            pictureError = null
            app.scope.launch(Dispatchers.Main) {
                val added = try {
                    val path = Images.save(app, uri, prefix = "companion_")
                    var kept = false
                    try {
                        images.add(path).also { kept = it != null }
                    } finally {
                        if (!kept) Images.delete(app, path)
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    pictureError = "Couldn't add that picture."
                    null
                } finally {
                    importing = false
                }
                if (added != null) describe(added.id)
            }
        }
    }

    Section("Their pictures")
    Note("Up to 10 pictures of them. The main one shows in the chat and notifications. Each is described by a model " +
        "(only the picture is sent, never your chat) so a combined image prompt can be built.")
    Button(enabled = !importing && pictures.size < CompanionImages.MAX, onClick = {
        try {
            picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
        } catch (_: Exception) {
            pictureError = "Couldn't open the photo picker."
        }
    }) { Text("Add") }
    pictureError?.let { Note(it) }

    if (pictures.isNotEmpty()) {
        Row(Modifier.horizontalScroll(rememberScrollState())) {
            pictures.forEach { picture ->
                key(picture.id, picture.path) {
                    Column(Modifier.padding(end = 8.dp).width(144.dp)) {
                        val bitmap by produceState<Bitmap?>(null, picture.path) {
                            value = Images.local(picture.path, 240, app)
                        }
                        bitmap?.let {
                            Image(it.asImageBitmap(), contentDescription = "Companion picture", contentScale = ContentScale.Crop,
                                modifier = Modifier.size(96.dp).clip(RoundedCornerShape(12.dp)))
                        }
                        if (picture.isMain) Text("Main") else {
                            TextButton(onClick = { images.setMain(picture.id) }) { Text("Make main") }
                        }
                        TextButton(onClick = {
                            pictureError = null
                            scope.launch {
                                try {
                                    withContext(Dispatchers.IO) { images.remove(picture.id) }
                                } catch (e: CancellationException) {
                                    throw e
                                } catch (_: Exception) {
                                    pictureError = "Couldn't remove that picture."
                                }
                            }
                        }) { Text("Remove") }
                        val busy = picture.id in describing
                        Text(when {
                            busy -> "Describing…"
                            picture.description.isNotBlank() -> picture.description.take(120)
                            else -> "No description"
                        })
                        TextButton(enabled = !busy, onClick = {
                            app.scope.launch(Dispatchers.Main) { describe(picture.id) }
                        }) { Text("Describe again") }
                    }
                }
            }
        }
    }

    Row(Modifier.horizontalScroll(rememberScrollState())) {
        listOf(AvatarCycle.OFF to "Off", AvatarCycle.DAILY to "Daily", AvatarCycle.WEEKLY to "Weekly")
            .forEach { (option, label) ->
                FilterChip(selected = cycle == option, onClick = { images.cycle = option }, label = { Text(label) },
                    modifier = Modifier.padding(end = 8.dp))
            }
    }
    Button(enabled = !building && pictures.any { it.description.isNotBlank() }, onClick = {
        building = true
        buildFailed = false
        scope.launch {
            try {
                val prompt = images.buildPrompt()
                if (prompt == null) buildFailed = true
                else updateCard(currentCard.copy(imagePrompt = prompt))
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                buildFailed = true
            } finally {
                building = false
            }
        }
    }) { Text(if (building) "Building…" else "Build image prompt") }
    if (buildFailed) Note("Couldn't build it this time.")
    Field("Image prompt", c.imagePrompt, { onChange(c.copy(imagePrompt = it)) }, minLines = 4)
    TextButton(enabled = c.imagePrompt.isNotBlank(), onClick = { clipboard.setText(AnnotatedString(c.imagePrompt)) }) {
        Text("Copy")
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun PersonalityTags(app: CompanionApp, card: CharacterCard, onTagsChange: ((String) -> String) -> Unit) {
    val vocab = app.engine.tagVocab
    val tags = card.tags
    val picked = vocab.parse(tags)
    var query by remember { mutableStateOf("") }
    var showAll by remember { mutableStateOf(false) }
    // An in-flight request keeps its own result state if the query or picked tags change.
    var suggested by remember(query, tags) { mutableStateOf<List<String>>(emptyList()) }
    var suggesting by remember { mutableStateOf(false) }

    fun add(label: String) {
        val l = label.trim()
        if (l.isEmpty()) return
        onTagsChange { current ->
            val labels = vocab.parse(current)
            if (labels.any { it.equals(l, ignoreCase = true) }) current else vocab.format(labels + l)
        }
    }

    fun remove(label: String) {
        onTagsChange { current ->
            vocab.format(vocab.parse(current).filterNot { it.equals(label, ignoreCase = true) })
        }
    }

    fun suggest(ask: String) {
        if (suggesting) return
        suggesting = true
        suggested = emptyList()
        app.scope.launch(Dispatchers.Main) {
            try {
                suggested = app.engine.tagAssist.suggest(card, ask, picked)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                suggested = emptyList()
            } finally {
                suggesting = false
            }
        }
    }

    Column(Modifier.padding(top = 8.dp)) {
        Text("Personality tags")
        Note("Tap to add. Tags that clash with ones you've picked are hidden.")
        if (picked.isNotEmpty()) {
            FlowRow {
                picked.forEach { label ->
                    InputChip(selected = true, onClick = { remove(label) }, label = { Text(label) },
                        modifier = Modifier.padding(end = 8.dp))
                }
            }
        }
        Field("Find a tag", query, { query = it })
        val q = query.trim()
        val chips: List<String> = if (q.isEmpty()) {
            vocab.rank(picked, showAll).map { it.label }
        } else {
            vocab.filter(q, picked).map { it.label }
        }
        if (chips.isNotEmpty()) {
            FlowRow {
                chips.forEach { label ->
                    FilterChip(selected = false, onClick = { add(label) }, label = { Text(label) },
                        modifier = Modifier.padding(end = 8.dp))
                }
            }
        }
        if (q.isNotEmpty() && chips.isEmpty()) {
            FlowRow {
                AssistChip(onClick = { suggest(q) }, enabled = !suggesting,
                    label = { Text(if (suggesting) "Thinking…" else "Suggest tags for '$q'") },
                    modifier = Modifier.padding(end = 8.dp))
                AssistChip(onClick = { add(q) }, label = { Text("Add '$q' as my own") },
                    modifier = Modifier.padding(end = 8.dp))
            }
        }
        if (suggested.isNotEmpty()) {
            FlowRow {
                suggested.forEach { label ->
                    FilterChip(selected = false, onClick = { add(label) }, label = { Text(label) },
                        modifier = Modifier.padding(end = 8.dp))
                }
            }
        }
        Row {
            TextButton(onClick = { showAll = !showAll }) {
                Text(if (showAll) "Hide clashing tags" else "Show clashing tags too")
            }
            TextButton(onClick = { suggest("") }, enabled = !suggesting) {
                Text(if (suggesting) "Thinking…" else "Suggest more")
            }
        }
    }
}

object ExampleCharacter {
    val card = CharacterCard(
        name = "Riya",
        age = "29",
        pronouns = "she/her",
        relationship = "close friend",
        stage = "middle",
        userName = "",
        city = "",
        work = "UX designer at a mid-sized fintech; likes the craft, tired of the meetings",
        personality = "Dry, quick, warm underneath. Teases first and checks in second. Gets properly excited about small things. Impatient with vagueness, patient with people.",
        values = "Honesty over comfort, showing up for friends, doing work she can be proud of",
        interests = "Old Hindi film songs, bouldering (badly), street food, sci-fi novels, rearranging her flat",
        biography = "Grew up in Nagpur, moved to the city for design school and stayed. Lives alone with too many plants. Younger brother Arjun is in college; parents call every Sunday.",
        home = "One-bedroom flat on the third floor, no lift, a balcony full of plants, a landlord who never answers",
        family = "Parents in Nagpur (Dad retired, Mum teaches); younger brother Arjun in college",
        friends = "Meera, best friend since design school, loud and loyal; Kabir from work, the only one who gets her jokes",
        voice = VoiceProfile(
            usualWordsMin = 2, usualWordsMax = 14, maxBubbles = 3, casing = "mostly-lowercase", laugh = "hahaha, lol",
            emoji = "😭 🙄 ✨", emojiRate = 0.12, petPhrases = "no but listen, unhinged, i'm crying",
            endsWithFullStop = false, notes = "Uses 'no but' to start a counterpoint. Asks follow-ups in a separate bubble.",
        ),
        samples = """
            [banter] no because why would you do that
            [banter] hahaha ok that's actually unhinged
            [news] wait wait wait. tell me everything
            [comfort] ugh. that's so annoying, i'm sorry
            [comfort] do you want advice or do you want me to be angry on your behalf
            [busy] in a review, will text properly in a bit
            [affection] ok fine you were right. don't get used to it
            [goodnight] going to sleep before i say something stupid. night
            [plans] are we doing saturday or are you flaking again
            [annoyed] hm. ok
            [question] wait which one was the tall guy again
            ordered pav bhaji at 11pm and i regret nothing
        """.trimIndent(),
        schedule = SimpleSchedule(),
    )
}
