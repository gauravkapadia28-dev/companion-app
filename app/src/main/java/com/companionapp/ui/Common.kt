package com.companionapp.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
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

/** A Field with an optional "Suggest" button that offers up to three ideas for it. */
@Composable
fun SuggestField(label: String, value: String, onChange: (String) -> Unit, minLines: Int = 1, hint: String? = null,
                 scope: CoroutineScope, suggest: (suspend () -> List<String>)?) {
    var running by remember { mutableStateOf(false) }
    var options by remember { mutableStateOf<List<String>?>(null) }
    Column(Modifier.fillMaxWidth()) {
        Field(label, value, onChange, minLines, hint)
        if (suggest != null) {
            TextButton(onClick = {
                running = true
                options = null
                scope.launch {
                    val got = try {
                        suggest().take(3)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Exception) {
                        emptyList()
                    }
                    options = got
                    running = false
                }
            }, enabled = !running) { Text(if (running) "Thinking…" else "Suggest") }
            options?.let { list ->
                if (list.isEmpty()) Note("No ideas this time.")
                else {
                    list.forEach { option ->
                        OutlinedButton(onClick = { onChange(option); options = null }, modifier = Modifier.fillMaxWidth()) {
                            Text(option, maxLines = 3, overflow = TextOverflow.Ellipsis)
                        }
                    }
                    TextButton(onClick = { options = null }) { Text("×") }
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
fun SwitchRow(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween) {
        Text(label, modifier = Modifier.weight(1f))
        Switch(checked = checked, onCheckedChange = onChange)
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
