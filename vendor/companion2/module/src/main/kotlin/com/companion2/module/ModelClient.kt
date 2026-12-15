package com.companion2.module

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import java.util.concurrent.TimeUnit

/** One completion call to the module's model. The module owns its key and its spend, not the app's. */
interface ModelClient {
    suspend fun complete(model: String, system: String, messages: List<String>, maxTokens: Int, temperature: Double): ModelReply
}

data class ModelReply(
    val text: String,
    val promptTokens: Int,
    val completionTokens: Int,
    val costUsd: Double,
    val latencyMs: Long,
)

/**
 * A model call failed. [reason] is a short classification (error code or HTTP class), never the
 * raw upstream body. [debugBody] is populated only when the client was built with
 * `captureDebugBodies = true`.
 */
class ModelException(
    message: String,
    val status: Int = 0,
    val reason: String? = null,
    val debugBody: String? = null,
) : IOException(message)

/**
 * OpenRouter's chat-completions endpoint. The module calls OpenRouter with its own key and never
 * talks to a vendor directly (owner decision 4). Knows nothing about sessions, gates or the boundary.
 */
class OpenRouterClient(
    private val apiKey: () -> String?,
    private val baseUrl: String = ModelPolicy.DEFAULT.openRouterBaseUrl,
    private val captureDebugBodies: Boolean = false,
    private val http: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(30, TimeUnit.SECONDS)
        .readTimeout(120, TimeUnit.SECONDS)
        .build(),
) : ModelClient {

    override suspend fun complete(
        model: String,
        system: String,
        messages: List<String>,
        maxTokens: Int,
        temperature: Double,
    ): ModelReply = withContext(Dispatchers.IO) {
        val key = apiKey() ?: throw ModelException("No module key is set")
        val body = buildJsonObject {
            put("model", model)
            put("messages", buildJsonArray {
                add(buildJsonObject { put("role", "system"); put("content", system) })
                for (m in messages) add(buildJsonObject { put("role", "user"); put("content", m) })
            })
            put("max_tokens", maxTokens)
            put("temperature", temperature)
        }.toString()
        val started = System.currentTimeMillis()
        val call = http.newCall(
            Request.Builder()
                .url("${baseUrl.trimEnd('/')}/chat/completions")
                .header("Authorization", "Bearer $key")
                .post(body.toRequestBody("application/json".toMediaType()))
                .build()
        )
        call.execute().use { res ->
            val text = res.body?.string().orEmpty()
            if (!res.isSuccessful) {
                throw ModelException(
                    message = "OpenRouter call failed: HTTP ${res.code}",
                    status = res.code,
                    reason = classifyReason(text, res.code),
                    debugBody = if (captureDebugBodies) text else null,
                )
            }
            val o = contractJson.parseToJsonElement(text).jsonObject
            val content = o["choices"]?.let {
                contractJson.decodeFromJsonElement(
                    kotlinx.serialization.builtins.ListSerializer(kotlinx.serialization.json.JsonObject.serializer()),
                    it,
                )
            }?.firstOrNull()?.get("message")?.jsonObject?.get("content")?.jsonPrimitive?.contentOrNull
                ?: throw ModelException(
                    message = "OpenRouter reply had no message content",
                    status = res.code,
                    reason = "no_message_content",
                    debugBody = if (captureDebugBodies) text else null,
                )
            val usage = o["usage"]?.jsonObject
            val prompt = usage?.get("prompt_tokens")?.jsonPrimitive?.intOrNull ?: 0
            val completion = usage?.get("completion_tokens")?.jsonPrimitive?.intOrNull ?: 0
            val cost = usage?.get("cost")?.jsonPrimitive?.doubleOrNull ?: -1.0
            ModelReply(
                text = content,
                promptTokens = prompt,
                completionTokens = completion,
                costUsd = cost,
                latencyMs = System.currentTimeMillis() - started,
            )
        }
    }

    private fun classifyReason(body: String, status: Int): String {
        val code = extractErrorCode(body)
        if (code != null) return code.take(120)
        return when (status) {
            400 -> "bad_request"
            401 -> "unauthorized"
            403 -> "forbidden"
            404 -> "not_found"
            429 -> "rate_limited"
            in 500..599 -> "server_error"
            else -> "http_$status"
        }
    }

    private fun extractErrorCode(body: String): String? {
        val trimmed = body.trim()
        if (trimmed.isEmpty()) return null
        return try {
            val obj = contractJson.parseToJsonElement(trimmed).jsonObject
            val errObj = obj["error"]?.jsonObject
            val code = errObj?.get("code")?.jsonPrimitive?.contentOrNull
            val type = errObj?.get("type")?.jsonPrimitive?.contentOrNull
            val topCode = obj["code"]?.jsonPrimitive?.contentOrNull
            val topType = obj["type"]?.jsonPrimitive?.contentOrNull
            (code ?: type ?: topCode ?: topType)?.takeIf { it.isNotBlank() }
        } catch (_: Exception) {
            null
        }
    }
}