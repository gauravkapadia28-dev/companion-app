package com.companionapp.debug

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.platform.LocalContext
import com.companionapp.CompanionApp
import com.companionapp.CompanionTheme
import com.companionapp.core.CharacterCard
import com.companionapp.ui.FirstRunScreen
import com.companionapp.ui.WhoTheyAreScreen

/**
 * B04.1 debug-only comparison harness.
 * Hosts both Candidate A (existing FirstRun/WhoTheyAre) and Candidate B (shared editor)
 * with matched fixtures for measurement.
 * Debug builds only; absent from release.
 */
class B041HarnessActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            CompanionTheme {
                val app = CompanionApp.instance
                B041Harness(app)
            }
        }
    }
}

private enum class Candidate { A, B }
private enum class FixtureState { CREATION, EDITING }

@Composable
fun B041Harness(app: CompanionApp) {
    val context = LocalContext.current
    var candidate by remember { mutableStateOf(Candidate.A) }
    var fixtureState by remember { mutableStateOf(FixtureState.CREATION) }
    var pickCount by remember { mutableStateOf(150) }
    var showEditor by remember { mutableStateOf(false) }
    var sharedCard by remember { mutableStateOf(CharacterCard()) }

    if (!showEditor) {
        // Harness control panel
        Column(Modifier.fillMaxSize().padding(16.dp)) {
            Text("B04.1 Editor Comparison Harness (DEBUG ONLY)",
                style = MaterialTheme.typography.titleLarge)

            Row(Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
                Text("Candidate: ", modifier = Modifier.padding(end = 8.dp))
                Button(onClick = { candidate = Candidate.A }) { Text("A (existing)") }
                Button(onClick = { candidate = Candidate.B }, modifier = Modifier.padding(start = 8.dp)) {
                    Text("B (shared)")
                }
            }

            Row(Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
                Text("State: ", modifier = Modifier.padding(end = 8.dp))
                Button(onClick = { fixtureState = FixtureState.CREATION }) { Text("Creation") }
                Button(onClick = { fixtureState = FixtureState.EDITING }, modifier = Modifier.padding(start = 8.dp)) {
                    Text("Editing")
                }
            }

            Row(Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
                Text("Picks: ", modifier = Modifier.padding(end = 8.dp))
                Button(onClick = { pickCount = 0 }) { Text("0") }
                Button(onClick = { pickCount = 150 }, modifier = Modifier.padding(start = 8.dp)) { Text("150") }
            }

            Button(onClick = {
                when (fixtureState) {
                    FixtureState.CREATION -> B041Fixtures.seedCreationDraft(app, pickCount)
                    FixtureState.EDITING -> B041Fixtures.seedEditing(app, pickCount)
                }
                if (fixtureState == FixtureState.EDITING && pickCount > 0) {
                    B041Fixtures.addPressedLeaf(app)
                }
            }, modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
                Text("1. Reset fixture")
            }

            Button(onClick = {
                when {
                    candidate == Candidate.A && fixtureState == FixtureState.CREATION -> {
                        // Candidate A creation: launch the main app (FirstRun flow)
                        val intent = android.content.Intent(context, com.companionapp.MainActivity::class.java)
                        context.startActivity(intent)
                    }
                    candidate == Candidate.A && fixtureState == FixtureState.EDITING -> {
                        // Candidate A editing: launch the main app (Chat → Profile → Edit)
                        val intent = android.content.Intent(context, com.companionapp.MainActivity::class.java)
                        context.startActivity(intent)
                    }
                    candidate == Candidate.B -> {
                        // Candidate B: show the shared editor directly
                        when (fixtureState) {
                            FixtureState.CREATION -> {
                                sharedCard = app.engine.character().let {
                                    if (it.name.isBlank()) CharacterCard(name = "Mina") else it
                                }
                            }
                            FixtureState.EDITING -> {
                                sharedCard = app.engine.character()
                            }
                        }
                        showEditor = true
                    }
                }
            }, modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
                Text("2. Launch editor")
            }

            Text("Candidate: ${candidate.name} | State: ${fixtureState.name} | Picks: $pickCount",
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.padding(vertical = 8.dp))

            Text(
                when {
                    candidate == Candidate.A && fixtureState == FixtureState.CREATION ->
                        "Candidate A creation: Uses the app's FirstRun flow. Seed fixture, then launch."
                    candidate == Candidate.A && fixtureState == FixtureState.EDITING ->
                        "Candidate A editing: Uses the app's WhoTheyAre flow via Chat → Profile → Edit details."
                    candidate == Candidate.B && fixtureState == FixtureState.CREATION ->
                        "Candidate B creation: Shared editor in creation mode (no active character)."
                    else ->
                        "Candidate B editing: Shared editor in editing mode (active Mina + Chat)."
                },
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.padding(vertical = 8.dp)
            )
        }
    } else {
        // Shared editor (Candidate B)
        Column(Modifier.fillMaxSize()) {
            Row(Modifier.fillMaxWidth().padding(8.dp)) {
                Button(onClick = { showEditor = false }) { Text("← Back to harness") }
            }
            SharedB041Editor(
                app = app,
                card = sharedCard,
                onCardChange = { sharedCard = it },
                onSave = {
                    // In a real comparison, this would save and measure.
                    showEditor = false
                },
                onCancel = { showEditor = false },
                title = "Candidate B Shared Editor — ${fixtureState.name}, $pickCount picks",
                modifier = Modifier.weight(1f),
            )
        }
    }
}
