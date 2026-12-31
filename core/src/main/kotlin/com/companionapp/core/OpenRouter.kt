package com.companionapp.core

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import okhttp3.Call
import okhttp3.Callback
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/** One message to the model. [imageDataUrl] adds a picture (a data: URL) for models that read images. */
data class ChatMessage(val role: String, val content: String, val imageDataUrl: String? = null)

/** One generated picture. [costUsd] is OpenRouter's usage.cost, or null when the reply didn't carry it. */
class ImageResult(
    val bytes: ByteArray,
    val model: String,
    val provider: String?,
    val costUsd: Double?,
    val generationId: String?,
    val latencyMs: Long,
)

data class LlmResult(
    val text: String,
    val model: String,
    val provider: String?,
    val promptTokens: Int,
    val completionTokens: Int,
    val cachedTokens: Int,
    val costUsd: Double,
    val latencyMs: Long,
    /** False when the reply didn't say what it cost; [costUsd] is then only a placeholder. */
    val costKnown: Boolean = true,
)

data class EmbedResult(
    val vectors: List<FloatArray>,
    val model: String,
    val provider: String?,
    val promptTokens: Int,
    val costUsd: Double,
    val latencyMs: Long,
    val costKnown: Boolean = true,
)

open class LlmException(message: String, val status: Int = 0, val body: String? = null) : IOException(message)

/** What OpenRouter says about the key itself (GET /key). Amounts in US dollars; [limit] is null when the key has none. */
data class KeyInfo(
    val label: String?,
    val limit: Double?,
    val limitRemaining: Double?,
    val usage: Double?,
    val isFreeTier: Boolean,
)

/** What the key check found: the key first, then whether the reply model answered. */
sealed class KeyCheck {
    /** No key is saved. */
    object NoKey : KeyCheck()
    /** OpenRouter refused the key (401 or 403). */
    data class BadKey(val message: String) : KeyCheck()
    /** The key works but the account, or the key's own limit, has no credit left. */
    data class NoCredit(val message: String) : KeyCheck()
    /** OpenRouter couldn't be reached at all. */
    data class Offline(val message: String) : KeyCheck()
    /** OpenRouter answered, but neither the key nor a model could be confirmed (a server error, say). */
    data class Unsure(val message: String) : KeyCheck()
    /** The key works. [reply] is the reply model's answer, or null with [modelProblem] saying why it didn't come. */
    data class KeyOk(val info: KeyInfo?, val reply: LlmResult?, val modelProblem: String?) : KeyCheck()
}
class CapReachedException(val spent: Double, val cap: Double) :
    IOException("Today's spending cap of $" + "%.2f".format(cap) + " is reached")

/** One chat-completions call to OpenRouter. Knows nothing about jobs, caps or logging. */
open class OpenRouterClient(
    private val apiKey: () -> String?,
    private val baseUrl: String = "https://openrouter.ai/api/v1",
    private val http: OkHttpClient = defaultHttp(),
) {
    /** Zero retention is not a setting: every ordinary call hardcodes it on the wire. */
    private fun providerJson(policy: ProviderPolicy): JsonObject = buildJsonObject {
        put("zdr", true)
        put("data_collection", "deny")
        put("allow_fallbacks", policy.allowFallbacks)
        policy.sort?.let { put("sort", it) }
        // Dollars per million tokens: endpoints above it are skipped, and with none left the call fails.
        policy.maxPrice?.let { mp ->
            put("max_price", buildJsonObject { put("prompt", mp.prompt); put("completion", mp.completion) })
        }
    }

    open suspend fun chat(
        model: String,
        messages: List<ChatMessage>,
        maxTokens: Int,
        temperature: Double,
        policy: ProviderPolicy,
        reasoning: JsonObject?,
    ): LlmResult = executeChat(model, messages, maxTokens, temperature, providerJson(policy), reasoning)

    /**
     * Decision-model only (round 3, C2): the limited profile-items payload built by SelectiveContext may
     * use a free non-zero-retention fallback when no ZDR decision model answers. Ordinary conversation never
     * uses this method; the caller sends topic hints and shortlisted profile items only, never raw chat,
     * memories, images, keys or the user's name.
     */
    open suspend fun chatNonZdr(
        model: String,
        messages: List<ChatMessage>,
        maxTokens: Int,
        temperature: Double,
    ): LlmResult = executeChat(model, messages, maxTokens, temperature,
        buildJsonObject { put("data_collection", "allow"); put("allow_fallbacks", true) }, null)

    private suspend fun executeChat(
        model: String,
        messages: List<ChatMessage>,
        maxTokens: Int,
        temperature: Double,
        provider: JsonObject,
        reasoning: JsonObject?,
    ): LlmResult = withContext(Dispatchers.IO) {
        val key = apiKey()?.trim().orEmpty()
        if (key.isEmpty()) throw LlmException("No OpenRouter key is set")
        val body = buildJsonObject {
            put("model", model)
            put("messages", buildJsonArray {
                for (m in messages) add(buildJsonObject {
                    put("role", m.role)
                    if (m.imageDataUrl == null) put("content", m.content)
                    else put("content", buildJsonArray {
                        add(buildJsonObject { put("type", "text"); put("text", m.content) })
                        add(buildJsonObject { put("type", "image_url"); put("image_url", buildJsonObject { put("url", m.imageDataUrl) }) })
                    })
                })
            })
            put("max_tokens", maxTokens)
            put("temperature", temperature)
            put("provider", provider)
            if (reasoning != null) put("reasoning", reasoning)
        }
        val req = Request.Builder()
            .url("$baseUrl/chat/completions")
            .header("Authorization", "Bearer $key")
            .header("X-Title", "Companion")
            .post(body.toString().toRequestBody("application/json".toMediaType()).trackedBy(coroutineContext[CallAttempt]))
            .build()
        val started = System.currentTimeMillis()
        // Repair (F-16 / Codex real-timeout check): the request is awaited cancellably, so a timeout or a
        // cancelled parent aborts the HTTP call immediately instead of leaving it running in the background.
        val call = http.newCall(req)
        val job = coroutineContext[Job]
        val held = java.util.concurrent.atomic.AtomicReference<Response?>(null)
        // A sibling watcher is cancelled immediately when this coroutine is cancelled (e.g. the decision
        // deadline), even while the IO thread is blocked reading the response body; it cancels the call and
        // closes the response so the read unblocks at once.
        val watcher = CoroutineScope(coroutineContext).launch(start = CoroutineStart.UNDISPATCHED) {
            try { awaitCancellation() } catch (e: CancellationException) {
                runCatching { call.cancel() }
                runCatching { held.getAndSet(null)?.close() }
                throw e
            }
        }
        try {
        call.await(held).use { resp ->
            val text = resp.body?.string().orEmpty()
            val latency = System.currentTimeMillis() - started
            if (!resp.isSuccessful) throw LlmException(errorMessage(resp.code, text, model), resp.code, text)
            val json = runCatching { lenientJson.parseToJsonElement(text).jsonObject }
                .getOrElse { throw LlmException("Unreadable reply from OpenRouter", resp.code, text) }
            coroutineContext[CallAttempt]?.answered(json)
            json["error"]?.let { if (it !is JsonNull) throw LlmException(errorMessage(resp.code, text, model), resp.code, text) }
            val choices = json["choices"] as? JsonArray
                ?: throw LlmException("OpenRouter returned invalid choices", resp.code, text)
            val choice = choices.firstOrNull() ?: throw LlmException("OpenRouter returned no choices", resp.code, text)
            val message = (choice as? JsonObject)?.get("message") as? JsonObject
                ?: throw LlmException("OpenRouter returned an invalid message", resp.code, text)
            val content = when (val value = message["content"]) {
                null, JsonNull -> ""
                is JsonPrimitive -> value.takeIf { it.isString }?.content
                is JsonArray -> value.mapNotNull { part ->
                    val entry = part as? JsonObject
                        ?: throw LlmException("OpenRouter returned invalid message content", resp.code, text)
                    val partText = entry["text"] ?: return@mapNotNull null
                    (partText as? JsonPrimitive)?.takeIf { it.isString }?.content
                        ?: throw LlmException("OpenRouter returned invalid message content", resp.code, text)
                }.joinToString("")
                else -> null
            } ?: throw LlmException("OpenRouter returned invalid message content", resp.code, text)
            // An empty reply (often reasoning that used up the token budget) is a failure, so the router falls
            // back to the next model rather than sending nothing.
            if (content.isBlank()) throw LlmException("$model returned an empty reply (finish: ${(choice as? JsonObject)?.get("finish_reason").asText().ifBlank { "?" }})", EMPTY_REPLY, text)
            val usage = json["usage"] as? JsonObject
            LlmResult(
                text = content,
                model = json["model"].asText().ifEmpty { model },
                provider = json["provider"].asText().ifEmpty { null },
                promptTokens = usage?.get("prompt_tokens").asInt(),
                completionTokens = usage?.get("completion_tokens").asInt(),
                cachedTokens = (usage?.get("prompt_tokens_details") as? JsonObject)?.get("cached_tokens").asInt(),
                costUsd = (usage?.get("cost") as? JsonPrimitive)?.doubleOrNull ?: 0.0,
                latencyMs = latency,
                costKnown = (usage?.get("cost") as? JsonPrimitive)?.doubleOrNull != null,
            )
        }
        } catch (e: IOException) {
            // The parent was cancelled (e.g. the decision deadline fired): surface cancellation, not a fake IO error.
            if (job?.isCancelled == true || watcher.isCancelled) throw CancellationException("The request was cancelled", e)
            throw e
        } finally {
            watcher.cancel()
        }
    }

    /** Awaits one OkHttp call without blocking a thread; the watcher cancels the call on coroutine cancellation. */
    private suspend fun Call.await(held: java.util.concurrent.atomic.AtomicReference<Response?>): Response =
        suspendCancellableCoroutine { cont ->
            enqueue(object : Callback {
                override fun onFailure(call: Call, e: IOException) {
                    if (cont.isActive) cont.resumeWithException(e)
                }
                override fun onResponse(call: Call, response: Response) {
                    if (cont.isActive) {
                        held.set(response)
                        cont.resume(response)
                    } else runCatching { response.close() }
                }
            })
        }

    /** Embeds [inputs] with [model]; vectors come back in input order. */
    open suspend fun embed(model: String, inputs: List<String>, policy: ProviderPolicy): EmbedResult = withContext(Dispatchers.IO) {
        val key = apiKey()?.trim()?.takeIf { it.isNotEmpty() } ?: throw LlmException("No OpenRouter key is set")
        val body = buildJsonObject {
            put("model", model)
            put("input", buildJsonArray { inputs.forEach { add(JsonPrimitive(it)) } })
            put("provider", buildJsonObject {
                put("zdr", true)
                put("data_collection", "deny")
                put("allow_fallbacks", policy.allowFallbacks)
            })
        }
        val req = Request.Builder()
            .url("$baseUrl/embeddings")
            .header("Authorization", "Bearer $key")
            .header("X-Title", "Companion")
            .post(body.toString().toRequestBody("application/json".toMediaType()).trackedBy(coroutineContext[CallAttempt]))
            .build()
        val started = System.currentTimeMillis()
        http.newCall(req).execute().use { resp ->
            val text = resp.body?.string().orEmpty()
            val latency = System.currentTimeMillis() - started
            if (!resp.isSuccessful) throw LlmException(errorMessage(resp.code, text, model), resp.code, text)
            val json = runCatching { lenientJson.parseToJsonElement(text).jsonObject }
                .getOrElse { throw LlmException("Unreadable reply from OpenRouter", resp.code, text) }
            coroutineContext[CallAttempt]?.answered(json)
            json["error"]?.let { if (it !is JsonNull) throw LlmException(errorMessage(resp.code, text, model), resp.code, text) }
            val data = json["data"] as? JsonArray ?: throw LlmException("OpenRouter returned no embeddings", resp.code, text)
            val byIndex = data.mapIndexed { i, el ->
                val o = el as? JsonObject ?: throw LlmException("OpenRouter returned an invalid embedding", resp.code, text)
                val idx = (o["index"] as? JsonPrimitive)?.intOrNull ?: i
                val values = o["embedding"] as? JsonArray ?: throw LlmException("Embedding missing", resp.code, text)
                val vec = FloatArray(values.size) { n ->
                    (values[n] as? JsonPrimitive)?.doubleOrNull?.toFloat()?.takeIf { it.isFinite() }
                        ?: throw LlmException("OpenRouter returned an invalid embedding value", resp.code, text)
                }
                idx to vec
            }.sortedBy { it.first }.map { it.second }
            if (byIndex.size != inputs.size) throw LlmException("Got ${byIndex.size} embeddings for ${inputs.size} inputs")
            val usage = json["usage"] as? JsonObject
            EmbedResult(byIndex, model, json["provider"].asText().ifEmpty { null },
                usage?.get("prompt_tokens").asInt(), (usage?.get("cost") as? JsonPrimitive)?.doubleOrNull ?: 0.0, latency,
                costKnown = (usage?.get("cost") as? JsonPrimitive)?.doubleOrNull != null)
        }
    }

    /** Whether a key is saved at all; no network. */
    open fun hasKey(): Boolean = !apiKey().isNullOrBlank()

    /**
     * Round 4, A-D3 (D7): a client bound to [key] only, sharing this client's endpoint and HTTP pool.
     * Checking a candidate through it never reads or changes the active key/vault.
     */
    open fun withKey(key: String?): OpenRouterClient =
        OpenRouterClient({ key?.trim()?.takeIf { it.isNotEmpty() } }, baseUrl, http)

    /** The key's own record (GET /key): free, no model involved. Throws [LlmException] with the HTTP status on refusal. */
    open suspend fun keyInfo(): KeyInfo = withContext(Dispatchers.IO) {
        val key = apiKey()?.trim()?.takeIf { it.isNotEmpty() } ?: throw LlmException("No OpenRouter key is set")
        val req = Request.Builder()
            .url("$baseUrl/key")
            .header("Authorization", "Bearer $key")
            .header("X-Title", "Companion")
            .get()
            .build()
        http.newCall(req).execute().use { resp ->
            val text = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) throw LlmException(errorMessage(resp.code, text, "the key check"), resp.code, text)
            val json = runCatching { lenientJson.parseToJsonElement(text).jsonObject }
                .getOrElse { throw LlmException("Unreadable reply from OpenRouter", resp.code, text) }
            val d = json["data"] as? JsonObject ?: json
            fun num(k: String) = (d[k] as? JsonPrimitive)?.doubleOrNull
            KeyInfo(
                label = d["label"].asText().ifEmpty { null },
                limit = num("limit"),
                limitRemaining = num("limit_remaining"),
                usage = num("usage"),
                isFreeTier = (d["is_free_tier"] as? JsonPrimitive)?.booleanOrNull ?: false,
            )
        }
    }

    /**
     * Every listed endpoint of [model] (GET /models/{model}/endpoints), with prices per million tokens. The list
     * doesn't say which endpoints keep no data; a zero-retention call settles that.
     */
    open suspend fun endpoints(model: String): List<EndpointInfo> = withContext(Dispatchers.IO) {
        val key = apiKey()?.trim()?.takeIf { it.isNotEmpty() } ?: throw LlmException("No OpenRouter key is set")
        val req = Request.Builder()
            .url("$baseUrl/models/$model/endpoints")
            .header("Authorization", "Bearer $key")
            .header("X-Title", "Companion")
            .get()
            .build()
        http.newCall(req).execute().use { resp ->
            val text = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) throw LlmException(errorMessage(resp.code, text, model), resp.code, text)
            val json = runCatching { lenientJson.parseToJsonElement(text).jsonObject }
                .getOrElse { throw LlmException("Unreadable reply from OpenRouter", resp.code, text) }
            val data = json["data"] as? JsonObject ?: throw LlmException("OpenRouter returned no endpoint list", resp.code, text)
            val list = data["endpoints"] as? JsonArray ?: return@use emptyList()
            list.mapNotNull { el ->
                val e = el as? JsonObject ?: return@mapNotNull null
                val pricing = e["pricing"] as? JsonObject
                // Prices come per token, as strings.
                fun perM(k: String) = pricing?.get(k).asText().toDoubleOrNull()?.takeIf { it >= 0 }?.times(1_000_000)
                EndpointInfo(
                    provider = e["provider_name"].asText().ifEmpty { e["name"].asText() },
                    inUsdPerM = perM("prompt"),
                    outUsdPerM = perM("completion"),
                    status = (e["status"] as? JsonPrimitive)?.intOrNull,
                    uptime1d = (e["uptime_last_1d"] as? JsonPrimitive)?.doubleOrNull,
                    // Picture models list a price per image (not per token); which key carries it is checked live.
                    perImageUsd = listOf("image_output", "image").firstNotNullOfOrNull { k ->
                        pricing?.get(k).asText().toDoubleOrNull()?.takeIf { it > 0 }
                    },
                )
            }
        }
    }

    /**
     * One picture from OpenRouter's Images API (POST /images), as bytes. Picture jobs are the one place zero retention
     * isn't asked for (round 2 item 6: he accepted that; the prompt carries looks and a scene only, never chat).
     * [maxUsdPerImage] goes as max_price.image, so a provider above it is never used.
     */
    open suspend fun generateImage(
        model: String,
        prompt: String,
        references: List<String> = emptyList(),
        resolution: String? = null,
        quality: String? = null,
        maxUsdPerImage: Double? = null,
    ): ImageResult = withContext(Dispatchers.IO) {
        val key = apiKey()?.trim()?.takeIf { it.isNotEmpty() } ?: throw LlmException("No OpenRouter key is set")
        val body = buildJsonObject {
            put("model", model)
            put("prompt", prompt)
            put("n", 1)
            put("response_format", "b64_json")
            resolution?.takeIf { it.isNotBlank() }?.let { put("resolution", it) }
            quality?.takeIf { it.isNotBlank() }?.let { put("quality", it) }
            if (references.isNotEmpty()) put("images", buildJsonArray { references.take(4).forEach { add(JsonPrimitive(it)) } })
            put("provider", buildJsonObject {
                put("data_collection", "deny")
                maxUsdPerImage?.let { put("max_price", buildJsonObject { put("image", it) }) }
            })
        }
        val req = Request.Builder()
            .url("$baseUrl/images")
            .header("Authorization", "Bearer $key")
            .header("X-Title", "Companion")
            .post(body.toString().toRequestBody("application/json".toMediaType()).trackedBy(coroutineContext[CallAttempt]))
            .build()
        val started = System.currentTimeMillis()
        http.newCall(req).execute().use { resp ->
            val text = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) throw LlmException(errorMessage(resp.code, text, model), resp.code, text)
            val json = runCatching { lenientJson.parseToJsonElement(text).jsonObject }
                .getOrElse { throw LlmException("Unreadable reply from OpenRouter", resp.code, text) }
            coroutineContext[CallAttempt]?.answered(json)
            json["error"]?.let { if (it !is JsonNull) throw LlmException(errorMessage(resp.code, text, model), resp.code, text) }
            val first = (json["data"] as? JsonArray)?.firstOrNull() as? JsonObject
                ?: throw LlmException("$model returned no picture", resp.code, text)
            val b64 = first["b64_json"].asText()
            if (b64.isBlank()) throw LlmException("$model returned no picture", resp.code, text)
            val bytes = runCatching { java.util.Base64.getDecoder().decode(b64.substringAfter("base64,")) }
                .getOrElse { throw LlmException("$model returned an unreadable picture", resp.code, null) }
            val usage = json["usage"] as? JsonObject
            ImageResult(
                bytes = bytes,
                model = json["model"].asText().ifEmpty { model },
                provider = json["provider"].asText().ifEmpty { null },
                costUsd = (usage?.get("cost") as? JsonPrimitive)?.doubleOrNull,
                generationId = json["id"].asText().ifEmpty { null },
                latencyMs = System.currentTimeMillis() - started,
            )
        }
    }

    /** What OpenRouter charged for one generation (GET /generation), or null when it can't say yet. */
    open suspend fun generationCost(id: String): Double? = withContext(Dispatchers.IO) {
        val key = apiKey()?.trim()?.takeIf { it.isNotEmpty() } ?: return@withContext null
        val req = Request.Builder()
            .url("$baseUrl/generation?id=" + java.net.URLEncoder.encode(id, "UTF-8"))
            .header("Authorization", "Bearer $key")
            .get()
            .build()
        runCatching {
            http.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@use null
                val d = lenientJson.parseToJsonElement(resp.body?.string().orEmpty()).jsonObject["data"] as? JsonObject
                (d?.get("total_cost") as? JsonPrimitive)?.doubleOrNull
            }
        }.getOrNull()
    }

    companion object {
        /** Status used for a reply that came back with no text. */
        const val EMPTY_REPLY = 299

        fun defaultHttp(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(20, TimeUnit.SECONDS)
            .readTimeout(90, TimeUnit.SECONDS)
            .callTimeout(120, TimeUnit.SECONDS)
            .build()

        fun errorMessage(code: Int, body: String, model: String): String {
            val msg = runCatching {
                lenientJson.parseToJsonElement(body).jsonObject["error"]?.jsonObject?.get("message").asText()
            }.getOrNull().orEmpty()
            val lower = (msg + body).lowercase()
            return when {
                code == 401 -> "OpenRouter didn't accept the key (401)"
                code == 402 -> "OpenRouter says the account is out of credit (402)"
                code == 404 && ("data policy" in lower || "zdr" in lower || "endpoints" in lower) ->
                    "No zero-retention provider is serving $model right now"
                code == 429 -> "OpenRouter is rate limiting $model (429)"
                msg.isNotEmpty() -> "OpenRouter error $code for $model: $msg"
                else -> "OpenRouter error $code for $model"
            }
        }
    }
}

internal fun JsonElement?.asText(): String = when (this) {
    null, is JsonNull -> ""
    is JsonPrimitive -> contentOrNull ?: ""
    is JsonArray -> joinToString("") { (it as? JsonObject)?.get("text").asText() }
    else -> toString()
}

internal fun JsonElement?.asInt(): Int = (this as? JsonPrimitive)?.intOrNull ?: 0

/**
 * The shell's router: picks each job's model from the behaviour layer and the phone's settings,
 * refuses calls past the day's cap, falls back once, and logs cost and speed for every call.
 */
class Router private constructor(
    private val client: OpenRouterClient,
    private val store: Store,
    private val behaviour: () -> Behaviour,
    private val settings: () -> UserSettings,
    private val clock: Clock,
    /** Eligibility check for a configured non-ZDR decision fallback; null uses the compiled allowlist and zero price. */
    private val nonZdrEligible: (suspend (String) -> Boolean)?,
    private val allowanceSince: () -> Long,
    /** Which key each job uses. Null only where [client] already carries its one key, as in tests. */
    private val roles: ProviderRoles?,
) {
    constructor(client: OpenRouterClient, store: Store, behaviour: () -> Behaviour, settings: () -> UserSettings, clock: Clock,
                nonZdrEligible: (suspend (String) -> Boolean)? = null) :
        this(client, store, behaviour, settings, clock, nonZdrEligible, clock::startOfToday, null)

    /** The app's router: [client] only supplies the connection, and every call takes its key from [roles]. */
    constructor(client: OpenRouterClient, store: Store, behaviour: () -> Behaviour, settings: () -> UserSettings, clock: Clock,
                roles: ProviderRoles) : this(client, store, behaviour, settings, clock, null, clock::startOfToday, roles)

    /** A router for a simulated copy: its own store, settings and clock, and one allowance for the whole run. */
    internal fun simulated(client: OpenRouterClient, store: Store, behaviour: () -> Behaviour, settings: () -> UserSettings, clock: Clock) =
        Router(client, store, behaviour, settings, clock, null, { 0L }, roles)

    /** The connection one request uses. [credential] is null when the client carries its own key. */
    private class Line(val client: OpenRouterClient, val credential: ProviderRoles.Credential?, val chatVersion: Long)

    private fun line(role: ProviderRole): Line {
        val version = if (role == ProviderRole.CHAT) ProviderRoles.chatVersion(store) else 0L
        return roles?.credential(role)?.let { Line(client.withKey(it.key), it, version) } ?: Line(client, null, version)
    }

    /** A role switched part-way (including A to B to A) never moves the rest of that task to the new key. */
    private fun recheck(line: Line, role: ProviderRole) {
        val keyChanged = line.credential != null && roles?.credential(role)?.keyId != line.credential.keyId
        val versionChanged = role == ProviderRole.CHAT && ProviderRoles.chatVersion(store) != line.chatVersion
        if (keyChanged || versionChanged)
            throw NoProviderException(role, "The key for ${role.title} changed while this was running. Try again")
    }

    /** Total time allowed for the optional decision step, including retries and any fallback (repair F-16). */
    @Volatile var decisionBudgetMs: Long = 8_000L
    /** At most this many decision models tried in one step. */
    @Volatile var maxDecisionTries: Int = 3
    fun jobConfig(job: String): JobConfig {
        val base = behaviour().models.jobs[job] ?: error("No model configured for job '$job'")
        val s = settings()
        val override = when (job) {
            "compose" -> s.replyModel
            "read" -> s.readModel
            else -> s.jobModels[job]
        }
        return if (override.isNullOrBlank()) base else base.copy(model = override)
    }

    /** The models a call tries, in order: an override alone, else the turn-taking pick, the job's model and its fallbacks. */
    fun chain(job: String, modelOverride: String? = null): List<String> = plan(job, modelOverride).map { it.model }

    /** One model a call will try, and whether the pool chose it (pool tries go under the pool's price ceiling). */
    data class Try(val model: String, val fromPool: Boolean)

    /**
     * The tries for [job], in order. An override goes alone. A model pinned in settings, or the phone's own turn-taking
     * list, comes first as before. Otherwise, when the pool covers the job, up to [ModelPool.tries] pool models in
     * rotation, then the job's own model and fallbacks as the last resort (without the ceiling, so replies never stop
     * over price alone). Without the pool, the behaviour's default turn-taking applies as before.
     */
    fun plan(job: String, modelOverride: String? = null): List<Try> {
        if (!modelOverride.isNullOrBlank()) return listOf(Try(modelOverride, false))
        val cfg = jobConfig(job)
        val s = settings()
        // A model pinned in settings wins over the default cycle; the cycle only applies when nothing is pinned.
        val pinned = when (job) {
            "compose" -> s.replyModel
            "read" -> s.readModel
            else -> s.jobModels[job]
        }
        val own = (listOfNotNull(cfg.model, cfg.fallback) + cfg.fallbacks).filter { it.isNotBlank() }
        val userCycle = s.cycleModels[job]?.any { it.isNotBlank() } == true
        val pool = behaviour().models.pool
        if (pinned.isNullOrBlank() && !userCycle && pool.appliesTo(job)) {
            val picks = poolOrder(job, pool)
            val tries = picks.map { Try(it, true) } + own.filter { it !in picks }.map { Try(it, false) } +
                // A pool model tried under the ceiling may still serve as the last resort above it.
                own.filter { it in picks }.map { Try(it, false) }
            return tries.distinct()
        }
        val pick = if (pinned.isNullOrBlank()) cyclePick(job) else null
        if (!pinned.isNullOrBlank()) return listOf(Try(pinned, false))
        return (listOfNotNull(pick) + own).filter { it.isNotBlank() }.distinct().map { Try(it, false) }
    }

    /** The pool models [job] tries, in today's rotation, leaving out any known to be out right now. */
    private fun poolOrder(job: String, pool: ModelPool): List<String> {
        val since = clock.now() - 86_400_000L
        fun marked(prefix: String, id: String) = (store.get(prefix + id)?.toLongOrNull() ?: 0L) >= since
        val blocked = pool.models.map { it.id }.filter { marked(KEY_NO_PRIVATE, it) || marked(KEY_OVER_PRICE, it) }.toSet()
        // Decision-model queries rotate eligible models on every query (round 3, C2); other jobs rotate on
        // their configured cadence (default daily).
        val seed = if (settings().cycleEach == "call" || job == "decide") {
            val k = PoolKeeper.KEY_TURN + job
            val c = (store.get(k)?.toLongOrNull() ?: -1L) + 1
            store.put(k, c.toString())
            c
        } else clock.startOfToday() / 86_400_000L * 31 + job.hashCode()
        return PoolPick.order(pool, job, poolKeeper.states(), blocked, seed)
    }

    /** Checks the pool's models once a day: providers, prices, and one tiny zero-retention call each. */
    val poolKeeper = PoolKeeper(store, clock, { behaviour().models.pool }, { line(ProviderRole.CHAT).client.endpoints(it) }) { model ->
        val cfg = checkConfig()
        runChain("pool_check", cfg, listOf(Try(model, true)), CHECK_MESSAGES, cfg.maxTokens)
    }

    /** Runs the pool check if it is due; the nightly work calls this. Never throws. */
    suspend fun refreshPoolIfDue(): List<PoolState> = try {
        line(ProviderRole.CHAT)
        poolKeeper.refresh()
    } catch (e: kotlinx.coroutines.CancellationException) {
        throw e
    } catch (_: Exception) {
        emptyList()
    }

    /** With turn-taking on for [job], the model whose turn it is. */
    fun cyclePick(job: String): String? {
        fun clean(l: List<String>?) = l?.map { it.trim() }?.filter { it.isNotEmpty() }?.distinct().orEmpty()
        val user = clean(settings().cycleModels[job])
        val list = if (user.isNotEmpty()) user else clean(behaviour().models.defaultCycle[job])
        if (list.size < 2) return list.firstOrNull()
        val n = if (settings().cycleEach == "call") {
            val k = KEY_CYCLE + job
            val c = (store.get(k)?.toLongOrNull() ?: -1L) + 1
            store.put(k, c.toString())
            c
        } else clock.startOfToday() / 86_400_000L
        return list[(n % list.size).toInt()]
    }

    private fun noPrivateProvider(e: LlmException): Boolean {
        val b = (e.body ?: e.message ?: "").lowercase()
        return e.status == 404 && ("no endpoints" in b || "data policy" in b || "zdr" in b) && !overPrice(e)
    }

    private fun overPrice(e: LlmException): Boolean {
        val b = (e.body ?: e.message ?: "").lowercase()
        return e.status in setOf(400, 404) && ("max_price" in b || "max price" in b || "price" in b && "endpoint" in b)
    }

    /** Models that recently had no provider left that keeps nothing, so you can pick another. */
    fun privacyWarnings(withinDays: Int = 7): List<String> {
        val since = clock.now() - withinDays * 86_400_000L
        val models = behaviour().models.jobs.values.flatMap { listOfNotNull(it.model, it.fallback) + it.fallbacks } +
            settings().cycleModels.values.flatten() + listOfNotNull(settings().replyModel, settings().readModel) + settings().jobModels.values
        return models.distinct().filter { (store.get(KEY_NO_PRIVATE + it)?.toLongOrNull() ?: 0L) >= since }
    }

    fun dailyCap(): Double = settings().dailyCapUsd ?: behaviour().models.dailyCapUsd
    /** Every paid request, web lookups included, is reserved and settled here. */
    val ledger = SpendLedger(store, ::dailyCap, clock, allowanceSince)

    /** Today's spending, counting charges still being checked. */
    fun spentToday(): Double = ledger.spentToday()

    /** Asks the provider about held charges it can still look up. Returns how many were settled. */
    suspend fun checkHeldCharges(): Int = ledger.beingChecked().count { held ->
        held.generationId?.let { id -> billing(held)?.generationCost(id)?.let { ledger.settle(held.id, it) } } ?: false
    }

    /** A call can only be looked up with the key that made it. */
    private fun billing(held: HeldCharge?): OpenRouterClient? =
        if (roles == null) client else held?.entry?.keyId?.let { roles.keyFor(it) }?.let { client.withKey(it) }

    // Admission estimates only; providers report the actual charge after the request. A call sent with a price
    // ceiling can't cost more than the ceiling, so an unconfirmed one doesn't use up the day.
    private fun chatEstimate(messages: List<ChatMessage>, maxTokens: Int, maxPrice: MaxPrice? = null): Double {
        val input = messages.sumOf { 4.0 + it.content.length / 4.0 + if (it.imageDataUrl != null) 2_000.0 else 0.0 }
        return (input * (maxPrice?.prompt ?: 10.0) + maxTokens.coerceAtLeast(0) * (maxPrice?.completion ?: 30.0)) / 1_000_000.0
    }

    /** Approximate reservation for sending [sample] once to each of [recipients]. Read-only: no requests or ledger writes. */
    fun estimatePreview(sample: String, recipients: Int): Double {
        if (recipients <= 0) return 0.0
        val cfg = jobConfig("compose")
        val model = modelOverrideOrDefault(cfg.model)
        val messages = listOf(ChatMessage("user", sample))
        return chatEstimate(messages, cfg.maxTokens, behaviour().models.provider.maxPrice) * recipients
    }

    /** Sample chat estimate against chat admission for the chosen recipient count. */
    private fun modelOverrideOrDefault(base: String): String = base

    /** What an attempt is reserved as; the ledger fills in how it ended. */
    private fun quote(job: String, model: String, estimate: Double, keyId: String?) = CostEntry(at = clock.now(), job = job, model = model,
        provider = null, promptTokens = 0, completionTokens = 0, cachedTokens = 0, costUsd = estimate, latencyMs = 0, ok = false,
        purpose = JobRoles.useOf(job).id, service = ProviderServices.OPENROUTER.id, keyId = keyId)

    private fun LlmResult.chargedTo(quote: CostEntry) = Charge(quote.copy(model = model.ifBlank { quote.model }, provider = provider,
        promptTokens = promptTokens, completionTokens = completionTokens, cachedTokens = cachedTokens,
        costUsd = if (costKnown) costUsd else quote.costUsd, latencyMs = latencyMs, ok = true), costKnown)

    /** What may leave the phone now. Every request below goes through this, whoever asked for it. */
    fun exclusions(): ExclusionGuard = Exclusions.guard(store, behaviour().prompts.values + ReminderDesk.READ_NOTE)

    /** Refuses an answer when something forgotten since it was asked for was in the question or is in the answer. */
    private fun recheckForgotten(before: ExclusionGuard, sent: List<String>, answer: String = "") {
        if (Exclusions.revision(store) == before.revision) return
        val now = exclusions()
        if (sent.any(now::states) || now.states(answer)) throw ForgottenSinceException()
    }

    suspend fun call(
        job: String,
        messages: List<ChatMessage>,
        modelOverride: String? = null,
        maxTokensOverride: Int? = null,
    ): LlmResult {
        val cfg = jobConfig(job)
        return runChain(job, cfg, plan(job, modelOverride), messages, maxTokensOverride ?: cfg.maxTokens)
    }

    /**
     * Decision-model call for selective context (round 3, C2): rotates eligible models per query through
     * the usual zero-retention plan (pool first, under the price ceiling). Only if none answers and the
     * decide job names a non-ZDR fallback does the same limited profile-items payload go to that fallback;
     * SelectiveContext builds it without raw chat, memories, images, keys or the user's name.
     */
    suspend fun callDecision(messages: List<ChatMessage>): LlmResult {
        val hasJob = behaviour().models.jobs.containsKey("decide")
        // A release without a decide job must not inherit compose's non-ZDR setting (F-06).
        val cfg = if (hasJob) jobConfig("decide")
        else jobConfig("compose").copy(maxTokens = 200, temperature = 0.1, nonZdrFallback = null)
        val tries = (if (hasJob) plan("decide") else plan("compose").take(1)).take(maxDecisionTries.coerceAtLeast(1))
        val budgetMs = decisionBudgetMs.coerceAtLeast(1)
        val startedAt = System.nanoTime()
        var failure: Exception? = null
        var timedOut = false
        val zdr: LlmResult? = try {
            val r = withTimeoutOrNull(budgetMs) { runChain("decide", cfg, tries, messages, cfg.maxTokens) }
            if (r == null) { timedOut = true; null } else r
        } catch (e: CancellationException) {
            throw e
        } catch (e: CapReachedException) {
            throw e
        } catch (e: Exception) {
            failure = e
            null
        }
        if (zdr != null) return zdr
        // A timeout ends the optional step at once: no later fallback and no duplicate charge (F-16).
        if (timedOut) throw LlmException("The decision model timed out")
        val fallbackError = failure ?: LlmException("No decision model answered")
        val fallback = cfg.nonZdrFallback?.trim()?.takeIf { it.isNotEmpty() } ?: throw fallbackError
        val blockedByPolicy = LlmException("The non-zero-retention decision fallback '$fallback' isn't eligible")
        val eligible = nonZdrEligible?.invoke(fallback)
            ?: (NonZdrDecision.allowed(fallback) && NonZdrDecision.zeroPrice(line(ProviderRole.CHAT).client, fallback))
        if (!eligible) throw blockedByPolicy
        val remaining = budgetMs - (System.nanoTime() - startedAt) / 1_000_000L
        if (remaining <= 0) throw LlmException("The decision model timed out")
        val line = line(ProviderRole.CHAT)
        val quote = quote("decide_non_zdr", fallback, chatEstimate(messages, cfg.maxTokens), line.credential?.keyId)
        // A failed fallback attempt is logged like any other attempt, with no payload stored.
        return withTimeoutOrNull(remaining) {
            val guard = exclusions()
            val allowed = guard.messages(messages)
            ledger.charge<LlmResult>(quote, { it.chargedTo(quote) }) {
                line.client.chatNonZdr(fallback, allowed, cfg.maxTokens, cfg.temperature)
            }.also { r -> recheckForgotten(guard, allowed.map { it.content }, r.text) }
        } ?: throw LlmException("The decision fallback timed out")
    }

    /** Tries each of [tries] in turn with [cfg], logging every attempt under [logJob]. */
    private suspend fun runChain(logJob: String, cfg: JobConfig, tries: List<Try>, messages: List<ChatMessage>, maxTokens: Int,
                                 via: OpenRouterClient? = null): LlmResult {
        var last: Exception? = null
        val role = JobRoles.roleOf(logJob)
        // A key being checked isn't saved yet, so it is used as given and has no ID to log.
        val line = via?.let { Line(it, null, if (role == ProviderRole.CHAT) ProviderRoles.chatVersion(store) else 0L) } ?: line(role)
        for (t in tries) {
            val model = t.model
            recheck(line, role)
            try {
                return try {
                    attempt(logJob, model, messages, maxTokens, cfg, t.fromPool, line)
                } catch (e: ForgottenSinceException) {
                    // Asked once more, now without what was forgotten.
                    attempt(logJob, model, messages, maxTokens, cfg, t.fromPool, line)
                }.also {
                    store.put(KEY_NO_PRIVATE + model, null)
                    if (t.fromPool) store.put(KEY_OVER_PRICE + model, null)
                }
            } catch (e: LlmException) {
                last = e
                if (e.status == 401 || e.status == 402 || e is ForgottenSinceException) throw e
                if (t.fromPool && overPrice(e)) store.put(KEY_OVER_PRICE + model, clock.now().toString())
                else if (noPrivateProvider(e)) store.put(KEY_NO_PRIVATE + model, clock.now().toString())
            }
        }
        throw last ?: LlmException("No model to call for $logJob")
    }

    private suspend fun attempt(job: String, model: String, messages: List<ChatMessage>, maxTokens: Int, cfg: JobConfig,
                                underCeiling: Boolean, line: Line): LlmResult {
        val base = behaviour().models.provider
        val policy = if (underCeiling) base.copy(maxPrice = behaviour().models.pool.maxPrice()) else base
        suspend fun send(allowance: Int, reasoning: JsonObject?): LlmResult {
            val quote = quote(job, model, chatEstimate(messages, maxTokens + allowance, policy.maxPrice), line.credential?.keyId)
            // Read for each attempt: something can be forgotten between one and the next.
            val guard = exclusions()
            val allowed = guard.messages(messages)
            return ledger.charge<LlmResult>(quote, { it.chargedTo(quote) }) {
                line.client.chat(model, allowed, maxTokens + allowance, cfg.temperature, policy, reasoning)
            }.also { r -> recheckForgotten(guard, allowed.map { it.content }, r.text) }
        }
        if (store.get(KEY_REASONING_MANDATORY + model) != null) return send(REASONING_ALLOWANCE, LOW_REASONING)
        return try {
            send(0, cfg.reasoning)
        } catch (e: LlmException) {
            // Some endpoints refuse to switch reasoning off. Leaving the switch out turns it fully on, which
            // can use the whole token budget and leave an empty reply, so ask for low effort with room for it.
            if (cfg.reasoning == null || e.status != 400 || !(e.body ?: "").contains("reasoning", ignoreCase = true)) throw e
            store.put(KEY_REASONING_MANDATORY + model, clock.now().toString())
            send(REASONING_ALLOWANCE, LOW_REASONING)
        }
    }

    /**
     * Embeds texts for memory search, with the embed job's model and its fallback. Vectors from
     * different models can't be compared, so callers keep [EmbedResult.model] beside each vector.
     */
    suspend fun embed(texts: List<String>): EmbedResult {
        val cfg = jobConfig("embed")
        val estimate = texts.sumOf { 1.0 + it.length / 4.0 } / 1_000_000.0
        var last: Exception? = null
        val line = line(ProviderRole.CHAT)
        for (model in listOfNotNull(cfg.model, cfg.fallback).distinct()) {
            recheck(line, ProviderRole.CHAT)
            val quote = quote("embed", model, estimate, line.credential?.keyId)
            val guard = exclusions()
            val allowed = texts.map(guard::clean)
            try {
                return ledger.charge<EmbedResult>(quote, { r ->
                    Charge(quote.copy(provider = r.provider, promptTokens = r.promptTokens,
                        costUsd = if (r.costKnown) r.costUsd else quote.costUsd, latencyMs = r.latencyMs, ok = true), r.costKnown)
                }) {
                    line.client.embed(model, allowed, behaviour().models.provider)
                }.also { recheckForgotten(guard, allowed) }
            } catch (e: LlmException) {
                last = e
                if (e.status == 401 || e.status == 402 || e is ForgottenSinceException) throw e
            }
        }
        throw last ?: LlmException("No embedding model configured")
    }

    /**
     * One picture through [model], counted against the day's cap like any call and logged as "image_gen" with its
     * cost. When OpenRouter didn't say, the per-image limit stays held until the cost is known. The hard stop on price
     * is ImageMaker's job; this only makes and logs the call.
     */
    suspend fun generateImage(model: String, prompt: String, references: List<String>, cfg: ImageGenConfig): ImageResult {
        // Pictures have no role of their own; they use the Chat key.
        val line = line(ProviderRole.CHAT)
        recheck(line, ProviderRole.CHAT)
        val quote = quote("image_gen", model, cfg.maxUsdPerImage, line.credential?.keyId)
        val guard = exclusions()
        val allowed = guard.clean(prompt)
        return ledger.charge<ImageResult>(quote, { r ->
            Charge(quote.copy(model = r.model, provider = r.provider, costUsd = r.costUsd ?: quote.costUsd,
                latencyMs = r.latencyMs, ok = true), r.costUsd != null, r.generationId)
        }) {
            line.client.generateImage(model, allowed, references, cfg.resolution, cfg.quality, cfg.maxUsdPerImage)
        }.also { recheckForgotten(guard, listOf(allowed)) }
    }

    /** What OpenRouter charged for a generation, when the picture's own reply didn't say. */
    suspend fun generationCost(id: String): Double? =
        billing(ledger.beingChecked().firstOrNull { it.generationId == id })?.generationCost(id)?.also { ledger.settle(id, it) }

    /** A model's listed endpoints (prices included), for the picture price check. */
    suspend fun endpointsOf(model: String): List<EndpointInfo> = line(ProviderRole.CHAT).client.endpoints(model)

    /**
     * The reply job's settings for a one-word check: reasoning off (as the reply job sends it, or off when it sends
     * nothing), room for 64 tokens, and the usual memory of models that insist on reasoning. Round 2 item 1: the old
     * check left reasoning on with 16 tokens, so a reasoning model used them all up and the check always failed.
     */
    private fun checkConfig(): JobConfig {
        val c = jobConfig("compose")
        return c.copy(maxTokens = CHECK_TOKENS, temperature = 0.0, reasoning = c.reasoning ?: REASONING_OFF)
    }

    /** A one-word zero-retention call through the reply job's models (or [model] alone), logged as "check". */
    suspend fun checkReply(model: String? = null, via: OpenRouterClient? = null): LlmResult {
        val cfg = checkConfig()
        return runChain("check", cfg, plan("compose", model), CHECK_MESSAGES, cfg.maxTokens, via)
    }

    /** A tiny zero-retention call to check that a model is reachable; returns the provider that served it. */
    suspend fun ping(model: String): Result<LlmResult> = try {
        Result.success(checkReply(model))
    } catch (e: kotlinx.coroutines.CancellationException) {
        throw e
    } catch (e: Exception) {
        Result.failure(e)
    }

    /**
     * Checks the key first, with OpenRouter's own key endpoint (free, no model involved), then the reply model
     * through the normal path. A model that doesn't answer never makes a good key look bad.
     */
    suspend fun checkKey(role: ProviderRole = ProviderRole.CHAT): KeyCheck {
        val line = try { line(role) } catch (_: NoProviderException) { return KeyCheck.NoKey }
        return checkWith(line.client)
    }

    /**
     * Round 4, A-D3 (D7): validates [candidate] (both the key endpoint and the reply-model probe) without
     * reading or changing the active vault/client. Nothing is promoted or saved here.
     */
    suspend fun checkCandidate(candidate: String): KeyCheck {
        val key = candidate.trim()
        if (key.isEmpty()) return KeyCheck.NoKey
        return checkWith(client.withKey(key))
    }

    private suspend fun checkWith(via: OpenRouterClient): KeyCheck {
        if (!via.hasKey()) return KeyCheck.NoKey
        var keyProblem: String? = null
        val info = try {
            via.keyInfo()
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: LlmException) {
            when (e.status) {
                401, 403 -> return KeyCheck.BadKey("OpenRouter didn't accept this key. Check that all of it was copied.")
                402 -> return KeyCheck.NoCredit("The key works, but the account has no credit left.")
                0 -> return KeyCheck.NoKey
                else -> { keyProblem = e.message; null }
            }
        } catch (_: IOException) {
            return KeyCheck.Offline("Couldn't reach OpenRouter. Check the phone's connection.")
        }
        if (info?.limitRemaining != null && info.limitRemaining <= 0.0)
            return KeyCheck.NoCredit("The key works, but its own spending limit is used up.")
        val reply = try {
            Result.success(checkReply(via = via))
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
        val failure = reply.exceptionOrNull()
        if (failure is LlmException && (failure.status == 401 || failure.status == 403))
            return KeyCheck.BadKey("OpenRouter didn't accept this key. Check that all of it was copied.")
        if (failure is LlmException && failure.status == 402)
            return KeyCheck.NoCredit("The key works, but the account has no credit left.")
        if (info == null && failure != null) {
            return if (failure !is LlmException && failure is IOException) KeyCheck.Offline("Couldn't reach OpenRouter. Check the phone's connection.")
            else KeyCheck.Unsure("OpenRouter didn't confirm the key just now (${keyProblem ?: failure.message ?: "no reason given"}).")
        }
        return KeyCheck.KeyOk(info, reply.getOrNull(), failure?.let { modelProblem(it) })
    }

    private fun modelProblem(e: Throwable): String = when (e) {
        is CapReachedException -> "today's spending cap is reached, so the reply model wasn't tried"
        else -> "the reply model didn't answer just now (${e.message ?: "no reason given"})"
    }

    companion object {
        const val KEY_NO_PRIVATE = "router.no_private."
        /** Set when a pool model had no zero-retention endpoint under the price ceiling; cleared by its next success. */
        const val KEY_OVER_PRICE = "router.over_price."
        const val CHECK_TOKENS = 64
        val CHECK_MESSAGES = listOf(ChatMessage("user", "Reply with the single word: ok"))
        val REASONING_OFF: JsonObject = buildJsonObject { put("enabled", false) }
        const val KEY_REASONING_MANDATORY = "router.reasoning_mandatory."
        /** Extra output tokens a model that must reason gets for it, on top of the job's own limit. */
        const val REASONING_ALLOWANCE = 1200
        val LOW_REASONING: JsonObject = buildJsonObject { put("effort", "low") }
        const val KEY_CYCLE = "router.cycle."
    }
}
