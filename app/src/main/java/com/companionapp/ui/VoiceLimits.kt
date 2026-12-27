package com.companionapp.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Card
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.companionapp.CompanionApp
import com.companionapp.core.CharacterCard
import com.companionapp.core.PreferenceText
import com.companionapp.core.VoicePreference

/** What they must never call the person. Sits beside "Words they never use". */
@Composable
internal fun NeverCallMeField(card: CharacterCard, onChange: (CharacterCard) -> Unit) {
    Section("Never call me")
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
    var editing by rememberSaveable(p.id) { mutableStateOf(false) }
    var text by rememberSaveable(p.id, p.text) { mutableStateOf(p.text) }
    Card(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
        Column(Modifier.padding(12.dp)) {
            if (editing) Field("What to do differently", text, { text = it }, minLines = 2) else Text(p.text)
            Note(PreferenceText.ends(p))
            ChipGroup {
                if (editing) {
                    TextButton(enabled = text.isNotBlank(), onClick = {
                        app.engine.editVoicePreference(p.id, text)
                        editing = false
                    }) { Text("Save") }
                    TextButton(onClick = { text = p.text; editing = false }) { Text("Cancel") }
                } else {
                    TextButton(onClick = { editing = true }) { Text("Edit") }
                    TextButton(onClick = { app.engine.removeVoicePreference(p.id) }) { Text("Remove") }
                }
            }
        }
    }
}
