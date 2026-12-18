package com.monetka.app

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

object SessionStore {
    private const val PREFS = "monetka_session"
    private const val KEY_ALIAS = "monetka_session_key"
    private lateinit var appContext: Context

    fun initialize(context: Context) { appContext = context.applicationContext }

    fun hasSession(): Boolean {
        val encrypted = prefs().getString("access", null) ?: return false
        return runCatching { decrypt(encrypted).isNotBlank() }.getOrDefault(false)
    }

    fun save(access: String, refresh: String) {
        prefs().edit()
            .putString("access", encrypt(access))
            .putString("refresh", encrypt(refresh))
            .apply()
    }

    fun accessToken(): String? = runCatching { prefs().getString("access", null)?.let(::decrypt) }.getOrNull()

    fun clear() {
        prefs().edit().remove("access").remove("refresh").remove("pkce_verifier").apply()
    }

    fun savePkceVerifier(verifier: String) {
        prefs().edit().putString("pkce_verifier", verifier).apply()
    }

    fun takePkceVerifier(): String? {
        val value = prefs().getString("pkce_verifier", null)
        prefs().edit().remove("pkce_verifier").apply()
        return value
    }

    private fun encrypt(value: String): String {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, secretKey())
        val encrypted = cipher.doFinal(value.toByteArray(Charsets.UTF_8))
        return Base64.encodeToString(cipher.iv + encrypted, Base64.NO_WRAP)
    }

    private fun decrypt(value: String): String {
        val bytes = Base64.decode(value, Base64.NO_WRAP)
        val iv = bytes.copyOfRange(0, 12)
        val encrypted = bytes.copyOfRange(12, bytes.size)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, secretKey(), GCMParameterSpec(128, iv))
        return String(cipher.doFinal(encrypted), Charsets.UTF_8)
    }

    private fun secretKey(): SecretKey {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (ks.getKey(KEY_ALIAS, null) as? SecretKey)?.let { return it }
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        generator.init(KeyGenParameterSpec.Builder(KEY_ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setRandomizedEncryptionRequired(true)
            .build())
        return generator.generateKey()
    }

    private fun prefs() = appContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
}
