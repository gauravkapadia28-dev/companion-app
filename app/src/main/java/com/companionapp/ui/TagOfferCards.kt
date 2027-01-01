package com.companionapp.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.companionapp.core.TagOffer

/**
 * The settings picked tags suggest. Nothing changes until "Also apply setting"; "Keep tag only" folds the offer to one
 * line that opens it again. Offers come from `engine.tagOffers(card, accepted, ledger)`.
 */
@Composable
internal fun TagOfferCards(
    offers: List<TagOffer>,
    onAccept: (String) -> Unit,
    onKeepOnly: ((String) -> Unit)? = null,
) {
    var kept by rememberSaveable { mutableStateOf(listOf<String>()) }
    offers.forEach { offer ->
        if (offer.tag in kept) {
            TextButton(onClick = { kept = kept - offer.tag }) { Text("See what ${offer.tag} suggests") }
        } else Card(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
            Column(Modifier.padding(12.dp)) {
                Text(offer.tag)
                offer.lines.forEach { Note(it) }
                ChipGroup {
                    TextButton(onClick = {
                        kept = kept + offer.tag
                        onKeepOnly?.invoke(offer.tag)
                    }) { Text("Keep tag only") }
                    Button(onClick = { onAccept(offer.tag) }) { Text("Also apply setting") }
                }
            }
        }
    }
}
