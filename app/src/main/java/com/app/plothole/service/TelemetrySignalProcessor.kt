package com.app.plothole.service

import kotlin.math.abs
import kotlin.math.sqrt

data class GeoFix(
    val elapsedRealtimeNanos: Long,
    val latitude: Double,
    val longitude: Double,
    val speedKmh: Float,
    val accuracyM: Float
)

class UnanchoredWindow(
    val windowMidMonoNs: Long,
    val wallTimestampMs: Long,
    val riClass: Int,
    val x: FloatArray,
    val y: FloatArray,
    val z: FloatArray,
    val gravityUnit: FloatArray,
    val zMean: Float,
    val zVariance: Float
)

class AnchoredWindow(
    val wallTimestampMs: Long,
    val interpLat: Double,
    val interpLng: Double,
    val interpSpeedKmh: Float,
    val gpsAccuracyM: Float,
    val riClass: Int,
    val x: FloatArray,
    val y: FloatArray,
    val z: FloatArray,
    val gravityUnit: FloatArray,
    val zMean: Float,
    val zVariance: Float
)

class TelemetrySignalProcessor {

    companion object {
        const val MAX_GPS_ACCURACY_M = 20.0f
        const val MIN_SPEED_KMH = 5.0f
        const val MIN_GRAVITY_NORM_MS2 = 1.0f
        const val TARGET_PERIOD_NS = 10_000_000L         // Exact 10 ms (100 Hz) grid
        const val MAX_SENSOR_GAP_NS = 100_000_000L       // Reset buffer on >100 ms stall
        const val WINDOW_SIZE = 50
        const val WINDOW_STRIDE = 25                     // 50% overlap (4.0 Hz cadence)
        const val HALF_WINDOW_NS = 250_000_000L          // Midpoint of 500 ms window
        const val CLOCK_SYNC_TOLERANCE_NS = 500_000_000L // Detect non-boottime HAL clocks
        const val MAX_GPS_GAP_NS = 2_000_000_000L        // Strict 2 s interpolation cap
        const val GPS_LOCK_TIMEOUT_NS = 2_500_000_000L   // Grace margin for active GPS lock
        const val MAX_PENDING_WINDOWS = 12               // Bounded ~3 s memory cap
    }

    private val xBuffer = FloatArray(WINDOW_SIZE)
    private val yBuffer = FloatArray(WINDOW_SIZE)
    private val zBuffer = FloatArray(WINDOW_SIZE)
    private val verticalBuffer = FloatArray(WINDOW_SIZE)
    private val gxBuffer = FloatArray(WINDOW_SIZE)
    private val gyBuffer = FloatArray(WINDOW_SIZE)
    private val gzBuffer = FloatArray(WINDOW_SIZE)
    private var bufferIndex = 0

    // Unit gravity vector (defaults to flat screen-up [0, 0, 1] until TYPE_GRAVITY arrives)
    private var unitGx = 0.0f
    private var unitGy = 0.0f
    private var unitGz = 1.0f

    private var latestFix: GeoFix? = null
    private val pendingWindows = ArrayDeque<UnanchoredWindow>(MAX_PENDING_WINDOWS)

    private var lastEventTimestampMs = 0L
    private var hasPrevSample = false
    private var prevTimestampNs = 0L
    private var prevX = 0f
    private var prevY = 0f
    private var prevZ = 0f
    private var nextSampleTimeNs = 0L

    val hasValidGpsLock: Boolean
        get() = latestFix != null

    val currentSpeedKmh: Float
        get() = latestFix?.speedKmh ?: 0.0f

    fun resetAll() {
        latestFix = null
        pendingWindows.clear()
        resetResampler()
    }

    fun resetResampler() {
        hasPrevSample = false
        bufferIndex = 0
    }

    /**
     * Updates the unit gravity vector from Sensor.TYPE_GRAVITY (m/s^2).
     * Retained across GPS dropouts/stops so the mount angle stays locked.
     */
    fun onGravitySample(gx: Float, gy: Float, gz: Float) {
        if (!gx.isFinite() || !gy.isFinite() || !gz.isFinite()) return
        val norm = sqrt((gx * gx + gy * gy + gz * gz).toDouble()).toFloat()
        if (!norm.isFinite() || norm < MIN_GRAVITY_NORM_MS2) return

        unitGx = gx / norm
        unitGy = gy / norm
        unitGz = gz / norm
    }

    fun onLocationFix(fix: GeoFix): List<AnchoredWindow> {
        val hasValidCoords = fix.latitude != 0.0 && fix.longitude != 0.0
        val hasGoodAccuracy = fix.accuracyM.isFinite() && fix.accuracyM in 0.0f..MAX_GPS_ACCURACY_M

        if (!hasValidCoords || !hasGoodAccuracy) {
            resetAll()
            return emptyList()
        }

        val prevFix = latestFix
        if (prevFix == null) {
            dropWindowsUpTo(fix.elapsedRealtimeNanos)
            latestFix = fix
            return emptyList()
        }

        val dtNs = fix.elapsedRealtimeNanos - prevFix.elapsedRealtimeNanos
        // Ignore duplicate or out-of-order cached fixes
        if (dtNs <= 0L) return emptyList()

        if (dtNs > MAX_GPS_GAP_NS) {
            // GPS gap exceeded 2 s: drop unanchored windows, never extrapolate
            dropWindowsUpTo(fix.elapsedRealtimeNanos)
            latestFix = fix
            return emptyList()
        }

        val anchored = interpolateBracket(prevFix, fix, dtNs)
        latestFix = fix
        return anchored
    }

    fun onAccelerometerSample(
        sensorTimestampNs: Long,
        x: Float,
        y: Float,
        z: Float,
        nowMonoNs: Long,
        nowWallMs: Long,
        predictClass: (verticalWindow: FloatArray, speedKmh: Float) -> Int
    ): List<UnanchoredWindow> {
        val activeFix = latestFix ?: return emptyList()

        // Detect silent GPS stall (e.g., tunnel) before buffering stale windows
        if (nowMonoNs - activeFix.elapsedRealtimeNanos > GPS_LOCK_TIMEOUT_NS) {
            resetAll()
            return emptyList()
        }

        // Stationary Red-Light Guard: pause inference & clear partial buffers below 5 km/h
        val speed = activeFix.speedKmh
        if (speed < MIN_SPEED_KMH) {
            resetResampler()
            return emptyList()
        }

        val emitted = mutableListOf<UnanchoredWindow>()

        if (!hasPrevSample || sensorTimestampNs <= prevTimestampNs ||
            (sensorTimestampNs - prevTimestampNs) > MAX_SENSOR_GAP_NS
        ) {
            resetResampler()
            hasPrevSample = true
            prevTimestampNs = sensorTimestampNs
            prevX = x
            prevY = y
            prevZ = z
            nextSampleTimeNs = sensorTimestampNs + TARGET_PERIOD_NS
            pushResampledSample(
                x,
                y,
                z,
                speed,
                sensorTimestampNs,
                nowMonoNs,
                nowWallMs,
                predictClass
            )
                ?.let { emitted.add(it) }
            return emitted
        }

        val dt = (sensorTimestampNs - prevTimestampNs).toFloat()
        while (nextSampleTimeNs <= sensorTimestampNs) {
            val alpha = (nextSampleTimeNs - prevTimestampNs).toFloat() / dt
            val rx = prevX + alpha * (x - prevX)
            val ry = prevY + alpha * (y - prevY)
            val rz = prevZ + alpha * (z - prevZ)
            pushResampledSample(
                rx,
                ry,
                rz,
                speed,
                nextSampleTimeNs,
                nowMonoNs,
                nowWallMs,
                predictClass
            )
                ?.let { emitted.add(it) }
            nextSampleTimeNs += TARGET_PERIOD_NS
        }

        prevTimestampNs = sensorTimestampNs
        prevX = x
        prevY = y
        prevZ = z
        return emitted
    }

    private fun pushResampledSample(
        x: Float,
        y: Float,
        z: Float,
        speed: Float,
        sampleTimeNs: Long,
        nowMonoNs: Long,
        nowWallMs: Long,
        predictClass: (verticalWindow: FloatArray, speedKmh: Float) -> Int
    ): UnanchoredWindow? {
        xBuffer[bufferIndex] = x
        yBuffer[bufferIndex] = y
        zBuffer[bufferIndex] = z
        gxBuffer[bufferIndex] = unitGx
        gyBuffer[bufferIndex] = unitGy
        gzBuffer[bufferIndex] = unitGz
        // Earth-vertical projection: a_vertical = dot(a_linear, g / ||g||)
        verticalBuffer[bufferIndex] = x * unitGx + y * unitGy + z * unitGz
        bufferIndex++

        if (bufferIndex < WINDOW_SIZE) return null

        val predictedClass = predictClass(verticalBuffer, speed)

        // Align z_mean and z_variance to projected a_vertical (ML Guardrail 1)
        val zMean = verticalBuffer.average().toFloat()
        var varSum = 0.0
        for (v in verticalBuffer) {
            val diff = v - zMean
            varSum += diff * diff
        }
        val zVariance = (varSum / WINDOW_SIZE).toFloat()

        var emittedWindow: UnanchoredWindow? = null
        if (predictedClass in 0..3 && zMean.isFinite() && zVariance.isFinite()) {
            val windowEndMonoNs = if (abs(nowMonoNs - sampleTimeNs) < CLOCK_SYNC_TOLERANCE_NS) {
                sampleTimeNs
            } else {
                nowMonoNs
            }
            val windowMidMonoNs = windowEndMonoNs - HALF_WINDOW_NS
            val wallTs = nextMonotonicTimestampMs(nowWallMs)

            val win = UnanchoredWindow(
                windowMidMonoNs = windowMidMonoNs,
                wallTimestampMs = wallTs,
                riClass = predictedClass,
                x = xBuffer.copyOf(),
                y = yBuffer.copyOf(),
                z = zBuffer.copyOf(),
                gravityUnit = computeMeanUnitGravity(),
                zMean = zMean,
                zVariance = zVariance
            )
            if (pendingWindows.size >= MAX_PENDING_WINDOWS) {
                pendingWindows.removeFirst()
            }
            pendingWindows.addLast(win)
            emittedWindow = win
        }

        // 50% overlap: shift trailing 25 samples to the front
        System.arraycopy(xBuffer, WINDOW_STRIDE, xBuffer, 0, WINDOW_STRIDE)
        System.arraycopy(yBuffer, WINDOW_STRIDE, yBuffer, 0, WINDOW_STRIDE)
        System.arraycopy(zBuffer, WINDOW_STRIDE, zBuffer, 0, WINDOW_STRIDE)
        System.arraycopy(verticalBuffer, WINDOW_STRIDE, verticalBuffer, 0, WINDOW_STRIDE)
        System.arraycopy(gxBuffer, WINDOW_STRIDE, gxBuffer, 0, WINDOW_STRIDE)
        System.arraycopy(gyBuffer, WINDOW_STRIDE, gyBuffer, 0, WINDOW_STRIDE)
        System.arraycopy(gzBuffer, WINDOW_STRIDE, gzBuffer, 0, WINDOW_STRIDE)
        bufferIndex = WINDOW_STRIDE

        return emittedWindow
    }

    private fun computeMeanUnitGravity(): FloatArray {
        var sx = 0.0
        var sy = 0.0
        var sz = 0.0
        for (i in 0 until WINDOW_SIZE) {
            sx += gxBuffer[i]
            sy += gyBuffer[i]
            sz += gzBuffer[i]
        }
        val norm = sqrt(sx * sx + sy * sy + sz * sz)
        if (!norm.isFinite() || norm < 1e-3) {
            return floatArrayOf(0.0f, 0.0f, 1.0f)
        }
        return floatArrayOf(
            (sx / norm).toFloat(),
            (sy / norm).toFloat(),
            (sz / norm).toFloat()
        )
    }

    private fun interpolateBracket(
        prevFix: GeoFix,
        currFix: GeoFix,
        dtNs: Long
    ): List<AnchoredWindow> {
        val bracketAccuracyM = maxOf(prevFix.accuracyM, currFix.accuracyM)
        val results = mutableListOf<AnchoredWindow>()

        while (pendingWindows.isNotEmpty()) {
            val win = pendingWindows.first()

            // Leave windows newer than currFix queued for the next GPS bracket
            if (win.windowMidMonoNs > currFix.elapsedRealtimeNanos) break

            pendingWindows.removeFirst()

            // Enforce zero backward extrapolation
            if (win.windowMidMonoNs < prevFix.elapsedRealtimeNanos) continue

            val alpha =
                (win.windowMidMonoNs - prevFix.elapsedRealtimeNanos).toDouble() / dtNs.toDouble()
            val interpLat = prevFix.latitude + alpha * (currFix.latitude - prevFix.latitude)
            val interpLng = prevFix.longitude + alpha * (currFix.longitude - prevFix.longitude)
            val interpSpeedKmh =
                (prevFix.speedKmh + alpha * (currFix.speedKmh - prevFix.speedKmh)).toFloat()

            if (interpSpeedKmh < MIN_SPEED_KMH) continue

            results.add(
                AnchoredWindow(
                    wallTimestampMs = win.wallTimestampMs,
                    interpLat = interpLat,
                    interpLng = interpLng,
                    interpSpeedKmh = interpSpeedKmh,
                    gpsAccuracyM = bracketAccuracyM,
                    riClass = win.riClass,
                    x = win.x,
                    y = win.y,
                    z = win.z,
                    gravityUnit = win.gravityUnit,
                    zMean = win.zMean,
                    zVariance = win.zVariance
                )
            )
        }
        return results
    }

    private fun dropWindowsUpTo(monoNs: Long) {
        while (pendingWindows.isNotEmpty() && pendingWindows.first().windowMidMonoNs <= monoNs) {
            pendingWindows.removeFirst()
        }
    }

    private fun nextMonotonicTimestampMs(nowWallMs: Long): Long {
        val monotonic =
            if (nowWallMs > lastEventTimestampMs) nowWallMs else lastEventTimestampMs + 1
        lastEventTimestampMs = monotonic
        return monotonic
    }
}