package com.companionapp.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Info
import androidx.compose.material3.Badge
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SmallFloatingActionButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.companionapp.CompanionApp
import com.companionapp.core.CapReachedException
import com.companionapp.core.Entry
import com.companionapp.core.HelpAccepted
import com.companionapp.core.HelpAction
import com.companionapp.core.HelpAsk
import com.companionapp.core.HelpBuild
import com.companionapp.core.HelpOutcome
import com.companionapp.core.HelpProfile
import com.companionapp.core.HelpRequest
import com.companionapp.core.HelperReviews
import com.companionapp.core.Memory
import com.companionapp.core.NoProviderException
import com.companionapp.core.ProviderRole
import com.companionapp.core.ProviderServices
import com.companionapp.core.askHelper
import com.companionapp.core.helpRequest
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun HelperFab(onClick: () -> Unit, modifier: Modifier = Modifier, badgeCount: Int = 0) {
    Box(modifier = modifier.imePadding(), contentAlignment = Alignment.Center) {
        SmallFloatingActionButton(onClick = onClick) {
            Icon(Icons.Default.Info, contentDescription = "Ask helper")
        }
        if (badgeCount > 0) {
            Badge(Modifier.align(Alignment.TopEnd)) {
                Text(if (badgeCount > 99) "99+" else badgeCount.toString())
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun HelperSheet(
    app: CompanionApp,
    reviews: HelperReviews,
    profile: () -> HelpProfile,
    currentTopic: Entry.Topic?,
    memories: List<Memory>,
    onAccept: (Collection<String>) -> HelpAccepted?,
    onOpenGuide: () -> Unit,
    onOpenKeys: () -> Unit,
    onDismiss: () -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val scope = rememberCoroutineScope()

    var action by remember { mutableStateOf(HelpAction.FILL) }
    var question by remember { mutableStateOf("") }
    var wholeCard by remember(currentTopic) { mutableStateOf(currentTopic == null) }
    var restoredAsk by remember { mutableStateOf<HelpAsk?>(null) }
    var showShared by remember { mutableStateOf(false) }
    var sending by remember { mutableStateOf(false) }
    var notSaved by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf<String?>(null) }
    var refresh by remember { mutableStateOf(0) }

    fun showAccepted(result: HelpAccepted?) {
        status = when {
            result == null -> "Couldn't add that to the draft."
            result.accepted.isEmpty() ->
                result.left.values.firstOrNull { it.isNotBlank() } ?: "Nothing was added to the draft."
            result.left.isEmpty() -> {
                val n = result.accepted.size
                if (n == 1) "Added 1 suggestion to the draft." else "Added $n suggestions to the draft."
            }
            else -> {
                val added = result.accepted.size
                val left = result.left.size
                "Added $added; $left left out. ${result.left.values.filter { it.isNotBlank() }.joinToString(" ")}".trim()
            }
        }
        notSaved = false
        refresh++
    }

    fun applyOutcome(outcome: HelpOutcome) {
        when (outcome) {
            is HelpOutcome.Changed -> {
                status = "The draft changed since the preview. Nothing was sent; the preview is up to date below."
                restoredAsk = null
            }
            is HelpOutcome.Ready -> {
                status = if (outcome.rows == 1) "Ready to review: 1 suggestion."
                    else "Ready to review: ${outcome.rows} suggestions."
            }
            HelpOutcome.Unreadable -> status = "The helper's answer couldn't be read. Nothing was added."
            HelpOutcome.Ignored -> status = "That request was cancelled or replaced, so its answer was ignored."
            HelpOutcome.NotSaved -> status = "The answer arrived but couldn't be saved on this phone."
        }
        notSaved = outcome is HelpOutcome.NotSaved
        refresh++
    }

    fun send(request: HelpRequest) {
        if (sending) return
        sending = true
        status = null
        notSaved = false
        scope.launch {
            try {
                val outcome = app.engine.askHelper(reviews, request, profile)
                sending = false
                applyOutcome(outcome)
            } catch (e: CancellationException) {
                sending = false
                throw e
            } catch (e: CapReachedException) {
                sending = false
                status = "Today's spending cap of $" + "%.2f".format(e.cap) + " is reached. It resets at midnight, and manual editing still works."
                refresh++
            } catch (e: NoProviderException) {
                sending = false
                status = e.message ?: "No provider is set for In-app help. Choose one under Keys in Settings."
                refresh++
            } catch (e: Exception) {
                sending = false
                status = "Couldn't reach the helper this time. Your question is kept."
                refresh++
            }
        }
    }

    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheetState) {
        Column(
            Modifier
                .fillMaxWidth()
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp)
                .padding(bottom = 24.dp),
        ) {
            Text("Help with ${profile().card.name.ifBlank { "this person" }}", style = MaterialTheme.typography.titleLarge)

            val interrupted = reviews.interrupted
            if (interrupted != null) {
                Card(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
                    Column(Modifier.padding(12.dp)) {
                        Text("Interrupted request — send again?")
                        Note("Your question was kept. Nothing is sent until you choose to send it.")
                        TextButton(enabled = !sending, onClick = {
                            restoredAsk = interrupted
                            action = interrupted.action
                            question = interrupted.question
                            wholeCard = interrupted.topics.isEmpty() ||
                                (currentTopic != null && currentTopic.name !in interrupted.topics)
                            refresh++
                        }) { Text("Send again") }
                    }
                }
            }

            val dropped = reviews.dropped
            if (dropped.isNotEmpty()) {
                Note("${dropped.size} suggestion${if (dropped.size == 1) " was" else "s were"} left out.")
            }

            Section("What would you like to do?")
            ChipGroup {
                listOf(
                    HelpAction.IDEAS to "Give ideas",
                    HelpAction.FILL to "Fill screen",
                    HelpAction.ORGANISE to "Organise",
                    HelpAction.FIX to "Fix",
                ).forEach { (mode, label) ->
                    FilterChip(
                        selected = action == mode,
                        enabled = !sending,
                        onClick = {
                            action = mode
                            restoredAsk = null
                            refresh++
                        },
                        label = { Text(label) },
                    )
                }
                FilterChip(
                    selected = false,
                    enabled = !sending,
                    onClick = onOpenGuide,
                    label = { Text("How do I…?") },
                )
            }

            OutlinedTextField(
                value = question,
                onValueChange = {
                    question = it
                    restoredAsk = null
                    refresh++
                },
                label = { Text(if (action == HelpAction.FIX) "What needs fixing? (optional)" else "Anything to add? (optional)") },
                modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                enabled = !sending,
                maxLines = 4,
            )

            if (currentTopic != null) {
                val topic = currentTopic
                ChipGroup {
                    FilterChip(
                        selected = !wholeCard,
                        enabled = !sending,
                        onClick = {
                            wholeCard = false
                            restoredAsk = null
                            refresh++
                        },
                        label = { Text("This screen · ${topic.title}") },
                    )
                    FilterChip(
                        selected = wholeCard,
                        enabled = !sending,
                        onClick = {
                            wholeCard = true
                            restoredAsk = null
                            refresh++
                        },
                        label = { Text("Whole card") },
                    )
                }
            } else {
                Note("Scope: whole card")
            }

            val currentProfile = profile()
            val ask = restoredAsk ?: HelpAsk(
                action = action,
                topics = if (!wholeCard && currentTopic != null) setOf(currentTopic.name) else emptySet(),
                question = question.trim(),
            )
            val built = remember(refresh, ask, currentProfile) {
                app.engine.helpRequest(reviews, ask, currentProfile)
            }

            when (built) {
                is HelpBuild.TooLong -> {
                    Card(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
                        Column(Modifier.padding(12.dp)) {
                            Text("Too long to send in one go", style = MaterialTheme.typography.titleSmall)
                            Note("That's ${built.words} words. One request can read ${built.limit} words, so everything from character ${built.readTo} on would go unread. Nothing is sent; choose a shorter passage.")
                        }
                    }
                }
                is HelpBuild.Nothing -> {
                    Card(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
                        Column(Modifier.padding(12.dp)) {
                            Text(built.message)
                        }
                    }
                }
                is HelpBuild.Ready -> {
                    val request = built.request
                    val providerProblem = app.roles.problem(ProviderRole.HELP)
                    Card(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
                        Column(Modifier.padding(12.dp)) {
                            if (providerProblem != null) {
                                Note(providerProblem)
                                TextButton(onClick = onOpenKeys) { Text("Connect In-app help key") }
                            } else {
                                ProviderServices.byId(app.roles.assignment(ProviderRole.HELP)?.service.orEmpty())?.let { service ->
                                    Note("In-app help uses ${service.name}. ${service.mayKeep}")
                                }
                            }

                            TextButton(onClick = { showShared = !showShared }) { Text("What will be shared?") }
                            if (showShared) {
                                Note("Chats and memories stay on this phone and are never included. Only these parts are sent:")
                                request.parts.forEach { part ->
                                    Text(part.title, style = MaterialTheme.typography.titleSmall,
                                        modifier = Modifier.padding(top = 8.dp))
                                    Text(part.text)
                                }
                            }

                            Row(
                                Modifier.fillMaxWidth().padding(top = 8.dp),
                                horizontalArrangement = Arrangement.End,
                            ) {
                                TextButton(enabled = !sending, onClick = onDismiss) { Text("Close") }
                                Button(
                                    enabled = !sending,
                                    onClick = { send(request) },
                                    modifier = Modifier.padding(start = 8.dp),
                                ) { Text(if (sending) "Sending…" else "Send") }
                            }
                        }
                    }
                }
            }

            status?.let { Note(it) }
            if (notSaved) {
                Button(onClick = {
                    applyOutcome(reviews.saveAgain(profile()))
                }) { Text("Save again") }
            }

            val checks = remember(refresh, currentProfile, memories) {
                reviews.check(currentProfile, memories)
            }
            if (checks.isNotEmpty()) {
                Section("Review suggestions")
                val readyIds = checks.filter { it.held == null }.map { it.row.id }
                if (readyIds.isNotEmpty()) {
                    Button(enabled = !sending, onClick = {
                        showAccepted(onAccept(readyIds))
                    }) { Text("Accept all ready") }
                }
                checks.forEach { check ->
                    Card(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
                        Column(Modifier.padding(12.dp)) {
                            Text(check.path, style = MaterialTheme.typography.labelLarge)
                            check.conflict?.let { conflict ->
                                Text(conflict, style = MaterialTheme.typography.bodyMedium,
                                    modifier = Modifier.padding(top = 4.dp))
                                TextButton(enabled = !sending, onClick = {
                                    reviews.settle(check.row.id, conflict)
                                    refresh++
                                }) { Text("Both stand") }
                            }
                            Text(check.row.shown, modifier = Modifier.padding(top = 4.dp))
                            check.row.quote.takeIf { it.isNotBlank() }?.let { quote ->
                                Note("“$quote”")
                            }
                            check.row.old.takeIf { it.isNotBlank() && it != check.row.shown }?.let { old ->
                                Note("Now: $old")
                            }
                            if (check.clashes.isNotEmpty()) {
                                Note("Possibly clashes with memories on this phone (these memories stay on the phone):")
                                check.clashes.forEach { clash -> Note("• ${clash.text}") }
                            }
                            check.held?.let { held -> Note(held) }
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                                TextButton(enabled = !sending, onClick = {
                                    reviews.dismiss(check.row.id)
                                    refresh++
                                }) { Text("Dismiss") }
                                TextButton(
                                    enabled = !sending && check.held == null,
                                    onClick = { showAccepted(onAccept(listOf(check.row.id))) },
                                ) { Text("Accept") }
                            }
                        }
                    }
                }
            }
        }
    }
}
