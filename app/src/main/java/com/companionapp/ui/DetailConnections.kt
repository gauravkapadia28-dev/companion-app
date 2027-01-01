package com.companionapp.ui

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import com.companionapp.core.BioPassage
import com.companionapp.core.BioPassages
import com.companionapp.core.CastMember
import com.companionapp.core.CharacterCard
import com.companionapp.core.LinkKind
import com.companionapp.core.PassageState
import com.companionapp.core.ProfileDetails
import com.companionapp.core.ProfileLink
import com.companionapp.core.ShapingEvent

internal fun numbered(rows: List<Pair<String, String>>): Map<String, String> {
    val totals = rows.groupingBy { it.second }.eachCount()
    val seen = mutableMapOf<String, Int>()
    return rows.associate { (id, name) ->
        val index = seen.getOrDefault(name, 0) + 1
        seen[name] = index
        val total = totals.getValue(name)
        id to if (total == 1) name else "$name ($index of $total)"
    }
}

internal fun personLabels(cast: List<CastMember>) = numbered(cast.map {
    it.id to listOf(it.name, it.relation).filter(String::isNotBlank).joinToString(" · ")
})

@Composable
internal fun DetailLinks(card: CharacterCard, cast: List<CastMember>, owner: String?,
                         links: List<ProfileLink>, onToggle: (ProfileLink) -> Unit,
                         events: List<ShapingEvent> = emptyList(),
                         onOpen: ((String) -> Unit)? = null) {
    val stories = remember(events) {
        numbered(events.filter { it.id.isNotBlank() }.map { event ->
            val title = event.title.ifBlank { event.whatHappened.take(60) }.ifBlank { "Untitled story" }
            event.id to listOf(title, event.whenText).filter(String::isNotBlank).joinToString(" · ")
        })
    }
    var reading by rememberSaveable(owner) { mutableStateOf<String?>(null) }
    reading?.let { id ->
        val event = events.singleOrNull { it.id == id }
        AlertDialog(onDismissRequest = { reading = null },
            title = { Text(stories[id] ?: "Story unavailable") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    if (event == null) Text("This story is no longer available.")
                    else {
                        Text(event.whatHappened.ifBlank { "No description yet." })
                        if (event.people.isNotEmpty()) Text(event.people.joinToString())
                        if (event.effectNow.isNotBlank()) Text(event.effectNow)
                    }
                }
            },
            confirmButton = { TextButton(onClick = { reading = null }) { Text("Back to detail") } })
    }
    for (link in links.filter { it.kind == LinkKind.EVENT }) {
        if (ProfileDetails.available(card, cast, link, events)) {
            TextButton(onClick = { reading = link.targetId }) { Text("Open story · ${stories[link.targetId]}") }
        } else {
            TextButton(onClick = { onToggle(link) }) { Text("Remove unavailable story link") }
        }
    }
    val people = remember(cast) { personLabels(cast) }
    val entries = remember(card) {
        val fields = fieldLabels(card)
        numbered(card.profileEntries.map {
            it.id to listOf(it.text, it.note, fields[it.fieldId] ?: "Unfiled")
                .filter(String::isNotBlank).joinToString(" · ")
        })
    }
    val supported = links.filter { it.kind == LinkKind.ENTRY || it.kind == LinkKind.PERSON }
    if (supported.isEmpty() && people.isEmpty() && entries.keys.none { it != owner } && stories.isEmpty()) return
    var expanded by rememberSaveable(owner) { mutableStateOf(false) }
    var filter by rememberSaveable(owner) { mutableStateOf("") }
    for (link in supported) {
        val name = if (link.kind == LinkKind.ENTRY) entries[link.targetId]
            else cast.firstOrNull { it.id == link.targetId || link.targetId in it.allIds }?.let { people[it.id] }
        if (name == null) {
            TextButton(onClick = { onToggle(link) }) { Text("Remove unavailable link · ${link.targetId}") }
        } else if (link.kind == LinkKind.ENTRY && onOpen != null && link.targetId != owner) {
            TextButton(onClick = { onOpen(link.targetId) }) { Text("Open · $name") }
        } else Text("Linked to $name")
    }
    TextButton(onClick = { expanded = !expanded }) {
        Text(if (expanded) "Hide links" else if (stories.isEmpty()) "People and details" else "People, stories and details")
    }
    if (!expanded) return
    val otherEntries = entries.filter { it.key != owner }
    val total = cast.size + stories.size + otherEntries.size
    val query = if (total > 8) filter.trim() else ""
    if (total > 8) Field("Filter links", filter, { filter = it })
    fun matches(label: String) = query.isEmpty() || label.contains(query, ignoreCase = true)
    val shownPeople = cast.filter { matches(people.getValue(it.id)) }
    if (shownPeople.isNotEmpty()) Text("People")
    shownPeople.forEach { person ->
        val existing = supported.filter { it.kind == LinkKind.PERSON &&
            (it.targetId == person.id || it.targetId in person.allIds) }
        val target = existing.firstOrNull() ?: ProfileLink(LinkKind.PERSON, person.id)
        FilterChip(selected = existing.isNotEmpty(), onClick = { onToggle(target) },
            label = { Text(people.getValue(person.id)) })
    }
    val shownStories = stories.filterValues { matches(it) }
    if (shownStories.isNotEmpty()) Text("Life stories")
    shownStories.forEach { (id, label) ->
        val target = ProfileLink(LinkKind.EVENT, id)
        FilterChip(selected = target in links, onClick = { onToggle(target) },
            enabled = ProfileDetails.available(card, cast, target, events), label = { Text(label) })
    }
    val shownEntries = otherEntries.filterValues { matches(it) }
    if (shownEntries.isNotEmpty()) Text("Other details")
    shownEntries.forEach { (id, label) ->
        val target = ProfileLink(LinkKind.ENTRY, id)
        FilterChip(selected = target in links, onClick = { onToggle(target) }, label = { Text(label) })
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun BioSource(bio: String, source: BioPassage, onPick: (PassageState.Found) -> Unit, onUnlink: () -> Unit) {
    var viewing by rememberSaveable(source) { mutableStateOf(false) }
    when (val state = remember(bio, source) { BioPassages.resolve(bio, source) }) {
        PassageState.Gone -> Note("The original passage is no longer in the Bio.")
        is PassageState.Ambiguous -> {
            Note("Choose the passage in the current Bio, or unlink it and keep the detail.")
            state.choices.forEachIndexed { index, choice ->
                val left = bio.substring(maxOf(0, choice.start - 45), choice.start)
                val right = bio.substring(choice.end, minOf(bio.length, choice.end + 45))
                TextButton(onClick = { onPick(choice) }) {
                    Text("Passage ${index + 1} · $left［${source.text}］$right")
                }
            }
        }
        is PassageState.Found -> {
            TextButton(onClick = { viewing = true }) { Text("See passage in Bio") }
            if (viewing) {
                AlertDialog(onDismissRequest = { viewing = false }, title = { Text("Bio") },
                    text = {
                        val focus = remember { BringIntoViewRequester() }
                        Column(Modifier.verticalScroll(rememberScrollState())) {
                            Text(bio.substring(0, state.start))
                            Text(bio.substring(state.start, state.end),
                                Modifier.bringIntoViewRequester(focus).background(MaterialTheme.colorScheme.primaryContainer))
                            Text(bio.substring(state.end))
                        }
                        LaunchedEffect(state) { focus.bringIntoView() }
                    }, confirmButton = { TextButton(onClick = { viewing = false }) { Text("Back") } })
            }
        }
    }
    TextButton(onClick = onUnlink) { Text("Unlink from Bio") }
}
