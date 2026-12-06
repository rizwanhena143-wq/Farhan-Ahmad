package com.example.audio

import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import androidx.core.content.ContextCompat
import com.example.protocol.FrameCodec
import com.example.protocol.ProtocolConstants
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.nio.ByteBuffer
import java.nio.ByteOrder
import javax.crypto.SecretKey
import kotlin.math.sqrt

/**
 * Captures Android microphone input (only when RECORD_AUDIO permission is granted)
 * and streams encrypted 48kHz stereo PCM16 frames back to the desktop companion.
 */
class AndroidMicStreamer(private val context: Context) {
    private var captureJob: Job? = null

    @Volatile
    var latestMicRms: Float = 0f
        private set

    @Volatile
    var isRunning: Boolean = false
        private set

    fun hasMicPermission(): Boolean {
        return ContextCompat.checkSelfPermission(
            context,
            android.Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED
    }

    @SuppressLint("MissingPermission")
    fun start(
        scope: CoroutineScope,
        targetHost: String,
        targetAudioPort: Int,
        sessionKeyProvider: () -> SecretKey?
    ): Boolean {
        if (!hasMicPermission()) return false
        if (isRunning) return true

        val minBuf = AudioRecord.getMinBufferSize(
            ProtocolConstants.SAMPLE_RATE_HZ,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT
        ).coerceAtLeast(ProtocolConstants.SAMPLES_PER_CHANNEL * 2 * 4)

        val recorder = try {
            AudioRecord(
                MediaRecorder.AudioSource.VOICE_COMMUNICATION,
                ProtocolConstants.SAMPLE_RATE_HZ,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT,
                minBuf
            )
        } catch (_: Exception) {
            return false
        }

        if (recorder.state != AudioRecord.STATE_INITIALIZED) {
            recorder.release()
            return false
        }

        isRunning = true
        captureJob = scope.launch(Dispatchers.IO) {
            val monoBytes = ByteArray(ProtocolConstants.SAMPLES_PER_CHANNEL * 2)
            val stereoBytes = ByteArray(ProtocolConstants.RAW_PCM_FRAME_BYTES)
            var socket: DatagramSocket? = null
            var seq = 0L

            try {
                socket = DatagramSocket()
                val destAddress = InetAddress.getByName(targetHost)
                recorder.startRecording()

                while (isActive && isRunning) {
                    val read = recorder.read(monoBytes, 0, monoBytes.size)
                    if (read == monoBytes.size) {
                        val inBuf = ByteBuffer.wrap(monoBytes).order(ByteOrder.LITTLE_ENDIAN)
                        val outBuf = ByteBuffer.wrap(stereoBytes).order(ByteOrder.LITTLE_ENDIAN)
                        var sumSq = 0.0
                        for (i in 0 until ProtocolConstants.SAMPLES_PER_CHANNEL) {
                            val sample = inBuf.getShort()
                            val norm = sample.toFloat() / 32768f
                            sumSq += norm * norm
                            outBuf.putShort(sample)
                            outBuf.putShort(sample)
                        }
                        latestMicRms = sqrt(sumSq / ProtocolConstants.SAMPLES_PER_CHANNEL).toFloat().coerceIn(0f, 1f)

                        val packetBytes = FrameCodec.encodeAudioPacket(
                            sequence = seq++,
                            timestampUs = System.nanoTime() / 1000L,
                            flags = ProtocolConstants.FLAG_ANDROID_MIC,
                            pcmBytes = stereoBytes,
                            sessionKey = sessionKeyProvider()
                        )
                        socket.send(DatagramPacket(packetBytes, packetBytes.size, destAddress, targetAudioPort))
                    }
                }
            } catch (_: Exception) {
            } finally {
                isRunning = false
                latestMicRms = 0f
                try {
                    recorder.stop()
                } catch (_: Exception) {
                }
                recorder.release()
                socket?.close()
            }
        }
        return true
    }

    fun stop() {
        isRunning = false
        captureJob?.cancel()
        captureJob = null
        latestMicRms = 0f
    }
}
