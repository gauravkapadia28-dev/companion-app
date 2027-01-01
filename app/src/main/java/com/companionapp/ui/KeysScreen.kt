package com.companionapp.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.companionapp.CompanionApp
import com.companionapp.core.KeyPromotion
import com.companionapp.core.ProviderRole
import com.companionapp.core.ProviderRoles
import com.companionapp.core.ProviderService
import com.companionapp.core.ProviderServices
import com.companionapp.core.RoleText
import com.companionapp.core.SavedKey
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private fun keyHintFor(serviceId: String): String = when (serviceId) {
    "openrouter" -> "sk-or-\u2026"
    "deepseek" -> "sk-\u2026"
    else -> "API key"
}

/** A field for a key: hidden while typed, and kept out of the keyboard's suggestions. */
@Composable
fun KeyField(label: String, value: String, onChange: (String) -> Unit, hint: String? = null, enabled: Boolean = true) {
    OutlinedTextField(
        value = value,
        onValueChange = onChange,
        label = { Text(label) },
        placeholder = hint?.let { { Text(it) } },
        singleLine = true,
        enabled = enabled,
        visualTransformation = PasswordVisualTransformation(),
        keyboardOptions = KeyboardOptions(autoCorrect = false, keyboardType = KeyboardType.Password),
        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
    )
}

/** Keys: which service and key Chat and In-app help each use, the saved keys, and the search key. */
@Composable
fun KeysScreen(app: CompanionApp, onBack: () -> Unit, onHelp: () -> Unit) {
    val version by app.store.changes.collectAsState()
    val messages = LocalBottomMessages.current
    // Key and role changes don't always touch the store, so they move this on themselves.
    var tick by remember { mutableStateOf(0) }
    var open by remember { mutableStateOf<ProviderRole?>(null) }
    var status by remember { mutableStateOf<Pair<ProviderRole, String>?>(null) }
    var removing by remember { mutableStateOf<SavedKey?>(null) }
    var searchKey by remember { mutableStateOf("") }
    val saved = remember(version, tick) { app.roles.savedKeys() }
    val hasSearch = saved.any { it.id == ProviderRoles.SEARCH_KEY }

    BackHandler(enabled = open != null) { open = null }
    Column(Modifier.fillMaxSize()) {
        TopBar("Keys", onBack = onBack) { TextButton(onClick = onHelp) { Text("Help") } }
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = 40.dp)) {
            Note("You can choose either now and change it later. Keys stay on this phone, locked by Android.")
            ProviderRole.entries.forEach { role ->
                val summary = remember(version, tick) { RoleText.summary(app.roles, role) }
                SummaryRow(role.title, summary, onClick = {
                    open = if (open == role) null else role
                    status = null
                })
                Note(RoleText.handles(role))
                if (open == role) {
                    RoleChoice(app, role, tick, onChanged = { tick++ }) { text, done ->
                        status = text?.let { role to it }
                        if (done) open = null
                    }
                }
                status?.takeIf { it.first == role }?.let { Note(it.second) }
            }

            Section("Saved keys")
            if (saved.isEmpty()) Note("No keys yet.")
            saved.forEach { key ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text((ProviderServices.byId(key.service)?.name ?: key.service) +
                            (app.roles.lastFour(key.id)?.let { ", " + RoleText.ending(it) } ?: ""))
                        Note(RoleText.keyUses(app.roles, key.id))
                    }
                    TextButton(onClick = { removing = key }) { Text("Remove") }
                }
            }

            Section("DeepSeek search key")
            Note("Search only: looking things up about their own interests. " + ProviderServices.DEEPSEEK.mayKeep)
            KeyField(if (hasSearch) "Replace DeepSeek search key" else "DeepSeek search key", searchKey, { searchKey = it.trim() }, hint = "sk-\u2026")
            OutlinedButton(enabled = searchKey.length > 10, onClick = {
                app.webVault.set(searchKey)
                searchKey = ""
                tick++
                messages.show("Key saved")
            }) { Text(if (hasSearch) "Replace" else "Add") }
        }
    }
    removing?.let { key ->
        AlertDialog(
            onDismissRequest = { removing = null },
            text = { Text("Remove this key? " + RoleText.removing(app.roles, key.id)) },
            confirmButton = {
                TextButton(onClick = {
                    removing = null
                    val gone = app.roles.removeKey(key.id)
                    status = null
                    tick++
                    messages.show(if (gone) "Key removed" else "Couldn't remove the key. Try again.")
                }) { Text("Remove") }
            },
            dismissButton = { TextButton(onClick = { removing = null }) { Text("Cancel") } },
        )
    }
}

/** The open row for one role. Closing it, or leaving the screen, cancels a running check and forgets the typed key. */
@Composable
private fun RoleChoice(app: CompanionApp, role: ProviderRole, tick: Int, onChanged: () -> Unit,
                       onStatus: (text: String?, done: Boolean) -> Unit) {
    var typedByService by remember { mutableStateOf<Map<String, String>>(emptyMap()) }
    var both by remember { mutableStateOf(false) }
    var running by remember { mutableStateOf<Triple<KeyPromotion, KeyPromotion.Attempt, Job>?>(null) }
    val current = remember(tick) { app.roles.assignment(role) }
    val sharedWith = remember(tick) { current?.let { a -> app.roles.usesOf(a.keyId).firstOrNull { it != role } } }

    fun cancel() {
        val (promotion, attempt, job) = running ?: return
        promotion.abandon(attempt)
        job.cancel()
        running = null
        // The check may have finished just before Cancel, so show what is really in use.
        onChanged()
    }
    DisposableEffect(Unit) {
        onDispose { running?.let { (promotion, attempt, job) -> promotion.abandon(attempt); job.cancel() } }
    }
    fun check(service: ProviderService, typed: String) {
        if (typed.length <= 10 || running != null) return
        val roles = if (both && sharedWith != null) setOf(role, sharedWith) else setOf(role)
        val hadKey = current != null
        val promotion = app.roles.promotion(roles, service = service, replace = true) { app.router.checkCandidate(it) }
        val attempt = promotion.begin(typed)
        onStatus(null, false)
        val job = app.scope.launch(Dispatchers.Main) {
            val outcome = withContext(Dispatchers.IO) { promotion.complete(attempt) }
            running = null
            val promoted = outcome is KeyPromotion.Outcome.Promoted
            if (promoted) typedByService = typedByService - service.id
            onChanged()
            onStatus(RoleText.outcome(outcome, hadKey), promoted)
        }
        running = Triple(promotion, attempt, job)
    }

    Column(Modifier.padding(start = 12.dp, bottom = 12.dp)) {
        ProviderServices.all.forEach { service ->
            val typed = typedByService[service.id].orEmpty()
            Text(service.name, style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(top = 10.dp))
            val problem = service.problem(role.use)
            if (problem != null) {
                Note(problem)
                return@forEach
            }
            Note(RoleText.receives(role))
            Note(service.mayKeep)
            remember(tick) { RoleText.offered(app.roles, role, service) }.forEach { key ->
                OutlinedButton(enabled = running == null, onClick = {
                    val ok = app.roles.assign(role, key.id)
                    onChanged()
                    onStatus(if (ok) null else "Couldn't save that choice. Nothing changed.", ok)
                }) { Text("Use the key that " + (app.roles.lastFour(key.id)?.let(RoleText::ending) ?: "is saved")) }
            }
            KeyField(if (current == null) "${service.name} key" else "Replace with another ${service.name} key", typed,
                { typedByService = typedByService + (service.id to it.trim()) }, hint = keyHintFor(service.id), enabled = running == null)
            if (typed.isNotBlank() && typed.length <= 10) {
                Note("Paste the full key (more than 10 characters).")
            }
            if (sharedWith != null) SwitchRow("Also change ${sharedWith.title}, which uses the same key", both, enabled = running == null) { both = it }
            Note("Sends one short test ping (\"Reply with the single word: ok\") to ${service.name} to verify this key, which may cost a tiny amount. Nothing from your chats, memories or profiles is sent.")
            Row {
                OutlinedButton(enabled = typed.length > 10 && running == null, onClick = { check(service, typed) }) {
                    Text(if (running != null) "Checking\u2026" else "Check and use for ${role.title}")
                }
                if (running != null) TextButton(onClick = { cancel(); typedByService = typedByService - service.id }) { Text("Cancel") }
            }
            if (running != null) LinearProgressIndicator(Modifier.fillMaxWidth().padding(vertical = 6.dp))
        }
        if (current != null) TextButton(enabled = running == null, onClick = {
            val ok = app.roles.clear(role)
            onChanged()
            onStatus(if (ok) "${role.title} has no service now. The key stays under Saved keys." else "Couldn't save that choice. Nothing changed.", ok)
        }) { Text("Stop using for ${role.title}") }
    }
}
