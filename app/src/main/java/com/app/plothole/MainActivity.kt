package com.app.plothole

import android.Manifest
import android.annotation.SuppressLint
import android.content.pm.PackageManager
import android.content.res.AssetManager
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Bundle
import android.os.Looper
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import com.app.plothole.data.AppDatabase
import com.app.plothole.data.RoadEvent
import com.app.plothole.ui.theme.PlotHoleTheme
import com.app.plothole.ui.theme.RoadModerate
import com.app.plothole.ui.theme.RoadRough
import com.app.plothole.ui.theme.RoadSevere
import com.app.plothole.ui.theme.RoadSmooth
import com.app.plothole.ui.theme.TextSecondary
import com.google.android.gms.location.FusedLocationProviderClient
import com.google.android.gms.location.LocationCallback
import com.google.android.gms.location.LocationRequest
import com.google.android.gms.location.LocationResult
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class MainActivity : ComponentActivity(), SensorEventListener {

    // --- Hardware & DB Variables ---
    private lateinit var sensorManager: SensorManager
    private var linearAccelSensor: Sensor? = null
    private lateinit var fusedLocationClient: FusedLocationProviderClient
    private lateinit var database: AppDatabase
    private var isModelReady = false

    // --- AI Buffers ---
    private val zBuffer = FloatArray(50)
    private var bufferIndex = 0
    private var currentSpeedKmh = 0.0f
    private var currentLat = 0.0
    private var currentLng = 0.0

    // --- Reactive UI State ---
    // These variables act as the bridge between the hardware and the Jetpack Compose UI.
    private var isTrackingState = mutableStateOf(false)
    private var speedState = mutableFloatStateOf(0.0f)
    private var riClassState = mutableIntStateOf(0)
    private var pendingSyncsState = mutableIntStateOf(0)

    // --- Permissions Launcher ---
    private val requestPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { permissions ->
        if (permissions[Manifest.permission.ACCESS_FINE_LOCATION] == true) {
            startTrackingHardware()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // 1. Initialize DB and Model
        database = AppDatabase.getDatabase(this)
        isModelReady = initModel(assets)
        updatePendingSyncCount()

        // 2. Initialize Hardware Managers
        sensorManager = getSystemService(SENSOR_SERVICE) as SensorManager
        linearAccelSensor = sensorManager.getDefaultSensor(Sensor.TYPE_LINEAR_ACCELERATION)
        fusedLocationClient = LocationServices.getFusedLocationProviderClient(this)

        // 3. Render the UI
        setContent {
            PlotHoleTheme {
                FleetDashboard(
                    isTracking = isTrackingState.value,
                    speed = speedState.floatValue,
                    riClass = riClassState.intValue,
                    pendingSyncs = pendingSyncsState.intValue,
                    onToggleTracking = { toggleTracking() }
                )
            }
        }
    }

    // --- TRACKING LOGIC ---

    private fun toggleTracking() {
        if (isTrackingState.value) {
            stopTrackingHardware()
        } else {
            checkPermissionsAndStart()
        }
    }

    private fun checkPermissionsAndStart() {
        if (ContextCompat.checkSelfPermission(
                this,
                Manifest.permission.ACCESS_FINE_LOCATION
            ) == PackageManager.PERMISSION_GRANTED
        ) {
            startTrackingHardware()
        } else {
            requestPermissionLauncher.launch(
                arrayOf(
                    Manifest.permission.ACCESS_FINE_LOCATION,
                    Manifest.permission.ACCESS_COARSE_LOCATION
                )
            )
        }
    }

    @SuppressLint("MissingPermission")
    private fun startTrackingHardware() {
        isTrackingState.value = true

        // Start GPS
        val locationRequest = LocationRequest.Builder(Priority.PRIORITY_HIGH_ACCURACY, 1000).build()
        fusedLocationClient.requestLocationUpdates(
            locationRequest,
            locationCallback,
            Looper.getMainLooper()
        )

        // Start Sensor
        linearAccelSensor?.let {
            sensorManager.registerListener(this, it, SensorManager.SENSOR_DELAY_FASTEST)
        }
    }

    private fun stopTrackingHardware() {
        isTrackingState.value = false
        speedState.floatValue = 0.0f
        fusedLocationClient.removeLocationUpdates(locationCallback)
        sensorManager.unregisterListener(this)
    }

    private val locationCallback = object : LocationCallback() {
        override fun onLocationResult(locationResult: LocationResult) {
            for (location in locationResult.locations) {
                currentLat = location.latitude
                currentLng = location.longitude
                if (location.hasSpeed()) {
                    currentSpeedKmh = location.speed * 3.6f
                    speedState.floatValue = currentSpeedKmh // Update UI instantly
                }
            }
        }
    }

    // --- AI & DATABASE PIPELINE ---

    override fun onSensorChanged(event: SensorEvent?) {
        if (!isModelReady || !isTrackingState.value || event == null) return

        if (event.sensor.type == Sensor.TYPE_LINEAR_ACCELERATION) {
            zBuffer[bufferIndex] = event.values[2]
            bufferIndex++

            if (bufferIndex == 50) {
                val predictedClass = predict(zBuffer, currentSpeedKmh)
                riClassState.intValue = predictedClass

                // Only save if we have a valid GPS lock
                if (currentLat != 0.0 && currentLng != 0.0) {
                    // Call your custom native C++ engine!
                    val h3HexId = getH3Hexagon(currentLat, currentLng, 14)
                    saveEventToDatabase(predictedClass, currentSpeedKmh, h3HexId)
                }

                bufferIndex = 0
            }
        }
    }

    private fun saveEventToDatabase(riClass: Int, speed: Float, hexId: String) {
        lifecycleScope.launch(Dispatchers.IO) {
            val event = RoadEvent(
                timestamp = System.currentTimeMillis(),
                h3HexagonId = hexId,
                speedKmh = speed,
                riClass = riClass,
                syncStatus = 0 // PENDING
            )
            database.roadEventDao().insertEvent(event)
            updatePendingSyncCount()
        }
    }

    private fun updatePendingSyncCount() {
        lifecycleScope.launch(Dispatchers.IO) {
            val count = database.roadEventDao().getPendingEvents().size
            withContext(Dispatchers.Main) {
                pendingSyncsState.intValue = count
            }
        }
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {}

    override fun onPause() {
        super.onPause()
        if (isTrackingState.value) stopTrackingHardware()
    }

    // --- C++ JNI ---
    external fun initModel(assetManager: AssetManager): Boolean
    external fun predict(features: FloatArray, speedKmh: Float): Int
    external fun getH3Hexagon(lat: Double, lng: Double, res: Int): String

    companion object {
        init {
            System.loadLibrary("plothole")
        }
    }
}

// --- COMPOSE UI ---

@Composable
fun FleetDashboard(
    isTracking: Boolean,
    speed: Float,
    riClass: Int,
    pendingSyncs: Int,
    onToggleTracking: () -> Unit
) {
    val riColor = when (riClass) {
        0 -> RoadSmooth
        1 -> RoadModerate
        2 -> RoadRough
        3 -> RoadSevere
        else -> MaterialTheme.colorScheme.outline
    }

    val riText = when (riClass) {
        0 -> "SMOOTH"
        1 -> "MODERATE"
        2 -> "ROUGH"
        3 -> "SEVERE"
        else -> "UNKNOWN"
    }

    Surface(
        modifier = Modifier.fillMaxSize(),
        color = MaterialTheme.colorScheme.background
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            // TOP BAR
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                StatusIndicator(label = "GPS", active = isTracking)
                StatusIndicator(label = "SYNC PENDING: $pendingSyncs", active = pendingSyncs == 0)
            }

            // MIDDLE: SPEEDOMETER
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(
                    text = "%.1f".format(speed),
                    style = MaterialTheme.typography.displayLarge,
                    color = MaterialTheme.colorScheme.onBackground
                )
                Text(
                    text = "km/h",
                    style = MaterialTheme.typography.titleLarge,
                    color = TextSecondary
                )
            }

            // MIDDLE-LOWER: ROAD STATE
            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(140.dp),
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = riColor.copy(alpha = 0.15f))
            ) {
                Column(
                    modifier = Modifier.fillMaxSize(),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center
                ) {
                    Text(
                        text = "CURRENT ROAD STATE",
                        style = MaterialTheme.typography.bodyMedium,
                        color = TextSecondary
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = riText,
                        style = MaterialTheme.typography.headlineLarge,
                        color = riColor
                    )
                }
            }

            // BOTTOM: ACTION BUTTON
            Button(
                onClick = onToggleTracking,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(72.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = if (isTracking) RoadSevere else MaterialTheme.colorScheme.primary
                ),
                shape = RoundedCornerShape(12.dp)
            ) {
                Text(
                    text = if (isTracking) "STOP TRACKING" else "START TRACKING",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onPrimary
                )
            }
        }
    }
}

@Composable
fun StatusIndicator(label: String, active: Boolean) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(
            modifier = Modifier
                .size(12.dp)
                .background(
                    color = if (active) RoadSmooth else RoadModerate,
                    shape = RoundedCornerShape(50)
                )
        )
        Spacer(modifier = Modifier.width(8.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            color = if (active) MaterialTheme.colorScheme.onBackground else TextSecondary
        )
    }
}