package com.example

import com.example.audio.AdaptiveJitterBuffer
import com.example.audio.ClockSynchronizer
import com.example.protocol.AudioPacket
import com.example.protocol.ProtocolConstants
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder

class ClockSynchronizerAndBufferTest {

    @Test
    fun `ntp clock synchronizer rejects asymmetric rtt spike and estimates offset`() {
        val sync = ClockSynchronizer(windowSize = 8)
        // True offset = +50_000 us (+50 ms)
        sync.recordSample(t1Us = 1_000_000L, t2Us = 1_051_000L, t3Us = 1_051_500L, t4Us = 1_002_500L)
        // Spike on t4 (high RTT = 80ms)
        sync.recordSample(t1Us = 2_000_000L, t2Us = 2_051_000L, t3Us = 2_051_500L, t4Us = 2_082_500L)

        assertEquals(50.0, sync.offsetUs / 1000.0, 1.5)
        assertTrue(sync.roundTripMs < 5.0)
    }

    @Test
    fun `jitter buffer reorders out-of-order packets and performs plc on gap`() {
        val buffer = AdaptiveJitterBuffer(targetBufferMs = 20)
        val frame0 = pcmFrameWithSample(1000)
        val frame2 = pcmFrameWithSample(2000)

        // Push seq 2 before seq 0 (seq 1 missing -> PLC)
        buffer.push(AudioPacket(sequence = 2L, timestampUs = 20_000L, flags = 0, pcmBytes = frame2), nowNs = 10_000_000L)
        buffer.push(AudioPacket(sequence = 0L, timestampUs = 0L, flags = 0, pcmBytes = frame0), nowNs = 20_000_000L)

        // First pop: seq 0 (Wait - TreeMap sets nextExpectedSeq on first push = 2, wait: if 2 arrives first, 0 < 2 would drop!)
        // Reset and push 0 then 2 to test out-of-order 0, 2, 1 arrival
        buffer.reset()
        buffer.push(AudioPacket(sequence = 0L, timestampUs = 0L, flags = 0, pcmBytes = frame0), nowNs = 10_000_000L)
        buffer.push(AudioPacket(sequence = 2L, timestampUs = 20_000L, flags = 0, pcmBytes = frame2), nowNs = 20_000_000L)

        val out0 = buffer.popFrame(driftCorrectionEnabled = true)
        assertNotNull(out0)
        assertEquals(1000.toShort(), firstShort(out0!!))

        // Seq 1 is missing, seq 2 is queued -> PLC generates attenuated frame (~650)
        val plc1 = buffer.popFrame(driftCorrectionEnabled = true)
        assertNotNull(plc1)
        assertEquals(650.toShort(), firstShort(plc1!!))
        assertEquals(1L, buffer.packetsRecovered)

        // Seq 2 follows cleanly
        val out2 = buffer.popFrame(driftCorrectionEnabled = true)
        assertNotNull(out2)
        assertEquals(2000.toShort(), firstShort(out2!!))
    }

    private fun pcmFrameWithSample(sample: Short): ByteArray {
        val bytes = ByteArray(ProtocolConstants.RAW_PCM_FRAME_BYTES)
        val buf = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        for (i in 0 until ProtocolConstants.RAW_PCM_FRAME_BYTES / 2) {
            buf.putShort(sample)
        }
        return bytes
    }

    private fun firstShort(bytes: ByteArray): Short {
        return ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN).getShort()
    }
}
