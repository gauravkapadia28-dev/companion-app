package com.companionapp.share

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import com.companionapp.core.ReceiverState
import com.companionapp.core.RetiredModuleData
import com.companionapp.core.ShareContract
import com.companionapp.core.SharePlan
import com.companionapp.core.Store
import java.io.File
import java.security.KeyStore
import java.security.MessageDigest

/** The explicit intent to Companion 2's receiving activity. It names the one component and nothing else. */
fun shareIntent(plan: SharePlan.Launch): Intent = Intent()
    .setClassName(ShareContract.PACKAGE, ShareContract.ACTIVITY)
    .putExtra(ShareContract.EXTRA_MODE, plan.mode.wire)
    .putExtra(ShareContract.EXTRA_SNAPSHOT_JSON, plan.snapshotJson)

/**
 * Whether Companion 2 is installed with its receiving activity, and signed with exactly the
 * pinned release certificate. Seeing the package at all needs the <queries> entry in the
 * manifest. Only the current signer counts: a package with several signers, or a different
 * one, is a mismatch.
 */
fun receiverState(context: Context): ReceiverState {
    val pm = context.packageManager
    val component = Intent().setClassName(ShareContract.PACKAGE, ShareContract.ACTIVITY)
    val resolved = runCatching { pm.resolveActivity(component, 0) }.getOrNull()
    if (resolved?.activityInfo?.packageName != ShareContract.PACKAGE) return ReceiverState.NOT_INSTALLED
    val signers = runCatching {
        pm.getPackageInfo(ShareContract.PACKAGE, PackageManager.GET_SIGNING_CERTIFICATES).signingInfo
    }.getOrNull() ?: return ReceiverState.NOT_INSTALLED
    if (signers.hasMultipleSigners()) return ReceiverState.SIGNATURE_MISMATCH
    val current = signers.apkContentsSigners?.singleOrNull() ?: return ReceiverState.SIGNATURE_MISMATCH
    val digest = MessageDigest.getInstance("SHA-256").digest(current.toByteArray())
    return if (MessageDigest.isEqual(digest, ShareContract.certBytes())) ReceiverState.READY else ReceiverState.SIGNATURE_MISMATCH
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
