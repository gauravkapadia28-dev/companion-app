package com.companionapp.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AssistChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.companionapp.CompanionApp
import com.companionapp.core.CharacterCard
import com.companionapp.core.Interest
import com.companionapp.core.Interests

private const val NEW_INTEREST = "new"

/** One entry per interest, with the older written interests shown beside them. */
@Composable
fun InterestsScreen(
    app: CompanionApp,
    onBack: () -> Unit,
    onOpenSearchSettings: (() -> Unit)? = null,
    onOpenRoutines: (() -> Unit)? = null,
    onOpenEditDetails: (() -> Unit)? = null,
) {
    val version by app.store.changes.collectAsState()
    val card = remember(version) { app.engine.character() }
    val messages = LocalBottomMessages.current
    var open by rememberSaveable { mutableStateOf("") }
    var typed by rememberSaveable { mutableStateOf("") }
    var addFailed by remember { mutableStateOf(false) }
    val lookupStatus = remember(version) {
        val s = app.settings()
        val scout = app.engine.scout
        when {
            !s.web -> "Off"
            !app.webVault.hasKey() || scout.usedToday() >= scout.budget() ||
                app.engine.router.spentToday() >= app.engine.router.dailyCap() -> "Paused"
            else -> "On"
        }
    }

    fun save(change: (CharacterCard) -> CharacterCard?): Boolean {
        val before = app.engine.character()
        val after = change(before) ?: return false
        if (after == before) return true
        val saved = app.engine.evolution.saveInterests(before, after) ?: return false
        messages.show("Saved", "Undo") { app.engine.evolution.undoWithResult(saved.id) }
        return true
    }

    @Composable
    fun entry(e: Interest) {
        Boxed {
            Text(e.text)
            listOf(e.enjoys, e.often, if (e.excluded) "not looked up" else "").filter { it.isNotBlank() }
                .takeIf { it.isNotEmpty() }?.let { Note(it.joinToString(" · ")) }
            NamedButton("Change", "Change the interest ${e.text}") { open = e.id }
        }
    }

    FormScreen("Interests", onBack = onBack, dirty = typed.isNotBlank(), onSave = null) {
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = 40.dp)) {
            AssistChip(onClick = { onOpenSearchSettings?.invoke() }, label = { Text("Web lookup: $lookupStatus") })
            Note("Something they enjoy or are curious about.")
            val current = Interests.of(card)
            current.forEach { entry(it) }
            Field("Add an interest", typed, { typed = it; addFailed = false }, hint = "old railway maps")
            OutlinedButton(enabled = typed.isNotBlank(), onClick = {
                if (save { Interests.add(app.store, it, typed) }) {
                    typed = ""; addFailed = false
                } else addFailed = true
            }) { Text("Add") }
            if (addFailed) {
                Text("Couldn't add that interest. Please try again.", style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error)
            }
            val past = Interests.of(card, past = true)
            if (past.isNotEmpty()) {
                Section("Past interests")
                past.forEach { entry(it) }
            }
            if (card.interests.isNotBlank()) {
                Section("Also written about them")
                Note(card.interests)
                Note("Parts about a past or excluded interest aren't used. Change this text in Edit details.")
                onOpenEditDetails?.let { TextButton(onClick = it) { Text("Edit in Details") } }
            }
        }
    }
    card.interestEntries.firstOrNull { it.id == open && !it.removed }?.let { e ->
        var text by rememberSaveable(e.id) { mutableStateOf(e.text) }
        var enjoys by rememberSaveable(e.id) { mutableStateOf(e.enjoys) }
        var often by rememberSaveable(e.id) { mutableStateOf(e.often) }
        var past by rememberSaveable(e.id) { mutableStateOf(e.past) }
        var excluded by rememberSaveable(e.id) { mutableStateOf(e.excluded) }
        EditSheet(
            title = "Interest", onDismiss = { open = "" }, saveEnabled = text.isNotBlank(),
            dirty = text != e.text || enjoys != e.enjoys || often != e.often || past != e.past || excluded != e.excluded,
            onDelete = { if (save { Interests.remove(it, e.id, app.clock.now()) }) open = "" },
            onSave = { if (save { Interests.edit(it, e.id, text, enjoys, often, past, excluded, app.clock.now()) }) open = "" },
        ) {
            Field("Interest", text, { text = it })
            Field("What do they enjoy about it?", enjoys, { enjoys = it }, minLines = 2)
            Field("How often?", often, { often = it }, hint = "whenever the sky clears")
            TickRow("They used to, not any more", past) { past = it }
            TickRow("Don't look this up", excluded) { excluded = it }
            Note("Local offline search still finds this; only web lookup is blocked.")
            onOpenRoutines?.let { TextButton(onClick = it) { Text("Link to Routines") } }
        }
    }
}
