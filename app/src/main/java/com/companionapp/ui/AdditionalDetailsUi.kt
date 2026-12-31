package com.companionapp.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.companionapp.CompanionApp
import com.companionapp.core.CharacterCard
import com.companionapp.core.LinkV2
import com.companionapp.core.ProfileSearch
import com.companionapp.core.DetailEdit
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.compose.ui.focus.onFocusChanged
import com.companionapp.core.SupplementalDetails

internal class DetailHost(val edit: DetailEdit?, val change: (DetailEdit?) -> Unit)
internal val LocalDetailHost = compositionLocalOf<DetailHost?> { null }

/**
 * Round 4, A8: "Additional details" under a topic. Each returned or locally added detail is a
 * stand-alone editable line with its own ID; Edit and Remove change only that line.
 */
@Composable
fun AdditionalDetails(topic: String, card: CharacterCard, onChange: (CharacterCard) -> Unit) {
    val app = LocalContext.current.applicationContext as? CompanionApp
    val list = SupplementalDetails.all(card, topic)
    val host = LocalDetailHost.current
    var local by remember(topic) { mutableStateOf<DetailEdit?>(null) }
    val edit = (if (host == null) local else host.edit)?.takeIf { it.topic == topic }
    fun change(value: DetailEdit?) {
        if (host == null) local = value else host.change(value)
    }
    var moving by remember { mutableStateOf<String?>(null) }
    if (list.isEmpty() && edit == null) {
        TextButton(onClick = { change(DetailEdit(topic)) }) { Text("Add a detail") }
        return
    }
    Text("Additional details", style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(top = 8.dp))
    list.forEach { detail ->
        Column(Modifier.fillMaxWidth().padding(vertical = 2.dp)) {
            Text("• ${detail.text}")
            if (detail.tags.isNotEmpty()) Note("Tags: " + detail.tags.joinToString(", "))
            Row {
                TextButton(onClick = { change(DetailEdit(topic, detail.id, detail.text, detail.tags.joinToString(", "))) }) {
                    Text("Edit")
                }
                Box {
                    TextButton(onClick = { moving = detail.id }) { Text("Move") }
                    DropdownMenu(expanded = moving == detail.id, onDismissRequest = { moving = null }) {
                        LinkV2.ADD_TOPICS.filter { it != topic }.forEach { to ->
                            DropdownMenuItem(text = { Text(ProfileSearch.label(to)) }, onClick = {
                                moving = null
                                onChange(SupplementalDetails.move(card, topic, to, detail.id))
                            })
                        }
                    }
                }
                TextButton(onClick = { onChange(SupplementalDetails.remove(card, topic, detail.id)) }) { Text("Remove") }
            }
        }
    }
    TextButton(onClick = { change(DetailEdit(topic)) }) { Text("Add a detail") }

    if (edit != null) {
        val editing = list.firstOrNull { it.id == edit.id }
        val missing = edit.id != null && editing == null
        val text = edit.text
        val tags = edit.tags
        val wordsFocus = remember { FocusRequester() }
        val tagFocus = remember { FocusRequester() }
        val latest by androidx.compose.runtime.rememberUpdatedState(edit)
        fun restored(value: String, start: Int, end: Int) = TextFieldValue(value,
            TextRange(start.coerceIn(0, value.length), end.coerceIn(0, value.length)))
        var words by remember { mutableStateOf(restored(text, edit.textStart, edit.textEnd)) }
        var tagValue by remember { mutableStateOf(restored(tags, edit.tagStart, edit.tagEnd)) }
        var ready by remember { mutableStateOf(false) }
        val lifecycle = LocalLifecycleOwner.current.lifecycle
        // A departing text field can collapse its selection while the dialog is being recreated.
        fun active() = ready && lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)
        AlertDialog(
            onDismissRequest = { change(null) },
            title = { Text(if (editing != null) "Edit detail" else "Add a detail") },
            text = {
                Column {
                    OutlinedTextField(
                        value = words, onValueChange = { next ->
                            if (active() || next.text != words.text) {
                                words = next
                                change(latest.copy(text = next.text, textStart = next.selection.start,
                                    textEnd = next.selection.end, tagFocus = false))
                            }
                        },
                        modifier = Modifier.fillMaxWidth().focusRequester(wordsFocus).onFocusChanged {
                            if (active() && it.isFocused && latest.tagFocus) change(latest.copy(tagFocus = false))
                        }, label = { Text("The detail") }, isError = text.length > 240,
                    )
                    OutlinedTextField(
                        value = tagValue, onValueChange = { next ->
                            if (active() || next.text != tagValue.text) {
                                tagValue = next
                                change(latest.copy(tags = next.text, tagStart = next.selection.start,
                                    tagEnd = next.selection.end, tagFocus = true))
                            }
                        },
                        modifier = Modifier.fillMaxWidth().padding(top = 8.dp)
                            .focusRequester(tagFocus).onFocusChanged {
                                if (active() && it.isFocused && !latest.tagFocus) change(latest.copy(tagFocus = true))
                            },
                        label = { Text("Tags, separated by commas") }, isError = tags.length > 120,
                    )
                    LaunchedEffect(Unit) {
                        if (edit.tagFocus) tagFocus.requestFocus() else wordsFocus.requestFocus()
                        ready = true
                    }
                    if (text.length > 240) Note("The detail is ${text.length - 240} characters over the 240 character limit.")
                    if (tags.length > 120) Note("Tags are ${tags.length - 120} characters over the 120 character limit.")
                    if (missing) Note("This detail was removed or moved. Copy your words before closing.")
                }
            },
            confirmButton = {
                TextButton(enabled = edit.valid && !missing, onClick = {
                    val trimmed = text.trim()
                    val current = editing
                    if (current != null) {
                        // Unchanged words keep their revision; only the tags move.
                        val edited = if (trimmed == current.text) card
                            else SupplementalDetails.edit(card, topic, current.id, trimmed)
                        onChange(SupplementalDetails.tag(edited, topic, current.id, tags))
                    } else {
                        // Round 4, A-D3 (D12): collision-free with imported/local/returned detail IDs.
                        val id = app?.store?.let { SupplementalDetails.nextDetailId(it, card) }
                            ?: (SupplementalDetails.ID_PREFIX + System.nanoTime())
                        val added = SupplementalDetails.add(card, topic, id, trimmed,
                            app?.clock?.now() ?: System.currentTimeMillis())
                        onChange(SupplementalDetails.tag(added, topic, id, tags))
                    }
                    change(null)
                }) { Text("Save") }
            },
            dismissButton = { TextButton(onClick = { change(null) }) { Text("Cancel") } },
        )
    }
}
