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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import com.companionapp.CompanionApp
import com.companionapp.privatechat.PrivateChatScreen
import com.companionapp.privatechat.PrivateGateScreen
import com.companionapp.privatechat.PrivateVariantsScreen

object Screens {
    const val SETUP = "setup"
    const val CHAT = "chat"
    const val STUDIO = "studio"
    const val SETTINGS = "settings"
    const val MEMORY = "memory"
    const val LIFE = "life"
    const val PHONE = "phone"
    const val GROWING = "growing"
    const val DATA = "data"
    const val TESTING = "testing"
    const val PRIVATE = "private"
}

@Composable
fun Root(app: CompanionApp) {
    val first = when {
        !app.vault.hasKey() -> Screens.SETUP
        !app.engine.hasCharacter() -> Screens.STUDIO
        else -> Screens.CHAT
    }
    var screen by rememberSaveable { mutableStateOf(first) }
    var privateVariant by rememberSaveable { mutableStateOf(0L) }
    var privateGateTick by rememberSaveable { mutableStateOf(0) }
    BackHandler(enabled = screen != Screens.CHAT && app.vault.hasKey() && app.engine.hasCharacter()) {
        screen = Screens.CHAT
    }
    Surface(color = MaterialTheme.colorScheme.background, modifier = Modifier.fillMaxSize()) {
        Box(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing)) {
            when (screen) {
                Screens.SETUP -> SetupScreen(app) {
                    screen = if (app.engine.hasCharacter()) Screens.CHAT else Screens.STUDIO
                }
                Screens.STUDIO -> StudioScreen(app, onDone = { screen = Screens.CHAT }, onGrowing = { screen = Screens.GROWING })
                Screens.GROWING -> GrowingScreen(app, onBack = { screen = Screens.STUDIO })
                Screens.SETTINGS -> SettingsScreen(app, onBack = { screen = Screens.CHAT }, onPhone = { screen = Screens.PHONE },
                    onData = { screen = Screens.DATA }, onTesting = { screen = Screens.TESTING },
                    onPrivate = { screen = Screens.PRIVATE })
                Screens.PRIVATE -> when {
                    app.private.gate().isOpen(app.clock.now()) && privateVariant > 0L ->
                        PrivateChatScreen(app.private, privateVariant, onBack = { privateVariant = 0L })
                    app.private.gate().isOpen(app.clock.now()) ->
                        PrivateVariantsScreen(app.private, onBack = { screen = Screens.SETTINGS },
                            onOpenVariant = { privateVariant = it })
                    else -> key(privateGateTick) { PrivateGateScreen(app.private) { privateGateTick++ } }
                }
                Screens.DATA -> DataScreen(app, onBack = { screen = Screens.SETTINGS })
                Screens.TESTING -> TestingScreen(app, onBack = { screen = Screens.SETTINGS })
                Screens.PHONE -> PhoneSetupScreen(app, onBack = { screen = Screens.CHAT })
                Screens.MEMORY -> MemoryScreen(app, onBack = { screen = Screens.CHAT })
                Screens.LIFE -> LifeScreen(app, onBack = { screen = Screens.CHAT })
                else -> ChatScreen(app, onStudio = { screen = Screens.STUDIO }, onSettings = { screen = Screens.SETTINGS },
                    onMemory = { screen = Screens.MEMORY }, onLife = { screen = Screens.LIFE },
                    onPhone = { screen = Screens.PHONE })
            }
        }
    }
}
