package com.companionapp.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Card
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.companionapp.CompanionApp
import com.companionapp.core.CharacterCard
import com.companionapp.core.EditStyle
import com.companionapp.core.Tag
import com.companionapp.core.TagText
import com.companionapp.core.VoiceProfile
import com.companionapp.core.suggestVoiceStyleResult
import com.companionapp.core.suggestSampleResult
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

/**
 * How they text (step 20, flow F21): a Form with casing, length, emoji, laugh, pet phrases, samples, the
 * two Never fields, and Their pace (reply pace, texts first, fixes their own typos) beside Edits teach
 * their style. Each pace value names the tag that set it. Save writes the card and any change to Edits
 * teach their style together; bible edits with knock-on effects go through Check what this changes.
 */
@Composable
fun HowTheyTextScreen(app: CompanionApp, onBack: () -> Unit, onCheck: () -> Unit, onHistory: () -> Unit,
                      onOpenOutreachSettings: (() -> Unit)? = null) {
    val version by app.store.changes.collectAsState()
    val engine = app.engine
    val saved = remember(version) { engine.character() }
    val savedTeach = remember(version) { app.settings().editsTeachStyle }
    val outreachOn = remember(version) { app.settings().outreach }
    val messages = LocalBottomMessages.current
    var c by remember { mutableStateOf(saved) }
    var teach by remember { mutableStateOf(savedTeach) }
    val dirty = c != saved || teach != savedTeach
    var saving by remember { mutableStateOf<String?>(null) }
    val v = c.voice
    val tags = remember { engine.behaviour().tags.tags }
    val tagLedger = remember(version) { com.companionapp.core.TagEffects.read(app.store) }
    fun changed(update: (VoiceProfile) -> VoiceProfile) { c = c.copy(voice = update(v)) }

    fun save() {
        if (saving != null || !dirty) return
        val before = saved
        val after = c
        val ev = engine.evolution
        val edits = ev.bibleEdits(before, after)
        val saveSettings = { if (teach != savedTeach) app.saveSettings(app.settings().copy(editsTeachStyle = teach)) }
        fun saveDirect() {
            val changed = after != before
            if (changed) {
                try {
                    checkNotNull(ev.saveCardAndRoutine(after, null, "", "How they text"))
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    messages.show("Couldn't save. Your changes are still here. Try again.")
                    return
                }
            }
            try {
                saveSettings()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                messages.show(if (changed) "Card saved. Try saving settings again." else "Couldn't save settings. Try again.")
                return
            }
            if (c == after) c = engine.character()
            if (changed) messages.show("Saved", "See history") { onHistory() }
            else messages.show("Settings saved")
        }
        if (edits.isEmpty()) { saveDirect(); return }
        saving = "Working out what else this touches…"
        app.scope.launch {
            val result = try {
                Result.success(ev.draftFromEdits(edits, "Edited in How they text", cardAfter = after))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Result.failure(e)
            }
            val draft = result.getOrNull()
            saving = null
            when {
                // Round 4, A5a: failed consequence analysis is not a silent unconditional save.
                result.isFailure -> messages.show((result.exceptionOrNull()?.let(com.companionapp.core.RoleText::callProblem) ?: "Couldn't check what this changes.") + " Nothing was saved.", "Retry") { save() }
                draft == null -> saveDirect()
                draft.effects.isNotEmpty() -> {
                    try { saveSettings() } catch (e: CancellationException) { throw e } catch (_: Exception) {
                        messages.show("Card saved. Try saving settings again.")
                    }
                    onCheck()
                }
                else -> {
                    val cs = runCatching { ev.applyDraft(draft.id) }.getOrNull()
                    if (cs == null) messages.show("Couldn't save that. Try again.")
                    else {
                        var settingsSaved = true
                        try { saveSettings() } catch (e: CancellationException) { throw e } catch (_: Exception) {
                            settingsSaved = false
                            messages.show("Card saved. Try saving settings again.")
                        }
                        c = engine.character()
                        if (settingsSaved) messages.show("Saved", "See history") { onHistory() }
                    }
                }
            }
        }
    }

    FormScreen(
        title = "How they text",
        onBack = onBack,
        dirty = dirty,
        onSave = ::save,
        saveEnabled = saving == null,
        saving = saving != null,
    ) {
        saving?.let { Note(it) }
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = 40.dp)) {
            Section("Voice")
            Text("Casing", style = MaterialTheme.typography.labelLarge)
            ChipGroup {
                listOf("normal", "mostly-lowercase", "lowercase").forEach { cs ->
                    FilterChip(selected = v.casing == cs, onClick = { changed { it.copy(casing = cs) } }, label = { Text(cs) })
                }
            }
            WordRangeField(
                minWords = v.usualWordsMin,
                maxWords = v.usualWordsMax,
                maxBubbles = v.maxBubbles,
                onMinChange = { n -> changed { it.copy(usualWordsMin = n) } },
                onMaxChange = { n -> changed { it.copy(usualWordsMax = n) } },
                onBubblesChange = { n -> changed { it.copy(maxBubbles = n) } },
                showBubbles = true,
            )
            val suggestionScope = rememberCoroutineScope()
            SuggestField("How they laugh in text", v.laugh, { changed { p -> p.copy(laugh = it) } },
                hint = "haha, lol, hahaha, 😂", scope = suggestionScope,
                suggestResult = { shown ->
                    engine.suggestVoiceStyleResult(laugh = true, current = v.laugh, shown = shown, draft = c)
                },
                suggest = null)
            SuggestField("Emoji they use", v.emoji, { changed { p -> p.copy(emoji = it) } },
                scope = suggestionScope,
                suggestResult = { shown ->
                    engine.suggestVoiceStyleResult(laugh = false, current = v.emoji, shown = shown, draft = c)
                },
                suggest = null)
            Text("How often they use emoji: " + TagText.shareText(v.emojiRate), style = MaterialTheme.typography.labelLarge)
            Slider(
                value = (v.emojiRate * 100).toFloat().coerceIn(0f, 100f),
                onValueChange = { x -> changed { it.copy(emojiRate = x.toInt().coerceIn(0, 100) / 100.0) } },
                valueRange = 0f..100f,
            )
            Field("Phrases that are theirs (comma separated)", v.petPhrases, { changed { p -> p.copy(petPhrases = it) } }, minLines = 2)
            SwitchRow("Ends messages with a full stop", v.endsWithFullStop) { on -> changed { it.copy(endsWithFullStop = on) } }
            Field("Anything else about how they write", v.notes, { changed { p -> p.copy(notes = it) } }, minLines = 2)

            Section("Sample messages")
            Note("Forty to sixty is ideal; a dozen is a fine start. One per line. Tag a line with its situation, like [banter], [comfort], [annoyed], [affection], [busy], [goodnight].")
            var rawText by rememberSaveable { mutableStateOf(true) }
            SwitchRow("Raw text", rawText) { rawText = it }
            if (rawText) {
                SuggestField("Samples", c.samples, { c = c.copy(samples = it) }, minLines = 8,
                    scope = suggestionScope,
                    suggestResult = { shown -> engine.suggestSampleResult(c.samples, shown, draft = c) },
                    suggest = null)
            } else {
                SampleCards(c.samples) { c = c.copy(samples = it) }
            }
            NeverFields(c) { c = it }

            Section("Their pace")
            Text("How quickly they usually reply", style = MaterialTheme.typography.labelLarge)
            ChipGroup {
                listOf("quick" to "Quick", "steady" to "Steady", "slow" to "Slow", "patchy" to "Patchy").forEach { (key, label) ->
                    FilterChip(selected = c.replyPace.ifBlank { "steady" } == key, onClick = { c = c.copy(replyPace = key) }, label = { Text(label) })
                }
            }
            SetBy("replyPace", c, tags, tagLedger)
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text("How often they text first", style = MaterialTheme.typography.labelLarge,
                    modifier = Modifier.weight(1f))
                if (!outreachOn) RuleBadge("Off in Settings")
            }
            if (!outreachOn) {
                TextButton(onClick = { onOpenOutreachSettings?.invoke() }) { Text("Messages they start") }
            }
            ChipGroup {
                listOf("rarely" to "Rarely", "sometimes" to "Sometimes", "often" to "Often").forEach { (key, label) ->
                    FilterChip(selected = c.textsFirst.ifBlank { "sometimes" } == key, onClick = { c = c.copy(textsFirst = key) }, label = { Text(label) })
                }
            }
            SetBy("textsFirst", c, tags, tagLedger)
            SwitchRow("Fix their own typos", c.fixTypos.ifBlank { "on" } != "off") { on -> c = c.copy(fixTypos = if (on) "on" else "off") }
            SetBy("fixTypos", c, tags, tagLedger)
            Note("These are their habits. The app's limits (pacing on or off, quiet hours, at most this many a day) stay in Settings.")
            Text("Edits teach their style", style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(top = 8.dp))
            ChipGroup {
                EditStyle.values().forEach { strength ->
                    FilterChip(selected = teach == strength, onClick = { teach = strength }, label = { Text(strength.label) })
                }
            }
            LearningFromFeedback(app, version)
            MonthlyCheck(app, version)
        }
    }
}

/**
 * Does it still sound like them? (step 23, flow F21), the monthly check moved from Shape and grow: the
 * three scores with a plain sentence each, the examples, and Check now.
 */
@Composable
private fun MonthlyCheck(app: CompanionApp, version: Long) {
    val ev = app.engine.evolution
    val r = remember(version) { ev.lastConsistency() }
    val c = app.engine.behaviour().evolution
    var running by remember { mutableStateOf(false) }
    var outcome by remember { mutableStateOf<String?>(null) }
    Section("Does it still sound like them?")
    Note("Once a month their recent messages are compared with who they are, to catch them going bland or drifting into agreeing with you. It runs by itself; Check now runs it early.")
    if (r == null) Note("Not checked yet. This needs a few weeks of chat first.")
    r?.let {
        Text(if (it.worrying(c)) "Worth a look" else "Sounds like them", style = MaterialTheme.typography.titleSmall)
        Note("Checked " + whenText(it.at))
        CheckScore("Sounds like the character", it.voice, "How much their recent messages sound like them.")
        CheckScore("Gone bland", it.flattened, "How much they've gone flat and generic.")
        CheckScore("Agreeing with you too much", it.agreeing, "How much they've drifted into just agreeing with you.")
        if (it.notes.isNotBlank()) Text(it.notes, modifier = Modifier.padding(top = 6.dp))
        if (it.examples.isNotEmpty()) {
            Note("Examples")
            it.examples.forEach { ex -> Note("\u201c$ex\u201d") }
        }
        if (it.worrying(c)) Note("Adding more sample messages, especially ones where they disagree or tease, usually helps.")
    }
    OutlinedButton(enabled = !running, modifier = Modifier.padding(top = 8.dp), onClick = {
        running = true
        outcome = null
        app.scope.launch {
            outcome = try {
                if (ev.checkConsistency() == null) "Not enough of their messages yet." else "Checked."
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                com.companionapp.core.RoleText.callProblem(e) ?: "Couldn't check right now. Try again."
            } finally {
                running = false
            }
        }
    }) { Text(if (running) "Reading recent messages…" else "Check now") }
    outcome?.let { Note(it) }
}

@Composable
private fun CheckScore(label: String, value: Double, meaning: String) {
    Column(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
        Text("$label: ${(value * 100).toInt()} of 100", style = MaterialTheme.typography.labelLarge)
        LinearProgressIndicator(progress = { value.toFloat().coerceIn(0f, 1f) },
            modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp))
        Note(meaning)
    }
}

/** "Set by: Night owl" under a pace value, or nothing when no picked tag sets it. */
@Composable
internal fun SetBy(key: String, card: CharacterCard, tags: List<Tag>, ledger: com.companionapp.core.TagLedger? = null) {
    val setter = TagText.tagSetting(card, key, tags, ledger)
    if (setter != null) Note("Set by: $setter")
}

/** Words they never use and Things they don't do, each with its one-line explanation. */
@Composable
internal fun NeverFields(card: CharacterCard, onChange: (CharacterCard) -> Unit) {
    NeverCallMeField(card, onChange)
    RuleSection("Words they never use", RuleBadges.HARD_FILTER)
    Note("Any sentence holding one of these words is dropped before it's sent. One per line.")
    Field("Words they never use", card.neverWords, { onChange(card.copy(neverWords = it)) }, minLines = 2)
    RuleSection("Things they don't do", RuleBadges.GUIDANCE)
    Note("Guidance they follow, never a filter. One per line.")
    Field("Things they don't do", card.neverDo, { onChange(card.copy(neverDo = it)) }, minLines = 3)
}

private val sampleTagPattern = Regex("""^\s*\[([^\]]+)]\s*(.*)$""")

private fun parseSampleLine(line: String): Pair<String, String> {
    val match = sampleTagPattern.matchEntire(line) ?: return "" to line
    return match.groupValues[1].trim() to match.groupValues[2]
}

private fun sampleLine(tag: String, text: String): String {
    val clean = tag.trim().trim('[', ']').trim()
    return if (clean.isEmpty()) text else "[$clean] $text"
}

/** Collapsible per-sample cards; each line is kept as its `[tag] text` raw form. */
@Composable
private fun SampleCards(samples: String, onChange: (String) -> Unit) {
    val lines = remember(samples) {
        if (samples.isBlank()) emptyList() else samples.trimEnd().split('\n')
    }
    var open by rememberSaveable { mutableStateOf<Int?>(null) }
    var adding by rememberSaveable { mutableStateOf(false) }
    fun write(next: List<String>) = onChange(next.joinToString("\n"))
    if (lines.isEmpty() && !adding) Note("No sample messages yet.")
    lines.forEachIndexed { index, line ->
        SampleCard(
            line = line,
            expanded = open == index,
            onToggle = { open = if (open == index) null else index },
            onChange = { value ->
                val next = lines.toMutableList()
                next[index] = value
                write(next)
            },
            onRemove = {
                open = null
                write(lines.filterIndexed { i, _ -> i != index })
            },
        )
    }
    if (adding) {
        SampleCard(
            line = "",
            expanded = true,
            onToggle = { adding = false },
            onChange = { value ->
                if (value.isNotBlank()) {
                    adding = false
                    open = lines.size
                    write(lines + value)
                }
            },
            onRemove = { adding = false },
        )
    }
    TextButton(onClick = { adding = true; open = null }) { Text("Add a sample message") }
}

@Composable
private fun SampleCard(
    line: String,
    expanded: Boolean,
    onToggle: () -> Unit,
    onChange: (String) -> Unit,
    onRemove: () -> Unit,
) {
    val (tag, text) = remember(line) { parseSampleLine(line) }
    Card(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
        Column(Modifier.fillMaxWidth()) {
            Row(
                Modifier.fillMaxWidth().clickable(onClick = onToggle).padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    if (line.isBlank()) "New sample message" else line,
                    style = MaterialTheme.typography.bodyLarge,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Text(if (expanded) "▾" else "▸", style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(start = 8.dp))
            }
            if (expanded) {
                Column(Modifier.padding(start = 12.dp, end = 12.dp, bottom = 12.dp)) {
                    Field("When would they say this? (optional)", tag, { onTag ->
                        onChange(sampleLine(onTag, text))
                    })
                    Field("Message", text, { onText ->
                        onChange(sampleLine(tag, onText))
                    })
                    TextButton(onClick = onRemove) { Text("Remove") }
                }
            }
        }
    }
}
