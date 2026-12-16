package com.companionapp.privatechat

import com.companion2.module.AdultGate
import com.companion2.module.DigestV3
import com.companion2.module.ImportSyncService
import com.companion2.module.InMemoryEntryStore
import com.companion2.module.ModelPolicy
import com.companion2.module.ModuleStore
import com.companion2.module.OpenRouterClient
import com.companion2.module.PromptPack
import com.companion2.module.SessionManager
import com.companionapp.CompanionApp
import com.companionapp.KeyVault
import com.companionapp.core.IntimacyBridge
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File

/** One pending crossing: the digest the module wants to send and the UI's answer. */
class ApprovalRequest(val digest: DigestV3, val responder: CompletableDeferred<Boolean>)

/**
 * Wires the private module into the running app. Everything is built fresh from
 * the app's own storage; nothing is shared with the companion's store.
 */
class PrivateRuntime(private val app: CompanionApp) {

    private val managers = mutableMapOf<Long, SessionManager>()

    // One authoritative store and gate for the process lifetime. Building a fresh
    // instance per call would give two in-memory indexes over the same files, which
    // can resurrect deleted variants and reuse ids.
    @Volatile private var gateInstance: AdultGate? = null
    @Volatile private var storeInstance: ModuleStore? = null

    /** The gate lives in its own namespace, separate from variant data. */
    fun gate(): AdultGate = gateInstance ?: synchronized(this) {
        gateInstance ?: AdultGate(
            PrivateGateStorage(privateStoreDir(app), AndroidVaultCodec(app, "companion2-gate")),
            { app.clock.now() },
        ).also { gateInstance = it }
    }

    fun moduleStore(): ModuleStore = storeInstance ?: synchronized(this) {
        storeInstance ?: PrivateModuleStore(
            privateStoreDir(app),
            AndroidVaultCodec(app, "companion2-store"),
            { id -> AndroidVaultCodec(app, "companion2-variant-$id") },
        ).also { storeInstance = it }
    }

    // One Import/Sync service for the process lifetime, so the screen sees the entry it imported.
    // Its entries live in the module's in-memory store only; nothing is written to the app's storage.
    // It runs only when the user taps Import or confirms Sync: nothing here schedules a re-pull.
    @Volatile private var importSyncInstance: ImportSyncService? = null

    fun importSync(): ImportSyncService = importSyncInstance ?: synchronized(this) {
        importSyncInstance ?: ImportSyncService(
            port = BridgeCompanionPort { bridge() },
            entryStore = InMemoryEntryStore(),
            gate = gate(),
            clock = { app.clock.now() },
        ).also { importSyncInstance = it }
    }

    fun modelKeyVault(): KeyVault = KeyVault(app, alias = "companion2-openrouter", prefix = "module.")

    fun bridge(): IntimacyBridge = IntimacyBridge(
        store = app.store,
        clock = app.clock,
        settings = { app.settings() },
        writeDigests = app.settings().intimacyModule,
    )

    fun now(): Long = app.clock.now()

    fun manager(variantId: Long): SessionManager = synchronized(managers) {
        managers.getOrPut(variantId) {
            SessionManager(
                port = BridgeCompanionPort { bridge() },
                store = moduleStore(),
                gate = gate(),
                prompts = promptPack(),
                model = OpenRouterClient({ modelKeyVault().get() }),
                clock = { app.clock.now() },
                policy = ModelPolicy.DEFAULT,
                variantId = variantId,
            ).also { m -> m.approver = { digest -> requestApproval(digest) } }
        }
    }

    fun promptPack(): PromptPack = PromptPack { name ->
        if (name == SYSTEM_PROMPT_FILE) systemPrompt() else null
    }

    fun saveSystemPrompt(text: String) {
        val f = systemPromptFile()
        f.parentFile?.mkdirs()
        f.writeText(text)
    }

    fun systemPrompt(): String? {
        val f = systemPromptFile()
        if (f.isFile) return runCatching { f.readText() }.getOrNull()
        return runCatching {
            app.assets.open("companion2/$SYSTEM_PROMPT_FILE").bufferedReader().use { it.readText() }
        }.getOrNull()
    }

    fun setModelKey(key: String?) = modelKeyVault().set(key)

    fun hasModelKey(): Boolean = modelKeyVault().hasKey()

    // --- per-crossing approval (owner decision 7) ---

    val approvalRequest = MutableStateFlow<ApprovalRequest?>(null)

    /**
     * Publishes the request and blocks the exit coroutine until the user taps.
     * Blocking is fine for this personal app as long as exit runs off the main
     * thread (the chat screen does that).
     *
     * Fails closed: only one live request at a time (a second crossing during a
     * pending one is denied, not queued), and the wait is bounded so a missing
     * answer can never hang the exit coroutine forever.
     */
    private fun requestApproval(digest: DigestV3): Boolean {
        if (approvalRequest.value != null) return false
        val responder = CompletableDeferred<Boolean>()
        val request = ApprovalRequest(digest, responder)
        approvalRequest.value = request
        val result = runBlocking {
            withTimeoutOrNull(REQUEST_TIMEOUT_MS) { responder.await() } ?: false
        }
        if (approvalRequest.value === request) approvalRequest.value = null
        return result
    }

    fun approve(request: ApprovalRequest, allowed: Boolean) {
        if (approvalRequest.value === request) {
            approvalRequest.value = null
            request.responder.complete(allowed)
        } else {
            // Stale request: never complete as approved; complete with false so no waiter leaks.
            request.responder.complete(false)
        }
    }

    private fun systemPromptFile(): File = File(privateStoreDir(app), SYSTEM_PROMPT_FILE)

    companion object {
        const val SYSTEM_PROMPT_FILE = "session_system.txt"
        const val REQUEST_TIMEOUT_MS = 300_000L
    }
}