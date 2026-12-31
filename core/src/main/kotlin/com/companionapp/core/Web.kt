package com.companionapp.core

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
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
import kotlin.coroutines.coroutineContext

data class WebResult(
    val title: String,
    val url: String,
    val snippet: String,
    val summary: String,
    val siteName: String?,
    val icon: String?,
    val date: String?,
    /** 0 to 3; 1.5 and up is high quality in DeepSeek's scale. */
    val score: Double,
    val authority: Int,
)

data class WebPage(val url: String, val title: String, val content: String)

class WebException(message: String, val status: Int = 0) : IOException(message)

/**
 * Web search and page reading, behind one small interface so the service can be swapped
 * (DeepSeek's Search API today; Brave or another later) without touching the scout.
 */
interface WebSearch {
    /** Shown in the cost log. */
    val name: String
    /** The [ProviderService] behind it, for the cost log; blank for one that isn't listed. */
    val serviceId: String get() = ""
    /** Price per billed request, in dollars. */
    val pricePerRequest: Double
    suspend fun search(query: String, count: Int): List<WebResult>
    /** The page as text, or null when it couldn't be read. */
    suspend fun fetch(url: String): WebPage?
}

/** DeepSeek's Search and Fetch APIs: $0.75 per 1,000 successful requests, billed only when something comes back. */
class DeepSeekWeb(
    private val apiKey: () -> String?,
    private val baseUrl: String = "https://api.deepseek.com/v1/tools",
    private val http: OkHttpClient = defaultHttp(),
) : WebSearch {
    override val name = "deepseek-search"
    override val serviceId = ProviderServices.DEEPSEEK.id
    override val pricePerRequest = 0.00075

    private suspend fun post(path: String, body: JsonObject): Pair<Int, String> {
        val key = apiKey()?.trim()?.takeIf { it.isNotEmpty() } ?: throw WebException("No DeepSeek key is set")
        val req = Request.Builder().url("$baseUrl/$path")
            .header("Authorization", "Bearer $key")
            .post(body.toString().toRequestBody("application/json".toMediaType()).trackedBy(coroutineContext[CallAttempt]))
            .build()
        http.newCall(req).execute().use { return it.code to it.body?.string().orEmpty() }
    }

    private fun fail(code: Int, text: String): Nothing {
        val msg = runCatching { lenientJson.parseToJsonElement(text).jsonObject["error"]?.jsonObject?.get("message").asText() }
            .getOrNull().orEmpty()
        throw WebException(when (code) {
            401 -> "DeepSeek didn't accept the key (401)"
            402 -> "The DeepSeek account is out of balance (402)"
            429 -> "DeepSeek search is busy (429)"
            else -> "DeepSeek search error $code" + if (msg.isNotBlank()) ": $msg" else ""
        }, code)
    }

    override suspend fun search(query: String, count: Int): List<WebResult> = withContext(Dispatchers.IO) {
        val (code, text) = post("search", buildJsonObject {
            put("query", query.take(128))
            put("count", count.coerceIn(1, 50))
        })
        if (code != 200) fail(code, text)
        val arr = runCatching { lenientJson.parseToJsonElement(text).jsonObject["results"] as? JsonArray }.getOrNull()
            ?: return@withContext emptyList()
        arr.mapNotNull { el ->
            val o = el as? JsonObject ?: return@mapNotNull null
            fun s(k: String) = o[k].asText()
            val url = s("url")
            if (!url.startsWith("https://")) return@mapNotNull null
            WebResult(s("title"), url, s("snippet"), s("summary"), s("site_name").ifBlank { null }, s("site_icon").ifBlank { null },
                s("date").ifBlank { null }, (o["rerank_score"] as? JsonPrimitive)?.doubleOrNull ?: 0.0,
                (o["authority"] as? JsonPrimitive)?.intOrNull ?: -1)
        }
    }

    override suspend fun fetch(url: String): WebPage? = withContext(Dispatchers.IO) {
        val (code, text) = post("fetch", buildJsonObject { put("url", url) })
        if (code == 404 || code == 403) return@withContext null
        if (code != 200) fail(code, text)
        val o = runCatching { lenientJson.parseToJsonElement(text).jsonObject }.getOrNull() ?: return@withContext null
        val content = o["content"].asText()
        if (content.isBlank()) null else WebPage(url, o["title"].asText(), content)
    }

    companion object {
        fun defaultHttp(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS).readTimeout(45, TimeUnit.SECONDS).callTimeout(60, TimeUnit.SECONDS).build()
    }
}

@Serializable
data class LinkPreview(
    val url: String,
    val title: String = "",
    val description: String = "",
    val site: String = "",
    val image: String? = null,
    /** The link itself is a picture. */
    val isImage: Boolean = false,
    val fetchedAt: Long = 0,
    val ok: Boolean = true,
)

/**
 * Previews links by asking the site itself from the phone, the way a messaging app does: only
 * the page's title, description and picture are read. No search service sees the link.
 */
class LinkPreviewer(
    private val store: Store,
    private val clock: Clock,
    http: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(8, TimeUnit.SECONDS).readTimeout(10, TimeUnit.SECONDS).callTimeout(15, TimeUnit.SECONDS)
        .followRedirects(true).build(),
) {
    // Starting from HTTPS, disallow scheme changes on every hop, even with an injected client.
    private val http = http.newBuilder().followSslRedirects(false).build()

    fun cached(url: String): LinkPreview? = store.record(K_PREVIEW, url.take(500))
        ?.let { runCatching { lenientJson.decodeFromString(LinkPreview.serializer(), it) }.getOrNull() }

    fun save(p: LinkPreview) = store.putRecord(K_PREVIEW, p.url.take(500), lenientJson.encodeToString(LinkPreview.serializer(), p))

    suspend fun preview(url: String): LinkPreview? {
        cached(url)?.let { if (it.ok || clock.now() - it.fetchedAt < 86_400_000L) return it.takeIf { p -> p.ok } }
        val p = withContext(Dispatchers.IO) { runCatching { load(url) }.getOrNull() }
            ?: LinkPreview(url, fetchedAt = clock.now(), ok = false)
        save(p)
        return p.takeIf { it.ok }
    }

    private fun load(url: String): LinkPreview {
        // Encrypted links only: a plain http:// fetch would show the page you shared to anyone on the network.
        if (!url.startsWith("https://", ignoreCase = true)) throw IOException("not an https link")
        if (looksLikeImage(url)) return LinkPreview(url, isImage = true, image = url, site = host(url), fetchedAt = clock.now())
        val req = Request.Builder().url(url)
            .header("User-Agent", "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Mobile Safari/537.36")
            .header("Accept", "text/html,image/*;q=0.8")
            .build()
        http.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) throw IOException("status ${resp.code}")
            val type = resp.header("Content-Type").orEmpty()
            if (type.startsWith("image/")) return LinkPreview(url, isImage = true, image = url, site = host(url), fetchedAt = clock.now())
            val source = resp.body?.source() ?: throw IOException("empty")
            source.request(MAX_BYTES)
            val html = source.buffer.snapshot(minOf(source.buffer.size, MAX_BYTES).toInt()).utf8()
            return parse(url, html).copy(fetchedAt = clock.now())
        }
    }

    companion object {
        const val K_PREVIEW = "preview"
        private const val MAX_BYTES = 256L * 1024

        val urlRegex = Regex("""https?://[^\s<>"')\]]+""")

        fun urlsIn(text: String): List<String> = urlRegex.findAll(text).map { it.value.trimEnd('.', ',', '!', '?', ';', ':') }.toList()

        fun looksLikeImage(url: String) =
            Regex("""\.(jpe?g|png|gif|webp)(\?.*)?$""", RegexOption.IGNORE_CASE).containsMatchIn(url.substringBefore('#'))

        fun host(url: String) = runCatching { java.net.URI(url).host.orEmpty().removePrefix("www.") }.getOrDefault("")

        private fun meta(html: String, key: String): String? {
            val patterns = listOf(
                Regex("""<meta[^>]+(?:property|name)\s*=\s*["']$key["'][^>]*content\s*=\s*["']([^"']*)["']""", RegexOption.IGNORE_CASE),
                Regex("""<meta[^>]+content\s*=\s*["']([^"']*)["'][^>]*(?:property|name)\s*=\s*["']$key["']""", RegexOption.IGNORE_CASE),
            )
            return patterns.firstNotNullOfOrNull { it.find(html)?.groupValues?.get(1) }?.let(::unescape)?.trim()?.ifBlank { null }
        }

        private fun unescape(s: String) = s.replace("&amp;", "&").replace("&quot;", "\"").replace("&#39;", "'")
            .replace("&#x27;", "'").replace("&lt;", "<").replace("&gt;", ">").replace("&nbsp;", " ")

        fun parse(url: String, html: String): LinkPreview {
            val title = meta(html, "og:title") ?: meta(html, "twitter:title")
                ?: Regex("""<title[^>]*>([^<]*)</title>""", RegexOption.IGNORE_CASE).find(html)?.groupValues?.get(1)?.let(::unescape)?.trim()
                ?: ""
            val desc = meta(html, "og:description") ?: meta(html, "description") ?: meta(html, "twitter:description") ?: ""
            val image = (meta(html, "og:image") ?: meta(html, "twitter:image"))?.let { resolve(url, it) }
            val site = meta(html, "og:site_name") ?: host(url)
            return LinkPreview(url, title.take(200), desc.take(400), site.take(80), image)
        }

        private fun resolve(base: String, ref: String): String? = runCatching { java.net.URI(base).resolve(ref).toString() }
            .getOrNull()?.takeIf { it.startsWith("http") }
    }
}
