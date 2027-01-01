package com.companionapp.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import com.companionapp.core.CharacterCard
import com.companionapp.core.Entry
import com.companionapp.core.ProfileDetails

private enum class FieldPage(val title: String) {
    LIST("Manage fields"), CREATE("Create field"), VIEW("Field details"),
    RENAME("Rename field"), MOVE("Move field"), REMOVE("Remove field")
}

/** Changes go to the enclosing creation or editing draft only after confirmation. */
@Composable
internal fun ManageProfileFields(card: CharacterCard, nextFieldId: () -> String, onEdit: (CharacterCard) -> Unit) {
    var open by rememberSaveable { mutableStateOf(false) }
    TextButton(onClick = { open = true }) { Text("Manage fields") }
    if (!open) return
    var page by rememberSaveable { mutableStateOf(FieldPage.LIST) }
    var id by rememberSaveable { mutableStateOf("") }
    var name by rememberSaveable { mutableStateOf("") }
    var typo by rememberSaveable { mutableStateOf(false) }
    var destination by rememberSaveable { mutableStateOf<String?>(null) }
    var topic by rememberSaveable { mutableStateOf<String?>(null) }
    var failed by rememberSaveable { mutableStateOf(false) }
    val labels = fieldLabels(card)
    val field = ProfileDetails.field(card, id)
    val contents = ProfileDetails.contents(card, id)
    val removing = page == FieldPage.REMOVE
    fun back() {
        failed = false
        page = when (page) {
            FieldPage.LIST -> { open = false; return }
            FieldPage.CREATE, FieldPage.VIEW -> FieldPage.LIST
            else -> FieldPage.VIEW
        }
    }
    val ready = when (page) {
        FieldPage.CREATE -> name.isNotBlank()
        FieldPage.RENAME -> field != null && name.isNotBlank() && name.trim() != field.label
        FieldPage.MOVE -> field != null && (topic != null || destination != null)
        FieldPage.REMOVE -> field != null && (contents.entries.isEmpty() || destination != null)
        else -> false
    }
    AlertDialog(onDismissRequest = ::back, title = { Text(page.title) }, text = {
        key(page) {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                if (ProfileDetails.duplicateIds(card).isNotEmpty()) {
                    Note("Some records have missing or repeated IDs. Field changes are unavailable.")
                    return@Column
                }
                if (page == FieldPage.LIST) {
                    TextButton(onClick = { name = ""; page = FieldPage.CREATE }) { Text("Create field") }
                    card.profileFields.forEach { item ->
                        TextButton(onClick = { id = item.id; page = FieldPage.VIEW }) {
                            Text(labels.getValue(item.id))
                        }
                    }
                    return@Column
                }
                if (field != null && page != FieldPage.CREATE) {
                    Text(labels.getValue(id), style = MaterialTheme.typography.titleMedium)
                }
                if (page == FieldPage.CREATE || page == FieldPage.RENAME) {
                    Field("Field name", name, { name = it })
                    if (page == FieldPage.RENAME) {
                        FilterChip(selected = typo, onClick = { typo = !typo }, label = { Text("Correct a typo") })
                        Note(if (typo) "The misspelling won't become a search term."
                            else "You can still search by the old name.")
                    }
                    if (card.profileFields.any { (page == FieldPage.CREATE || it.id != id) && it.label == name.trim() })
                        Note("Another field has this name. They will stay separate.")
                } else if (field != null) {
                    if (page == FieldPage.VIEW) {
                        TextButton(onClick = { name = field.label; typo = false; page = FieldPage.RENAME }) { Text("Rename field") }
                        TextButton(onClick = { destination = null; topic = null; page = FieldPage.MOVE }) { Text("Move field") }
                        TextButton(onClick = { destination = null; page = FieldPage.REMOVE }) { Text("Remove field") }
                    }
                    if (contents.entries.isEmpty() && contents.fields.isEmpty()) Note("This field is empty.")
                    contents.entries.forEach { entry ->
                        Text(entry.text)
                        if (entry.note.isNotBlank()) Note(entry.note)
                    }
                    contents.fields.forEach { Text("Nested field · ${it.label}") }
                    if (removing) {
                        if (contents.fields.isNotEmpty()) Note("Nested fields move up one level with their contents.")
                        if (contents.entries.isNotEmpty()) {
                            Note("Choose where to keep the details, including their notes, tags and links.")
                            FilterChip(selected = destination == "", onClick = { destination = "" },
                                label = { Text("Unfiled") })
                        }
                    }
                    if (page == FieldPage.MOVE) {
                        Note("The whole field moves with its details and nested fields.")
                        (listOf("" to "Top level (no topic)") + Entry.Topic.entries.map { it.name to it.title }).forEach { (code, title) ->
                            FilterChip(selected = topic == code, enabled = field.parentId.isNotEmpty() || field.topic != code,
                                onClick = { topic = code; destination = null }, label = { Text(title) })
                        }
                    }
                    if (page == FieldPage.MOVE || (removing && contents.entries.isNotEmpty())) {
                        val targets = card.profileFields.filter { other ->
                            other.id != id && (removing || (other.id != field.parentId &&
                                ProfileDetails.path(card, other.id).none { it.id == id }))
                        }
                        if (targets.isNotEmpty()) Text("Other fields")
                        targets.forEach { other ->
                            FilterChip(selected = destination == other.id,
                                onClick = { destination = other.id; topic = null },
                                label = { Text(labels.getValue(other.id)) })
                        }
                    }
                }
                if (failed) Note("Couldn't change the field. Your draft is unchanged.")
            }
        }
    }, confirmButton = {
        if (page != FieldPage.LIST && page != FieldPage.VIEW) {
            TextButton(enabled = ready, onClick = {
                val next = runCatching {
                    when (page) {
                        FieldPage.CREATE -> ProfileDetails.addField(card, nextFieldId(), name)
                        FieldPage.RENAME -> ProfileDetails.renameField(card, id, name, typo)
                        FieldPage.MOVE -> ProfileDetails.moveField(card, id, topic.orEmpty(), destination.orEmpty())
                        FieldPage.REMOVE -> ProfileDetails.removeField(card, id, destination.orEmpty())
                        else -> return@TextButton
                    }
                }.getOrElse { failed = true; return@TextButton }
                onEdit(next)
                open = false
            }) { Text(if (removing) "Remove" else "Done") }
        }
    }, dismissButton = {
        TextButton(onClick = ::back) {
            Text(when (page) {
                FieldPage.LIST -> "Close"
                FieldPage.VIEW -> "Back"
                else -> "Cancel"
            })
        }
    })
}
