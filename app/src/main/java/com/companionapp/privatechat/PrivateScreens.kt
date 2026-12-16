package com.companionapp.privatechat

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.companion2.module.OutboundBoundary
import com.companion2.module.SessionManager
import com.companion2.module.Turn
import com.companion2.module.VariantRecord
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
private fun Hint(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(bottom = 8.dp),
    )
}

@Composable
private fun SectionTitle(text: String) {
    Text(text, style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 16.dp, bottom = 4.dp))
}

@Composable
fun PrivateGateScreen(runtime: PrivateRuntime, onUnlocked: () -> Unit) {
    var done by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(Unit) {
        val open = runCatching { runtime.gate().isOpen() }.getOrDefault(false)
        if (open) {
            done = true
            onUnlocked()
        }
    }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp)) {
        Text("Private area", style = MaterialTheme.typography.headlineSmall)
        Hint("This part of the app is for adults only. Confirm once and it stays open for thirty days.")
        error?.let { Hint(it) }
        Button(
            enabled = !done,
            onClick = {
                runCatching {
                    val g = runtime.gate()
                    g.confirmAdult()
                    g.unlock()
                    // Verify the gate actually opened rather than assuming unlock() succeeded.
                    g.isOpen()
                }.onSuccess { open ->
                    if (open) {
                        done = true
                        onUnlocked()
                    } else {
                        error = "Could not unlock"
                    }
                }.onFailure { error = it.message ?: "Could not unlock" }
            },
        ) { Text(if (done) "Unlocked" else "I am an adult — unlock") }
    }
}

@Composable
fun PrivateVariantsScreen(
    runtime: PrivateRuntime,
    onBack: () -> Unit,
    onOpenVariant: (Long) -> Unit = {},
) {
    val store = remember { runtime.moduleStore() }

    var variants by remember { mutableStateOf(emptyList<VariantRecord>()) }
    var error by remember { mutableStateOf<String?>(null) }
    var hasKey by remember { mutableStateOf(runtime.hasModelKey()) }
    var keyText by remember { mutableStateOf("") }
    var prompt by remember { mutableStateOf(runtime.systemPrompt()) }
    var promptText by remember { mutableStateOf(prompt.orEmpty()) }
    var editingPrompt by remember { mutableStateOf(prompt == null) }
    var label by remember { mutableStateOf("") }
    var policy by remember { mutableStateOf(OutboundBoundary.Policy.SEALED) }
    var pendingDelete by remember { mutableStateOf<VariantRecord?>(null) }

    // Import and Sync: manual only, one tap or one confirmed dialog per call.
    val importSync = remember { ImportSyncActions { runtime.importSync() } }
    val scope = rememberCoroutineScope()
    var importSyncBusy by remember { mutableStateOf(false) }
    var importSyncMessage by remember { mutableStateOf<String?>(null) }
    var importSyncStatus by remember { mutableStateOf(importSync.status()) }
    var confirmingSync by remember { mutableStateOf(false) }

    fun runImportSync(action: () -> String?) {
        importSyncBusy = true
        scope.launch {
            val message = withContext(Dispatchers.IO) { action() }
            message?.let { importSyncMessage = it }
            importSyncStatus = withContext(Dispatchers.IO) { importSync.status() }
            importSyncBusy = false
        }
    }

    fun refresh() {
        runCatching { store.variants() }
            .onSuccess { variants = it }
            .onFailure { error = it.message ?: "Could not read variants" }
    }

    LaunchedEffect(Unit) { refresh() }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text("Private", style = MaterialTheme.typography.headlineSmall, modifier = Modifier.weight(1f))
            OutlinedButton(onClick = onBack) { Text("Back") }
        }
        error?.let { Hint(it) }

        SectionTitle("Companion")
        Hint("Import copies the companion's persona, memories and recent chat into the private area. Sync refreshes that copy. Both run only when you tap them.")
        Hint(importSyncStatus)
        Row(Modifier.fillMaxWidth()) {
            Button(
                enabled = !importSyncBusy,
                onClick = { runImportSync { importSync.importNow() } },
                modifier = Modifier.padding(end = 8.dp),
            ) { Text("Import") }
            OutlinedButton(
                enabled = !importSyncBusy,
                onClick = { confirmingSync = true },
            ) { Text("Sync") }
        }
        importSyncMessage?.let { Hint(it) }

        if (!hasKey) {
            SectionTitle("Model key")
            Hint("The private module uses its own OpenRouter key. It stays on this phone.")
            OutlinedTextField(
                value = keyText,
                onValueChange = { keyText = it.trim() },
                label = { Text("OpenRouter key") },
                singleLine = true,
                visualTransformation = PasswordVisualTransformation(),
                modifier = Modifier.fillMaxWidth(),
            )
            Button(
                enabled = keyText.isNotBlank(),
                onClick = {
                    runCatching { runtime.setModelKey(keyText) }
                        .onSuccess { keyText = ""; hasKey = runtime.hasModelKey() }
                        .onFailure { error = it.message ?: "Could not save the key" }
                },
                modifier = Modifier.padding(top = 8.dp),
            ) { Text("Save key") }
        } else {
            Hint("Model key saved on this phone.")
        }

        if (prompt == null || editingPrompt) {
            SectionTitle("System prompt")
            Hint("The module needs session_system.txt. Paste the prompt text here.")
            OutlinedTextField(
                value = promptText,
                onValueChange = { promptText = it },
                minLines = 4,
                modifier = Modifier.fillMaxWidth(),
            )
            Button(
                enabled = promptText.isNotBlank(),
                onClick = {
                    runCatching { runtime.saveSystemPrompt(promptText) }
                        .onSuccess { prompt = promptText; editingPrompt = false }
                        .onFailure { error = it.message ?: "Could not save the prompt" }
                },
                modifier = Modifier.padding(top = 8.dp),
            ) { Text("Save prompt") }
        } else {
            Row(Modifier.fillMaxWidth().padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Hint("System prompt set.")
                TextButton(onClick = { editingPrompt = true }) { Text("Edit") }
            }
        }

        SectionTitle("Variants")
        if (variants.isEmpty()) Hint("No variants yet.")
        variants.forEach { v ->
            Card(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
                Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f).clickable { onOpenVariant(v.variantId) }) {
                        Text(v.label.orEmpty().ifBlank { "Variant ${v.variantId}" }, style = MaterialTheme.typography.titleSmall)
                        Text(
                            "${v.outboundPolicy.name}  ·  cooldown ${v.cooldownMinutes} min",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    TextButton(onClick = { pendingDelete = v }) { Text("Delete") }
                }
            }
        }

        SectionTitle("New variant")
        OutlinedTextField(
            value = label,
            onValueChange = { label = it },
            label = { Text("Label") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        Row(Modifier.padding(top = 8.dp)) {
            OutboundBoundary.Policy.entries.forEach { p ->
                FilterChip(
                    selected = policy == p,
                    onClick = { policy = p },
                    label = { Text(p.name) },
                    modifier = Modifier.padding(end = 8.dp),
                )
            }
        }
        Hint(
            if (policy == OutboundBoundary.Policy.SEALED) "SEALED: nothing leaves the private module."
            else "DIGEST: a small signal can reach the main app, with your approval each time."
        )
        Button(
            enabled = label.isNotBlank(),
            onClick = {
                runCatching { store.createVariant(label.trim(), policy, System.currentTimeMillis()) }
                    .onSuccess { label = ""; refresh() }
                    .onFailure { error = it.message ?: "Could not create the variant" }
            },
        ) { Text("Create") }
    }

    if (confirmingSync) {
        AlertDialog(
            onDismissRequest = { confirmingSync = false; importSync.answerSyncDialog(false) },
            title = { Text("Sync the companion?") },
            text = { Text("This replaces the imported persona, memories and recent chat with what the companion has now.") },
            confirmButton = {
                TextButton(onClick = {
                    confirmingSync = false
                    runImportSync { importSync.answerSyncDialog(true) }
                }) { Text("Sync") }
            },
            dismissButton = {
                TextButton(onClick = { confirmingSync = false; importSync.answerSyncDialog(false) }) { Text("Cancel") }
            },
        )
    }

    pendingDelete?.let { v ->
        AlertDialog(
            onDismissRequest = { pendingDelete = null },
            title = { Text("Delete ${v.label.orEmpty().ifBlank { "variant ${v.variantId}" }}?") },
            text = { Text("Its key is shredded — nothing left to read. This cannot be undone.") },
            confirmButton = {
                TextButton(onClick = {
                    runCatching { store.deleteVariant(v.variantId) }
                        .onFailure { error = it.message ?: "Could not delete the variant" }
                    pendingDelete = null
                    refresh()
                }) { Text("Delete") }
            },
            dismissButton = { TextButton(onClick = { pendingDelete = null }) { Text("Cancel") } },
        )
    }
}

@Composable
fun PrivateChatScreen(runtime: PrivateRuntime, variantId: Long, onBack: () -> Unit) {
    val store = remember { runtime.moduleStore() }
    val manager = remember(variantId) { runtime.manager(variantId) }
    val scope = rememberCoroutineScope()

    // Defense in depth: the module's own turn() fails closed, but the UI also
    // rechecks the gate at composition and on every reload/send.
    var locked by remember {
        mutableStateOf(!runCatching { runtime.gate().isOpen(runtime.now()) }.getOrDefault(false))
    }
    var variantMissing by remember { mutableStateOf(false) }
    var sessionId by remember { mutableStateOf<Long?>(null) }
    var turns by remember { mutableStateOf(emptyList<Turn>()) }
    var input by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var exiting by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var step by remember { mutableStateOf(0) }
    var adult by remember { mutableStateOf(false) }

    val request by runtime.approvalRequest.collectAsState()

    fun gateOpen(): Boolean {
        val open = runCatching { runtime.gate().isOpen(runtime.now()) }.getOrDefault(false)
        locked = !open
        return open
    }

    fun reloadTurns(id: Long) {
        if (!gateOpen()) return
        turns = runCatching { store.turns(variantId, id) }.getOrDefault(turns)
    }

    LaunchedEffect(variantId) {
        // Guard: never open/resume a session for a variant that no longer exists.
        val exists = runCatching { store.variant(variantId) != null }.getOrDefault(false)
        if (!exists) {
            variantMissing = true
            return@LaunchedEffect
        }
        if (!gateOpen()) return@LaunchedEffect
        runCatching {
            val open = store.sessions(variantId).lastOrNull { it.endedAt == null }
            open?.id ?: manager.enter()
        }.onSuccess { id ->
            sessionId = id
            reloadTurns(id)
        }.onFailure { error = it.message ?: "Could not open a session" }
    }

    if (variantMissing) {
        Column(Modifier.fillMaxSize().padding(16.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text("Private chat", style = MaterialTheme.typography.headlineSmall, modifier = Modifier.weight(1f))
                OutlinedButton(onClick = onBack) { Text("Back") }
            }
            Hint("This variant no longer exists.")
        }
        return
    }

    if (locked) {
        Column(Modifier.fillMaxSize().padding(16.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text("Private chat", style = MaterialTheme.typography.headlineSmall, modifier = Modifier.weight(1f))
                OutlinedButton(onClick = onBack) { Text("Back") }
            }
            Hint("The private module is locked.")
        }
        return
    }

    Column(Modifier.fillMaxSize().padding(16.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text("Private chat", style = MaterialTheme.typography.headlineSmall, modifier = Modifier.weight(1f))
            OutlinedButton(onClick = onBack, enabled = !exiting) { Text("Back") }
        }

        val bridge = remember { runtime.bridge() }
        val band = runCatching { bridge.currentClosenessBand() }.getOrNull()
        val emu = runCatching { bridge.currentAdultEmulation() }.getOrNull()
        val feels = listOfNotNull(band?.name, emu?.name).joinToString(", ").ifBlank { "nothing yet" }
        Hint("main app feels: $feels")

        error?.let { Hint(it) }

        Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState())) {
            turns.forEach { t ->
                val mine = t.role == SessionManager.ROLE_USER
                Column(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
                    Text(if (mine) "You" else "Them", style = MaterialTheme.typography.labelSmall)
                    Text(t.text, style = MaterialTheme.typography.bodyMedium)
                }
            }
            if (turns.isEmpty() && sessionId != null) Hint("Say something to start.")
        }

        Row(Modifier.fillMaxWidth().padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(
                value = input,
                onValueChange = { input = it },
                modifier = Modifier.weight(1f),
                enabled = sessionId != null && !busy && !exiting,
                placeholder = { Text("Message") },
            )
            Button(
                enabled = sessionId != null && !busy && !exiting && input.isNotBlank(),
                onClick = {
                    val id = sessionId ?: return@Button
                    if (!gateOpen()) return@Button
                    val text = input.trim()
                    input = ""
                    busy = true
                    error = null
                    scope.launch {
                        runCatching { manager.turn(id, text) }
                            .onFailure { error = it.message ?: "The model call failed" }
                        reloadTurns(id)
                        busy = false
                    }
                },
                modifier = Modifier.padding(start = 8.dp),
            ) { Text(if (busy) "…" else "Send") }
        }

        SectionTitle("Close this session")
        Row(verticalAlignment = Alignment.CenterVertically) {
            listOf(-1 to "Colder", 0 to "Same", 1 to "Warmer").forEach { (v, label) ->
                FilterChip(
                    selected = step == v,
                    onClick = { step = v },
                    label = { Text(label) },
                    modifier = Modifier.padding(end = 8.dp),
                )
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Checkbox(checked = adult, onCheckedChange = { adult = it })
            Text("Something adults happened", modifier = Modifier.padding(start = 4.dp))
        }
        Button(
            enabled = sessionId != null && !exiting && !busy,
            onClick = {
                val id = sessionId ?: return@Button
                exiting = true
                error = null
                scope.launch {
                    // exit may block on the approval dialog; keep it off the main thread.
                    val result = runCatching {
                        withContext(Dispatchers.IO) {
                            manager.exit(id, closenessStep = step, adultEmulated = adult)
                        }
                    }
                    result.onFailure { error = it.message ?: "Could not close the session" }
                    exiting = false
                    if (result.isSuccess) onBack()
                }
            },
        ) { Text(if (exiting) "Closing…" else "Exit") }
    }

    request?.let { r ->
        AlertDialog(
            onDismissRequest = { runtime.approve(r, false) },
            title = { Text("Send a signal?") },
            text = {
                Text(
                    "The private module wants to send the main app a signal: " +
                        "${r.digest.closenessBand.name} / ${r.digest.adultEmulation.name}.\n\nAllow once?"
                )
            },
            confirmButton = { TextButton(onClick = { runtime.approve(r, true) }) { Text("Allow once") } },
            dismissButton = { TextButton(onClick = { runtime.approve(r, false) }) { Text("Deny") } },
        )
    }
}