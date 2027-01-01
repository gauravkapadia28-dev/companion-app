package com.companionapp.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material3.Card
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.companionapp.CompanionApp
import com.companionapp.core.Exclusions
import com.companionapp.core.Memory
import com.companionapp.core.MemoryEditDraft
import com.companionapp.core.MemoryText
import com.companionapp.core.Role
import com.companionapp.core.Words
import com.companionapp.core.isGuess
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt

private val day = SimpleDateFormat("d MMM yyyy", Locale.getDefault())
private val timeOfDay = SimpleDateFormat("d MMM, HH:mm", Locale.getDefault())
private const val FILTER_ALL = "all"
private const val FILTER_PINNED = "pinned"

private data class SummarySource(val isMessage: Boolean, val id: Long, val excerpt: String?)

/**
 * What they remember (step 22, flow F13): a search box and wrapping filter chips, each card showing the
 * memory, who it is about and how sure they are today in plain words. + opens Tell them something to
 * remember; the overflow holds Summaries, Forgotten on purpose and How they remember.
 */
@Composable
fun MemoryScreen(app: CompanionApp, onBack: () -> Unit, focus: String? = null,
                 onOpen: (Long) -> Unit = {}, onSummaries: () -> Unit = {},
                 onForgotten: () -> Unit = {}, onHow: () -> Unit = {}) {
    val version by app.store.changes.collectAsState()
    var query by rememberSaveable { mutableStateOf(focus.orEmpty()) }
    var filter by rememberSaveable { mutableStateOf(FILTER_ALL) }
    var tagFilter by rememberSaveable { mutableStateOf<String?>(null) }
    var showAllTags by rememberSaveable { mutableStateOf(false) }
    var adding by remember { mutableStateOf(false) }
    val keeper = app.engine.memory
    fun reembed() = app.scope.launch { runCatching { keeper.embedMissing() } }
    val all = remember(version) { app.store.memories() }
    val kinds = remember(version) { Memory.KINDS.filter { k -> all.any { it.kind == k } } }
    val allTags = remember(version) {
        val counts = linkedMapOf<String, Pair<String, Int>>()
        all.forEach { m ->
            m.tags.forEach { raw ->
                val tag = raw.trim()
                if (tag.isNotEmpty()) {
                    val key = tag.lowercase()
                    val prev = counts[key]
                    counts[key] = if (prev == null) tag to 1 else prev.first to prev.second + 1
                }
            }
        }
        counts.values.sortedWith(compareByDescending<Pair<String, Int>> { it.second }.thenBy { it.first.lowercase() })
            .map { it.first }
    }
    val visibleTags = if (showAllTags) allTags else allTags.take(8)
    val shown = remember(version, query, filter, tagFilter) {
        all.filter { m ->
            val matches = when (filter) {
                FILTER_ALL -> true
                FILTER_PINNED -> m.pinned
                else -> m.kind == filter
            }
            val tagMatches = tagFilter == null || m.tags.any { it.equals(tagFilter, ignoreCase = true) }
            matches && tagMatches && (query.isBlank() || Words.overlap(query, m.about + " " + m.text) > 0 ||
                (m.about + " " + m.text).contains(query, ignoreCase = true))
        }.sortedWith(compareByDescending<Memory> { it.pinned }.thenByDescending { it.updatedAt })
    }
    val waitingSummaries = remember(version) { app.store.summaries().count { it.needsRewrite } }
    val pendingEmbeddings = remember(version) {
        val model = runCatching { app.engine.router.jobConfig("embed").model }.getOrNull()
        if (model == null) 0 else
            all.count { it.embedding == null || it.embedModel != model } +
                app.store.summaries().count {
                    !it.needsRewrite && it.text.isNotBlank() && (it.embedding == null || it.embedModel != model)
                }
    }
    val now = app.clock.now()

    Column(Modifier.fillMaxSize()) {
        TopBar("What they remember", onBack = onBack) {
            IconButton(onClick = { adding = true }) {
                Icon(Icons.Default.Add, contentDescription = "Tell them something to remember")
            }
            OverflowMenu(listOf(
                "Summaries" to onSummaries,
                "Forgotten on purpose" to onForgotten,
                "How they remember" to onHow,
            ))
        }
        Column(Modifier.padding(horizontal = 12.dp)) {
            val status = buildString {
                append("${all.size} ${if (all.size == 1) "memory" else "memories"} indexed")
                if (pendingEmbeddings > 0) {
                    append(" · $pendingEmbeddings pending ${if (pendingEmbeddings == 1) "embedding" else "embeddings"}")
                }
                if (waitingSummaries > 0) {
                    append(" · $waitingSummaries ${if (waitingSummaries == 1) "summary" else "summaries"} waiting for an update ›")
                }
            }
            Text(
                status,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.fillMaxWidth()
                    .then(if (waitingSummaries > 0) Modifier.clickable { onSummaries() } else Modifier)
                    .padding(top = 2.dp, bottom = 4.dp),
            )
            Field("Search", query, { query = it })
            ChipGroup {
                FilterChip(selected = filter == FILTER_ALL, onClick = { filter = FILTER_ALL }, label = { Text("All") })
                FilterChip(selected = filter == FILTER_PINNED, onClick = { filter = FILTER_PINNED }, label = { Text("Pinned") })
                kinds.forEach { k ->
                    FilterChip(selected = filter == k, onClick = { filter = k }, label = { Text(k) })
                }
                visibleTags.forEach { tag ->
                    FilterChip(
                        selected = tagFilter.equals(tag, ignoreCase = true),
                        onClick = { tagFilter = if (tagFilter.equals(tag, ignoreCase = true)) null else tag },
                        label = { Text(tag) },
                    )
                }
                if (allTags.size > 8) {
                    TextButton(onClick = { showAllTags = !showAllTags }) {
                        Text(if (showAllTags) "Fewer tags" else "More tags")
                    }
                }
            }
        }
        LazyColumn(Modifier.weight(1f).padding(horizontal = 12.dp)) {
            if (shown.isEmpty()) item {
                if (all.isEmpty()) {
                    Note("Nothing yet. They'll start remembering things about you as you talk.")
                    OutlinedButton(onClick = { adding = true }, modifier = Modifier.padding(top = 8.dp)) {
                        Text("Tell them something to remember")
                    }
                } else {
                    val active = buildList {
                        if (query.isNotBlank()) add("search “$query”")
                        if (filter != FILTER_ALL) add(if (filter == FILTER_PINNED) "Pinned" else filter)
                        tagFilter?.let { add("tag “$it”") }
                    }
                    Note(if (active.isEmpty()) "Nothing matches." else "Nothing matches. Active filters: ${active.joinToString(", ")}.")
                    TextButton(onClick = { query = ""; filter = FILTER_ALL; tagFilter = null }) {
                        Text("Clear search and filters")
                    }
                }
            }
            items(shown, key = { it.id }) { m ->
                val sure = MemoryText.sure(keeper.forgetting.recollection(m, now, app.clock.zone()))
                Card(Modifier.fillMaxWidth().padding(vertical = 4.dp).clickable { onOpen(m.id) }) {
                    Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(m.text)
                            Note(listOfNotNull(
                                m.kind,
                                m.about.takeIf { it.isNotBlank() },
                                sure.takeIf { !m.isGuess },
                                MemoryText.origin(m, app.engine.name(app.engine.character())).takeIf { m.isGuess },
                                "pinned".takeIf { m.pinned },
                                "never forget".takeIf { m.neverForget },
                            ).joinToString(" · "))
                        }
                        Text("›", style = MaterialTheme.typography.titleLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(start = 8.dp))
                    }
                }
            }
        }
    }

    if (adding) AddMemory(app, onDone = { adding = false; reembed() })
}

/**
 * A memory's own screen (step 22, flow F13), a Form: the text, Importance as a 1 to 10 slider, Pin it and
 * Never forget this, and Where it came from (each message tappable, jumping to it in the chat). Save in the
 * top bar; Forget in the overflow forgets it at once with Undo on the bottom message.
 */
@Composable
fun MemoryItemScreen(app: CompanionApp, memoryId: Long, onBack: () -> Unit, onMessage: (Long) -> Unit) {
    val version by app.store.changes.collectAsState()
    val keeper = app.engine.memory
    val messages = LocalBottomMessages.current
    val m = remember(version) { app.store.memory(memoryId) }
    LaunchedEffect(Unit) { if (app.store.memory(memoryId) == null) onBack() }
    if (m == null) return
    val claims = keeper.claims
    // An unfinished edit is kept on the phone, so a source message and back leaves it as it was.
    val kept = remember(m.id) { MemoryEditDraft.read(app.store, m.id, m.text) }
    var text by rememberSaveable(m.id, m.text) { mutableStateOf(kept?.text ?: m.text) }
    var importance by rememberSaveable(m.id, m.text) { mutableStateOf(kept?.importance ?: m.importance) }
    var forgetting by remember { mutableStateOf(false) }
    var asking by remember { mutableStateOf(false) }
    val dirty = text != m.text || importance != m.importance
    LaunchedEffect(text, importance, m.pinned, m.neverForget) {
        MemoryEditDraft.write(app.store, m.id,
            if (dirty) MemoryEditDraft(text, importance, m.pinned, m.neverForget, m.text) else null)
    }
    val sources = remember(m.id, version) { claims.sourcesOf(m) }
    val past = remember(m.id, version) { claims.pastOf(m.id) }
    val who = app.engine.name(app.engine.character())

    fun leave() {
        MemoryEditDraft.write(app.store, m.id, null)
        onBack()
    }
    fun finish() {
        keeper.edit(m.id, text, importance, m.pinned, m.neverForget)
        messages.show("Saved")
        app.scope.launch { runCatching { keeper.embedMissing() } }
        leave()
    }
    fun setPinned(value: Boolean) {
        val before = app.store.memory(m.id) ?: return
        keeper.edit(before.id, before.text, before.importance, value, before.neverForget)
        messages.show(if (value) "Pinned" else "Unpinned", "Undo") {
            val cur = app.store.memory(m.id) ?: return@show
            keeper.edit(cur.id, cur.text, cur.importance, before.pinned, cur.neverForget)
        }
    }
    fun setNeverForget(value: Boolean) {
        val before = app.store.memory(m.id) ?: return
        keeper.edit(before.id, before.text, before.importance, before.pinned, value)
        messages.show(if (value) "Never forget on" else "Never forget off", "Undo") {
            val cur = app.store.memory(m.id) ?: return@show
            keeper.edit(cur.id, cur.text, cur.importance, cur.pinned, before.neverForget)
        }
    }

    FormScreen(
        title = "Memory",
        onBack = ::leave,
        dirty = dirty,
        onSave = {
            when {
                text.trim() == m.text -> finish()
                // Correcting a guess: it was never established.
                m.isGuess -> if (claims.wasWrong(m.id, text) != null) finish() else messages.show("Couldn't save that. Try again.")
                else -> asking = true
            }
        },
        saveEnabled = text.isNotBlank(),
        actions = { OverflowMenu(listOf("Forget" to { forgetting = true })) },
    ) {
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = 32.dp)) {
            if (m.isGuess) {
                Note("$who worked this out. It stays a guess until you confirm it. To correct it, change the words and save.")
                OutlinedButton(onClick = { claims.confirm(m.id); messages.show("Confirmed") }) { Text("Confirm") }
            }
            Field("What they remember", text, { text = it }, minLines = 3)
            Text("Importance: $importance of 10", style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(top = 12.dp))
            Slider(
                value = importance.toFloat(),
                onValueChange = { importance = it.roundToInt().coerceIn(1, 10) },
                valueRange = 1f..10f, steps = 8,
                modifier = Modifier.semantics { contentDescription = "Importance" },
            )
            SwitchRow("Pin it (prioritise when relevant)", m.pinned, onChange = ::setPinned)
            SwitchRow("Never forget this", m.neverForget, onChange = ::setNeverForget)
            OutlinedButton(onClick = { forgetting = true }, modifier = Modifier.padding(top = 8.dp)) { Text("Forget all or part of this") }
            if (past.isNotEmpty()) Section("Before")
            past.forEach { Note("Until " + day.format(Date(it.until)) + (if (it.dated) "" else " (when you mentioned it)") + ": " + it.text) }
            Section("Where it came from")
            if (sources.isEmpty()) {
                Note(when (m.source) {
                    Memory.SOURCE_YOU -> "You told them this."
                    Memory.SOURCE_CURATOR -> "They worked this out overnight."
                    else -> "They learned this from your chat."
                })
            } else {
                sources.forEach { source ->
                    val excerpt = source.excerpt
                    if (excerpt == null) Note("Source unavailable")
                    else Card(Modifier.fillMaxWidth().padding(vertical = 4.dp).clickable { onMessage(source.messageId) }) {
                        Column(Modifier.padding(12.dp)) {
                            Text(excerpt)
                            Note((if (source.role == Role.USER) "You" else who) + ", " + timeOfDay.format(Date(source.at ?: 0L)))
                        }
                    }
                }
                Note("Tap a message to read it in the chat.")
            }
        }
    }
    if (forgetting) ForgetSheet(app, listOf(m), null, onDismiss = { forgetting = false }, onForgotten = ::leave)
    if (asking) WrongOrChangedDialog(app, m.id, text, onDismiss = { asking = false }, onSaved = { asking = false; finish() })
}

/** Tell them something to remember (step 22, flow F13): what, who or what it concerns, kind, importance, Save. */
@Composable
private fun AddMemory(app: CompanionApp, onDone: () -> Unit, initialText: String = "", initialAbout: String = "") {
    var text by rememberSaveable(initialText) { mutableStateOf(initialText) }
    var about by rememberSaveable(initialAbout) { mutableStateOf(initialAbout) }
    var kind by rememberSaveable { mutableStateOf(Memory.KIND_FACT) }
    var importance by rememberSaveable { mutableStateOf(6) }
    EditSheet(
        title = "Tell them something to remember",
        onDismiss = onDone,
        dirty = text != initialText || about != initialAbout || kind != Memory.KIND_FACT || importance != 6,
        onSave = {
            app.engine.memory.addByYou(text, kind, about, importance)
            onDone()
        },
        saveEnabled = text.isNotBlank(),
    ) {
        Field("What to remember (about you, in the third person)", text, { text = it }, minLines = 2,
            hint = "Their sister Meera lives in Pune")
        Field("Who or what it concerns", about, { about = it })
        Text("Kind", style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(top = 8.dp))
        ChipGroup {
            Memory.KINDS.filter { it != Memory.KIND_SHARED }.forEach { k ->
                FilterChip(selected = kind == k, onClick = { kind = k }, label = { Text(k) })
            }
        }
        Text("Importance: $importance of 10", style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(top = 12.dp))
        Slider(
            value = importance.toFloat(),
            onValueChange = { importance = it.roundToInt().coerceIn(1, 10) },
            valueRange = 1f..10f, steps = 8,
        )
    }
}

/** Summaries (step 22): the daily, weekly and monthly write-ups, newest first. */
@Composable
fun MemorySummariesScreen(app: CompanionApp, onBack: () -> Unit,
                          onMessage: (Long) -> Unit = {}, onMemory: (Long) -> Unit = {}) {
    val version by app.store.changes.collectAsState()
    val keeper = app.engine.memory
    val messages = LocalBottomMessages.current
    val scope = rememberCoroutineScope()
    var rebuilding by remember { mutableStateOf(false) }
    val backgroundOn = remember(version) { app.backgroundAllowed() }
    val sums = remember(version) { app.store.summaries().sortedByDescending { it.start } }
    val waiting = sums.count { it.needsRewrite }
    Column(Modifier.fillMaxSize()) {
        TopBar("Summaries", onBack = onBack)
        LazyColumn(Modifier.weight(1f).padding(horizontal = 12.dp)) {
            if (waiting > 0) item {
                OutlinedButton(
                    onClick = {
                        if (rebuilding) return@OutlinedButton
                        rebuilding = true
                        scope.launch {
                            val result = runCatching { keeper.rewriteFlagged() }
                            rebuilding = false
                            result.onSuccess { n ->
                                messages.show(when (n) {
                                    0 -> "Nothing to rebuild"
                                    1 -> "Rebuilt 1 summary"
                                    else -> "Rebuilt $n summaries"
                                })
                            }.onFailure {
                                messages.show("Couldn't rebuild the waiting summaries. Check your connection and try again.")
                            }
                        }
                    },
                    enabled = !rebuilding,
                    modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                ) { Text(if (rebuilding) "Rebuilding…" else "Rebuild waiting summaries") }
            }
            if (sums.isEmpty()) item {
                Note("Daily summaries appear after the overnight update; weekly and monthly ones follow as weeks and months end.")
            }
            items(sums, key = { it.id }) { s ->
                var expanded by rememberSaveable(s.id) { mutableStateOf(false) }
                val sources = remember(s.id, version) {
                    val guard = Exclusions.guard(app.store)
                    s.sourceMsgIds.map { id ->
                        val msg = app.store.message(id)
                        SummarySource(true, id, msg?.takeIf { it.deletedAt == null }?.let { guard.usable(it.text) })
                    } + s.sourceMemIds.map { id ->
                        val mem = app.store.memory(id)
                        SummarySource(false, id, mem?.let { guard.usable(it.text) })
                    }
                }
                Card(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
                    Column(Modifier.padding(12.dp)) {
                        Text(when (s.period) {
                            "day" -> day.format(Date(s.start))
                            else -> "${s.period.replaceFirstChar { it.uppercase() }} of ${day.format(Date(s.start))}"
                        }, style = MaterialTheme.typography.labelLarge)
                        if (s.needsRewrite) {
                            Note("Waiting for an update" +
                                if (backgroundOn) " · Runs tonight when Background work is on" else "")
                        } else {
                            Text(s.text)
                            if (sources.isNotEmpty()) {
                                TextButton(onClick = { expanded = !expanded }) {
                                    Text(if (expanded) "Hide sources" else "Sources (${sources.size})")
                                }
                                if (expanded) sources.forEach { source ->
                                    val excerpt = source.excerpt
                                    if (excerpt == null) Note("Source unavailable")
                                    else Card(
                                        Modifier.fillMaxWidth().padding(vertical = 2.dp).clickable {
                                            if (source.isMessage) onMessage(source.id) else onMemory(source.id)
                                        },
                                    ) {
                                        Column(Modifier.padding(8.dp)) {
                                            Text(excerpt)
                                            Note(if (source.isMessage) "Message" else "Memory")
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

/** Forgotten on purpose (step 22, flow F13): things you deleted, each with Let them learn this again. */
@Composable
fun MemoryForgottenScreen(app: CompanionApp, onBack: () -> Unit) {
    val version by app.store.changes.collectAsState()
    val keeper = app.engine.memory
    val tombs = remember(version) { app.store.tombstones().sortedByDescending { it.deletedAt } }
    val details = remember(version) { Exclusions.all(app.store) }
    var readding by remember { mutableStateOf<Pair<String, String>?>(null) }
    Column(Modifier.fillMaxSize()) {
        TopBar("Forgotten on purpose", onBack = onBack)
        LazyColumn(Modifier.weight(1f).padding(horizontal = 12.dp)) {
            items(details, key = { "detail-${it.id}" }) { ForgottenDetail(app, it) }
            if (tombs.isEmpty() && details.isEmpty()) item {
                Note("Nothing forgotten. A memory you delete appears here, and they won't learn it again unless you allow it.")
            } else if (tombs.isNotEmpty()) item {
                Note("Things you deleted. They won't learn these, or anything like them, again unless you allow it.")
            }
            items(tombs, key = { it.id }) { t ->
                Card(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
                    Column(Modifier.padding(12.dp)) {
                        Text(t.text)
                        Note("deleted " + day.format(Date(t.deletedAt)))
                        ChipGroup {
                            TextButton(onClick = { keeper.allowAgain(t.id) }) { Text("Let them learn this again") }
                            TextButton(onClick = {
                                keeper.allowAgain(t.id)
                                readding = t.text to t.about
                            }) { Text("Allow & re-add") }
                        }
                    }
                }
            }
        }
    }
    readding?.let { (initialText, initialAbout) ->
        AddMemory(
            app,
            onDone = {
                readding = null
                app.scope.launch { runCatching { keeper.embedMissing() } }
            },
            initialText = initialText,
            initialAbout = initialAbout,
        )
    }
}

/** How they remember (step 22, flow F13), a Choices screen: the three memory settings moved from Settings. */
@Composable
fun HowTheyRememberScreen(app: CompanionApp, onBack: () -> Unit) {
    val version by app.store.changes.collectAsState()
    val choices = rememberChoices(app)
    val s = remember(version) { app.settings() }
    ChoicesScreen("How they remember", onBack = onBack) {
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = 32.dp)) {
            Section("How often they ask again")
            ChipGroup {
                listOf("Less" to 0.5, "Normal" to 1.0, "More" to 2.0).forEach { (label, v) ->
                    FilterChip(selected = s.reaskScale == v, onClick = { choices.saveSettings { it.copy(reaskScale = v) } },
                        label = { Text(label) })
                }
            }
            Note("Minor details are always asked about a little more often.")
            SwitchRow("Occasionally forget something bigger", s.forgetBigThings) { v ->
                choices.saveSettings { it.copy(forgetBigThings = v) }
            }
            Note("As people do: now and then something bigger slips their mind.")
            SwitchRow("Never forget things that would hurt to forget", s.protectSensitiveMemories) { v ->
                choices.saveSettings { it.copy(protectSensitiveMemories = v) }
            }
            Note("Allergies, a loss, health: things they would regret forgetting stay with them.")
            Section("Search and privacy")
            Note("Search and filtering happen on this phone using local keywords and the FTS5 index. " +
                "Meaning-based matching can optionally use remote embeddings from your model provider; " +
                "without them, local keyword search still works.")
        }
    }
}
