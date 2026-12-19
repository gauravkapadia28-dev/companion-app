package com.companionapp.core

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import okhttp3.OkHttpClient
import okhttp3.Request
import java.net.URLEncoder

/** Where newer behaviour releases come from. A release is a tag named behaviour-v<number>. */
interface BehaviourSource {
    /** Release tags, any order. */
    suspend fun tags(): List<String>
    /** Every file of the behaviour folder at [tag], by its path inside the folder ("prompts/read_system.txt"). */
    suspend fun files(tag: String): Map<String, String>
    /** Releases the publisher has withdrawn, as tags. Only the update server says this; GitHub has no such list. */
    suspend fun revoked(): Set<String> = emptySet()
    /** The oldest app build [tag] works with, if the source knows it before downloading; else null. */
    suspend fun minAppBuild(tag: String): Int? = null
}

class SyncException(message: String, val status: Int = 0) : Exception(message)

/** Reads behaviour releases from a private GitHub repository with a read-only token you add in Settings. */
class GitHubBehaviourSource(
    private val repo: () -> String,
    private val token: () -> String?,
    private val folder: String = "behaviour",
    private val baseUrl: String = "https://api.github.com",
    private val http: OkHttpClient = OpenRouterClient.defaultHttp(),
) : BehaviourSource {
    private fun get(path: String, raw: Boolean = false): String {
        val t = token() ?: throw SyncException("No GitHub token is set")
        val r = repo().trim().trim('/')
        if (!Regex("""^[\w.-]+/[\w.-]+$""").matches(r)) throw SyncException("The repository should look like owner/name")
        val req = Request.Builder().url("$baseUrl/repos/$r/$path")
            .header("Authorization", "Bearer $t")
            .header("Accept", if (raw) "application/vnd.github.raw+json" else "application/vnd.github+json")
            .header("X-GitHub-Api-Version", "2022-11-28")
            .get().build()
        http.newCall(req).execute().use { res ->
            val body = res.body?.string().orEmpty()
            if (!res.isSuccessful) throw SyncException(when (res.code) {
                401 -> "GitHub didn't accept the token (401)"
                403 -> "The token can't read that repository, or GitHub is limiting requests (403)"
                404 -> "GitHub can't find that repository or release (404)"
                else -> "GitHub error ${res.code}"
            }, res.code)
            return body
        }
    }

    override suspend fun tags(): List<String> = withContext(Dispatchers.IO) {
        val out = mutableListOf<String>()
        for (page in 1..5) {
            val arr = lenientJson.parseToJsonElement(get("tags?per_page=100&page=$page")).jsonArray
            arr.mapNotNullTo(out) { (it as? JsonObject)?.get("name").asText().takeIf { n -> n.isNotBlank() } }
            if (arr.size < 100) break
        }
        out
    }

    override suspend fun files(tag: String): Map<String, String> = withContext(Dispatchers.IO) {
        val ref = URLEncoder.encode(tag, "UTF-8")
        val out = linkedMapOf<String, String>()
        fun walk(dir: String) {
            val arr = lenientJson.parseToJsonElement(get("contents/$dir?ref=$ref")) as? JsonArray ?: return
            for (el in arr) {
                val o = el as? JsonObject ?: continue
                val path = o["path"].asText()
                when (o["type"].asText()) {
                    "dir" -> walk(path)
                    "file" -> if (out.size < 200) out[path.removePrefix("$folder/")] = get("contents/$path?ref=$ref", raw = true)
                }
            }
        }
        walk(folder)
        out
    }
}

@Serializable
data class SyncState(
    val active: String? = null,
    val previous: String? = null,
    val switchedAt: Long? = null,
    val bad: List<String> = emptyList(),
    val failuresSinceSwitch: Int = 0,
    val lastCheck: Long? = null,
    val lastResult: String = "",
)

/**
 * Keeps the behaviour layer up to date from release tags, and puts the last good one back by itself
 * when a new release can't be loaded or replies keep failing soon after a switch.
 */
class BehaviourSync(
    private val store: Store,
    private val bundled: (String) -> String?,
    private val clock: Clock,
    /** This app's build number; a release that needs a newer build waits (it isn't marked bad). */
    private val appBuild: Int = Int.MAX_VALUE,
    private val source: () -> BehaviourSource?,
) {
    var failuresToRollBack = 3
    /** What a check says when there's nowhere to look. */
    var noSourceLine: () -> String = { "No GitHub token, so behaviour comes from the app itself." }
    var watchHours = 48L

    fun state(): SyncState = store.get(KEY_STATE)?.let { runCatching { lenientJson.decodeFromString(SyncState.serializer(), it) }.getOrNull() } ?: SyncState()
    private fun save(s: SyncState) = store.put(KEY_STATE, lenientJson.encodeToString(SyncState.serializer(), s))

    private fun files(tag: String): Map<String, String>? = store.record(K_RELEASE, tag)?.let {
        runCatching { lenientJson.decodeFromString(FILES, it) }.getOrNull()
    }

    fun bundledVersion(): Int = bundled("VERSION")?.trim()?.toIntOrNull() ?: 0

    /**
     * Round 4, A4: a release that omits an optional catalogue file falls back to the applicable bundled
     * copy, so all nine catalogues are always one atomic active set (candidate files plus bundled
     * fallbacks) and references resolve against that active set only.
     */
    private fun activeRead(f: Map<String, String>): (String) -> String? = { path ->
        f[path] ?: if (path in OptionCatalog.OPTION_PATHS) bundled(path) else null
    }

    private fun loadFiles(f: Map<String, String>): Behaviour = Behaviour.load(activeRead(f))

    /** The behaviour to run: the synced release if it's newer than the copy inside the app, else the app's own. */
    fun current(): Behaviour {
        val s = state()
        val tag = s.active
        if (tag != null && versionOf(tag) > bundledVersion()) {
            val f = files(tag)
            if (f != null) runCatching { return loadFiles(f) }
        }
        return Behaviour.load(bundled)
    }

    fun describe(): String {
        val s = state()
        return if (s.active != null && versionOf(s.active) > bundledVersion()) "release ${s.active}" else "built into the app (${bundledVersion()})"
    }

    /** Checks for a newer release, checks it loads, and switches to it. Returns what happened, in a line. */
    suspend fun check(): String {
        val src = source() ?: return note(noSourceLine())
        val tags = try { src.tags() } catch (e: Exception) {
            e.rethrowIfCancellation()
            return note("Couldn't check: ${e.message}")
        }
        // Withdrawn releases are never taken, and one in use is dropped at once.
        val withdrawn = runCatching { src.revoked() }.onFailure { it.rethrowIfCancellation() }.getOrDefault(emptySet())
        val rolled = if (withdrawn.isEmpty()) null else store.transaction {
            val before = state()
            val updated = before.copy(bad = (before.bad + withdrawn).distinct(),
                previous = before.previous?.takeIf { it !in withdrawn })
            if (before.active in withdrawn) {
                rollBack(updated, "its publisher withdrew it")
            } else {
                save(updated)
                null
            }
        }
        val s = state()
        val current = maxOf(bundledVersion(), s.active?.let { versionOf(it) } ?: 0)
        val known = tags.filter { TAG.matches(it) }
        if (known.isEmpty()) return note(rolled ?: "No releases yet.")
        // Repair F-09: consider eligible releases newest first and take the newest compatible one. A release
        // that needs a newer app is skipped (not marked bad) instead of blocking older compatible releases.
        val newer = known.filter { it !in s.bad && versionOf(it) > current }.sortedByDescending { versionOf(it) }
        if (newer.isEmpty()) return note(rolled ?: "Up to date ($current).")
        var waitNote: String? = null
        var tag: String? = null
        var downloaded: Map<String, String>? = null
        for (candidate in newer) {
            val needs = runCatching { src.minAppBuild(candidate) }.onFailure { it.rethrowIfCancellation() }.getOrNull()
            if (needs != null && needs > appBuild) {
                waitNote = "$candidate needs app build $needs or later; this is $appBuild."
                continue
            }
            val files = try { src.files(candidate) } catch (e: Exception) {
                e.rethrowIfCancellation()
                return note(rolled ?: "Couldn't download $candidate: ${e.message}")
            }
            val minApp = files["MIN_APP_BUILD"]?.trim()?.toIntOrNull()
            if (minApp != null && minApp > appBuild) {
                waitNote = "$candidate needs app build $minApp or later; this is $appBuild."
                continue
            }
            tag = candidate
            downloaded = files
            break
        }
        val newest = tag ?: return note(rolled ?: waitNote ?: "Up to date ($current).")
        val f = downloaded!!
        val problem = validate(f, newest)
        return store.transaction {
            // Downloads can overlap a switch, a rollback, or a withdrawal.
            val latest = state()
            val activeVersion = maxOf(bundledVersion(), latest.active?.let { versionOf(it) } ?: 0)
            when {
                newest in latest.bad -> saveNote(latest, "Skipped $newest: no longer eligible.")
                versionOf(newest) <= activeVersion -> saveNote(latest, "Up to date ($activeVersion).")
                problem != null -> saveNote(latest.copy(bad = (latest.bad + newest).distinct()), "Skipped $newest: $problem")
                else -> {
                    store.putRecord(K_RELEASE, newest, lenientJson.encodeToString(FILES, f))
                    // Keep only the two releases that can be in use.
                    store.records(K_RELEASE).map { it.first }.filter { it != newest && it != latest.active }
                        .forEach { store.putRecord(K_RELEASE, it, null) }
                    saveNote(latest.copy(previous = latest.active, active = newest, switchedAt = clock.now(), failuresSinceSwitch = 0),
                        "Switched to $newest.")
                }
            }
        }
    }

    /** Why a release can't be used, or null if it can. */
    fun validate(f: Map<String, String>, tag: String): String? {
        val b = try { loadFiles(f) } catch (e: Exception) { return "it doesn't load (${e.message})" }
        // A safety file that's there but doesn't parse is refused, not skipped.
        val rawModels = f["settings/models.json"]?.let { runCatching { lenientJson.decodeFromString(ModelsConfig.serializer(), it) }.getOrNull()
            ?: return "its models.json doesn't parse" }
        val rawGuard = f["settings/guardrails.json"]?.let { runCatching { lenientJson.decodeFromString(GuardrailsConfig.serializer(), it) }.getOrNull()
            ?: return "its guardrails.json doesn't parse" }
        SafetyFloor.weakens(rawModels, rawGuard)?.let { return it }
        if (b.version.toIntOrNull() != versionOf(tag)) return "its VERSION file says ${b.version}"
        val have = Behaviour.load(bundled)
        val missing = have.models.jobs.keys - b.models.jobs.keys
        if (missing.isNotEmpty()) return "it has no model for ${missing.joinToString(", ")}"
        // Repair F-17 / round 4 A4: option catalogues present in a release are validated; a malformed or
        // wrong-field file is refused rather than silently disappearing. An absent optional catalogue falls
        // back to the bundled copy. References are checked against the resulting active set only, never
        // against a discarded old file: a reference valid only in an old file must not pass.
        val knownOptionPaths = OptionCatalog.OPTION_PATHS
        f.keys.firstOrNull { it.startsWith("settings/options_") && it !in knownOptionPaths }
            ?.let { return "it has an unknown option catalogue $it" }
        val activeOptions = linkedMapOf<String, OptionFile>()
        for (field in OptionCatalog.FIELDS) {
            val path = OptionCatalog.path(field)
            val raw = f[path]
            val file = if (raw != null) {
                val parsed = runCatching { lenientJson.decodeFromString(OptionFile.serializer(), raw) }.getOrNull()
                    ?: return "its ${path.removePrefix("settings/")} doesn't parse"
                if (parsed.field != field) return "its ${path.removePrefix("settings/")} has field '${parsed.field}'"
                b.options[field] ?: return "its ${path.removePrefix("settings/")} didn't load"
            } else have.options[field] ?: continue
            activeOptions[field] = file
        }
        val activeIds = activeOptions.values.flatMap { opt -> opt.options.map { it.id } }.toSet()
        for ((field, file) in activeOptions) {
            val invalid = OptionValidator.problems(file, field, activeIds, allowedSets = emptySet())
            if (invalid.isNotEmpty()) return "its ${OptionCatalog.path(field).removePrefix("settings/")} is invalid: ${invalid.first()}"
        }
        if (b.prompts.any { it.value.isBlank() }) return "a prompt is empty"
        // A prompt that asks for a {{field}} this app never fills would reach the model with the braces still in it.
        for ((name, text) in b.prompts) {
            val unknown = placeholders(text) - placeholders(have.prompts[name].orEmpty())
            if (unknown.isNotEmpty()) return "prompt $name needs ${unknown.joinToString(", ") { "{{$it}}" }}, which this app doesn't fill"
        }
        return null
    }

    /** Call after each reply: replies that keep failing soon after a switch put the last good release back. */
    fun noteOutcome(ok: Boolean): String? = store.transaction {
        val s = state()
        val at = s.switchedAt ?: return@transaction null
        if (s.active == null || clock.now() - at > watchHours * 3_600_000L) return@transaction null
        // An equal-or-older cached release is ignored in favour of the bundled copy; failures belong to
        // whatever is actually running, so the ignored release is never marked bad or rolled back (F-09).
        if (versionOf(s.active) <= bundledVersion()) return@transaction null
        if (ok) {
            if (s.failuresSinceSwitch > 0) save(s.copy(failuresSinceSwitch = 0))
            return@transaction null
        }
        val n = s.failuresSinceSwitch + 1
        if (n < failuresToRollBack) {
            save(s.copy(failuresSinceSwitch = n))
            return@transaction null
        }
        rollBack(s, "replies failed $n times in a row after switching")
    }

    /** Goes back to the release before (or the app's own copy) and never takes the current one again. */
    fun rollBack(reason: String = "you asked"): String = store.transaction { rollBack(state(), reason) }

    private fun rollBack(s: SyncState, reason: String): String {
        val bad = s.active ?: return saveNote(s, "Nothing to roll back; this is the app's own copy.")
        return saveNote(s.copy(active = s.previous?.takeIf { it !in s.bad && files(it) != null }, previous = null, switchedAt = null,
            bad = (s.bad + bad).distinct(), failuresSinceSwitch = 0), "Rolled back from $bad: $reason.")
    }

    private fun note(line: String): String = store.transaction { saveNote(state(), line) }

    private fun saveNote(s: SyncState, line: String): String {
        save(s.copy(lastCheck = clock.now(), lastResult = line))
        return line
    }

    companion object {
        const val KEY_STATE = "behaviour.sync"
        const val K_RELEASE = "behaviour_release"
        val TAG = Regex("""^behaviour-v(\d+)$""")
        private val FILES = MapSerializer(String.serializer(), String.serializer())
        fun versionOf(tag: String) = TAG.find(tag)?.groupValues?.get(1)?.toIntOrNull() ?: 0
    }
}

private val PLACEHOLDER = Regex("""\{\{(\w+)}}""")
internal fun placeholders(text: String): Set<String> = PLACEHOLDER.findAll(text).map { it.groupValues[1] }.toSet()
