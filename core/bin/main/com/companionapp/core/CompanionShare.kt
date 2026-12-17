package com.companionapp.core

/*
 * Sharing the companion with Companion 2, the separate app the user also builds.
 *
 * The app hands Companion 2 the snapshot from [IntimacyBridge.snapshotJson] by an explicit
 * intent to one activity, started for a result, and only when the user taps Send, or taps
 * Update and confirms. Nothing comes back but the result line, and nothing here schedules,
 * repeats or triggers a send. The Android side (checking the other app's signature and
 * starting the activity) lives in the app module; the decisions live here so they can be
 * tested without a phone.
 */

/** The wire contract Companion 2 published for its receiving activity. */
object ShareContract {
    const val APP_NAME = "Companion 2"
    const val PACKAGE = "com.companion2.app"
    const val ACTIVITY = "com.companion2.app.share.ReceiveCompanionActivity"

    /** SHA-256 of Companion 2's release signing certificate. Nothing is sent to any other signer. */
    const val CERT_SHA256 = "e4892f52b3dffd00ffd7895fddd3dcea0d7308eb41f8e2cdc867ffaa4ee284d6"

    const val EXTRA_MODE = "com.companion2.extra.MODE"
    const val EXTRA_SNAPSHOT_JSON = "com.companion2.extra.SNAPSHOT_JSON"
    const val EXTRA_RESULT = "com.companion2.extra.RESULT"
    const val EXTRA_REASON = "com.companion2.extra.REASON"

    /** Android's RESULT_OK and RESULT_CANCELED, and Companion 2's own code for a duplicate. */
    const val CODE_OK = -1
    const val CODE_CANCELED = 0
    const val CODE_DUPLICATE = 1

    const val RESULT_OK = "OK"
    const val RESULT_DUPLICATE = "DUPLICATE"
    const val RESULT_REJECTED = "REJECTED"

    /** Companion 2 refuses anything larger, and an intent much larger than this can't be delivered at all. */
    const val MAX_SNAPSHOT_BYTES = 256 * 1024

    fun certBytes(): ByteArray = CERT_SHA256.chunked(2).map { it.toInt(16).toByte() }.toByteArray()
}

enum class ShareMode(val wire: String) { SEND("SEND"), UPDATE("UPDATE") }

/** What the other app looks like on this phone at the moment of the tap. */
enum class ReceiverState { READY, NOT_INSTALLED, SIGNATURE_MISMATCH }

sealed class SharePlan {
    /** Start Companion 2's activity with exactly these two extras. */
    data class Launch(val mode: ShareMode, val snapshotJson: String) : SharePlan()

    /** Send nothing, and show this line. */
    data class Blocked(val message: String) : SharePlan()
}

class CompanionShare(
    private val sharingOn: () -> Boolean,
    private val receiver: () -> ReceiverState,
    private val snapshot: () -> String,
) {

    /**
     * Decides what one tap does. Update needs the user's confirmation: without it nothing is
     * read and nothing is sent. Every check runs again on every tap, so a switch turned off or
     * an app replaced since the last tap is caught.
     */
    fun plan(mode: ShareMode, confirmed: Boolean = false): SharePlan {
        if (mode == ShareMode.UPDATE && !confirmed) return SharePlan.Blocked(UPDATE_CANCELLED)
        if (!sharingOn()) return SharePlan.Blocked(SHARING_OFF)
        when (receiver()) {
            ReceiverState.NOT_INSTALLED -> return SharePlan.Blocked(NOT_INSTALLED)
            ReceiverState.SIGNATURE_MISMATCH -> return SharePlan.Blocked(SIGNATURE_MISMATCH)
            ReceiverState.READY -> Unit
        }
        val json = snapshot()
        if (json.isEmpty()) return SharePlan.Blocked(NO_COMPANION)
        if (json.toByteArray(Charsets.UTF_8).size > ShareContract.MAX_SNAPSHOT_BYTES) return SharePlan.Blocked(TOO_LARGE)
        return SharePlan.Launch(mode, json)
    }

    /**
     * Turns Companion 2's answer into one line. Only an OK result counts as sent; a crash, a
     * back press or no answer comes back as cancelled with no result, and reads as not sent.
     */
    fun describe(mode: ShareMode, resultCode: Int, result: String?, reason: String?): String {
        val why = reason?.replace(Regex("\\s+"), " ")?.trim()?.take(REASON_CHARS)?.takeIf { it.isNotEmpty() }
        return when {
            resultCode == ShareContract.CODE_OK && result == ShareContract.RESULT_OK ->
                if (mode == ShareMode.UPDATE) "Updated in ${ShareContract.APP_NAME}." else "Sent to ${ShareContract.APP_NAME}."
            resultCode == ShareContract.CODE_DUPLICATE && result == ShareContract.RESULT_DUPLICATE ->
                "${ShareContract.APP_NAME} already has this companion. Use Update to replace it." +
                    (why?.let { " ($it)" } ?: "")
            resultCode == ShareContract.CODE_CANCELED && result == ShareContract.RESULT_REJECTED ->
                "${ShareContract.APP_NAME} turned it down: ${why ?: "no reason given"}."
            resultCode == ShareContract.CODE_CANCELED && result == null ->
                "${ShareContract.APP_NAME} didn't answer, so nothing was sent."
            else -> "${ShareContract.APP_NAME} gave an answer this app doesn't know, so treat it as not sent."
        }
    }

    companion object {
        const val REASON_CHARS = 160
        val UPDATE_CANCELLED = "Update cancelled. Nothing was sent."
        val SHARING_OFF = "Sharing is off. Turn on \"Share my companion with ${ShareContract.APP_NAME}\" in Settings first."
        val NOT_INSTALLED = "${ShareContract.APP_NAME} isn't installed on this phone, so nothing was sent."
        val SIGNATURE_MISMATCH = "The ${ShareContract.APP_NAME} on this phone isn't signed with its release key, so nothing was sent."
        val NO_COMPANION = "There's no companion to share yet. Set one up first."
        val TOO_LARGE = "The companion is too large to share in one go, so nothing was sent."
    }
}

/**
 * What the retired private module left on the phone, so the app can clear it once it's gone.
 * None of it belongs to the app's own data: the app's store, its keys and its files live
 * elsewhere under other names.
 */
object RetiredModuleData {
    /** Folder under the app's no-backup files directory. */
    const val DIR = "companion2"

    /** Android Keystore aliases the module created: its OpenRouter key, gate, store and one per variant. */
    const val KEYSTORE_ALIAS_PREFIX = "companion2-"

    /** Entries in the "vault" preferences that held the module's own OpenRouter key. */
    val VAULT_PREFERENCE_KEYS = listOf("module.key", "module.iv")

    /** Rows in the app's store that only the module's return signal wrote. */
    val STORE_KEYS = listOf(IntimacyBridge.RETIRED_DIGEST_SLOT_KEY)

    fun aliasesToDelete(aliases: List<String>): List<String> = aliases.filter { it.startsWith(KEYSTORE_ALIAS_PREFIX) }
}
