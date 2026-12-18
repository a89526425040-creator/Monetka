package com.monetka.app

import android.content.Context

/**
 * Initializes the device's Signal identity and publishes public key material.
 * Private key records never leave the Android device.
 */
internal object SignalKeyManager {
    @Synchronized
    fun initialize(context: Context) {
        val store = DurableSignalProtocolStore(context.applicationContext)
        val keys = store.preparePublicKeys()
        val deviceId = store.localDeviceId()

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
