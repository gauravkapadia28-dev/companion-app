package com.companionapp.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.companionapp.CompanionApp
import com.companionapp.core.CharacterCard
import com.companionapp.core.PreferenceText
import com.companionapp.core.VoicePreference

internal object RuleBadges {
    const val HARD_FILTER = "Hard filter"
    const val ADDRESS = "Address rule \u00b7 quotes allowed"
    const val GUIDANCE = "Guidance only"
}

@Composable
internal fun RuleBadge(text: String) {
    Surface(
        shape = RoundedCornerShape(50),
        color = MaterialTheme.colorScheme.secondaryContainer,
    ) {
        Text(
            text,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSecondaryContainer,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
        )
    }
}

@Composable
internal fun RuleSection(title: String, badge: String) {
    Row(
        Modifier.fillMaxWidth().padding(top = 20.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
        Spacer(Modifier.width(8.dp))
        RuleBadge(badge)
    }
}

/** What they must never call the person. Sits beside "Words they never use". */
@Composable
internal fun NeverCallMeField(card: CharacterCard, onChange: (CharacterCard) -> Unit) {
    RuleSection("Never call me", RuleBadges.ADDRESS)
    Note("Never used to address you, though they can still quote an old message that says it. One per line.")
    Field("Never call me", card.neverCallMe, { onChange(card.copy(neverCallMe = it)) }, minLines = 2)
}

/** What a retry note or a limit still asks of their voice, with when each ends. Changes apply at once. */
@Composable
internal fun LearningFromFeedback(app: CompanionApp, version: Long) {
    val preferences = remember(version) { app.engine.voicePreferences() }
    Section("Learning from feedback")
    if (preferences.isEmpty()) Note("Nothing yet. A note you add when you retry a reply shows here.")
    preferences.forEach { PreferenceRow(app, it) }
}

@Composable
private fun PreferenceRow(app: CompanionApp, p: VoicePreference) {
    val messages = LocalBottomMessages.current
    var editing by rememberSaveable(p.id) { mutableStateOf(false) }
    var text by rememberSaveable(p.id, p.text) { mutableStateOf(p.text) }
    var todayOnly by rememberSaveable(p.id, p.until) { mutableStateOf(p.until != null) }
    Card(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
        Column(Modifier.padding(12.dp)) {
            if (editing) Field("What to do differently", text, { text = it }, minLines = 2) else Text(p.text)
            Note(PreferenceText.ends(p))
            if (editing) {
                Text("How long it applies", style = MaterialTheme.typography.labelLarge)
                ChipGroup {
                    FilterChip(selected = todayOnly, onClick = { todayOnly = true }, label = { Text("Today") })
                    FilterChip(selected = !todayOnly, onClick = { todayOnly = false }, label = { Text("Until removed") })
                }
            }
            ChipGroup {
                if (editing) {
                    TextButton(enabled = text.isNotBlank(), onClick = {
                        app.engine.editVoicePreference(p.id, text, todayOnly = todayOnly)
                        editing = false
                    }) { Text("Save") }
                    TextButton(onClick = {
                        text = p.text
                        todayOnly = p.until != null
                        editing = false
                    }) { Text("Cancel") }
                } else {
                    TextButton(onClick = {
                        text = p.text
                        todayOnly = p.until != null
                        editing = true
                    }) { Text("Edit") }
                    TextButton(onClick = {
                        val removed = p
                        app.engine.removeVoicePreference(removed.id)
                        messages.show("Removed", "Undo") { app.engine.restoreVoicePreference(removed) }
                    }) { Text("Remove") }
                }
            }
        }
    }
}
