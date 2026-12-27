package com.companionapp.core

/** Companion 2, the separate app the user also builds, as this app checks it before sharing over [LinkV2]. */
object ShareContract {
    const val PACKAGE = "com.companion2.app"

    /** SHA-256 of Companion 2's release signing certificate. Nothing is sent to any other signer. */
    const val CERT_SHA256 = "64110b3182a87ff42ddbac3fdd7c4d8d464569a82bbb1eaa9109fd76d7bd732a"

    fun certBytes(): ByteArray = CERT_SHA256.chunked(2).map { it.toInt(16).toByte() }.toByteArray()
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
    val STORE_KEYS = listOf("intimacy.digestSlot")

    fun aliasesToDelete(aliases: List<String>): List<String> = aliases.filter { it.startsWith(KEYSTORE_ALIAS_PREFIX) }
}
