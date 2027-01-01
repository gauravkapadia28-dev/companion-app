package com.companionapp.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.SnapshotStateList
import androidx.compose.runtime.toMutableStateList
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import com.companionapp.CompanionApp
import com.companionapp.core.Entry
import com.companionapp.core.GuideContext
import com.companionapp.core.Readiness
import com.companionapp.core.RestoreRecovery

object Screens {
    const val FIRST_RUN = "first_run"
    const val CHAT = "chat"
    const val RECOVERY = "recovery"
    const val RECOVERY_RESTORE = "recovery_restore"
    const val SETTINGS = "settings"
    const val MEMORY = "memory"
    const val MEMORY_ITEM = "memory_item"
    const val MEMORY_SUMMARIES = "memory_summaries"
    const val MEMORY_FORGOTTEN = "memory_forgotten"
    const val MEMORY_HOW = "memory_how"
    const val TODAY = "today"
    const val ROUTINE_HOURS = "routine_hours"
    const val PEOPLE = "people"
    const val PLACES = "places"
    const val INTERESTS = "interests"
    const val BOND = "bond"
    const val VISITS = "visits"
    const val STORYLINES = "storylines"
    const val THEIR_PAST = "their_past"
    const val DIARY = "diary"
    const val SEASONS = "seasons"
    const val FOLLOW_UPS = "follow_ups"
    const val PHONE = "phone"
    const val DESCRIBE_CHANGE = "describe_change"
    const val CHECK = "check_draft"
    const val TRY_MESSAGE = "try_message"
    const val BIG_CHANGES = "big_changes"
    const val TOGETHER = "together"
    const val HISTORY = "history"
    const val DATA = "data"
    const val DEVELOPER = "developer"
    const val SHARE = "share"
    const val CHAT_SETTINGS = "chat_settings"
    const val MESSAGES_SETTINGS = "messages_settings"
    const val LOOKING_SETTINGS = "looking_settings"
    const val MODELS = "models_spending"
    const val REPLY_MODEL = "reply_model"
    const val READ_MODEL = "read_model"
    const val KEYS = "keys"
    const val RECENT_CALLS = "recent_calls"
    const val WHY = "why"
    const val THEIR_PAGE = "their_page"
    const val WHO_ARE = "who_are"
    const val PROFILE = "profile"
    const val HOW_THEY_TEXT = "how_they_text"
    const val FEELINGS = "feelings"
    const val CLOSENESS = "closeness"
    const val PICTURES = "pictures"
    const val PICTURE_SETTINGS = "picture_settings"
    const val POOL_STATUS = "pool_status"
    const val GUIDE = "guide"
}

/** Where a row on their page opens. */
private fun pageRoute(target: PageTarget): Route = when (target) {
    PageTarget.TODAY -> Route(Screens.TODAY)
    PageTarget.ROUTINE_HOURS -> Route(Screens.ROUTINE_HOURS)
    PageTarget.PEOPLE -> Route(Screens.PEOPLE)
    PageTarget.PLACES -> Route(Screens.PLACES)
    PageTarget.INTERESTS -> Route(Screens.INTERESTS)
    PageTarget.BOND -> Route(Screens.BOND)
    PageTarget.STORYLINES -> Route(Screens.STORYLINES)
    PageTarget.THEIR_PAST -> Route(Screens.THEIR_PAST)
    PageTarget.DIARY -> Route(Screens.DIARY)
    PageTarget.SEASONS -> Route(Screens.SEASONS)
    PageTarget.FOLLOW_UPS -> Route(Screens.FOLLOW_UPS)
    PageTarget.MEMORY -> Route(Screens.MEMORY)
    PageTarget.BIG_CHANGES -> Route(Screens.BIG_CHANGES)
    PageTarget.YOURS_TOGETHER -> Route(Screens.TOGETHER)
    PageTarget.DESCRIBE_CHANGE -> Route(Screens.DESCRIBE_CHANGE)
    PageTarget.CHECK -> Route(Screens.CHECK)
    PageTarget.TRY_MESSAGE -> Route(Screens.TRY_MESSAGE)
    PageTarget.HISTORY -> Route(Screens.HISTORY)
    PageTarget.CLOSENESS -> Route(Screens.CLOSENESS)
    PageTarget.WHO -> Route(Screens.WHO_ARE)
    PageTarget.PROFILE -> Route(Screens.PROFILE)
    PageTarget.PICTURES -> Route(Screens.PICTURES)
    PageTarget.HOW_THEY_TEXT -> Route(Screens.HOW_THEY_TEXT)
    PageTarget.FEELINGS -> Route(Screens.FEELINGS)
}

/**
 * Round 4, A-D1 (D18): compact scroll memory per screen, kept at the root so popping an editor or rotating
 * restores the same position. It holds offset ints only, never a card or bundle of draft data.
 */
private class PageScrollMemory {
    val offsets = mutableMapOf<String, Int>()
}

private val LIST_SCREENS = setOf(
    Screens.MEMORY, Screens.TODAY, Screens.MODELS, Screens.PEOPLE,
    Screens.PLACES, Screens.FOLLOW_UPS, Screens.RECENT_CALLS,
)

/** One place on the back stack: a screen, and optionally the message or memory it is about. */
data class Route(val screen: String, val arg: Long? = null, val text: String? = null) {
    fun encode(): String = listOf(screen, arg?.toString().orEmpty(), text?.let(::packText).orEmpty()).joinToString("|")

    companion object {
        fun decode(raw: String): Route {
            val parts = raw.split('|')
            return Route(parts.getOrElse(0) { Screens.CHAT }, parts.getOrNull(1)?.toLongOrNull(),
                parts.getOrNull(2)?.let(::unpackText))
        }

        private fun packText(s: String) = java.util.Base64.getUrlEncoder().withoutPadding().encodeToString(s.toByteArray())
        private fun unpackText(s: String): String? = if (s.isBlank()) null
            else runCatching { String(java.util.Base64.getUrlDecoder().decode(s)) }.getOrNull()
    }
}

@Composable
fun Root(app: CompanionApp) {
    // One readiness result decides the route (A1.1): recovery, unreadable person, chat, draft or welcome.
    var destTick by remember { mutableIntStateOf(0) }
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) destTick++
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    val readiness = remember(destTick) { app.openingReadiness() }
    val destination = remember(destTick) {
        Entry.decideFor(
            app.store,
            hasKey = app.roles.ready(com.companionapp.core.ProviderRole.CHAT),
            restoreMarker = RestoreRecovery.hasPendingRecord(app.recoveryPaths),
            hasStoredCard = app.engine.hasCharacter(),
            cardUnreadable = app.engine.storedCardUnreadable(),
            readiness = readiness,
        )
    }
    val first = when (destination) {
        is Entry.Destination.Recovery, is Entry.Destination.Unreadable -> Route(Screens.RECOVERY)
        is Entry.Destination.Chat -> Route(Screens.CHAT)
        is Entry.Destination.Draft, is Entry.Destination.Welcome -> Route(Screens.FIRST_RUN)
    }
    val personExists = app.engine.hasCharacter() && (readiness.allowsWork || readiness is Readiness.PendingReview)
    val personKey = remember(destTick) { runCatching { if (personExists) app.engine.character().name else "" }.getOrDefault("") }

    // An unsent message is read again from storage for another installation or person, never carried over on screen.
    val draftOwner = remember(destTick, personExists) {
        if (personExists) com.companionapp.core.LinkState.person(app.store) else null
    }
    val meta = "meta:${app.installationGeneration}:${draftOwner ?: personKey}"
    val probeQuote = LocalEditorProbe.current?.quote?.takeIf { first.screen == Screens.CHAT }
    val stack = rememberSaveable(saver = listSaver<SnapshotStateList<Route>, String>(
        save = { list -> listOf(meta) + list.map { it.encode() } },
        restore = { saved ->
            val savedMeta = saved.firstOrNull()?.takeIf { it.startsWith("meta:") }
            val restored = saved.drop(if (savedMeta != null) 1 else 0).map { Route.decode(it) }
            // A remembered route cannot outrule a later recovery result or another person/generation.
            val current = savedMeta == meta
            val sanitized = when {
                !current || restored.isEmpty() -> listOf(first)
                personExists -> restored.map { if (it.screen == Screens.FIRST_RUN) Route(Screens.CHAT) else it }
                restored.any { it.screen !in setOf(Screens.FIRST_RUN, Screens.KEYS, Screens.RECOVERY, Screens.RECOVERY_RESTORE, Screens.GUIDE) } -> listOf(first)
                else -> restored
            }
            sanitized.toMutableStateList()
        },
    )) {
        mutableStateListOf(first).apply {
            if (probeQuote != null) {
                add(Route(Screens.THEIR_PAGE))
                add(Route(Screens.WHO_ARE))
            }
        }
    }
    val scrollMemory = rememberSaveable(saver = listSaver<PageScrollMemory, String>(
        save = { m -> m.offsets.map { "${it.key}|${it.value}" } },
        restore = { saved ->
            PageScrollMemory().apply {
                saved.forEach { item ->
                    val i = item.lastIndexOf('|')
                    if (i > 0) offsets[item.substring(0, i)] = item.substring(i + 1).toIntOrNull() ?: 0
                }
            }
        },
    )) { PageScrollMemory() }
    // Save search and topic state only for the lifetime of this editor stack entry.
    val editors = rememberSaveableStateHolder()
    val listStates = rememberSaveableStateHolder()
    fun editorKey(index: Int) = "$meta:editor:$index"
    fun listKey(index: Int, screen: String) = "$meta:list:$index:$screen"
    fun removeLast() {
        val last = stack.last()
        if (last.screen == Screens.WHO_ARE) editors.removeState(editorKey(stack.lastIndex))
        if (last.screen in LIST_SCREENS) listStates.removeState(listKey(stack.lastIndex, last.screen))
        stack.removeAt(stack.lastIndex)
    }
    val messages = remember { BottomMessages() }
    fun push(route: Route) { stack.add(route) }
    fun pop() { if (stack.size > 1) removeLast() }
    fun reset(route: Route) { while (stack.isNotEmpty()) removeLast(); stack.add(route) }
    // Leaving recovery or first run whenever the readiness result changes (person created, import, retry).
    LaunchedEffect(destination) {
        val currentScreen = stack.last().screen
        val target = when (destination) {
            is Entry.Destination.Recovery, is Entry.Destination.Unreadable -> Screens.RECOVERY
            is Entry.Destination.Chat -> Screens.CHAT
            is Entry.Destination.Draft, is Entry.Destination.Welcome -> Screens.FIRST_RUN
        }
        if (currentScreen == Screens.RECOVERY && target != Screens.RECOVERY) reset(Route(target))
        else if (currentScreen != Screens.RECOVERY && target == Screens.RECOVERY) reset(Route(Screens.RECOVERY))
        else if (currentScreen == Screens.FIRST_RUN && target == Screens.CHAT) reset(Route(Screens.CHAT))
    }
    // After a draft is applied or dropped: back to their page, wherever Check was opened from.
    fun popToPage() {
        val idx = stack.indexOfLast { it.screen == Screens.THEIR_PAGE }
        if (idx >= 0) while (stack.size > idx + 1) removeLast() else pop()
    }
    val current = stack.last()
    val guideState = rememberSaveableStateHolder()
    val focus = LocalFocusManager.current
    fun help(context: GuideContext) {
        if (context != GuideContext.EDITOR) focus.clearFocus()
        guideState.removeState(Screens.GUIDE)
        push(Route(Screens.GUIDE, text = context.name))
    }
    // Help lies over the screen it was opened from, so what is half typed or attached there survives.
    val helpOpen = current.screen == Screens.GUIDE && stack.size > 1
    val shownIndex = stack.lastIndex - if (helpOpen) 1 else 0
    val shown = if (helpOpen) stack[stack.lastIndex - 1] else current
    // Back (the gesture and every screen's arrow) goes up exactly one screen; on the chat it leaves the app.
    BackHandler(enabled = stack.size > 1) { pop() }
    CompositionLocalProvider(LocalBottomMessages provides messages) {
        Surface(color = MaterialTheme.colorScheme.background, modifier = Modifier.fillMaxSize()) {
            Box(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing)) {
                Box(if (helpOpen) Modifier.clearAndSetSemantics {} else Modifier) { when (shown.screen) {
                    Screens.FIRST_RUN -> FirstRunScreen(app,
                        onDone = { destTick++; reset(Route(Screens.CHAT)) },
                        onConnectKeys = { push(Route(Screens.KEYS)) },
                        onHelp = { help(GuideContext.FIRST_RUN) })
                    Screens.RECOVERY -> when (val currentReadiness = app.readiness()) {
                        is Readiness.UnsupportedVersion -> UnsupportedVersionScreen(app, currentReadiness,
                            onRetry = { app.retryStartupRecovery(); destTick++ }, onRestore = { push(Route(Screens.RECOVERY_RESTORE)) })
                        is Readiness.MigrationFailed -> MigrationFailedScreen(app, currentReadiness.reason,
                            onRetry = { app.retryStartupRecovery(); destTick++ }, onRestore = { push(Route(Screens.RECOVERY_RESTORE)) })
                        is Readiness.CorruptCard -> UnreadableCardScreen(app,
                            onRetry = { app.retryStartupRecovery(); destTick++ }, onRestore = { push(Route(Screens.RECOVERY_RESTORE)) })
                        else -> InterruptedRestoreScreen(app,
                            onRetry = { destTick++ }, onRestore = { push(Route(Screens.RECOVERY_RESTORE)) })
                    }
                    Screens.RECOVERY_RESTORE -> IsolatedRestoreScreen(app, onBack = { pop() })
                    Screens.THEIR_PAGE -> TheirPageScreen(app, onBack = { pop() }, onOpen = { target -> push(pageRoute(target)) },
                        initialScroll = scrollMemory.offsets[Screens.THEIR_PAGE] ?: 0,
                        onScroll = { scrollMemory.offsets[Screens.THEIR_PAGE] = it })
                    Screens.WHO_ARE -> editors.SaveableStateProvider(editorKey(shownIndex)) {
                        var whoTopic by rememberSaveable {
                            mutableStateOf(shown.text?.takeIf { it.isNotBlank() && it != "profile_search" }.orEmpty())
                        }
                        WhoTheyAreScreen(app, onBack = { pop() },
                            onCheck = { push(Route(Screens.CHECK)) }, onHistory = { push(Route(Screens.HISTORY)) },
                            onShaping = { push(Route(Screens.THEIR_PAST)) },
                            onHowTheyText = { push(Route(Screens.HOW_THEY_TEXT)) }, onRoutine = { push(Route(Screens.ROUTINE_HOURS)) },
                            initialSearch = shown.text == "profile_search", initialTopic = whoTopic, onTopic = { whoTopic = it },
                            scrollOf = { scrollMemory.offsets["${Screens.WHO_ARE}:$it"] ?: 0 },
                            onScroll = { topic, offset -> scrollMemory.offsets["${Screens.WHO_ARE}:$topic"] = offset },
                            onHelp = { help(GuideContext.EDITOR) },
                            onOpenGuide = { help(GuideContext.EDITOR) },
                            onOpenKeys = { push(Route(Screens.KEYS)) })
                    }
                    Screens.PROFILE -> ProfileScreen(app, onBack = { pop() }, onCheck = { push(Route(Screens.CHECK)) })
                    Screens.HOW_THEY_TEXT -> HowTheyTextScreen(app, onBack = { pop() },
                        onCheck = { push(Route(Screens.CHECK)) }, onHistory = { push(Route(Screens.HISTORY)) },
                        onOpenOutreachSettings = { push(Route(Screens.MESSAGES_SETTINGS)) })
                    Screens.FEELINGS -> FeelingsScreen(app, onBack = { pop() })
                    Screens.CLOSENESS -> ClosenessScreen(app, onBack = { pop() })
                    Screens.PICTURES -> PicturesScreen(app, onBack = { pop() })
                    Screens.DESCRIBE_CHANGE -> DescribeChangeScreen(app, onBack = { pop() },
                        onCheck = { push(Route(Screens.CHECK)) })
                    Screens.CHECK -> CheckDraftScreen(app, onBack = { pop() },
                        onHistory = { push(Route(Screens.HISTORY)) }, onApplied = { popToPage() })
                    Screens.TRY_MESSAGE -> TryMessageScreen(app, onBack = { pop() }, compareInitially = shown.arg == 1L)
                    Screens.BIG_CHANGES -> BigChangesScreen(app, onBack = { pop() })
                    Screens.TOGETHER -> YoursTogetherScreen(app, onBack = { pop() })
                    Screens.HISTORY -> HistoryScreen(app, onBack = { pop() })
                    Screens.SETTINGS -> SettingsScreen(app, onBack = { pop() },
                        onChat = { push(Route(Screens.CHAT_SETTINGS)) },
                        onMessages = { push(Route(Screens.MESSAGES_SETTINGS)) },
                        onLooking = { push(Route(Screens.LOOKING_SETTINGS)) },
                        onPictures = { push(Route(Screens.PICTURE_SETTINGS)) },
                        onModels = { push(Route(Screens.MODELS)) },
                        onData = { push(Route(Screens.DATA)) },
                        onDeveloper = { push(Route(Screens.DEVELOPER)) },
                        onHelp = { help(GuideContext.SETTINGS) })
                    Screens.CHAT_SETTINGS -> ChatSettingsScreen(app, onBack = { pop() })
                    Screens.MESSAGES_SETTINGS -> MessagesStartSettingsScreen(app, onBack = { pop() },
                        onPhone = { push(Route(Screens.PHONE)) })
                    Screens.LOOKING_SETTINGS -> LookingThingsUpScreen(app, onBack = { pop() },
                        onMessage = { id -> reset(Route(Screens.CHAT, arg = id)) })
                    Screens.PICTURE_SETTINGS -> PictureSettingsScreen(app, onBack = { pop() })
                    Screens.MODELS -> listStates.SaveableStateProvider(listKey(shownIndex, Screens.MODELS)) {
                        ModelsSpendingScreen(app, onBack = { pop() },
                            onReplyModel = { push(Route(Screens.REPLY_MODEL)) },
                            onReadModel = { push(Route(Screens.READ_MODEL)) },
                            onTryMessage = { push(Route(Screens.TRY_MESSAGE, arg = 1)) },
                            onKeys = { push(Route(Screens.KEYS)) },
                            onRecentCalls = { push(Route(Screens.RECENT_CALLS)) },
                            onPool = { push(Route(Screens.POOL_STATUS)) },
                            focus = shown.text)
                    }
                    Screens.REPLY_MODEL -> ModelChooserScreen(app, onBack = { pop() }, readModel = false,
                        onTry = { push(Route(Screens.TRY_MESSAGE, arg = 1)) })
                    Screens.READ_MODEL -> ModelChooserScreen(app, onBack = { pop() }, readModel = true, onTry = {})
                    Screens.KEYS -> KeysScreen(app, onBack = { pop() }, onHelp = { help(GuideContext.KEYS) })
                    Screens.RECENT_CALLS -> listStates.SaveableStateProvider(listKey(shownIndex, Screens.RECENT_CALLS)) {
                        RecentCallsScreen(app, onBack = { pop() })
                    }
                    Screens.POOL_STATUS -> PoolStatusScreen(app, onBack = { pop() })
                    Screens.SHARE -> ShareScreen(app, onBack = { pop() })
                    Screens.DATA -> YourDataScreen(app, onBack = { pop() }, onShare = { push(Route(Screens.SHARE)) })
                    Screens.DEVELOPER -> DeveloperScreen(app, onBack = { pop() })
                    Screens.PHONE -> PhoneSetupScreen(app, onBack = { pop() })
                    Screens.MEMORY -> listStates.SaveableStateProvider(listKey(shownIndex, Screens.MEMORY)) {
                        MemoryScreen(app, onBack = { pop() }, focus = shown.text,
                            onOpen = { id -> push(Route(Screens.MEMORY_ITEM, arg = id)) },
                            onSummaries = { push(Route(Screens.MEMORY_SUMMARIES)) },
                            onForgotten = { push(Route(Screens.MEMORY_FORGOTTEN)) },
                            onHow = { push(Route(Screens.MEMORY_HOW)) })
                    }
                    Screens.MEMORY_ITEM -> shown.arg?.let { id ->
                        MemoryItemScreen(app, memoryId = id, onBack = { pop() },
                            onMessage = { msgId -> push(Route(Screens.CHAT, arg = msgId)) })
                    }
                    Screens.MEMORY_SUMMARIES -> MemorySummariesScreen(app, onBack = { pop() },
                        onMessage = { msgId -> push(Route(Screens.CHAT, arg = msgId)) },
                        onMemory = { id -> push(Route(Screens.MEMORY_ITEM, arg = id)) })
                    Screens.MEMORY_FORGOTTEN -> MemoryForgottenScreen(app, onBack = { pop() })
                    Screens.MEMORY_HOW -> HowTheyRememberScreen(app, onBack = { pop() })
                    Screens.TODAY -> listStates.SaveableStateProvider(listKey(shownIndex, Screens.TODAY)) {
                        TodayScreen(app, onBack = { pop() }, onEditVisit = { push(Route(Screens.VISITS)) })
                    }
                    Screens.ROUTINE_HOURS -> RoutineHoursScreen(app, onBack = { pop() }, onVisits = { push(Route(Screens.VISITS)) })
                    Screens.VISITS -> VisitsScreen(app, onBack = { pop() })
                    Screens.INTERESTS -> InterestsScreen(app, onBack = { pop() },
                        onOpenSearchSettings = { push(Route(Screens.LOOKING_SETTINGS)) },
                        onOpenRoutines = { push(Route(Screens.ROUTINE_HOURS)) },
                        onOpenEditDetails = { push(Route(Screens.WHO_ARE, text = Entry.Topic.INTERESTS.name)) })
                    Screens.BOND -> BondScreen(app, onBack = { pop() },
                        onOpenCloseness = { push(Route(Screens.CLOSENESS)) },
                        onOpenMeeting = { push(Route(Screens.WHO_ARE, text = Entry.Topic.RELATIONSHIP.name)) })
                    Screens.PEOPLE -> listStates.SaveableStateProvider(listKey(shownIndex, Screens.PEOPLE)) {
                        PeopleScreen(app, onBack = { pop() })
                    }
                    Screens.PLACES -> listStates.SaveableStateProvider(listKey(shownIndex, Screens.PLACES)) {
                        PlacesScreen(app, onBack = { pop() },
                            onWho = { push(Route(Screens.WHO_ARE, text = Entry.Topic.HOME.name)) })
                    }
                    Screens.STORYLINES -> StorylinesScreen(app, onBack = { pop() })
                    Screens.THEIR_PAST -> TheirPastScreen(app, onBack = { pop() })
                    Screens.DIARY -> DiaryScreen(app, onBack = { pop() })
                    Screens.SEASONS -> SeasonsScreen(app, onBack = { pop() })
                    Screens.FOLLOW_UPS -> listStates.SaveableStateProvider(listKey(shownIndex, Screens.FOLLOW_UPS)) {
                        FollowUpsScreen(app, onBack = { pop() },
                            onMessageSettings = { push(Route(Screens.MESSAGES_SETTINGS)) },
                            onBackgroundSettings = { push(Route(Screens.MESSAGES_SETTINGS)) })
                    }
                    Screens.WHY -> shown.arg?.let { id ->
                        WhyScreen(app, messageId = id, onBack = { pop() },
                            onMemoryItem = { itemId -> push(Route(Screens.MEMORY_ITEM, arg = itemId)) },
                            onMemorySearch = { text -> push(Route(Screens.MEMORY, text = text)) },
                            onMessage = { msgId -> push(Route(Screens.CHAT, arg = msgId)) },
                            onPlans = { push(Route(Screens.FOLLOW_UPS)) },
                            onToday = { push(Route(Screens.TODAY)) })
                    }
                    else -> key(app.installationGeneration, personExists, draftOwner) {
                        ChatScreen(app, onTheirPage = { push(Route(Screens.THEIR_PAGE)) },
                            onSettings = { push(Route(Screens.SETTINGS)) }, onPhone = { push(Route(Screens.PHONE)) },
                            onWhy = { id -> push(Route(Screens.WHY, arg = id)) },
                            onCap = { push(Route(Screens.MODELS, text = "cap")) },
                            onConnect = { push(Route(Screens.KEYS)) },
                            onHelp = { help(GuideContext.CHAT) },
                            focusMessage = shown.arg,
                            onPlans = { push(Route(Screens.FOLLOW_UPS)) },
                            onForgotten = { push(Route(Screens.MEMORY_FORGOTTEN)) })
                    }
                } }
                if (helpOpen) {
                    // A first visit has no companion yet, and key entry gets instructions only: no links there.
                    val context = GuideContext.entries.firstOrNull { it.name == current.text } ?: GuideContext.CHAT
                    // Give guide searches their own input window without clearing an editor selection.
                    Dialog(onDismissRequest = { pop() }, properties = DialogProperties(usePlatformDefaultWidth = false)) {
                        Surface(color = MaterialTheme.colorScheme.background, modifier = Modifier.fillMaxSize()) {
                            guideState.SaveableStateProvider(Screens.GUIDE) {
                                GuideScreen(context, links = personExists && context != GuideContext.KEYS, onBack = { pop() },
                                    onOpen = { route ->
                                        if (route.screen == shown.screen) pop() else push(route)
                                    },
                                    onClose = { pop() })
                            }
                        }
                    }
                }
                BottomMessageHost(messages, Modifier.align(Alignment.BottomCenter))
            }
        }
    }
}
