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
import com.companionapp.core.ProviderRole
import com.companionapp.core.ProviderRoles
import com.companionapp.core.Router
import com.companionapp.core.UserSettings
import com.companionapp.core.Readiness
import com.companionapp.core.ReminderPhone
import com.companionapp.core.lenientJson
import com.companionapp.core.BackgroundJobs
import com.companionapp.core.Entry
import com.companionapp.core.ForgottenCarry
import com.companionapp.core.KeyPromotion
import com.companionapp.core.LinkSender
import com.companionapp.core.LinkStaging
import com.companionapp.core.RestoreRecovery
import com.companionapp.core.Startup
import com.companionapp.core.StartupRun
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class CompanionApp : Application() {
    lateinit var store: SqliteStore
    /** The key from before there were roles; [roles] decides what it is used for. */
    private lateinit var vault: KeyVault
    /** Which service and key handle Chat and In-app help. */
    lateinit var roles: ProviderRoles
        private set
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

    /** Round 4, A7: temporary forward bytes outside the database, never backed up. */
    lateinit var linkStaging: LinkStaging
        private set
    /**
     * Round 4, A-D3 (D7): validates a candidate OpenRouter key without touching the working key, and
     * promotes only the latest matching attempt after its check and durable save both succeed.
     * The one-key screens use it for both roles.
     */
    val keyPromotion: KeyPromotion by lazy {
        roles.promotion(ProviderRole.entries.toSet(), replace = true) { router.checkCandidate(it) }
    }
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
    private lateinit var startup: StartupRun
    /** Set when a supported data conversion failed; Retry must explicitly clear and retry it. */
    val migrationProblem: String? get() = if (::startup.isInitialized) startup.migrationProblem else null
    /** True while an interrupted restore is retried with the store closing; no screen may read it then. */
    var restoreBusy by mutableStateOf(false)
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
        if (outcome is RestoreRecovery.Outcome.Unverifiable) {
            recoveryOutcome = outcome
            startupProblem = outcome.reason
            return
        }
        // Round 4, A-D3: a restore that completed before the process restarted (normal or from the
        // unverifiable state) leaves a durable marker until initialize() finishes applying the boundary.
        val completed = RestoreRecovery.peekRestored(recoveryPaths)
        recoveryOutcome = if (outcome is RestoreRecovery.Outcome.Clean && completed != null) {
            RestoreRecovery.Outcome.Committed(completed)
        } else outcome
        startupProblem = null
        initialize()
    }

    /** Safe retry from the recovery screen. Returns true once the live store can be opened. */
    fun retryStartupRecovery(): Boolean {
        if (!initialized) {
            runStartupRecovery()
            return initialized && startupProblem == null
        }
        if (startupProblem != null) {
            // Only what the restore still has to keep to can be tried again without a restart.
            if (RestoreRecovery.hasPendingRecord(recoveryPaths) || !ForgottenCarry.file(recoveryPaths).isFile) return false
            startupProblem = null
            if (keepForgotten() == null) return false
        }
        retryMigration()
        return startupProblem == null && migrationProblem == null
    }

    /**
     * A restore marker can appear after the store has already opened. File replacement is not safe
     * against that open store: stop its jobs, close it, recover the files, and restart so ordinary
     * startup verifies the outcome before opening the live store again.
     * Returns true when it finished at once; otherwise [restoreBusy] shows until it is done.
     */
    fun retryInterruptedRestore(): Boolean {
        if (restoreBusy) return false
        if (!initialized || !RestoreRecovery.hasPendingRecord(recoveryPaths)) return retryStartupRecovery()
        restoreBusy = true
        MainScope().launch {
            val result = withContext(Dispatchers.IO) {
                Startup.handOver(
                    backgroundJobs,
                    quiet = {
                        runCatching { androidx.work.WorkManager.getInstance(this@CompanionApp).cancelAllWork() }
                        OutreachAlarm.cancelAll(this@CompanionApp)
                    },
                    close = {
                        initialized = false
                        store.close()
                    },
                    // A failure here is found again by the recovery that runs at the next start.
                    recover = { runCatching { RestoreRecovery.recover(recoveryPaths) } },
                )
            }
            when (result) {
                is Startup.Handover.Restart -> restartAfterRecovery()
                is Startup.Handover.KeptOpen -> {
                    startupProblem = result.reason
                    restoreBusy = false
                }
            }
        }
        return false
    }

    private fun restartAfterRecovery() {
        val intent = packageManager.getLaunchIntentForPackage(packageName)
        if (intent != null) {
            startActivity(android.content.Intent.makeRestartActivityTask(intent.component))
        }
        kotlin.system.exitProcess(0)
    }

    /** Background provider work is allowed only for an opted-in installation of the current generation. */
    fun backgroundAllowed(): Boolean =
        runCatching { Entry.backgroundAllowed(store, installationGeneration) }.getOrDefault(false)

    /**
     * Round 4, A1: the one readiness decision for scheduling and dispatch. A restore record that could not
     * be resolved keeps the store quarantined — readiness never opens it to find out. Otherwise the engine
     * decides from the current storage (absent setup, corrupt card, pending review, ready).
     */
    fun readiness(): Readiness {
        if (startupProblem != null || !initialized || !::engine.isInitialized ||
            RestoreRecovery.hasPendingRecord(recoveryPaths)) return Readiness.StoreUnverified
        migrationProblem?.let { return Readiness.MigrationFailed(it) }
        return engine.readiness()
    }

    /** An explicit enable from Settings; schedules the local timers again for this installation. */
    fun enableBackgroundWork() {
        if (!initialized || !readiness().allowsWork) return
        Entry.enableBackground(store, installationGeneration)
        if (readiness().allowsWork) {
            memoryScheduler.schedule()
            OutreachAlarm.schedule(this)
            engine.dueAt()?.let { scheduler.schedule(it) }
        }
    }

    /** Explicit disable from Settings: revokes opt-in and cancels scheduled background jobs & alarms. */
    fun disableBackgroundWork() {
        if (!initialized) return
        Entry.disableBackground(store)
        runCatching { androidx.work.WorkManager.getInstance(this).cancelAllWork() }
        OutreachAlarm.cancelAll(this)
    }

    /** Holds restored data to what was forgotten since that backup. Null, with [startupProblem] set, when it failed. */
    private fun keepForgotten(): ForgottenCarry.Result? =
        runCatching { ForgottenCarry.apply(store, ForgottenCarry.file(recoveryPaths), clock) }.getOrElse {
            android.util.Log.e("CompanionApp", "Forgotten details not carried over", it)
            startupProblem = "The backup is in place, but what you've asked them to forget since then couldn't be applied yet. Nothing has been sent."
            null
        }

    private fun initialize() {
        if (initialized) return
        store = SqliteStore(this)
        linkStaging = LinkStaging(java.io.File(noBackupFilesDir, "link-stage"))
        vault = KeyVault(this)
        webVault = KeyVault(this, "companion-deepseek", "deepseek.")
        roles = ProviderRoles(PhoneKeySafe(this, vault, webVault), store)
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
        // The shared client has no key of its own: a call that skipped the roles would go nowhere.
        client = OpenRouterClient({ null })
        router = Router(client, store, { behaviour }, { settings() }, clock, roles)
        engine = CompanionEngine(store, router, { behaviour }, { settings() }, clock)
        engine.reminderPhone = {
            ReminderPhone(backgroundAllowed(), OutreachAlarm.canExact(this), Notifier.canNotify(this))
        }
        // A1: with a corrupt persisted card nothing may migrate, recover, schedule or dispatch; the card
        // bytes stay untouched and the recovery screen takes over. A key check during healthy setup is
        // unaffected (it never goes through this gate).
        startup = StartupRun(
            engine, store,
            restoreInterrupted = { startupProblem != null || RestoreRecovery.hasPendingRecord(recoveryPaths) },
            onFailure = { android.util.Log.e("CompanionApp", "Data move failed", it) },
            afterUpdate = { afterDataUpdate() },
        )
        val forgotten = keepForgotten()
        // Move saved data to the new card shape once, before anything that reads the card is scheduled.
        // A restore restarts the app, so a restored older backup is moved here too.
        startup.convert()
        val restored = recoveryOutcome is RestoreRecovery.Outcome.Committed
        installationGeneration = RestoreRecovery.ensureGeneration(recoveryPaths.generationFile)
        if (restored) {
            // A restored database never carries the previous installation's grant or saved routes.
            Entry.onRestoredInstallation(store)
            // A1: the restore boundary bumps the store generation before anything is scheduled, so late
            // callbacks from the previous generation are dropped instead of running on the new data.
            Readiness.bumpStoreGeneration(store)
            engine.adoptStoreGeneration()
            // The wider link permission requires a fresh Allow; old streams, staging and receipts go.
            com.companionapp.share.LinkProviderStreams.closeAll()
            LinkSender.onRestoredOrReset(store, linkStaging)
            if (engine.unresolvedWork() || forgotten == ForgottenCarry.Result.LOST) Entry.markReviewPending(store)
            RestoreRecovery.clearRestored(recoveryPaths)
        } else {
            startup.resume()
        }
        // A2 (URI lifecycle): revoking access ends new reads and any active delivery from this app.
        LinkSender.accessControl = com.companionapp.share.AndroidLinkAccess(this)
        val web = DeepSeekWeb({ webVault.get() })
        engine.web = { if (webVault.hasKey()) web else null }
        previewer = LinkPreviewer(store, clock)
        engine.linkPreview = { url -> previewer.preview(url) }
        engine.imageBytes = { path -> Images.read(this, path) }
        engine.deleteImageFile = { path -> Images.delete(this, path) }
        engine.saveGeneratedImage = { bytes -> Images.saveGenerated(this, bytes, "gen_chat_") }
        engine.stageGeneratedImage = { id, index, _, bytes -> Images.stageGenerated(this, id, index, bytes) }
        engine.readStagedImage = { path -> Images.readStaged(this, path) }
        engine.deleteStagedImage = { path -> Images.deleteStaged(this, path) }
        scheduler = ExchangeScheduler(this)
        memoryScheduler = MemoryScheduler(this)
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(
            NotificationChannel(Notifier.CHANNEL_MESSAGES, "Messages", NotificationManager.IMPORTANCE_HIGH)
        )
        // Root can now render the recovery destination while all ordinary work remains gated.
        initialized = true
        finishStartup()
    }

    /** The start-up steps that need updated data; [StartupRun] runs them once, after a Retry too. */
    private fun afterDataUpdate() {
        if (recoveryOutcome is RestoreRecovery.Outcome.Committed) return
        val hadExisting = store.get(CompanionEngine.KEY_CHARACTER) != null || store.get(CompanionEngine.KEY_SETTINGS) != null
        val legacyAllowed = settings().outreach || settings().imagesEnabled == true
        Entry.migrateLegacyBackground(store, installationGeneration, hadExisting && legacyAllowed)
        // Expired staged bytes are removed; an interrupted attempt keeps its small unknown-delivery marker.
        runCatching { LinkSender.cleanupOnStartup(store, linkStaging, clock.now()) }
    }

    /**
     * The readiness the screens open on. An older save that turned up since start-up (an imported card
     * with no version marker) is updated here, before review or Chat.
     */
    fun openingReadiness(): Readiness {
        if (initialized && startup.step() == Startup.Step.CONVERT) startup.convert()
        return readiness()
    }

    /** Retry only the data conversion and what waited on it; never reopen a quarantined store. */
    private fun retryMigration() {
        if (!::startup.isInitialized) return
        if (engine.generationIsCurrent()) startup.retry()
        finishStartup()
    }

    /** Cancel stale work on every blocked path; resume recovery, scheduling and housekeeping only when allowed. */
    private fun finishStartup() {
        if (!initialized) return
        val current = readiness()
        if (!Entry.backgroundAllowed(store, installationGeneration) || !current.allowsWork) {
            runCatching { androidx.work.WorkManager.getInstance(this).cancelAllWork() }
            OutreachAlarm.cancelAll(this)
            Notifier.clear(this)
        }
        if (!current.allowsWork) return
        val restored = recoveryOutcome is RestoreRecovery.Outcome.Committed
        if (restored) {
            // Following a restore, unresolved work is offered as Review pending message and never replays.
            if (!Entry.reviewPending(store)) engine.recoverPendingWork()?.let { scheduler.schedule(it) }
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

    fun saveSettings(s: UserSettings) = engine.outreach.saveSettings(s)

    fun isForeground(): Boolean =
        ProcessLifecycleOwner.get().lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)

    companion object {
        lateinit var instance: CompanionApp
            private set
    }
}
