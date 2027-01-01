package com.companionapp.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.Card
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.saveable.Saver
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.companionapp.core.lenientJson
import kotlinx.serialization.KSerializer

/** A button whose spoken label says which thing it acts on, for rows that repeat the same word. */
@Composable
internal fun NamedButton(text: String, spoken: String = text, enabled: Boolean = true, onClick: () -> Unit) {
    TextButton(onClick = onClick, enabled = enabled, modifier = Modifier.semantics { contentDescription = spoken }) { Text(text) }
}

/** A tick box read out together with its words. */
@Composable
internal fun TickRow(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().toggleable(value = checked, role = Role.Checkbox, onValueChange = onChange)
        .defaultMinSize(minHeight = 48.dp), verticalAlignment = Alignment.CenterVertically) {
        Checkbox(checked = checked, onCheckedChange = null)
        Text(label, modifier = Modifier.weight(1f).padding(start = 8.dp))
    }
}

/** One of several answers, as chips that wrap. */
@Composable
internal fun <T> Choices(options: List<Pair<T, String>>, selected: T?, onPick: (T) -> Unit) {
    ChipGroup { options.forEach { (value, label) -> FilterChip(selected = value == selected, onClick = { onPick(value) }, label = { Text(label) }) } }
}

@Composable
internal fun Boxed(content: @Composable () -> Unit) {
    Card(Modifier.fillMaxWidth().padding(vertical = 4.dp)) { Column(Modifier.padding(12.dp)) { content() } }
}

/** Keeps a typed value through a rotation or a visit elsewhere. */
internal fun <T> jsonSaver(serializer: KSerializer<T>): Saver<T, String> =
    Saver(
        save = { lenientJson.encodeToString(serializer, it) },
        restore = { raw -> runCatching { lenientJson.decodeFromString(serializer, raw) }.getOrNull() },
    )
