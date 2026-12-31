package com.companionapp

import android.content.Intent
import android.os.Debug
import android.os.Process
import android.os.SystemClock
import android.os.Trace
import android.util.Log
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import com.companionapp.core.CharacterCard
import com.companionapp.core.writeFromPicks
import com.companionapp.debug.B041Fixtures
import com.companionapp.ui.EditorProbe
import com.companionapp.ui.Field
import com.companionapp.ui.LocalDeferPicker
import com.companionapp.ui.PickedField
import com.companionapp.ui.ProbeSpan
import java.io.File

internal fun editorProbe(app: CompanionApp, intent: Intent): EditorProbe? {
    val candidate = intent.getStringExtra("candidate")?.takeIf { it == "A" || it == "B" } ?: return null
    val fixture = app.store.get(B041Fixtures.STATE) ?: return null
    val count = app.store.get(B041Fixtures.COUNT) ?: return null
    val quote = if (intent.getBooleanExtra("chat", false)) null
        else app.store.get(B041Fixtures.QUOTE)?.toLongOrNull()
    return Comparison(candidate, fixture, count, quote, intent.getBooleanExtra("diag", false))
}

private class Comparison(
    private val candidate: String,
    private val fixture: String,
    private val count: String,
    override val quote: Long?,
    /** Trace run (scripts/b041_trace.py). False leaves the timed benchmark exactly as it was. */
    private val diag: Boolean,
) : EditorProbe {
    private var resumeId by mutableIntStateOf(0)
    private var queryId by mutableIntStateOf(0)
    private var topic = false
    override val measuringPicker get() = topic
    private val tracing get() = diag && topic
    private val counts = mutableMapOf<String, Int>()
    private var reviewWall = 0L
    private var reviewCpu = 0L
    private var reviews = 0

    private fun log(line: String) { Log.i("B041", line) }
    override fun resume() { resumeId++ }
    override fun tap(time: Long) {
        if (diag) {
            sched("tap")
            clearTotals()
        }
        log("tap $time")
    }

    override fun begin(name: String): ProbeSpan? {
        if (!tracing) return null
        Trace.beginSection("B041 $name")
        return ProbeSpan(name, System.nanoTime(), Debug.threadCpuTimeNanos())
    }

    override fun end(span: ProbeSpan?) {
        if (span == null) return
        val wall = System.nanoTime() - span.startNs
        val cpu = Debug.threadCpuTimeNanos() - span.cpuNs
        Trace.endSection()
        if (span.name == "needs_review") {
            // One line per row would cost more than the call itself.
            reviewWall += wall
            reviewCpu += cpu
            reviews++
        } else {
            log("span ${span.name} ${span.startNs / 1000} ${wall / 1000} ${cpu / 1000}")
        }
    }

    override fun count(name: String) {
        if (tracing) counts[name] = (counts[name] ?: 0) + 1
    }

    override fun full() {
        if (tracing) mark("full")
    }

    private fun mark(name: String) {
        // System.nanoTime and the tap's uptimeMillis share the monotonic clock.
        if (diag) log("mark $name ${System.nanoTime() / 1000} ${Debug.threadCpuTimeNanos() / 1000}")
    }

    /** Guest scheduler counters for the UI thread: running ns, runnable-but-waiting ns, slices. */
    private fun sched(stage: String) {
        val text = runCatching { File("/proc/self/task/${Process.myTid()}/schedstat").readText().trim() }
        text.onSuccess { log("sched $stage $it") }
    }

    private fun clearTotals() {
        counts.clear()
        reviewWall = 0
        reviewCpu = 0
        reviews = 0
    }

    private fun composed() {
        mark("composed")
        log("count rows ${counts["rows"] ?: 0}")
        log("total needs_review ${reviewWall / 1000} ${reviewCpu / 1000} $reviews")
        clearTotals()
    }

    private val measured = Modifier.layout { measurable, constraints ->
        val span = begin("measure")
        val placeable = measurable.measure(constraints)
        end(span)
        layout(placeable.width, placeable.height) {
            val placing = begin("place")
            placeable.place(0, 0)
            end(placing)
        }
    }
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
        if (diag) {
            mark("draw")
            sched("draw")
        }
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
            val picker: @Composable () -> Unit = {
                // Opened on its own, like a first-run topic.
                CompositionLocalProvider(LocalDeferPicker provides true) {
                    PickedField("interests", card, app.behaviour.options, latest, onCard) { c, f ->
                        app.engine.writeFromPicks(c, f)
                    }
                }
            }
            if (!diag) {
                picker()
            } else {
                mark("compose_start")
                Column(measured) { picker() }
                SideEffect { composed() }
            }
            return true
        }
        Button(onClick = {
            mark("click")
            open = true
        }, modifier = drawn(resumeId) { time, x, y ->
            // Inspect the caller's actual draft, not just the requested seed parameters.
            val picks = card.picks["interests"].orEmpty()
            val expected = app.behaviour.options.getValue("interests").options.take(count.toInt()).map { it.id }
            // A trace run unchecks and rechecks a row between opens, which moves it to the end.
            val samePicks = if (diag) picks.sorted() == expected.sorted() else picks == expected
            val intact = card.biography == "I grew up by the sea." &&
                card.additionalDetails["interests"].orEmpty().any {
                    it.id == "b041_pressed_leaf" && it.text == "Pressed leaf"
                } && samePicks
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
