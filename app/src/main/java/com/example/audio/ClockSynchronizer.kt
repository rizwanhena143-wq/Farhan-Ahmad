package com.example.audio

import kotlin.math.abs

/**
 * NTP-style 4-timestamp clock offset, RTT, and linear clock drift estimator.
 *
 * t1 = Android local monotonic clock (us) when sync_ping sent
 * t2 = Desktop capture clock (us) when sync_ping received
 * t3 = Desktop capture clock (us) when sync_pong sent
 * t4 = Android local monotonic clock (us) when sync_pong received
 *
 * offsetUs = desktopClock - androidClock = ((t2 - t1) + (t3 - t4)) / 2
 */
class ClockSynchronizer(
    private val windowSize: Int = 10
) {
    private data class Sample(
        val androidTimeUs: Long,
        val offsetUs: Long,
        val rttUs: Long
    )

    private val samples = ArrayDeque<Sample>()

    @Volatile
    var offsetUs: Long = 0L
        private set

    @Volatile
    var roundTripMs: Double = 0.0
        private set

    @Volatile
    var driftPpm: Double = 0.0
        private set

    private var initialized = false

    @Synchronized
    fun recordSample(t1Us: Long, t2Us: Long, t3Us: Long, t4Us: Long) {
        val rttUs = ((t4Us - t1Us) - (t3Us - t2Us)).coerceAtLeast(100L)
        val rawOffsetUs = ((t2Us - t1Us) + (t3Us - t4Us)) / 2L

        samples.addLast(Sample(t4Us, rawOffsetUs, rttUs))
        while (samples.size > windowSize) {
            samples.removeFirst()
        }

        // Minimum-RTT sample gives the least asymmetric queuing delay
        val best = samples.minByOrNull { it.rttUs } ?: return
        roundTripMs = best.rttUs / 1000.0

        if (!initialized) {
            offsetUs = best.offsetUs
            initialized = true
        } else {
            val delta = best.offsetUs - offsetUs
            // Step immediately if clock jump > 30ms, otherwise smooth with EMA
            offsetUs = if (abs(delta) > 30_000L) {
                best.offsetUs
            } else {
                offsetUs + (delta * 0.25).toLong()
            }
        }

        if (samples.size >= 4) {
            driftPpm = estimateDriftPpm()
        }
    }

    private fun estimateDriftPpm(): Double {
        val first = samples.first()
        val last = samples.last()
        val dtUs = (last.androidTimeUs - first.androidTimeUs).toDouble()
        if (dtUs < 500_000.0) return 0.0
        val dOffsetUs = (last.offsetUs - first.offsetUs).toDouble()
        return ((dOffsetUs / dtUs) * 1_000_000.0).coerceIn(-500.0, 500.0)
    }

    fun desktopToAndroidTimeUs(desktopTimestampUs: Long): Long {
        return desktopTimestampUs - offsetUs
    }

    @Synchronized
    fun reset() {
        samples.clear()
        offsetUs = 0L
        roundTripMs = 0.0
        driftPpm = 0.0
        initialized = false
    }
}
