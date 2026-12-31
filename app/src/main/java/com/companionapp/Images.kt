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
    suspend fun save(context: Context, uri: Uri, prefix: String = ""): String = withContext(Dispatchers.IO) {
        val src = ImageDecoder.createSource(context.contentResolver, uri)
        val bmp = ImageDecoder.decodeBitmap(src) { decoder, info, _ ->
            val w = info.size.width; val h = info.size.height
            val scale = minOf(1.0, MAX_SIDE.toDouble() / maxOf(w, h))
            decoder.setTargetSize((w * scale).toInt().coerceAtLeast(1), (h * scale).toInt().coerceAtLeast(1))
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
        }
        val f = File(dir(context), "${prefix}${System.currentTimeMillis()}.jpg")
        f.outputStream().use { bmp.compress(Bitmap.CompressFormat.JPEG, 85, it) }
        f.absolutePath
    }

    /**
     * Writes generated JPEG [bytes] into the images folder under a name like [save]'s, so backups carry it too.
     * Uses a temp sibling and atomic rename so interrupted writes never leave a truncated file in images/.
     * Returns its path, or null when the write failed or there was nothing to write.
     */
    fun saveGenerated(context: Context, bytes: ByteArray, prefix: String = "gen_"): String? {
        if (bytes.isEmpty()) return null
        var tmp: File? = null
        return runCatching {
            val folder = dir(context)
            var f = File(folder, "${prefix}${System.currentTimeMillis()}.jpg")
            var n = 1
            while (f.exists()) f = File(folder, "${prefix}${System.currentTimeMillis()}_${n++}.jpg")
            val temp = File(folder, "${f.name}.tmp")
            tmp = temp
            temp.outputStream().use { out ->
                bytes.inputStream().copyTo(out)
                out.flush()
            }
            if (!temp.renameTo(f)) {
                temp.delete()
                return@runCatching null
            }
            f.absolutePath
        }.getOrElse {
            tmp?.delete()
            null
        }
    }

    private fun stagingDir(context: Context) = File(context.filesDir, "picture_staging").apply { mkdirs() }

    /** Stages raw generated picture bytes outside images/ with an atomic temp-file rename for restart recovery. */
    fun stageGenerated(context: Context, id: String, index: Int, bytes: ByteArray): String? {
        if (bytes.isEmpty()) return null
        val safeId = id.replace(Regex("[^a-zA-Z0-9_-]"), "_")
        val folder = stagingDir(context)
        val target = File(folder, "${safeId}_${index}.bin")
        val temp = File(folder, "${target.name}.tmp")
        return runCatching {
            temp.outputStream().use { out ->
                bytes.inputStream().copyTo(out)
                out.flush()
            }
            if (target.exists()) target.delete()
            if (!temp.renameTo(target)) {
                temp.delete()
                return@runCatching null
            }
            target.absolutePath
        }.getOrElse {
            temp.delete()
            null
        }
    }

    fun readStaged(context: Context, path: String): ByteArray? = runCatching {
        val root = stagingDir(context).canonicalPath + File.separator
        File(path).canonicalFile.takeIf { it.path.startsWith(root) && it.isFile }?.readBytes()
    }.getOrNull()

    fun deleteStaged(context: Context, path: String) {
        runCatching {
            val root = stagingDir(context).canonicalPath + File.separator
            File(path).canonicalFile.takeIf { it.path.startsWith(root) && it.isFile }?.delete()
        }
    }

    internal fun fileInDir(context: Context, path: String): File? {
        val root = dir(context).canonicalPath + File.separator
        return File(path).canonicalFile.takeIf { it.path.startsWith(root) && it.isFile }
    }

    fun read(context: Context, path: String): ByteArray? = fileInDir(context, path)?.readBytes()

    fun delete(context: Context, path: String) {
        runCatching { fileInDir(context, path)?.delete() }
    }

    private val cache = object : LruCache<String, Bitmap>(24 * 1024 * 1024) {
        override fun sizeOf(key: String, value: Bitmap) = value.byteCount
    }

    private val http = OkHttpClient.Builder().connectTimeout(8, TimeUnit.SECONDS).readTimeout(12, TimeUnit.SECONDS)
        .callTimeout(20, TimeUnit.SECONDS).build()

    suspend fun local(path: String, maxSide: Int = 600, context: Context): Bitmap? = withContext(Dispatchers.IO) {
        runCatching {
            val localPath = fileInDir(context, path)?.path ?: return@runCatching null
            val key = "f:$maxSide:$localPath"
            cache.get(key) ?: run {
                val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeFile(localPath, o)
                val sample = generateSequence(1) { it * 2 }.first { maxOf(o.outWidth, o.outHeight) / it <= maxSide * 2 }
                BitmapFactory.decodeFile(localPath, BitmapFactory.Options().apply { inSampleSize = sample })
                    ?.also { cache.put(key, it) }
            }
        }.getOrNull()
    }

    suspend fun remote(url: String, maxSide: Int = 600): Bitmap? = cache.get("u:$url") ?: withContext(Dispatchers.IO) {
        runCatching {
            if (!url.startsWith("https://")) return@runCatching null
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
