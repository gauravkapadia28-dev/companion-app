package com.companionapp.privatechat

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import java.io.File
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * AES/GCM codec backed by an AndroidKeyStore key under [alias]. The key never leaves the
 * keystore; [destroy] deletes it so any ciphertext left on disk is unreadable forever.
 */
class AndroidVaultCodec(context: Context, private val alias: String) : VaultCodec {

    private fun key(): SecretKey {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (ks.getKey(alias, null) as? SecretKey)?.let { return it }
        val gen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        gen.init(
            KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .build()
        )
        return gen.generateKey()
    }

    override fun encrypt(plain: ByteArray): ByteArray {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key())
        val body = cipher.doFinal(plain)
        // The IV is not secret; prepend it so decrypt can rebuild the cipher.
        return cipher.iv + body
    }

    override fun decrypt(enc: ByteArray): ByteArray {
        require(enc.size > IV_LEN) { "ciphertext too short" }
        val iv = enc.copyOfRange(0, IV_LEN)
        val body = enc.copyOfRange(IV_LEN, enc.size)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, iv))
        return cipher.doFinal(body)
    }

    override fun destroy() {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        if (ks.containsAlias(alias)) ks.deleteEntry(alias)
    }

    private companion object {
        const val IV_LEN = 12
    }
}

/** Per-app private directory for the module's encrypted files; excluded from backup. */
fun privateStoreDir(context: Context): File = context.noBackupFilesDir.resolve("companion2")