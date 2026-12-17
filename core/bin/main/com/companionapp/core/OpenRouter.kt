package com.companionapp.core

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import java.util.concurrent.TimeUnit

/** One message to the model. [imageDataUrl] adds a picture (a data: URL) for models that read images. */
data class ChatMessage(val role: String, val content: String, val imageDataUrl: String? = null)

data class LlmResult(
    val text: String,
    val model: String,
    val provider: String?,
    val promptTokens: Int,
    val completionTokens: Int,
    val cachedTokens: Int,
    val costUsd: Double,
    val latencyMs: Long,
)

data class EmbedResult(
    val vectors: List<FloatArray>,
    val model: String,
    val provider: String?,
    val promptTokens: Int,
    val costUsd: Double,
    val latencyMs: Long,
)

class LlmException(message: String, val status: Int = 0, val body: String? = null) : IOException(message)
class CapReachedException(val spent: Double, val cap: Double) :
    IOException("Today's spending cap of $" + "%.2f".format(cap) + " is reached")

/** One chat-completions call to OpenRouter. Knows nothing about jobs, caps or logging. */
open class OpenRouterClient(
    private val apiKey: () -> String?,
    private val baseUrl: String = "https://openrouter.ai/api/v1",
    private val http: OkHttpClient = defaultHttp(),
) {
    open suspend fun chat(
        model: String,
        messages: List<ChatMessage>,
        maxTokens: Int,
        temperature: Double,
        policy: ProviderPolicy,
        reasoning: JsonObject?,
    ): LlmResult = withContext(Dispatchers.IO) {
        val key = apiKey() ?: throw LlmException("No OpenRouter key is set")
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
            put("provider", buildJsonObject {
                // Zero retention is not a setting: a behaviour release can't turn it off.
                put("zdr", true)
                put("data_collection", "deny")
                put("allow_fallbacks", policy.allowFallbacks)
                policy.sort?.let { put("sort", it) }
            })
            if (reasoning != null) put("reasoning", reasoning)
        }
        val req = Request.Builder()
            .url("$baseUrl/chat/completions")
            .header("Authorization", "Bearer $key")
            .header("X-Title", "Companion")
            .post(body.toString().toRequestBody("application/json".toMediaType()))
            .build()
        val started = System.currentTimeMillis()
        http.newCall(req).execute().use { resp ->
            val text = resp.body?.string().orEmpty()
            val latency = System.currentTimeMillis() - started
            if (!resp.isSuccessful) throw LlmException(errorMessage(resp.code, text, model), resp.code, text)
            val json = runCatching { lenientJson.parseToJsonElement(text).jsonObject }
                .getOrElse { throw LlmException("Unreadable reply from OpenRouter", resp.code, text) }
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
            )
        }
    }

    /** Embeds [inputs] with [model]; vectors come back in input order. */
    open suspend fun embed(model: String, inputs: List<String>, policy: ProviderPolicy): EmbedResult = withContext(Dispatchers.IO) {
        val key = apiKey() ?: throw LlmException("No OpenRouter key is set")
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
            .post(body.toString().toRequestBody("application/json".toMediaType()))
            .build()
        val started = System.currentTimeMillis()
        http.newCall(req).execute().use { resp ->
            val text = resp.body?.string().orEmpty()
            val latency = System.currentTimeMillis() - started
            if (!resp.isSuccessful) throw LlmException(errorMessage(resp.code, text, model), resp.code, text)
            val json = runCatching { lenientJson.parseToJsonElement(text).jsonObject }
                .getOrElse { throw LlmException("Unreadable reply from OpenRouter", resp.code, text) }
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
                usage?.get("prompt_tokens").asInt(), (usage?.get("cost") as? JsonPrimitive)?.doubleOrNull ?: 0.0, latency)
        }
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

/** In-flight estimates and actual charges share one admission lock. */
internal class CallBudget(
    private val spent: (Long) -> Double,
    private val cap: () -> Double,
    private val startOfToday: () -> Long,
    private val record: (CostEntry) -> Unit,
) {
    private val inFlight = mutableMapOf<Any, Double>()
    private val unrecorded = mutableListOf<CostEntry>()

    suspend fun <T> charge(estimate: Double, entry: (T) -> CostEntry, request: suspend () -> T): T {
        val reservation = Any()
        synchronized(inFlight) {
            val today = startOfToday()
            unrecorded.removeAll { it.at < today }
            val limit = cap()
            if (limit > 0) {
                val committed = spent(today) + unrecorded.sumOf { it.costUsd }
                val admitted = committed + inFlight.values.sum()
                if (admitted >= limit || admitted + estimate > limit) throw CapReachedException(committed, limit)
            }
            inFlight[reservation] = estimate
        }
        try {
            val result = request()
            val cost = entry(result)
            synchronized(inFlight) {
                try {
                    record(cost)
                } catch (e: Exception) {
                    // The provider already billed this request. Count it even if the log write fails.
                    unrecorded += cost
                    throw e
                } finally {
                    inFlight.remove(reservation)
                }
            }
            return result
        } finally {
            synchronized(inFlight) { inFlight.remove(reservation) }
        }
    }
}

/**
 * The shell's router: picks each job's model from the behaviour layer and the phone's settings,
 * refuses calls past the day's cap, falls back once, and logs cost and speed for every call.
 */
class Router(
    private val client: OpenRouterClient,
    private val store: Store,
    private val behaviour: () -> Behaviour,
    private val settings: () -> UserSettings,
    private val clock: Clock,
) {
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
    fun chain(job: String, modelOverride: String? = null): List<String> {
        if (modelOverride != null) return listOf(modelOverride)
        val cfg = jobConfig(job)
        // A model pinned in settings wins over the default cycle; the cycle only applies when nothing is pinned.
        val pinned = when (job) {
            "compose" -> settings().replyModel
            "read" -> settings().readModel
            else -> settings().jobModels[job]
        }
        val pick = if (pinned.isNullOrBlank()) cyclePick(job) else null
        return (listOfNotNull(pick, cfg.model, cfg.fallback) + cfg.fallbacks).filter { it.isNotBlank() }.distinct()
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
        return e.status == 404 && ("no endpoints" in b || "data policy" in b || "zdr" in b)
    }

    /** Models that recently had no provider left that keeps nothing, so you can pick another. */
    fun privacyWarnings(withinDays: Int = 7): List<String> {
        val since = clock.now() - withinDays * 86_400_000L
        val models = behaviour().models.jobs.values.flatMap { listOfNotNull(it.model, it.fallback) + it.fallbacks } +
            settings().cycleModels.values.flatten() + listOfNotNull(settings().replyModel, settings().readModel) + settings().jobModels.values
        return models.distinct().filter { (store.get(KEY_NO_PRIVATE + it)?.toLongOrNull() ?: 0L) >= since }
    }

    fun dailyCap(): Double = settings().dailyCapUsd ?: behaviour().models.dailyCapUsd
    fun spentToday(): Double = store.costSince(clock.startOfToday())

    private val budget = CallBudget(store::costSince, ::dailyCap, { clock.startOfToday() }, store::addCost)

    // Admission estimates only; providers report the actual charge after the request.
    private fun chatEstimate(messages: List<ChatMessage>, maxTokens: Int): Double {
        val input = messages.sumOf { 4.0 + it.content.length / 4.0 + if (it.imageDataUrl != null) 2_000.0 else 0.0 }
        return (input * 10.0 + maxTokens.coerceAtLeast(0) * 30.0) / 1_000_000.0
    }

    suspend fun call(
        job: String,
        messages: List<ChatMessage>,
        modelOverride: String? = null,
        maxTokensOverride: Int? = null,
    ): LlmResult {
        val cfg = jobConfig(job)
        val models = chain(job, modelOverride)
        var last: Exception? = null
        for (model in models) {
            try {
                return attempt(job, model, messages, maxTokensOverride ?: cfg.maxTokens, cfg).also { store.put(KEY_NO_PRIVATE + model, null) }
            } catch (e: LlmException) {
                last = e
                if (e.status == 401 || e.status == 402) throw e
                if (noPrivateProvider(e)) store.put(KEY_NO_PRIVATE + model, clock.now().toString())
            }
        }
        throw last ?: LlmException("No model to call for $job")
    }

    private suspend fun attempt(job: String, model: String, messages: List<ChatMessage>, maxTokens: Int, cfg: JobConfig): LlmResult {
        val policy = behaviour().models.provider
        val started = clock.now()
        val mandatory = store.get(KEY_REASONING_MANDATORY + model) != null
        val estimatedTokens = if (mandatory || cfg.reasoning != null) maxTokens + REASONING_ALLOWANCE else maxTokens
        return try {
            budget.charge<LlmResult>(chatEstimate(messages, estimatedTokens), entry = { r ->
                CostEntry(at = started, job = job, model = r.model, provider = r.provider, promptTokens = r.promptTokens,
                    completionTokens = r.completionTokens, cachedTokens = r.cachedTokens, costUsd = r.costUsd,
                    latencyMs = r.latencyMs, ok = true)
            }) {
                try {
                    if (mandatory) client.chat(model, messages, maxTokens + REASONING_ALLOWANCE, cfg.temperature, policy, LOW_REASONING)
                    else client.chat(model, messages, maxTokens, cfg.temperature, policy, cfg.reasoning)
                } catch (e: LlmException) {
                    // Some endpoints refuse to switch reasoning off. Leaving the switch out turns it fully on, which
                    // can use the whole token budget and leave an empty reply, so ask for low effort with room for it.
                    if (!mandatory && cfg.reasoning != null && e.status == 400 && (e.body ?: "").contains("reasoning", ignoreCase = true)) {
                        store.put(KEY_REASONING_MANDATORY + model, clock.now().toString())
                        client.chat(model, messages, maxTokens + REASONING_ALLOWANCE, cfg.temperature, policy, LOW_REASONING)
                    } else throw e
                }
            }
        } catch (e: LlmException) {
            store.addCost(
                CostEntry(at = started, job = job, model = model, provider = null, promptTokens = 0, completionTokens = 0,
                    cachedTokens = 0, costUsd = 0.0, latencyMs = clock.now() - started, ok = false, error = e.message)
            )
            throw e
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
        for (model in listOfNotNull(cfg.model, cfg.fallback).distinct()) {
            val started = clock.now()
            try {
                return budget.charge<EmbedResult>(estimate, entry = { r ->
                    CostEntry(at = started, job = "embed", model = model, provider = r.provider,
                        promptTokens = r.promptTokens, completionTokens = 0, cachedTokens = 0, costUsd = r.costUsd,
                        latencyMs = r.latencyMs, ok = true)
                }) {
                    client.embed(model, texts, behaviour().models.provider)
                }
            } catch (e: LlmException) {
                store.addCost(CostEntry(at = started, job = "embed", model = model, provider = null, promptTokens = 0,
                    completionTokens = 0, cachedTokens = 0, costUsd = 0.0, latencyMs = clock.now() - started, ok = false,
                    error = e.message))
                last = e
                if (e.status == 401 || e.status == 402) throw e
            }
        }
        throw last ?: LlmException("No embedding model configured")
    }

    /** A tiny zero-retention call to check that a model is reachable; returns the provider that served it. */
    suspend fun ping(model: String): Result<LlmResult> = runCatching {
        val started = clock.now()
        val messages = listOf(ChatMessage("user", "Reply with the single word: ok"))
        budget.charge<LlmResult>(chatEstimate(messages, 16), entry = { r ->
            CostEntry(at = started, job = "check", model = r.model, provider = r.provider,
                promptTokens = r.promptTokens, completionTokens = r.completionTokens, cachedTokens = r.cachedTokens,
                costUsd = r.costUsd, latencyMs = r.latencyMs, ok = true)
        }) {
            client.chat(model, messages, 16, 0.0, behaviour().models.provider, null)
        }
    }

    companion object {
        const val KEY_NO_PRIVATE = "router.no_private."
        const val KEY_REASONING_MANDATORY = "router.reasoning_mandatory."
        /** Extra output tokens a model that must reason gets for it, on top of the job's own limit. */
        const val REASONING_ALLOWANCE = 1200
        val LOW_REASONING: JsonObject = buildJsonObject { put("effort", "low") }
        const val KEY_CYCLE = "router.cycle."
    }
}
