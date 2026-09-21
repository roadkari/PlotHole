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
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

@Serializable
data class SensorSnapshot(
    val x: List<Float>,
    val y: List<Float>,
    val z: List<Float>
)

class TelemetryService : Service(), SensorEventListener {

    private val serviceScope = CoroutineScope(Dispatchers.IO + SupervisorJob())
    private lateinit var database: AppDatabase
    
    private lateinit var sensorManager: SensorManager
    private var linearAccelSensor: Sensor? = null
    private lateinit var fusedLocationClient: FusedLocationProviderClient

    private var isModelReady = false
    private val xBuffer = FloatArray(50)

    private val yBuffer = FloatArray(50)
    private val zBuffer = FloatArray(50)
    private var bufferIndex = 0

    private var currentLat = 0.0
    private var currentLng = 0.0

    private val CHANNEL_ID = "TelemetryChannel"

    private lateinit var deviceId: String

    private lateinit var deviceAlias: String

    override fun onCreate() {
        super.onCreate()
        database = AppDatabase.getDatabase(this)
        isModelReady = AiEngine.initModel(assets)

        sensorManager = getSystemService(SENSOR_SERVICE) as SensorManager
        linearAccelSensor = sensorManager.getDefaultSensor(Sensor.TYPE_LINEAR_ACCELERATION)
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

        // Start Foreground Notification
        val notification = createNotification()
        startForeground(1, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION)

        // Bind Hardware
        TelemetryState.isTracking.value = true
        val locationRequest = LocationRequest.Builder(Priority.PRIORITY_HIGH_ACCURACY, 1000).build()
        fusedLocationClient.requestLocationUpdates(locationRequest, locationCallback, Looper.getMainLooper())
        linearAccelSensor?.let {
            sensorManager.registerListener(this, it, SensorManager.SENSOR_DELAY_FASTEST)
        }

        return START_STICKY
    }

    private val locationCallback = object : LocationCallback() {
        override fun onLocationResult(locationResult: LocationResult) {
            for (location in locationResult.locations) {
                currentLat = location.latitude
                currentLng = location.longitude
                
                if (currentLat != 0.0 && currentLng != 0.0) {
                    TelemetryState.hasGpsLock.value = true
                }
                if (location.hasSpeed()) {
                    TelemetryState.speedKmh.value = location.speed * 3.6f
                }
            }
        }
    }

    override fun onSensorChanged(event: SensorEvent?) {
        if (!isModelReady || !TelemetryState.hasGpsLock.value || event == null) return

        if (event.sensor.type == Sensor.TYPE_LINEAR_ACCELERATION) {
            val x = event.values[0]
            val y = event.values[1]
            val z = event.values[2]

            // Update UI State
            TelemetryState.accelX.value = x
            TelemetryState.accelY.value = y
            TelemetryState.accelZ.value = z

            // Buffer the data
            xBuffer[bufferIndex] = x
            yBuffer[bufferIndex] = y
            zBuffer[bufferIndex] = z
            bufferIndex++

            if (bufferIndex == 50) {
                val speed = TelemetryState.speedKmh.value

                // C++ Inference (Still lightning fast, Z-axis only)
                val predictedClass = AiEngine.predict(zBuffer, speed)
                TelemetryState.riClass.value = predictedClass

                // Kotlin Native Math (Calculating stats for the database)
                val zMean = zBuffer.average().toFloat()
                val zVariance = zBuffer.map { (it - zMean) * (it - zMean) }.average().toFloat()

                // Zero-Overhead JSON Serialization
                val snapshot = SensorSnapshot(xBuffer.toList(), yBuffer.toList(), zBuffer.toList())
                val jsonPayload = Json.encodeToString(snapshot)

                // Save to Database
                val h3HexId = AiEngine.getH3Hexagon(currentLat, currentLng, 14)
                saveEventToDatabase(predictedClass, speed, h3HexId, zMean, zVariance, jsonPayload)

                // Reset buffer
                bufferIndex = 0
            }
        }
    }

    private fun saveEventToDatabase(
        riClass: Int,
        speed: Float,
        hexId: String,
        zMean: Float,
        zVariance: Float,
        jsonPayload: String
    ) {
        serviceScope.launch {
            val event = RoadEvent(
                timestamp = System.currentTimeMillis(),
                h3HexagonId = hexId,
                speedKmh = speed,
                riClass = riClass,
                syncStatus = 0,
                deviceId = deviceId,
                deviceAlias = deviceAlias,

                zMean = zMean,
                zVariance = zVariance,
                rawSensorSnapshot = jsonPayload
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
        // 1. Intent to open MainActivity when the notification body is clicked
        val openAppIntent = Intent(this, MainActivity::class.java).apply {
            // Ensures clicking the notification resumes the app instead of launching a new duplicate instance
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val openAppPendingIntent = PendingIntent.getActivity(
            this,
            0,
            openAppIntent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        // 2. Intent for the "Stop Tracking" action button
        val stopIntent = Intent(this, TelemetryService::class.java).apply {
            action = "STOP_SERVICE"
        }
        val stopPendingIntent = PendingIntent.getService(
            this,
            1, // Must be different from the request code above
            stopIntent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_CANCEL_CURRENT
        )

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle("PlotHole Telemetry")
            .setContentText("Actively monitoring road states...")
            .setSmallIcon(R.drawable.plothole_monochrome) // Using your new XML icon
            .setContentIntent(openAppPendingIntent)       // Binds the click-to-open intent
            .addAction(
                0, // You can pass 0 for no icon next to the button text, or use a drawable
                "Stop Tracking",
                stopPendingIntent
            ) // Adds the Stop button
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC) // Ensures it shows fully on the lock screen
            .setPriority(NotificationCompat.PRIORITY_LOW) // Keeps it silent but visible
            .setOngoing(true)
            .build()
    }
}