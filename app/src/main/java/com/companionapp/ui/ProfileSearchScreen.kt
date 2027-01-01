package com.companionapp.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.runtime.key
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
import com.companionapp.core.Entry
import com.companionapp.core.LinkKind
import com.companionapp.core.PassageState
import com.companionapp.core.People
import com.companionapp.core.PeopleBook
import com.companionapp.core.ProfileDetails
import com.companionapp.core.ProfileSearch
import com.companionapp.core.ShapingEvent

/**
 * B05 (S14): offline search by wording, tag and person. A result opens at its exact passage, and Back returns
 * to the same place in the results, also after that passage has moved or been removed.
 */
@Composable
internal fun ProfileSearchScreen(card: CharacterCard, cast: List<CastMember>, onBack: () -> Unit,
                                 onGoTo: (String) -> Unit, onEdit: (CharacterCard) -> Unit,
                                 nextEntryId: () -> String, initialUnfiled: Boolean = false,
                                 profileBook: PeopleBook = PeopleBook(), events: List<ShapingEvent> = emptyList(),
                                 now: () -> Long = { System.currentTimeMillis() }) {
    var query by rememberSaveable { mutableStateOf("") }
    var tag by rememberSaveable { mutableStateOf<String?>(null) }
    var person by rememberSaveable { mutableStateOf<String?>(null) }
    var selectedTopic by rememberSaveable { mutableStateOf<Entry.Topic?>(null) }
    var unfiled by rememberSaveable { mutableStateOf(initialUnfiled) }
    var openRef by rememberSaveable { mutableStateOf<String?>(null) }
    var trail by rememberSaveable { mutableStateOf(arrayListOf<String>()) }
    val scroll = rememberScrollState()
    val ref = openRef?.let { ProfileSearch.Ref.decode(it) }
    fun back() {
        if (ref == null) return onBack()
        openRef = trail.lastOrNull()
        if (trail.isNotEmpty()) trail = ArrayList(trail.dropLast(1))
    }
    BackHandler(enabled = ref != null) { back() }
    Column(Modifier.fillMaxSize()) {
        TopBar(if (ref == null) "Search details" else "Passage",
            onBack = ::back)
        if (ref == null) {
            Column(Modifier.weight(1f).verticalScroll(scroll).padding(horizontal = 16.dp).padding(bottom = 40.dp)) {
                Field("Words, a name or a tag", query, { query = it })
                Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Entry.Topic.entries.forEach { t ->
                        FilterChip(selected = selectedTopic == t,
                            onClick = { selectedTopic = if (selectedTopic == t) null else t },
                            label = { Text(t.title) })
                    }
                }
                if (unfiled || card.profileEntries.any { com.companionapp.core.ProfileDetails.isUnfiled(card, it) }) {
                    FilterChip(selected = unfiled, onClick = { unfiled = !unfiled }, label = { Text("Unfiled") })
                }
                // Keep the active filter visible even if its last matching entry was deleted.
                val tags = (ProfileSearch.tags(card) + listOfNotNull(tag)).distinct()
                if (tags.isNotEmpty()) {
                    Text("Tags", style = MaterialTheme.typography.labelLarge)
                    ChipGroup {
                        tags.forEach { t ->
                            FilterChip(selected = tag == t, onClick = { tag = if (tag == t) null else t },
                                label = { Text(t) })
                        }
                    }
                }
                if (person != null && cast.none { it.id == person }) {
                    TextButton(onClick = { person = null }) { Text("Remove unavailable person filter") }
                }
                if (cast.isNotEmpty()) {
                    Text("People", style = MaterialTheme.typography.labelLarge)
                    ChipGroup {
                        val labels = personLabels(cast)
                        cast.forEach { p ->
                            val label = labels.getValue(p.id)
                            FilterChip(selected = person == p.id,
                                onClick = { person = if (person == p.id) null else p.id }, label = { Text(label) })
                        }
                    }
                }
                val hits = remember(card, cast, query, tag, person, unfiled, selectedTopic) {
                    ProfileSearch.search(card, cast, query, tag, person, unfiled, topic = selectedTopic?.name)
                }
                val filters = unfiled || tag != null || person != null || selectedTopic != null
                val asked = query.isNotBlank() || filters
                if (!asked) Note("Search everything written about them, on this phone.")
                else if (hits.isEmpty()) {
                    Note(if (filters) "Nothing matches with these filters." else "Nothing matches.")
                    if (filters) {
                        TextButton(onClick = { unfiled = false; tag = null; person = null; selectedTopic = null }) { Text("Clear filters") }
                    }
                    if (query.isNotBlank()) {
                        TextButton(onClick = {
                            onEdit(ProfileDetails.add(card, nextEntryId(), query.trim(), at = now()))
                        }) { Text("Add \"$query\" as a detail") }
                    }
                }
                hits.forEach { hit ->
                    if (hit.badges.isNotEmpty()) {
                        Row(Modifier.padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            hit.badges.forEach { Badge(it) }
                        }
                    }
                    val tagged = if (hit.tags.isEmpty()) "" else " \u00b7 " + hit.tags.joinToString(", ")
                    SummaryRow(hit.title + tagged, hit.snippet, onClick = { openRef = hit.ref.encode() })
                }
            }
        } else {
            key(ref) {
                Passage(card, cast, profileBook, events, ref, onGoTo, onEdit, nextEntryId, Modifier.weight(1f)) { id ->
                    val next = ProfileSearch.Ref(ProfileSearch.Kind.SAVED_ENTRY, id).encode()
                    val previous = trail.indexOf(next)
                    trail = if (previous < 0) ArrayList(trail + ref.encode()) else ArrayList(trail.take(previous))
                    openRef = next
                }
            }
        }
    }
}

@Composable
private fun Badge(text: String) {
    Text(text, style = MaterialTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.onSecondaryContainer,
        modifier = Modifier.background(MaterialTheme.colorScheme.secondaryContainer, RoundedCornerShape(50))
            .padding(horizontal = 8.dp, vertical = 2.dp))
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun Passage(card: CharacterCard, cast: List<CastMember>, profileBook: PeopleBook,
                    events: List<ShapingEvent>, ref: ProfileSearch.Ref,
                    onGoTo: (String) -> Unit, onEdit: (CharacterCard) -> Unit,
                    nextEntryId: () -> String, modifier: Modifier, onOpen: (String) -> Unit) {
    val opened = ProfileSearch.open(card, cast, ref)
    Column(modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp)
        .padding(bottom = 40.dp)) {
        if (opened == null) {
            Note(if (ref.kind == ProfileSearch.Kind.SAVED_ENTRY)
                "This detail is no longer in your draft. Go back to see the remaining results."
            else "That passage is no longer there. It was removed or rewritten.")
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
        if (ref.kind == ProfileSearch.Kind.SAVED_ENTRY && ProfileDetails.duplicateIds(card).isEmpty()) {
            val entry = ProfileDetails.entry(card, ref.key) ?: return@Column
            entry.passage?.let { source ->
                BioSource(card.biography, source,
                    onPick = { onEdit(ProfileDetails.choosePassage(card, entry.id, it)) },
                    onUnlink = { onEdit(ProfileDetails.setPassage(card, entry.id, null)) })
            }
            if (entry.attributionPending) {
                Note("Who is this about? Leave it open to keep it out of replies.")
                val labels = personLabels(cast)
                People.pendingChoices(profileBook, entry).forEach { choice ->
                    TextButton(onClick = {
                        onEdit(People.assign(profileBook.copy(card = card), entry.id, choice.id).card)
                    }) { Text("Assign to " + labels.getValue(choice.id)) }
                }
            }
            val links = if (entry.attributionPending) entry.links.filterNot { it.kind == LinkKind.PERSON } else entry.links
            DetailLinks(card, if (entry.attributionPending) emptyList() else cast, entry.id, links, events = events, onToggle = { link ->
                if (link in entry.links) onEdit(ProfileDetails.unlink(card, entry.id, link))
                else if (ProfileDetails.available(card, cast, link, events)) onEdit(ProfileDetails.link(card, entry.id, link))
            }, onOpen = onOpen)
            if (card.profileFields.isNotEmpty()) MoveDetail(card, ref.key, onEdit)
            DeleteDetail(card, cast, events, ref.key, nextEntryId, onEdit)
        }
    }
}

@Composable
private fun MoveDetail(card: CharacterCard, id: String, onEdit: (CharacterCard) -> Unit) {
    val entry = ProfileDetails.entry(card, id) ?: return
    var choosing by rememberSaveable(id) { mutableStateOf(false) }
    var moved by rememberSaveable(id) { mutableStateOf(false) }
    OutlinedButton(onClick = { choosing = true }) { Text("Move detail") }
    if (moved) Note("Moved in your draft.")
    if (!choosing) return
    val current = if (ProfileDetails.isUnfiled(card, entry)) "" else entry.fieldId
    val labels = fieldLabels(card)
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

@Composable
private fun DeleteDetail(card: CharacterCard, cast: List<CastMember>, events: List<ShapingEvent>, id: String,
                         nextEntryId: () -> String, onEdit: (CharacterCard) -> Unit) {
    var asking by rememberSaveable(id) { mutableStateOf(false) }
    TextButton(onClick = { asking = true }) { Text("Delete detail") }
    if (!asking) return
    val preview = ProfileDetails.deletion(card, id) ?: return
    val entry = preview.entry
    val passage = preview.passage as? PassageState.Found
    val original = passage?.let { card.biography.substring(it.start, it.end) }
    var bio by rememberSaveable(id, original) { mutableStateOf(original.orEmpty()) }
    var keep by rememberSaveable(id, entry.note) { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    AlertDialog(onDismissRequest = { asking = false }, title = { Text("Delete this detail?") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Text(entry.text)
                Note("This changes your draft. The saved profile stays the same until you apply it.")
                if (entry.note.isNotBlank()) {
                    Text("Note: ${entry.note}")
                    FilterChip(selected = keep, onClick = { keep = !keep },
                        label = { Text("Keep note in Unfiled") })
                }
                if (entry.tags.isNotEmpty()) Text("Tags removed: ${entry.tags.joinToString()}")
                if (entry.links.isNotEmpty() || preview.linkedFrom.isNotEmpty()) {
                    Text("Links removed")
                    entry.links.forEach { link ->
                        val name = when (link.kind) {
                            LinkKind.ENTRY -> ProfileDetails.entry(card, link.targetId)?.text
                            LinkKind.EVENT -> events.singleOrNull { it.id == link.targetId }?.title
                            LinkKind.PERSON -> cast.singleOrNull { link.targetId in it.allIds }?.let {
                                listOf(it.name, it.relation).filter(String::isNotBlank).joinToString(" · ")
                            }
                            else -> null
                        }
                        Text("${link.kind.name.lowercase().replaceFirstChar { it.uppercase() }}: ${name ?: link.targetId}")
                    }
                    preview.linkedFrom.forEach { Text("From: ${it.text}") }
                }
                if (original != null) {
                    Note("This passage stays in the Bio unless you edit it here.")
                    Field("Bio passage", bio, { bio = it }, minLines = 2)
                } else if (preview.passage is PassageState.Ambiguous) {
                    Note("The Bio passage needs confirmation. The Bio will stay unchanged.")
                }
                if (failed) Note("Couldn't keep the note. Your detail is still here. Try again.")
            }
        },
        confirmButton = {
            TextButton(onClick = {
                val noteId = if (keep) runCatching(nextEntryId).getOrElse {
                    failed = true
                    return@TextButton
                } else null
                val after = ProfileDetails.delete(card, id, noteId)
                onEdit(if (passage != null && bio != original) after.copy(
                    biography = card.biography.replaceRange(passage.start, passage.end, bio)) else after)
                asking = false
            }) { Text("Delete") }
        },
        dismissButton = { TextButton(onClick = { asking = false }) { Text("Cancel") } })
}
