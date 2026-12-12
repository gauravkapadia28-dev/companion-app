package com.companionapp

import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ProcessLifecycleOwner
import com.companionapp.core.Behaviour
import com.companionapp.core.Clock
import com.companionapp.core.CompanionEngine
import com.companionapp.core.DeepSeekWeb
import com.companionapp.core.LinkPreviewer
import com.companionapp.core.OpenRouterClient
import com.companionapp.core.Router
import com.companionapp.core.UserSettings
import com.companionapp.core.lenientJson
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.Dispatchers

class CompanionApp : Application() {
    lateinit var store: SqliteStore
    lateinit var vault: KeyVault
    /** The separate DeepSeek key for web search, if you added one. */
    lateinit var webVault: KeyVault
    lateinit var previewer: LinkPreviewer
    lateinit var engine: CompanionEngine
    lateinit var router: Router
    lateinit var behaviour: Behaviour
    lateinit var scheduler: ExchangeScheduler
    lateinit var memoryScheduler: MemoryScheduler
    val clock = Clock()
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    override fun onCreate() {
        super.onCreate()
        instance = this
        store = SqliteStore(this)
        vault = KeyVault(this)
        behaviour = Behaviour.load { path -> runCatching { assets.open(path).bufferedReader().use { it.readText() } }.getOrNull() }
        val client = OpenRouterClient({ vault.get() })
        router = Router(client, store, { behaviour }, { settings() }, clock)
        engine = CompanionEngine(store, router, { behaviour }, { settings() }, clock)
        webVault = KeyVault(this, "companion-deepseek", "deepseek.")
        val web = DeepSeekWeb({ webVault.get() })
        engine.web = { if (webVault.hasKey()) web else null }
        previewer = LinkPreviewer(store, clock)
        engine.linkPreview = { url -> previewer.preview(url) }
        engine.imageBytes = { path -> Images.read(this, path) }
        scheduler = ExchangeScheduler(this)
        memoryScheduler = MemoryScheduler(this)
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(
            NotificationChannel(Notifier.CHANNEL_MESSAGES, "Messages", NotificationManager.IMPORTANCE_HIGH)
        )
        // If anything was planned while the app was closed, make sure it is still scheduled.
        engine.dueAt()?.let { scheduler.schedule(it) }
        memoryScheduler.schedule()
        OutreachAlarm.schedule(this)
    }

    fun settings(): UserSettings = store.get(CompanionEngine.KEY_SETTINGS)
        ?.let { runCatching { lenientJson.decodeFromString(UserSettings.serializer(), it) }.getOrNull() }
        ?: UserSettings()

    fun saveSettings(s: UserSettings) =
        store.put(CompanionEngine.KEY_SETTINGS, lenientJson.encodeToString(UserSettings.serializer(), s))

    fun isForeground(): Boolean =
        ProcessLifecycleOwner.get().lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)

    companion object {
        lateinit var instance: CompanionApp
            private set
    }
}
