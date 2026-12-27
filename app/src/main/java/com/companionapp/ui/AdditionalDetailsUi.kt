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
    var tags by remember { mutableStateOf("") }
    var moving by remember { mutableStateOf<String?>(null) }
    if (list.isEmpty() && !adding) {
        TextButton(onClick = { adding = true; text = ""; tags = "" }) { Text("Add a detail") }
        return
    }
    Text("Additional details", style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(top = 8.dp))
    list.forEach { detail ->
        Column(Modifier.fillMaxWidth().padding(vertical = 2.dp)) {
            Text("• ${detail.text}")
            if (detail.tags.isNotEmpty()) Note("Tags: " + detail.tags.joinToString(", "))
            Row {
                TextButton(onClick = { editing = detail; text = detail.text; tags = detail.tags.joinToString(", ") }) {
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
    TextButton(onClick = { adding = true; text = ""; tags = "" }) { Text("Add a detail") }

    if (adding || editing != null) {
        AlertDialog(
            onDismissRequest = { adding = false; editing = null },
            title = { Text(if (editing != null) "Edit detail" else "Add a detail") },
            text = {
                Column {
                    OutlinedTextField(
                        value = text, onValueChange = { if (it.length <= 240) text = it },
                        modifier = Modifier.fillMaxWidth(), label = { Text("The detail") },
                    )
                    OutlinedTextField(
                        value = tags, onValueChange = { if (it.length <= 120) tags = it },
                        modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                        label = { Text("Tags, separated by commas") },
                    )
                }
            },
            confirmButton = {
                TextButton(enabled = text.isNotBlank(), onClick = {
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
                    adding = false
                    editing = null
                }) { Text("Save") }
            },
            dismissButton = { TextButton(onClick = { adding = false; editing = null }) { Text("Cancel") } },
        )
    }
}
