package com.example.protocol

import com.example.model.PairingPayload
import org.json.JSONObject
import java.net.URI
import java.net.URLDecoder
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.io.encoding.Base64
import kotlin.io.encoding.ExperimentalEncodingApi
import java.security.KeyFactory
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.SecureRandom
import java.security.spec.ECGenParameterSpec
import java.security.spec.X509EncodedKeySpec
import javax.crypto.Cipher
import javax.crypto.KeyAgreement
import javax.crypto.Mac
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

object ProtocolConstants {
    const val DISCOVERY_PORT = 49150
    const val CONTROL_PORT = 49151
    const val AUDIO_PORT = 49152
    const val NSD_SERVICE_TYPE = "_famsound._tcp."
    const val SAMPLE_RATE_HZ = 48_000
    const val CHANNELS = 2
    const val FRAME_DURATION_MS = 10
    const val SAMPLES_PER_CHANNEL = 480
    const val RAW_PCM_FRAME_BYTES = SAMPLES_PER_CHANNEL * CHANNELS * 2 // 1920 bytes

    val MAGIC = byteArrayOf('F'.code.toByte(), 'S'.code.toByte(), 'T'.code.toByte(), '1'.code.toByte())
    const val VERSION: Byte = 1
    const val HEADER_SIZE = 20

    const val FLAG_ENCRYPTED: Int = 0x01
    const val FLAG_ANDROID_MIC: Int = 0x02
    const val FLAG_SILENCE_KEEPALIVE: Int = 0x04
}

data class AudioPacket(
    val sequence: Long,
    val timestampUs: Long,
    val flags: Int,
    val pcmBytes: ByteArray
) {
    val isEncrypted: Boolean get() = (flags and ProtocolConstants.FLAG_ENCRYPTED) != 0
    val isAndroidMic: Boolean get() = (flags and ProtocolConstants.FLAG_ANDROID_MIC) != 0
    val isSilenceKeepalive: Boolean get() = (flags and ProtocolConstants.FLAG_SILENCE_KEEPALIVE) != 0
}

object ProtocolCrypto {
    private val secureRandom = SecureRandom()

    fun randomNonce(bytes: Int = 16): ByteArray {
        return ByteArray(bytes).also { secureRandom.nextBytes(it) }
    }

    fun generateEcKeyPair(): KeyPair {
        val kpg = KeyPairGenerator.getInstance("EC")
        kpg.initialize(ECGenParameterSpec("secp256r1"))
        return kpg.generateKeyPair()
    }

    @OptIn(ExperimentalEncodingApi::class)
    fun deriveSharedSecret(privateKey: java.security.PrivateKey, peerPublicDerBase64: String): ByteArray {
        val peerBytes = Base64.decode(peerPublicDerBase64)
        val keyFactory = KeyFactory.getInstance("EC")
        val peerPub = keyFactory.generatePublic(X509EncodedKeySpec(peerBytes))
        val ka = KeyAgreement.getInstance("ECDH")
        ka.init(privateKey)
        ka.doPhase(peerPub, true)
        return ka.generateSecret()
    }

    fun hkdfSha256(ikm: ByteArray, salt: ByteArray, info: ByteArray, length: Int = 32): ByteArray {
        val prkMac = Mac.getInstance("HmacSHA256")
        val actualSalt = if (salt.isEmpty()) ByteArray(32) else salt
        prkMac.init(SecretKeySpec(actualSalt, "HmacSHA256"))
        val prk = prkMac.doFinal(ikm)

        val result = ByteArray(length)
        var t = ByteArray(0)
        var offset = 0
        var counter = 1
        while (offset < length) {
            val mac = Mac.getInstance("HmacSHA256")
            mac.init(SecretKeySpec(prk, "HmacSHA256"))
            mac.update(t)
            mac.update(info)
            mac.update(counter.toByte())
            t = mac.doFinal()
            val copyLen = minOf(t.size, length - offset)
            System.arraycopy(t, 0, result, offset, copyLen)
            offset += copyLen
            counter++
        }
        return result
    }

    fun deriveSessionKey(
        sharedSecret: ByteArray,
        clientNonce: ByteArray,
        serverNonce: ByteArray
    ): SecretKey {
        val salt = ByteArray(clientNonce.size + serverNonce.size)
        System.arraycopy(clientNonce, 0, salt, 0, clientNonce.size)
        System.arraycopy(serverNonce, 0, salt, clientNonce.size, serverNonce.size)
        val raw = hkdfSha256(sharedSecret, salt, "FST1-AES256-GCM".toByteArray(), 32)
        return SecretKeySpec(raw, "AES")
    }

    fun computePairingProof(pairingCode: String, clientNonce: ByteArray, clientPubDer: ByteArray): ByteArray {
        val mac = Mac.getInstance("HmacSHA256")
        mac.init(SecretKeySpec(pairingCode.trim().toByteArray(Charsets.UTF_8), "HmacSHA256"))
        mac.update(clientNonce)
        mac.update(clientPubDer)
        return mac.doFinal()
    }

    fun encryptAesGcm(key: SecretKey, iv: ByteArray, plaintext: ByteArray, aad: ByteArray? = null): ByteArray {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key, GCMParameterSpec(128, iv))
        if (aad != null) {
            cipher.updateAAD(aad)
        }
        return cipher.doFinal(plaintext)
    }

    fun decryptAesGcm(key: SecretKey, iv: ByteArray, ciphertext: ByteArray, aad: ByteArray? = null): ByteArray {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, iv))
        if (aad != null) {
            cipher.updateAAD(aad)
        }
        return cipher.doFinal(ciphertext)
    }

    fun buildAudioIv(directionPrefix: Byte, sequence: Long): ByteArray {
        val buf = ByteBuffer.allocate(12).order(ByteOrder.BIG_ENDIAN)
        buf.put('F'.code.toByte())
        buf.put('S'.code.toByte())
        buf.put('T'.code.toByte())
        buf.put(directionPrefix)
        buf.putLong(sequence)
        return buf.array()
    }

    @OptIn(ExperimentalEncodingApi::class)
    fun encodeControlJson(key: SecretKey?, json: JSONObject): ByteArray {
        val raw = json.toString().toByteArray(Charsets.UTF_8)
        if (key == null) return raw
        val iv = randomNonce(12)
        val ct = encryptAesGcm(key, iv, raw)
        val wrapper = JSONObject().apply {
            put("enc", true)
            put("iv", Base64.encode(iv))
            put("ct", Base64.encode(ct))
        }
        return wrapper.toString().toByteArray(Charsets.UTF_8)
    }

    @OptIn(ExperimentalEncodingApi::class)
    fun decodeControlJson(key: SecretKey?, rawBytes: ByteArray): JSONObject {
        val outer = JSONObject(String(rawBytes, Charsets.UTF_8))
        if (!outer.optBoolean("enc", false)) {
            return outer
        }
        requireNotNull(key) { "Received encrypted control packet before key exchange" }
        val iv = Base64.decode(outer.getString("iv"))
        val ct = Base64.decode(outer.getString("ct"))
        val pt = decryptAesGcm(key, iv, ct)
        return JSONObject(String(pt, Charsets.UTF_8))
    }
}

object FrameCodec {
    fun encodeAudioPacket(
        sequence: Long,
        timestampUs: Long,
        flags: Int,
        pcmBytes: ByteArray,
        sessionKey: SecretKey?
    ): ByteArray {
        val header = ByteBuffer.allocate(ProtocolConstants.HEADER_SIZE).order(ByteOrder.BIG_ENDIAN)
        header.put(ProtocolConstants.MAGIC)
        header.put(ProtocolConstants.VERSION)
        val effectiveFlags = if (sessionKey != null) flags or ProtocolConstants.FLAG_ENCRYPTED else flags and ProtocolConstants.FLAG_ENCRYPTED.inv()
        header.put(effectiveFlags.toByte())
        header.putInt(sequence.toInt())
        header.putLong(timestampUs)

        val payload = if (sessionKey != null) {
            val dirByte: Byte = if ((effectiveFlags and ProtocolConstants.FLAG_ANDROID_MIC) != 0) 0x4D else 0x4C
            val iv = ProtocolCrypto.buildAudioIv(dirByte, sequence)
            ProtocolCrypto.encryptAesGcm(sessionKey, iv, pcmBytes, header.array().copyOfRange(0, 18))
        } else {
            pcmBytes
        }

        header.putShort(payload.size.toShort())
        val packet = ByteArray(ProtocolConstants.HEADER_SIZE + payload.size)
        System.arraycopy(header.array(), 0, packet, 0, ProtocolConstants.HEADER_SIZE)
        System.arraycopy(payload, 0, packet, ProtocolConstants.HEADER_SIZE, payload.size)
        return packet
    }

    fun decodeAudioPacket(
        packetBytes: ByteArray,
        length: Int,
        sessionKey: SecretKey?
    ): AudioPacket? {
        if (length < ProtocolConstants.HEADER_SIZE) return null
        if (packetBytes[0] != ProtocolConstants.MAGIC[0] ||
            packetBytes[1] != ProtocolConstants.MAGIC[1] ||
            packetBytes[2] != ProtocolConstants.MAGIC[2] ||
            packetBytes[3] != ProtocolConstants.MAGIC[3]
        ) return null
        if (packetBytes[4] != ProtocolConstants.VERSION) return null

        val buf = ByteBuffer.wrap(packetBytes, 0, length).order(ByteOrder.BIG_ENDIAN)
        buf.position(5)
        val flags = buf.get().toInt() and 0xFF
        val sequence = buf.getInt().toLong() and 0xFFFFFFFFL
        val timestampUs = buf.getLong()
        val payloadLen = buf.getShort().toInt() and 0xFFFF
        if (ProtocolConstants.HEADER_SIZE + payloadLen > length) return null

        val payload = ByteArray(payloadLen)
        buf.get(payload, 0, payloadLen)

        val isEncrypted = (flags and ProtocolConstants.FLAG_ENCRYPTED) != 0
        val pcm = if (isEncrypted) {
            val key = sessionKey ?: return null
            val dirByte: Byte = if ((flags and ProtocolConstants.FLAG_ANDROID_MIC) != 0) 0x4D else 0x4C
            val iv = ProtocolCrypto.buildAudioIv(dirByte, sequence)
            val aad = packetBytes.copyOfRange(0, 18)
            ProtocolCrypto.decryptAesGcm(key, iv, payload, aad)
        } else {
            payload
        }

        return AudioPacket(
            sequence = sequence,
            timestampUs = timestampUs,
            flags = flags,
            pcmBytes = pcm
        )
    }
}

object PairingUriParser {
    fun parse(rawInput: String): PairingPayload? {
        val trimmed = rawInput.trim()
        if (trimmed.startsWith("famsound://", ignoreCase = true)) {
            return try {
                val uri = URI(trimmed)
                val params = (uri.rawQuery ?: "").split("&").mapNotNull { pair ->
                    val idx = pair.indexOf('=')
                    if (idx <= 0) null
                    else URLDecoder.decode(pair.substring(0, idx), "UTF-8") to
                        URLDecoder.decode(pair.substring(idx + 1), "UTF-8")
                }.toMap()
                val host = params["host"]?.takeIf { it.isNotBlank() } ?: return null
                val port = params["port"]?.toIntOrNull() ?: ProtocolConstants.CONTROL_PORT
                val code = params["code"]?.takeIf { it.isNotBlank() } ?: ""
                val name = params["name"]?.takeIf { it.isNotBlank() } ?: host
                val os = params["os"]?.takeIf { it.isNotBlank() } ?: "Desktop"
                PairingPayload(host, port, code, name, os)
            } catch (_: Exception) {
                null
            }
        }
        if (trimmed.startsWith("{")) {
            return try {
                val obj = JSONObject(trimmed)
                val host = obj.optString("host").takeIf { it.isNotBlank() } ?: return null
                val port = obj.optInt("port", ProtocolConstants.CONTROL_PORT)
                val code = obj.optString("code", "")
                val name = obj.optString("name", host)
                val os = obj.optString("os", "Desktop")
                PairingPayload(host, port, code, name, os)
            } catch (_: Exception) {
                null
            }
        }
        return null
    }
}
