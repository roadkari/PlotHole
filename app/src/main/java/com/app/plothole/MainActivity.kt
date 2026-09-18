package com.app.plothole

import android.Manifest
import android.annotation.SuppressLint
import android.content.Intent
import android.content.IntentSender
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.os.Looper
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.animation.AnimatedContentTransitionScope
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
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
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import com.app.plothole.service.TelemetryService
import com.app.plothole.service.TelemetryState
import com.app.plothole.sync.SyncWorker
import com.app.plothole.ui.TelemetryViewModel
import com.app.plothole.ui.icons.CloudSynced
import com.app.plothole.ui.icons.PlotHoleIcons
import com.app.plothole.ui.icons.Settings
import com.app.plothole.ui.navigation.DashboardRoute
import com.app.plothole.ui.navigation.InspectorRoute
import com.app.plothole.ui.navigation.SettingsRoute
import com.app.plothole.ui.screens.SettingsScreen
import com.app.plothole.ui.screens.TelemetryInspector
import com.app.plothole.ui.theme.PlotHoleTheme
import com.app.plothole.ui.theme.RoadModerate
import com.app.plothole.ui.theme.RoadRough
import com.app.plothole.ui.theme.RoadSevere
import com.app.plothole.ui.theme.RoadSmooth
import com.app.plothole.ui.theme.TextSecondary
import com.app.plothole.utils.OtaUpdater
import com.google.android.gms.common.api.ResolvableApiException
import com.google.android.gms.location.LocationCallback
import com.google.android.gms.location.LocationRequest
import com.google.android.gms.location.LocationResult
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.LocationSettingsRequest
import com.google.android.gms.location.Priority
import java.util.concurrent.TimeUnit

class MainActivity : ComponentActivity() {

    private val viewModel: TelemetryViewModel by viewModels()
    private lateinit var otaUpdater: OtaUpdater

    private lateinit var standbyLocationCallback: LocationCallback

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

        otaUpdater = OtaUpdater(this)
        scheduleDeltaSync()

        val currentVersion = BuildConfig.VERSION_NAME

        standbyLocationCallback = object : LocationCallback() {
            override fun onLocationResult(locationResult: LocationResult) {
                if (!TelemetryState.isTracking.value) { // Only update if service isn't active
                    for (location in locationResult.locations) {
                        if (location.latitude != 0.0 && location.longitude != 0.0) {
                            TelemetryState.hasGpsLock.value = true
                        }
                    }
                }
            }
        }

        setContent {
            PlotHoleTheme {
                val navController = rememberNavController()
                val uiState by viewModel.uiState.collectAsState()

                NavHost(
                    navController = navController,
                    startDestination = DashboardRoute,
                    enterTransition = {
                        slideIntoContainer(
                            towards = AnimatedContentTransitionScope.SlideDirection.Start,
                            animationSpec = spring(
                                dampingRatio = Spring.DampingRatioNoBouncy,
                                stiffness = Spring.StiffnessMedium
                            )
                        )
                    },
                    exitTransition = {
                        slideOutOfContainer(
                            towards = AnimatedContentTransitionScope.SlideDirection.Start,
                            animationSpec = spring(
                                dampingRatio = Spring.DampingRatioNoBouncy,
                                stiffness = Spring.StiffnessMedium
                            )
                        )
                    },
                    popEnterTransition = {
                        slideIntoContainer(
                            towards = AnimatedContentTransitionScope.SlideDirection.End,
                            animationSpec = spring(
                                dampingRatio = Spring.DampingRatioNoBouncy,
                                stiffness = Spring.StiffnessMedium
                            )
                        )
                    },
                    popExitTransition = {
                        slideOutOfContainer(
                            towards = AnimatedContentTransitionScope.SlideDirection.End,
                            animationSpec = spring(
                                dampingRatio = Spring.DampingRatioNoBouncy,
                                stiffness = Spring.StiffnessMedium
                            )
                        )
                    }
                ) {
                    composable<DashboardRoute> {
                        FleetDashboard(
                            isTracking = uiState.isTracking,
                            hasGpsLock = uiState.hasGpsLock,
                            speed = uiState.speed,
                            riClass = uiState.riClass,
                            pendingSyncs = uiState.pendingSyncs,
                            onToggleTracking = {
                                val willTrack = !uiState.isTracking
                                if (willTrack) checkPermissionsAndStart() else stopTelemetryService()
                                viewModel.setTrackingStatus(willTrack)
                            },
                            onOpenInspector = { navController.navigate(InspectorRoute) },
                            onOpenSettings = { navController.navigate(SettingsRoute) }
                        )
                    }

                    composable<InspectorRoute> {
                        TelemetryInspector(
                            totalEventsCount = uiState.totalEventsCount,
                            pendingSyncs = uiState.pendingSyncs,
                            events = uiState.recentEvents,
                            onClose = { navController.popBackStack() }
                        )
                    }

                    composable<SettingsRoute> {
                        SettingsScreen(
                            currentVersion = currentVersion,
                            otaUpdater = otaUpdater,
                            uiState = uiState,
                            dbSize = viewModel.getDatabaseSizeFormatted(),
                            onUpdateAlias = { newAlias -> viewModel.updateDeviceAlias(newAlias) },
                            onClearData = { viewModel.clearDatabase() },
                            onForceSync = { triggerImmediateSync() },
                            onClose = { navController.popBackStack() }
                        )
                    }
                }
            }
        }
    }

    @SuppressLint("MissingPermission")
    override fun onResume() {
        super.onResume()
        viewModel.startStandbySensors()

        // If permissions are already granted, start searching for GPS immediately on launch
        if (ContextCompat.checkSelfPermission(
                this,
                Manifest.permission.ACCESS_FINE_LOCATION
            ) == PackageManager.PERMISSION_GRANTED
        ) {
            val locationRequest =
                LocationRequest.Builder(Priority.PRIORITY_HIGH_ACCURACY, 2000).build()
            LocationServices.getFusedLocationProviderClient(this)
                .requestLocationUpdates(
                    locationRequest,
                    standbyLocationCallback,
                    Looper.getMainLooper()
                )
        }
    }

    override fun onPause() {
        super.onPause()
        viewModel.stopStandbySensors()
        LocationServices.getFusedLocationProviderClient(this)
            .removeLocationUpdates(standbyLocationCallback)
    }

    // --- PERMISSIONS & HARDWARE ROUTING ---

    private fun checkPermissionsAndStart() {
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
                        val intentSenderRequest =
                            IntentSenderRequest.Builder(exception.resolution).build()
                        resolutionLauncher.launch(intentSenderRequest)
                    } catch (_: IntentSender.SendIntentException) {
                    }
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
        startService(intent)
        triggerImmediateSync()
    }

    // --- WORKMANAGER DELTA SYNC ---

    private fun scheduleDeltaSync() {
        val constraints =
            Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()
        val periodicSyncRequest = PeriodicWorkRequestBuilder<SyncWorker>(15, TimeUnit.MINUTES)
            .setConstraints(constraints).build()
        WorkManager.getInstance(this).enqueueUniquePeriodicWork(
            "PlotHolePeriodicSync", ExistingPeriodicWorkPolicy.KEEP, periodicSyncRequest
        )
    }

    private fun triggerImmediateSync() {
        val constraints =
            Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()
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
    onToggleTracking: () -> Unit,
    onOpenInspector: () -> Unit,
    onOpenSettings: () -> Unit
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
                .systemBarsPadding()
                .padding(start = 24.dp, end = 24.dp, top = 8.dp, bottom = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            // --- Top Bar: Status + Icons ---
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                // Left: GPS & Sync Status
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    StatusDot(active = hasGpsLock, isTracking = isTracking, label = "GPS")
                    if (pendingSyncs > 0) {
                        Text(
                            text = "$pendingSyncs",
                            style = MaterialTheme.typography.labelMedium,
                            color = RoadModerate
                        )
                    }
                }

                // Right: Icon buttons
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    IconButton(onClick = onOpenInspector) {
                        Icon(
                            imageVector = PlotHoleIcons.CloudSynced,
                            contentDescription = "Data Inspector",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(32.dp)
                        )
                    }
                    IconButton(onClick = onOpenSettings) {
                        Icon(
                            imageVector = PlotHoleIcons.Settings,
                            contentDescription = "Settings",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(32.dp)
                        )
                    }
                }
            }

            // --- Speed Display ---
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(
                    text = "%.1f".format(speed),
                    style = MaterialTheme.typography.displayLarge,
                    color = MaterialTheme.colorScheme.onBackground
                )
                Text("km/h", style = MaterialTheme.typography.titleLarge, color = TextSecondary)
            }

            // --- Road State Card ---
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
                        "CURRENT ROAD STATE",
                        style = MaterialTheme.typography.bodyMedium,
                        color = TextSecondary
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(riText, style = MaterialTheme.typography.headlineLarge, color = riColor)
                }
            }

            // --- Start/Stop Button ---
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
fun StatusDot(active: Boolean, isTracking: Boolean, label: String) {
    val infiniteTransition = rememberInfiniteTransition()
    val alpha by infiniteTransition.animateFloat(
        initialValue = 1f,
        targetValue = if (isTracking && active) 0.2f else 1f, // Blinks if tracking & locked
        animationSpec = infiniteRepeatable(
            animation = tween(800),
            repeatMode = RepeatMode.Reverse
        )
    )

    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(
            modifier = Modifier
                .size(10.dp)
                .clip(CircleShape)
                .background((if (active) RoadSmooth else RoadModerate).copy(alpha = alpha))
        )
        Spacer(modifier = Modifier.width(6.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = if (active) MaterialTheme.colorScheme.onBackground else TextSecondary
        )
    }
}