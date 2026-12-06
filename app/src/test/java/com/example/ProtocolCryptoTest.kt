package com.example

import com.example.protocol.FrameCodec
import com.example.protocol.ProtocolConstants
import com.example.protocol.ProtocolCrypto
import org.json.JSONObject
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.Base64

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ProtocolCryptoTest {

    @Test
    fun `ecdh p256 and hkdf derive identical aes256 session keys`() {
        val clientKp = ProtocolCrypto.generateEcKeyPair()
        val serverKp = ProtocolCrypto.generateEcKeyPair()
        val clientNonce = ProtocolCrypto.randomNonce(16)
        val serverNonce = ProtocolCrypto.randomNonce(16)

        val clientPubB64 = Base64.getEncoder().encodeToString(clientKp.public.encoded)
        val serverPubB64 = Base64.getEncoder().encodeToString(serverKp.public.encoded)

        val secretA = ProtocolCrypto.deriveSharedSecret(clientKp.private, serverPubB64)
        val secretB = ProtocolCrypto.deriveSharedSecret(serverKp.private, clientPubB64)
        assertArrayEquals(secretA, secretB)

        val keyA = ProtocolCrypto.deriveSessionKey(secretA, clientNonce, serverNonce)
        val keyB = ProtocolCrypto.deriveSessionKey(secretB, clientNonce, serverNonce)
        assertArrayEquals(keyA.encoded, keyB.encoded)

        val msg = JSONObject().put("type", "set_laptop_volume").put("volume", 0.72)
        val encrypted = ProtocolCrypto.encodeControlJson(keyA, msg)
        val decrypted = ProtocolCrypto.decodeControlJson(keyB, encrypted)
        assertEquals("set_laptop_volume", decrypted.getString("type"))
        assertEquals(0.72, decrypted.getDouble("volume"), 0.001)
    }

    @Test
    fun `encrypted audio packet roundtrip succeeds and rejects tampered header`() {
        val kp1 = ProtocolCrypto.generateEcKeyPair()
        val kp2 = ProtocolCrypto.generateEcKeyPair()
        val secret = ProtocolCrypto.deriveSharedSecret(
            kp1.private,
            Base64.getEncoder().encodeToString(kp2.public.encoded)
        )
        val key = ProtocolCrypto.deriveSessionKey(secret, ByteArray(16) { 1 }, ByteArray(16) { 2 })

        val pcm = ByteArray(ProtocolConstants.RAW_PCM_FRAME_BYTES) { (it % 127).toByte() }
        val encoded = FrameCodec.encodeAudioPacket(
            sequence = 42L,
            timestampUs = 987654321L,
            flags = 0,
            pcmBytes = pcm,
            sessionKey = key
        )

        val decoded = FrameCodec.decodeAudioPacket(encoded, encoded.size, key)
        assertNotNull(decoded)
        assertEquals(42L, decoded!!.sequence)
        assertEquals(987654321L, decoded.timestampUs)
        assertArrayEquals(pcm, decoded.pcmBytes)

        // Tamper with sequence byte in AAD header -> GCM tag verification fails
        val tampered = encoded.copyOf()
        tampered[9] = (tampered[9].toInt() xor 0x01).toByte()
        var failed = false
        try {
            val res = FrameCodec.decodeAudioPacket(tampered, tampered.size, key)
            if (res == null) failed = true
        } catch (_: Exception) {
            failed = true
        }
        assertEquals(true, failed)
    }

    @Test
    fun `invalid packet magic returns null`() {
        val garbage = ByteArray(32)
        assertNull(FrameCodec.decodeAudioPacket(garbage, garbage.size, null))
    }
}
