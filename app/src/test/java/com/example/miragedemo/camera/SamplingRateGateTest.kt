package com.example.miragedemo.camera

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SamplingRateGateTest {

    @Test
    fun `rejects frames when paused or invisible and enforces sampling interval cooldown`() {
        var fakeNowMs = 1_000L
        val gate = SamplingRateGate(clockMsProvider = { fakeNowMs })

        // Blocked when app is invisible / screen off / frozen
        assertFalse(gate.tryAcquire(isPaused = true, samplingIntervalMs = 1_000L))

        // First visible frame acquires immediately
        assertTrue(gate.tryAcquire(isPaused = false, samplingIntervalMs = 1_000L))
        // Concurrent frame while in-flight is dropped
        assertFalse(gate.tryAcquire(isPaused = false, samplingIntervalMs = 1_000L))

        // Inference finishes at t = 1100ms
        fakeNowMs = 1_100L
        gate.release(recordSampleTimestamp = true)

        // Frame arriving 400ms later (t = 1500ms < 1100 + 1000) is throttled
        fakeNowMs = 1_500L
        assertFalse(gate.tryAcquire(isPaused = false, samplingIntervalMs = 1_000L))

        // Frame arriving at t = 2100ms (>= 1000ms after completion) is accepted
        fakeNowMs = 2_100L
        assertTrue(gate.tryAcquire(isPaused = false, samplingIntervalMs = 1_000L))
        gate.release(recordSampleTimestamp = true)

        // Resetting throttle (e.g. user lowers rate or resumes foreground) allows immediate sample
        fakeNowMs = 2_200L
        gate.resetThrottle()
        assertTrue(gate.tryAcquire(isPaused = false, samplingIntervalMs = 1_000L))
        gate.release(recordSampleTimestamp = true)
    }

    @Test
    fun `continuous 0ms mode allows immediate back-to-back frame acquisition after release`() {
        var fakeNowMs = 5_000L
        val gate = SamplingRateGate(clockMsProvider = { fakeNowMs })

        assertTrue(gate.tryAcquire(isPaused = false, samplingIntervalMs = 0L))
        gate.release(recordSampleTimestamp = true)

        // Even 1ms later, 0ms continuous mode accepts the next frame
        fakeNowMs = 5_001L
        assertTrue(gate.tryAcquire(isPaused = false, samplingIntervalMs = 0L))
        gate.release(recordSampleTimestamp = true)
    }
}
