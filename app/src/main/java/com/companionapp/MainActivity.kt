package com.companionapp

import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import com.companionapp.ui.RestoreBusyScreen
import com.companionapp.ui.Root
import com.companionapp.ui.StartupRecoveryScreen
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            CompanionTheme {
                val app = CompanionApp.instance
                // A restore that can't be verified stops before the store opens: only recovery and Retry show.
                var ready by remember { mutableStateOf(app.initialized) }
                if (app.restoreBusy) RestoreBusyScreen()
                else if (ready) Root(app) else StartupRecoveryScreen(app) { ready = true }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        Notifier.clear(this)
        val app = CompanionApp.instance
        if (app.initialized) app.scope.launch(Dispatchers.IO) {
            if (app.readiness().allowsWork) runCatching { app.engine.evolution.catchUp() }
        }
        OutreachAlarm.opened(CompanionApp.instance)
    }
}

@Composable
fun CompanionTheme(content: @Composable () -> Unit) {
    val dark = isSystemInDarkTheme()
    val context = LocalContext.current
    val scheme = when {
        Build.VERSION.SDK_INT >= 31 && dark -> dynamicDarkColorScheme(context)
        Build.VERSION.SDK_INT >= 31 -> dynamicLightColorScheme(context)
        dark -> darkColorScheme()
        else -> lightColorScheme()
    }
    MaterialTheme(colorScheme = scheme, content = content)
}
