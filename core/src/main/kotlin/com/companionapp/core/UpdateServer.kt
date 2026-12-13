package com.companionapp.core

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import java.security.KeyFactory
import java.security.MessageDigest
import java.security.PublicKey
import java.security.Signature
import java.security.spec.X509EncodedKeySpec
import java.util.Base64

/**
 * What a server publishes for one channel: `<base>/<channel>/manifest.json`, its detached signature
 * `manifest.json.sig` (ECDSA P-256 over SHA-256, DER), and the bundle it names. The phone checks the signature
 * against the keys built into the app before it reads a single field, so the server only has to serve files.
 */
@Serializable
data class ReleaseManifest(
    val format: Int = 1,
    val channel: String = "stable",
    val version: Int,
    /** Oldest app build this release works with; older apps leave it alone until they're updated. */
    val minAppBuild: Int = 0,
    /** Path of the bundle, relative to the channel folder ("bundles/behaviour-v8.json"). */
    val bundle: String,
    val sha256: String,
    val size: Long,
    val publishedAt: String = "",
    /** Versions withdrawn by the publisher. Phones using one go back to the one before, or to the app's own copy. */
    val revoked: List<Int> = emptyList(),
)

/** Signing helpers shared by the app and the tests. The publisher signs with openssl (scripts/publish_behaviour.py). */
object UpdateSignature {
    /** Reads a public key in PEM ("-----BEGIN PUBLIC KEY-----"), as `openssl ec -pubout` writes it. */
    fun publicKey(pem: String): PublicKey {
        val body = pem.lineSequence().filter { it.isNotBlank() && !it.startsWith("-----") }.joinToString("").trim()
        return KeyFactory.getInstance("EC").generatePublic(X509EncodedKeySpec(Base64.getDecoder().decode(body)))
    }

    /** True when [sig] is a valid signature of [data] by any of [keys]. */
    fun verify(data: ByteArray, sig: ByteArray, keys: List<PublicKey>): Boolean = keys.any { key ->
        runCatching {
            Signature.getInstance("SHA256withECDSA").run { initVerify(key); update(data); verify(sig) }
        }.getOrDefault(false)
    }

    fun sha256Hex(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }

    /** Paths a bundle may hold. Anything else is refused, so a bundle can only carry prompts and dials. */
    val ALLOWED_PATH = Regex("""^(VERSION|MIN_APP_BUILD|prompts/[a-z0-9_]+\.txt|settings/[a-z0-9_]+\.json)$""")
}

/**
 * Reads signed behaviour releases from a server you control. The server is a plain HTTPS folder (a small rented
 * machine, or object storage); it never sees keys or messages, only that a phone asked for the manifest.
 */
class ServerBehaviourSource(
    private val baseUrl: () -> String,
    private val trustedKeys: () -> List<PublicKey>,
    private val channel: String = "stable",
    private val http: OkHttpClient = OpenRouterClient.defaultHttp(),
    private val requireHttps: Boolean = true,
    private val maxBundleBytes: Long = 2_000_000,
    private val maxManifestBytes: Long = 64_000,
) : BehaviourSource {
    private var manifest: ReleaseManifest? = null

    private fun url(path: String): String {
        val base = baseUrl().trim().trimEnd('/')
        if (base.isEmpty()) throw SyncException("No update server is set")
        if (requireHttps && !base.startsWith("https://")) throw SyncException("The update server must use https")
        if (!Regex("""^https?://[^\s/?#]+(/[^\s?#]*)?$""").matches(base)) throw SyncException("The update server address doesn't look right")
        return "$base/$channel/$path"
    }

    private fun fetch(path: String, limit: Long): ByteArray {
        val req = Request.Builder().url(url(path)).header("Cache-Control", "no-cache").get().build()
        http.newCall(req).execute().use { res ->
            if (!res.isSuccessful) throw SyncException(if (res.code == 404) "The server has no release yet (404)" else "Update server error ${res.code}", res.code)
            val body = res.body ?: throw SyncException("The server sent nothing")
            val declared = body.contentLength()
            if (declared > limit) throw SyncException("The server sent more than expected")
            val src = body.source()
            if (src.request(limit + 1)) throw SyncException("The server sent more than expected")
            return src.buffer.readByteArray()
        }
    }

    /** Fetches and checks the manifest. Nothing in it is trusted until its signature checks out. */
    private fun loadManifest(): ReleaseManifest {
        val keys = trustedKeys()
        if (keys.isEmpty()) throw SyncException("This build has no update key")
        val bytes = fetch("manifest.json", maxManifestBytes)
        val sig = fetch("manifest.json.sig", 1_000)
        if (!UpdateSignature.verify(bytes, sig, keys)) throw SyncException("The manifest's signature didn't check out")
        val m = runCatching { lenientJson.decodeFromString(ReleaseManifest.serializer(), bytes.toString(Charsets.UTF_8)) }
            .getOrElse { throw SyncException("The manifest can't be read") }
        if (m.format != 1) throw SyncException("The manifest is a newer format (${m.format}); update the app")
        if (m.channel != channel) throw SyncException("The manifest is for channel ${m.channel}")
        if (!Regex("""^bundles/[A-Za-z0-9._-]+\.json$""").matches(m.bundle)) throw SyncException("The manifest names an odd bundle path")
        manifest = m
        return m
    }

    override suspend fun tags(): List<String> = withContext(Dispatchers.IO) {
        listOf("behaviour-v${loadManifest().version}")
    }

    override suspend fun revoked(): Set<String> = manifest?.revoked?.map { "behaviour-v$it" }?.toSet().orEmpty()

    override suspend fun minAppBuild(tag: String): Int? = manifest?.takeIf { "behaviour-v${it.version}" == tag }?.minAppBuild

    override suspend fun files(tag: String): Map<String, String> = withContext(Dispatchers.IO) {
        val m = manifest?.takeIf { "behaviour-v${it.version}" == tag } ?: loadManifest()
        if ("behaviour-v${m.version}" != tag) throw SyncException("The server no longer offers $tag")
        if (m.size > maxBundleBytes) throw SyncException("The bundle is larger than allowed")
        val bytes = fetch(m.bundle, maxBundleBytes)
        if (bytes.size.toLong() != m.size || UpdateSignature.sha256Hex(bytes) != m.sha256.lowercase())
            throw SyncException("The bundle doesn't match its manifest")
        val root = runCatching { lenientJson.parseToJsonElement(bytes.toString(Charsets.UTF_8)) as JsonObject }
            .getOrElse { throw SyncException("The bundle can't be read") }
        if ((root["version"] as? JsonPrimitive)?.intOrNull != m.version) throw SyncException("The bundle's version doesn't match")
        val files = root["files"] as? JsonObject ?: throw SyncException("The bundle has no files")
        if (files.size > 200) throw SyncException("The bundle has too many files")
        files.mapValues { (path, v) ->
            if (!UpdateSignature.ALLOWED_PATH.matches(path)) throw SyncException("The bundle has an unexpected file: $path")
            (v as? JsonPrimitive)?.takeIf { it.isString }?.contentOrNull ?: throw SyncException("The bundle has an unreadable file: $path")
        }
    }
}
