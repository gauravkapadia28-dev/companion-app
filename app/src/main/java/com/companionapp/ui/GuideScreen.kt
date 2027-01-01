package com.companionapp.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.companionapp.core.Guide
import com.companionapp.core.GuideContext
import com.companionapp.core.GuideDestination
import com.companionapp.core.GuideTopic

/** The one place guide destinations become routes. */
fun guideRoute(destination: GuideDestination): Route = when (destination) {
    GuideDestination.PROFILE_SEARCH -> Route(Screens.WHO_ARE, text = "profile_search")
    else -> Route(when (destination) {
        GuideDestination.CHAT -> Screens.CHAT
        GuideDestination.THEIR_PAGE -> Screens.THEIR_PAGE
        GuideDestination.SETTINGS -> Screens.SETTINGS
        GuideDestination.CHAT_SETTINGS -> Screens.CHAT_SETTINGS
        GuideDestination.MESSAGES_SETTINGS -> Screens.MESSAGES_SETTINGS
        GuideDestination.PHONE -> Screens.PHONE
        GuideDestination.LOOKING_SETTINGS -> Screens.LOOKING_SETTINGS
        GuideDestination.PICTURE_SETTINGS -> Screens.PICTURE_SETTINGS
        GuideDestination.MODELS -> Screens.MODELS
        GuideDestination.KEYS -> Screens.KEYS
        GuideDestination.RECENT_CALLS -> Screens.RECENT_CALLS
        GuideDestination.REPLY_MODEL -> Screens.REPLY_MODEL
        GuideDestination.DATA -> Screens.DATA
        GuideDestination.SHARE -> Screens.SHARE
        GuideDestination.DEVELOPER -> Screens.DEVELOPER
        GuideDestination.WHO_ARE -> Screens.WHO_ARE
        GuideDestination.PROFILE -> Screens.PROFILE
    GuideDestination.HOW_THEY_TEXT -> Screens.HOW_THEY_TEXT
    GuideDestination.FEELINGS -> Screens.FEELINGS
    GuideDestination.CLOSENESS -> Screens.CLOSENESS
    GuideDestination.PICTURES -> Screens.PICTURES
    GuideDestination.DESCRIBE_CHANGE -> Screens.DESCRIBE_CHANGE
    GuideDestination.TRY_MESSAGE -> Screens.TRY_MESSAGE
    GuideDestination.HISTORY -> Screens.HISTORY
    GuideDestination.MEMORY -> Screens.MEMORY
    GuideDestination.MEMORY_FORGOTTEN -> Screens.MEMORY_FORGOTTEN
    GuideDestination.MEMORY_HOW -> Screens.MEMORY_HOW
    GuideDestination.TODAY -> Screens.TODAY
    GuideDestination.ROUTINE_HOURS -> Screens.ROUTINE_HOURS
    GuideDestination.PEOPLE -> Screens.PEOPLE
    GuideDestination.PLACES -> Screens.PLACES
    GuideDestination.STORYLINES -> Screens.STORYLINES
    GuideDestination.THEIR_PAST -> Screens.THEIR_PAST
    GuideDestination.DIARY -> Screens.DIARY
    GuideDestination.SEASONS -> Screens.SEASONS
    GuideDestination.FOLLOW_UPS -> Screens.FOLLOW_UPS
    GuideDestination.BIG_CHANGES -> Screens.BIG_CHANGES
    GuideDestination.TOGETHER -> Screens.TOGETHER
    GuideDestination.PROFILE_SEARCH -> Screens.WHO_ARE
})
}

/**
 * Help: the bundled guide, searched on the phone. Nothing here sends or changes anything, and a screen
 * opens only when its button is tapped.
 */
@Composable
fun GuideScreen(context: GuideContext, links: Boolean, onBack: () -> Unit, onOpen: (Route) -> Unit,
                onClose: (() -> Unit)? = null) {
    BackHandler(onBack = onBack)
    var query by rememberSaveable { mutableStateOf("") }
    var openId by rememberSaveable { mutableStateOf("") }
    val keysOnly = context == GuideContext.KEYS
    Column(Modifier.fillMaxSize()) {
        TopBar("Help", onBack = onBack, actions = {
            if (onClose != null) TextButton(onClick = onClose) { Text("Close") }
        })
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = 40.dp)) {
            @Composable
            fun topic(t: GuideTopic) {
                val open = keysOnly || openId == t.id
                Card(Modifier.fillMaxWidth().padding(vertical = 4.dp).clickable { openId = if (open) "" else t.id }) {
                    Column(Modifier.padding(12.dp)) {
                        Text(t.question, style = MaterialTheme.typography.titleSmall)
                        if (open) {
                            t.steps.forEachIndexed { i, step -> Text("${i + 1}. $step", modifier = Modifier.padding(top = 6.dp)) }
                            if (links && !keysOnly) t.destinations.forEach { d ->
                                OutlinedButton(onClick = { onOpen(guideRoute(d)) }, modifier = Modifier.padding(top = 8.dp)) {
                                    Text("Open ${d.label}")
                                }
                            }
                        }
                    }
                }
            }
            if (keysOnly) {
                Guide.forContext(context).forEach { topic(it) }
            } else {
                Field("How do I…?", query, { query = it; openId = "" })
                val found = Guide.search(query)
                if (links && query.isNotBlank() && found.size >= 2) {
                    val first = found[0].destinations.firstOrNull()
                    val second = found[1].destinations.firstOrNull()
                    if (first != null && second != null && first != second) {
                        Card(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
                            Column(Modifier.padding(12.dp)) {
                                Text("Two ways to do this:", style = MaterialTheme.typography.titleSmall)
                                listOf(first, second).forEach { dest ->
                                    OutlinedButton(onClick = { onOpen(guideRoute(dest)) }, modifier = Modifier.padding(top = 8.dp)) {
                                        Text("Open ${dest.label}")
                                    }
                                }
                            }
                        }
                    }
                }
                if (found.isNotEmpty()) {
                    found.take(8).forEach { topic(it) }
                } else {
                    if (query.isNotBlank()) Note("The guide doesn't cover that. Here is everything it does cover.")
                    val here = Guide.forContext(context)
                    if (query.isBlank()) {
                        Section("For where you were")
                        here.forEach { topic(it) }
                        Section("Everything else")
                        Guide.topics.filterNot { it in here }.forEach { topic(it) }
                    } else {
                        Guide.topics.forEach { topic(it) }
                    }
                }
            }
        }
    }
}
