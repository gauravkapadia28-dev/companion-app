package com.companionapp.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.companionapp.core.CharacterCard
import com.companionapp.core.ImageSanitiser
import com.companionapp.core.OptionFile
import com.companionapp.core.OptionFit
import com.companionapp.core.OptionItem
import com.companionapp.core.SuggestFields
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import kotlin.random.Random

/** How many options a section shows at once. */
private const val SECTION_SIZE = 8

/** How many search matches to show at most. */
private const val SEARCH_MAX = 20

/** One section's spread: the seed the window is drawn with, and the ids the window before it showed. */
private data class SectionSpread(val seed: Long, val earlier: List<String>)

@Composable
private fun OptionChip(option: OptionItem, selected: Boolean, enabled: Boolean, onToggle: (String) -> Unit) {
    FilterChip(selected = selected, onClick = { onToggle(option.id) }, enabled = enabled,
        label = { Text(option.label) })
}

/**
 * The option picker: the catalogue of [field] as chips, with consistency left entirely to [OptionFit]. It shows
 * what [OptionFit.fitting] and [OptionFit.roomIn] allow and nothing else; it never writes the card, never calls
 * the network itself, and never fills the text field on a chip tap.
 */
@Composable
fun OptionPicker(
    field: String,
    file: OptionFile?,                       // behaviour().options[field]; null hides the whole picker
    all: Map<String, OptionFile>,             // behaviour().options, for cross-file near and far
    picked: List<String>,                    // card.picks[field].orEmpty()
    age: Int?,                               // ImageSanitiser.ageOf(card.age)
    relationshipKind: String,                // card.relationshipKind
    onToggle: (String) -> Unit,              // add or remove one option id in card.picks[field]
    onClear: () -> Unit,                     // clear card.picks[field]
    onWriteFromPicks: (suspend () -> String)?, // wired to engine.writeFromPicks in step B3
) {
    if (file == null) return
    val pickedSet = picked.toSet()
    val partOrder = file.parts.map { it.id }
    fun inPartOrder(items: List<OptionItem>) =
        items.sortedBy { partOrder.indexOf(it.part).let { i -> if (i < 0) Int.MAX_VALUE else i } }

    var query by remember(field, file) { mutableStateOf("") }
    var spreads by remember(field, file) { mutableStateOf(emptyMap<String, SectionSpread>()) }
    var exhausted by remember(field, file) { mutableStateOf(emptySet<String>()) }
    val scope = rememberCoroutineScope()
    var writing by remember { mutableStateOf(false) }

    Column(Modifier.fillMaxWidth()) {
        Field("Search options", query, { query = it }, hint = "night shifts, glasses…")
        val q = query.trim()
        if (q.isNotEmpty()) {
            val fitting = OptionFit.fitting(file, pickedSet, age, relationshipKind, allOptions = all)
            fun matches(o: OptionItem) = o.label.contains(q, ignoreCase = true) ||
                o.aka.any { it.contains(q, ignoreCase = true) } || o.text.contains(q, ignoreCase = true)
            val pickedMatches = inPartOrder(file.options.filter { it.id in pickedSet && matches(it) })
            val fitMatches = inPartOrder(fitting.filter { matches(it) })
            val chips = (pickedMatches + fitMatches).distinctBy { it.id }.take(SEARCH_MAX)
            if (chips.isEmpty()) {
                Note("Nothing matches that.")
            } else {
                ChipGroup {
                    chips.forEach { option ->
                        OptionChip(option, option.id in pickedSet,
                            enabled = option.id in pickedSet || OptionFit.roomIn(file, option.part, pickedSet),
                            onToggle = { id -> exhausted = exhausted - option.part; onToggle(id) })
                    }
                }
            }
        } else {
            for (part in file.parts) {
                val spread = spreads[part.id] ?: SectionSpread(0L, emptyList())
                val fitting = OptionFit.fitting(file, pickedSet, age, relationshipKind, part = part.id,
                    seed = spread.seed, allOptions = all)
                val window = fitting.filter { it.id !in spread.earlier }.take(SECTION_SIZE)
                val pickedHere = file.options.filter { it.part == part.id && it.id in pickedSet }
                val room = OptionFit.roomIn(file, part.id, pickedSet)

                Text(part.label, style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(top = 8.dp))
                ChipGroup {
                    pickedHere.forEach { option -> OptionChip(option, selected = true, enabled = true,
                        onToggle = { id -> exhausted = exhausted - part.id; onToggle(id) }) }
                    window.forEach { option -> OptionChip(option, selected = false, enabled = room,
                        onToggle = { id -> exhausted = exhausted - part.id; onToggle(id) }) }
                }
                if (!room) Note("That's the most for this part.")
                TextButton(onClick = {
                    val current = window.map { it.id }
                    val nextSeed = Random.nextLong()
                    val next = OptionFit.fitting(file, pickedSet, age, relationshipKind, part = part.id,
                        seed = nextSeed, allOptions = all).filter { it.id !in current }.take(SECTION_SIZE)
                    // When nothing is left to show, the window stays as it is and the note says so.
                    if (next.isNotEmpty()) {
                        spreads = spreads + (part.id to SectionSpread(nextSeed, current))
                        exhausted = exhausted - part.id
                    } else {
                        exhausted = exhausted + part.id
                    }
                }) { Text("More") }
                if (part.id in exhausted) Note("That's everything for this part.")
            }
        }

        if (picked.isNotEmpty()) {
            Row(Modifier.fillMaxWidth().padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("${picked.size} picked", modifier = Modifier.weight(1f))
                TextButton(onClick = { exhausted = emptySet(); onClear() }) { Text("Clear") }
            }
        }
        if (onWriteFromPicks != null && picked.isNotEmpty()) {
            OutlinedButton(
                onClick = {
                    if (writing) return@OutlinedButton
                    writing = true
                    scope.launch {
                        try {
                            onWriteFromPicks()
                        } catch (e: CancellationException) {
                            throw e
                        } finally {
                            writing = false
                        }
                    }
                },
                enabled = !writing,
                modifier = Modifier.padding(vertical = 4.dp),
            ) { Text(if (writing) "Writing…" else "Write it from my picks") }
        }
    }
}

/** Adds [id] if it isn't saved, removes it if it is, keeping the saved order. */
private fun togglePick(picked: List<String>, id: String): List<String> =
    if (id in picked) picked - id else picked + id

/**
 * [OptionPicker] wired to a draft card, the same way on every screen: a chip tap changes `picks` only, Clear
 * empties it, and "Write it from my picks" fills the text box only while it still holds what it held at the tap.
 * Nothing here is saved; the screen's own save path records the card.
 */
@Composable
fun PickedField(
    field: String,
    card: CharacterCard,
    all: Map<String, OptionFile>,
    latest: () -> CharacterCard,
    onCard: (CharacterCard) -> Unit,
    write: suspend (CharacterCard, String) -> String,
) {
    var keptOwnWords by remember(field) { mutableStateOf(false) }
    OptionPicker(
        field = field,
        file = all[field],
        all = all,
        picked = card.picks[field].orEmpty(),
        age = ImageSanitiser.ageOf(card.age),
        relationshipKind = card.relationshipKind,
        onToggle = { id ->
            val cur = latest()
            onCard(cur.copy(picks = cur.picks + (field to togglePick(cur.picks[field].orEmpty(), id))))
        },
        onClear = {
            keptOwnWords = false
            val cur = latest()
            onCard(cur.copy(picks = cur.picks + (field to emptyList())))
        },
        onWriteFromPicks = {
            val atTap = latest()
            val typedBefore = SuggestFields.value(atTap, field)
            val text = write(atTap, field)
            val now = latest()
            if (SuggestFields.value(now, field) == typedBefore) {
                keptOwnWords = false
                if (text.isNotEmpty()) onCard(SuggestFields.apply(now, field, text))
            } else {
                keptOwnWords = true
            }
            text
        },
    )
    if (keptOwnWords) Note("Your own words are still there; the draft wasn't used.")
}