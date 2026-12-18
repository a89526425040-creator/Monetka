package com.monetka.app

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Test
import org.signal.libsignal.protocol.IdentityKeyPair
import org.signal.libsignal.protocol.SessionBuilder
import org.signal.libsignal.protocol.SessionCipher
import org.signal.libsignal.protocol.SignalProtocolAddress
import org.signal.libsignal.protocol.ecc.ECKeyPair
import org.signal.libsignal.protocol.kem.KEMKeyPair
import org.signal.libsignal.protocol.kem.KEMKeyType
import org.signal.libsignal.protocol.message.CiphertextMessage
import org.signal.libsignal.protocol.message.PreKeySignalMessage
import org.signal.libsignal.protocol.message.SignalMessage
import org.signal.libsignal.protocol.state.KyberPreKeyRecord
import org.signal.libsignal.protocol.state.PreKeyBundle
import org.signal.libsignal.protocol.state.PreKeyRecord
import org.signal.libsignal.protocol.state.SignedPreKeyRecord
import org.signal.libsignal.protocol.state.impl.InMemorySignalProtocolStore

class SignalProtocolRoundTripTest {
    @Test
    fun pqxdhAndDoubleRatchetEncryptInBothDirections() {
        val aliceIdentity = IdentityKeyPair.generate()
        val bobIdentity = IdentityKeyPair.generate()
        val aliceStore = InMemorySignalProtocolStore(aliceIdentity, 1201)
        val bobStore = InMemorySignalProtocolStore(bobIdentity, 1202)

        val oneTimePair = ECKeyPair.generate()
        val signedPair = ECKeyPair.generate()
        val kyberPair = KEMKeyPair.generate(KEMKeyType.KYBER_1024)
        val oneTimeId = 21
        val signedId = 22
        val kyberId = 23
        val signedSignature = bobIdentity.privateKey.calculateSignature(signedPair.publicKey.serialize())
        val kyberSignature = bobIdentity.privateKey.calculateSignature(kyberPair.publicKey.serialize())

        bobStore.storePreKey(oneTimeId, PreKeyRecord(oneTimeId, oneTimePair))
        bobStore.storeSignedPreKey(
            signedId,
            SignedPreKeyRecord(signedId, System.currentTimeMillis(), signedPair, signedSignature)
        )
        bobStore.storeKyberPreKey(
            kyberId,
            KyberPreKeyRecord(kyberId, System.currentTimeMillis(), kyberPair, kyberSignature)
        )

        val bundle = PreKeyBundle(
            bobStore.localRegistrationId,
            1,
            oneTimeId,
            oneTimePair.publicKey,
            signedId,
            signedPair.publicKey,
            signedSignature,
            bobIdentity.publicKey,
            kyberId,
            kyberPair.publicKey,
            kyberSignature
        )

        val aliceAddress = SignalProtocolAddress("alice-test", 1)
        val bobAddress = SignalProtocolAddress("bob-test", 1)
        SessionBuilder(aliceStore, bobAddress, aliceAddress).process(bundle)

        val aliceCipher = SessionCipher(aliceStore, aliceAddress, bobAddress)
        val bobCipher = SessionCipher(bobStore, bobAddress, aliceAddress)

        val firstText = "Monetka encrypted message"
        val firstCiphertext = aliceCipher.encrypt(firstText.toByteArray(Charsets.UTF_8))
        assertEquals(CiphertextMessage.PREKEY_TYPE, firstCiphertext.type)
        val firstPlaintext = bobCipher.decrypt(PreKeySignalMessage(firstCiphertext.serialize()))
        assertArrayEquals(firstText.toByteArray(Charsets.UTF_8), firstPlaintext)

        val replyText = "Signal reply"
        val replyCiphertext = bobCipher.encrypt(replyText.toByteArray(Charsets.UTF_8))
        assertEquals(CiphertextMessage.WHISPER_TYPE, replyCiphertext.type)
        val replyPlaintext = aliceCipher.decrypt(SignalMessage(replyCiphertext.serialize()))
        assertArrayEquals(replyText.toByteArray(Charsets.UTF_8), replyPlaintext)

        val followUpText = "Double Ratchet continues"
        val followUp = aliceCipher.encrypt(followUpText.toByteArray(Charsets.UTF_8))
        val followUpPlaintext = bobCipher.decrypt(SignalMessage(followUp.serialize()))
        assertArrayEquals(followUpText.toByteArray(Charsets.UTF_8), followUpPlaintext)
    }
}
