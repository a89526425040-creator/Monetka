package com.monetka.app

import android.content.Context
import android.util.Base64
import org.json.JSONObject
import org.signal.libsignal.protocol.SessionBuilder
import org.signal.libsignal.protocol.SessionCipher
import org.signal.libsignal.protocol.SignalProtocolAddress
import org.signal.libsignal.protocol.message.CiphertextMessage
import org.signal.libsignal.protocol.message.PreKeySignalMessage
import org.signal.libsignal.protocol.message.SignalMessage

/**
 * Signal PQXDH session establishment and Double Ratchet message encryption.
 * Only serialized ciphertext envelopes are returned to the network layer.
 */
internal object SignalSessionManager {
    private const val CACHE_PREFIX = "message-cache:"

    fun encrypt(
        context: Context,
        conversationId: String,
        messageId: String,
        plaintext: String
    ): String {
        require(plaintext.isNotBlank()) { "Сообщение пустое." }
        val localUserId = ChatRepository.currentUserId()
        val store = DurableSignalProtocolStore(context.applicationContext, localUserId)
        val peerUserId = ChatRepository.peerUserId(conversationId)
        val localAddress = SignalProtocolAddress(localUserId, 1)
        val remoteAddress = SignalProtocolAddress(peerUserId, 1)
        val vault = SignalVault(context.applicationContext, localUserId)

        // Bind a cached Double Ratchet session to the exact remote device/key generation.
        // This invalidates sessions created by older app versions that had no marker.
        val remoteDevice = SignalKeyRepository.findActiveDevice(peerUserId)
        val markerKey = "remote-session:" + Base64.encodeToString(
            peerUserId.toByteArray(Charsets.UTF_8), Base64.NO_WRAP
        )
        val currentMarker = "${remoteDevice.deviceId}:${remoteDevice.signedPreKeyId}"
        val previousMarker = vault.get(markerKey)?.toString(Charsets.UTF_8)
        if (previousMarker != currentMarker) {
            store.deleteSession(remoteAddress)
            vault.put(markerKey, currentMarker.toByteArray(Charsets.UTF_8))
        }

        if (!store.containsSession(remoteAddress)) {
            val peerBundle = SignalKeyRepository.claimPeerBundle(remoteDevice.deviceId)
            check(peerBundle.signedPreKeyId == remoteDevice.signedPreKeyId) {
                "Ключ собеседника изменился во время создания защищённой сессии. Повтори отправку."
            }
            val preKeyBundle = SignalKeyRepository.toPreKeyBundle(peerBundle)
            SessionBuilder(store, remoteAddress, localAddress).process(preKeyBundle)
        }

        val encrypted = SessionCipher(store, localAddress, remoteAddress)
            .encrypt(plaintext.toByteArray(Charsets.UTF_8))
        val envelope = JSONObject()
            .put("version", 1)
            .put("ciphertext_type", encrypted.type)
            .put("ciphertext", Base64.encodeToString(encrypted.serialize(), Base64.NO_WRAP))
            .toString()

        SignalVault(context.applicationContext, localUserId).put(
            CACHE_PREFIX + messageId,
            plaintext.toByteArray(Charsets.UTF_8)
        )
        return envelope
    }

    fun cacheLocalCopy(context: Context, serverMessageId: String, plaintext: String) {
        SignalVault(context.applicationContext, ChatRepository.currentUserId()).put(
            CACHE_PREFIX + serverMessageId,
            plaintext.toByteArray(Charsets.UTF_8)
        )
    }

    @Synchronized
    fun decrypt(
        context: Context,
        conversationId: String,
        message: MonetkaMessagePreview,
        localUserId: String
    ): String {
        val vault = SignalVault(context.applicationContext, localUserId)

        // A Signal ciphertext packet is one-time input to the Double Ratchet.
        // Reopening a chat must return the persisted plaintext instead of replaying it.
        vault.get(CACHE_PREFIX + message.id)?.let {
            return String(it, Charsets.UTF_8)
        }

        if (message.senderId == localUserId) {
            val cached = vault.get(CACHE_PREFIX + message.clientMessageId)
                ?: throw IllegalStateException("Локальная копия отправленного сообщения недоступна. Старые сообщения без локальной копии восстановить нельзя.")
            vault.put(CACHE_PREFIX + message.id, cached)
            return String(cached, Charsets.UTF_8)
        }

        val store = DurableSignalProtocolStore(context.applicationContext, localUserId)
        val localAddress = SignalProtocolAddress(localUserId, 1)
        val remoteAddress = SignalProtocolAddress(message.senderId, 1)
        val envelope = JSONObject(message.encryptedPayload)
        require(envelope.optInt("version") == 1) { "Неизвестный формат зашифрованного сообщения." }
        val ciphertext = Base64.decode(envelope.getString("ciphertext"), Base64.NO_WRAP)
        val cipher = SessionCipher(store, localAddress, remoteAddress)

        val plaintext = when (envelope.getInt("ciphertext_type")) {
            CiphertextMessage.PREKEY_TYPE -> cipher.decrypt(PreKeySignalMessage(ciphertext))
            CiphertextMessage.WHISPER_TYPE -> cipher.decrypt(SignalMessage(ciphertext))
            else -> throw IllegalStateException("Неподдерживаемый тип Signal-сообщения.")
        }
        vault.put(CACHE_PREFIX + message.id, plaintext)
        return String(plaintext, Charsets.UTF_8)
    }
}
