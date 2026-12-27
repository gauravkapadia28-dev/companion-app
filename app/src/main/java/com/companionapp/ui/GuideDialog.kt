package com.companionapp.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.companionapp.core.EditorGuide

/**
 * B05: the offline guide, drawn over the current screen so its draft, selection and place stay as they were.
 * [onOpen] is null where the screens it links to aren't available yet.
 */
@Composable
internal fun GuideDialog(onDismiss: () -> Unit, onOpen: ((EditorGuide.Destination) -> Unit)?, start: String? = null, onMore: (() -> Unit)? = null) {
    var query by rememberSaveable { mutableStateOf("") }
    var open by rememberSaveable { mutableStateOf(start) }
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            val topic = EditorGuide.topics.firstOrNull { it.id == open }
            BackHandler(enabled = topic != null) { open = null }
            Column(Modifier.fillMaxSize()) {
                TopBar(topic?.title ?: "How do I\u2026?", onBack = { if (topic != null) open = null else onDismiss() })
                Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp)
                    .padding(bottom = 40.dp)) {
                    if (topic == null) {
                        Field("Search the guide", query, { query = it })
                        if (onMore != null) OutlinedButton(onClick = onMore) { Text("All help topics") }
                        val found = EditorGuide.search(query)
                        if (found.isEmpty()) Note("The guide doesn't cover that yet. These are the topics it has.")
                        found.ifEmpty { EditorGuide.topics }.forEach { t ->
                            SummaryRow(t.title, t.steps.first(), onClick = { open = t.id })
                        }
                    } else {
                        topic.steps.forEach { Text(it, modifier = Modifier.padding(vertical = 6.dp)) }
                        topic.links.forEach { link ->
                            val destination = EditorGuide.resolve(link.to)
                            if (destination != null) {
                                if (link.why.isNotEmpty()) Note(link.why)
                                if (onOpen != null) {
                                    OutlinedButton(onClick = { onOpen(destination) }) { Text("Open ${destination.label}") }
                                }
                            }
                        }
                        if (onOpen == null) Note("These screens open once you've started chatting.")
                    }
                }
            }
        }
    }
}
