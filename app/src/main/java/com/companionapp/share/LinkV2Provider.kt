package com.companionapp.share

import android.content.ContentProvider
import android.content.ContentValues
import android.content.Intent
import android.content.pm.PackageManager
import android.database.Cursor
import android.net.Uri
import android.os.Binder
import android.os.ParcelFileDescriptor
import com.companionapp.CompanionApp
import com.companionapp.core.LinkState
import com.companionapp.core.LinkV2
import kotlinx.coroutines.launch
import java.io.FileNotFoundException
import java.util.Collections
import java.util.concurrent.ConcurrentHashMap

/**
 * Open forward streams per attempt, so revoking or cancelling closes any stream still open.
 * Round 4, A2: delivery runs through a cancellable bounded pipe rather than handing out the file's own
 * descriptor, because a duplicated regular file descriptor escapes closure — closing a local descriptor
 * cannot recall bytes already read, but stopping the pump ends delivery mid-stream. There is no UI-scope-only
 * expiry job: the pump is bounded by the attempt TTL and the app-wide background scope (dying with a restore).
 */
object LinkProviderStreams {
    private class OpenStream(
        val read: ParcelFileDescriptor,
        val write: ParcelFileDescriptor,
        val pump: kotlinx.coroutines.Job,
    )

    private val open = ConcurrentHashMap<String, MutableList<OpenStream>>()

    /** One bounded pipe per read; the pump copies the staged bytes and is cancelled on [close]. */
    fun openBounded(scope: kotlinx.coroutines.CoroutineScope, transfer: String, file: java.io.File): ParcelFileDescriptor {
        val (read, write) = ParcelFileDescriptor.createPipe()
        val out = ParcelFileDescriptor.AutoCloseOutputStream(write)
        val pump = scope.launch(kotlinx.coroutines.Dispatchers.IO) {
            try {
                kotlinx.coroutines.withTimeoutOrNull(LinkV2.ATTEMPT_TTL_MS) {
                    file.inputStream().use { it.copyTo(out) }
                }
            } catch (_: Throwable) {
                // A cancelled or broken delivery simply ends: the reader sees a truncated stream and
                // treats it as invalid transport, never as approved content.
            } finally {
                runCatching { out.close() }
            }
        }
        open.getOrPut(transfer) { Collections.synchronizedList(mutableListOf()) }.add(OpenStream(read, write, pump))
        return read
    }

    /** Terminates active delivery for one transfer and stops any further reads. */
    fun close(transfer: String) {
        open.remove(transfer)?.forEach { s ->
            runCatching { s.pump.cancel() }
            runCatching { s.write.close() }
            runCatching { s.read.close() }
        }
    }

    fun closeAll() {
        open.keys.toList().forEach { close(it) }
    }
}

/**
 * Round 4, A7.2: the unexported, read-only, grant-capable provider for content://com.companionapp.link/v2/.
 * One URI per attempt; no generic path access or prefix grant. At open it verifies the current provider
 * caller (package, pinned release signer, calling UID), the live temporary read grant, the current
 * active grant and the attempt (transfer, grant, person, non-resolved, unexpired, staged bytes).
 */
class LinkV2Provider : ContentProvider() {

    override fun onCreate(): Boolean = true

    override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor {
        if (mode != "r") throw SecurityException("The link provider is read-only.")
        val app = context?.applicationContext as? CompanionApp ?: throw FileNotFoundException("Not ready")
        if (!app.initialized || !app.readiness().allowsWork) throw FileNotFoundException("Not ready")
        if (uri.authority != LinkV2.AUTHORITY) throw FileNotFoundException("Unknown authority")
        val segments = uri.pathSegments
        if (segments.size != 2 || segments[0] != "v2") throw FileNotFoundException("Unknown path")
        val transfer = segments[1]
        if (!LinkV2.wireId(transfer)) throw FileNotFoundException("Unknown transfer")

        val uid = Binder.getCallingUid()
        val belongsToPeer = app.packageManager.getPackagesForUid(uid)?.any { it == LinkV2.PEER_PACKAGE } == true
        if (!belongsToPeer) throw SecurityException("Caller is not Companion 2")
        if (!peerSignedWithReleaseKey(app, LinkV2.PEER_PACKAGE)) throw SecurityException("Caller signer is not trusted")
        val granted = app.checkUriPermission(
            uri, Binder.getCallingPid(), uid, Intent.FLAG_GRANT_READ_URI_PERMISSION,
        ) == PackageManager.PERMISSION_GRANTED
        if (!granted) throw SecurityException("No live read grant for this attempt")

        // A2: the final live check and stream registration are serialized against revocation inside one
        // lock, so a revoke can never slip between them and leave a fresh stream readable.
        return LinkState.withLock {
            val grant = LinkState.activeGrant(app.store, app.installationGeneration)
            val attempt = LinkState.attempt(app.store)
            val live = grant != null && attempt != null &&
                attempt.transfer == transfer && attempt.grant == grant.id && attempt.person == grant.person &&
                attempt.state != "resolved" && attempt.hasBytes && app.clock.now() < attempt.expiresAt &&
                app.linkStaging.exists(transfer)
            if (!live) throw SecurityException("No live transfer")
            val file = app.linkStaging.file(transfer) ?: throw FileNotFoundException("No material")
            if (!file.isFile) throw FileNotFoundException("No material")
            LinkProviderStreams.openBounded(app.backgroundJobs.scope, transfer, file)
        }
    }

    override fun getType(uri: Uri): String = "application/json"

    override fun query(uri: Uri, projection: Array<out String>?, selection: String?, selectionArgs: Array<out String>?, sortOrder: String?): Cursor? = null

    override fun insert(uri: Uri, values: ContentValues?): Uri? = throw UnsupportedOperationException("Read-only")

    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int = throw UnsupportedOperationException("Read-only")

    override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?): Int = throw UnsupportedOperationException("Read-only")

    override fun shutdown() {
        LinkProviderStreams.closeAll()
        super.shutdown()
    }
}
