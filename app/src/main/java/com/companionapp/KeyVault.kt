package com.companionapp

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import com.companionapp.core.KeySafe
import com.companionapp.core.ProviderRoles
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** Keeps an API key on the phone only, encrypted with a key held by Android's keystore. */
class KeyVault(context: Context, private val alias: String = "companion-openrouter", private val prefix: String = "") {
    private val prefs = context.getSharedPreferences("vault", Context.MODE_PRIVATE)

    @Volatile private var cached: String? = null

    private fun secretKey(): SecretKey {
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

    /**
     * Round 4, A-D3 (D7): the write is durable before it reports success (`commit`, not `apply`), so a
     * key promotion is only accepted after it is actually on disk. On failure the previous value is
     * left in place and false is returned.
     */
    fun set(apiKey: String?): Boolean {
        val trimmed = apiKey?.trim()?.takeIf { it.isNotEmpty() }
        if (trimmed == null) {
            val ok = prefs.edit().remove("${prefix}key").remove("${prefix}iv").commit()
            if (ok) cached = null
            return ok
        }
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, secretKey())
        val enc = cipher.doFinal(trimmed.toByteArray())
        val ok = prefs.edit()
            .putString("${prefix}key", Base64.encodeToString(enc, Base64.NO_WRAP))
            .putString("${prefix}iv", Base64.encodeToString(cipher.iv, Base64.NO_WRAP))
            .commit()
        if (ok) cached = trimmed
        return ok
    }

    fun get(): String? {
        cached?.let { return it }
        val enc = prefs.getString("${prefix}key", null) ?: return null
        val iv = prefs.getString("${prefix}iv", null) ?: return null
        return runCatching {
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, secretKey(), GCMParameterSpec(128, Base64.decode(iv, Base64.NO_WRAP)))
            String(cipher.doFinal(Base64.decode(enc, Base64.NO_WRAP)))
        }.getOrNull()?.also { cached = it }
    }

    fun hasKey() = get() != null
}

/** The phone's keys by ID, each encrypted on its own, with the role choices beside them. None of it is backed up. */
class PhoneKeySafe(private val context: Context, private val first: KeyVault, private val search: KeyVault) : KeySafe {
    private val prefs = context.getSharedPreferences("vault", Context.MODE_PRIVATE)
    private val others = java.util.concurrent.ConcurrentHashMap<String, KeyVault>()

    private fun vault(keyId: String): KeyVault = when (keyId) {
        ProviderRoles.FIRST_KEY -> first
        ProviderRoles.SEARCH_KEY -> search
        else -> others.getOrPut(keyId) { KeyVault(context, "companion-key-$keyId", "key.$keyId.") }
    }

    override fun read(keyId: String): String? = vault(keyId).get()
    override fun write(keyId: String, key: String?): Boolean = vault(keyId).set(key)
    override fun readRoles(): String? = prefs.getString("roles", null)
    override fun writeRoles(json: String?): Boolean = prefs.edit().putString("roles", json).commit()
}
