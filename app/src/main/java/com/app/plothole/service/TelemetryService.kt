package com.app.plothole.service

import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.IBinder
import android.os.Looper
import android.os.SystemClock
import androidx.core.app.NotificationCompat
import com.app.plothole.DeviceConfig
import com.app.plothole.MainActivity
import com.app.plothole.R
import com.app.plothole.data.AppDatabase
import com.app.plothole.data.RoadEvent
import com.app.plothole.engine.AiEngine
import com.google.android.gms.location.FusedLocationProviderClient
import com.google.android.gms.location.LocationCallback
import com.google.android.gms.location.LocationRequest
import com.google.android.gms.location.LocationResult
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

@Serializable
data class SensorSnapshot(
    val x: List<Float>,
    val y: List<Float>,
    val z: List<Float>,
    @SerialName("gravity_unit") val gravityUnit: List<Float>
)

class TelemetryService : Service(), SensorEventListener {

    companion object {
        private const val CHANNEL_ID = "TelemetryChannel"
        private const val SENSOR_PERIOD_US = 10_000   // 100 Hz linear acceleration
        private const val GRAVITY_PERIOD_US = 20_000  // 50 Hz gravity orientation tracking
    }

    private var gravitySensor: Sensor? = null

    private val serviceScope = CoroutineScope(Dispatchers.IO + SupervisorJob())
    private lateinit var database: AppDatabase

    private lateinit var sensorManager: SensorManager
    private var linearAccelSensor: Sensor? = null
    private lateinit var fusedLocationClient: FusedLocationProviderClient

    private var isModelReady = false
    private lateinit var deviceId: String
    private lateinit var deviceAlias: String

    private val processor = TelemetrySignalProcessor()

    override fun onCreate() {
        super.onCreate()
        database = AppDatabase.getDatabase(this)
        isModelReady = AiEngine.initModel(assets)

        sensorManager = getSystemService(SENSOR_SERVICE) as SensorManager
        linearAccelSensor = sensorManager.getDefaultSensor(Sensor.TYPE_LINEAR_ACCELERATION)
        gravitySensor = sensorManager.getDefaultSensor(Sensor.TYPE_GRAVITY)
        fusedLocationClient = LocationServices.getFusedLocationProviderClient(this)
        deviceId = DeviceConfig.getDeviceId(this)
        deviceAlias = DeviceConfig.getDeviceAlias(this)

        createNotificationChannel()
    }

    @SuppressLint("MissingPermission")
    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == "STOP_SERVICE") {
            stopSelf()
            return START_NOT_STICKY
        }

        val notification = createNotification()
        startForeground(1, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION)

        TelemetryState.isTracking.value = true
        val locationRequest = LocationRequest.Builder(Priority.PRIORITY_HIGH_ACCURACY, 1000).build()
        fusedLocationClient.requestLocationUpdates(
            locationRequest,
            locationCallback,
            Looper.getMainLooper()
        )
        linearAccelSensor?.let {
            sensorManager.registerListener(this, it, SENSOR_PERIOD_US)
        }
        gravitySensor?.let {
            sensorManager.registerListener(this, it, GRAVITY_PERIOD_US)
        }

        return START_STICKY
    }

    private val locationCallback = object : LocationCallback() {
        override fun onLocationResult(locationResult: LocationResult) {
            for (location in locationResult.locations) {
                val speedKmh =
                    if (location.hasSpeed()) location.speed * 3.6f else processor.currentSpeedKmh
                val accuracyM = if (location.hasAccuracy()) location.accuracy else Float.MAX_VALUE

                val anchoredWindows = processor.onLocationFix(
                    GeoFix(
                        elapsedRealtimeNanos = location.elapsedRealtimeNanos,
                        latitude = location.latitude,
                        longitude = location.longitude,
                        speedKmh = speedKmh,
                        accuracyM = accuracyM
                    )
                )

                TelemetryState.hasGpsLock.value = processor.hasValidGpsLock
                if (processor.hasValidGpsLock) {
                    TelemetryState.speedKmh.value = processor.currentSpeedKmh
                }

                for (win in anchoredWindows) {
                    val h3HexId = AiEngine.getH3Hexagon(win.interpLat, win.interpLng, 14)
                    if (h3HexId == "INVALID_H3" || h3HexId.length != 15) continue

                    val jsonPayload = Json.encodeToString(
                        SensorSnapshot(
                            x = win.x.toList(),
                            y = win.y.toList(),
                            z = win.z.toList(),
                            gravityUnit = win.gravityUnit.toList()
                        )
                    )
                    saveEventToDatabase(
                        timestampMs = win.wallTimestampMs,
                        riClass = win.riClass,
                        speed = win.interpSpeedKmh,
                        hexId = h3HexId,
                        zMean = win.zMean,
                        zVariance = win.zVariance,
                        jsonPayload = jsonPayload,
                        gpsAccuracyM = win.gpsAccuracyM
                    )
                }
            }
        }
    }

    override fun onSensorChanged(event: SensorEvent?) {
        if (event == null) return

        if (event.sensor.type == Sensor.TYPE_GRAVITY) {
            val (gx, gy, gz) = event.values
            processor.onGravitySample(gx, gy, gz)
            return
        }

        if (!isModelReady || event.sensor.type != Sensor.TYPE_LINEAR_ACCELERATION) return

        val (x, y, z) = event.values

        TelemetryState.accelX.value = x
        TelemetryState.accelY.value = y
        TelemetryState.accelZ.value = z

        val emitted = processor.onAccelerometerSample(
            sensorTimestampNs = event.timestamp,
            x = x,
            y = y,
            z = z,
            nowMonoNs = SystemClock.elapsedRealtimeNanos(),
            nowWallMs = System.currentTimeMillis(),
            predictClass = { verticalWindow, speed -> AiEngine.predict(verticalWindow, speed) }
        )

        TelemetryState.hasGpsLock.value = processor.hasValidGpsLock
        emitted.lastOrNull()?.let { latest ->
            TelemetryState.riClass.value = latest.riClass
        }
    }

    private fun saveEventToDatabase(
        timestampMs: Long,
        riClass: Int,
        speed: Float,
        hexId: String,
        zMean: Float,
        zVariance: Float,
        jsonPayload: String,
        gpsAccuracyM: Float
    ) {
        serviceScope.launch {
            val event = RoadEvent(
                timestamp = timestampMs,
                h3HexagonId = hexId,
                speedKmh = speed,
                riClass = riClass,
                syncStatus = 0,
                deviceId = deviceId,
                deviceAlias = deviceAlias,
                zMean = zMean,
                zVariance = zVariance,
                rawSensorSnapshot = jsonPayload,
                gpsAccuracyM = gpsAccuracyM
            )
            database.roadEventDao().insertEvent(event)
        }
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {}

    override fun onDestroy() {
        super.onDestroy()
        TelemetryState.isTracking.value = false
        TelemetryState.hasGpsLock.value = false
        TelemetryState.speedKmh.value = 0.0f

        fusedLocationClient.removeLocationUpdates(locationCallback)
        sensorManager.unregisterListener(this)
        processor.resetAll()
        serviceScope.cancel()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun createNotificationChannel() {
        val channel = NotificationChannel(
            CHANNEL_ID, "Telemetry Service", NotificationManager.IMPORTANCE_LOW
        ).apply { description = "Keeps the road monitoring engine alive" }
        val manager = getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(channel)
    }

    private fun createNotification(): Notification {
        val openAppIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val openAppPendingIntent = PendingIntent.getActivity(
            this,
            0,
            openAppIntent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        val stopIntent = Intent(this, TelemetryService::class.java).apply {
            action = "STOP_SERVICE"
        }
        val stopPendingIntent = PendingIntent.getService(
            this,
            1,
            stopIntent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_CANCEL_CURRENT
        )

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle("PlotHole Telemetry")
            .setContentText("Actively monitoring road states...")
            .setSmallIcon(R.drawable.plothole_monochrome)
            .setContentIntent(openAppPendingIntent)
            .addAction(
                0,
                "Stop Tracking",
                stopPendingIntent
            )
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setOngoing(true)
            .build()
    }
}