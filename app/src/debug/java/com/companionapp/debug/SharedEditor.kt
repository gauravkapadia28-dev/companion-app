package com.companionapp.debug

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.companionapp.CompanionApp
import com.companionapp.core.CharacterCard

/**
 * B04.1 Candidate B: a minimal debug-only shared Compose editor.
 * Connected to both FirstRun (creation) and WhoTheyAre (editing) callers for comparison.
 * Debug builds only; absent from release.
 */
@Composable
fun SharedB041Editor(
    app: CompanionApp,
    card: CharacterCard,
    onCardChange: (CharacterCard) -> Unit,
    onSave: () -> Unit,
    onCancel: () -> Unit,
    title: String = "Shared Editor (Candidate B)",
    modifier: Modifier = Modifier,
) {
    val options = app.behaviour.options
    val interestsFile = options["interests"]
    val scroll = rememberScrollState()

    Column(modifier.fillMaxWidth().verticalScroll(scroll).padding(16.dp)) {
        Text(title, style = MaterialTheme.typography.titleLarge)

        // Name field
        OutlinedTextField(
            value = card.name,
            onValueChange = { onCardChange(card.copy(name = it)) },
            label = { Text("Name") },
            modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
            singleLine = true,
        )

        // Bio field (unnamed during creation)
        OutlinedTextField(
            value = card.biography,
            onValueChange = { onCardChange(card.copy(biography = it)) },
            label = { Text("Life so far (Bio)") },
            modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
            minLines = 3,
        )

        // Interests picker with real catalogue options
        if (interestsFile != null) {
            Text("Interests", style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.padding(top = 8.dp))
            val picked = card.picks["interests"].orEmpty()
            Text("${picked.size} picked", style = MaterialTheme.typography.bodySmall)

            // Show interest chips from the real catalogue (first 30 for manageable display).
            val allOptions = interestsFile.options.take(30)
            Column(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
                allOptions.forEach { option ->
                    val selected = option.id in picked
                    FilterChip(
                        selected = selected,
                        onClick = {
                            val nextPicks = if (selected) {
                                picked - option.id
                            } else {
                                picked + option.id
                            }
                            onCardChange(card.copy(picks = card.picks + ("interests" to nextPicks)))
                        },
                        label = { Text(option.label, maxLines = 1) },
                    )
                }
            }

            if (interestsFile.options.size > 30) {
                Text("... and ${interestsFile.options.size - 30} more options",
                    style = MaterialTheme.typography.bodySmall)
            }
        }

        // Action buttons
        Row(Modifier.fillMaxWidth().padding(top = 16.dp)) {
            Button(
                onClick = onSave,
                enabled = card.name.isNotBlank(),
                modifier = Modifier.weight(1f).padding(end = 8.dp),
            ) { Text("Save") }
            Button(
                onClick = onCancel,
                modifier = Modifier.weight(1f),
            ) { Text("Cancel") }
        }
    }
}
