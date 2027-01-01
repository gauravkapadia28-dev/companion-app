package com.companionapp.ui

import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.FilterChip
import androidx.compose.material3.InputChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.companionapp.CompanionApp
import com.companionapp.Images
import com.companionapp.core.AppearanceSheet
import com.companionapp.core.CharacterCard
import com.companionapp.core.CharacterPreset
import com.companionapp.core.ExamplePresets
import com.companionapp.core.FieldValue
import com.companionapp.core.ImageSanitiser
import com.companionapp.core.ModelNames
import com.companionapp.core.PicturePrompt
import com.companionapp.core.ProviderRole
import com.companionapp.core.ProviderServices
import com.companionapp.core.RoleText
import com.companionapp.core.SuggestErrors
import com.companionapp.core.SuggestResult
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/** Earlier versions of a field, opened as a small list under it, each with Use this. */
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
                    Note("was until $date \u00b7 ${earlier.source}")
                }
                TextButton(onClick = { onUse(earlier.value) }) { Text("Use this") }
            }
        }
    }
}

/** A short subtitle for tags that also suggest a setting change. */
private fun tagEffectHint(keys: Set<String>): String? = when {
    keys.isEmpty() -> null
    "sleepShift" in keys -> "moves hours"
    "phoneAway" in keys -> "sets phone away"
    "replyPace" in keys -> "adjusts pace"
    "textsFirst" in keys -> "changes who texts first"
    "usualMood" in keys -> "adjusts mood"
    "emojiRate" in keys -> "sets emoji share"
    "usualWordsMax" in keys -> "sets message length"
    "fixTypos" in keys -> "sets typo fixing"
    else -> "changes a setting"
}

@Composable
private fun TagChipLabel(label: String, hint: String?) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(label)
        if (hint != null) {
            Text(
                hint,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(start = 4.dp),
            )
        }
    }
}

/** The tag picker: chosen tags as removable chips, Find a tag, suggestions, Suggest tags, Add as my own, Show clashing tags too, Suggest more. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun PersonalityTags(app: CompanionApp, card: CharacterCard, onTagsChange: ((String) -> String) -> Unit) {
    val vocab = app.engine.tagVocab
    val tags = card.tags
    val picked = vocab.parse(tags)
    var query by remember { mutableStateOf("") }
    var showAll by remember { mutableStateOf(false) }
    // An in-flight request keeps its own result state if the picked tags change.
    var suggested by remember(query) { mutableStateOf<List<String>>(emptyList()) }
    var suggesting by remember { mutableStateOf(false) }
    var problem by remember { mutableStateOf<String?>(null) }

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

    fun hintFor(label: String): String? = tagEffectHint(vocab.byLabel(label)?.sets?.keys.orEmpty())

    fun suggest(ask: String) {
        if (suggesting) return
        suggesting = true
        problem = null
        suggested = emptyList()
        app.scope.launch(Dispatchers.Main) {
            try {
                when (val res = app.engine.tagAssist.suggestResult(card, ask, picked)) {
                    is SuggestResult.Ok -> {
                        suggested = res.value
                        if (res.value.isEmpty()) problem = "No new tags this time."
                    }
                    else -> {
                        problem = SuggestErrors.userMessage(res)
                        suggested = emptyList()
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                problem = RoleText.callProblem(e) ?: SuggestErrors.NETWORK_MESSAGE
                suggested = emptyList()
            } finally {
                suggesting = false
            }
        }
    }

    Column(Modifier.padding(top = 8.dp)) {
        Text("Personality tags")
        Note("Tap to add. Tags that clash with ones you've picked are hidden. A small label like \"adjusts pace\" or \"moves hours\" means the tag also suggests a setting change; you choose whether to apply it.")
        if (picked.isNotEmpty()) {
            FlowRow {
                picked.forEach { label ->
                    InputChip(selected = true, onClick = { remove(label) },
                        label = { TagChipLabel(label, hintFor(label)) },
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
                    FilterChip(selected = false, onClick = { add(label) },
                        label = { TagChipLabel(label, hintFor(label)) },
                        modifier = Modifier.padding(end = 8.dp))
                }
            }
        }
        val helpService = app.roles.assignment(ProviderRole.HELP)?.let { ProviderServices.byId(it.service) }
        Note("Suggest tags uses ${helpService?.name ?: "In-app help"} and makes a small paid call that counts toward today's cap.")
        if (q.isNotEmpty() && chips.isEmpty()) {
            FlowRow {
                AssistChip(onClick = { suggest(q) }, enabled = !suggesting,
                    label = { Text(if (suggesting) "Thinking\u2026" else "Suggest tags for '$q'") },
                    modifier = Modifier.padding(end = 8.dp))
                AssistChip(onClick = { add(q) }, label = { Text("Add '$q' as my own") },
                    modifier = Modifier.padding(end = 8.dp))
            }
        }
        problem?.let { Note(it) }
        val remainingSuggested = suggested.filter { s -> picked.none { it.equals(s, ignoreCase = true) } }
        if (remainingSuggested.isNotEmpty()) {
            FlowRow {
                remainingSuggested.forEach { label ->
                    FilterChip(selected = false, onClick = { add(label) },
                        label = { TagChipLabel(label, hintFor(label)) },
                        modifier = Modifier.padding(end = 8.dp))
                }
            }
        }
        Row {
            TextButton(onClick = { showAll = !showAll }) {
                Text(if (showAll) "Hide clashing tags" else "Show clashing tags too")
            }
            TextButton(onClick = { suggest("") }, enabled = !suggesting) {
                Text(if (suggesting) "Thinking\u2026" else "Suggest more")
            }
        }
    }
}

private const val PRESET_MUSE_MODEL = "meta/muse-image-2"
private const val PRESET_FLUX_MODEL = "black-forest-labs/flux-3-1-image"

private class DecodedPreviewTake(
    val model: String,
    val bytes: ByteArray?,
    val bitmap: ImageBitmap?,
    val problem: String?,
    val costUsd: Double?,
)

private fun presetVoicePreview(card: CharacterCard): String {
    val voice = card.voice
    val parts = mutableListOf<String>()
    parts += "Voice: ${voice.usualWordsMin}\u2013${voice.usualWordsMax} words"
    if (voice.casing.isNotBlank()) parts += voice.casing
    if (voice.maxBubbles > 0) parts += "up to ${voice.maxBubbles} bubbles"
    if (voice.emoji.isNotBlank()) parts += "emoji ${voice.emoji}"
    if (voice.petPhrases.isNotBlank()) parts += "says \u201c${voice.petPhrases}\u201d"
    return parts.joinToString(" \u00b7 ")
}

/**
 * Preset gallery: search and quick tag filters over [ExamplePresets.ALL], with an optional
 * OpenRouter portrait preview that only makes a paid call after an explicit confirm tap.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PresetPickerDialog(
    app: CompanionApp,
    onDismiss: () -> Unit,
    onSelect: (CharacterCard, keptPortraitPath: String?) -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val presets = ExamplePresets.ALL
    var query by remember { mutableStateOf("") }
    var activeTag by remember { mutableStateOf<String?>(null) }
    var openPreset by remember { mutableStateOf<String?>(null) }
    var selectedModels by remember { mutableStateOf(listOf(PRESET_MUSE_MODEL, PRESET_FLUX_MODEL)) }
    var generating by remember { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }
    var previewError by remember { mutableStateOf<String?>(null) }
    var refusedReason by remember { mutableStateOf<String?>(null) }
    var takes by remember { mutableStateOf<List<DecodedPreviewTake>>(emptyList()) }
    var notTried by remember { mutableStateOf<String?>(null) }
    var chosenIndex by remember { mutableStateOf(0) }
    var requestToken by remember { mutableStateOf(0) }

    val quickTags = remember {
        val all = presets.flatMap { it.tags }.map { it.trim() }.filter { it.isNotEmpty() }
        val counts = all.groupingBy { it.lowercase() }.eachCount()
        counts.entries.sortedWith(compareByDescending<Map.Entry<String, Int>> { it.value }.thenBy { it.key })
            .take(10)
            .mapNotNull { entry -> all.firstOrNull { it.equals(entry.key, ignoreCase = true) } }
    }
    val modelChoices = listOf(
        listOf(PRESET_MUSE_MODEL) to "$PRESET_MUSE_MODEL [1 image]",
        listOf(PRESET_FLUX_MODEL) to "$PRESET_FLUX_MODEL [1 image]",
        listOf(PRESET_MUSE_MODEL, PRESET_FLUX_MODEL) to "Both [2 images]",
    )
    val needle = query.trim()
    val shown = presets.filter { preset ->
        val tagMatches = activeTag == null || preset.tags.any { it.equals(activeTag, ignoreCase = true) }
        val haystack = listOf(
            preset.card.name, preset.tagline, preset.card.city, preset.card.work,
            preset.tags.joinToString(", "), preset.card.voice.petPhrases,
        ).joinToString(" ")
        tagMatches && (needle.isEmpty() || haystack.contains(needle, ignoreCase = true))
    }

    fun clearPreview() {
        requestToken += 1
        generating = false
        saving = false
        previewError = null
        refusedReason = null
        takes = emptyList()
        notTried = null
        chosenIndex = 0
    }

    fun generatePreview(preset: CharacterPreset) {
        if (generating || saving) return
        val keyProblem = app.roles.problem(ProviderRole.CHAT)
        if (keyProblem != null) {
            previewError = keyProblem
            return
        }
        if (app.engine.imageMaker.stop() != null) {
            previewError = app.engine.imageMaker.stopNotice()
            return
        }
        if (selectedModels.isEmpty()) return
        val token = ++requestToken
        generating = true
        previewError = null
        refusedReason = null
        takes = emptyList()
        notTried = null
        chosenIndex = 0
        scope.launch {
            try {
                val sheet = AppearanceSheet.line(preset.card, app.behaviour.options)
                val outcome = PicturePrompt.build(
                    sheet,
                    "Head-and-shoulders natural portrait, relaxed neutral expression, soft daylight",
                    preset.card.age,
                    listOf(preset.card.name, preset.card.city),
                )
                when (outcome) {
                    is ImageSanitiser.Outcome.Refused -> {
                        if (token == requestToken) refusedReason = outcome.reason
                    }
                    is ImageSanitiser.Outcome.Ok -> {
                        val picture = withContext(Dispatchers.IO) {
                            app.engine.imageMaker.makeSinglePreview(outcome.prompt, selectedModels)
                        }
                        val decoded = withContext(Dispatchers.IO) {
                            picture.takes.map { take ->
                                val bytes = take.bytes
                                DecodedPreviewTake(
                                    model = take.model,
                                    bytes = bytes,
                                    bitmap = bytes?.let { BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap() },
                                    problem = take.problem,
                                    costUsd = take.costUsd,
                                )
                            }
                        }
                        if (token == requestToken) {
                            takes = decoded
                            notTried = picture.notTried
                            chosenIndex = decoded.indexOfFirst { it.bytes != null && it.bitmap != null }.coerceAtLeast(0)
                        }
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (token == requestToken) {
                    previewError = RoleText.callProblem(e)
                        ?: e.message?.takeIf { it.isNotBlank() }
                        ?: "Couldn't make that portrait preview."
                }
            } finally {
                if (token == requestToken) generating = false
            }
        }
    }

    fun keepPortrait(preset: CharacterPreset, chosenTake: DecodedPreviewTake) {
        val bytes = chosenTake.bytes ?: return
        if (saving) return
        val token = ++requestToken
        saving = true
        previewError = null
        scope.launch {
            try {
                val path = withContext(Dispatchers.IO) {
                    Images.saveGenerated(context, bytes, "gen_preset_")
                }
                if (token == requestToken) {
                    if (path != null) onSelect(preset.card, path)
                    else previewError = "Couldn't save the portrait. Try again."
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                if (token == requestToken) previewError = "Couldn't save the portrait. Try again."
            } finally {
                if (token == requestToken) saving = false
            }
        }
    }

    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surface) {
            Column(Modifier.fillMaxSize()) {
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        "Choose an example",
                        style = MaterialTheme.typography.titleLarge,
                        modifier = Modifier.weight(1f).padding(start = 8.dp),
                    )
                    TextButton(onClick = onDismiss) { Text("Close") }
                }
                Column(
                    Modifier.weight(1f).verticalScroll(rememberScrollState())
                        .padding(horizontal = 16.dp).padding(bottom = 32.dp),
                ) {
                    Note("Pick a ready-made character to start from. Generating a portrait preview is optional and only happens when you confirm; opening or scrolling this list makes no network calls.")
                    Field("Search presets", query, { query = it }, hint = "name, city, trait, work\u2026")
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(selected = activeTag == null, onClick = { activeTag = null }, label = { Text("All") })
                        quickTags.forEach { tag ->
                            FilterChip(
                                selected = activeTag.equals(tag, ignoreCase = true),
                                onClick = { activeTag = if (activeTag.equals(tag, ignoreCase = true)) null else tag },
                                label = { Text(tag) },
                            )
                        }
                    }
                    if (shown.isEmpty()) Note("No presets match that search.")
                    shown.forEach { preset ->
                        Card(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
                            Column(Modifier.padding(12.dp)) {
                                Text(preset.card.name, style = MaterialTheme.typography.titleMedium)
                                Text(preset.tagline, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(
                                    presetVoicePreview(preset.card),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    TextButton(
                                        enabled = !generating && !saving,
                                        onClick = { onSelect(preset.card, null) },
                                    ) { Text("Use preset without portrait") }
                                    TextButton(
                                        enabled = !generating && !saving,
                                        onClick = {
                                            if (openPreset == preset.id) {
                                                openPreset = null
                                                clearPreview()
                                            } else {
                                                openPreset = preset.id
                                                clearPreview()
                                            }
                                        },
                                    ) { Text("Generate portrait preview") }
                                }
                                if (openPreset == preset.id) {
                                    Card(Modifier.fillMaxWidth().padding(top = 8.dp)) {
                                        Column(Modifier.padding(12.dp)) {
                                            Text(
                                                "Portrait preview with OpenRouter",
                                                style = MaterialTheme.typography.titleSmall,
                                            )
                                            Note("Optional. Nothing is sent until you confirm, and browsing presets makes no network calls.")
                                            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                                modelChoices.forEach { (models, label) ->
                                                    FilterChip(
                                                        selected = selectedModels == models,
                                                        enabled = !generating && !saving,
                                                        onClick = { selectedModels = models },
                                                        label = { Text(label) },
                                                    )
                                                }
                                            }
                                            val priceRows = selectedModels.map { modelId ->
                                                val cached = app.engine.imageMaker.cachedPriceUsd(modelId)
                                                val priceText = if (cached != null) {
                                                    "$" + String.format(Locale.US, "%.2f", cached)
                                                } else {
                                                    "up to $0.05"
                                                }
                                                Triple(modelId, cached, priceText)
                                            }
                                            priceRows.forEach { (modelId, cached, priceText) ->
                                                Note("$modelId: $priceText per image" +
                                                    if (cached != null) " (cached listed price)" else " (no cached price; maximum per image)")
                                            }
                                            val allCached = priceRows.all { it.second != null }
                                            val estimateUsd = priceRows.sumOf { it.second ?: 0.05 }
                                            val totalText = (if (allCached) "" else "up to ") + "$" +
                                                String.format(Locale.US, "%.2f", estimateUsd)
                                            Note("Cached/estimated cost: $totalText for ${selectedModels.size} ${if (selectedModels.size == 1) "image" else "images"}. The listed price is checked again only when you confirm.")
                                            Note("OpenRouter privacy: ${ProviderServices.OPENROUTER.mayKeep}")
                                            Note("Safe visual details only: an adult portrait from the appearance sheet; never chats, names, contact details, or explicit content.")
                                            val keyProblem = app.roles.problem(ProviderRole.CHAT)
                                            if (keyProblem != null) {
                                                Note("$keyProblem.")
                                                Note("Add OpenRouter key under Settings > Keys to generate portrait previews.")
                                            }
                                            val stop = app.engine.imageMaker.stop()
                                            if (stop != null) {
                                                Note(app.engine.imageMaker.stopNotice(stop) ?: "Picture making is stopped until you turn it back on in Settings > Pictures.")
                                            }
                                            previewError?.let { Note(it) }
                                            refusedReason?.let { Note(it) }
                                            notTried?.let { Note(it) }
                                            Button(
                                                enabled = !generating && !saving && keyProblem == null && stop == null && selectedModels.isNotEmpty(),
                                                onClick = { generatePreview(preset) },
                                            ) { Text(if (generating) "Generating\u2026" else "Confirm portrait preview") }
                                            if (takes.isNotEmpty()) {
                                                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                                    takes.forEachIndexed { index, take ->
                                                        Column {
                                                            val bitmap = take.bitmap
                                                            if (bitmap != null) {
                                                                Image(
                                                                    bitmap = bitmap,
                                                                    contentDescription = "Portrait preview from ${ModelNames.friendly(take.model)}",
                                                                    contentScale = ContentScale.Crop,
                                                                    modifier = Modifier.size(140.dp),
                                                                )
                                                                FilterChip(
                                                                    selected = chosenIndex == index,
                                                                    onClick = { chosenIndex = index },
                                                                    label = { Text(ModelNames.friendly(take.model)) },
                                                                )
                                                            } else {
                                                                val why = take.problem ?: if (take.bytes == null) "it didn't make a picture" else "its picture couldn't be decoded"
                                                                Note("Couldn't make a take with ${ModelNames.friendly(take.model)}: $why")
                                                            }
                                                            take.costUsd?.let { cost ->
                                                                Note("Cost: $" + String.format(Locale.US, "%.2f", cost))
                                                            }
                                                        }
                                                    }
                                                }
                                                val chosenTake = takes.getOrNull(chosenIndex)?.takeIf { it.bytes != null && it.bitmap != null }
                                                Button(
                                                    enabled = chosenTake != null && !saving && !generating,
                                                    onClick = { chosenTake?.let { keepPortrait(preset, it) } },
                                                ) { Text(if (saving) "Saving\u2026" else "Use preset & keep portrait") }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

/** A sample character to rewrite, used by Start from an example in first run and Who they are. */
object ExampleCharacter {
    val card: CharacterCard get() = ExamplePresets.ALL.first().card
}
