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
 * messages they started), What they remembered (each one tappable into What they remember), and What they
 * decided. Not quite offers Retry this reply, since that is usually what the person wants next.
 */
@Composable
fun WhyScreen(app: CompanionApp, messageId: Long, onBack: () -> Unit, onMemory: (String) -> Unit, onPlans: () -> Unit = {}) {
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
    val remembered = remember(m.id, version) { m.exchangeId?.let { app.engine.recalledFor(it) } ?: emptyList() }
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
            if (!why.isNullOrBlank()) {
                Section("Why they wrote first")
                Text(why, style = MaterialTheme.typography.bodyMedium)
            }
            Section("What they remembered")
            if (remembered.isEmpty()) Note("Nothing from memory this time.")
            remembered.forEach { line ->
                Text(line, style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.fillMaxWidth().clickable { onMemory(line) }.padding(vertical = 6.dp))
            }
            Section("What they decided")
            if (decided.isEmpty()) Note("Nothing recorded for this one.")
            decided.forEach { Text(it, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(bottom = 4.dp)) }
        }
    }
    retrying?.let { target -> RetrySheet(app, target, version, onDismiss = { retrying = null }, onPlans = onPlans) }
}
