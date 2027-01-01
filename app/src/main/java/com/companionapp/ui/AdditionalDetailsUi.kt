package com.companionapp.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.companionapp.core.CharacterCard
import com.companionapp.core.DetailEdit
import com.companionapp.core.SupplementalDetails

internal class DetailHost(val edit: DetailEdit?, val change: (DetailEdit?) -> Unit)
internal val LocalDetailHost = compositionLocalOf<DetailHost?> { null }

/**
 * Round 4, A8: legacy "Additional details" still present on an unsaved card are shown read-only here.
 * New details are added through the shared detail editor, and legacy items convert on save.
 */
@Composable
fun AdditionalDetails(topic: String, card: CharacterCard, onChange: (CharacterCard) -> Unit) {
    val list = SupplementalDetails.all(card, topic)
    if (list.isEmpty()) return
    Text("Additional details", style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(top = 8.dp))
    Note("These older details are read-only here. Use Add a detail for new ones.")
    list.forEach { detail ->
        Column(Modifier.padding(vertical = 2.dp)) {
            Text("• ${detail.text}")
            if (detail.tags.isNotEmpty()) Note("Tags: " + detail.tags.joinToString(", "))
        }
    }
}
