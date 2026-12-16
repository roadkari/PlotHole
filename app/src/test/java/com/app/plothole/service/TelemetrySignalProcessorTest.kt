package com.app.plothole.service

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TelemetrySignalProcessorTest {

    private val msToNs = 1_000_000L

    @Test
    fun resamples200HzInputToExact100HzWith50PercentOverlap() {
        val processor = TelemetrySignalProcessor()
        val t0Ns = 1_000L * msToNs
        val wall0 = 1_700_000_000_000L

        // Establish initial valid GPS lock at 50 km/h
        processor.onLocationFix(GeoFix(t0Ns, 19.2400, 73.1300, speedKmh = 50.0f, accuracyM = 5.0f))

        val emittedWindows = mutableListOf<UnanchoredWindow>()
        // Feed 150 samples at 200 Hz (5 ms spacing = 750 ms total -> 75 resampled 100 Hz samples)
        // Expected emissions:
        //   - Window 1 at 490 ms (sample #50)
        //   - Window 2 at 740 ms (sample #75, via 25-sample stride)
        for (i in 0 until 150) {
            val tsNs = t0Ns + i * 5L * msToNs
            val value = i.toFloat()
            val out = processor.onAccelerometerSample(
                sensorTimestampNs = tsNs,
                x = value,
                y = value * 2f,
                z = value * 3f,
                nowMonoNs = tsNs,
                nowWallMs = wall0 + i * 5L,
                predictClass = { _, _ -> 1 }
            )
            emittedWindows.addAll(out)
        }

        assertEquals(2, emittedWindows.size)
        assertEquals(50, emittedWindows[0].z.size)
        assertEquals(50, emittedWindows[1].z.size)

        // Trailing 25 samples of window 0 must match leading 25 samples of window 1
        val w0Tail = emittedWindows[0].z.sliceArray(25 until 50)
        val w1Head = emittedWindows[1].z.sliceArray(0 until 25)
        assertArrayEquals(w0Tail, w1Head, 1e-4f)
    }

    @Test
    fun stationaryGuardPausesInferenceAndClearsPartialBufferBelow5Kmh() {
        val processor = TelemetrySignalProcessor()
        val t0Ns = 1_000L * msToNs

        // Stopped at a red light (2.0 km/h < 5.0 km/h)
        processor.onLocationFix(GeoFix(t0Ns, 19.2400, 73.1300, speedKmh = 2.0f, accuracyM = 4.0f))

        var predictCalls = 0
        for (i in 0 until 100) {
            val tsNs = t0Ns + i * 10L * msToNs
            val out = processor.onAccelerometerSample(
                sensorTimestampNs = tsNs,
                x = 0f,
                y = 0f,
                z = 15.0f, // Heavy idle vibration
                nowMonoNs = tsNs,
                nowWallMs = 1_700_000_000_000L + i * 10L,
                predictClass = { _, _ ->
                    predictCalls++
                    3
                }
            )
            assertTrue(out.isEmpty())
        }

        assertEquals(0, predictCalls)
    }

    @Test
    fun interpolatesSubSecondWindowsLinearlyAcrossOneSecondGpsBracket() {
        val processor = TelemetrySignalProcessor()
        val t0Ns = 1_000L * msToNs
        val t1Ns = 2_000L * msToNs // +1000 ms
        val wall0 = 1_700_000_000_000L

        processor.onLocationFix(GeoFix(t0Ns, 19.0000, 73.0000, speedKmh = 40.0f, accuracyM = 6.0f))

        // Feed 80 samples at 100 Hz (0 ms to 790 ms) -> emits 2 windows:
        //   - Window 1 ends at 490 ms -> midpoint = 240 ms (alpha = 0.24)
        //   - Window 2 ends at 740 ms -> midpoint = 490 ms (alpha = 0.49)
        for (i in 0 until 80) {
            val tsNs = t0Ns + i * 10L * msToNs
            processor.onAccelerometerSample(
                sensorTimestampNs = tsNs,
                x = 0.1f,
                y = 0.2f,
                z = 1.0f,
                nowMonoNs = tsNs,
                nowWallMs = wall0 + i * 10L,
                predictClass = { _, _ -> 2 }
            )
        }

        // Second GPS fix arrives at +1000 ms with accuracy 9.0 m and speed 60 km/h
        val anchored = processor.onLocationFix(
            GeoFix(t1Ns, 19.0010, 73.0020, speedKmh = 60.0f, accuracyM = 9.0f)
        )

        assertEquals(2, anchored.size)

        // Window 1 (alpha = 0.24)
        assertEquals(19.00024, anchored[0].interpLat, 1e-7)
        assertEquals(73.00048, anchored[0].interpLng, 1e-7)
        assertEquals(44.8f, anchored[0].interpSpeedKmh, 1e-3f)
        assertEquals(9.0f, anchored[0].gpsAccuracyM, 1e-3f)

        // Window 2 (alpha = 0.49)
        assertEquals(19.00049, anchored[1].interpLat, 1e-7)
        assertEquals(73.00098, anchored[1].interpLng, 1e-7)
        assertEquals(49.8f, anchored[1].interpSpeedKmh, 1e-3f)
    }

    @Test
    fun dropsUnanchoredWindowsWhenGpsGapExceedsTwoSeconds() {
        val processor = TelemetrySignalProcessor()
        val t0Ns = 1_000L * msToNs
        val wall0 = 1_700_000_000_000L

        processor.onLocationFix(GeoFix(t0Ns, 19.0000, 73.0000, speedKmh = 50.0f, accuracyM = 5.0f))

        // Emit one window at 490 ms
        for (i in 0 until 50) {
            val tsNs = t0Ns + i * 10L * msToNs
            processor.onAccelerometerSample(
                sensorTimestampNs = tsNs,
                x = 0f,
                y = 0f,
                z = 2.0f,
                nowMonoNs = tsNs,
                nowWallMs = wall0 + i * 10L,
                predictClass = { _, _ -> 1 }
            )
        }

        // Next GPS fix arrives after a 2.5 s tunnel outage (> 2.0 s cap) -> must NOT extrapolate
        val anchored = processor.onLocationFix(
            GeoFix(t0Ns + 2_500L * msToNs, 19.0030, 73.0030, speedKmh = 50.0f, accuracyM = 5.0f)
        )
        assertTrue(anchored.isEmpty())
    }

    @Test
    fun rejectsLowAccuracyGpsFixesAndClearsLock() {
        val processor = TelemetrySignalProcessor()
        val t0Ns = 1_000L * msToNs

        processor.onLocationFix(GeoFix(t0Ns, 19.0000, 73.0000, speedKmh = 50.0f, accuracyM = 5.0f))
        assertTrue(processor.hasValidGpsLock)

        // Poor fix (25 m > 20 m limit) clears lock and drops buffered state
        val anchored = processor.onLocationFix(
            GeoFix(t0Ns + 1_000L * msToNs, 19.0001, 73.0001, speedKmh = 50.0f, accuracyM = 25.0f)
        )
        assertFalse(processor.hasValidGpsLock)
        assertTrue(anchored.isEmpty())
    }
}