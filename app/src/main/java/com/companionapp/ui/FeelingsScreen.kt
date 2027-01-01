package com.companionapp.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.companionapp.CompanionApp
import com.companionapp.core.CharacterCard
import com.companionapp.core.CompanionNeed
import com.companionapp.core.CopingStyle
import com.companionapp.core.Emotion
import com.companionapp.core.EmotionPulse
import com.companionapp.core.ExpressionMode
import com.companionapp.core.FeelingStrength
import com.companionapp.core.FeelingsConfig
import com.companionapp.core.FeelingsOverrides
import com.companionapp.core.InnerState
import com.companionapp.core.PreferenceText
import com.companionapp.core.SafetyFloor
import com.companionapp.core.TagEffects
import com.companionapp.core.TemperamentConfig
import com.companionapp.core.checkStudioReason
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.ln
import kotlin.math.roundToInt

/**
 * Feelings (step 20, flow F19): a live inspector of what their inner state is doing right now, a strip of
 * presets, and collapsible tuning cards for temperament, expression and coping. The lower sections keep the
 * at-once settings for emotions, mood, needs and hurt and making up. Restore defaults asks first.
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
    var writeFailed by remember { mutableStateOf(false) }
    var confirmDefaults by remember { mutableStateOf(false) }
    var confirmReset by remember { mutableStateOf(false) }
    var nudgeOpen by remember { mutableStateOf(false) }
    var nudgeEmotion by remember { mutableStateOf<Emotion?>(null) }
    var nudgeIntensity by remember { mutableStateOf(0.75) }
    var nudgeReason by remember { mutableStateOf("") }
    var nudgeRejected by remember { mutableStateOf(false) }
    var recentOpen by remember { mutableStateOf(false) }
    val card = remember(version) { engine.character() }
    val tags = remember { engine.behaviour().tags.tags }
    val tagLedger = remember(version) { TagEffects.read(app.store) }
    val pressurePatterns = remember(version) {
        runCatching { SafetyFloor.effectivePressure(engine.behaviour().voice, app.settings()) }.getOrDefault(emptyList())
    }
    val eventTime = remember { SimpleDateFormat("d MMM HH:mm", Locale.getDefault()) }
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
            val usualMood = card.usualMood.ifBlank { "even" }
            var temperamentDraft by remember(config.temperament) { mutableStateOf(config.temperament) }
            val currentPresetId = remember(version) { engine.feelingsOverrides()?.presetId }

            // 1. Live state inspector, always visible at the top.
            Card(Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 6.dp)) {
                Column(Modifier.fillMaxWidth().padding(12.dp)) {
                    Text("Live state", style = MaterialTheme.typography.titleMedium)
                    Text("What they feel right now, kept separate from the settings below.",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)

                    // Mood valence: tense <- flat <- steady -> upbeat.
                    val moodScore = if (config.moodOn) (state.baseline * config.moodStrength.scale).coerceIn(-1.0, 1.0) else 0.0
                    val restTarget = restingMoodTarget(config, card)
                    val restScore = if (config.moodOn) (restTarget * config.moodStrength.scale).coerceIn(-1.0, 1.0) else 0.0
                    val moodLabel = state.moodWord(config).ifBlank { if (config.moodOn) "steady" else "off" }
                    Text("Mood: $moodLabel", style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(top = 10.dp))
                    LinearProgressIndicator(
                        progress = { ((moodScore + 1.0) / 2.0).toFloat().coerceIn(0f, 1f) },
                        modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                    )
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        listOf("tense", "flat", "steady", "upbeat").forEach { word ->
                            Text(word, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                    Note("Score ${signed2(moodScore)} · resting baseline target ${signed2(restScore)} (" +
                        (if (config.hasTemperamentOverride) "custom temperament" else "usual mood $usualMood") + ")")
                    if (!config.moodOn) Note("Mood is off.")

                    NumericBar("Energy", state.energy, energyWord(state.energy))
                    NumericBar("Stress", state.stress, stressWord(state.stress))

                    // Active emotions with intensity, source, cause, fade countdown and a clear button.
                    Text("Active emotions", style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(top = 8.dp))
                    if (state.emotions.isEmpty()) {
                        Note("No active emotions right now.")
                    } else {
                        state.emotions.entries.sortedByDescending { it.value.intensity }.forEach { (emotion, pulse) ->
                            Column(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
                                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                    Text(emotion.word, style = MaterialTheme.typography.labelLarge, modifier = Modifier.weight(1f))
                                    Surface(
                                        shape = RoundedCornerShape(50),
                                        color = MaterialTheme.colorScheme.secondaryContainer,
                                        modifier = Modifier.padding(end = 4.dp),
                                    ) {
                                        Text(sourceLabel(pulse.source), style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSecondaryContainer,
                                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 1.dp))
                                    }
                                    TextButton(
                                        onClick = { write({ engine.feelings.clearEmotion(emotion) }) },
                                        modifier = Modifier.semantics { contentDescription = "Clear ${emotion.word}" },
                                    ) { Text("×") }
                                }
                                LinearProgressIndicator(
                                    progress = { pulse.intensity.toFloat().coerceIn(0f, 1f) },
                                    modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp),
                                )
                                val cause = pulse.cause.ifBlank { pulse.manualReason.orEmpty() }.ifBlank { "No cause noted" }
                                Text("Cause: $cause", style = MaterialTheme.typography.bodySmall)
                                Text(fadeCountdown(pulse, config), style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }

                    // Needs with a marker for the notice threshold.
                    Text("Needs", style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(top = 8.dp))
                    CompanionNeed.entries.forEach { need ->
                        val level = (state.needs[need] ?: 0.0).takeIf { it.isFinite() }?.coerceIn(0.0, 1.0) ?: 0.0
                        val threshold = config.perNeed[need]?.threshold?.takeIf { it.isFinite() && it in 0.0..1.0 }
                            ?: config.needStrength.threshold
                        val needOn = config.needsOn && need in config.enabledNeeds
                        val status = when {
                            !needOn -> "off"
                            level >= threshold -> "above threshold"
                            else -> "below threshold"
                        }
                        Row(Modifier.fillMaxWidth().padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text(need.word.replaceFirstChar { it.uppercase() }, style = MaterialTheme.typography.labelLarge,
                                modifier = Modifier.weight(1f))
                            Text("${(level * 100).roundToInt()} of 100 · threshold ${(threshold * 100).roundToInt()} · $status",
                                style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        ThresholdBar(level.toFloat(), threshold.toFloat(), enabled = needOn)
                    }

                    // Active hurt banner.
                    if (friction != null) {
                        Card(
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer),
                            modifier = Modifier.fillMaxWidth().padding(top = 10.dp),
                        ) {
                            Column(Modifier.fillMaxWidth().padding(12.dp)) {
                                Text(
                                    if (friction.level >= 2) "Active hurt · serious" else "Active hurt · mild",
                                    style = MaterialTheme.typography.titleSmall,
                                    color = MaterialTheme.colorScheme.onErrorContainer,
                                )
                                if (friction.cause.isNotBlank()) {
                                    Text(friction.cause, style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onErrorContainer)
                                }
                                Text(
                                    PreferenceText.hurtEnds(engine.life.endsAt(friction), app.clock.zone()),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onErrorContainer,
                                    modifier = Modifier.padding(top = 2.dp),
                                )
                                Text("Repairs so far: ${friction.repairs}", style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onErrorContainer)
                                TextButton(onClick = {
                                    write({
                                        val prev = engine.life.records.friction()
                                        engine.life.records.saveFriction(null)
                                        engine.feelings.clearEmotion(Emotion.HURT)
                                        prev
                                    }) { prev ->
                                        messages.show("Active hurt cleared", "Undo") {
                                            write({
                                                if (prev != null) engine.life.records.saveFriction(prev)
                                                engine.feelings.refresh(app.clock.now())
                                            })
                                        }
                                    }
                                }) { Text("Clear") }
                            }
                        }
                    }

                    // Quick actions.
                    Text("Quick actions", style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(top = 10.dp))
                    ChipGroup {
                        OutlinedButton(onClick = {
                            nudgeEmotion = config.allowedEmotions.minByOrNull { it.ordinal }
                            nudgeIntensity = 0.75
                            nudgeReason = ""
                            nudgeRejected = false
                            nudgeOpen = true
                        }) { Text("Nudge feeling") }
                        TextButton(onClick = { recentOpen = true }) { Text("Recent changes") }
                        TextButton(onClick = { confirmReset = true }) { Text("Reset live state") }
                    }
                }
            }

            // 2. Presets strip.
            if (config.presets.isNotEmpty()) {
                Section("Presets")
                Row(
                    Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    config.presets.forEach { preset ->
                        FilterChip(
                            selected = currentPresetId == preset.id,
                            onClick = {
                                val before = engine.feelingsOverrides()
                                write({ engine.saveFeelingsOverrides(preset.overrides.copy(presetId = preset.id)) }) {
                                    messages.show("Applied ${preset.label}", "Undo") {
                                        write({ engine.saveFeelingsOverrides(before) })
                                    }
                                }
                            },
                            label = { Text(preset.label) },
                        )
                    }
                }
                config.presets.firstOrNull { it.id == currentPresetId }?.description?.takeIf { it.isNotBlank() }?.let { Note(it) }
            }

            // 3. Temperament and baseline (collapsed by default).
            var temperamentOpen by remember { mutableStateOf(false) }
            FeelingsSectionCard(
                title = "Temperament & Baseline",
                summary = temperamentSummary(if (temperamentOpen) temperamentDraft else config.temperament),
                expanded = temperamentOpen,
                onToggle = { temperamentOpen = !temperamentOpen },
            ) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text("Tag default: $usualMood", style = MaterialTheme.typography.labelLarge, modifier = Modifier.weight(1f))
                    if (config.hasTemperamentOverride) {
                        Text("Overridden", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                    }
                }
                SetBy("usualMood", card, tags, tagLedger)
                if (config.hasTemperamentOverride) {
                    Text("Custom temperament overrides tag default", style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(top = 4.dp))
                    TextButton(onClick = { save { it.copy(temperament = null) } }) { Text("Reset to tag default") }
                }
                Text(temperamentSummary(temperamentDraft), style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(vertical = 6.dp))
                FeelingsSlider(
                    label = "Baseline valence",
                    value = temperamentDraft.baselineValence,
                    range = -1f..1f,
                    valueText = signed2(temperamentDraft.baselineValence),
                    onChange = { v -> temperamentDraft = temperamentDraft.copy(baselineValence = v.coerceIn(-1.0, 1.0)) },
                    onCommit = { save { it.copy(temperament = temperamentDraft) } },
                )
                FeelingsSlider(
                    label = "Baseline energy",
                    value = temperamentDraft.baselineEnergy,
                    range = 0f..1f,
                    valueText = decimal2(temperamentDraft.baselineEnergy),
                    onChange = { v -> temperamentDraft = temperamentDraft.copy(baselineEnergy = v.coerceIn(0.0, 1.0)) },
                    onCommit = { save { it.copy(temperament = temperamentDraft) } },
                )
                FeelingsSlider(
                    label = "Baseline warmth",
                    value = temperamentDraft.baselineWarmth,
                    range = 0f..1f,
                    valueText = decimal2(temperamentDraft.baselineWarmth),
                    onChange = { v -> temperamentDraft = temperamentDraft.copy(baselineWarmth = v.coerceIn(0.0, 1.0)) },
                    onCommit = { save { it.copy(temperament = temperamentDraft) } },
                )
                FeelingsSlider(
                    label = "Steadiness",
                    value = temperamentDraft.steadiness,
                    range = 0f..1f,
                    valueText = decimal2(temperamentDraft.steadiness),
                    onChange = { v -> temperamentDraft = temperamentDraft.copy(steadiness = v.coerceIn(0.0, 1.0)) },
                    onCommit = { save { it.copy(temperament = temperamentDraft) } },
                )
                FeelingsSlider(
                    label = "Emotional range",
                    value = temperamentDraft.emotionalRange,
                    range = 0.2f..1f,
                    valueText = decimal2(temperamentDraft.emotionalRange),
                    onChange = { v -> temperamentDraft = temperamentDraft.copy(emotionalRange = v.coerceIn(0.2, 1.0)) },
                    onCommit = { save { it.copy(temperament = temperamentDraft) } },
                )
                FeelingsSlider(
                    label = "Reactivity",
                    value = temperamentDraft.reactivity,
                    range = 0.25f..2.5f,
                    valueText = decimal2(temperamentDraft.reactivity),
                    onChange = { v -> temperamentDraft = temperamentDraft.copy(reactivity = v.coerceIn(0.25, 2.5)) },
                    onCommit = { save { it.copy(temperament = temperamentDraft) } },
                )
                FeelingsSlider(
                    label = "Stress tolerance",
                    value = temperamentDraft.stressTolerance,
                    range = 0.25f..2f,
                    valueText = decimal2(temperamentDraft.stressTolerance),
                    onChange = { v -> temperamentDraft = temperamentDraft.copy(stressTolerance = v.coerceIn(0.25, 2.0)) },
                    onCommit = { save { it.copy(temperament = temperamentDraft) } },
                )
            }

            // 4. Expression and coping (collapsed by default).
            var expressionOpen by remember { mutableStateOf(false) }
            FeelingsSectionCard(
                title = "Expression & Coping",
                summary = expressionSummary(config),
                expanded = expressionOpen,
                onToggle = { expressionOpen = !expressionOpen },
            ) {
                Text("Expression mode", style = MaterialTheme.typography.labelLarge)
                ChipGroup {
                    ExpressionMode.entries.forEach { mode ->
                        FilterChip(
                            selected = config.expressionMode == mode,
                            onClick = { save { it.copy(expressionMode = mode) } },
                            label = { Text(expressionLabel(mode)) },
                        )
                    }
                }
                Note(expressionDescription(config.expressionMode))
                SwitchRow("Allow feelings in serious chats", config.allowInSeriousChats) { on ->
                    save { it.copy(allowInSeriousChats = on) }
                }
                var cooldown by remember(config.emotionCooldownReplies) { mutableStateOf(config.emotionCooldownReplies) }
                Text("Cool-down replies: $cooldown", style = MaterialTheme.typography.labelLarge,
                    modifier = Modifier.padding(top = 8.dp))
                Slider(
                    value = cooldown.toFloat(),
                    onValueChange = { cooldown = it.roundToInt().coerceIn(0, 6) },
                    onValueChangeFinished = {
                        if (cooldown != config.emotionCooldownReplies) {
                            save { it.copy(emotionCooldownReplies = cooldown) }
                        }
                    },
                    valueRange = 0f..6f,
                    steps = 5,
                    modifier = Modifier.fillMaxWidth(),
                )
                Note("How many replies skip naming feelings after one names them. 0 turns the pause off.")
                Text("Coping styles", style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(top = 6.dp))
                ChipGroup {
                    CopingStyle.entries.forEach { style ->
                        FilterChip(
                            selected = style in config.copingStyles,
                            onClick = {
                                save { current ->
                                    val currentStyles = engine.feelingsConfig().copingStyles
                                    current.copy(copingStyles = if (style in currentStyles) currentStyles - style else currentStyles + style)
                                }
                            },
                            label = { Text(copingLabel(style)) },
                        )
                    }
                }
                CopingNoteField(config.copingNote) { note -> save { it.copy(copingNote = note) } }
            }

            // Lower settings sections (Part B upgrades these in place).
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

            if (nudgeOpen) {
                val allowed = config.allowedEmotions.sortedBy { it.ordinal }
                val choice = nudgeEmotion?.takeIf { it in allowed } ?: allowed.firstOrNull()
                val feedback = if (nudgeReason.isBlank()) null else checkStudioReason(nudgeReason, pressurePatterns)
                AlertDialog(
                    onDismissRequest = { nudgeOpen = false },
                    title = { Text("Nudge feeling") },
                    text = {
                        Column(Modifier.verticalScroll(rememberScrollState())) {
                            if (!config.emotionsOn || allowed.isEmpty()) {
                                Note("Turn emotions on and allow at least one emotion first.")
                            } else {
                                Text("Emotion", style = MaterialTheme.typography.labelLarge)
                                ChipGroup {
                                    allowed.forEach { emotion ->
                                        FilterChip(
                                            selected = choice == emotion,
                                            onClick = { nudgeEmotion = emotion; nudgeRejected = false },
                                            label = { Text(emotion.word) },
                                        )
                                    }
                                }
                                Text("Intensity: ${decimal2(nudgeIntensity)}", style = MaterialTheme.typography.labelLarge,
                                    modifier = Modifier.padding(top = 8.dp))
                                Slider(
                                    value = nudgeIntensity.toFloat().coerceIn(0.1f, 1.0f),
                                    onValueChange = { nudgeIntensity = it.toDouble().coerceIn(0.1, 1.0) },
                                    valueRange = 0.1f..1.0f,
                                    modifier = Modifier.fillMaxWidth(),
                                )
                                OutlinedTextField(
                                    value = nudgeReason,
                                    onValueChange = { nudgeReason = it; nudgeRejected = false },
                                    label = { Text("Reason (optional)") },
                                    modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                                )
                                Text("When the feeling is included in a reply, the reason can guide it. Describe your companion or what happened, without addressing or blaming the other person.",
                                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                if (feedback != null) {
                                    Text(feedback, style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(top = 4.dp))
                                }
                                if (nudgeRejected) {
                                    Note("Couldn't set that feeling. Try describing what happened without blame or pressure, or leave the reason blank.")
                                }
                            }
                        }
                    },
                    confirmButton = {
                        TextButton(
                            enabled = config.emotionsOn && choice != null && feedback == null,
                            onClick = {
                                if (choice != null) {
                                    val submittedReason = nudgeReason
                                    val submittedIntensity = nudgeIntensity
                                    write({ engine.feelings.setEmotion(choice, submittedReason.trim(), submittedIntensity) }) { ok ->
                                        if (ok) {
                                            nudgeOpen = false
                                            nudgeReason = ""
                                            nudgeRejected = false
                                        } else {
                                            nudgeRejected = true
                                        }
                                    }
                                }
                            },
                        ) { Text("Set") }
                    },
                    dismissButton = { TextButton(onClick = { nudgeOpen = false }) { Text("Cancel") } },
                )
            }

            if (recentOpen) {
                val events = state.recentLog.takeLast(10).sortedByDescending { it.at }
                AlertDialog(
                    onDismissRequest = { recentOpen = false },
                    title = { Text("Recent changes") },
                    text = {
                        Column(Modifier.verticalScroll(rememberScrollState())) {
                            if (events.isEmpty()) Note("No changes logged yet.")
                            events.forEach { event ->
                                Text(event.label.ifBlank { event.emotion?.word ?: "Change" },
                                    style = MaterialTheme.typography.labelLarge)
                                val parts = buildList {
                                    event.emotion?.let { add(it.word) }
                                    if (event.delta != 0.0) add(signed2(event.delta))
                                    if (event.source.isNotBlank()) add(event.source.replace('_', ' '))
                                    add(eventTime.format(Date(event.at)))
                                }
                                Note(parts.joinToString(" · "))
                            }
                        }
                    },
                    confirmButton = { TextButton(onClick = { recentOpen = false }) { Text("Close") } },
                )
            }

            if (confirmReset) {
                AlertDialog(
                    onDismissRequest = { confirmReset = false },
                    title = { Text("Reset live state?") },
                    text = { Text("Clears active emotions, needs and recent changes right now. Feelings settings, presets and hurt stay as they are.") },
                    confirmButton = {
                        TextButton(onClick = {
                            confirmReset = false
                            write({ engine.feelings.resetLiveState() }) { messages.show("Live state reset") }
                        }) { Text("Reset live state") }
                    },
                    dismissButton = { TextButton(onClick = { confirmReset = false }) { Text("Cancel") } },
                )
            }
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

/** A tuning card that starts collapsed: a title, a live one-line summary and a tap to open. */
@Composable
internal fun FeelingsSectionCard(
    title: String,
    summary: String,
    expanded: Boolean,
    onToggle: () -> Unit,
    content: @Composable ColumnScope.() -> Unit,
) {
    Card(Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
        Column(Modifier.fillMaxWidth()) {
            Row(
                Modifier.fillMaxWidth().clickable(onClick = onToggle).padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text(title, style = MaterialTheme.typography.titleSmall)
                    if (summary.isNotBlank()) {
                        Text(summary, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                Text(if (expanded) "▾" else "▸", style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(start = 8.dp))
            }
            if (expanded) {
                Column(
                    Modifier.fillMaxWidth().padding(start = 12.dp, end = 12.dp, bottom = 12.dp),
                    content = content,
                )
            }
        }
    }
}

@Composable
private fun FeelingsSlider(
    label: String,
    value: Double,
    range: ClosedFloatingPointRange<Float>,
    valueText: String,
    onChange: (Double) -> Unit,
    onCommit: () -> Unit,
) {
    Column(Modifier.fillMaxWidth().padding(top = 6.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(label, style = MaterialTheme.typography.labelLarge)
            Text(valueText, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Slider(
            value = value.toFloat().coerceIn(range.start, range.endInclusive),
            onValueChange = { onChange(round2(it.toDouble()).coerceIn(range.start.toDouble(), range.endInclusive.toDouble())) },
            onValueChangeFinished = onCommit,
            valueRange = range,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

@Composable
private fun NumericBar(label: String, value: Double, word: String) {
    val clamped = value.takeIf { it.isFinite() }?.coerceIn(0.0, 1.0) ?: 0.0
    Column(Modifier.fillMaxWidth().padding(top = 8.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(label, style = MaterialTheme.typography.labelLarge)
            Text("${(clamped * 100).roundToInt()} of 100 · $word", style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        LinearProgressIndicator(progress = { clamped.toFloat() }, modifier = Modifier.fillMaxWidth().padding(top = 2.dp))
    }
}

@Composable
private fun ThresholdBar(value: Float, threshold: Float, enabled: Boolean) {
    BoxWithConstraints(Modifier.fillMaxWidth().padding(vertical = 2.dp).height(12.dp)) {
        Box(
            Modifier.align(Alignment.CenterStart).fillMaxWidth().height(6.dp).clip(RoundedCornerShape(3.dp))
                .background(MaterialTheme.colorScheme.surfaceVariant),
        )
        Box(
            Modifier.align(Alignment.CenterStart).fillMaxWidth(value.coerceIn(0f, 1f)).height(6.dp).clip(RoundedCornerShape(3.dp))
                .background(if (enabled) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline),
        )
        val markerX = (maxWidth - 2.dp) * threshold.coerceIn(0f, 1f)
        Box(
            Modifier.offset(x = markerX).width(2.dp).height(12.dp).background(MaterialTheme.colorScheme.error),
        )
    }
}

@Composable
private fun CopingNoteField(initial: String, onCommit: (String) -> Unit) {
    var text by remember(initial) { mutableStateOf(initial) }
    val latestText by rememberUpdatedState(text)
    val latestInitial by rememberUpdatedState(initial)
    val latestCommit by rememberUpdatedState(onCommit)
    DisposableEffect(Unit) { onDispose { if (latestText.trim() != latestInitial) latestCommit(latestText.trim()) } }
    Column(Modifier.fillMaxWidth().padding(top = 6.dp)) {
        OutlinedTextField(
            value = text,
            onValueChange = { if (it.length <= 240) text = it },
            label = { Text("Coping note") },
            placeholder = { Text("What helps when they're stressed (optional)") },
            minLines = 2,
            modifier = Modifier.fillMaxWidth(),
        )
        if (text.trim() != initial) {
            TextButton(onClick = { onCommit(text.trim()) }) { Text("Save note") }
        }
    }
}

private fun restingMoodTarget(config: FeelingsConfig, card: CharacterCard): Double =
    if (config.hasTemperamentOverride) config.temperament.baselineValence.coerceIn(-1.0, 1.0)
    else when (card.usualMood.trim().lowercase()) {
        "bright" -> 0.12
        "low-key" -> -0.12
        else -> 0.0
    }

private fun fadeCountdown(pulse: EmotionPulse, config: FeelingsConfig): String {
    if (!config.emotionsOn) return "Fades pause while emotions are off."
    if (pulse.intensity <= 0.08) return "Fading out now."
    val halfLife = (config.emotionHalfLifeHours * pulse.fadeScale.coerceAtLeast(0.01)).coerceAtLeast(0.01)
    val hours = halfLife * ln(pulse.intensity / 0.08) / ln(2.0)
    return when {
        hours < 1.0 / 60.0 -> "Fades in under a minute."
        hours < 1.0 -> "Fades in about ${(hours * 60).roundToInt()} min."
        hours < 48.0 -> "Fades in about ${String.format(Locale.US, "%.1f", hours)} h."
        else -> "Fades in about ${(hours / 24.0).roundToInt()} days."
    }
}

private fun sourceLabel(source: String): String = when (source) {
    "manual" -> "You"
    "chat" -> "Chat"
    "trigger" -> "Trigger"
    "life_event" -> "Life event"
    "storyline" -> "Storyline"
    "system" -> "System"
    else -> source.replace('_', ' ').trim().replaceFirstChar { it.uppercase() }.ifBlank { "System" }
}

private fun energyWord(value: Double): String = when {
    value < 0.3 -> "low"
    value < 0.55 -> "medium"
    else -> "good"
}

private fun stressWord(value: Double): String = when {
    value < 0.3 -> "calm"
    value < 0.65 -> "some pressure"
    else -> "high"
}

private fun expressionLabel(mode: ExpressionMode): String = when (mode) {
    ExpressionMode.SUBTLE -> "Subtle"
    ExpressionMode.NATURAL -> "Natural"
    ExpressionMode.EXPRESSIVE -> "Expressive"
}

private fun expressionDescription(mode: ExpressionMode): String = when (mode) {
    ExpressionMode.SUBTLE -> "Feelings stay a quiet background undertone and are rarely named."
    ExpressionMode.NATURAL -> "Tone, pacing and phrasing reflect how they feel without forcing it."
    ExpressionMode.EXPRESSIVE -> "They may name their feelings openly when it fits."
}

private fun expressionSummary(config: FeelingsConfig): String {
    val serious = if (config.allowInSeriousChats) "allowed in serious chats" else "not in serious chats"
    val count = config.copingStyles.size
    val coping = if (count == 0) "no coping style picked" else "$count coping ${if (count == 1) "style" else "styles"}"
    return "${expressionLabel(config.expressionMode)} · ${config.emotionCooldownReplies}-reply pause · $serious · $coping"
}

private fun copingLabel(style: CopingStyle): String = when (style) {
    CopingStyle.OPEN -> "Open"
    CopingStyle.GUARDED -> "Guarded"
    CopingStyle.HUMOR_DEFLECT -> "Humour"
    CopingStyle.DIRECT -> "Direct"
    CopingStyle.SUBTLE -> "Subtle"
    CopingStyle.WITHDRAW -> "Withdraw"
    CopingStyle.VENT_FIRST -> "Vent first"
}

private fun temperamentSummary(t: TemperamentConfig): String {
    val valence = when {
        t.baselineValence >= 0.25 -> "generally upbeat"
        t.baselineValence <= -0.25 -> "generally low-key"
        else -> "generally even"
    }
    val energy = when {
        t.baselineEnergy >= 0.7 -> "lively energy"
        t.baselineEnergy <= 0.4 -> "low energy"
        else -> "steady energy"
    }
    val warmth = when {
        t.baselineWarmth >= 0.75 -> "naturally warm"
        t.baselineWarmth <= 0.4 -> "reserved warmth"
        else -> "steady warmth"
    }
    val steady = when {
        t.steadiness >= 0.7 -> "hard to rattle"
        t.steadiness <= 0.4 -> "quick to shift"
        else -> "fairly steady"
    }
    val range = when {
        t.emotionalRange >= 0.9 -> "feels things fully"
        t.emotionalRange <= 0.55 -> "keeps feelings narrow"
        else -> "a moderate emotional range"
    }
    val react = when {
        t.reactivity >= 1.5 -> "reacts strongly"
        t.reactivity <= 0.75 -> "reacts gently"
        else -> "reacts moderately"
    }
    val tolerance = when {
        t.stressTolerance >= 1.4 -> "handles pressure well"
        t.stressTolerance <= 0.75 -> "feels pressure easily"
        else -> "handles usual pressure"
    }
    return "$valence, $energy, $warmth; $steady, $react, $range, $tolerance."
        .replaceFirstChar { it.uppercase() }
}

private fun round2(value: Double): Double = kotlin.math.round(value * 100.0) / 100.0

private fun signed2(value: Double): String = String.format(Locale.US, "%+.2f", value)

private fun decimal2(value: Double): String = String.format(Locale.US, "%.2f", value)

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
