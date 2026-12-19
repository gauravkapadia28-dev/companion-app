package com.companionapp

import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ProcessLifecycleOwner
import com.companionapp.core.Behaviour
import com.companionapp.core.BehaviourSync
import com.companionapp.core.GitHubBehaviourSource
import com.companionapp.core.ServerBehaviourSource
import com.companionapp.core.UpdateSignature
import com.companionapp.core.Clock
import com.companionapp.core.CompanionEngine
import com.companionapp.core.DeepSeekWeb
import com.companionapp.core.LinkPreviewer
import com.companionapp.core.OpenRouterClient
import com.companionapp.core.Router
import com.companionapp.core.UserSettings
import com.companionapp.core.lenientJson
import com.companionapp.core.BackgroundJobs
import com.companionapp.core.Entry
import com.companionapp.core.RestoreRecovery
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

class CompanionApp : Application() {
    lateinit var store: SqliteStore
    lateinit var vault: KeyVault
    /** The separate DeepSeek key for web search, if you added one. */
    lateinit var webVault: KeyVault
    /** A read-only GitHub token for pulling behaviour releases from the repo, if you added one. */
    lateinit var githubVault: KeyVault
    lateinit var sync: BehaviourSync
    lateinit var previewer: LinkPreviewer
    lateinit var engine: CompanionEngine
    lateinit var router: Router
    lateinit var client: OpenRouterClient
    lateinit var behaviour: Behaviour
    lateinit var scheduler: ExchangeScheduler
    lateinit var memoryScheduler: MemoryScheduler
    val clock = Clock()
    val backgroundJobs = BackgroundJobs()
    val scope get() = backgroundJobs.scope

    lateinit var recoveryPaths: RestoreRecovery.Paths
        private set
    lateinit var recoveryOutcome: RestoreRecovery.Outcome
        private set
    /** Bumped by a committed restore; saved editor routes and background permission belong to one generation. */
    var installationGeneration: Long = 1L
        private set
    /** Set when a restore marker could not be resolved: nothing on the live store is touched. */
    var startupProblem: String? = null
        private set
    var initialized: Boolean = false
        private set

    override fun onCreate() {
        super.onCreate()
        instance = this
        // The durable restore record is checked before the store, engine, migrations or any worker open.
        recoveryPaths = RestoreRecovery.Paths(
            dbLive = getDatabasePath("companion.db"),
            photosLive = java.io.File(filesDir, "images"),
            recordFile = java.io.File(noBackupFilesDir, "restore/recovery.json"),
            generationFile = java.io.File(noBackupFilesDir, "install-generation"),
        )
        runStartupRecovery()
    }

    /** Finishes or rolls back an interrupted restore; only a verified outcome lets the live store open. */
    private fun runStartupRecovery() {
        val outcome = runCatching { RestoreRecovery.recover(recoveryPaths) }.getOrElse {
            RestoreRecovery.Outcome.Unverifiable(it.message ?: "The restore couldn't be recovered.")
        }
        recoveryOutcome = outcome
        if (outcome is RestoreRecovery.Outcome.Unverifiable) {
            startupProblem = outcome.reason
            return
        }
        startupProblem = null
        initialize()
    }

    /** Safe retry from the recovery screen. Returns true once the app is ready. */
    fun retryStartupRecovery(): Boolean {
        if (initialized) return true
        runStartupRecovery()
        return initialized
    }

    /** Background provider work is allowed only for an opted-in installation of the current generation. */
    fun backgroundAllowed(): Boolean =
        runCatching { Entry.backgroundAllowed(store, installationGeneration) }.getOrDefault(false)

    /** An explicit enable from Settings; schedules the local timers again for this installation. */
    fun enableBackgroundWork() {
        if (!initialized) return
        Entry.enableBackground(store, installationGeneration)
        memoryScheduler.schedule()
        OutreachAlarm.schedule(this)
        engine.dueAt()?.let { scheduler.schedule(it) }
    }

    private fun initialize() {
        if (initialized) return
        store = SqliteStore(this)
        vault = KeyVault(this)
        githubVault = KeyVault(this, "companion-github", "github.")
        val bundled: (String) -> String? = { path -> runCatching { assets.open(path).bufferedReader().use { it.readText() } }.getOrNull() }
        val server = ServerBehaviourSource({ updateServer() }, { updateKeys })
        sync = BehaviourSync(store, bundled, clock, BuildConfig.VERSION_CODE) {
            if (usesServer()) server.takeIf { updateServer().isNotBlank() && updateKeys.isNotEmpty() }
            else if (githubVault.hasKey()) GitHubBehaviourSource({ settings().syncRepo }, { githubVault.get() }) else null
        }
        sync.noSourceLine = {
            when {
                !usesServer() -> "No GitHub token, so behaviour comes from the app itself."
                updateKeys.isEmpty() -> "This build has no update key, so behaviour comes from the app itself."
                else -> "No update server is set, so behaviour comes from the app itself."
            }
        }
        behaviour = runCatching { sync.current() }.getOrElse { Behaviour.load(bundled) }
        client = OpenRouterClient({ vault.get() })
        router = Router(client, store, { behaviour }, { settings() }, clock)
        engine = CompanionEngine(store, router, { behaviour }, { settings() }, clock)
        // Move saved data to the new card shape once, before anything that reads the card is scheduled.
        // A restore restarts the app, so a restored older backup is moved here too.
        runCatching { engine.migrateData() }.onFailure { android.util.Log.e("CompanionApp", "Data move failed", it) }
        val restored = recoveryOutcome is RestoreRecovery.Outcome.Committed
        installationGeneration = RestoreRecovery.ensureGeneration(recoveryPaths.generationFile)
        if (restored) {
            // A restored database never carries the previous installation's grant or saved routes.
            Entry.onRestoredInstallation(store)
            if (engine.unresolvedWork()) Entry.markReviewPending(store)
        } else {
            val hadExisting = store.get(CompanionEngine.KEY_CHARACTER) != null || store.get(CompanionEngine.KEY_SETTINGS) != null
            val legacyAllowed = settings().outreach || settings().imagesEnabled == true
            Entry.migrateLegacyBackground(store, installationGeneration, hadExisting && legacyAllowed)
        }
        webVault = KeyVault(this, "companion-deepseek", "deepseek.")
        val web = DeepSeekWeb({ webVault.get() })
        engine.web = { if (webVault.hasKey()) web else null }
        previewer = LinkPreviewer(store, clock)
        engine.linkPreview = { url -> previewer.preview(url) }
        engine.imageBytes = { path -> Images.read(this, path) }
        engine.deleteImageFile = { path -> Images.delete(this, path) }
        engine.saveGeneratedImage = { bytes -> Images.saveGenerated(this, bytes, "gen_chat_") }
        scheduler = ExchangeScheduler(this)
        memoryScheduler = MemoryScheduler(this)
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(
            NotificationChannel(Notifier.CHANNEL_MESSAGES, "Messages", NotificationManager.IMPORTANCE_HIGH)
        )
        // Old queued provider work is suppressed unless this installation opted in for this generation.
        if (!Entry.backgroundAllowed(store, installationGeneration)) {
            runCatching { androidx.work.WorkManager.getInstance(this).cancelAllWork() }
            OutreachAlarm.cancelAll(this)
        }
        if (restored) {
            // Following a restore, unresolved work is offered as Review pending message and never replays.
            if (!Entry.reviewPending(store)) engine.recoverPendingWork()
        } else {
            // recoverPendingWork resolves a turn cut off by process death without duplicating a persisted reply.
            engine.recoverPendingWork()?.let { scheduler.schedule(it) }
        }
        // A delete held when the app closed still gets its chance to commit (local housekeeping).
        engine.pendingDelete()?.let { scheduler.scheduleDeleteCommit(it.second) }
        if (Entry.backgroundAllowed(store, installationGeneration)) {
            memoryScheduler.schedule()
            OutreachAlarm.schedule(this)
        }
        // Look for a newer behaviour release each time the app starts (no provider content or spend).
        scope.launch { checkBehaviour() }
        // The private module moved to Companion 2; clear what it left here. A no-op once done.
        scope.launch(Dispatchers.IO) { com.companionapp.share.clearRetiredModuleData(this@CompanionApp, store) }
        initialized = true
    }

    /** Public keys that behaviour releases from the update server must be signed with (the .pem files in assets/update-keys). */
    val updateKeys by lazy {
        runCatching {
            assets.list("update-keys").orEmpty().filter { it.endsWith(".pem") }.mapNotNull { name ->
                runCatching { UpdateSignature.publicKey(assets.open("update-keys/$name").bufferedReader().use { it.readText() }) }.getOrNull()
            }
        }.getOrDefault(emptyList())
    }

    fun usesServer(): Boolean = settings().updateSource == "server"

    /** The server address from Settings, else the one this build was made with (empty unless set at build time). */
    fun updateServer(): String = settings().updateServer.ifBlank { BuildConfig.UPDATE_SERVER }

    /** Checks GitHub for a newer behaviour release and switches to it if it passes its checks. */
    suspend fun checkBehaviour(): String {
        val line = sync.check()
        behaviour = sync.current()
        return line
    }

    /** After a reply: replies that keep failing soon after a switch put the last good release back. */
    fun noteReply(ok: Boolean) {
        if (sync.noteOutcome(ok) != null) behaviour = sync.current()
    }

    fun rollBackBehaviour(): String {
        val line = sync.rollBack()
        behaviour = sync.current()
        return line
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
