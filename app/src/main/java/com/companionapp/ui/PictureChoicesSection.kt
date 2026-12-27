package com.companionapp.ui

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.companionapp.core.ImageSanitiser
import com.companionapp.core.PictureChoices

/**
 * What the next pictures include, leave out or change. Nothing is saved to their looks. [requests] are the very
 * descriptions that will be sent, so what is shown here is what goes.
 */
@Composable
internal fun PictureChoicesSection(details: List<String>, choices: PictureChoices, onChange: (PictureChoices) -> Unit,
                                   requests: List<ImageSanitiser.Outcome>) {
    var shown by rememberSaveable { mutableStateOf(false) }
    Section("For these pictures")
    Note("Just this once: their saved looks stay as they are. Changing these costs nothing.")
    details.forEach { detail ->
        val included = detail !in choices.leaveOut
        Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).toggleable(value = included, role = Role.Checkbox) { on ->
            onChange(choices.copy(leaveOut = if (on) choices.leaveOut - detail else choices.leaveOut + detail))
        }, verticalAlignment = Alignment.CenterVertically) {
            Checkbox(checked = included, onCheckedChange = null)
            Text(detail, modifier = Modifier.padding(start = 8.dp))
        }
    }
    Field("Outfit for these pictures", choices.outfit, { onChange(choices.copy(outfit = it)) })
    Field("Any other change, just this once", choices.change, { onChange(choices.copy(change = it)) })
    ChipGroup {
        TextButton(onClick = { shown = !shown }) { Text(if (shown) "Hide what will be sent" else "Show what will be sent") }
        if (choices != PictureChoices()) TextButton(onClick = { onChange(PictureChoices()) }) { Text("Use their usual look") }
    }
    if (shown) requests.forEachIndexed { i, r ->
        Note("Picture ${i + 1}: " + when (r) {
            is ImageSanitiser.Outcome.Ok -> r.prompt
            is ImageSanitiser.Outcome.Refused -> r.reason
        })
    }
}
