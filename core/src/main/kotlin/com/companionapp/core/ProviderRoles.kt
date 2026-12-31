package com.companionapp.core

import kotlinx.serialization.Serializable

/** What a request is for. Recorded with every paid call. */
enum class ProviderUse(val id: String) {
    CHAT("chat"), HELP("help"), SEARCH("search"), PICTURES("pictures"), CHECK("check")
}

/** The two jobs you choose a service for. */
enum class ProviderRole(val title: String, val use: ProviderUse) {
    CHAT("Chat", ProviderUse.CHAT),
    HELP("In-app help", ProviderUse.HELP),
}

/** A service the app knows about: what it may keep, and which uses this app can really send to it. */
data class ProviderService(
    val id: String,
    val name: String,
    /** What the service may keep, in plain words. */
    val mayKeep: String,
    /** The app can require that chat and profile text isn't kept. */
    val zeroRetention: Boolean,
    /** Uses this app has a working connection for. */
    val uses: Set<ProviderUse>,
    private val whyNot: String,
) {
    /** Why this service can't be used for [use], or null when it can. */
    fun problem(use: ProviderUse): String? = when {
        use !in uses -> whyNot
        !zeroRetention && (use == ProviderUse.CHAT || use == ProviderUse.HELP) -> "$name may keep what it receives."
        else -> null
    }
}

object ProviderServices {
    val OPENROUTER = ProviderService("openrouter", "OpenRouter",
        "The app only accepts model providers that keep no copy of chats or profile text. OpenRouter still records that a call was made and what it cost. A picture service may keep what it is sent.",
        zeroRetention = true, uses = setOf(ProviderUse.CHAT, ProviderUse.HELP, ProviderUse.PICTURES, ProviderUse.CHECK),
        whyNot = "This app doesn't use OpenRouter for this.")
    val DEEPSEEK = ProviderService("deepseek", "DeepSeek",
        "DeepSeek may keep the searches and page addresses it is sent.",
        zeroRetention = false, uses = setOf(ProviderUse.SEARCH),
        whyNot = "Search only. This app can't use DeepSeek for chat or help yet, and DeepSeek may keep what it receives.")
    val REFUSELESS = ProviderService("refuseless", "Refuseless",
        "What Refuseless keeps hasn't been confirmed.",
        zeroRetention = false, uses = emptySet(),
        whyNot = "This app can't connect to Refuseless yet, and what it keeps hasn't been confirmed.")

    val all = listOf(OPENROUTER, DEEPSEEK, REFUSELESS)
    fun byId(id: String): ProviderService? = all.firstOrNull { it.id == id }
}

/** The one place that says which role each model job belongs to. */
object JobRoles {
    /** Jobs that draft or suggest profile content. */
    val HELP = setOf("field_suggest", "field_from_picks", "fill_rest", "tag_suggest", "profile_draft", "people_suggest",
        "storyline_suggest", "shaping", "shaping_seed", "shaping_event_assist", "companion_image_read", "image_prompt")

    /** Replies, memory and planning. "impact" reads memories, which profile help never receives. */
    val CHAT = setOf("read", "compose", "decide", "capture", "curate", "summary", "embed", "life_setup", "climate", "festivals",
        "life_night", "diary", "continuity", "outreach_plan", "outreach_write", "scout_queries", "scout_digest", "festival_check",
        "vision", "shared_history", "evolution", "consistency", "impact", "replay_review", "sim_user", "sim_review")

    /** A job a newer release adds goes to Chat until it is listed here. */
    fun roleOf(job: String): ProviderRole = if (job in HELP) ProviderRole.HELP else ProviderRole.CHAT

    /** What a logged call was for, including the ones that aren't model jobs. */
    fun useOf(job: String): ProviderUse = when (job) {
        "check", "pool_check" -> ProviderUse.CHECK
        "image_gen" -> ProviderUse.PICTURES
        "search", "fetch" -> ProviderUse.SEARCH
        else -> roleOf(job).use
    }
}

/** No request was made, because [role] has no service or key that can take it. The message can be shown as it is. */
class NoProviderException(val role: ProviderRole, message: String) : LlmException(message)

/** Where the phone keeps key text and the role choices. Both stay on this phone and never enter a backup. */
interface KeySafe {
    fun read(keyId: String): String?
    /** Saves or, with null, removes a key. True only once the change is on disk. */
    fun write(keyId: String, key: String?): Boolean
    fun readRoles(): String?
    fun writeRoles(json: String?): Boolean
}

@Serializable
data class SavedKey(val id: String, val service: String)

@Serializable
data class RoleAssignment(val service: String, val keyId: String)

/**
 * Which service and key handle Chat and In-app help. A role points at a saved key by its ID, so two roles can
 * share a key or use their own, and changing one leaves the other alone. Key IDs are never reused.
 *
 * Before any choice is saved, the key this app always had fills both roles.
 */
class ProviderRoles(private val safe: KeySafe, private val store: Store) {
    @Serializable
    private data class Record(
        val keys: List<SavedKey> = emptyList(),
        val chat: RoleAssignment? = null,
        val help: RoleAssignment? = null,
        val nextKey: Long = 1L,
    ) {
        fun of(role: ProviderRole) = if (role == ProviderRole.CHAT) chat else help
        fun with(role: ProviderRole, a: RoleAssignment?) = if (role == ProviderRole.CHAT) copy(chat = a) else copy(help = a)
        fun uses(keyId: String) = ProviderRole.entries.filter { of(it)?.keyId == keyId }
    }

    /** What a request needs: a key and where it goes. Its text never shows the key. */
    class Credential internal constructor(val service: ProviderService, val keyId: String, internal val key: String) {
        override fun toString() = "Credential(${service.id}, $keyId)"
    }

    private var cached: Record? = null

    private fun record(): Record {
        cached?.let { return it }
        val saved = safe.readRoles()
        val r = when {
            // A record that can't be read assigns nothing: guessing could undo a role you cleared.
            saved != null -> runCatching { lenientJson.decodeFromString(Record.serializer(), saved) }.getOrDefault(Record())
            !safe.read(FIRST_KEY).isNullOrBlank() -> RoleAssignment(ProviderServices.OPENROUTER.id, FIRST_KEY)
                .let { Record(listOf(SavedKey(it.keyId, it.service)), it, it) }
            else -> return Record()
        }
        cached = r
        return r
    }

    /** Saves [next]. The Chat version moves first, so nothing started before a switch can pass as current after it. */
    private fun commit(next: Record): Boolean = runCatching {
        if (next.chat != record().chat) store.transaction { store.put(KEY_CHAT_VERSION, (chatVersion(store) + 1).toString()) }
        safe.writeRoles(lenientJson.encodeToString(Record.serializer(), next)).also { if (it) cached = next }
    }.getOrDefault(false)

    @Synchronized fun assignment(role: ProviderRole): RoleAssignment? = record().of(role)

    /** Every saved key, the search key included. */
    @Synchronized fun savedKeys(): List<SavedKey> = record().keys +
        listOfNotNull(SavedKey(SEARCH_KEY, ProviderServices.DEEPSEEK.id).takeIf { !safe.read(SEARCH_KEY).isNullOrBlank() })

    /** The roles that would change if [keyId] were replaced or removed. */
    @Synchronized fun usesOf(keyId: String): List<ProviderRole> = record().uses(keyId)

    fun lastFour(keyId: String): String? = safe.read(keyId)?.trim()?.takeLast(4)

    @Synchronized fun ready(role: ProviderRole): Boolean = runCatching { credential(role) }.isSuccess

    /** Why [role] can't make a call now, without a full stop, or null when it can. */
    fun problem(role: ProviderRole): String? = try { credential(role); null } catch (e: NoProviderException) { e.message?.trimEnd('.') }

    /** The key for [role], or [NoProviderException]. Never another role's key or another service. */
    @Synchronized fun credential(role: ProviderRole): Credential {
        val a = record().of(role)
            ?: throw NoProviderException(role, "${role.title} has no service yet. Choose one under Keys in Settings")
        val service = ProviderServices.byId(a.service)
            ?: throw NoProviderException(role, "${role.title} uses a service this version doesn't know. Choose another under Keys in Settings")
        service.problem(role.use)?.let { throw NoProviderException(role, "${role.title} can't use ${service.name}. $it") }
        val key = safe.read(a.keyId)?.trim()?.takeIf { it.isNotEmpty() }
            ?: throw NoProviderException(role, "The key for ${role.title} isn't on this phone. Add it again under Keys in Settings")
        return Credential(service, a.keyId, key)
    }

    /** The key saved as [keyId], for looking up a charge it made. */
    internal fun keyFor(keyId: String): String? = safe.read(keyId)?.takeIf { it.isNotBlank() }

    /** Uses an already checked key for [role]. False, with nothing changed, when it can't be used or saved. */
    @Synchronized fun assign(role: ProviderRole, keyId: String): Boolean {
        val r = record()
        val key = r.keys.firstOrNull { it.id == keyId } ?: return false
        if (ProviderServices.byId(key.service)?.problem(role.use) != null || safe.read(keyId).isNullOrBlank()) return false
        return commit(r.with(role, RoleAssignment(key.service, keyId)))
    }

    /** Stops using a service for [role]. Its key stays saved. */
    @Synchronized fun clear(role: ProviderRole): Boolean = commit(record().with(role, null))

    /** Removes a key and clears every role that used it. */
    @Synchronized fun removeKey(keyId: String): Boolean {
        if (keyId == SEARCH_KEY) return write(keyId, null)
        val r = record()
        val next = r.uses(keyId).fold(r.copy(keys = r.keys.filterNot { it.id == keyId })) { acc, role -> acc.with(role, null) }
        return commit(next) && write(keyId, null)
    }

    /**
     * Saves a checked [key] under a new ID, then points [roles] at it in one step; the old key stays in use until
     * then. [replacing] is dropped once no role uses it.
     */
    @Synchronized fun saveAndUse(service: ProviderService, key: String, roles: Set<ProviderRole>, replacing: String? = null): Boolean {
        val text = key.trim()
        if (text.isEmpty() || roles.any { service.problem(it.use) != null }) return false
        val r = record()
        val known = r.keys.firstOrNull { it.service == service.id && safe.read(it.id) == text }
        val saved = known ?: SavedKey("k${r.nextKey}", service.id)
        if (known == null && !write(saved.id, text)) return false
        var next = if (known != null) r else r.copy(keys = r.keys + saved, nextKey = r.nextKey + 1)
        roles.forEach { next = next.with(it, RoleAssignment(service.id, saved.id)) }
        val dropped = replacing?.takeIf { it != saved.id && next.uses(it).isEmpty() }
        if (dropped != null) next = next.copy(keys = next.keys.filterNot { it.id == dropped })
        if (!commit(next)) {
            if (known == null) write(saved.id, null)
            return false
        }
        if (dropped != null) write(dropped, null)
        return true
    }

    /**
     * Check, then save, then switch, for [roles] together. [replace] drops the key they used before. A result that
     * comes back after one of these roles was changed some other way changes nothing.
     */
    fun promotion(roles: Set<ProviderRole>, service: ProviderService = ProviderServices.OPENROUTER, replace: Boolean = false,
                  check: suspend (String) -> KeyCheck): KeyPromotion = KeyPromotion(
        check = check,
        write = { key -> key != null && saveAndUse(service, key, roles, if (replace) roles.firstNotNullOfOrNull { assignment(it)?.keyId } else null) },
        current = { synchronized(this) { roles.map { record().of(it) } } },
    )

    /** Removes every key and choice, for deleting everything. */
    @Synchronized fun forgetAll() {
        (record().keys.map { it.id } + FIRST_KEY + SEARCH_KEY).distinct().forEach { write(it, null) }
        runCatching { safe.writeRoles(null) }
        cached = null
    }

    private fun write(keyId: String, key: String?): Boolean = runCatching { safe.write(keyId, key) }.getOrDefault(false)

    companion object {
        /** The key this app kept before there were roles. */
        const val FIRST_KEY = "openrouter"
        /** The DeepSeek key for looking things up. */
        const val SEARCH_KEY = "deepseek"
        /** Moves on whenever Chat is given another service or key, so work begun before that can be refused. */
        const val KEY_CHAT_VERSION = "roles.chat_version"
        fun chatVersion(store: Store): Long = store.get(KEY_CHAT_VERSION)?.toLongOrNull() ?: 0L
    }
}
