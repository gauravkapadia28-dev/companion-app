package com.companionapp.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AssistChip
import androidx.compose.material3.FilterChip
import androidx.compose.material3.InputChip
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.companionapp.CompanionApp
import com.companionapp.core.CharacterCard
import com.companionapp.core.FieldValue
import com.companionapp.core.SimpleSchedule
import com.companionapp.core.VoiceProfile
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/** Earlier versions of a field, opened as a small list under it, each with Use this. */
@Composable
internal fun FieldHistory(values: List<FieldValue>, onUse: (String) -> Unit) {
    if (values.isEmpty()) return
    var expanded by remember { mutableStateOf(false) }
    TextButton(onClick = { expanded = !expanded }) {
        Text(if (expanded) "Hide earlier versions" else "Earlier versions (${values.size})")
    }
    if (expanded) {
        val locale = Locale.getDefault()
        val zone = ZoneId.systemDefault()
        val formatter = remember(locale, zone) { DateTimeFormatter.ofPattern("d MMM", locale).withZone(zone) }
        values.forEach { earlier ->
            Row(Modifier.padding(start = 8.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(earlier.value, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    val date = formatter.format(Instant.ofEpochMilli(earlier.at))
                    Note("was until $date \u00b7 ${earlier.source}")
                }
                TextButton(onClick = { onUse(earlier.value) }) { Text("Use this") }
            }
        }
    }
}

/** The tag picker: chosen tags as removable chips, Find a tag, suggestions, Suggest tags, Add as my own, Show clashing tags too, Suggest more. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun PersonalityTags(app: CompanionApp, card: CharacterCard, onTagsChange: ((String) -> String) -> Unit) {
    val vocab = app.engine.tagVocab
    val tags = card.tags
    val picked = vocab.parse(tags)
    var query by remember { mutableStateOf("") }
    var showAll by remember { mutableStateOf(false) }
    // An in-flight request keeps its own result state if the query or picked tags change.
    var suggested by remember(query, tags) { mutableStateOf<List<String>>(emptyList()) }
    var suggesting by remember { mutableStateOf(false) }
    var problem by remember { mutableStateOf<String?>(null) }

    fun add(label: String) {
        val l = label.trim()
        if (l.isEmpty()) return
        onTagsChange { current ->
            val labels = vocab.parse(current)
            if (labels.any { it.equals(l, ignoreCase = true) }) current else vocab.format(labels + l)
        }
    }

    fun remove(label: String) {
        onTagsChange { current ->
            vocab.format(vocab.parse(current).filterNot { it.equals(label, ignoreCase = true) })
        }
    }

    fun suggest(ask: String) {
        if (suggesting) return
        suggesting = true
        problem = null
        suggested = emptyList()
        app.scope.launch(Dispatchers.Main) {
            try {
                suggested = app.engine.tagAssist.suggest(card, ask, picked)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                problem = com.companionapp.core.RoleText.callProblem(e)
                suggested = emptyList()
            } finally {
                suggesting = false
            }
        }
    }

    Column(Modifier.padding(top = 8.dp)) {
        Text("Personality tags")
        Note("Tap to add. Tags that clash with ones you've picked are hidden.")
        if (picked.isNotEmpty()) {
            FlowRow {
                picked.forEach { label ->
                    InputChip(selected = true, onClick = { remove(label) }, label = { Text(label) },
                        modifier = Modifier.padding(end = 8.dp))
                }
            }
        }
        Field("Find a tag", query, { query = it })
        val q = query.trim()
        val chips: List<String> = if (q.isEmpty()) {
            vocab.rank(picked, showAll).map { it.label }
        } else {
            vocab.filter(q, picked).map { it.label }
        }
        if (chips.isNotEmpty()) {
            FlowRow {
                chips.forEach { label ->
                    FilterChip(selected = false, onClick = { add(label) }, label = { Text(label) },
                        modifier = Modifier.padding(end = 8.dp))
                }
            }
        }
        if (q.isNotEmpty() && chips.isEmpty()) {
            FlowRow {
                AssistChip(onClick = { suggest(q) }, enabled = !suggesting,
                    label = { Text(if (suggesting) "Thinking\u2026" else "Suggest tags for '$q'") },
                    modifier = Modifier.padding(end = 8.dp))
                AssistChip(onClick = { add(q) }, label = { Text("Add '$q' as my own") },
                    modifier = Modifier.padding(end = 8.dp))
            }
        }
        problem?.let { Note(it) }
        if (suggested.isNotEmpty()) {
            FlowRow {
                suggested.forEach { label ->
                    FilterChip(selected = false, onClick = { add(label) }, label = { Text(label) },
                        modifier = Modifier.padding(end = 8.dp))
                }
            }
        }
        Row {
            TextButton(onClick = { showAll = !showAll }) {
                Text(if (showAll) "Hide clashing tags" else "Show clashing tags too")
            }
            TextButton(onClick = { suggest("") }, enabled = !suggesting) {
                Text(if (suggesting) "Thinking\u2026" else "Suggest more")
            }
        }
    }
}

/** A sample character to rewrite, used by Start from an example in first run and Who they are. */
object ExampleCharacter {
    val card = CharacterCard(
        name = "Riya",
        age = "29",
        pronouns = "she/her",
        relationship = "close friend",
        stage = "middle",
        userName = "",
        city = "",
        work = "UX designer at a mid-sized fintech; likes the craft, tired of the meetings",
        personality = "Dry, quick, warm underneath. Teases first and checks in second. Gets properly excited about small things. Impatient with vagueness, patient with people.",
        values = "Honesty over comfort, showing up for friends, doing work she can be proud of",
        interests = "Old Hindi film songs, bouldering (badly), street food, sci-fi novels, rearranging her flat",
        biography = "Grew up in Nagpur, moved to the city for design school and stayed. Lives alone with too many plants. Younger brother Arjun is in college; parents call every Sunday.",
        home = "One-bedroom flat on the third floor, no lift, a balcony full of plants, a landlord who never answers",
        family = "Parents in Nagpur (Dad retired, Mum teaches); younger brother Arjun in college",
        friends = "Meera, best friend since design school, loud and loyal; Kabir from work, the only one who gets her jokes",
        voice = VoiceProfile(
            usualWordsMin = 2, usualWordsMax = 14, maxBubbles = 3, casing = "mostly-lowercase", laugh = "hahaha, lol",
            emoji = "\ud83d\ude2d \ud83d\ude44 \u2728", emojiRate = 0.12, petPhrases = "no but listen, unhinged, i'm crying",
            endsWithFullStop = false, notes = "Uses 'no but' to start a counterpoint. Asks follow-ups in a separate bubble.",
        ),
        samples = listOf(
            "[banter] no because why would you do that",
            "[banter] hahaha ok that's actually unhinged",
            "[news] wait wait wait. tell me everything",
            "[comfort] ugh. that's so annoying, i'm sorry",
            "[comfort] do you want advice or do you want me to be angry on your behalf",
            "[busy] in a review, will text properly in a bit",
            "[affection] ok fine you were right. don't get used to it",
            "[goodnight] going to sleep before i say something stupid. night",
            "[plans] are we doing saturday or are you flaking again",
            "[annoyed] hm. ok",
            "[question] wait which one was the tall guy again",
            "ordered pav bhaji at 11pm and i regret nothing",
        ).joinToString("\n"),
        schedule = SimpleSchedule(),
    )
}
