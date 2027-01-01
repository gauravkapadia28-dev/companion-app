package com.companionapp.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import com.companionapp.CompanionApp
import com.companionapp.Images
import com.companionapp.core.Emotion
import com.companionapp.core.TheirPage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Every place opened from a row (or the picture) on their page. */
enum class PageTarget {
    TODAY, ROUTINE_HOURS, PEOPLE, PLACES, STORYLINES, THEIR_PAST, DIARY, SEASONS,
    MEMORY, FOLLOW_UPS, CLOSENESS, YOURS_TOGETHER, BIG_CHANGES,
    INTERESTS, BOND, WHO, DESCRIBE_CHANGE, CHECK, PICTURES, PROFILE, HOW_THEY_TEXT, FEELINGS, TRY_MESSAGE, HISTORY,
}

/**
 * Their page (step 19, flow F11): their picture, name, status, Right now and the first lines of their
 * profile at the top; a card for anything waiting; then three groups of rows, each with a one-line live
 * summary. Tapping their picture or name in the chat header opens this.
 */
@Composable
fun TheirPageScreen(app: CompanionApp, onBack: () -> Unit, onOpen: (PageTarget) -> Unit,
                    initialScroll: Int = 0, onScroll: (Int) -> Unit = {}) {
    val version by app.store.changes.collectAsState()
    var now by remember { mutableLongStateOf(app.clock.now()) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(15_000)
            now = app.clock.now()
        }
    }
    val engine = app.engine
    val card = remember(version) { engine.character() }
    val avatarPath = remember(now / 15_000, version) { runCatching { engine.companionImages.current(now)?.path }.getOrNull() }
    val bucket = now / 60_000
    val status = remember(bucket, version) { runCatching { engine.life.statusLine(now) }.getOrDefault("") }
    val rightNow = remember(bucket, version) { TheirPage.rightNow(engine, now) }
    val bigWaiting = remember(version) { TheirPage.bigChangesWaiting(engine) }
    val friction = remember(bucket, version) { TheirPage.stillOnTheirMind(engine, now) }
    val ready = remember(version) { TheirPage.changeReady(engine) }
    val rows = remember(version, bucket) {
        mapOf(
            "today" to TheirPage.today(engine, now),
            "routine" to TheirPage.routineAndHours(engine),
            "people" to TheirPage.people(engine),
            "places" to TheirPage.places(engine, now),
            "interests" to TheirPage.interests(engine),
            "bond" to TheirPage.bond(engine),
            "storylines" to TheirPage.storylines(engine),
            "past" to TheirPage.theirPast(engine),
            "diary" to TheirPage.diary(engine, now),
            "seasons" to TheirPage.seasons(engine, now),
            "memories" to TheirPage.remembers(engine),
            "followups" to TheirPage.followUps(engine, now),
            "closeness" to TheirPage.closeness(engine),
            "together" to TheirPage.yoursTogether(engine),
            "big" to TheirPage.bigChanges(engine),
            "who" to TheirPage.whoTheyAre(engine),
            "describe" to TheirPage.describeChange(engine),
            "pictures" to TheirPage.pictures(engine),
            "profile" to TheirPage.profile(engine),
            "text" to TheirPage.howTheyText(engine),
            "feelings" to TheirPage.feelings(engine, now),
            "history" to TheirPage.history(engine, now),
        )
    }
    fun row(key: String) = rows[key].orEmpty()

    // Round 4, A-D1 (D18): the page's scroll position returns with it after a child editor or rotation.
    val scroll = rememberScrollState(initial = initialScroll)
    LaunchedEffect(scroll.value) { onScroll(scroll.value) }
    Column(Modifier.fillMaxSize()) {
        TopBar(engine.name(card), onBack = onBack)
        Column(Modifier.weight(1f).verticalScroll(scroll).padding(bottom = 40.dp)) {
            Top(app, avatarPath, card.profileText, status, rightNow, onOpen)
            Waiting(bigWaiting, friction, ready, engine, onOpen)
            Rows(::row, onOpen)
        }
    }
}

@Composable
private fun Top(app: CompanionApp, avatarPath: String?, profileText: String, status: String, rightNow: String,
                onOpen: (PageTarget) -> Unit) {
    val card = app.engine.character()
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(top = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (avatarPath != null) {
            key(avatarPath) {
                val bitmap by produceState<android.graphics.Bitmap?>(null, avatarPath) {
                    value = Images.local(avatarPath, 192, app)
                }
                bitmap?.let {
                    Image(it.asImageBitmap(), contentDescription = "Their pictures", contentScale = ContentScale.Crop,
                        modifier = Modifier.size(88.dp).clip(CircleShape).clickable { onOpen(PageTarget.PICTURES) })
                }
            }
        }
        Column(Modifier.weight(1f).padding(start = 12.dp)) {
            Text(app.engine.name(card), style = MaterialTheme.typography.headlineSmall)
            if (status.isNotBlank()) {
                Text(status, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Text("Right now: $rightNow", style = MaterialTheme.typography.bodyMedium)
        }
    }
    if (profileText.isNotBlank()) {
        Text(
            "\u201c" + profileSnippet(profileText) + "\u201d",
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(vertical = 8.dp)
                .clickable { onOpen(PageTarget.PROFILE) },
        )
    }
}

private fun profileSnippet(text: String, max: Int = 180): String {
    val clean = text.replace(Regex("\\s+"), " ").trim()
    if (clean.length <= max) return clean
    val cut = clean.take(max)
    val boundary = cut.lastIndexOf(' ')
    val trimmed = if (boundary > 0) cut.substring(0, boundary) else cut
    return trimmed.trimEnd() + "…"
}

@Composable
private fun Waiting(bigWaiting: Int, friction: String?, ready: Boolean, engine: com.companionapp.core.CompanionEngine,
                    onOpen: (PageTarget) -> Unit) {
    val scope = rememberCoroutineScope()
    val messages = LocalBottomMessages.current
    if (bigWaiting > 0) {
        Card(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp).clickable { onOpen(PageTarget.BIG_CHANGES) }) {
            Text(if (bigWaiting == 1) "1 change is waiting for you" else "$bigWaiting changes are waiting for you",
                modifier = Modifier.padding(12.dp))
        }
    }
    if (friction != null) {
        Card(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp)) {
            Column(Modifier.padding(12.dp)) {
                Text("Active hurt: $friction")
                TextButton(onClick = {
                    scope.launch(Dispatchers.IO) {
                        val prev = engine.life.records.friction()
                        engine.life.records.saveFriction(null)
                        engine.feelings.clearEmotion(Emotion.HURT)
                        withContext(Dispatchers.Main) {
                            messages.show("Active hurt cleared", "Undo") {
                                scope.launch(Dispatchers.IO) { engine.life.records.saveFriction(prev) }
                            }
                        }
                    }
                }) { Text("Clear") }
            }
        }
    }
    if (ready) {
        Card(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp).clickable { onOpen(PageTarget.CHECK) }) {
            Text("A change is ready to apply", modifier = Modifier.padding(12.dp))
        }
    }
}

@Composable
private fun Rows(row: (String) -> String, onOpen: (PageTarget) -> Unit) {
    Column(Modifier.padding(horizontal = 16.dp)) {
        // Round 4, A1: their page always shows Edit details, opening the shared editor directly.
        SummaryRow("Edit details", "Basics, week, looks, personality and tags, values, interests, life so far, home, family, friends, routine and how they text",
            onClick = { onOpen(PageTarget.WHO) })
        Section("Their life")
        SummaryRow("Today", row("today"), onClick = { onOpen(PageTarget.TODAY) })
        SummaryRow("Routine and hours", row("routine"), onClick = { onOpen(PageTarget.ROUTINE_HOURS) })
        SummaryRow("People", row("people"), onClick = { onOpen(PageTarget.PEOPLE) })
        SummaryRow("Places and trips", row("places"), onClick = { onOpen(PageTarget.PLACES) })
        SummaryRow("Interests", row("interests"), onClick = { onOpen(PageTarget.INTERESTS) })
        SummaryRow("Storylines", row("storylines"), onClick = { onOpen(PageTarget.STORYLINES) })
        SummaryRow("Formative events", row("past"), onClick = { onOpen(PageTarget.THEIR_PAST) })
        SummaryRow("Diary", row("diary"), onClick = { onOpen(PageTarget.DIARY) })
        SummaryRow("Seasons and holidays", row("seasons"), onClick = { onOpen(PageTarget.SEASONS) })

        Section("You two")
        SummaryRow("What they remember", row("memories"), onClick = { onOpen(PageTarget.MEMORY) })
        SummaryRow("Things to follow up", row("followups"), onClick = { onOpen(PageTarget.FOLLOW_UPS) })
        SummaryRow("Relationship over time", row("bond"), onClick = { onOpen(PageTarget.BOND) })
        SummaryRow("Closeness", row("closeness"), onClick = { onOpen(PageTarget.CLOSENESS) })
        SummaryRow("Yours together", row("together"), onClick = { onOpen(PageTarget.YOURS_TOGETHER) })
        SummaryRow("Big changes", row("big"), onClick = { onOpen(PageTarget.BIG_CHANGES) })

        Section("Tune & review")
        SummaryRow("Edit with AI", row("describe"), onClick = { onOpen(PageTarget.DESCRIBE_CHANGE) })
        SummaryRow("Pictures", row("pictures"), onClick = { onOpen(PageTarget.PICTURES) })
        SummaryRow("Shareable summary", row("profile"), onClick = { onOpen(PageTarget.PROFILE) })
        SummaryRow("How they text", row("text"), onClick = { onOpen(PageTarget.HOW_THEY_TEXT) })
        SummaryRow("Feelings", row("feelings"), onClick = { onOpen(PageTarget.FEELINGS) })
        SummaryRow("Try a message", "See how they'd answer, without sending", onClick = { onOpen(PageTarget.TRY_MESSAGE) })
        SummaryRow("History", row("history"), onClick = { onOpen(PageTarget.HISTORY) })
    }
}
