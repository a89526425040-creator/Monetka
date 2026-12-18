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

/**
 * Encrypted local storage primitive for Signal Protocol records.
 *
 * Values are encrypted before they reach SharedPreferences. The AES-256 key is
 * non-exportable and protected by Android Keystore. This class is deliberately
 * separate from SessionStore: OAuth tokens and Signal private state have
 * different lifecycles and must not share a storage namespace.
 *
 * This vault is a persistence building block; it does not by itself implement
 * Signal's IdentityKeyStore/PreKeyStore/SessionStore interfaces.
 */
internal class SignalVault(context: Context, userId: String) {
    private val namespace = userNamespace(userId)
    private val preferences = context.applicationContext.getSharedPreferences(
        "${PREFERENCES_NAME}_${namespace}",
        Context.MODE_PRIVATE
    )

    @Synchronized
    fun put(recordKey: String, plaintext: ByteArray) {
        require(recordKey.isNotBlank()) { "Signal record key must not be blank." }
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, getOrCreateKey())
        cipher.updateAAD(recordKey.toByteArray(Charsets.UTF_8))
        val ciphertext = cipher.doFinal(plaintext)
        val envelope = ByteArray(cipher.iv.size + ciphertext.size)
        System.arraycopy(cipher.iv, 0, envelope, 0, cipher.iv.size)
        System.arraycopy(ciphertext, 0, envelope, cipher.iv.size, ciphertext.size)
        val encoded = Base64.encodeToString(envelope, Base64.NO_WRAP)
        check(preferences.edit().putString(recordKey, encoded).commit()) {
            "Не удалось сохранить зашифрованные данные Signal."
        }
    }

    @Synchronized
    fun get(recordKey: String): ByteArray? {
        require(recordKey.isNotBlank()) { "Signal record key must not be blank." }
        val encoded = preferences.getString(recordKey, null) ?: return null
        val envelope = try {
            Base64.decode(encoded, Base64.NO_WRAP)
        } catch (error: IllegalArgumentException) {
            throw IllegalStateException("Повреждена запись Signal.", error)
        }
        require(envelope.size > GCM_IV_LENGTH) { "Повреждена запись Signal." }
        val iv = envelope.copyOfRange(0, GCM_IV_LENGTH)
        val ciphertext = envelope.copyOfRange(GCM_IV_LENGTH, envelope.size)
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.DECRYPT_MODE, getOrCreateKey(), GCMParameterSpec(GCM_TAG_BITS, iv))
        cipher.updateAAD(recordKey.toByteArray(Charsets.UTF_8))
        return try {
            cipher.doFinal(ciphertext)
        } catch (error: Exception) {
            throw IllegalStateException("Не удалось расшифровать локальную запись Signal.", error)
        }
    }

    @Synchronized
    fun keys(prefix: String): List<String> = preferences.all.keys.filter { it.startsWith(prefix) }.sorted()

    @Synchronized
    fun remove(recordKey: String) {
        check(preferences.edit().remove(recordKey).commit()) {
            "Не удалось удалить локальную запись Signal."
        }
    }

    private fun getOrCreateKey(): SecretKey {
        val keyStore = KeyStore.getInstance(ANDROID_KEY_STORE).apply { load(null) }
        (keyStore.getKey("${KEY_ALIAS}_${namespace}", null) as? SecretKey)?.let { return it }

        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEY_STORE)
        generator.init(
            KeyGenParameterSpec.Builder(
                "${KEY_ALIAS}_${namespace}",
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
            )
                .setKeySize(256)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setRandomizedEncryptionRequired(true)
                .build()
        )
        return generator.generateKey()
    }

    private fun userNamespace(userId: String): String {
        require(userId.isNotBlank()) { "Signal vault requires an authenticated user." }
        val digest = java.security.MessageDigest.getInstance("SHA-256")
            .digest(userId.toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it.toInt() and 0xff) }
    }

    private companion object {
        const val PREFERENCES_NAME = "monetka_signal_vault_v1"
        const val KEY_ALIAS = "monetka_signal_vault_aes_256_v1"
        const val ANDROID_KEY_STORE = "AndroidKeyStore"
        const val TRANSFORMATION = "AES/GCM/NoPadding"
        const val GCM_IV_LENGTH = 12
        const val GCM_TAG_BITS = 128
    }
}
