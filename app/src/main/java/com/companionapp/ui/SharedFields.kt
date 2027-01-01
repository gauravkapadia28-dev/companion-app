package com.companionapp.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import com.companionapp.core.BioPassages
import com.companionapp.core.DetailEdit
import com.companionapp.core.DetailFiling
import com.companionapp.core.Entry
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import com.companionapp.CompanionApp
import com.companionapp.core.CharacterCard
import com.companionapp.core.EditorFields
import com.companionapp.core.Facts
import com.companionapp.core.SuggestFields
import com.companionapp.core.optionSeeds
import com.companionapp.core.suggestField
import com.companionapp.core.suggestFieldResult
import com.companionapp.core.writeFromPicks
import com.companionapp.core.writeFromPicksResult
import kotlinx.coroutines.CoroutineScope

/** B04.3: where a creation screen hears which field is in use, and says which one to reopen. */
internal class FieldFocus(resume: String, private val onFocused: (String) -> Unit) {
    private var pending: String = resume
    fun expect(id: String) { pending = id }
    fun take(id: String): Boolean = (pending == id).also { if (it) pending = "" }
    fun focused(id: String) = onFocused(id)
}

internal val LocalFieldFocus = compositionLocalOf<FieldFocus?> { null }

/**
 * B05: one text field from [EditorFields], drawn the same way in creation and in Who they are: free entry,
 * Suggest, then the written choices with their skip and the user's own extra details.
 */
@Composable
internal fun SharedField(
    app: CompanionApp,
    spec: EditorFields.Spec,
    card: CharacterCard,
    latest: () -> CharacterCard,
    scope: CoroutineScope,
    onCard: (CharacterCard) -> Unit,
    modifier: Modifier = Modifier,
    label: String = spec.label,
    hint: String? = spec.hint,
    choices: Boolean = true,
    conflicts: List<Facts.Contradiction>? = null,
) {
    val engine = app.engine
    FocusField(spec.id, modifier) {
        SuggestField(label, SuggestFields.value(card, spec.id),
            { onCard(SuggestFields.apply(latest(), spec.id, it)) },
            minLines = spec.minLines, hint = hint, scope = scope,
            bioSelection = spec.id == EditorFields.BIO.id && LocalDetailHost.current != null,
            readyMade = { engine.optionSeeds(latest(), spec.id, textOnly = true) },
            suggestResult = { shown ->
                val now = latest()
                engine.suggestFieldResult(now, spec.id, shown, engine.optionSeeds(now, spec.id))
            },
            suggest = null)
        if (spec.id == EditorFields.BIO.id) EditorFields.bioNote(card.biography)?.let { Note(it) }
        if (choices && spec.picks) {
            PickedField(spec.id, card, app.behaviour.options, latest, onCard, conflicts,
                writeResult = { c, f -> engine.writeFromPicksResult(c, f) }) { c, f ->
                engine.writeFromPicks(c, f)
            }
        }
    }
}

/** Only the selection and IME composition are local. The draft owns the actual prose. */
@Composable
internal fun ProseInput(label: String, value: String, onChange: (String) -> Unit, minLines: Int, hint: String?,
                      bioSelection: Boolean): androidx.compose.ui.text.TextRange {
    var input by remember { mutableStateOf(TextFieldValue(value)) }
    val shown = if (input.text == value) input else TextFieldValue(value)
    if (shown !== input) androidx.compose.runtime.SideEffect { input = shown }
    OutlinedTextField(value = shown, onValueChange = { next ->
        input = next
        if (next.text != value) onChange(next.text)
    }, label = { Text(label) }, placeholder = hint?.let { { Text(it) } },
        minLines = minLines, modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp))
    val selection = shown.selection
    if (bioSelection && !selection.collapsed) FileBioSelection(value, selection)
    return selection
}

@Composable
private fun FileBioSelection(value: String, selection: androidx.compose.ui.text.TextRange) {
    val host = checkNotNull(LocalDetailHost.current)
    val source = BioPassages.selected(value, selection.min, selection.max) ?: return
    TextButton(enabled = host.edit == null, onClick = {
        host.change(DetailEdit(topic = "", text = source.text,
            filing = DetailFiling(topic = Entry.Topic.LIFE_SO_FAR.name, source = source)))
    }) { Text("Add selection as a detail") }
}

@Composable
internal fun FocusField(id: String, modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    val focus = LocalFieldFocus.current
    val requester = remember { FocusRequester() }
    LaunchedEffect(Unit) {
        if (focus?.take(id) == true) {
            withFrameNanos { }
            runCatching { requester.requestFocus() }
        }
    }
    Column(modifier.fillMaxWidth().focusRequester(requester)
        .onFocusChanged { if (it.hasFocus) focus?.focused(id) }) {
        content()
    }
}
