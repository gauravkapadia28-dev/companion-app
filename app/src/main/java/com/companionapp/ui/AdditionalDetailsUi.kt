package com.companionapp.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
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
import com.companionapp.core.SupplementalDetail
import com.companionapp.core.SupplementalDetails

/**
 * Round 4, A8: "Additional details" under a topic. Each returned or locally added detail is a
 * stand-alone editable line with its own ID; Edit and Remove change only that line.
 */
@Composable
fun AdditionalDetails(topic: String, card: CharacterCard, onChange: (CharacterCard) -> Unit) {
    val app = LocalContext.current.applicationContext as? CompanionApp
    val list = SupplementalDetails.all(card, topic)
    var editing by remember { mutableStateOf<SupplementalDetail?>(null) }
    var adding by remember { mutableStateOf(false) }
    var text by remember { mutableStateOf("") }
    if (list.isEmpty() && !adding) {
        TextButton(onClick = { adding = true; text = "" }) { Text("Add a detail") }
        return
    }
    Text("Additional details", style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(top = 8.dp))
    list.forEach { detail ->
        Column(Modifier.fillMaxWidth().padding(vertical = 2.dp)) {
            Text("• ${detail.text}")
            Row {
                TextButton(onClick = { editing = detail; text = detail.text }) { Text("Edit") }
                TextButton(onClick = { onChange(SupplementalDetails.remove(card, topic, detail.id)) }) { Text("Remove") }
            }
        }
    }
    TextButton(onClick = { adding = true; text = "" }) { Text("Add a detail") }

    if (adding || editing != null) {
        AlertDialog(
            onDismissRequest = { adding = false; editing = null },
            title = { Text(if (editing != null) "Edit detail" else "Add a detail") },
            text = {
                OutlinedTextField(
                    value = text, onValueChange = { if (it.length <= 240) text = it },
                    modifier = Modifier.fillMaxWidth(), label = { Text("The detail") },
                )
            },
            confirmButton = {
                TextButton(enabled = text.isNotBlank(), onClick = {
                    val trimmed = text.trim()
                    val current = editing
                    if (current != null) {
                        onChange(SupplementalDetails.edit(card, topic, current.id, trimmed))
                    } else {
                        // Round 4, A-D3 (D12): collision-free with imported/local/returned detail IDs.
                        val id = app?.store?.let { SupplementalDetails.nextDetailId(it, card) }
                            ?: (SupplementalDetails.ID_PREFIX + System.nanoTime())
                        onChange(SupplementalDetails.add(card, topic, id, trimmed, app?.clock?.now() ?: System.currentTimeMillis()))
                    }
                    adding = false
                    editing = null
                }) { Text("Save") }
            },
            dismissButton = { TextButton(onClick = { adding = false; editing = null }) { Text("Cancel") } },
        )
    }
}
