package com.companionapp.ui

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.result.PickVisualMediaRequest
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.heightIn
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.runtime.produceState
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import com.companionapp.Images
import com.companionapp.core.LinkPreview
import com.companionapp.core.LinkPreviewer
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Settings
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.companionapp.CompanionApp
import com.companionapp.core.savePictureAgain
import com.companionapp.ExchangeScheduler
import com.companionapp.core.Availability
import com.companionapp.core.ChatDraft
import com.companionapp.core.ChatHistory
import com.companionapp.core.ChatText
import com.companionapp.core.ComposerState
import com.companionapp.core.DraftQuote
import com.companionapp.core.DraftSend
import com.companionapp.core.ForgetRequest
import com.companionapp.core.ForgottenDraft
import com.companionapp.core.QuoteText
import com.companionapp.core.Message
import com.companionapp.core.NoticeKind
import com.companionapp.core.Notices
import com.companionapp.core.PictureMoments
import com.companionapp.core.PictureTakes
import com.companionapp.core.ProviderRole
import com.companionapp.core.ProviderServices
import com.companionapp.core.Role
import com.companionapp.core.TheirPage
import com.companionapp.core.canTryAgain
import com.companionapp.core.draftQuote
import com.companionapp.core.sendDraft
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import java.text.SimpleDateFormat
import java.time.LocalDate
import java.util.Date
import java.util.Locale

/** One row of the chat list: a message, a date divider, or the Unread messages divider. */
private sealed interface ChatRow {
    data class Msg(val m: Message) : ChatRow
    data class Day(val date: LocalDate, val label: String) : ChatRow
    object Unread : ChatRow
}

private val hhmm = SimpleDateFormat("HH:mm", Locale.getDefault())
private val dayMonth = SimpleDateFormat("EEE d MMM", Locale.getDefault())

/** Where the list stands: the lowest message showing and how far it is scrolled, or no message at the very bottom. */
private data class ReadingPlace(val messageId: Long?, val offset: Int)

/** Set once the one-time "Tap their name" hint under the header has been dismissed (A1). */
const val KEY_WAY_BACK = "chat.way_back_seen"

@Composable
fun ChatScreen(app: CompanionApp, onTheirPage: () -> Unit, onSettings: () -> Unit, onPhone: () -> Unit,
               onWhy: (Long) -> Unit, onCap: () -> Unit = onSettings, onConnect: () -> Unit = onSettings, onHelp: () -> Unit = {},
               focusMessage: Long? = null, onPlans: () -> Unit = {}, onForgotten: () -> Unit = {}) {
    val version by app.store.changes.collectAsState()
    var now by remember { mutableLongStateOf(app.clock.now()) }
    // Round 4, A-D1 (D9): one composer owner; a Send consumes its revision once, blank text never submits,
    // and text typed while a send completes is kept as the next revision.
    val generation = remember { app.installationGeneration }
    val owner = remember { com.companionapp.core.LinkState.person(app.store) }
    fun currentOwner() = generation == app.installationGeneration && app.engine.generationIsCurrent() &&
        owner == com.companionapp.core.LinkState.person(app.store)
    val probeQuote = LocalEditorProbe.current?.quote
    val composer = remember {
        val saved = ChatDraft.resume(app.store, generation, app.clock.now())
        ComposerState(if (saved.quotedId == null && probeQuote != null) saved.copy(quotedId = probeQuote) else saved)
    }
    var draft by remember { mutableStateOf(composer.draft()) }
    /** Shows and keeps what the composer holds, through navigation and process death. */
    fun keepDraft() {
        draft = composer.draft()
        app.store.transaction {
            if (currentOwner()) ChatDraft.write(app.store, draft)
        }
    }
    val openUnreadId = remember { app.engine.firstUnreadFromThem(now) }
    val openAt = remember { if (focusMessage == null) draft.openAt(openUnreadId) else null }
    var loaded by remember {
        mutableIntStateOf(openAt?.let { ChatHistory.loadedToShow(app.store, it, ChatHistory.PAGE) } ?: ChatHistory.PAGE)
    }
    val all = remember(version, loaded) { app.store.recentMessages(loaded) }
    val settings = remember(version) { app.settings() }
    val card = remember(version) { app.engine.character() }
    val noService = remember(now / 1_000) { app.roles.problem(com.companionapp.core.ProviderRole.CHAT) }
    val hasKey = noService == null
    val chatProviderName = app.roles.assignment(ProviderRole.CHAT)?.service
        ?.let { ProviderServices.byId(it)?.name ?: it } ?: "your provider"
    val reviewPending = remember(version) { app.engine.reviewPending() }
    val showWayBack = remember(version, card.name) { card.name.isNotBlank() && app.store.get(KEY_WAY_BACK) == null }
    // A message held for deletion is hidden while its five seconds run.
    val pendingDeleteId = app.engine.pendingDelete()?.first
    val visible = all.filter { it.visibleAt(now) && it.id != pendingDeleteId }
    val typing = all.any { it.role == Role.COMPANION && it.deliverAt > now && it.deliverAt - it.typingMs <= now }
    val stateBucket = now / 15_000
    val avatarPath = remember(stateBucket, version) {
        runCatching { app.engine.companionImages.current(now)?.path }.getOrNull()
    }
    val state = remember(stateBucket, version) { app.engine.liveState(now) }
    val lifeStatus = remember(stateBucket, version) { runCatching { app.engine.life.statusLine(now) }.getOrDefault(state.activity) }
    val lastUserId = visible.lastOrNull { it.role == Role.USER }?.id
    val scope = rememberCoroutineScope()
    var photoError by remember { mutableStateOf<String?>(null) }
    val listState = rememberLazyListState()
    // "More than a screen from the bottom" with the list laid out newest-first (reverseLayout).
    val far by remember { derivedStateOf { listState.firstVisibleItemIndex > listState.layoutInfo.visibleItemsInfo.size.coerceAtLeast(1) } }
    var unseen by remember { mutableIntStateOf(0) }
    var firstUnseenId by remember { mutableStateOf<Long?>(null) }
    var lastNewest by remember { mutableStateOf<Long?>(null) }
    val newestId = visible.lastOrNull()?.id
    // Get reply now: acknowledged at once, latched against a second tap, and shown as progress until a reply
    // or a recoverable error lands. Simulated waiting (a future due time) reads differently from generating.
    var forcedAt by remember { mutableStateOf<Long?>(null) }
    var sawReplying by remember { mutableStateOf(false) }
    val replying = app.engine.replying()
    val dueNow = app.engine.dueAt()
    // Progress is derived from durable engine state too (pending turn / forced turn), not only from catching
    // `replying` in a recomposition, so a fast finish or cancellation can never leave the latch stuck (F-18).
    val stateTick = now / 200
    val turnInProgress = remember(version, stateTick) { app.engine.turnInProgress() }
    val forcedWaiting = remember(version, stateTick) { app.engine.forcedWaitingNow(now) }
    val gettingReply = replying || turnInProgress || forcedWaiting
    val fastTick = typing || gettingReply || forcedAt != null || (dueNow != null && dueNow - now <= 20_000L)
    LaunchedEffect(fastTick) {
        while (true) {
            now = app.clock.now()
            delay(if (fastTick) 400L else 15_000L)
        }
    }
    LaunchedEffect(replying) { if (replying) sawReplying = true }
    LaunchedEffect(version, now, replying) {
        if (forcedAt != null && !gettingReply) {
            forcedAt = null
            sawReplying = false
        }
    }
    val showProgress = gettingReply || forcedAt != null
    val status = when {
        typing -> "typing…"
        showProgress -> "getting their reply…"
        dueNow != null && dueNow > now -> "reply around " + hhmm.format(Date(dueNow))
        state.availability == Availability.IN_CONVERSATION -> "online"
        else -> lifeStatus
    }
    // Date dividers (Today, Yesterday, then the date) and, opening with unread messages, the Unread divider above the first one.
    val today = remember(now / 60_000) { app.engine.life.dateOf(now) }
    val rows = remember(version, loaded, pendingDeleteId, openUnreadId, today, visible.size) {
        buildList {
            var day: LocalDate? = null
            var unreadPlaced = false
            visible.forEach { m ->
                val d = app.engine.life.dateOf(if (m.role == Role.COMPANION) m.deliverAt else m.createdAt)
                if (d != day) {
                    add(ChatRow.Day(d, ChatText.dayDivider(d, today)))
                    day = d
                }
                if (!unreadPlaced && openUnreadId != null && m.id == openUnreadId) {
                    add(ChatRow.Unread)
                    unreadPlaced = true
                }
                add(ChatRow.Msg(m))
            }
        }
    }
    val unreadIndex = remember(rows) { rows.reversed().indexOfFirst { it is ChatRow.Unread } }
    var firstRun by remember { mutableStateOf(true) }
    var placed by remember { mutableStateOf(false) }
    LaunchedEffect(newestId, typing) {
        if (newestId == null) return@LaunchedEffect
        val prev = lastNewest
        if (newestId != prev) {
            val added = if (prev == null) 0 else visible.count { it.id > prev }
            lastNewest = newestId
            if (far) {
                if (added > 0 && firstUnseenId == null) firstUnseenId = visible.firstOrNull { it.id > (prev ?: 0L) }?.id
                unseen += added
            } else {
                unseen = 0
                firstUnseenId = null
            }
        }
        if (firstRun) {
            firstRun = false
            // Opening with unread messages or a kept place starts there, not at the bottom.
            if (unreadIndex > 0 || openAt != null || focusMessage != null) return@LaunchedEffect
        }
        if (!far) listState.animateScrollToItem(0)
    }
    // Once the person is back within a screen of the bottom, there is nothing new to announce.
    LaunchedEffect(far) { if (!far && placed) { unseen = 0; firstUnseenId = null } }
    fun rowIndex(id: Long): Int {
        val index = rows.asReversed().indexOfFirst { it is ChatRow.Msg && it.m.id == id }
        return if (index >= 0 && typing) index + 1 else index
    }
    fun place(): ReadingPlace {
        val first = listState.layoutInfo.visibleItemsInfo.firstOrNull { (it.key as? String)?.startsWith("m-") == true }
        val atBottom = listState.firstVisibleItemIndex == 0 && listState.firstVisibleItemScrollOffset == 0
        if (first == null || atBottom) return ReadingPlace(null, 0)
        return ReadingPlace((first.key as String).removePrefix("m-").toLong(),
            if (first.index == listState.firstVisibleItemIndex) listState.firstVisibleItemScrollOffset else 0)
    }
    LaunchedEffect(Unit) {
        val kept = openAt?.takeIf { it != openUnreadId }?.let(::rowIndex) ?: -1
        if (kept >= 0) listState.scrollToItem(kept, draft.anchorOffset)
        else if (unreadIndex > 0 && focusMessage == null) listState.scrollToItem(unreadIndex)
        // Back at a kept place with unread messages below it: say so.
        if (kept >= 0) ChatText.newBelow(visible, openUnreadId).let { (count, first) ->
            if (count > 0) { unseen = count; firstUnseenId = first }
        }
        placed = true
    }
    // The reading position is kept each time the list comes to rest, once it has opened where it should.
    LaunchedEffect(placed, listState.isScrollInProgress) {
        if (!placed || listState.isScrollInProgress) return@LaunchedEffect
        val at = place()
        composer.readingAt(at.messageId, at.offset)
        keepDraft()
    }
    // With the chat in front of them and near the bottom, their messages count as read.
    LaunchedEffect(version, far, visible.size) {
        if (far) return@LaunchedEffect
        val fresh = app.store.recentMessages(400)
            .filter { it.visibleAt(app.clock.now()) && it.role == Role.COMPANION && it.seenAt == null }
            .map { it.id }
        if (fresh.isNotEmpty()) app.engine.markSeenByUser(fresh)
    }
    val pickPhoto = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) scope.launch {
            runCatching { Images.save(app, uri) }
                .onSuccess { path -> composer.attachPhoto(path); keepDraft(); photoError = null }
                .onFailure { photoError = "Couldn't open that photo: ${it.message}" }
        }
    }
    val quote = remember(draft.quotedId, draft.quotedRevision, version, pendingDeleteId) {
        app.engine.draftQuote(draft.quotedId, draft.quotedRevision)
    }
    // After Choose another message, the next bubble tapped becomes the one being replied to.
    var choosingQuote by remember { mutableStateOf(false) }
    fun replyTo(m: Message?) {
        composer.quote(m)
        choosingQuote = false
        keepDraft()
    }
    val photoMissing = remember(draft.photoPath) { draft.photoPath?.let { Images.fileInDir(app, it) == null } ?: false }
    var acting by remember { mutableStateOf<Message?>(null) }
    var editing by remember { mutableStateOf<Message?>(null) }
    var retrying by remember { mutableStateOf<Message?>(null) }
    var showingOriginal by remember { mutableStateOf<Message?>(null) }
    var flashId by remember { mutableStateOf<Long?>(null) }
    // The failed-reply notice whose Try again is running, so it can't be tapped twice.
    var tryingNotice by remember { mutableStateOf<Long?>(null) }
    fun tryAgain(m: Message) {
        if (tryingNotice != null) return
        tryingNotice = m.id
        scope.launch {
            try {
                // The same exchange runs again; the engine keeps its retry marker, so nothing double-counts.
                app.scope.async(Dispatchers.Default) { ExchangeScheduler.runAgain(app) }.await()
            } finally {
                tryingNotice = null
            }
        }
    }
    // Double-tap for a heart: the same path as picking ❤️ in the sheet, so a second quick double-tap undoes it
    // and cancels the reaction's reply. Crisis and reaction bubbles don't take one.
    fun heart(m: Message) {
        if (crisisMessage(app, m) || m.kind == Message.KIND_REACTION || m.kind == Message.KIND_PICTURE) return
        val existing = app.engine.reactions.on(m.id, now).firstOrNull { it.role == "user" }?.emoji
        app.engine.reactAsUser(m.id, if (existing == "❤️") null else "❤️")
        app.engine.dueAt()?.let { app.scheduler.schedule(it) }
    }
    // While the Retry sheet is open, the bubbles it will remove are outlined behind it.
    val retryOutline = remember(retrying?.id, version) {
        retrying?.let { target -> app.engine.retryPlan(target.id)?.map { it.id }?.toSet() }.orEmpty()
    }
    val messages = LocalBottomMessages.current
    val clipboard = LocalClipboardManager.current
    LaunchedEffect(flashId) {
        if (flashId != null) {
            delay(1_200)
            flashId = null
        }
    }
    // Where they were reading before a quote took them to its original; Back returns there.
    var returnTo by remember { mutableStateOf<ReadingPlace?>(null) }
    var jumpTo by remember { mutableStateOf<Long?>(null) }
    fun jumpToMessage(id: Long) {
        val need = ChatHistory.loadedToShow(app.store, id, loaded).takeIf { id != pendingDeleteId }
        if (need != null) {
            loaded = need
            jumpTo = id
        } else {
            messages.show(if (app.store.message(id) != null) "That message was deleted." else "That message isn't here anymore.")
        }
    }
    LaunchedEffect(jumpTo) {
        val id = jumpTo ?: return@LaunchedEffect
        val from = place()
        val index = rowIndex(id)
        try {
            if (index >= 0) {
                listState.animateScrollToItem(index)
                flashId = id
                if (id != focusMessage) returnTo = from
            }
        } finally {
            // A touch can stop the scroll; the next tap on the same quote still has to work.
            jumpTo = null
        }
    }
    LaunchedEffect(returnTo) {
        val from = returnTo ?: return@LaunchedEffect
        // Once they have scrolled back by themselves, Back means leaving again.
        snapshotFlow {
            if (from.messageId == null) listState.firstVisibleItemIndex == 0
            else listState.layoutInfo.visibleItemsInfo.any { it.key == "m-${from.messageId}" }
        }.first { it }
        returnTo = null
    }
    BackHandler(enabled = returnTo != null) {
        val from = returnTo
        returnTo = null
        if (from != null) scope.launch {
            listState.scrollToItem((from.messageId?.let(::rowIndex) ?: 0).coerceAtLeast(0), from.offset)
            composer.readingAt(from.messageId, from.offset)
            keepDraft()
        }
    }
    // A message opened from elsewhere (a memory's Where it came from): straight to it, flashed like a quote tap.
    LaunchedEffect(focusMessage) { if (focusMessage != null) jumpToMessage(focusMessage) }

    var forgetAsked by remember { mutableStateOf<ForgetRequest?>(null) }
    var saysForgotten by remember { mutableStateOf(false) }
    fun choosePhoto() = pickPhoto.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
    fun send(checked: Boolean = false) {
        if (!currentOwner()) return
        // Decided on the phone: a request to forget opens the preview, and a forgotten detail isn't sent by accident.
        if (!checked) {
            forgetAsked = ForgetRequest.find(draft.text, app.store.memories())
            if (forgetAsked != null) return
        }
        if (ForgottenDraft.states(app.store, draft.text)) {
            saysForgotten = true
            return
        }
        if (!hasKey) {
            // No usable key: the message stays an unsent local draft, never sent or charged.
            onConnect()
            return
        }
        when (val sent = app.engine.sendDraft(composer) { Images.fileInDir(app, it) != null }) {
            is DraftSend.Sent -> {
                returnTo = null
                app.scheduler.schedule(sent.dueAt)
            }
            DraftSend.QuoteGone -> messages.show("Choose another message to reply to, or send without the quote.")
            DraftSend.PhotoMissing -> messages.show("That photo isn't on the phone any more. Choose it again, or remove it.")
            is DraftSend.NotSaved -> messages.show("Your message couldn't be saved, so it hasn't gone out. It's still here to send.")
            DraftSend.Nothing -> Unit
        }
        draft = composer.draft()
    }

    val needsSetup = remember(version, stateBucket) {
        settings.outreach && app.store.get(KEY_PHONE_SETUP_DONE) == null &&
            app.store.get(KEY_PHONE_NOT_NOW) == null && !phoneReady(app)
    }
    // The waiting dot on their picture (F2 step 4): something waits and their page hasn't been opened since.
    var waitingDot by remember { mutableStateOf(false) }
    LaunchedEffect(version, stateBucket) { waitingDot = TheirPage.showsWaitingDot(app.engine, now, needsSetup) }

    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            // The picture, name and status line are one tap target that opens their page (step 19).
            Row(
                Modifier.weight(1f).clickable {
                    // Opening their page clears the waiting dot, whatever is waiting.
                    TheirPage.markWaitingSeen(app.engine, app.clock.now(), needsSetup)
                    waitingDot = false
                    onTheirPage()
                }.padding(vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(Modifier.padding(end = 8.dp)) {
                    if (avatarPath != null) {
                        key(avatarPath) {
                            val bitmap by produceState<android.graphics.Bitmap?>(null, avatarPath) {
                                value = Images.local(avatarPath, 128, app)
                            }
                            bitmap?.let {
                                Image(it.asImageBitmap(), contentDescription = "Open their page", contentScale = ContentScale.Crop,
                                    modifier = Modifier.size(36.dp).clip(CircleShape))
                            }
                        }
                    }
                    if (waitingDot) {
                        Box(Modifier.align(Alignment.TopEnd).size(10.dp).clip(CircleShape)
                            .background(MaterialTheme.colorScheme.error))
                    }
                }
                Column(Modifier.weight(1f)) {
                    Text(app.engine.name(card), style = MaterialTheme.typography.titleLarge)
                    Text(status, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            TextButton(onClick = onHelp) { Text("Help") }
            IconButton(onClick = onSettings) {
                Icon(Icons.Default.Settings, contentDescription = "Settings")
            }
        }
        HorizontalDivider()
        // Round 4, A1: a restored database's unresolved work is offered here; nothing replays by itself.
        if (reviewPending) {
            Card(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp)) {
                Column(Modifier.padding(8.dp)) {
                    Text("Review pending message", style = MaterialTheme.typography.titleSmall)
                    Note("A message in this restored chat was waiting for a reply. Nothing is sent unless you choose.")
                    Row {
                        TextButton(onClick = {
                            app.engine.retryPendingReview()?.let { app.scheduler.schedule(it) }
                        }) { Text("Retry") }
                        TextButton(onClick = { app.engine.discardPendingReview() }) { Text("Discard") }
                    }
                }
            }
        }
        // Round 4, A1: shown once under the chat header; their page is always the way back to editing.
        if (showWayBack) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("Tap ${card.name}'s name to add or change details.", style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.weight(1f).clickable { app.store.put(KEY_WAY_BACK, "1") })
                TextButton(onClick = { app.store.put(KEY_WAY_BACK, "1") }) { Text("Close") }
            }
            HorizontalDivider()
        }
        // Round 4, A1: a missing key only means Connect; the chat and typing stay local until then.
        if (!hasKey) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("$noService. You can type here and your message is kept until then.",
                    style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
                TextButton(onClick = onConnect) { Text("Connect") }
            }
            HorizontalDivider()
        }
        // The hard stop notice (round 2, step B6): a slim card under the header until he turns pictures back on.
        val imageStop = remember(version) { app.engine.imageMaker.stop() }
        if (imageStop != null) {
            Card(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp)) {
                Row(Modifier.padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(app.engine.imageMaker.stopNotice(imageStop) ?: "",
                        style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
                    TextButton(onClick = { app.engine.imageMaker.resume() }) { Text("Turn back on") }
                }
            }
        }
        if (needsSetup) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("So they can text you first on time, the phone needs a one-time setup.",
                    style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
                TextButton(onClick = onPhone) { Text("Set up") }
                TextButton(onClick = { app.store.put(KEY_PHONE_NOT_NOW, "1") }) { Text("Not now") }
            }
            HorizontalDivider()
        }
        Box(Modifier.weight(1f).fillMaxWidth()) {
            // The chat opens empty on a new companion: their picture, their name, and one line. The keyboard stays closed.
            if (visible.isEmpty() && !typing) {
                Column(Modifier.fillMaxSize().padding(24.dp), verticalArrangement = Arrangement.Center,
                    horizontalAlignment = Alignment.CenterHorizontally) {
                    if (avatarPath != null) {
                        key(avatarPath) {
                            val bitmap by produceState<android.graphics.Bitmap?>(null, avatarPath) {
                                value = Images.local(avatarPath, 256, app)
                            }
                            bitmap?.let {
                                Image(it.asImageBitmap(), contentDescription = app.engine.name(card), contentScale = ContentScale.Crop,
                                    modifier = Modifier.size(96.dp).clip(CircleShape))
                            }
                        }
                    }
                    Text(app.engine.name(card), style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(top = 12.dp))
                    Text("Say hi. They'll answer in their own time.", style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center,
                        modifier = Modifier.padding(top = 4.dp))
                }
            }
            LazyColumn(
                state = listState,
                modifier = Modifier.fillMaxSize().padding(horizontal = 10.dp),
                reverseLayout = true,
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                if (typing) item(key = "typing") { TypingBubble() }
                items(rows.reversed(), key = { row ->
                    when (row) {
                        is ChatRow.Msg -> "m-${row.m.id}"
                        is ChatRow.Day -> "d-${row.date}"
                        ChatRow.Unread -> "unread"
                    }
                }) { row ->
                    when (row) {
                        is ChatRow.Day -> DayDivider(row.label)
                        ChatRow.Unread -> UnreadDivider()
                        is ChatRow.Msg -> {
                            val m = row.m
                            Column {
                                Bubble(app, m, now = now, version = version, flashed = flashId == m.id,
                                    outlined = m.id in retryOutline,
                                    onTap = { if (choosingQuote && quote == DraftQuote.Gone && m.kind != Message.KIND_REACTION) replyTo(m) },
                                    onLongPress = { if (m.kind != Message.KIND_PICTURE || app.engine.pictureMoments.keptPath(m.id.toString()) != null) acting = m },
                                    onShowOriginal = { showingOriginal = m },
                                    onQuoteTap = ::jumpToMessage, onReply = { replyTo(m) }, onDoubleTap = { heart(m) },
                                    tryingNotice = tryingNotice == m.id, onTryAgain = { tryAgain(m) }, onChangeCap = onCap,
                                    autoLoadLinks = settings.linkPreviews)
                                if (m.role == Role.USER) ReminderUnderMessage(app, m.id, version, onPlans)
                                if (m.id == lastUserId && settings.readReceipts && m.seenAt != null && m.seenAt!! <= now) {
                                    Text("Seen ${hhmm.format(Date(m.seenAt!!))}", style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.fillMaxWidth().padding(end = 4.dp), textAlign = TextAlign.End)
                                }
                            }
                        }
                    }
                }
            }
            val due = app.engine.dueAt()
            if (due != null && due > now && !typing && !gettingReply && forcedAt == null) {
                AssistChip(
                    onClick = {
                        if (forcedAt == null) {
                            forcedAt = now
                            app.engine.replyNow()?.let { app.scheduler.schedule(it) }
                        }
                    },
                    label = { Text(if (state.availability == Availability.ASLEEP) "Wake them" else "Get reply now") },
                    modifier = Modifier.align(Alignment.BottomStart).padding(8.dp),
                )
            } else if (showProgress) {
                Row(Modifier.align(Alignment.BottomStart).padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(Modifier.size(14.dp), strokeWidth = 2.dp)
                    Text("getting their reply…", style = MaterialTheme.typography.labelMedium,
                        modifier = Modifier.padding(start = 6.dp))
                }
            }
            if (far || unseen > 0) {
                Surface(
                    shape = RoundedCornerShape(50),
                    tonalElevation = 4.dp,
                    modifier = Modifier.align(Alignment.BottomEnd).padding(8.dp)
                        .clickable {
                            val targetId = firstUnseenId
                            val target = if (targetId != null) rows.reversed().indexOfFirst { it is ChatRow.Msg && it.m.id == targetId } else 0
                            scope.launch { listState.animateScrollToItem(target.coerceAtLeast(0)) }
                            unseen = 0
                            firstUnseenId = null
                        },
                ) {
                    Text(
                        if (unseen > 0) ChatText.newMessages(unseen) else "Latest ↓",
                        style = MaterialTheme.typography.labelLarge,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                    )
                }
            }
        }
        photoError?.let { Note(it) }
        draft.photoPath?.let { path ->
            Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                if (photoMissing) {
                    Text("This photo isn't on the phone any more. Choose it again, or remove it.",
                        style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
                    TextButton(onClick = { choosePhoto() }) { Text("Choose photo") }
                    TextButton(onClick = { composer.attachPhoto(null); keepDraft() }) { Text("Remove") }
                } else {
                    val bmp by produceState<android.graphics.Bitmap?>(null, path) { value = Images.local(path, 240, app) }
                    bmp?.let {
                        Image(it.asImageBitmap(), contentDescription = "Photo to send", contentScale = ContentScale.Crop,
                            modifier = Modifier.size(64.dp).clip(RoundedCornerShape(8.dp)))
                    }
                    Column(Modifier.weight(1f).padding(start = 8.dp)) {
                        Text("Photo ready to send", style = MaterialTheme.typography.bodySmall)
                        Note("Sent to $chatProviderName to describe.")
                    }
                    TextButton(onClick = { composer.attachPhoto(null); keepDraft(); Images.delete(app, path) },
                        modifier = Modifier.semantics { contentDescription = "Remove photo" }) { Text("✕") }
                }
            }
        }
        when (val q = quote) {
            null -> Unit
            is DraftQuote.Here -> {
                val who = if (q.message.role == Role.USER) app.engine.userName(card) else app.engine.name(card)
                val sentAt = if (q.message.role == Role.COMPANION) q.message.deliverAt else q.message.createdAt
                Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("Replying to $who · ${dayMonth.format(Date(sentAt))}" +
                        (if (q.edited) " · Edited" else "") + ": " +
                        QuoteText.preview(card, ChatHistory.quoteText(app.store, q.message.id)).take(140),
                        style = MaterialTheme.typography.bodySmall, maxLines = 2, overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f).clickable { jumpToMessage(q.message.id) })
                    TextButton(onClick = { replyTo(null) },
                        modifier = Modifier.semantics { contentDescription = "Stop replying to this message" }) { Text("✕") }
                }
            }
            DraftQuote.Gone -> Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 2.dp)) {
                Text(if (choosingQuote) "Tap the message you want to reply to."
                    else "The message you were replying to is gone. What you wrote is still here.",
                    style = MaterialTheme.typography.bodySmall)
                Row {
                    if (choosingQuote) TextButton(onClick = { choosingQuote = false }) { Text("Cancel") }
                    else {
                        TextButton(onClick = { choosingQuote = true }) { Text("Choose another message") }
                        TextButton(enabled = draft.text.isNotBlank() || draft.photoPath != null,
                            onClick = { replyTo(null); send() }) { Text("Send without quote") }
                    }
                }
            }
        }
        Row(Modifier.fillMaxWidth().padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = { choosePhoto() }) {
                Text("Photo")
            }
            OutlinedTextField(
                value = draft.text, onValueChange = {
                    composer.type(it)
                    keepDraft()
                },
                placeholder = { Text("Message") },
                modifier = Modifier.weight(1f), maxLines = 5,
            )
            Button(
                enabled = draft.text.isNotBlank() || draft.photoPath != null,
                onClick = { send() },
                modifier = Modifier.padding(start = 6.dp),
            ) { Text("Send") }
        }
    }

    acting?.let { m ->
        val canChange = app.engine.canChangeMessage(m)
        val canDelete = canChange || (m.canDelete && m.visibleAt(now) && m.kind == Message.KIND_PICTURE &&
            app.engine.pictureMoments.keptPath(m.id.toString()) != null)
        MessageSheet(
            app = app,
            m = m,
            now = now,
            onDismiss = { acting = null },
            onReply = if (m.kind == Message.KIND_REACTION) null else ({ replyTo(m); acting = null }),
            onCopy = if (m.kind != Message.KIND_IMAGE && m.text.isNotBlank()) ({
                clipboard.setText(AnnotatedString(m.text))
                messages.show("Copied")
                acting = null
            }) else null,
            onSavePhoto = if (m.kind == Message.KIND_IMAGE ||
                (m.kind == Message.KIND_PICTURE && app.engine.pictureMoments.keptPath(m.id.toString()) != null)) ({
                val path = if (m.kind == Message.KIND_IMAGE) app.engine.imagePath(m.id)
                    else app.engine.pictureMoments.keptPath(m.id.toString())
                val ok = savePhotoToPictures(app, path.orEmpty())
                messages.show(if (ok) "Saved to your photos" else "Couldn't save that photo.")
                acting = null
            }) else null,
            onEdit = if (canChange) ({ editing = m; acting = null }) else null,
            onDelete = if (canDelete) ({
                acting = null
                // Held for about five seconds so Undo leaves the message and its memories as they were.
                val deadline = app.engine.holdDelete(m.id)
                if (deadline > 0) {
                    app.scheduler.scheduleDeleteCommit(deadline)
                    messages.show("Message deleted", "Undo") {
                        if (!app.engine.undoDelete(m.id)) messages.show("The message is already gone.")
                    }
                }
            }) else null,
            onRetry = if (m.role == Role.COMPANION && app.engine.retryPlan(m.id) != null) ({
                retrying = m
                acting = null
            }) else null,
            onWhy = if (m.role == Role.COMPANION) ({ acting = null; onWhy(m.id) }) else null,
            whyLabel = "Why they said this",
        )
    }

    retrying?.let { m ->
        RetrySheet(app, m, version, onDismiss = { retrying = null }, onPlans = onPlans)
    }

    forgetAsked?.let { asked ->
        ForgetSheet(app, asked.memories, asked.kind, onDismiss = { forgetAsked = null },
            onSendAnyway = { forgetAsked = null; send(checked = true) })
    }

    if (saysForgotten) AlertDialog(
        onDismissRequest = { saysForgotten = false },
        title = { Text("This mentions something you asked them to forget") },
        text = { Text("It hasn't been sent. You can change the words, or go to Forgotten on purpose to let them learn it again.") },
        confirmButton = { TextButton(onClick = { saysForgotten = false }) { Text("Change the words") } },
        dismissButton = { TextButton(onClick = { saysForgotten = false; onForgotten() }) { Text("Forgotten on purpose") } },
    )

    editing?.let { m ->
        EditMessageSheet(
            app, m, teachStrength = settings.editsTeachStyle.label,
            onDismiss = { editing = null },
            onSaved = { app.memoryScheduler.schedule() },
        )
    }

    showingOriginal?.let { m ->
        val blocked = remember(m.id, version) { m.originalText?.let { ForgottenDraft.states(app.store, it) } == true }
        AlertDialog(
            onDismissRequest = { showingOriginal = null },
            title = { Text("Original message") },
            text = {
                Column {
                    Text(m.originalText.orEmpty())
                    if (blocked) Text("This original message mentions something you asked them to forget.",
                        color = MaterialTheme.colorScheme.error)
                }
            },
            confirmButton = {
                TextButton(enabled = !blocked, onClick = {
                    m.originalText?.let { original ->
                        scope.launch {
                            if (app.engine.editMessage(m.id, original)) app.memoryScheduler.schedule()
                        }
                    }
                    showingOriginal = null
                }) { Text("Restore original") }
            },
            dismissButton = {
                Row {
                    TextButton(onClick = { showingOriginal = null }) { Text("Close") }
                    if (blocked) TextButton(onClick = { showingOriginal = null; onForgotten() }) { Text("Forgotten on purpose") }
                }
            },
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun Bubble(app: CompanionApp, m: Message, now: Long, version: Long, flashed: Boolean,
                   outlined: Boolean, onTap: () -> Unit, onLongPress: () -> Unit, onShowOriginal: () -> Unit, onQuoteTap: (Long) -> Unit,
                   onReply: () -> Unit, onDoubleTap: () -> Unit, tryingNotice: Boolean = false,
                   onTryAgain: () -> Unit = {}, onChangeCap: () -> Unit = {}, autoLoadLinks: Boolean = false) {
    if (m.role == Role.SYSTEM) {
        if (m.kind == Message.KIND_NOTICE) NoticeLine(app, m, version, tryingNotice, onTryAgain, onChangeCap)
        else Text(m.text, style = MaterialTheme.typography.bodySmall, fontStyle = FontStyle.Italic,
            color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp, horizontal = 24.dp))
        return
    }
    val mine = m.role == Role.USER
    val reaction = m.kind == Message.KIND_REACTION
    val colors = MaterialTheme.colorScheme
    val quoteTarget = remember(m.id, now / 1000, version) { app.engine.reactions.replyTo(m.id) }
    val quote = remember(quoteTarget, now / 1000, version) {
        quoteTarget?.let { id -> QuoteText.preview(app.engine.character(), ChatHistory.quoteText(app.store, id)) }
    }
    val quoteMessage = remember(quoteTarget, version) { quoteTarget?.let { app.store.message(it) } }
    val reactions = remember(m.id, now / 1000, version) { app.engine.reactions.on(m.id, now) }
    // Swipe right to reply: a short slide with a reply arrow behind it, a haptic tick at the threshold, then it springs back.
    val haptic = LocalHapticFeedback.current
    val threshold = with(LocalDensity.current) { 64.dp.toPx() }
    var drag by remember(m.id) { mutableFloatStateOf(0f) }
    val replyNow by rememberUpdatedState(onReply)
    val swipeable = !reaction
    val bubbleShape = RoundedCornerShape(18.dp)
    val background = when {
        reaction -> null
        flashed -> colors.tertiaryContainer
        mine -> colors.primary
        else -> colors.surfaceVariant
    }
    val content = when {
        flashed -> colors.onTertiaryContainer
        mine -> colors.onPrimary
        else -> colors.onSurfaceVariant
    }
    Box(
        Modifier.fillMaxWidth().then(if (swipeable) Modifier.pointerInput(m.id) {
            detectHorizontalDragGestures(
                onDragEnd = {
                    if (drag >= threshold) replyNow()
                    drag = 0f
                },
                onDragCancel = { drag = 0f },
                onHorizontalDrag = { change, amount ->
                    change.consume()
                    val next = (drag + amount).coerceIn(0f, threshold * 1.5f)
                    if (drag < threshold && next >= threshold) haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                    drag = next
                },
            )
        } else Modifier)
    ) {
        if (swipeable && drag > 0f) {
            Text("↪", style = MaterialTheme.typography.titleLarge, color = colors.primary,
                modifier = Modifier.align(Alignment.CenterStart).padding(start = 8.dp)
                    .alpha((drag / threshold).coerceIn(0f, 1f)))
        }
        Column(
            Modifier.fillMaxWidth().graphicsLayer { translationX = drag },
            horizontalAlignment = if (mine) Alignment.End else Alignment.Start,
        ) {
            Box(Modifier.fillMaxWidth(), contentAlignment = if (mine) Alignment.CenterEnd else Alignment.CenterStart) {
                Box(
                    Modifier
                        .widthIn(max = 300.dp)
                        .combinedClickable(onClick = onTap, onLongClick = onLongPress, onDoubleClick = onDoubleTap)
                        .then(if (!reaction) Modifier.semantics {
                            customActions = listOf(
                                CustomAccessibilityAction("Reply") { onReply(); true },
                                CustomAccessibilityAction("Toggle heart") { onDoubleTap(); true },
                            )
                        } else Modifier)
                        .then(if (outlined) Modifier.border(1.dp, colors.primary, bubbleShape) else Modifier)
                        .then(if (background != null) Modifier.background(background, bubbleShape) else Modifier)
                        .padding(horizontal = if (reaction) 4.dp else 12.dp, vertical = if (reaction) 0.dp else 8.dp)
                ) {
                    Column {
                        if (quote != null && quoteTarget != null) {
                            val header = quoteMessage?.let { target ->
                                val who = if (target.role == Role.USER) app.engine.userName(app.engine.character())
                                    else app.engine.name(app.engine.character())
                                val sentAt = if (target.role == Role.COMPANION) target.deliverAt else target.createdAt
                                "Replying to $who · ${dayMonth.format(Date(sentAt))}" +
                                    (if (target.editedAt != null) " · Edited" else "") + ": "
                            }.orEmpty()
                            Text("↪ $header" + quote.take(140), style = MaterialTheme.typography.labelSmall, maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                                color = content.copy(alpha = 0.7f), modifier = Modifier.clickable { onQuoteTap(quoteTarget) })
                        }
                        if (m.kind == Message.KIND_PICTURE) {
                            PictureBubbleContent(app, m, version)
                        }
                        if (m.kind == Message.KIND_IMAGE) {
                            val path = remember(m.id) { app.engine.imagePath(m.id) }
                            val bmp by produceState<android.graphics.Bitmap?>(null, path) {
                                value = path?.let { Images.local(it, context = app) }
                            }
                            bmp?.let {
                                Image(it.asImageBitmap(), contentDescription = "Your photo", contentScale = ContentScale.Fit,
                                    modifier = Modifier.widthIn(max = 260.dp).heightIn(max = 320.dp).clip(RoundedCornerShape(12.dp)))
                            } ?: Text("(photo)", color = content)
                        }
                        if (m.text.isNotBlank() || m.kind != Message.KIND_IMAGE) Text(
                            m.text,
                            color = content,
                            fontSize = if (reaction) 28.sp else 16.sp,
                        )
                        val url = remember(m.id) { if (reaction) null else LinkPreviewer.urlsIn(m.text).firstOrNull() }
                        if (url != null) LinkCard(app, url, mine, autoLoad = autoLoadLinks)
                    }
                }
                if (m.mark != null) {
                    Text(if (m.mark == Message.MARK_JUST_RIGHT) "✓" else "✗",
                        style = MaterialTheme.typography.labelSmall, color = colors.onSurfaceVariant,
                        modifier = Modifier.align(Alignment.BottomEnd))
                }
            }
            if (m.editedAt != null && m.originalText != null) {
                Text("edited", style = MaterialTheme.typography.labelSmall, color = colors.onSurfaceVariant,
                    modifier = Modifier.padding(top = 2.dp).clickable(onClick = onShowOriginal))
            }
            if (reactions.isNotEmpty()) {
                Text(reactions.joinToString("") { it.emoji }, style = MaterialTheme.typography.labelSmall,
                    modifier = Modifier.padding(top = 2.dp)
                        .background(colors.surfaceVariant, RoundedCornerShape(10.dp))
                        .padding(horizontal = 6.dp, vertical = 2.dp))
            }
        }
    }
}

/**
 * A small grey notice line (flow F9). A failed reply reads "Couldn't get a reply." with Try again, and
 * today's cap reads in plain words with Change cap; the technical reason only shows when the line is tapped.
 */
@Composable
private fun NoticeLine(app: CompanionApp, m: Message, version: Long, trying: Boolean, onTryAgain: () -> Unit, onChangeCap: () -> Unit) {
    val kind = Notices.kind(m)
    val detail = Notices.detail(m)
    var open by remember(m.id) { mutableStateOf(false) }
    val canTry = remember(m.id, version) { kind == NoticeKind.FAILED_REPLY && app.engine.canTryAgain(m) }
    var saving by remember(m.id) { mutableStateOf(false) }
    val unsavedPicture = !saving && m.text == PictureMoments.UNSAVED && app.engine.pictureMoments.unsavedChat() != null
    val unavailablePicture = !saving && m.text == PictureMoments.UNSAVED && !unsavedPicture && app.engine.pictureMoments.hasUnavailableChat()
    Column(
        Modifier.fillMaxWidth().padding(vertical = 6.dp, horizontal = 24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            if (unavailablePicture) PictureMoments.UNAVAILABLE else Notices.title(m),
            style = MaterialTheme.typography.bodySmall, fontStyle = FontStyle.Italic,
            color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center,
            modifier = Modifier.clickable(enabled = !unavailablePicture && detail.isNotBlank()) { open = !open },
        )
        if (!unavailablePicture && open && detail.isNotBlank()) {
            Text(detail, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center)
        }
        when {
            unsavedPicture -> TextButton(onClick = {
                saving = true
                app.scope.launch(Dispatchers.Main) {
                    try {
                        // The picture takes this note's place; the note stays if it still can't be written.
                        if (app.engine.savePictureAgain() != null) app.store.updateMessage(m.copy(deletedAt = app.clock.now()))
                    } finally {
                        saving = false
                    }
                }
            }) { Text("Try saving the picture again") }
            canTry -> TextButton(enabled = !trying, onClick = onTryAgain) {
                Text(if (trying) "Trying…" else Notices.TRY_AGAIN)
            }
            kind == NoticeKind.CAP_REACHED -> TextButton(onClick = onChangeCap) { Text(Notices.CHANGE_CAP) }
        }
    }
}

/**
 * A picture they made (round 2, step B8): its takes side by side (about 140dp each) with "Tap one to keep it
 * in their pictures." under two, then just the kept one. A full set keeps nothing and frees both files, leaving
 * the plain note in their place. The caption is drawn by the bubble below, as for any message.
 */
@Composable
private fun PictureBubbleContent(app: CompanionApp, m: Message, version: Long) {
    val messages = LocalBottomMessages.current
    val images = app.engine.companionImages
    val takes = remember(m.id, version) { PictureTakes.load(app.store, m.id.toString()) }
    var keptPath by remember(m.id) { mutableStateOf<String?>(null) }
    var gone by remember(m.id) { mutableStateOf(false) }
    val kept = keptPath ?: if (takes.isEmpty()) app.engine.pictureMoments.keptPath(m.id.toString()) else null
    Column {
        if (kept != null) {
            var unreadable by remember(kept) { mutableStateOf(false) }
            val bmp by produceState<android.graphics.Bitmap?>(null, kept) {
                value = Images.local(kept, 480, app)
                if (value == null) unreadable = true
            }
            val picture = bmp
            if (picture != null) {
                Image(picture.asImageBitmap(), contentDescription = "Their picture", contentScale = ContentScale.Crop,
                    modifier = Modifier.size(140.dp).clip(RoundedCornerShape(12.dp)))
            } else if (unreadable) {
                Note(PictureMoments.REMOVED)
            }
        } else if (gone) {
            Note(PictureMoments.GONE)
        } else if (takes.isNotEmpty()) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                takes.forEachIndexed { index, take ->
                    Column(Modifier.clickable {
                        val result = app.engine.pictureMoments.keep(m.id.toString(), index, images::add)
                        if (result == take.path) {
                            keptPath = take.path
                            messages.show("Kept in their pictures.")
                        } else {
                            gone = true
                            messages.show(result ?: PictureMoments.GONE)
                        }
                    }) {
                        val bmp by produceState<android.graphics.Bitmap?>(null, take.path) { value = Images.local(take.path, 480, app) }
                        bmp?.let {
                            Image(it.asImageBitmap(), contentDescription = "A take", contentScale = ContentScale.Crop,
                                modifier = Modifier.size(140.dp).clip(RoundedCornerShape(12.dp)))
                        }
                    }
                }
            }
            if (takes.size >= 2) Note("Tap one to keep it in their pictures.")
        }
    }
}

@Composable
private fun TypingBubble() {
    var dots by remember { mutableStateOf(1) }
    LaunchedEffect(Unit) { while (true) { delay(350); dots = dots % 3 + 1 } }
    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.CenterStart) {
        Text("•".repeat(dots).padEnd(3, ' '),
            modifier = Modifier.background(MaterialTheme.colorScheme.surfaceVariant, RoundedCornerShape(18.dp))
                .padding(horizontal = 14.dp, vertical = 8.dp),
            color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 18.sp)
    }
}

/** A small preview under a bubble with a link: the site's own title and picture, fetched from the phone. */
@Composable
private fun LinkCard(app: CompanionApp, url: String, mine: Boolean, autoLoad: Boolean) {
    var requested by remember(url) { mutableStateOf(false) }
    val preview by produceState<LinkPreview?>(app.previewer.cached(url), url, autoLoad, requested) {
        if (value == null && (autoLoad || requested)) value = runCatching { app.previewer.preview(url) }.getOrNull()
    }
    val uri = LocalUriHandler.current
    val colors = MaterialTheme.colorScheme
    if (!autoLoad && !requested && preview == null) {
        Column(Modifier.padding(top = 6.dp).widthIn(max = 276.dp)
            .background(if (mine) colors.primaryContainer else colors.surface, RoundedCornerShape(10.dp))
            .clickable { requested = true }.padding(8.dp)) {
            Text(LinkPreviewer.host(url), style = MaterialTheme.typography.labelSmall,
                color = if (mine) colors.onPrimaryContainer else colors.onSurfaceVariant)
            Text("Tap to load preview", style = MaterialTheme.typography.labelSmall,
                color = if (mine) colors.onPrimaryContainer else colors.onSurfaceVariant)
        }
        return
    }
    val p = preview ?: return
    if (!p.ok) return
    val imageUrl = if (p.isImage) p.url else p.image
    val bmp by produceState<android.graphics.Bitmap?>(null, imageUrl, autoLoad, requested) {
        value = if (autoLoad || requested) imageUrl?.let { Images.remote(it) } else null
    }
    val safeUrl = p.url.trim()
    val openable = safeUrl.startsWith("http://", ignoreCase = true) || safeUrl.startsWith("https://", ignoreCase = true)
    Column(Modifier.padding(top = 6.dp).widthIn(max = 276.dp)
        .background(if (mine) colors.primaryContainer else colors.surface, RoundedCornerShape(10.dp))
        .clickable { if (openable) runCatching { uri.openUri(safeUrl) } }.padding(8.dp)) {
        bmp?.let {
            Image(it.asImageBitmap(), contentDescription = null, contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxWidth().heightIn(max = 150.dp).clip(RoundedCornerShape(8.dp)))
        }
        if (!p.isImage && p.title.isNotBlank()) Text(p.title, style = MaterialTheme.typography.titleSmall, maxLines = 2,
            color = if (mine) colors.onPrimaryContainer else colors.onSurface)
        Text(p.site.ifBlank { LinkPreviewer.host(p.url) }, style = MaterialTheme.typography.labelSmall,
            color = if (mine) colors.onPrimaryContainer else colors.onSurfaceVariant)
    }
}

/** Today, Yesterday or the date, between the bubbles of two days. */
@Composable
private fun DayDivider(label: String) {
    Box(Modifier.fillMaxWidth().padding(vertical = 8.dp), contentAlignment = Alignment.Center) {
        Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.background(MaterialTheme.colorScheme.surfaceVariant, RoundedCornerShape(50))
                .padding(horizontal = 10.dp, vertical = 3.dp))
    }
}

/** The thin Unread messages divider above the first message you haven't read. */
@Composable
private fun UnreadDivider() {
    Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        HorizontalDivider(Modifier.weight(1f), color = MaterialTheme.colorScheme.primary)
        Text(ChatText.UNREAD, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.padding(horizontal = 8.dp))
        HorizontalDivider(Modifier.weight(1f), color = MaterialTheme.colorScheme.primary)
    }
}
