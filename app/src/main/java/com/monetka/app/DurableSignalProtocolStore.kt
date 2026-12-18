package com.monetka.app

import android.content.Context
import android.util.Base64
import org.signal.libsignal.protocol.IdentityKey
import org.signal.libsignal.protocol.IdentityKeyPair
import org.signal.libsignal.protocol.state.IdentityKeyStore
import org.signal.libsignal.protocol.InvalidKeyIdException
import org.signal.libsignal.protocol.InvalidMessageException
import org.signal.libsignal.protocol.NoSessionException
import org.signal.libsignal.protocol.ReusedBaseKeyException
import org.signal.libsignal.protocol.SignalProtocolAddress
import org.signal.libsignal.protocol.ecc.ECPublicKey
import org.signal.libsignal.protocol.ecc.ECKeyPair
import org.signal.libsignal.protocol.kem.KEMKeyPair
import org.signal.libsignal.protocol.kem.KEMKeyType
import org.signal.libsignal.protocol.groups.state.SenderKeyRecord
import org.signal.libsignal.protocol.state.KyberPreKeyRecord
import org.signal.libsignal.protocol.state.PreKeyRecord
import org.signal.libsignal.protocol.state.SessionRecord
import org.signal.libsignal.protocol.state.SignalProtocolStore
import org.signal.libsignal.protocol.state.SignedPreKeyRecord
import java.security.SecureRandom
import java.security.MessageDigest
import java.util.UUID

internal data class SignalOneTimePublicKey(val id: Int, val publicKey: String)
internal data class SignalLocalPublicKeys(
    val registrationId: Int,
    val identityPublicKey: String,
    val signedPreKeyId: Int,
    val signedPreKeyPublic: String,
    val signedPreKeySignature: String,
    val kyberPreKeyId: Int,
    val kyberPreKeyPublic: String,
    val kyberPreKeySignature: String,
    val oneTimePreKeys: List<SignalOneTimePublicKey>
)

/**
 * Durable Signal Protocol store. All serialized private protocol records are
 * encrypted by SignalVault before persistence. Only public identity keys are
 * exposed to the server by SignalKeyRepository.
 */
internal class DurableSignalProtocolStore(context: Context, userId: String) : SignalProtocolStore {
    private val vault = SignalVault(context, userId)

    private val localIdentityKeyPair: IdentityKeyPair by lazy {
        val saved = vault.get(LOCAL_IDENTITY_KEY)
        if (saved != null) {
            try {
                IdentityKeyPair(saved)
            } catch (error: Exception) {
                throw IllegalStateException("Локальная идентичность Signal повреждена. Нельзя создавать новую автоматически.", error)
            }
        } else {
            IdentityKeyPair.generate().also { pair -> vault.put(LOCAL_IDENTITY_KEY, pair.serialize()) }
        }
    }

    private val registrationId: Int by lazy {
        val saved = vault.get(LOCAL_REGISTRATION_ID)
        if (saved != null) {
            java.nio.ByteBuffer.wrap(saved).int
        } else {
            val value = SecureRandom().nextInt(16380) + 1
            vault.put(LOCAL_REGISTRATION_ID, java.nio.ByteBuffer.allocate(4).putInt(value).array())
            value
        }
    }

    override fun getIdentityKeyPair(): IdentityKeyPair = localIdentityKeyPair

    override fun getLocalRegistrationId(): Int = registrationId

    @Synchronized
    override fun saveIdentity(address: SignalProtocolAddress, identityKey: IdentityKey): IdentityKeyStore.IdentityChange {
        val key = addressRecordKey(REMOTE_IDENTITY_PREFIX, address)
        val old = vault.get(key)?.let { decodeIdentity(it) }
        vault.put(key, identityKey.serialize())
        return if (old == null || old == identityKey) {
            IdentityKeyStore.IdentityChange.NEW_OR_UNCHANGED
        } else {
            IdentityKeyStore.IdentityChange.REPLACED_EXISTING
        }
    }

    override fun isTrustedIdentity(
        address: SignalProtocolAddress,
        identityKey: IdentityKey,
        direction: IdentityKeyStore.Direction
    ): Boolean {
        val stored = getIdentity(address)
        return stored == null || stored == identityKey
    }

    override fun getIdentity(address: SignalProtocolAddress): IdentityKey? {
        return vault.get(addressRecordKey(REMOTE_IDENTITY_PREFIX, address))?.let { decodeIdentity(it) }
    }

    override fun loadPreKey(preKeyId: Int): PreKeyRecord {
        val bytes = vault.get(recordId(PREKEY_PREFIX, preKeyId))
            ?: throw InvalidKeyIdException("No local pre-key with ID $preKeyId")
        return try { PreKeyRecord(bytes) } catch (error: InvalidMessageException) {
            throw IllegalStateException("Повреждён локальный Signal pre-key.", error)
        }
    }

    override fun storePreKey(preKeyId: Int, record: PreKeyRecord) {
        vault.put(recordId(PREKEY_PREFIX, preKeyId), record.serialize())
    }

    override fun containsPreKey(preKeyId: Int): Boolean = vault.get(recordId(PREKEY_PREFIX, preKeyId)) != null

    override fun removePreKey(preKeyId: Int) = vault.remove(recordId(PREKEY_PREFIX, preKeyId))

    override fun loadSession(address: SignalProtocolAddress): SessionRecord? {
        val bytes = vault.get(addressRecordKey(SESSION_PREFIX, address)) ?: return null
        return try { SessionRecord(bytes) } catch (error: InvalidMessageException) {
            throw IllegalStateException("Повреждена локальная Signal-сессия.", error)
        }
    }

    override fun loadExistingSessions(addresses: MutableList<SignalProtocolAddress>): MutableList<SessionRecord> {
        val records = mutableListOf<SessionRecord>()
        for (address in addresses) {
            records += loadSession(address) ?: throw NoSessionException(address, "No session for $address")
        }
        return records
    }

    override fun getSubDeviceSessions(name: String): MutableList<Int> {
        val encodedName = encodeName(name) + "_"
        return vault.keys(SESSION_PREFIX).mapNotNull { key ->
            val suffix = key.removePrefix(SESSION_PREFIX)
            if (!suffix.startsWith(encodedName)) null
            else suffix.removePrefix(encodedName).toIntOrNull()?.takeIf { it != 1 }
        }.toMutableList()
    }

    override fun storeSession(address: SignalProtocolAddress, record: SessionRecord) {
        vault.put(addressRecordKey(SESSION_PREFIX, address), record.serialize())
    }

    override fun containsSession(address: SignalProtocolAddress): Boolean =
        vault.get(addressRecordKey(SESSION_PREFIX, address)) != null

    override fun deleteSession(address: SignalProtocolAddress) =
        vault.remove(addressRecordKey(SESSION_PREFIX, address))

    override fun deleteAllSessions(name: String) {
        val prefix = SESSION_PREFIX + encodeName(name) + "_"
        vault.keys(prefix).forEach(vault::remove)
    }

    override fun loadSignedPreKey(signedPreKeyId: Int): SignedPreKeyRecord {
        val bytes = vault.get(recordId(SIGNED_PREKEY_PREFIX, signedPreKeyId))
            ?: throw InvalidKeyIdException("No signed pre-key with ID $signedPreKeyId")
        return try { SignedPreKeyRecord(bytes) } catch (error: InvalidMessageException) {
            throw IllegalStateException("Повреждённый подписанный Signal pre-key.", error)
        }
    }

    override fun loadSignedPreKeys(): MutableList<SignedPreKeyRecord> =
        vault.keys(SIGNED_PREKEY_PREFIX).mapNotNull { key ->
            vault.get(key)?.let { bytes ->
                try { SignedPreKeyRecord(bytes) } catch (error: InvalidMessageException) {
                    throw IllegalStateException("Повреждённый подписанный Signal pre-key.", error)
                }
            }
        }.toMutableList()

    override fun storeSignedPreKey(signedPreKeyId: Int, record: SignedPreKeyRecord) {
        vault.put(recordId(SIGNED_PREKEY_PREFIX, signedPreKeyId), record.serialize())
    }

    override fun containsSignedPreKey(signedPreKeyId: Int): Boolean =
        vault.get(recordId(SIGNED_PREKEY_PREFIX, signedPreKeyId)) != null

    override fun removeSignedPreKey(signedPreKeyId: Int) =
        vault.remove(recordId(SIGNED_PREKEY_PREFIX, signedPreKeyId))

    override fun loadKyberPreKey(kyberPreKeyId: Int): KyberPreKeyRecord {
        val bytes = vault.get(recordId(KYBER_PREKEY_PREFIX, kyberPreKeyId))
            ?: throw InvalidKeyIdException("No Kyber pre-key with ID $kyberPreKeyId")
        return try { KyberPreKeyRecord(bytes) } catch (error: InvalidMessageException) {
            throw IllegalStateException("Повреждённый Kyber pre-key.", error)
        }
    }

    override fun loadKyberPreKeys(): MutableList<KyberPreKeyRecord> =
        vault.keys(KYBER_PREKEY_PREFIX).mapNotNull { key ->
            vault.get(key)?.let { bytes ->
                try { KyberPreKeyRecord(bytes) } catch (error: InvalidMessageException) {
                    throw IllegalStateException("Повреждённый Kyber pre-key.", error)
                }
            }
        }.toMutableList()

    override fun storeKyberPreKey(kyberPreKeyId: Int, record: KyberPreKeyRecord) {
        vault.put(recordId(KYBER_PREKEY_PREFIX, kyberPreKeyId), record.serialize())
    }

    override fun containsKyberPreKey(kyberPreKeyId: Int): Boolean =
        vault.get(recordId(KYBER_PREKEY_PREFIX, kyberPreKeyId)) != null

    @Synchronized
    override fun markKyberPreKeyUsed(kyberPreKeyId: Int, signedPreKeyId: Int, baseKey: ECPublicKey) {
        val digest = MessageDigest.getInstance("SHA-256").digest(baseKey.serialize())
        val marker = "$KYBER_BASE_KEY_PREFIX$kyberPreKeyId:$signedPreKeyId:" +
            Base64.encodeToString(digest, Base64.NO_WRAP or Base64.URL_SAFE)
        if (vault.get(marker) != null) throw ReusedBaseKeyException()
        vault.put(marker, byteArrayOf(1))
        vault.put("$KYBER_USED_PREFIX$kyberPreKeyId", byteArrayOf(1))
    }

    override fun storeSenderKey(sender: SignalProtocolAddress, distributionId: UUID, record: SenderKeyRecord) {
        vault.put(senderKeyRecordKey(sender, distributionId), record.serialize())
    }

    override fun loadSenderKey(sender: SignalProtocolAddress, distributionId: UUID): SenderKeyRecord? {
        val bytes = vault.get(senderKeyRecordKey(sender, distributionId)) ?: return null
        return try { SenderKeyRecord(bytes) } catch (error: InvalidMessageException) {
            throw IllegalStateException("Повреждённый Sender Key.", error)
        }
    }


    @Synchronized
    fun preparePublicKeys(): SignalLocalPublicKeys {
        val identity = localIdentityKeyPair
        val signed = loadSignedPreKeys().firstOrNull() ?: run {
            val pair = ECKeyPair.generate()
            val id = nextKeyId()
            val signature = identity.getPrivateKey().calculateSignature(pair.publicKey.serialize())
            SignedPreKeyRecord(id, System.currentTimeMillis(), pair, signature).also { storeSignedPreKey(id, it) }
        }
        val kyber = loadKyberPreKeys().firstOrNull() ?: run {
            val pair = KEMKeyPair.generate(KEMKeyType.KYBER_1024)
            val id = nextKeyId()
            val signature = identity.getPrivateKey().calculateSignature(pair.publicKey.serialize())
            KyberPreKeyRecord(id, System.currentTimeMillis(), pair, signature).also { storeKyberPreKey(id, it) }
        }
        val existingIds = vault.keys(PREKEY_PREFIX).mapNotNull {
            it.removePrefix(PREKEY_PREFIX).toIntOrNull()
        }.toSet()
        if (existingIds.size < 100) {
            repeat(100 - existingIds.size) {
                var id = nextKeyId()
                while (containsPreKey(id)) id = nextKeyId()
                storePreKey(id, PreKeyRecord(id, ECKeyPair.generate()))
            }
        }
        val oneTime = vault.keys(PREKEY_PREFIX).mapNotNull { key ->
            val id = key.removePrefix(PREKEY_PREFIX).toIntOrNull() ?: return@mapNotNull null
            val record = loadPreKey(id)
            SignalOneTimePublicKey(
                id,
                Base64.encodeToString(record.getKeyPair().publicKey.serialize(), Base64.NO_WRAP)
            )
        }
        return SignalLocalPublicKeys(
            registrationId = registrationId,
            identityPublicKey = Base64.encodeToString(identity.getPublicKey().serialize(), Base64.NO_WRAP),
            signedPreKeyId = signed.getId(),
            signedPreKeyPublic = Base64.encodeToString(signed.getKeyPair().publicKey.serialize(), Base64.NO_WRAP),
            signedPreKeySignature = Base64.encodeToString(signed.getSignature(), Base64.NO_WRAP),
            kyberPreKeyId = kyber.getId(),
            kyberPreKeyPublic = Base64.encodeToString(kyber.getKeyPair().publicKey.serialize(), Base64.NO_WRAP),
            kyberPreKeySignature = Base64.encodeToString(kyber.getSignature(), Base64.NO_WRAP),
            oneTimePreKeys = oneTime
        )
    }

    @Synchronized
    fun localDeviceId(userId: String): String {
        require(userId.isNotBlank()) { "Не удалось определить пользователя для Signal-устройства." }
        val key = "local:device-id:$userId"
        val existing = vault.get(key)?.toString(Charsets.UTF_8)
        if (!existing.isNullOrBlank()) return existing
        val created = UUID.randomUUID().toString()
        vault.put(key, created.toByteArray(Charsets.UTF_8))
        return created
    }

    @Synchronized
    fun rotateLocalDeviceId(userId: String): String {
        require(userId.isNotBlank()) { "Не удалось определить пользователя для Signal-устройства." }
        val created = UUID.randomUUID().toString()
        vault.put("local:device-id:$userId", created.toByteArray(Charsets.UTF_8))
        return created
    }

    private fun nextKeyId(): Int = SecureRandom().nextInt(0x00FFFFFF) + 1

    private fun senderKeyRecordKey(sender: SignalProtocolAddress, distributionId: UUID) =
        "$SENDER_KEY_PREFIX${encodeName(sender.name)}_${sender.deviceId}_$distributionId"

    private fun addressRecordKey(prefix: String, address: SignalProtocolAddress) =
        "$prefix${encodeName(address.name)}_${address.deviceId}"

    private fun decodeIdentity(bytes: ByteArray): IdentityKey = try {
        IdentityKey(bytes)
    } catch (error: Exception) {
        throw IllegalStateException("Повреждён публичный ключ собеседника.", error)
    }

    private fun recordId(prefix: String, id: Int) = "$prefix$id"

    private fun encodeName(name: String): String =
        Base64.encodeToString(name.toByteArray(Charsets.UTF_8), Base64.NO_WRAP or Base64.URL_SAFE)

    private companion object {
        const val LOCAL_IDENTITY_KEY = "local:identity-key-pair"
        const val LOCAL_REGISTRATION_ID = "local:registration-id"
        const val REMOTE_IDENTITY_PREFIX = "identity:"
        const val PREKEY_PREFIX = "prekey:"
        const val SESSION_PREFIX = "session:"
        const val SIGNED_PREKEY_PREFIX = "signed-prekey:"
        const val KYBER_PREKEY_PREFIX = "kyber-prekey:"
        const val KYBER_USED_PREFIX = "kyber-used:"
        const val KYBER_BASE_KEY_PREFIX = "kyber-base:"
        const val SENDER_KEY_PREFIX = "sender-key:"
    }
}
