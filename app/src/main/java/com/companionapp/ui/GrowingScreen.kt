package com.companionapp.ui

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Column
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
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import com.companionapp.CompanionApp
import com.companionapp.core.Effect
import com.companionapp.core.ShapingDraft
import com.companionapp.core.TextDiff
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** How it changes: shape it by describing a change, try a message in the sandbox, answer big changes, see closeness, shared history, the monthly check, and undo anything. */
@Composable
fun GrowingScreen(app: CompanionApp, onBack: () -> Unit, initialTab: Int = 0) {
    val version by app.store.changes.collectAsState()
    val ev = app.engine.evolution
    var tab by remember { mutableStateOf(initialTab) }
    var busy by remember { mutableStateOf<String?>(null) }
    fun runBusy(label: String, block: suspend () -> String) {
        busy = label
        app.scope.launch { busy = runCatching { block() }.getOrElse { "Failed: ${it.message}" } }
    }

    Column(Modifier.fillMaxSize()) {
        TopBar("Shape and grow", onBack = onBack)
        Row(Modifier.padding(horizontal = 12.dp).horizontalScroll(rememberScrollState())) {
            listOf("Shape", "Try a message", "Waiting for you", "Closeness", "Yours together", "Check", "Changes").forEachIndexed { i, label ->
                FilterChip(selected = tab == i, onClick = { tab = i; busy = null }, label = { Text(label) },
                    modifier = Modifier.padding(end = 8.dp))
            }
        }
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = 40.dp)) {
            busy?.let { Note(it) }
            when (tab) {
                0 -> ShapeTab(app, version, ::runBusy)
                1 -> SandboxTab(app, version, ::runBusy)
                2 -> WaitingTab(app, version, ::runBusy)
                3 -> ClosenessTab(app, version)
                4 -> SharedTab(app, version)
                5 -> CheckTab(app, version, ::runBusy)
                else -> ChangesTab(app, version)
            }
        }
    }
}

private val dateFmt = SimpleDateFormat("d MMM, HH:mm", Locale.getDefault())
private fun whenText(at: Long) = dateFmt.format(Date(at))

@Composable
private fun ShapeTab(app: CompanionApp, version: Long, runBusy: (String, suspend () -> String) -> Unit) {
    val ev = app.engine.evolution
    var request by remember { mutableStateOf("") }
    val open = remember(version) { ev.drafts().firstOrNull { it.status == "open" } }
    if (open != null) {
        DraftView(app, open, runBusy)
        return
    }
    val name = app.engine.name(app.engine.character())

    Section("Describe a change")
    Note("Say in your own words what you'd like different about $name: their job, a sibling's name, a habit, how they talk. " +
        "Nothing changes until you've seen every knock-on effect and pressed Apply.")
    Field("Your change", request, { request = it }, minLines = 3, hint = "She's a baker now, not a designer")
    var proposing by remember { mutableStateOf(false) }
    Button(enabled = request.isNotBlank() && !proposing, onClick = {
        val r = request
        proposing = true
        runBusy("Working out the edit and what it touches…") {
            try {
                ev.shape(r)
                request = ""
                "Here's what would change."
            } finally {
                proposing = false
            }
        }
    }) { Text("Propose") }
}

@Composable
private fun DraftView(app: CompanionApp, d: ShapingDraft, runBusy: (String, suspend () -> String) -> Unit) {
    val ev = app.engine.evolution
    val card = app.engine.character()
    var editing by remember(d.id) { mutableStateOf<String?>(null) }
    var input by remember(d.id) { mutableStateOf("") }
    var saving by remember(d.id) { mutableStateOf(false) }

    Section(d.summary.ifBlank { "Your edits" })
    d.notes.forEach { Note(it) }
    Note("You asked: ${d.request}")
    if (d.edits.isEmpty()) Note("No field would change. Try saying it another way, or edit the studio directly.")
    d.edits.forEach { (field, value) ->
        Card(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
            Column(Modifier.padding(12.dp)) {
                val label = when (field) {
                    "biography" -> "Life so far"
                    "userName" -> "Your name, as they call you"
                    "neverWords" -> "Words they never use"
                    "neverDo" -> "Things they don't do"
                    "relationshipKind" -> "Talks like"
                    "tags" -> "Personality tags"
                    else -> field.replaceFirstChar { it.uppercaseChar() }
                }
                Text(label, style = MaterialTheme.typography.labelLarge)
                FieldDiff(d.before[field] ?: fieldValue(card, field), value)
                val skipped = field in d.skipped
                Row(Modifier.horizontalScroll(rememberScrollState())) {
                    FilterChip(selected = !skipped, enabled = !saving, onClick = { ev.setFieldDecision(d.id, field, true) },
                        label = { Text("Accept") }, modifier = Modifier.padding(end = 8.dp))
                    FilterChip(selected = skipped, enabled = !saving, onClick = { ev.setFieldDecision(d.id, field, false) },
                        label = { Text("Skip") })
                    TextButton(enabled = editing == null, onClick = { input = value; editing = field }) { Text("Edit") }
                }
                if (editing == field) {
                    Field("Proposed $label", input, { input = it }, minLines = 2)
                    Row {
                        TextButton(enabled = !saving, onClick = {
                            val revised = input
                            saving = true
                            runBusy("Checking what this edit touches…") {
                                try {
                                    if (ev.editDraftField(d.id, field, revised) == null) "The draft changed. Try saving again."
                                    else { editing = null; "Edit updated." }
                                } finally {
                                    saving = false
                                }
                            }
                        }) { Text("Save") }
                        TextButton(enabled = !saving, onClick = { editing = null }) { Text("Cancel") }
                    }
                }
            }
        }
    }

    if (d.extraLines.isNotEmpty()) {
        Section("What else changes")
        Note("Values a changed tag sets, and any change to their usual hours. They save with this change.")
        d.extraLines.forEach { Text(it, modifier = Modifier.padding(vertical = 2.dp)) }
    }

    val hasKeptEdits = d.keptEdits().isNotEmpty()
    val effects = if (hasKeptEdits) d.effects else emptyList()
    Section(if (effects.isEmpty()) "Knock-on effects: none to confirm" else "Knock-on effects (${effects.size})")
    if (effects.isNotEmpty()) Note("Pick what happens to each. Messages it already sent are never rewritten; you choose whether it treats them as always true or owns them as a mix-up. To explain something, write it and press Ask again.")
    effects.forEach { e -> EffectCard(app, d, e, runBusy, enabled = !saving) }
    val waiting = ev.unconfirmed(d).size
    if (waiting > 0) Note("Confirm each effect above ($waiting left) before applying.")
    if (d.edits.isNotEmpty() && !hasKeptEdits) Note("Accept a field to apply a change, or drop this draft.")
    Row(Modifier.padding(top = 12.dp)) {
        Button(enabled = hasKeptEdits && waiting == 0 && editing == null, onClick = {
            runBusy("Applying…") {
                ev.applyDraft(d.id)?.let { "Applied. You can undo it under Changes." } ?: "Nothing to apply."
            }
        }) { Text("Apply") }
        TextButton(enabled = !saving, onClick = { ev.dropDraft(d.id) }) { Text("Drop") }
    }
}

@Composable
private fun FieldDiff(before: String, after: String) {
    val words = remember(before, after) { TextDiff.words(before, after) }
    val removed = SpanStyle(textDecoration = TextDecoration.LineThrough, color = MaterialTheme.colorScheme.error)
    val added = SpanStyle(fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.primary)

    Text(buildAnnotatedString {
        append("Before:")
        if (before.isBlank()) append(" (empty)")
        words.forEach { (op, word) ->
            if (op != '+') {
                append(' ')
                if (op == '-') withStyle(removed) { append(word) } else append(word)
            }
        }
    })
    Text(buildAnnotatedString {
        append("After:")
        if (after.isBlank()) append(" (empty)")
        words.forEach { (op, word) ->
            if (op != '-') {
                append(' ')
                if (op == '+') withStyle(added) { append(word) } else append(word)
            }
        }
    })
}

@Composable
private fun EffectCard(app: CompanionApp, d: ShapingDraft, e: Effect, runBusy: (String, suspend () -> String) -> Unit,
                       enabled: Boolean) {
    val ev = app.engine.evolution
    var clar by remember(e.id) { mutableStateOf(e.clarification) }
    Card(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
        Column(Modifier.padding(12.dp)) {
            Text(targetLabel(e.target), style = MaterialTheme.typography.labelLarge)
            Note(e.current)
            Text(e.what)
            Row(Modifier.horizontalScroll(rememberScrollState()).padding(top = 4.dp)) {
                e.options.forEachIndexed { i, o ->
                    FilterChip(selected = e.chosen == i, enabled = enabled, onClick = { ev.choose(d.id, e.id, i) }, label = { Text(o.label) },
                        modifier = Modifier.padding(end = 8.dp))
                }
            }
            e.options.getOrNull(e.chosen)?.takeIf { it.action == "replace" && it.newText.isNotBlank() }?.let { Note("Becomes: ${it.newText}") }
            if (e.confirmed) Note("Confirmed: ${e.options.getOrNull(e.chosen)?.label ?: ""}")
            else TextButton(onClick = { ev.choose(d.id, e.id, e.chosen) }) { Text("Confirm this choice") }
            Field("Explain or correct this one", clar, { clar = it }, minLines = 1)
            OutlinedButton(enabled = clar.isNotBlank() && clar != e.clarification, onClick = {
                val c = clar
                runBusy("Rethinking that one…") {
                    if (ev.clarify(d.id, e.id, c) == null) "The draft or effect changed. Your clarification wasn't saved."
                    else "Updated."
                }
            }) { Text("Ask again") }
        }
    }
}

private fun targetLabel(t: String) = when (t) {
    "memory" -> "Something it remembers"
    "diary" -> "Its diary"
    "story" -> "Something going on in its life"
    "cast" -> "Someone in its life"
    "place" -> "Where it was"
    "message" -> "A message it already sent you"
    else -> t
}

private fun fieldValue(c: com.companionapp.core.CharacterCard, k: String): String = when (k) {
    "name" -> c.name; "age" -> c.age; "pronouns" -> c.pronouns; "relationship" -> c.relationship; "stage" -> c.stage
    "userName" -> c.userName; "city" -> c.city; "work" -> c.work; "home" -> c.home; "family" -> c.family
    "friends" -> c.friends; "personality" -> c.personality; "values" -> c.values; "interests" -> c.interests
    "biography" -> c.biography; "samples" -> c.samples; "neverWords" -> c.neverWords; "neverDo" -> c.neverDo
    "relationshipKind" -> c.relationshipKind; "tags" -> c.tags
    else -> ""
}

@Composable
private fun SandboxTab(app: CompanionApp, version: Long, runBusy: (String, suspend () -> String) -> Unit) {
    val ev = app.engine.evolution
    val open = remember(version) { ev.drafts().firstOrNull { it.status == "open" && it.edits.isNotEmpty() } }
    var text by remember { mutableStateOf("") }
    var now by remember { mutableStateOf<String?>(null) }
    var edited by remember { mutableStateOf<String?>(null) }
    val model = app.engine.settings().replyModel ?: app.engine.behaviour().models.jobs["compose"]?.model ?: "z-ai/glm-5.3-flash"

    Section("Try a message")
    Note("Write something you might send. You'll see how it would answer, without anything being saved or sent." +
        if (open != null) " Because a change is waiting in Shape, you'll also see how it would answer after that change." else "")
    Field("Your message", text, { text = it }, minLines = 2)
    Button(enabled = text.isNotBlank(), onClick = {
        val t = text
        runBusy("Writing…") {
            now = runCatching { app.engine.preview(t, model).joinToString("\n") }.getOrElse { "Failed: ${it.message}" }
            edited = open?.let { d -> runCatching { app.engine.preview(t, model, ev.cardWith(d.edits)).joinToString("\n") }.getOrElse { "Failed: ${it.message}" } }
            "Done."
        }
    }) { Text("Try it") }
    now?.let { Section("As it is now"); Text(it) }
    edited?.let { Section("After the waiting change"); Text(it) }
}

@Composable
private fun WaitingTab(app: CompanionApp, version: Long, runBusy: (String, suspend () -> String) -> Unit) {
    val ev = app.engine.evolution
    val all = remember(version) { ev.proposals() }
    val pending = all.filter { it.status == "pending" }
    val approved = all.filter { it.status == "approved" }

    Section("Big changes waiting for your yes")
    Note("Each week its life is reviewed the way time changes a person. Small drifts apply by themselves (you can turn that off in Settings and undo any under Changes). Big ones wait here, weeks ahead, so they can be foreshadowed.")
    if (pending.isEmpty()) Note("Nothing waiting.")
    pending.forEach { p ->
        Card(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
            Column(Modifier.padding(12.dp)) {
                Text(p.title, style = MaterialTheme.typography.titleSmall)
                Note("${if (p.size == "small") "Small" else "Big"} · ${p.category}" + (p.startsOn?.let { " · from $it" } ?: ""))
                if (p.why.isNotBlank()) Text(p.why)
                p.edits.forEach { (k, v) -> Note("$k becomes: $v") }
                p.place?.let { Note("Stays in ${it.place} from ${it.start} to ${it.end}") }
                p.story?.let { Note("Lead-up: $it") }
                Row {
                    Button(onClick = { ev.approve(p.id) }) { Text("Yes") }
                    TextButton(onClick = { ev.decline(p.id) }) { Text("No") }
                }
            }
        }
    }
    if (approved.isNotEmpty()) {
        Section("Coming up")
        approved.forEach { Note("${it.title}, from ${it.startsOn}") }
    }
    Section("Run the review now")
    Note("It runs by itself once a week. Running it early costs a few cents at most.")
    OutlinedButton(onClick = { runBusy("Reviewing its week…") { ev.review() } }) { Text("Review now") }
}

@Composable
private fun ClosenessTab(app: CompanionApp, version: Long) {
    val ev = app.engine.evolution
    val b = remember(version) { ev.bond() }
    val stage = remember(version) { ev.stage() }
    Section("How close you are: $stage")
    Note("Closeness grows from real conversations, more when something personal is shared or a joke lands, and cools a little when you're apart for a while. It is never shown to it as numbers; it only picks how it talks to you. The studio's stage sets where it started.")
    listOf("Familiarity" to b.familiarity, "Trust" to b.trust, "Warmth" to b.warmth, "Playfulness" to b.playfulness).forEach { (l, v) ->
        Text("$l: ${(v * 100).toInt()} of 100")
    }
    Note("Started from: ${b.fromStage}" + if (b.updatedOn.isNotBlank()) " · last moved ${b.updatedOn}" else "")
}

@Composable
private fun SharedTab(app: CompanionApp, version: Long) {
    val ev = app.engine.evolution
    val items = remember(version) { ev.sharedThings() }
    Section("Yours together")
    Note("Inside jokes, rituals and firsts it noticed in your chats. It brings one back only when it fits. Forget any that don't feel right.")
    if (items.isEmpty()) Note("Nothing yet. These are picked up from your chats each night.")
    items.forEach { s ->
        Row(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
            Column(Modifier.weight(1f)) {
                Text(s.text)
                Note(listOfNotNull(s.type, s.cue.takeIf { it.isNotBlank() }?.let { "\"$it\"" }, s.whenText.takeIf { it.isNotBlank() },
                    "since ${s.firstOn}", if (s.times > 1) "${s.times} times" else null).joinToString(" · "))
            }
            TextButton(onClick = { ev.deleteShared(s.id) }) { Text("Forget") }
        }
    }
}

@Composable
private fun CheckTab(app: CompanionApp, version: Long, runBusy: (String, suspend () -> String) -> Unit) {
    val ev = app.engine.evolution
    val r = remember(version) { ev.lastConsistency() }
    val c = app.engine.behaviour().evolution
    Section("Does it still sound like itself?")
    Note("Once a month its recent messages are compared with the character, to catch it going bland or drifting toward agreeing with you.")
    if (r == null) Note("Not checked yet. It needs a few weeks of chat first.")
    r?.let {
        Text(if (it.worrying(c)) "Worth a look" else "Sounds like itself", style = MaterialTheme.typography.titleSmall)
        Note("Checked ${whenText(it.at)}")
        Text("Sounds like the character: ${(it.voice * 100).toInt()} of 100")
        Text("Gone bland: ${(it.flattened * 100).toInt()} of 100")
        Text("Agreeing with you too much: ${(it.agreeing * 100).toInt()} of 100")
        if (it.notes.isNotBlank()) Text(it.notes, modifier = Modifier.padding(top = 6.dp))
        it.examples.forEach { ex -> Note("“$ex”") }
        if (it.worrying(c)) Note("Adding more sample messages in the studio, especially ones where it disagrees or teases, usually helps.")
    }
    OutlinedButton(onClick = {
        runBusy("Reading recent messages…") { ev.checkConsistency()?.let { "Checked." } ?: "Not enough of its messages yet." }
    }, modifier = Modifier.padding(top = 8.dp)) { Text("Check now") }
}

@Composable
private fun ChangesTab(app: CompanionApp, version: Long) {
    val ev = app.engine.evolution
    val list = remember(version) { ev.history() }
    Section("Changes")
    Note("Every change from the studio, the shaping chat and the weekly review. Undo puts back everything that change touched.")
    if (list.isEmpty()) Note("No changes yet.")
    list.forEach { cs ->
        Card(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
            Column(Modifier.padding(12.dp)) {
                Text(cs.title, style = MaterialTheme.typography.titleSmall)
                Note("${whenText(cs.at)} · " + when (cs.source) { "shaping" -> "shaped by you"; "evolution" -> "weekly review"; else -> "studio edit" } +
                    if (cs.undone) " · undone" else "")
                cs.lines.take(6).forEach { Note(it) }
                if (!cs.undone) TextButton(onClick = { ev.undo(cs.id) }) { Text("Undo") }
            }
        }
    }
}
