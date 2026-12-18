package com.monetka.app

import android.content.Context

/**
 * Initializes the device's Signal identity and publishes public key material.
 * Private key records never leave the Android device.
 */
internal object SignalKeyManager {
    @Synchronized
    fun initialize(context: Context) {
        val userId = ChatRepository.currentUserId()
        val store = DurableSignalProtocolStore(context.applicationContext, userId)
        val keys = store.preparePublicKeys()
        var deviceId = store.localDeviceId(userId)
        val existing = SignalKeyRepository.loadDeviceRegistration(deviceId)
        if (existing != null) {
            val belongsToCurrentUser = existing.optString("user_id") == userId
            val matchesLocalPrivateKeys = belongsToCurrentUser &&
                existing.optString("identity_public_key") == keys.identityPublicKey &&
                existing.optInt("signed_prekey_id", -1) == keys.signedPreKeyId &&
                existing.optString("signed_prekey_public") == keys.signedPreKeyPublic &&
                existing.optInt("kyber_prekey_id", -1) == keys.kyberPreKeyId &&
                existing.optString("kyber_prekey_public") == keys.kyberPreKeyPublic
            if (!matchesLocalPrivateKeys) {
                // The server advertised a key whose private counterpart is no longer
                // in this installation. Retire that device ID and publish a fresh one.
                if (belongsToCurrentUser) SignalKeyRepository.revokeDevice(deviceId)
                deviceId = store.rotateLocalDeviceId(userId)
            }
        }

        val publishedDeviceId = SignalKeyRepository.publishDevice(
            deviceId = deviceId,
            registrationId = keys.registrationId,
            identityPublicKey = keys.identityPublicKey,
            signedPreKeyId = keys.signedPreKeyId,
            signedPreKeyPublic = keys.signedPreKeyPublic,
            signedPreKeySignature = keys.signedPreKeySignature,
            kyberPreKeyId = keys.kyberPreKeyId,
            kyberPreKeyPublic = keys.kyberPreKeyPublic,
            kyberPreKeySignature = keys.kyberPreKeySignature
        )
        check(publishedDeviceId == deviceId) {
            "Сервер зарегистрировал другое устройство Signal. Повтори запуск приложения."
        }
        SignalKeyRepository.publishOneTimePreKeys(
            deviceId,
            keys.oneTimePreKeys.map { it.id to it.publicKey }
        )
    }
}
