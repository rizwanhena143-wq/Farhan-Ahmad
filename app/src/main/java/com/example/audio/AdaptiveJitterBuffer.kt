package com.example.audio

import com.example.protocol.AudioPacket
import com.example.protocol.ProtocolConstants
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.TreeMap
import kotlin.math.abs

/**
 * Adaptive jitter buffer with sequence-ordered playback, packet-loss concealment (PLC),
 * and micro-drift sample trimming/duplication to stay synchronized without clicks.
 */
class AdaptiveJitterBuffer(
    private var targetBufferMs: Int = 45,
    private val maxBufferFrames: Int = 32
) {
    private val queue = TreeMap<Long, AudioPacket>()
    private var nextExpectedSeq: Long = -1L
    private var lastArrivalNs: Long = 0L
    private var interArrivalJitterMs: Double = 0.0
    private var lastFrameBytes: ByteArray = ByteArray(ProtocolConstants.RAW_PCM_FRAME_BYTES)

    @Volatile
    var packetsReceived: Long = 0L
        private set

    @Volatile
    var packetsDropped: Long = 0L
        private set

    @Volatile
    var packetsRecovered: Long = 0L
        private set

    @Synchronized
    fun setTargetBufferMs(ms: Int) {
        targetBufferMs = ms.coerceIn(15, 220)
    }

    @Synchronized
    fun push(packet: AudioPacket, nowNs: Long = System.nanoTime()) {
        packetsReceived++

        if (lastArrivalNs > 0L) {
            val interArrivalMs = (nowNs - lastArrivalNs) / 1_000_000.0
            val delta = abs(interArrivalMs - ProtocolConstants.FRAME_DURATION_MS)
            interArrivalJitterMs += (delta - interArrivalJitterMs) * 0.125
        }
        lastArrivalNs = nowNs

        if (nextExpectedSeq < 0L) {
            nextExpectedSeq = packet.sequence
        }

        // Drop packets that arrived too late past playback cursor
        if (packet.sequence < nextExpectedSeq) {
            packetsDropped++
            return
        }

        queue[packet.sequence] = packet

        // Cap buffer overflow to prevent unbounded latency growth
        while (queue.size > maxBufferFrames) {
            val oldest = queue.firstKey()
            queue.remove(oldest)
            if (oldest >= nextExpectedSeq) {
                nextExpectedSeq = oldest + 1
            }
            packetsDropped++
        }
    }

    @Synchronized
    fun isReadyToStart(): Boolean {
        val targetFrames = (targetBufferMs / ProtocolConstants.FRAME_DURATION_MS).coerceAtLeast(1)
        return queue.size >= targetFrames
    }

    /**
     * Pulls the next 10ms PCM frame, applying PLC attenuation on packet loss or
     * drift trim when queue fill exceeds target + hysteresis.
     */
    @Synchronized
    fun popFrame(driftCorrectionEnabled: Boolean): ByteArray? {
        if (nextExpectedSeq < 0L || queue.isEmpty()) return null

        // Drift trim: if queue accumulates > target + 40ms, skip oldest frame smoothly
        val targetFrames = (targetBufferMs / ProtocolConstants.FRAME_DURATION_MS).coerceAtLeast(1)
        if (driftCorrectionEnabled && queue.size > targetFrames + 4) {
            val skipSeq = queue.firstKey()
            queue.remove(skipSeq)
            nextExpectedSeq = skipSeq + 1
            packetsDropped++
        }

        val exact = queue.remove(nextExpectedSeq)
        if (exact != null) {
            nextExpectedSeq++
            lastFrameBytes = exact.pcmBytes
            return exact.pcmBytes
        }

        // Packet missing: check if future packets exist -> perform smooth PLC fade
        val nextAvailable = queue.firstKey()
        if (nextAvailable != null && nextAvailable - nextExpectedSeq <= 3) {
            nextExpectedSeq++
            packetsRecovered++
            return generateConcealmentFrame()
        }

        // Large gap: resync cursor to next available packet
        if (nextAvailable != null) {
            nextExpectedSeq = nextAvailable + 1
            val jumped = queue.remove(nextAvailable)
            if (jumped != null) {
                lastFrameBytes = jumped.pcmBytes
                return jumped.pcmBytes
            }
        }
        return null
    }

    private fun generateConcealmentFrame(): ByteArray {
        val concealed = ByteArray(lastFrameBytes.size)
        val inBuf = ByteBuffer.wrap(lastFrameBytes).order(ByteOrder.LITTLE_ENDIAN)
        val outBuf = ByteBuffer.wrap(concealed).order(ByteOrder.LITTLE_ENDIAN)
        val totalShorts = lastFrameBytes.size / 2
        for (i in 0 until totalShorts) {
            val sample = inBuf.getShort()
            // Gentle 0.65x decay per concealed frame prevents harsh clicks
            val decayed = (sample * 0.65f).toInt().coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort()
            outBuf.putShort(decayed)
        }
        lastFrameBytes = concealed
        return concealed
    }

    @Synchronized
    fun currentBufferFillMs(): Double = queue.size * ProtocolConstants.FRAME_DURATION_MS.toDouble()

    @Synchronized
    fun jitterMs(): Double = interArrivalJitterMs

    @Synchronized
    fun packetLossPercent(): Double {
        val total = packetsReceived + packetsDropped + packetsRecovered
        if (total == 0L) return 0.0
        return ((packetsDropped + packetsRecovered).toDouble() / total.toDouble()) * 100.0
    }

    @Synchronized
    fun reset() {
        queue.clear()
        nextExpectedSeq = -1L
        lastArrivalNs = 0L
        interArrivalJitterMs = 0.0
        packetsReceived = 0L
        packetsDropped = 0L
        packetsRecovered = 0L
        lastFrameBytes = ByteArray(ProtocolConstants.RAW_PCM_FRAME_BYTES)
    }
}
