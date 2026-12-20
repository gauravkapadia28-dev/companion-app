package com.companionapp.share

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import com.companionapp.CompanionApp
import com.companionapp.core.LinkPeerState
import com.companionapp.core.LinkSyncPlan
import com.companionapp.core.LinkV2
import com.companionapp.core.RetiredModuleData
import com.companionapp.core.ShareContract
import com.companionapp.core.Store
import java.io.File
import java.security.KeyStore
import java.security.MessageDigest

/** True when [packageName] is installed with exactly one current signer and it matches the pinned release certificate. */
fun peerSignedWithReleaseKey(context: Context, packageName: String): Boolean {
    val pm = context.packageManager
    val signers = runCatching {
        pm.getPackageInfo(packageName, PackageManager.GET_SIGNING_CERTIFICATES).signingInfo
    }.getOrNull() ?: return false
    if (signers.hasMultipleSigners()) return false
    val current = signers.apkContentsSigners?.singleOrNull() ?: return false
    val digest = MessageDigest.getInstance("SHA-256").digest(current.toByteArray())
    return MessageDigest.isEqual(digest, ShareContract.certBytes())
}

/**
 * Round 4, A7: the three allowed-peer states for the one Companion 2 screen. A missing v2 component
 * on an installed, correctly signed Companion 2 is OUTDATED (Update Companion 2), never a generic share.
 */
fun linkPeerState(context: Context): LinkPeerState {
    val pm = context.packageManager
    val component = Intent().setClassName(LinkV2.PEER_PACKAGE, LinkV2.PEER_RECEIVE_SYNC)
    val resolved = runCatching { pm.resolveActivity(component, 0) }.getOrNull()
    if (resolved?.activityInfo?.packageName == LinkV2.PEER_PACKAGE) {
        return if (peerSignedWithReleaseKey(context, LinkV2.PEER_PACKAGE)) LinkPeerState.READY else LinkPeerState.SIGNATURE_MISMATCH
    }
    val installed = runCatching { pm.getPackageInfo(LinkV2.PEER_PACKAGE, 0) }.getOrNull() != null
    if (!installed) return LinkPeerState.NOT_INSTALLED
    return if (peerSignedWithReleaseKey(context, LinkV2.PEER_PACKAGE)) LinkPeerState.OUTDATED else LinkPeerState.SIGNATURE_MISMATCH
}

/**
 * Round 4, A7: the explicit forward intent. It names the exact v2 receiver component, passes only
 * the short-lived content URI under content://com.companionapp.link/v2/ with temporary read permission
 * for that receiver, and never carries the snapshot in extras or a chooser.
 */
fun linkSyncIntent(launch: LinkSyncPlan.Launch): Intent {
    val uri = Uri.parse(launch.uri)
    val intent = Intent()
    intent.setClassName(LinkV2.PEER_PACKAGE, LinkV2.PEER_RECEIVE_SYNC)
    intent.data = uri
    intent.clipData = android.content.ClipData.newRawUri("snapshot", uri)
    intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    return intent
}


/**
 * Round 4, A2 (URI lifecycle): the Android half of [LinkAccessControl]. New access is invalidated first
 * (the temporary read grant is revoked), then any active delivery is terminated. A fresh explicit retry
 * launch regrants access only while the attempt is still valid; bytes already read cannot be recalled.
 */
class AndroidLinkAccess(private val app: CompanionApp) : com.companionapp.core.LinkAccessControl {
    override fun terminate(transfer: String) {
        runCatching {
            app.revokeUriPermission(Uri.parse(LinkV2.URI_PREFIX + transfer), Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        LinkProviderStreams.close(transfer)
    }

    override fun terminateAll() {
        runCatching {
            app.revokeUriPermission(Uri.parse("content://${LinkV2.AUTHORITY}"), Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        LinkProviderStreams.closeAll()
    }
}

/**
 * Clears what the retired private module left on the phone: its folder, its Keystore keys,
 * its own OpenRouter key entry and the store row its return signal used. Each step only
 * touches the module's own names (see [RetiredModuleData]), finds nothing to do once it has
 * run, and never fails app start.
 */
fun clearRetiredModuleData(context: Context, store: Store) {
    runCatching { File(context.noBackupFilesDir, RetiredModuleData.DIR).takeIf { it.exists() }?.deleteRecursively() }
    runCatching {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        RetiredModuleData.aliasesToDelete(ks.aliases().toList()).forEach { ks.deleteEntry(it) }
    }
    runCatching {
        val prefs = context.getSharedPreferences("vault", Context.MODE_PRIVATE)
        val stale = RetiredModuleData.VAULT_PREFERENCE_KEYS.filter { prefs.contains(it) }
        if (stale.isNotEmpty()) prefs.edit().apply { stale.forEach { remove(it) } }.apply()
    }
    runCatching {
        RetiredModuleData.STORE_KEYS.filter { store.get(it) != null }.forEach { store.put(it, null) }
    }
}
