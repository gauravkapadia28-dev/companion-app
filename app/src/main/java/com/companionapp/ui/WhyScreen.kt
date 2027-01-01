package com.companionapp.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Card
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.companionapp.CompanionApp
import com.companionapp.core.DecisionText
import com.companionapp.core.Message

/**
 * Why they said this (flow F8): the message, Did this sound like them?, Why they wrote first (only for
 * messages they started), Messages & quotes used, What they remembered (each one tappable into What they
 * remember), Profile & life details used, and What they decided. Not quite offers Retry this reply, since
 * that is usually what the person wants next.
 */
@Composable
fun WhyScreen(
    app: CompanionApp,
    messageId: Long,
    onBack: () -> Unit,
    onMemoryItem: (Long) -> Unit = {},
    onMemorySearch: (String) -> Unit = {},
    onMessage: (Long) -> Unit = {},
    onPlans: () -> Unit = {},
    onToday: () -> Unit = {},
) {
    val version by app.store.changes.collectAsState()
    val m = remember(version) { app.store.message(messageId) }
    if (m == null) {
        Column(Modifier.fillMaxSize()) {
            TopBar("Why they said this", onBack = onBack)
            Note("That message isn't here any more.")
        }
        return
    }
    var retrying by remember { mutableStateOf<Message?>(null) }
    val provenance = remember(m.id, version) { m.exchangeId?.let { app.store.index().provenance(it) } }
    val guard = remember(m.id, version) { app.engine.router.exclusions() }
    val legacyRemembered = remember(m.id, version, provenance) {
        if (provenance == null) m.exchangeId?.let { app.engine.recalledFor(it) } ?: emptyList() else emptyList()
    }
    val decided = remember(m.id, version) {
        m.exchangeId?.let { app.engine.decisionFor(it) }?.let { DecisionText.lines(it) }.orEmpty()
    }
    val why = remember(m.id, version) { if (m.kind == Message.KIND_OPENING) app.engine.outreach.whyFor(m.exchangeId) else null }
    val canRetry = remember(m.id, version) { app.engine.retryPlan(m.id) != null }
    val notQuite = m.mark == Message.MARK_NOT_LIKE

    Column(Modifier.fillMaxSize()) {
        TopBar("Why they said this", onBack = onBack)
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = 40.dp)) {
            Card(Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
                Column(Modifier.padding(12.dp)) {
                    Text(app.engine.name(app.engine.character()), style = MaterialTheme.typography.labelMedium)
                    Text(m.text)
                }
            }
            Text("Did this sound like them?", style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 8.dp))
            ChipGroup {
                FilterChip(selected = m.mark == Message.MARK_JUST_RIGHT, onClick = {
                    app.store.setMark(m.id, if (m.mark == Message.MARK_JUST_RIGHT) null else Message.MARK_JUST_RIGHT)
                }, label = { Text("Yes") })
                FilterChip(selected = notQuite, onClick = {
                    app.store.setMark(m.id, if (notQuite) null else Message.MARK_NOT_LIKE)
                }, label = { Text("Not quite") })
            }
            Note("Tapping the chosen one again clears it. Your marks help tune their voice.")
            if (notQuite && canRetry) {
                TextButton(onClick = { retrying = m }) { Text("Retry this reply") }
            }
            if (!why.isNullOrBlank() || m.kind == Message.KIND_OPENING) {
                Section("Why they wrote first")
                if (!why.isNullOrBlank()) Text(why, style = MaterialTheme.typography.bodyMedium)
                TextButton(onClick = onPlans) { Text("Open plan") }
            }

            Section("Messages & quotes used")
            val quoted = provenance?.quotedMsgIds.orEmpty().distinct()
            val retrieved = provenance?.retrievedMsgIds.orEmpty().filter { it !in quoted }.distinct()
            if (quoted.isEmpty() && retrieved.isEmpty()) {
                Note("Nothing from messages or quotes this time.")
            } else {
                (quoted.map { it to "Quoted" } + retrieved.map { it to "Earlier message" }).forEach { (id, label) ->
                    val msg = app.store.message(id)
                    val preview = if (msg != null && msg.deletedAt == null) msg.text else "Message unavailable"
                    Text("$label: $preview", style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.fillMaxWidth().clickable { onMessage(id) }.padding(vertical = 6.dp))
                }
            }

            Section("What they remembered")
            if (provenance != null) {
                if (provenance.memoryRefs.isEmpty()) Note("Nothing from memory this time.")
                provenance.memoryRefs.forEach { ref ->
                    val hidden = ref.id < 0L || ref.recollection == "REDACTED"
                    val current = if (hidden) null else app.store.memory(ref.id)
                    val usable = if (hidden || current == null) null else guard.usable(current.text)
                    when {
                        hidden || (current != null && usable == null) -> {
                            Text("Hidden (forgotten on purpose)", style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(vertical = 6.dp))
                        }
                        current == null -> {
                            Text("Source unavailable", style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(vertical = 6.dp))
                        }
                        else -> {
                            Column(Modifier.fillMaxWidth().clickable { onMemoryItem(ref.id) }.padding(vertical = 6.dp)) {
                                Text(usable.orEmpty(), style = MaterialTheme.typography.bodyMedium)
                                if (current.version > ref.version) Note("Updated since this reply")
                            }
                        }
                    }
                }
            } else {
                if (legacyRemembered.isEmpty()) Note("Nothing from memory this time.")
                legacyRemembered.forEach { line ->
                    Text(line, style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.fillMaxWidth().clickable { onMemorySearch(line) }.padding(vertical = 6.dp))
                }
            }

            Section("Profile & life details used")
            val profileFacts = provenance?.profileFactIds.orEmpty()
            val lifeDates = provenance?.lifeDates.orEmpty()
            if (profileFacts.isEmpty() && lifeDates.isEmpty()) {
                Note("Nothing from your profile or life details this time.")
            } else {
                profileFacts.forEach { id ->
                    Text("Profile: $id", style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.fillMaxWidth().clickable { onToday() }.padding(vertical = 6.dp))
                }
                lifeDates.forEach { date ->
                    Text("Life date: $date", style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.fillMaxWidth().clickable { onToday() }.padding(vertical = 6.dp))
                }
            }

            Section("What they decided")
            if (decided.isEmpty()) Note("Nothing recorded for this one.")
            decided.forEach { Text(it, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(bottom = 4.dp)) }
        }
    }
    retrying?.let { target -> RetrySheet(app, target, version, onDismiss = { retrying = null }, onPlans = onPlans) }
}
