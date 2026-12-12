package com.companionapp

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.net.Uri
import android.util.LruCache
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.util.concurrent.TimeUnit

/** Photos you send (kept in the app's own storage) and pictures from links (fetched straight from the site). */
object Images {
    private const val MAX_SIDE = 1024
    private const val MAX_REMOTE_BYTES = 4L * 1024 * 1024

    fun dir(context: Context) = File(context.filesDir, "images").apply { mkdirs() }

    /** Copies a picked photo into the app, scaled to at most 1024 px and saved as JPEG. Returns its path. */
    suspend fun save(context: Context, uri: Uri): String = withContext(Dispatchers.IO) {
        val src = ImageDecoder.createSource(context.contentResolver, uri)
        val bmp = ImageDecoder.decodeBitmap(src) { decoder, info, _ ->
            val w = info.size.width; val h = info.size.height
            val scale = minOf(1.0, MAX_SIDE.toDouble() / maxOf(w, h))
            decoder.setTargetSize((w * scale).toInt().coerceAtLeast(1), (h * scale).toInt().coerceAtLeast(1))
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
        }
        val f = File(dir(context), "${System.currentTimeMillis()}.jpg")
        f.outputStream().use { bmp.compress(Bitmap.CompressFormat.JPEG, 85, it) }
        f.absolutePath
    }

    fun read(context: Context, path: String): ByteArray? {
        val f = File(path)
        // Only files inside the app's own image folder.
        if (!f.canonicalPath.startsWith(dir(context).canonicalPath) || !f.exists()) return null
        return f.readBytes()
    }

    private val cache = object : LruCache<String, Bitmap>(24 * 1024 * 1024) {
        override fun sizeOf(key: String, value: Bitmap) = value.byteCount
    }

    private val http = OkHttpClient.Builder().connectTimeout(8, TimeUnit.SECONDS).readTimeout(12, TimeUnit.SECONDS)
        .callTimeout(20, TimeUnit.SECONDS).build()

    suspend fun local(path: String, maxSide: Int = 600): Bitmap? = cache.get("f:$path") ?: withContext(Dispatchers.IO) {
        runCatching {
            val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(path, o)
            val sample = generateSequence(1) { it * 2 }.first { maxOf(o.outWidth, o.outHeight) / it <= maxSide * 2 }
            BitmapFactory.decodeFile(path, BitmapFactory.Options().apply { inSampleSize = sample })
        }.getOrNull()?.also { cache.put("f:$path", it) }
    }

    suspend fun remote(url: String, maxSide: Int = 600): Bitmap? = cache.get("u:$url") ?: withContext(Dispatchers.IO) {
        runCatching {
            if (!url.startsWith("https://") && !url.startsWith("http://")) return@runCatching null
            http.newCall(Request.Builder().url(url).header("User-Agent", "Mozilla/5.0 (Android) CompanionApp").build()).execute().use { r ->
                val body = r.body ?: return@use null
                if (!r.isSuccessful || (body.contentLength() > MAX_REMOTE_BYTES)) return@use null
                val bytes = body.source().let { s -> s.request(MAX_REMOTE_BYTES); s.buffer.readByteArray(minOf(s.buffer.size, MAX_REMOTE_BYTES)) }
                val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeByteArray(bytes, 0, bytes.size, o)
                if (o.outWidth <= 0) return@use null
                val sample = generateSequence(1) { it * 2 }.first { maxOf(o.outWidth, o.outHeight) / it <= maxSide * 2 }
                BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = sample })
            }
        }.getOrNull()?.also { cache.put("u:$url", it) }
    }
}
