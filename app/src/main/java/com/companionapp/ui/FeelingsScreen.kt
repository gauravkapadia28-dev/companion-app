package com.companionapp.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.companionapp.CompanionApp
import com.companionapp.core.CompanionNeed
import com.companionapp.core.Emotion
import com.companionapp.core.FeelingStrength
import com.companionapp.core.FeelingsConfig
import com.companionapp.core.FeelingsOverrides
import com.companionapp.core.InnerState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * Feelings (step 20, flow F19), a Choices screen: Right now, Still on their mind with Clear it, Their usual
 * mood (greyed out with a reason while mood is off in Settings), Set a feeling for now, and the four groups
 * that save at once: Emotions, Mood, Needs and Hurt and making up (moved from Settings). Restore defaults
 * asks first.
 */
@Composable
fun FeelingsScreen(app: CompanionApp, onBack: () -> Unit) {
    val engine = app.engine
    val version by app.store.changes.collectAsState()
    val choices = rememberChoices(app)
    val messages = LocalBottomMessages.current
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
    var confirmDefaults by remember { mutableStateOf(false) }
    val card = remember(version) { engine.character() }
    val tags = remember { engine.behaviour().tags.tags }
    val now = app.clock.now()
    val friction = remember(version, now / 60_000) { runCatching { engine.life.frictionNow(now) }.getOrNull() }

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
        write({ engine.saveFeelingsOverrides(change(engine.feelingsOverrides() ?: FeelingsOverrides())) })
    }

    ChoicesScreen("Feelings", onBack) {
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = 40.dp)) {
            if (writeFailed) Note("Couldn't save that feelings change. Try again.")
            val loaded = snapshot?.getOrNull()
            if (loaded == null) {
                Note(if (snapshot == null) "Loading feelings…" else "Couldn't load feelings yet. Trying again shortly.")
                return@Column
            }
            val (config, state) = loaded

            Section("Right now")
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
            if (friction != null) {
                Note("Still on their mind: ${friction.cause}")
                Note(com.companionapp.core.PreferenceText.hurtEnds(engine.life.endsAt(friction), app.clock.zone()))
                TextButton(onClick = { engine.life.records.saveFriction(null) }) { Text("Clear it") }
            }

            // Their usual mood: where their mood rests when nothing is happening.
            Text("Their usual mood", style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 12.dp))
            Note("Where their mood rests when nothing is happening. Set from their personality and tags; it can be changed here." +
                if (!config.moodOn) " Mood is off in Settings, so this does nothing until you turn mood back on there." else "")
            ChipGroup {
                listOf("bright" to "Bright", "even" to "Even", "low-key" to "Low-key", "changeable" to "Changeable").forEach { (key, label) ->
                    FilterChip(
                        selected = card.usualMood.ifBlank { "even" } == key,
                        enabled = config.moodOn,
                        onClick = { choices.saveCard { it.copy(usualMood = key) } },
                        label = { Text(label) },
                    )
                }
            }
            SetBy("usualMood", card, tags)

            Section("Set a feeling for now")
            if (!config.emotionsOn || config.allowedEmotions.isEmpty()) {
                Note("Turn emotions on above to set one.")
            } else {
                val choice = selected?.takeIf { it in config.allowedEmotions } ?: config.allowedEmotions.minBy { it.ordinal }
                ChipGroup {
                    config.allowedEmotions.sortedBy { it.ordinal }.forEach { emotion ->
                        FilterChip(selected = choice == emotion, onClick = { selected = emotion; rejected = false }, label = { Text(emotion.word) })
                    }
                }
                OutlinedTextField(value = reason, onValueChange = { reason = it; rejected = false },
                    placeholder = { Text("Reason (optional)") }, modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp))
                Text("When the feeling is included in a reply, the reason can guide it. Describe your companion or what happened, without addressing or blaming the other person.")
                Row {
                    OutlinedButton(onClick = {
                        val submitted = reason
                        val selection = selected
                        rejected = false
                        write({ engine.feelings.setEmotion(choice, submitted) }) { ok ->
                            if (reason == submitted && selected == selection) {
                                rejected = !ok
                                if (ok) reason = ""
                            }
                        }
                    }) { Text("Set") }
                    TextButton(enabled = choice in state.emotions, onClick = {
                        rejected = false
                        write({ engine.feelings.clearEmotion(choice) })
                    }) { Text("Clear") }
                }
                if (rejected) Note("Couldn't set that feeling. Try describing what happened without blame or pressure, or leave the reason blank.")
            }

            Section("Emotions")
            SwitchRow("Short-lived emotions", config.emotionsOn) { on -> save { it.copy(emotionsOn = on) } }
            if (config.emotionsOn) {
                FeelingChoices("Emotion strength", FeelingStrength.entries, config.emotionStrength, { it.word }) { s -> save { it.copy(emotionStrength = s) } }
                FeelingChoices("How fast they fade", listOf(1.0, 3.0, 6.0, 12.0), config.emotionHalfLifeHours,
                    { "fades after about ${it.toInt()} hours" }) { h -> save { it.copy(emotionHalfLifeHours = h) } }
                Note("Allowed emotions")
                ChipGroup {
                    Emotion.entries.forEach { emotion ->
                        val allowed = emotion in config.allowedEmotions
                        FilterChip(selected = allowed, onClick = {
                            save {
                                val current = engine.feelingsConfig().allowedEmotions
                                it.copy(allowedEmotions = if (emotion in current) current - emotion else current + emotion)
                            }
                        }, label = { Text(emotion.word) })
                    }
                }
            }

            Section("Mood")
            SwitchRow("Underlying mood", config.moodOn) { on -> save { it.copy(moodOn = on) } }
            if (config.moodOn) {
                FeelingChoices("Mood strength", FeelingStrength.entries, config.moodStrength, { it.word }) { s -> save { it.copy(moodStrength = s) } }
            }

            Section("Needs")
            SwitchRow("Needs", config.needsOn) { on -> save { it.copy(needsOn = on) } }
            if (config.needsOn) {
                FeelingChoices("Need strength", FeelingStrength.entries, config.needStrength, { it.word }) { s -> save { it.copy(needStrength = s) } }
                FeelingChoices("How quickly needs build", listOf(0.5, 1.0, 2.0), config.needBuildScale,
                    { if (it < 1.0) "slower" else if (it > 1.0) "faster" else "usual" }) { s -> save { it.copy(needBuildScale = s) } }
                CompanionNeed.entries.forEach { need ->
                    SwitchRow(need.word.replaceFirstChar { it.uppercase() }, need in config.enabledNeeds) { on ->
                        save {
                            val current = engine.feelingsConfig().enabledNeeds
                            it.copy(enabledNeeds = if (on) current + need else current - need)
                        }
                    }
                }
            }

            // Moved from Settings: how their hurt works.
            Section("Hurt and making up")
            val settings = remember(version) { app.settings() }
            val defaults = app.behaviour.life.friction
            SwitchRow("Let them get a little hurt when something you say gives them a reason (it fades, or you talk it through)", settings.friction) { on ->
                choices.saveSettings { it.copy(friction = on) }
            }
            ChoiceNumberField("Mild hurt fades after (hours)", (settings.frictionMildHours ?: defaults.mildHours).toString()) { t ->
                t.trim().toDoubleOrNull()?.takeIf { it.isFinite() && it in 1.0..24.0 }?.let { v ->
                    choices.saveSettings { it.copy(frictionMildHours = v) }
                }
            }
            ChoiceNumberField("Longest any hurt lasts (hours)", (settings.frictionMaxHours ?: defaults.maxHours).toString()) { t ->
                t.trim().toDoubleOrNull()?.takeIf { it.isFinite() && it in 6.0..72.0 }?.let { v ->
                    choices.saveSettings { it.copy(frictionMaxHours = v) }
                }
            }
            ChoiceNumberField("Afterglow after making up (hours)", (settings.frictionAfterglowHours ?: defaults.afterglowHours).toString()) { t ->
                t.trim().toDoubleOrNull()?.takeIf { it.isFinite() && it in 0.0..12.0 }?.let { v ->
                    choices.saveSettings { it.copy(frictionAfterglowHours = v) }
                }
            }

            TextButton(onClick = { confirmDefaults = true }, modifier = Modifier.padding(top = 12.dp)) { Text("Restore feelings defaults") }
        }
    }
    if (confirmDefaults) {
        AlertDialog(
            onDismissRequest = { confirmDefaults = false },
            title = { Text("Restore feelings defaults?") },
            text = { Text("Every feelings setting goes back to its default: emotions, mood and needs on, the usual strengths and fades, and every emotion and need allowed. This applies at once, and Undo puts them back.") },
            confirmButton = {
                TextButton(onClick = {
                    confirmDefaults = false
                    val before = engine.feelingsOverrides()
                    write({ engine.saveFeelingsOverrides(null) }) {
                        messages.show("Restored", "Undo") { engine.saveFeelingsOverrides(before) }
                    }
                }) { Text("Restore defaults") }
            },
            dismissButton = { TextButton(onClick = { confirmDefaults = false }) { Text("Cancel") } },
        )
    }
}

@Composable
private fun <T> FeelingChoices(label: String, options: List<T>, selected: T, word: (T) -> String, onPick: (T) -> Unit) {
    Text(label, style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(top = 6.dp))
    ChipGroup {
        options.forEach { option ->
            FilterChip(selected = selected == option, onClick = { onPick(option) }, label = { Text(word(option)) })
        }
    }
}

/** A text field on a Choices screen: it saves when the person leaves it, and shows a small Saved under it. */
@Composable
internal fun ChoiceNumberField(label: String, initial: String, onCommit: (String) -> Unit) {
    var text by remember(initial) { mutableStateOf(initial) }
    var saved by remember(initial) { mutableStateOf(false) }
    val latestText by rememberUpdatedState(text)
    val latestInitial by rememberUpdatedState(initial)
    val latestCommit by rememberUpdatedState(onCommit)
    DisposableEffect(Unit) { onDispose { if (latestText != latestInitial) latestCommit(latestText) } }
    Column(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
        OutlinedTextField(
            value = text, onValueChange = { text = it; saved = false },
            label = { Text(label) }, singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        if (text != initial) {
            TextButton(onClick = { onCommit(text); saved = true }) { Text("Save") }
        }
        if (saved) Note("Saved")
    }
}
