package com.example.audio

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.os.Build
import com.example.model.WaveformSnapshot
import com.example.protocol.ProtocolConstants
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs
import kotlin.math.sqrt

/**
 * Low-latency 48 kHz 16-bit stereo PCM AudioTrack wrapper with real-time
 * volume/mute control and stereo RMS / spectrum meter computation.
 */
class AudioTrackPlayer {
    private var audioTrack: AudioTrack? = null

    @Volatile
    private var volume: Float = 0.85f

    @Volatile
    private var muted: Boolean = false

    @Volatile
    var isStarted: Boolean = false
        private set

    fun start(lowLatencyMode: Boolean = true) {
        if (audioTrack != null) return

        val minBufSize = AudioTrack.getMinBufferSize(
            ProtocolConstants.SAMPLE_RATE_HZ,
            AudioFormat.CHANNEL_OUT_STEREO,
            AudioFormat.ENCODING_PCM_16BIT
        ).coerceAtLeast(ProtocolConstants.RAW_PCM_FRAME_BYTES * 4)

        val targetBufferBytes = if (lowLatencyMode) {
            minBufSize
        } else {
            minBufSize * 2
        }

        val attributes = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_MEDIA)
            .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
            .build()

        val format = AudioFormat.Builder()
            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
            .setSampleRate(ProtocolConstants.SAMPLE_RATE_HZ)
            .setChannelMask(AudioFormat.CHANNEL_OUT_STEREO)
            .build()

        val builder = AudioTrack.Builder()
            .setAudioAttributes(attributes)
            .setAudioFormat(format)
            .setBufferSizeInBytes(targetBufferBytes)
            .setTransferMode(AudioTrack.MODE_STREAM)

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            builder.setPerformanceMode(
                if (lowLatencyMode) AudioTrack.PERFORMANCE_MODE_LOW_LATENCY
                else AudioTrack.PERFORMANCE_MODE_POWER_SAVING
            )
        }

        val track = builder.build()
        applyGainToTrack(track)
        track.play()
        audioTrack = track
        isStarted = true
    }

    fun setVolume(newVolume: Float, isMuted: Boolean) {
        volume = newVolume.coerceIn(0f, 1f)
        muted = isMuted
        audioTrack?.let { applyGainToTrack(it) }
    }

    private fun applyGainToTrack(track: AudioTrack) {
        val gain = if (muted) 0f else volume
        track.setVolume(gain)
    }

    fun writeFrame(pcmBytes: ByteArray): Int {
        val track = audioTrack ?: return 0
        if (track.playState != AudioTrack.PLAYSTATE_PLAYING) {
            track.play()
        }
        return track.write(pcmBytes, 0, pcmBytes.size, AudioTrack.WRITE_BLOCKING)
    }

    fun analyzeWaveform(pcmBytes: ByteArray, micActive: Boolean, micRms: Float): WaveformSnapshot {
        if (pcmBytes.size < 4) {
            return WaveformSnapshot(androidMicActive = micActive, androidMicRms = micRms)
        }
        val buf = ByteBuffer.wrap(pcmBytes).order(ByteOrder.LITTLE_ENDIAN)
        val totalFrames = pcmBytes.size / 4
        var sumSqL = 0.0
        var sumSqR = 0.0
        val bands = FloatArray(20)
        val bandCounts = IntArray(20)

        for (i in 0 until totalFrames) {
            val l = buf.getShort().toFloat() / 32768f
            val r = buf.getShort().toFloat() / 32768f
            sumSqL += l * l
            sumSqR += r * r
            val bandIdx = ((i * 20) / totalFrames).coerceIn(0, 19)
            bands[bandIdx] += abs(l + r) * 0.5f
            bandCounts[bandIdx]++
        }

        val leftRms = sqrt(sumSqL / totalFrames).toFloat().coerceIn(0f, 1f)
        val rightRms = sqrt(sumSqR / totalFrames).toFloat().coerceIn(0f, 1f)
        val spectrum = List(20) { idx ->
            val avg = if (bandCounts[idx] > 0) bands[idx] / bandCounts[idx] else 0f
            (avg * 3.2f).coerceIn(0.04f, 1f)
        }

        return WaveformSnapshot(
            leftRms = leftRms,
            rightRms = rightRms,
            spectrumBars = spectrum,
            androidMicActive = micActive,
            androidMicRms = micRms
        )
    }

    fun stop() {
        isStarted = false
        audioTrack?.let { track ->
            try {
                track.pause()
                track.flush()
                track.stop()
                track.release()
            } catch (_: IllegalStateException) {
            }
        }
        audioTrack = null
    }
}
