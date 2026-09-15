package com.app.plothole

import android.Manifest
import android.content.Intent
import android.content.IntentSender
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.work.*
import com.app.plothole.data.AppDatabase
import com.app.plothole.service.TelemetryService
import com.app.plothole.service.TelemetryState
import com.app.plothole.sync.SyncWorker
import com.app.plothole.ui.theme.*
import com.google.android.gms.common.api.ResolvableApiException
import com.google.android.gms.location.LocationRequest
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.LocationSettingsRequest
import com.google.android.gms.location.Priority
import java.util.concurrent.TimeUnit

class MainActivity : ComponentActivity() {

    // --- Permissions Launcher ---
    private val requestPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { permissions ->
        if (permissions[Manifest.permission.ACCESS_FINE_LOCATION] == true) {
            checkDeviceLocationSettingsAndStart()
        } else {
            Toast.makeText(this, "Location permission is required.", Toast.LENGTH_SHORT).show()
        }
    }

    private val resolutionLauncher = registerForActivityResult(
        ActivityResultContracts.StartIntentSenderForResult()
    ) { result ->
        if (result.resultCode == RESULT_OK) {
            startTelemetryService()
        } else {
            Toast.makeText(this, "GPS must be enabled for tracking.", Toast.LENGTH_SHORT).show()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        scheduleDeltaSync()
        val database = AppDatabase.getDatabase(this)

        setContent {
            PlotHoleTheme {
                // 1. Observe the background Foreground Service state!
                val isTracking by TelemetryState.isTracking.collectAsState()
                val hasGpsLock by TelemetryState.hasGpsLock.collectAsState()
                val speed by TelemetryState.speedKmh.collectAsState()
                val riClass by TelemetryState.riClass.collectAsState()

                // 2. Observe the SQLite pending rows reactively
                val pendingSyncs by database.roadEventDao().getPendingCountFlow().collectAsState(initial = 0)

                FleetDashboard(
                    isTracking = isTracking,
                    hasGpsLock = hasGpsLock,
                    speed = speed,
                    riClass = riClass,
                    pendingSyncs = pendingSyncs,
                    onToggleTracking = {
                        if (isTracking) stopTelemetryService() else checkPermissionsAndStart()
                    }
                )
            }
        }
    }

    // --- PERMISSIONS & HARDWARE ROUTING ---

    private fun checkPermissionsAndStart() {
        // Request Location + Android 13 Notification permissions
        val permissions = mutableListOf(
            Manifest.permission.ACCESS_FINE_LOCATION,
            Manifest.permission.ACCESS_COARSE_LOCATION
        )
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            permissions.add(Manifest.permission.POST_NOTIFICATIONS)
        }

        val allGranted = permissions.all {
            ContextCompat.checkSelfPermission(this, it) == PackageManager.PERMISSION_GRANTED
        }

        if (allGranted) {
            checkDeviceLocationSettingsAndStart()
        } else {
            requestPermissionLauncher.launch(permissions.toTypedArray())
        }
    }

    private fun checkDeviceLocationSettingsAndStart() {
        val locationRequest = LocationRequest.Builder(Priority.PRIORITY_HIGH_ACCURACY, 1000).build()
        val builder = LocationSettingsRequest.Builder().addLocationRequest(locationRequest)
        val client = LocationServices.getSettingsClient(this)

        client.checkLocationSettings(builder.build())
            .addOnSuccessListener { startTelemetryService() }
            .addOnFailureListener { exception ->
                if (exception is ResolvableApiException) {
                    try {
                        val intentSenderRequest = IntentSenderRequest.Builder(exception.resolution).build()
                        resolutionLauncher.launch(intentSenderRequest)
                    } catch (_: IntentSender.SendIntentException) {}
                }
            }
    }

    // --- FOREGROUND SERVICE CONTROLLERS ---

    private fun startTelemetryService() {
        val intent = Intent(this, TelemetryService::class.java)
        startForegroundService(intent)
    }

    private fun stopTelemetryService() {
        val intent = Intent(this, TelemetryService::class.java).apply {
            action = "STOP_SERVICE"
        }
        startService(intent) // Triggers onStartCommand with the STOP_SERVICE action
        triggerImmediateSync()
    }

    // --- WORKMANAGER DELTA SYNC ---

    private fun scheduleDeltaSync() {
        val constraints = Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()
        val periodicSyncRequest = PeriodicWorkRequestBuilder<SyncWorker>(15, TimeUnit.MINUTES)
            .setConstraints(constraints).build()
        WorkManager.getInstance(this).enqueueUniquePeriodicWork(
            "PlotHolePeriodicSync", ExistingPeriodicWorkPolicy.KEEP, periodicSyncRequest
        )
    }

    private fun triggerImmediateSync() {
        val constraints = Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()
        val oneTimeSyncRequest = OneTimeWorkRequestBuilder<SyncWorker>()
            .setConstraints(constraints).build()
        WorkManager.getInstance(this).enqueue(oneTimeSyncRequest)
    }
}

// --- COMPOSE UI ---

@Composable
fun FleetDashboard(
    isTracking: Boolean,
    hasGpsLock: Boolean,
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
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                StatusIndicator(label = "GPS", active = hasGpsLock)
                StatusIndicator(label = "SYNC PENDING: $pendingSyncs", active = pendingSyncs == 0)
            }

            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(
                    text = "%.1f".format(speed),
                    style = MaterialTheme.typography.displayLarge,
                    color = MaterialTheme.colorScheme.onBackground
                )
                Text("km/h", style = MaterialTheme.typography.titleLarge, color = TextSecondary)
            }

            Card(
                modifier = Modifier.fillMaxWidth().height(140.dp),
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = riColor.copy(alpha = 0.15f))
            ) {
                Column(
                    modifier = Modifier.fillMaxSize(),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center
                ) {
                    Text("CURRENT ROAD STATE", style = MaterialTheme.typography.bodyMedium, color = TextSecondary)
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(riText, style = MaterialTheme.typography.headlineLarge, color = riColor)
                }
            }

            Button(
                onClick = onToggleTracking,
                modifier = Modifier.fillMaxWidth().height(72.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = if (isTracking) RoadSevere else MaterialTheme.colorScheme.primary
                ),
                shape = RoundedCornerShape(12.dp)
            ) {
                Text(
                    text = when {
                        !isTracking -> "START TRACKING"
                        isTracking && !hasGpsLock -> "ACQUIRING GPS..."
                        else -> "STOP TRACKING"
                    },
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