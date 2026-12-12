package com.companionapp.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.companionapp.CompanionApp
import kotlinx.coroutines.launch

@Composable
fun SetupScreen(app: CompanionApp, onDone: () -> Unit) {
    var key by remember { mutableStateOf("") }
    var webKey by remember { mutableStateOf("") }
    var status by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp)) {
        Text("Set up", style = MaterialTheme.typography.headlineSmall)
        Note("Paste your OpenRouter key. It stays on this phone, encrypted, and is only sent to OpenRouter. Every call asks for providers that keep no copy of your messages.")
        Field("OpenRouter key", key, { key = it.trim() }, hint = "sk-or-…")
        Note("Optional: a DeepSeek key lets it look up its own interests on the web through DeepSeek Search (about $0.75 per 1,000 lookups). You can add it later in Settings.")
        Field("DeepSeek key (optional)", webKey, { webKey = it.trim() }, hint = "sk-…")
        Button(enabled = key.length > 10 && !busy, onClick = {
            busy = true
            status = "Checking the key…"
            app.vault.set(key)
            if (webKey.length > 10) app.webVault.set(webKey)
            scope.launch {
                val model = app.router.jobConfig("compose").model
                val r = app.router.ping(model)
                busy = false
                status = r.fold(
                    { "Key works. ${it.model} answered through ${it.provider ?: "a zero-retention provider"}." },
                    { "Saved, but the check failed: ${it.message}" },
                )
                if (r.isSuccess) onDone()
            }
        }) { Text("Save and check") }
        status?.let { Note(it) }
        if (status?.startsWith("Saved, but") == true) {
            Button(onClick = onDone, modifier = Modifier.padding(top = 8.dp)) { Text("Continue anyway") }
        }
    }
}
