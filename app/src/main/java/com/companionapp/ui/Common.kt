package com.companionapp.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimeInput
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.companionapp.CompanionApp
import com.companionapp.core.CharacterCard
import com.companionapp.core.HistoryText
import com.companionapp.core.UserSettings
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@Composable
fun Field(label: String, value: String, onChange: (String) -> Unit, minLines: Int = 1, hint: String? = null) {
    OutlinedTextField(
        value = value,
        onValueChange = onChange,
        label = { Text(label) },
        placeholder = hint?.let { { Text(it) } },
        minLines = minLines,
        singleLine = minLines == 1,
        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
    )
}

/**
 * A Field with an optional "Suggest" button that offers up to six ideas for it, and "More ideas" to refill
 * without repeating anything already shown on this field this session. [suggest] is given everything already
 * shown so far; it builds its own prompt from that.
 */
@Composable
fun SuggestField(label: String, value: String, onChange: (String) -> Unit, minLines: Int = 1, hint: String? = null,
                 scope: CoroutineScope, bioSelection: Boolean = false,
                 suggest: (suspend (shown: List<String>) -> List<String>)?) {
    var running by remember { mutableStateOf<String?>(null) }
    var options by remember { mutableStateOf<List<String>?>(null) }
    var problem by remember { mutableStateOf<String?>(null) }
    var shown by remember { mutableStateOf<List<String>>(emptyList()) }
    Column(Modifier.fillMaxWidth()) {
        if (bioSelection) BioInput(label, value, onChange, minLines, hint)
        else Field(label, value, onChange, minLines, hint)
        if (suggest != null) {
            fun ask(which: String) {
                if (running != null) return
                running = which
                problem = null
                val already = shown
                scope.launch {
                    val got = try {
                        suggest(already)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: com.companionapp.core.CapReachedException) {
                        // Today's cap is reached: say so here instead of pretending there were no ideas.
                        problem = "Today's cap of " + '$' + "%.2f".format(e.cap) + " is reached. It resets at midnight."
                        emptyList()
                    } catch (e: com.companionapp.core.NoProviderException) {
                        problem = e.message
                        emptyList()
                    } catch (_: Exception) {
                        emptyList()
                    }
                    val fresh = got.map { it.trim() }.filter { it.isNotEmpty() }
                        .filter { g -> already.none { it.equals(g, ignoreCase = true) } }
                        .distinctBy { it.lowercase() }
                        .take(6)
                    running = null
                    if (fresh.isNotEmpty()) {
                        problem = null
                        options = fresh
                        shown = already + fresh
                    } else {
                        if (already.isEmpty()) options = emptyList()
                        if (problem == null) problem = if (already.isEmpty()) "No ideas this time." else "No new ideas this time."
                    }
                }
            }
            TextButton(onClick = { ask("suggest") }, enabled = running == null) {
                Text(if (running == "suggest") "Thinking…" else "Suggest")
            }
            problem?.let { Note(it) }
            options?.let { list ->
                if (list.isNotEmpty()) {
                    list.forEach { option ->
                        OutlinedButton(onClick = { onChange(option); options = null }, modifier = Modifier.fillMaxWidth()) {
                            Text(option, maxLines = 3, overflow = TextOverflow.Ellipsis)
                        }
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        TextButton(onClick = { ask("more") }, enabled = running == null) {
                            Text(if (running == "more") "Thinking…" else "More ideas")
                        }
                        TextButton(onClick = { options = null }) { Text("×") }
                    }
                    Note("Picking one only fills the field; nothing is saved until you save.")
                }
            }
        }
    }
}

@Composable
fun Section(title: String) {
    Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold,
        modifier = Modifier.padding(top = 20.dp, bottom = 4.dp))
}

@Composable
fun Note(text: String) {
    Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(vertical = 2.dp))
}

@Composable
fun SwitchRow(label: String, checked: Boolean, enabled: Boolean = true, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween) {
        Text(label, modifier = Modifier.weight(1f))
        Switch(checked = checked, onCheckedChange = onChange, enabled = enabled)
    }
}

/**
 * Round 3, E3: a clear, explicit offer to turn pictures on, with the cost and the hard stop in plain words.
 * Shown at the end of first run (once appearance is set) and on the Pictures screens while pictures are off.
 */
@Composable
fun PicturesEnableOffer(onEnable: () -> Unit, onDismiss: (() -> Unit)? = null) {
    Card(Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
        Column(Modifier.padding(12.dp)) {
            Text("Make pictures of their day?", style = MaterialTheme.typography.titleMedium)
            Note("Pictures are off by default so nothing is paid for until you choose. Turn them on and they can " +
                "send 2 to 4 pictures a day, and you can ask for one in the chat. Each picture is made twice and " +
                "you keep one; about $0.02 a picture. Hard stop: if one picture costs more than $0.05, making " +
                "stops until you turn it back on.")
            Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = onEnable) { Text("Turn on pictures") }
                if (onDismiss != null) TextButton(onClick = onDismiss) { Text("Not now") }
            }
        }
    }
}

/** A time field that opens the phone's Material clock input, 12 or 24 hour as the phone is set; the value stays HH:mm. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TimeField(label: String, value: String, onChange: (String) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
        OutlinedButton(onClick = { open = true }, modifier = Modifier.fillMaxWidth()) { Text("$label: $value") }
    }
    if (open) {
        val clock24 = android.text.format.DateFormat.is24HourFormat(androidx.compose.ui.platform.LocalContext.current)
        val parts = value.trim().split(':')
        val state = rememberTimePickerState(
            initialHour = parts.getOrNull(0)?.toIntOrNull()?.coerceIn(0, 23) ?: 0,
            initialMinute = parts.getOrNull(1)?.toIntOrNull()?.coerceIn(0, 59) ?: 0,
            is24Hour = clock24,
        )
        AlertDialog(
            onDismissRequest = { open = false },
            title = { Text(label) },
            text = { TimeInput(state = state) },
            confirmButton = {
                TextButton(onClick = { onChange("%02d:%02d".format(state.hour, state.minute)); open = false }) { Text("OK") }
            },
            dismissButton = { TextButton(onClick = { open = false }) { Text("Cancel") } },
        )
    }
}

@Composable
fun TopBar(title: String, onBack: (() -> Unit)?, actions: @Composable () -> Unit = {}) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        if (onBack != null) TextButton(onClick = onBack) { Text("Back") }
        Text(title, style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f).padding(start = 8.dp))
        actions()
    }
}

/** A top-bar overflow: an icon that opens a menu of actions, each a label and what it does. */
@Composable
fun OverflowMenu(items: List<Pair<String, () -> Unit>>, enabled: Boolean = true) {
    var open by remember { mutableStateOf(false) }
    Box {
        IconButton(onClick = { open = true }, enabled = enabled) {
            Icon(Icons.Default.MoreVert, contentDescription = "More")
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            items.forEach { (label, action) ->
                DropdownMenuItem(text = { Text(label) }, onClick = { open = false; action() })
            }
        }
    }
}

/** A short message shown at the bottom of the screen, optionally with one action such as Undo. */
data class BottomMessage(val id: Int, val text: String, val actionLabel: String?, val action: (() -> Unit)?)

/** One host for every screen's Saved, Undo and Copied message, kept at the root so it outlives a screen. */
class BottomMessages {
    var current by mutableStateOf<BottomMessage?>(null)
        private set
    private var next = 0

    fun show(text: String, actionLabel: String? = null, action: (() -> Unit)? = null) {
        current = BottomMessage(next++, text, if (action != null) actionLabel else null, action)
    }

    fun dismiss(id: Int? = null) {
        if (id == null || current?.id == id) current = null
    }
}

val LocalBottomMessages = staticCompositionLocalOf { BottomMessages() }

/** Round 4, A-D1: the enclosing form's scroll state, so a picker visit can keep its scroll offset. */
val LocalFormScroll = androidx.compose.runtime.staticCompositionLocalOf<androidx.compose.foundation.ScrollState?> { null }

/** B04.1: true where a picker is opened on its own, so it may compose what follows its first choices later. */
internal val LocalDeferPicker = androidx.compose.runtime.staticCompositionLocalOf { false }

/** The shared bottom message: a plain confirmation, or one with an Undo-style action, gone after five seconds. */
@Composable
fun BottomMessageHost(messages: BottomMessages, modifier: Modifier = Modifier) {
    val m = messages.current ?: return
    LaunchedEffect(m.id) {
        delay(5_500)
        messages.dismiss(m.id)
    }
    Surface(modifier = modifier.padding(12.dp), shape = RoundedCornerShape(12.dp), tonalElevation = 6.dp) {
        Row(Modifier.padding(start = 16.dp, end = 4.dp, top = 4.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(m.text, modifier = Modifier.weight(1f, fill = false))
            if (m.actionLabel != null && m.action != null) {
                TextButton(onClick = {
                    messages.dismiss(m.id)
                    m.action.invoke()
                }) { Text(m.actionLabel) }
            }
        }
    }
}

/**
 * Helpers for a Choices screen: every change saves at once and offers Undo in the bottom message, so the
 * Undo still works after the screen closes. Settings changes put the old settings back; card changes go
 * through the recorded History entry, never a bare write.
 */
class Choices(val app: CompanionApp, val messages: BottomMessages) {
    fun saveSettings(change: (UserSettings) -> UserSettings): Boolean {
        val before = app.settings()
        val after = change(before)
        if (after == before) return false
        app.saveSettings(after)
        messages.show("Saved", "Undo") { app.saveSettings(app.settings().undoing(before, after)) }
        return true
    }

    /** For a box someone typed in: false, with a note, when [change] couldn't be written, so the words can stay. */
    fun keepTyped(change: (CharacterCard) -> CharacterCard): Boolean {
        val before = app.engine.character()
        val saved = runCatching { saveCard(change) != null || change(before) == before }.getOrDefault(false)
        if (!saved) messages.show("Couldn't save that. Please try again.")
        return saved
    }

    fun saveCard(change: (CharacterCard) -> CharacterCard): String? {
        val id = app.engine.evolution.saveStudioEdit(change(app.engine.character()))
        if (id != null) messages.show("Saved", "Undo") {
            val result = app.engine.evolution.undoWithResult(id)
            val note = HistoryText.skippedNote(result.skippedFields)
            messages.show(when {
                !result.undone -> "Couldn't undo that one."
                note != null -> "Undone. $note"
                else -> "Undone"
            })
        }
        return id
    }
}

@Composable
fun rememberChoices(app: CompanionApp): Choices {
    val messages = LocalBottomMessages.current
    return remember(app, messages) { Choices(app, messages) }
}

/** A screen of choices: no Save button, takes effect the moment something changes. */
@Composable
fun ChoicesScreen(title: String, onBack: () -> Unit, actions: @Composable () -> Unit = {},
                  content: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.fillMaxSize()) {
        TopBar(title, onBack = onBack, actions = actions)
        content()
    }
}

/**
 * A screen where you write: Save in the top bar, changes kept until then, and Back (arrow or system
 * gesture) asks before discarding unsaved changes.
 */
@Composable
fun FormScreen(
    title: String,
    onBack: (() -> Unit)?,
    dirty: Boolean,
    onSave: (() -> Unit)?,
    saveEnabled: Boolean = true,
    saving: Boolean = false,
    onDiscard: (() -> Boolean)? = null,
    askBeforeLeaving: Boolean = dirty,
    actions: @Composable () -> Unit = {},
    content: @Composable ColumnScope.() -> Unit,
) {
    var asking by remember { mutableStateOf(false) }
    BackHandler(enabled = askBeforeLeaving && onBack != null) { asking = true }
    Column(Modifier.fillMaxSize()) {
        TopBar(title, onBack = onBack?.let { back -> { if (askBeforeLeaving) asking = true else back() } }) {
            actions()
            if (onSave != null) Button(enabled = dirty && saveEnabled && !saving, onClick = onSave) { Text("Save") }
        }
        content()
    }
    if (asking) {
        AlertDialog(
            onDismissRequest = { asking = false },
            title = { Text("Discard your changes?") },
            text = { Text("What you changed here hasn't been saved.") },
            confirmButton = {
                Row {
                    if (onSave != null) {
                        TextButton(enabled = saveEnabled && !saving, onClick = { asking = false; onSave() }) { Text("Save") }
                    }
                    TextButton(onClick = {
                        asking = false
                        if (onDiscard?.invoke() ?: true) onBack?.invoke()
                    }) { Text("Discard") }
                }
            },
            dismissButton = { TextButton(onClick = { asking = false }) { Text("Keep editing") } },
        )
    }
}

/** A tappable row that opens a screen: a title, a one-line live summary under it, and a chevron. */
@Composable
fun SummaryRow(title: String, summary: String, onClick: () -> Unit, enabled: Boolean = true) {
    Row(
        Modifier.fillMaxWidth().clickable(enabled = enabled, onClick = onClick).padding(vertical = 10.dp)
            .defaultMinSize(minHeight = 48.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            if (summary.isNotBlank()) Text(summary, style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Text("›", style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(start = 8.dp))
    }
}

/** Chips always wrap onto more lines; nothing in a group squeezes or scrolls sideways. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ChipGroup(content: @Composable () -> Unit) {
    FlowRow(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) { content() }
}

/** Saves half a second after [key] stops changing, for sliders and other quick drags. */
@Composable
fun DebouncedSave(key: Any?, delayMs: Long = 500, block: () -> Unit) {
    val latest by rememberUpdatedState(block)
    LaunchedEffect(key) {
        delay(delayMs)
        latest()
    }
}

/**
 * A full-height edit sheet (flow F12): Save in its top bar, an optional Delete in its overflow menu, and
 * Back or a tap outside asks before leaving when there is unsaved typing.
 */
@Composable
fun EditSheet(
    title: String,
    onDismiss: () -> Unit,
    dirty: Boolean = false,
    onSave: (() -> Unit)? = null,
    saveEnabled: Boolean = true,
    onDelete: (() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    var asking by remember { mutableStateOf(false) }
    var overflow by remember { mutableStateOf(false) }
    fun leave() { if (dirty) asking = true else onDismiss() }
    Dialog(onDismissRequest = ::leave, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surface) {
            Column(Modifier.fillMaxSize()) {
                Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    TextButton(onClick = ::leave) { Text("Cancel") }
                    Text(title, style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f).padding(start = 8.dp))
                    if (onDelete != null) {
                        Box {
                            IconButton(onClick = { overflow = true }) {
                                Icon(Icons.Default.MoreVert, contentDescription = "More")
                            }
                            DropdownMenu(expanded = overflow, onDismissRequest = { overflow = false }) {
                                DropdownMenuItem(text = { Text("Delete") }, onClick = {
                                    overflow = false
                                    onDelete.invoke()
                                })
                            }
                        }
                    }
                    if (onSave != null) Button(enabled = saveEnabled, onClick = onSave) { Text("Save") }
                }
                Column(
                    Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = 32.dp),
                    content = content,
                )
            }
        }
    }
    if (asking) {
        AlertDialog(
            onDismissRequest = { asking = false },
            title = { Text("Discard your changes?") },
            text = { Text("What you changed here hasn't been saved.") },
            confirmButton = { TextButton(onClick = { asking = false; onDismiss() }) { Text("Discard") } },
            dismissButton = { TextButton(onClick = { asking = false }) { Text("Keep editing") } },
        )
    }
}
