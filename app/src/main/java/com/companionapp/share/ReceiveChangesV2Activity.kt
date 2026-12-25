package com.companionapp.share

import android.app.Activity
import android.content.Intent
import android.os.Build
import android.os.Bundle
import com.companionapp.CompanionApp
import com.companionapp.core.LinkReturn
import com.companionapp.core.LinkV2

/**
 * Round 4, A8: the explicit exported return receiver com.companionapp.share.ReceiveChangesV2Activity.
 * It is transient and content-free: verify the caller's package, pinned release signer and (API 34+)
 * launched UID before reading the single com.companion.link.CHANGES string extra, apply through the
 * core validator/transaction, return RESULT_OK only with APPLIED or UNCHANGED and finish. It never
 * shows UI, starts a chat, opens another approval, logs content or calls a provider.
 */
class ReceiveChangesV2Activity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val app = applicationContext as? CompanionApp
        if (app == null || !app.initialized || !app.readiness().allowsWork) {
            finishWith(LinkV2.Status.STORAGE)
            return
        }
        if (!trustedCaller(app)) {
            finishWith(LinkV2.Status.INVALID)
            return
        }
        val extra = runCatching { intent?.getStringExtra(LinkV2.EXTRA_CHANGES) }.getOrNull()
        if (extra == null) {
            finishWith(LinkV2.Status.INVALID)
            return
        }
        // A8: a lone UTF-16 half in the raw Android String is rejected before any UTF-8 conversion.
        // The conversion would silently substitute a '?', changing the approved bytes and fingerprint.
        if (LinkV2.hasUnpairedSurrogate(extra)) {
            finishWith(LinkV2.Status.INVALID)
            return
        }
        val bytes = extra.toByteArray(Charsets.UTF_8)
        val result = LinkReturn.apply(
            app.engine, app.installationGeneration, bytes, app.clock.now(),
            postCommit = {
                // Invalidate affected scheduled context after the commit; profile freshness is computed on read.
                runCatching { app.engine.life.replanFrom(app.engine.life.dateOf(app.clock.now())) }
            },
        )
        finishWith(result.status)
    }

    private fun trustedCaller(app: CompanionApp): Boolean {
        val expectedUid = runCatching { app.packageManager.getPackageUid(LinkV2.PEER_PACKAGE, 0) }.getOrNull() ?: return false
        val calling = callingPackage
        val launchedPkg = if (Build.VERSION.SDK_INT >= 34) runCatching { launchedFromPackage }.getOrNull() else null
        val pkg = calling ?: launchedPkg ?: return false
        if (pkg != LinkV2.PEER_PACKAGE) return false
        if (launchedPkg != null && launchedPkg != LinkV2.PEER_PACKAGE) return false
        if (calling != null && launchedPkg != null && calling != launchedPkg) return false
        if (Build.VERSION.SDK_INT >= 34) {
            val uid = runCatching { launchedFromUid }.getOrNull()
            // Missing UID (-1) never substitutes for the verified package and signer; a contradictory UID is rejected.
            if (uid != null && uid >= 0 && uid != expectedUid) return false
        }
        return peerSignedWithReleaseKey(app, LinkV2.PEER_PACKAGE)
    }

    private fun finishWith(status: LinkV2.Status) {
        val ok = status == LinkV2.Status.APPLIED || status == LinkV2.Status.UNCHANGED
        val data = Intent().putExtra(LinkV2.EXTRA_STATUS, status.name)
        setResult(if (ok) RESULT_OK else RESULT_CANCELED, data)
        finish()
    }
}
