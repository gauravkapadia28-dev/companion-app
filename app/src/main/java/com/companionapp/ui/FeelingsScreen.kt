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
import com.companionapp.core.EmotionGroup
import com.companionapp.core.EmotionPulse
import com.companionapp.core.ExpressionMode
import com.companionapp.core.FeelingStrength
import com.companionapp.core.FeelingTrigger
import com.companionapp.core.FeelingsConfig
import com.companionapp.core.FeelingsOverrides
import com.companionapp.core.FrictionTuning
import com.companionapp.core.InnerState
import com.companionapp.core.NeedTuning
import com.companionapp.core.PerEmotionTuning
import com.companionapp.core.PreferenceText
import com.companionapp.core.SafetyFloor
import com.companionapp.core.StanceRule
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

            // Lower tuning sections: all start collapsed, and advanced options sit behind one toggle.
            var advancedOpen by remember { mutableStateOf(false) }
            var emotionsExpanded by remember { mutableStateOf(false) }
            var moodExpanded by remember { mutableStateOf(false) }
            var needsExpanded by remember { mutableStateOf(false) }
            var triggersExpanded by remember { mutableStateOf(false) }
            var frictionExpanded by remember { mutableStateOf(false) }
            var biasesExpanded by remember { mutableStateOf(false) }
            var tuneEmotion by remember { mutableStateOf<Emotion?>(null) }
            var triggerEditorOpen by remember { mutableStateOf(false) }
            var editingTrigger by remember { mutableStateOf<FeelingTrigger?>(null) }

            SwitchRow("Advanced tuning", advancedOpen) { advancedOpen = it }
            Note("Shows per-emotion tuning and response biases.")

            // Emotions: master switch, strength, fade, and 26 emotions grouped into 5 cards.
            val allowedEmotions = config.allowedEmotions
            val emotionsSummary = when {
                !config.emotionsOn -> "Off"
                else -> "${strengthWord(config.emotionStrength)} · ${durationText(config.emotionHalfLifeHours)} · " +
                    "${allowedEmotions.size} of ${Emotion.entries.size} on"
            }
            FeelingsSectionCard(
                title = "Emotions",
                summary = emotionsSummary,
                expanded = emotionsExpanded,
                onToggle = { emotionsExpanded = !emotionsExpanded },
            ) {
                SwitchRow("Short-lived emotions", config.emotionsOn) { on -> save { it.copy(emotionsOn = on) } }
                if (config.emotionsOn) {
                    Text("Emotion strength", style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(top = 6.dp))
                    ChipGroup {
                        FeelingStrength.entries.forEach { strength ->
                            FilterChip(
                                selected = config.emotionStrength == strength,
                                onClick = { save { it.copy(emotionStrength = strength) } },
                                label = { Text(strengthWord(strength)) },
                            )
                        }
                    }
                    TuningSlider(
                        label = "How fast emotions fade",
                        value = config.emotionHalfLifeHours,
                        range = 0.5f..18f,
                        valueText = { "fades after about ${durationText(it)}" },
                        onCommit = { v -> save { it.copy(emotionHalfLifeHours = v) } },
                    )
                    Note("Emotion half-life: shorter fades faster, longer holds feelings near.")
                    EmotionGroup.entries.forEach { group ->
                        val groupEmotions = Emotion.entries.filter { it.group == group }
                        EmotionGroupCard(
                            group = group,
                            emotions = groupEmotions,
                            allowed = config.allowedEmotions,
                            advanced = advancedOpen,
                            onSetAllowed = { emotion, on ->
                                save { cur ->
                                    val current = engine.feelingsConfig().allowedEmotions
                                    val next = if (on) current + emotion else current - emotion
                                    if (next.isEmpty()) cur else cur.copy(allowedEmotions = next)
                                }
                            },
                            onGroupAll = { on ->
                                save { cur ->
                                    val current = engine.feelingsConfig().allowedEmotions
                                    val next = if (on) current + groupEmotions else current - groupEmotions
                                    if (next.isEmpty()) cur else cur.copy(allowedEmotions = next)
                                }
                            },
                            onTune = { emotion -> tuneEmotion = emotion },
                        )
                    }
                    Note("At least one emotion stays on.")
                }
            }

            // Mood inertia.
            val moodSummary = when {
                !config.moodOn -> "Off"
                else -> "${strengthWord(config.moodStrength)} · lasts ${durationText(config.moodHalfLifeHours)}"
            }
            FeelingsSectionCard(
                title = "Mood Inertia",
                summary = moodSummary,
                expanded = moodExpanded,
                onToggle = { moodExpanded = !moodExpanded },
            ) {
                SwitchRow("Underlying mood", config.moodOn) { on -> save { it.copy(moodOn = on) } }
                if (config.moodOn) {
                    Text("Mood strength", style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(top = 6.dp))
                    ChipGroup {
                        FeelingStrength.entries.forEach { strength ->
                            FilterChip(
                                selected = config.moodStrength == strength,
                                onClick = { save { it.copy(moodStrength = strength) } },
                                label = { Text(strengthWord(strength)) },
                            )
                        }
                    }
                    TuningSlider(
                        label = "How long mood lasts",
                        value = config.moodHalfLifeHours,
                        range = 12f..336f,
                        valueText = { durationText(it) },
                        onCommit = { v -> save { it.copy(moodHalfLifeHours = v) } },
                    )
                    Note("Mood settles toward their resting temperament over this half-life.")
                }
            }

            // Needs and energy.
            val needsSummary = if (!config.needsOn) "Off" else
                "${strengthWord(config.needStrength)} · ${config.enabledNeeds.size} of ${CompanionNeed.entries.size} on"
            FeelingsSectionCard(
                title = "Needs & Energy",
                summary = needsSummary,
                expanded = needsExpanded,
                onToggle = { needsExpanded = !needsExpanded },
            ) {
                SwitchRow("Needs", config.needsOn) { on -> save { it.copy(needsOn = on) } }
                if (config.needsOn) {
                    Text("Need strength", style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(top = 6.dp))
                    ChipGroup {
                        FeelingStrength.entries.forEach { strength ->
                            FilterChip(
                                selected = config.needStrength == strength,
                                onClick = { save { it.copy(needStrength = strength) } },
                                label = { Text(strengthWord(strength)) },
                            )
                        }
                    }
                    CompanionNeed.entries.forEach { need ->
                        val tuning = config.perNeed[need] ?: NeedTuning(buildHours = defaultBuildHours(need))
                        val needOn = need in config.enabledNeeds && tuning.enabled
                        NeedTuningRow(
                            need = need,
                            tuning = tuning,
                            enabled = needOn,
                            defaultThreshold = config.needStrength.threshold,
                            onToggleEnabled = { on ->
                                save { cur ->
                                    val effective = engine.feelingsConfig()
                                    val current = effective.perNeed[need]
                                        ?: NeedTuning(buildHours = defaultBuildHours(need))
                                    val enabledNeeds = if (on) effective.enabledNeeds + need else effective.enabledNeeds - need
                                    cur.copy(
                                        enabledNeeds = enabledNeeds,
                                        perNeed = effective.perNeed + (need to current.copy(enabled = on)),
                                    )
                                }
                            },
                            onUpdate = { change ->
                                save { cur ->
                                    val effective = engine.feelingsConfig()
                                    val current = effective.perNeed[need]
                                        ?: NeedTuning(buildHours = defaultBuildHours(need))
                                    cur.copy(perNeed = effective.perNeed + (need to change(current)))
                                }
                            },
                        )
                    }
                }
            }

            // Triggers and sensitivities.
            val triggerList = config.triggers
            val triggerSummary = if (triggerList.isEmpty()) "None" else
                "${triggerList.count { it.enabled }} of ${triggerList.size} on"
            FeelingsSectionCard(
                title = "Triggers & Sensitivities",
                summary = triggerSummary,
                expanded = triggersExpanded,
                onToggle = { triggersExpanded = !triggersExpanded },
            ) {
                if (triggerList.isEmpty()) {
                    Note("No custom triggers yet. Add a phrase or keyword that nudges a feeling or mood.")
                }
                triggerList.forEach { trigger ->
                    Column(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(trigger.phrase.ifBlank { trigger.id }, style = MaterialTheme.typography.labelLarge)
                                Note(triggerDescription(trigger))
                            }
                            Switch(
                                checked = trigger.enabled,
                                onCheckedChange = { on ->
                                    save { cur ->
                                        val current = engine.feelingsConfig().triggers
                                        cur.copy(triggers = current.map { if (it.id == trigger.id) it.copy(enabled = on) else it })
                                    }
                                },
                                modifier = Modifier.semantics {
                                    contentDescription = "Enable trigger ${trigger.phrase.ifBlank { trigger.id }}"
                                },
                            )
                        }
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                            TextButton(onClick = { editingTrigger = trigger; triggerEditorOpen = true }) { Text("Edit") }
                            TextButton(onClick = {
                                write({
                                    val before = engine.feelingsConfig().triggers
                                    engine.saveFeelingsOverrides(
                                        (engine.feelingsOverrides() ?: FeelingsOverrides()).copy(
                                            triggers = before.filterNot { it.id == trigger.id },
                                        ),
                                    )
                                    before
                                }) { before ->
                                    messages.show("Trigger deleted", "Undo") {
                                        write({
                                            engine.saveFeelingsOverrides(
                                                (engine.feelingsOverrides() ?: FeelingsOverrides()).copy(triggers = before),
                                            )
                                        })
                                    }
                                }
                            }) { Text("Delete") }
                        }
                    }
                }
                OutlinedButton(
                    onClick = { editingTrigger = null; triggerEditorOpen = true },
                    modifier = Modifier.padding(top = 6.dp),
                ) { Text("Add trigger") }
            }

            // Hurt and making up: friction overrides plus legacy settings.friction kept in step.
            val settings = remember(version) { app.settings() }
            val frictionTuning = config.friction
            val frictionOn = settings.friction && frictionTuning.enabled
            fun saveFriction(change: (FrictionTuning) -> FrictionTuning) {
                val base = frictionTuning.copy(enabled = frictionOn)
                write({
                    val current = engine.feelingsOverrides() ?: FeelingsOverrides()
                    val next = change(base)
                    engine.saveFeelingsOverrides(current.copy(friction = next))
                    app.saveSettings(app.settings().copy(friction = next.enabled))
                    next
                })
            }
            val frictionSummary = if (!frictionOn) "Off" else
                "Mild ${durationText(frictionTuning.mildHours)} · max ${durationText(frictionTuning.maxHours)} · " +
                    frictionModeLabel(frictionTuning.outreachFrictionMode)
            FeelingsSectionCard(
                title = "Hurt & Making Up",
                summary = frictionSummary,
                expanded = frictionExpanded,
                onToggle = { frictionExpanded = !frictionExpanded },
            ) {
                SwitchRow(
                    "Let them get a little hurt when something you say gives them a reason (it fades, or you talk it through)",
                    frictionOn,
                ) { on -> saveFriction { it.copy(enabled = on) } }
                if (frictionOn) {
                    Text("Spontaneous messages while hurt", style = MaterialTheme.typography.labelLarge,
                        modifier = Modifier.padding(top = 6.dp))
                    ChipGroup {
                        listOf(
                            "pause_affectionate" to "Pause affectionate",
                            "pause_all" to "Pause all spontaneous",
                            "allow_gentle" to "Allow gentle",
                        ).forEach { (mode, label) ->
                            FilterChip(
                                selected = frictionTuning.outreachFrictionMode == mode,
                                onClick = { saveFriction { it.copy(outreachFrictionMode = mode) } },
                                label = { Text(label) },
                            )
                        }
                    }
                    Note("Pause affectionate is the default: warm outreach waits, ordinary news can still arrive.")
                    TuningSlider(
                        label = "Hurt sensitivity",
                        value = frictionTuning.sensitivity,
                        range = 0.25f..2f,
                        valueText = { "${decimal2(it)}x" },
                        onCommit = { v -> saveFriction { it.copy(sensitivity = v) } },
                    )
                    TuningSlider(
                        label = "Mild hurt lasts",
                        value = frictionTuning.mildHours,
                        range = 1f..48f,
                        valueText = { durationText(it) },
                        onCommit = { v -> saveFriction { it.copy(mildHours = v) } },
                    )
                    TuningSlider(
                        label = "Longest any hurt lasts",
                        value = frictionTuning.maxHours,
                        range = 4f..96f,
                        valueText = { durationText(it) },
                        onCommit = { v -> saveFriction { it.copy(maxHours = v) } },
                    )
                    TuningSlider(
                        label = "Raise a hurt after",
                        value = frictionTuning.raiseAfterHours,
                        range = 0.5f..24f,
                        valueText = { durationText(it) },
                        onCommit = { v -> saveFriction { it.copy(raiseAfterHours = v) } },
                    )
                    TuningSlider(
                        label = "Heal after raising it",
                        value = frictionTuning.healAfterRaisedHours,
                        range = 1f..48f,
                        valueText = { durationText(it) },
                        onCommit = { v -> saveFriction { it.copy(healAfterRaisedHours = v) } },
                    )
                    TuningSlider(
                        label = "Partial repair share",
                        value = frictionTuning.partialRepairShare,
                        range = 0.1f..0.9f,
                        valueText = { decimal2(it) },
                        onCommit = { v -> saveFriction { it.copy(partialRepairShare = v) } },
                    )
                    TuningSlider(
                        label = "Apology responsiveness",
                        value = frictionTuning.apologyResponsiveness,
                        range = 0.5f..2f,
                        valueText = { "${decimal2(it)}x" },
                        onCommit = { v -> saveFriction { it.copy(apologyResponsiveness = v) } },
                    )
                    TuningSlider(
                        label = "Afterglow after making up",
                        value = frictionTuning.afterglowHours,
                        range = 0f..24f,
                        valueText = { durationText(it) },
                        onCommit = { v -> saveFriction { it.copy(afterglowHours = v) } },
                    )
                    NoteTextField(
                        label = "Repair style note",
                        initial = frictionTuning.repairStyleNote,
                        placeholder = "How they like to make up (optional)",
                        onCommit = { note -> saveFriction { it.copy(repairStyleNote = note) } },
                    )
                }
            }

            // Response biases: advanced only, displayed in plain English.
            if (advancedOpen) {
                val stanceRules = config.stanceRules
                val biasesSummary = if (stanceRules.isEmpty()) "None" else
                    "${stanceRules.count { it.enabled }} of ${stanceRules.size} on"
                FeelingsSectionCard(
                    title = "Response Biases",
                    summary = biasesSummary,
                    expanded = biasesExpanded,
                    onToggle = { biasesExpanded = !biasesExpanded },
                ) {
                    Note("Rules that nudge how they respond based on feelings, needs and the moment.")
                    if (stanceRules.isEmpty()) Note("No response rules are set.")
                    stanceRules.forEach { rule ->
                        ResponseBiasRow(
                            rule = rule,
                            onToggle = { on ->
                                save { cur ->
                                    val current = engine.feelingsConfig().stanceRules
                                    cur.copy(stanceRules = current.map {
                                        if (it.id == rule.id) it.copy(enabled = on) else it
                                    })
                                }
                            },
                            onWeight = { weight ->
                                save { cur ->
                                    val current = engine.feelingsConfig().stanceRules
                                    cur.copy(stanceRules = current.map {
                                        if (it.id == rule.id) it.copy(weight = weight) else it
                                    })
                                }
                            },
                        )
                    }
                    if (stanceRules.isNotEmpty()) {
                        OutlinedButton(
                            onClick = { save { it.copy(stanceRules = null) } },
                            modifier = Modifier.padding(top = 6.dp),
                        ) { Text("Reset") }
                    }
                }
            }

            tuneEmotion?.let { emotion ->
                val tuning = config.perEmotion[emotion] ?: PerEmotionTuning()
                PerEmotionTuneDialog(
                    emotion = emotion,
                    tuning = tuning,
                    defaultThreshold = config.emotionStrength.threshold,
                    onDismiss = { tuneEmotion = null },
                    onSave = { updated ->
                        write({
                            val current = engine.feelingsConfig().perEmotion
                            val next = if (updated == null) current - emotion else current + (emotion to updated)
                            engine.saveFeelingsOverrides(
                                (engine.feelingsOverrides() ?: FeelingsOverrides()).copy(perEmotion = next),
                            )
                        }) { tuneEmotion = null }
                    },
                )
            }

            if (triggerEditorOpen) {
                TriggerDialog(
                    initial = editingTrigger,
                    onDismiss = { triggerEditorOpen = false },
                    onSave = { saved ->
                        write({
                            val current = engine.feelingsConfig().triggers
                            val next = if (current.any { it.id == saved.id }) {
                                current.map { if (it.id == saved.id) saved else it }
                            } else current + saved
                            engine.saveFeelingsOverrides(
                                (engine.feelingsOverrides() ?: FeelingsOverrides()).copy(triggers = next),
                            )
                        }) { triggerEditorOpen = false }
                    },
                )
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
                    write({ engine.saveFeelingsOverrides(FeelingsOverrides(feelingTaxonomyVersion = 2)) }) {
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

private fun strengthWord(strength: FeelingStrength): String =
    strength.word.replaceFirstChar { it.uppercase() }

private fun durationText(hours: Double): String = when {
    hours < 1.0 -> "${(hours * 60).roundToInt()} min"
    hours % 1.0 == 0.0 -> "${hours.roundToInt()} h"
    else -> String.format(Locale.US, "%.1f h", hours)
}

private fun defaultBuildHours(need: CompanionNeed): Double = when (need) {
    CompanionNeed.CONNECTION -> 40.0
    CompanionNeed.REST -> 22.0
    CompanionNeed.NOVELTY -> 72.0
    CompanionNeed.AUTONOMY -> 48.0
}

private fun frictionModeLabel(mode: String): String = when (mode) {
    "pause_all" -> "Pause all spontaneous"
    "allow_gentle" -> "Allow gentle"
    else -> "Pause affectionate"
}

private fun triggerDescription(trigger: FeelingTrigger): String {
    val parts = buildList {
        if (trigger.keywords.isNotEmpty()) add("keywords: ${trigger.keywords.joinToString(", ")}")
        val emotion = trigger.emotion
        if (emotion == null) add("mood only") else add("feels ${emotion.word} at ${decimal2(trigger.strength)}")
        if (trigger.valenceDelta != 0.0) add("mood ${signed2(trigger.valenceDelta)}")
        trigger.needEffect?.let { add("${it.word} ${signed2(trigger.needDelta)}") }
        if (!trigger.enabled) add("off")
    }
    return parts.joinToString(" · ")
}

private fun stanceRulePlainEnglish(rule: StanceRule): String {
    val stance = rule.stance.replace('_', ' ').trim().ifBlank { "respond" }
        .replaceFirstChar { it.uppercase() }
    val parts = buildList {
        if (rule.situation.isNotEmpty()) add("when ${rule.situation.joinToString(" or ")}")
        if (rule.tone.isNotEmpty()) add("in a ${rule.tone.joinToString(" or ")} tone")
        if (rule.mattersMin != 0 || rule.mattersMax != 5) add("when it matters ${rule.mattersMin}–${rule.mattersMax}")
        if (rule.stage.isNotEmpty()) add("at the ${rule.stage.joinToString(" or ")} stage")
        if (rule.relationshipKinds.isNotEmpty()) add("with ${rule.relationshipKinds.joinToString(" or ")}")
        if (rule.availability.isNotEmpty()) add("when ${rule.availability.joinToString(" or ").lowercase().replace('_', ' ')}")
        if (rule.hourFrom != null || rule.hourTo != null) {
            add("between ${rule.hourFrom ?: 0}:00 and ${rule.hourTo ?: 23}:00")
        }
        rule.needsFollowUp?.let { add(if (it) "when follow-up is needed" else "when no follow-up is needed") }
        rule.friction?.let { add(if (it) "while there is hurt between you" else "when there is no hurt between you") }
        if (rule.mood.isNotEmpty()) add("when mood is ${rule.mood.joinToString(" or ")}")
        if (rule.needs.isNotEmpty()) add("when needing ${rule.needs.joinToString(" or ") { it.word }}")
        if (rule.energyBand.isNotEmpty()) add("when energy is ${rule.energyBand.joinToString(" or ")}")
        rule.stressHigh?.let { add(if (it) "when stress is high" else "when stress is not high") }
    }
    val condition = if (parts.isEmpty()) "in any moment" else parts.joinToString(", ")
    return "${if (rule.enabled) "" else "Off · "}$stance $condition."
}

@Composable
private fun TuningSlider(
    label: String,
    value: Double,
    range: ClosedFloatingPointRange<Float>,
    valueText: (Double) -> String,
    onCommit: (Double) -> Unit,
) {
    var draft by remember(value) { mutableStateOf(value) }
    Column(Modifier.fillMaxWidth().padding(top = 6.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(label, style = MaterialTheme.typography.labelLarge)
            Text(valueText(draft), style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Slider(
            value = draft.toFloat().coerceIn(range.start, range.endInclusive),
            onValueChange = {
                draft = round2(it.toDouble()).coerceIn(range.start.toDouble(), range.endInclusive.toDouble())
            },
            onValueChangeFinished = { if (draft != value) onCommit(draft) },
            valueRange = range,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

@Composable
private fun NoteTextField(label: String, initial: String, placeholder: String, onCommit: (String) -> Unit) {
    var text by remember(initial) { mutableStateOf(initial) }
    val latestText by rememberUpdatedState(text)
    val latestInitial by rememberUpdatedState(initial)
    val latestCommit by rememberUpdatedState(onCommit)
    DisposableEffect(Unit) { onDispose { if (latestText.trim() != latestInitial) latestCommit(latestText.trim()) } }
    Column(Modifier.fillMaxWidth().padding(top = 6.dp)) {
        OutlinedTextField(
            value = text,
            onValueChange = { if (it.length <= 240) text = it },
            label = { Text(label) },
            placeholder = { Text(placeholder) },
            minLines = 2,
            modifier = Modifier.fillMaxWidth(),
        )
        if (text.trim() != initial) {
            TextButton(onClick = { onCommit(text.trim()) }) { Text("Save note") }
        }
    }
}

@Composable
private fun EmotionGroupCard(
    group: EmotionGroup,
    emotions: List<Emotion>,
    allowed: Set<Emotion>,
    advanced: Boolean,
    onSetAllowed: (Emotion, Boolean) -> Unit,
    onGroupAll: (Boolean) -> Unit,
    onTune: (Emotion) -> Unit,
) {
    var open by remember(group) { mutableStateOf(false) }
    val onCount = emotions.count { it in allowed }
    Card(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
        Column(Modifier.fillMaxWidth()) {
            Row(
                Modifier.fillMaxWidth().clickable { open = !open }.padding(horizontal = 10.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(group.label, style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                Surface(
                    shape = RoundedCornerShape(50),
                    color = MaterialTheme.colorScheme.secondaryContainer,
                    modifier = Modifier.padding(end = 6.dp),
                ) {
                    Text(
                        "$onCount of ${emotions.size} on",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 1.dp),
                    )
                }
                Text(if (open) "▾" else "▸", style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (open) {
                Column(Modifier.fillMaxWidth().padding(start = 10.dp, end = 10.dp, bottom = 10.dp)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        TextButton(onClick = { onGroupAll(true) }) { Text("All") }
                        TextButton(onClick = { onGroupAll(false) }) { Text("None") }
                    }
                    ChipGroup {
                        emotions.forEach { emotion ->
                            val on = emotion in allowed
                            FilterChip(
                                selected = on,
                                onClick = { onSetAllowed(emotion, !on) },
                                label = { Text(emotion.word) },
                            )
                        }
                    }
                    if (advanced) {
                        Note("Per-emotion tuning")
                        ChipGroup {
                            emotions.forEach { emotion ->
                                TextButton(onClick = { onTune(emotion) }) { Text("Tune ${emotion.word}") }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun NeedTuningRow(
    need: CompanionNeed,
    tuning: NeedTuning,
    enabled: Boolean,
    defaultThreshold: Double,
    onToggleEnabled: (Boolean) -> Unit,
    onUpdate: (((NeedTuning) -> NeedTuning) -> Unit),
) {
    var expanded by remember(need) { mutableStateOf(false) }
    val label = need.word.replaceFirstChar { it.uppercase() }
    Column(Modifier.fillMaxWidth().padding(top = 6.dp)) {
        Row(
            Modifier.fillMaxWidth().clickable { expanded = !expanded }.padding(vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text(label, style = MaterialTheme.typography.titleSmall)
                Text(
                    "${if (enabled) "On" else "Off"} · builds in ${durationText(tuning.buildHours)} · target ${decimal2(tuning.target)}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Text(if (expanded) "▾" else "▸", style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        SwitchRow("$label need on", enabled) { onToggleEnabled(it) }
        if (expanded) {
            TuningSlider(
                label = "Time to build",
                value = tuning.buildHours,
                range = 4f..168f,
                valueText = { durationText(it) },
                onCommit = { v -> onUpdate { it.copy(buildHours = v) } },
            )
            TuningSlider(
                label = "Recovery factor",
                value = tuning.recoveryFactor,
                range = 0f..1f,
                valueText = { decimal2(it) },
                onCommit = { v -> onUpdate { it.copy(recoveryFactor = v) } },
            )
            TuningSlider(
                label = "Target level",
                value = tuning.target,
                range = 0f..1f,
                valueText = { decimal2(it) },
                onCommit = { v -> onUpdate { it.copy(target = v) } },
            )
            val threshold = tuning.threshold ?: defaultThreshold
            TuningSlider(
                label = "Notice threshold",
                value = threshold,
                range = 0f..1f,
                valueText = { "${(it * 100).roundToInt()}%" },
                onCommit = { v -> onUpdate { it.copy(threshold = v) } },
            )
        }
    }
}

@Composable
private fun PerEmotionTuneDialog(
    emotion: Emotion,
    tuning: PerEmotionTuning,
    defaultThreshold: Double,
    onDismiss: () -> Unit,
    onSave: (PerEmotionTuning?) -> Unit,
) {
    var sensitivity by remember(emotion, tuning) { mutableStateOf(tuning.sensitivity) }
    var decayScale by remember(emotion, tuning) { mutableStateOf(tuning.decayScale) }
    var threshold by remember(emotion, tuning) { mutableStateOf(tuning.surfaceThreshold ?: defaultThreshold) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Tune ${emotion.word}") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Text("Sensitivity ${decimal2(sensitivity)}x", style = MaterialTheme.typography.labelLarge)
                Slider(
                    value = sensitivity.toFloat().coerceIn(0.2f, 2.5f),
                    onValueChange = { sensitivity = round2(it.toDouble()).coerceIn(0.2, 2.5) },
                    valueRange = 0.2f..2.5f,
                    modifier = Modifier.fillMaxWidth(),
                )
                Text("Decay scale ${decimal2(decayScale)}x", style = MaterialTheme.typography.labelLarge)
                Slider(
                    value = decayScale.toFloat().coerceIn(0.25f, 4.0f),
                    onValueChange = { decayScale = round2(it.toDouble()).coerceIn(0.25, 4.0) },
                    valueRange = 0.25f..4.0f,
                    modifier = Modifier.fillMaxWidth(),
                )
                Text("Surface threshold ${decimal2(threshold)}", style = MaterialTheme.typography.labelLarge)
                Slider(
                    value = threshold.toFloat().coerceIn(0.15f, 0.9f),
                    onValueChange = { threshold = round2(it.toDouble()).coerceIn(0.15, 0.9) },
                    valueRange = 0.15f..0.90f,
                    modifier = Modifier.fillMaxWidth(),
                )
                Note("Sensitivity scales how strongly this emotion reacts. Decay scales how long it lasts. " +
                    "The threshold is the intensity needed before it shows in replies.")
            }
        },
        confirmButton = {
            TextButton(onClick = {
                onSave(PerEmotionTuning(
                    sensitivity = round2(sensitivity),
                    decayScale = round2(decayScale),
                    surfaceThreshold = round2(threshold),
                ))
            }) { Text("Save") }
        },
        dismissButton = {
            Row {
                TextButton(onClick = { onSave(null) }) { Text("Reset") }
                TextButton(onClick = onDismiss) { Text("Cancel") }
            }
        },
    )
}

@Composable
private fun TriggerDialog(
    initial: FeelingTrigger?,
    onDismiss: () -> Unit,
    onSave: (FeelingTrigger) -> Unit,
) {
    val base = remember(initial) {
        initial ?: FeelingTrigger(id = "trg_${java.util.UUID.randomUUID()}", phrase = "")
    }
    var phrase by remember(initial) { mutableStateOf(base.phrase) }
    var keywordsText by remember(initial) { mutableStateOf(base.keywords.joinToString(", ")) }
    var emotion by remember(initial) { mutableStateOf(base.emotion) }
    var valenceDelta by remember(initial) { mutableStateOf(base.valenceDelta) }
    var strength by remember(initial) { mutableStateOf(base.strength) }
    var needEffect by remember(initial) { mutableStateOf(base.needEffect) }
    var needDelta by remember(initial) { mutableStateOf(base.needDelta) }
    var enabled by remember(initial) { mutableStateOf(base.enabled) }
    val parsedKeywords = keywordsText.split(',', '\n').map { it.trim() }.filter { it.isNotEmpty() }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (initial == null) "Add trigger" else "Edit trigger") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                OutlinedTextField(
                    value = phrase,
                    onValueChange = { phrase = it },
                    label = { Text("Phrase") },
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = keywordsText,
                    onValueChange = { keywordsText = it },
                    label = { Text("Keywords (comma separated)") },
                    modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                )
                Text("Emotion", style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(top = 8.dp))
                ChipGroup {
                    FilterChip(
                        selected = emotion == null,
                        onClick = { emotion = null },
                        label = { Text("Mood only") },
                    )
                    Emotion.entries.forEach { e ->
                        FilterChip(
                            selected = emotion == e,
                            onClick = { emotion = e },
                            label = { Text(e.word) },
                        )
                    }
                }
                Note(if (emotion == null) "Mood only shifts mood, not a named emotion." else
                    "Adds ${emotion?.word.orEmpty()} when the phrase or keyword is said.")
                Text("Valence shift ${signed2(valenceDelta)}", style = MaterialTheme.typography.labelLarge,
                    modifier = Modifier.padding(top = 8.dp))
                Slider(
                    value = valenceDelta.toFloat().coerceIn(-1f, 1f),
                    onValueChange = { valenceDelta = round2(it.toDouble()).coerceIn(-1.0, 1.0) },
                    valueRange = -1f..1f,
                    modifier = Modifier.fillMaxWidth(),
                )
                Text("Strength ${decimal2(strength)}", style = MaterialTheme.typography.labelLarge)
                Slider(
                    value = strength.toFloat().coerceIn(0f, 1f),
                    onValueChange = { strength = round2(it.toDouble()).coerceIn(0.0, 1.0) },
                    valueRange = 0f..1f,
                    modifier = Modifier.fillMaxWidth(),
                )
                Text("Need impact", style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(top = 8.dp))
                ChipGroup {
                    FilterChip(
                        selected = needEffect == null,
                        onClick = { needEffect = null },
                        label = { Text("None") },
                    )
                    CompanionNeed.entries.forEach { n ->
                        FilterChip(
                            selected = needEffect == n,
                            onClick = { needEffect = n },
                            label = { Text(n.word) },
                        )
                    }
                }
                if (needEffect != null) {
                    Text("Need change ${signed2(needDelta)}", style = MaterialTheme.typography.labelLarge,
                        modifier = Modifier.padding(top = 6.dp))
                    Slider(
                        value = needDelta.toFloat().coerceIn(-1f, 1f),
                        onValueChange = { needDelta = round2(it.toDouble()).coerceIn(-1.0, 1.0) },
                        valueRange = -1f..1f,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                SwitchRow("Enabled", enabled) { enabled = it }
            }
        },
        confirmButton = {
            TextButton(
                enabled = phrase.isNotBlank() || parsedKeywords.isNotEmpty(),
                onClick = {
                    onSave(base.copy(
                        phrase = phrase.trim(),
                        keywords = parsedKeywords,
                        emotion = emotion,
                        valenceDelta = round2(valenceDelta),
                        strength = round2(strength),
                        needEffect = needEffect,
                        needDelta = if (needEffect != null) round2(needDelta) else 0.0,
                        enabled = enabled,
                    ))
                },
            ) { Text("Save") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

@Composable
private fun ResponseBiasRow(rule: StanceRule, onToggle: (Boolean) -> Unit, onWeight: (Double) -> Unit) {
    Column(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(
                stanceRulePlainEnglish(rule),
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.weight(1f),
            )
            Switch(
                checked = rule.enabled,
                onCheckedChange = onToggle,
                modifier = Modifier.semantics { contentDescription = "Enable response bias ${rule.id}" },
            )
        }
        TuningSlider(
            label = "Weight",
            value = rule.weight,
            range = 0.1f..3f,
            valueText = { "${decimal2(it)}x" },
            onCommit = onWeight,
        )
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
