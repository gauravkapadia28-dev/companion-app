package com.companionapp.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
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
import com.companionapp.core.writeFromPicks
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
            suggest = { shown ->
                val now = latest()
                engine.suggestField(now, spec.id, shown, engine.optionSeeds(now, spec.id))
            })
        if (spec.id == EditorFields.BIO.id) EditorFields.bioNote(card.biography)?.let { Note(it) }
        if (choices && spec.picks) {
            PickedField(spec.id, card, app.behaviour.options, latest, onCard, conflicts) { c, f ->
                engine.writeFromPicks(c, f)
            }
        }
    }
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
