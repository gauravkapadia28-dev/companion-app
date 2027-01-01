package com.companionapp.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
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
import androidx.compose.ui.text.font.FontWeight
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
    ClearableField("Outfit for these pictures", choices.outfit,
        { onChange(choices.copy(outfit = it)) }, { onChange(choices.copy(outfit = "")) })
    ClearableField("Any other change, just this once", choices.change,
        { onChange(choices.copy(change = it)) }, { onChange(choices.copy(change = "")) })
    ChipGroup {
        TextButton(onClick = { shown = !shown }) { Text(if (shown) "Hide what will be sent" else "Show what will be sent") }
        if (choices != PictureChoices()) TextButton(onClick = { onChange(PictureChoices()) }) { Text("Use their usual look") }
    }
    if (shown) requests.forEachIndexed { i, r ->
        when (r) {
            is ImageSanitiser.Outcome.Ok -> Note("Picture ${i + 1}: " + r.prompt)
            is ImageSanitiser.Outcome.Refused -> Surface(
                color = MaterialTheme.colorScheme.errorContainer,
                shape = RoundedCornerShape(8.dp),
                modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
            ) {
                Text("Picture ${i + 1} refused: ${r.reason}",
                    style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onErrorContainer,
                    modifier = Modifier.padding(8.dp))
            }
        }
    }
}

@Composable
private fun ClearableField(label: String, value: String, onChange: (String) -> Unit, onClear: () -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.weight(1f)) {
            Field(label, value, onChange)
        }
        TextButton(enabled = value.isNotEmpty(), onClick = onClear) { Text("Clear") }
    }
}
