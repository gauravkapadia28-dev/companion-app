package com.companionapp.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.platform.LocalContext
import com.companionapp.CompanionApp
import com.companionapp.core.suggestDetail
import com.companionapp.core.suggestDetailResult
import com.companionapp.core.CharacterCard
import com.companionapp.core.DetailEdit
import com.companionapp.core.DetailFiling
import com.companionapp.core.Entry
import com.companionapp.core.BioPassages
import com.companionapp.core.CastMember
import com.companionapp.core.ProfileDetails
import com.companionapp.core.ShapingEvent

@Composable
internal fun ProfileDetailActions(card: CharacterCard, onEdit: (CharacterCard) -> Unit,
                                 nextFieldId: () -> String, onSearch: (Boolean) -> Unit,
                                 topic: Entry.Topic? = null) {
    val host = checkNotNull(LocalDetailHost.current)
    Row {
        TextButton(onClick = { onSearch(false) }) { Text("Search details") }
        TextButton(enabled = host.edit == null, onClick = {
            host.change(DetailEdit(topic = "", filing = DetailFiling(topic = topic?.name.orEmpty())))
        }) { Text("Add a detail") }
    }
    if (topic != null) return
    val unfiled = ProfileDetails.unfiled(card)
    Row {
        ManageProfileFields(card, nextFieldId, onEdit)
        if (unfiled.isNotEmpty()) {
            TextButton(onClick = { onSearch(true) }) { Text("Unfiled (${unfiled.size})") }
        }
    }
}

@Composable
internal fun ProfileDetailDialog(card: CharacterCard, cast: List<CastMember> = emptyList(),
                                 events: List<ShapingEvent> = emptyList(),
                                 onDone: (DetailEdit) -> Boolean) {
    val host = checkNotNull(LocalDetailHost.current)
    val edit = host.edit ?: return
    val filing = edit.filing ?: return
    var failed by remember { mutableStateOf(false) }
    fun choose(next: DetailFiling) = host.change(edit.copy(filing = next))
    AlertDialog(onDismissRequest = { host.change(null) }, title = { Text("Add a detail") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                val app = LocalContext.current.applicationContext as CompanionApp
                SuggestField("The detail", edit.text, { host.change(edit.copy(text = it)) },
                    minLines = 3, scope = rememberCoroutineScope(),
                    suggestResult = { shown -> app.engine.suggestDetailResult(edit.text, shown, draft = card) }) { shown ->
                    app.engine.suggestDetail(edit.text, shown, draft = card)
                }
                filing.source?.let { source ->
                    Text("From Bio")
                    Text(source.text)
                    BioSource(card.biography, source, onPick = {
                        choose(filing.copy(source = BioPassages.selected(card.biography, it.start, it.end)))
                    }, onUnlink = { choose(filing.copy(source = null)) })
                }
                Field("Note (optional)", filing.note, { choose(filing.copy(note = it)) }, minLines = 2)
                Field("Tags (comma separated)", edit.tags, { host.change(edit.copy(tags = it)) })
                val typed = edit.tags.substringAfterLast(',').trim()
                if (typed.isNotEmpty()) {
                    ProfileDetails.tagSuggestions(card, typed).filter { it != typed }.take(5).forEach { tag ->
                        TextButton(onClick = {
                            val prefix = edit.tags.substringBeforeLast(',', "").trim()
                            host.change(edit.copy(tags = if (prefix.isEmpty()) tag else "$prefix, $tag"))
                        }) { Text(tag) }
                    }
                }
                DetailLinks(card, cast, null, filing.links, events = events, onToggle = { link ->
                    choose(filing.copy(links = if (link in filing.links) filing.links - link else filing.links + link))
                })
                Field("Add to a field (optional)", filing.query, {
                    choose(filing.copy(query = it, create = false, fieldId = ""))
                })
                if (filing.query.isNotBlank() && !filing.create) {
                    TextButton(
                        onClick = { choose(filing.copy(fieldId = "", create = true)) },
                        modifier = Modifier.fillMaxWidth()
                            .background(MaterialTheme.colorScheme.secondaryContainer, RoundedCornerShape(8.dp)),
                    ) { Text("Create new field: \"${filing.query.trim()}\"") }
                }
                val labels = fieldLabels(card)
                val selected = labels[filing.fieldId]?.takeIf { filing.fieldId.isNotEmpty() }
                when {
                    filing.create -> {
                        val location = Entry.Topic.of(filing.topic)?.title ?: "Top level (no topic)"
                        Note("New field · $location › ${filing.query.trim()}")
                    }
                    filing.fieldId.isEmpty() && filing.query.isBlank() -> Note("This detail will go in Unfiled.")
                    selected != null -> Note("Selected · $selected")
                    filing.fieldId.isNotEmpty() -> Note("That field is unavailable. Choose another field or Unfiled.")
                    else -> Note("Choose a field or create a new one.")
                }
                if (filing.query.isNotBlank() || filing.fieldId.isNotEmpty()) {
                    TextButton(onClick = { choose(filing.copy(query = "", fieldId = "", create = false)) }) { Text("Use Unfiled") }
                }
                ProfileDetails.matchingFields(card, filing.query).forEach { field ->
                    TextButton(onClick = {
                        choose(filing.copy(query = field.label, fieldId = field.id, create = false))
                    }) { Text(labels.getValue(field.id)) }
                }
                if (failed) Note("Couldn't add this detail. Your words are still here. Try again.")
            }
        },
        confirmButton = {
            TextButton(enabled = edit.text.isNotBlank() && filing.resolved(card) &&
                filing.links.all { ProfileDetails.available(card, cast, it, events) }, onClick = {
                failed = !runCatching { onDone(edit) }.getOrDefault(false)
            }) { Text("Done") }
        },
        dismissButton = { TextButton(onClick = { host.change(null) }) { Text("Cancel") } })
}

/** Number duplicate paths in card order, independent of the user's filter. */
internal fun fieldLabels(card: CharacterCard): Map<String, String> {
    val choices = card.profileFields.map { it.id to ProfileDetails.location(card, it.id) } + ("" to "Unfiled")
    val counts = choices.groupingBy { it.second }.eachCount()
    val positions = mutableMapOf<String, Int>()
    return choices.associate { (key, label) ->
        val n = positions.getOrDefault(label, 0) + 1
        positions[label] = n
        val total = counts.getValue(label)
        key to if (total == 1) label else "$label ($n of $total)"
    }
}
