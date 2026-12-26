package com.companionapp

import android.content.Intent
import android.os.SystemClock
import android.util.Log
import androidx.activity.compose.BackHandler
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import com.companionapp.core.CharacterCard
import com.companionapp.core.writeFromPicks
import com.companionapp.debug.B041Fixtures
import com.companionapp.ui.EditorProbe
import com.companionapp.ui.Field
import com.companionapp.ui.PickedField

internal fun editorProbe(app: CompanionApp, intent: Intent): EditorProbe? {
    val candidate = intent.getStringExtra("candidate")?.takeIf { it == "A" || it == "B" } ?: return null
    val fixture = app.store.get(B041Fixtures.STATE) ?: return null
    val count = app.store.get(B041Fixtures.COUNT) ?: return null
    val quote = if (intent.getBooleanExtra("chat", false)) null
        else app.store.get(B041Fixtures.QUOTE)?.toLongOrNull()
    return Comparison(candidate, fixture, count, quote)
}

private class Comparison(
    private val candidate: String,
    private val fixture: String,
    private val count: String,
    override val quote: Long?,
) : EditorProbe {
    private var resumeId by mutableIntStateOf(0)
    private var queryId by mutableIntStateOf(0)
    private var topic = false
    override val measuringPicker get() = topic

    private fun log(line: String) { Log.i("B041", line) }
    override fun resume() { resumeId++ }
    override fun tap(time: Long) = log("tap $time")
    override fun query() {
        queryId++
        log("query ${SystemClock.uptimeMillis()}")
    }

    // Report the first draw with non-empty clipped bounds, once per transition.
    // This measures UI-thread drawing, not frame presentation on the display.
    @Composable
    private fun drawn(key: Any, report: (Long, Int, Int) -> String): Modifier {
        val marker = remember(key) { Marker() }
        return Modifier.onGloballyPositioned { layout ->
            val bounds = layout.boundsInWindow()
            marker.center = if (bounds.isEmpty) null else bounds.center
        }.drawWithContent {
            drawContent()
            val center = marker.center
            if (!marker.sent && center != null) {
                marker.sent = true
                log(report(SystemClock.uptimeMillis(), center.x.toInt(), center.y.toInt()))
            }
        }
    }

    private class Marker {
        var sent = false
        var center: androidx.compose.ui.geometry.Offset? = null
    }

    @Composable
    override fun search() = drawn(Unit) { time, x, y -> "search $time $x $y" }

    @Composable
    override fun result() = drawn(queryId) { time, _, _ -> "results $time" }

    @Composable
    override fun option(id: String, checked: Boolean) = drawn(id to checked) { time, x, y ->
        "options $time $x $y ${if (checked) 1 else 0} $id"
    }

    @Composable
    override fun fields(app: CompanionApp, latest: () -> CharacterCard, onCard: (CharacterCard) -> Unit): Boolean {
        var open by rememberSaveable { mutableStateOf(false) }
        topic = open
        // A tap can update picks and frequency before recomposition. Read the live caller draft.
        val card = latest()
        if (open) {
            BackHandler { open = false }
            PickedField("interests", card, app.behaviour.options, latest, onCard) { c, f ->
                app.engine.writeFromPicks(c, f)
            }
            return true
        }
        Button(onClick = { open = true }, modifier = drawn(resumeId) { time, x, y ->
            // Inspect the caller's actual draft, not just the requested seed parameters.
            val picks = card.picks["interests"].orEmpty()
            val intact = card.biography == "I grew up by the sea." &&
                card.additionalDetails["interests"].orEmpty().any {
                    it.id == "b041_pressed_leaf" && it.text == "Pressed leaf"
                } && picks == app.behaviour.options.getValue("interests").options.take(count.toInt()).map { it.id }
            val name = when (card.name) {
                "" -> "blank"
                "Mina" -> "Mina"
                else -> "changed"
            }
            "ready $candidate $fixture ${picks.size} $x $y $intact $name $time"
        }) { Text("Interests") }
        if (candidate == "A") return false
        // One field layout shared by both callers. Never mirror the caller's draft.
        Field("Name", card.name, { onCard(latest().copy(name = it)) })
        Field("Life so far (Bio)", card.biography, { onCard(latest().copy(biography = it)) }, minLines = 3)
        card.additionalDetails["interests"].orEmpty().forEach { Text(it.text) }
        return true
    }
}
