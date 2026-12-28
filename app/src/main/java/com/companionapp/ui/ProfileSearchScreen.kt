package com.companionapp.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.FilterChip
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import com.companionapp.core.CastMember
import com.companionapp.core.CharacterCard
import com.companionapp.core.ProfileDetails
import com.companionapp.core.ProfileSearch

/**
 * B05 (S14): offline search by wording, tag and person. A result opens at its exact passage, and Back returns
 * to the same place in the results, also after that passage has moved or been removed.
 */
@Composable
internal fun ProfileSearchScreen(card: CharacterCard, cast: List<CastMember>, onBack: () -> Unit,
                                 onGoTo: (String) -> Unit, onEdit: ((CharacterCard) -> Unit)? = null) {
    var query by rememberSaveable { mutableStateOf("") }
    var tag by rememberSaveable { mutableStateOf<String?>(null) }
    var person by rememberSaveable { mutableStateOf<String?>(null) }
    var unfiled by rememberSaveable { mutableStateOf(false) }
    var openRef by rememberSaveable { mutableStateOf<String?>(null) }
    val scroll = rememberScrollState()
    val ref = openRef?.let { ProfileSearch.Ref.decode(it) }
    BackHandler(enabled = ref != null) { openRef = null }
    Column(Modifier.fillMaxSize()) {
        TopBar(if (ref == null) "Search profile" else "Passage",
            onBack = { if (ref != null) openRef = null else onBack() })
        if (ref == null) {
            Column(Modifier.weight(1f).verticalScroll(scroll).padding(horizontal = 16.dp).padding(bottom = 40.dp)) {
                Field("Words, a name or a tag", query, { query = it })
                if (unfiled || card.profileEntries.any { com.companionapp.core.ProfileDetails.isUnfiled(card, it) }) {
                    FilterChip(selected = unfiled, onClick = { unfiled = !unfiled }, label = { Text("Unfiled") })
                }
                val tags = ProfileSearch.tags(card)
                if (tags.isNotEmpty()) {
                    Text("Tags", style = MaterialTheme.typography.labelLarge)
                    ChipGroup {
                        tags.forEach { t ->
                            FilterChip(selected = tag == t, onClick = { tag = if (tag == t) null else t },
                                label = { Text(t) })
                        }
                    }
                }
                if (cast.isNotEmpty()) {
                    Text("People", style = MaterialTheme.typography.labelLarge)
                    ChipGroup {
                        cast.forEach { p ->
                            val label = if (p.relation.isBlank()) p.name else "${p.name} \u00b7 ${p.relation}"
                            FilterChip(selected = person == p.id,
                                onClick = { person = if (person == p.id) null else p.id }, label = { Text(label) })
                        }
                    }
                }
                val hits = remember(card, cast, query, tag, person, unfiled) {
                    ProfileSearch.search(card, cast, query, tag, person, unfiled)
                }
                val asked = query.isNotBlank() || unfiled || tag != null || person != null
                if (!asked) Note("Search everything written about them, on this phone.")
                else if (hits.isEmpty()) {
                    Note(if (unfiled || tag != null || person != null) "Nothing matches with these filters." else "Nothing matches.")
                    if (unfiled || tag != null || person != null) {
                        TextButton(onClick = { unfiled = false; tag = null; person = null }) { Text("Clear filters") }
                    }
                }
                hits.forEach { hit ->
                    val tagged = if (hit.tags.isEmpty()) "" else " \u00b7 " + hit.tags.joinToString(", ")
                    SummaryRow(hit.title + tagged, hit.snippet, onClick = { openRef = hit.ref.encode() })
                }
            }
        } else {
            Passage(card, cast, ref, onGoTo, onEdit, Modifier.weight(1f))
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun Passage(card: CharacterCard, cast: List<CastMember>, ref: ProfileSearch.Ref,
                    onGoTo: (String) -> Unit, onEdit: ((CharacterCard) -> Unit)?, modifier: Modifier) {
    val opened = ProfileSearch.open(card, cast, ref)
    Column(modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp)
        .padding(bottom = 40.dp)) {
        if (opened == null) {
            Note("That passage is no longer there. It was removed or rewritten.")
            return@Column
        }
        val show = remember { BringIntoViewRequester() }
        LaunchedEffect(ref) {
            withFrameNanos { }
            show.bringIntoView()
        }
        Text(opened.title, style = MaterialTheme.typography.labelLarge)
        val before = opened.full.substring(0, opened.start).trim()
        val after = opened.full.substring(opened.end).trim()
        if (before.isNotEmpty()) Text(before, modifier = Modifier.padding(top = 8.dp))
        Text(opened.full.substring(opened.start, opened.end),
            modifier = Modifier.padding(top = 8.dp).bringIntoViewRequester(show)
                .background(MaterialTheme.colorScheme.primaryContainer).padding(4.dp),
            textDecoration = TextDecoration.Underline,
            color = MaterialTheme.colorScheme.onPrimaryContainer)
        if (after.isNotEmpty()) Text(after, modifier = Modifier.padding(top = 8.dp))
        val field = opened.field
        if (field != null) OutlinedButton(onClick = { onGoTo(field) }) { Text("Go to this field") }
        if (ref.kind == ProfileSearch.Kind.SAVED_ENTRY && onEdit != null &&
            card.profileFields.isNotEmpty() && ProfileDetails.duplicateIds(card).isEmpty()) {
            MoveDetail(card, ref.key, onEdit)
        }
    }
}

@Composable
private fun MoveDetail(card: CharacterCard, id: String, onEdit: (CharacterCard) -> Unit) {
    val entry = ProfileDetails.entry(card, id) ?: return
    var choosing by rememberSaveable(id) { mutableStateOf(false) }
    var moved by rememberSaveable(id) { mutableStateOf(false) }
    OutlinedButton(onClick = { choosing = true }) { Text("Move detail") }
    if (moved) Note("Moved in your draft. Return to Who they are to save.")
    if (!choosing) return
    val current = if (ProfileDetails.isUnfiled(card, entry)) "" else entry.fieldId
    val choices = card.profileFields.map { it.id to ProfileDetails.location(card, it.id) } + ("" to "Unfiled")
    val counts = choices.groupingBy { it.second }.eachCount()
    val positions = mutableMapOf<String, Int>()
    val labels = choices.map { (key, label) ->
        val n = positions.getOrDefault(label, 0) + 1
        positions[label] = n
        val total = counts.getValue(label)
        key to if (total == 1) label else "$label ($n of $total)"
    }
    AlertDialog(onDismissRequest = { choosing = false }, title = { Text("Move detail") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                labels.forEach { (key, label) ->
                    TextButton(enabled = key != current, onClick = {
                        onEdit(ProfileDetails.move(card, id, key))
                        moved = true
                        choosing = false
                    }) { Text(if (key == current) "$label · Current" else label) }
                }
            }
        },
        confirmButton = { TextButton(onClick = { choosing = false }) { Text("Cancel") } })
}
