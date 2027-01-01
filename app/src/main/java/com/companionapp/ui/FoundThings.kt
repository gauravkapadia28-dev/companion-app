package com.companionapp.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.unit.dp
import com.companionapp.CompanionApp
import com.companionapp.core.Find
import com.companionapp.core.forgetFind
import com.companionapp.core.messageSharing
import com.companionapp.core.undoForgetFind

private fun isSafeWebUrl(raw: String): Boolean {
    val s = raw.trim().lowercase()
    return s.startsWith("https://") || s.startsWith("http://")
}

/** What they found: where it is from, when, why it was looked up and whether it reached the chat. */
@Composable
internal fun FoundThings(app: CompanionApp, finds: List<Find>, onMessage: (Long) -> Unit) {
    val messages = LocalBottomMessages.current
    val links = LocalUriHandler.current
    if (finds.isEmpty()) Note("Nothing yet. When they look something up, what they found and kept appears here.")
    finds.forEach { f ->
        val name = f.title.ifBlank { f.topic.ifBlank { "this find" } }
        Column(Modifier.padding(vertical = 6.dp)) {
            Text(name)
            if (f.gist.isNotBlank()) Note(f.gist)
            Note("From ${f.site.ifBlank { f.url }}, found ${whenText(f.foundAt)}.")
            val why = f.query.ifBlank { f.topic }
            if (why.isNotBlank()) Note("Looked up: $why")
            Note(if (f.sharedAt == null) "Not shared with you." else "Shared with you ${whenText(f.sharedAt!!)}.")
            ChipGroup {
                TextButton(modifier = Modifier.spoken("Open the source of $name"), onClick = {
                    if (!isSafeWebUrl(f.url)) {
                        messages.show("That link isn't a valid web address.")
                        return@TextButton
                    }
                    try {
                        links.openUri(f.url)
                    } catch (_: Exception) {
                        messages.show("Couldn't open that page.")
                    }
                }) { Text("Open source") }
                app.engine.messageSharing(f)?.let { id ->
                    TextButton(onClick = { onMessage(id) }, modifier = Modifier.spoken("Go to the message about $name")) {
                        Text("Go to the message")
                    }
                }
                TextButton(modifier = Modifier.spoken("Forget $name"), onClick = {
                    app.engine.forgetFind(f.id)?.let { gone ->
                        messages.show("Forgotten", "Undo") { app.engine.undoForgetFind(gone) }
                    }
                }) { Text("Forget") }
            }
        }
    }
}
