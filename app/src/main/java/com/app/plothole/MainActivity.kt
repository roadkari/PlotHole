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
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import com.app.plothole.service.TelemetryService
import com.app.plothole.service.TelemetryState
import com.app.plothole.sync.SyncWorker
import com.app.plothole.ui.TelemetryViewModel
import com.app.plothole.ui.navigation.DashboardRoute
import com.app.plothole.ui.navigation.InspectorRoute
import com.app.plothole.ui.navigation.SettingsRoute
import com.app.plothole.ui.screens.FleetDashboard
import com.app.plothole.ui.screens.SettingsScreen
import com.app.plothole.ui.screens.TelemetryInspector
import com.app.plothole.ui.theme.PlotHoleTheme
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
                            isAdvancedMode = uiState.isAdvancedMode,
                            accelX = uiState.accelX,
                            accelY = uiState.accelY,
                            accelZ = uiState.accelZ,
                            onToggleAdvancedMode = { viewModel.setAdvancedMode(!uiState.isAdvancedMode) },
                            onToggleTracking = {
                                val willTrack = !uiState.isTracking
                                if (willTrack) checkPermissionsAndStart() else stopTelemetryService()
                                viewModel.setTrackingStatus(willTrack)
                            },
                            onOpenInspector = {
                                navController.navigate(InspectorRoute) {
                                    launchSingleTop = true
                                }
                            },
                            onOpenSettings = {
                                navController.navigate(SettingsRoute) {
                                    launchSingleTop = true
                                }
                            }
                        )
                    }

                    composable<InspectorRoute> { backStackEntry ->
                        TelemetryInspector(
                            totalEventsCount = uiState.totalEventsCount,
                            pendingSyncs = uiState.pendingSyncs,
                            events = uiState.recentEvents,
                            onClose = {
                                if (backStackEntry.lifecycle.currentState == Lifecycle.State.RESUMED) {
                                    navController.navigateUp()
                                }
                            }
                        )
                    }

                    composable<SettingsRoute> { backStackEntry ->
                        SettingsScreen(
                            currentVersion = currentVersion,
                            otaUpdater = otaUpdater,
                            uiState = uiState,
                            dbSize = viewModel.getDatabaseSizeFormatted(),
                            onUpdateAlias = { newAlias -> viewModel.updateDeviceAlias(newAlias) },
                            onClearData = { viewModel.clearDatabase() },
                            onPruneSynced = { viewModel.pruneSyncedEvents() },
                            onForceSync = { triggerImmediateSync() },
                            onClose = {
                                if (backStackEntry.lifecycle.currentState == Lifecycle.State.RESUMED) {
                                    navController.navigateUp()
                                }
                            }
                        )
                    }

                    composable<SettingsRoute> { backStackEntry ->
                        SettingsScreen(
                            currentVersion = currentVersion,
                            otaUpdater = otaUpdater,
                            uiState = uiState,
                            dbSize = viewModel.getDatabaseSizeFormatted(),
                            onUpdateAlias = { newAlias -> viewModel.updateDeviceAlias(newAlias) },
                            onClearData = { viewModel.clearDatabase() },
                            onPruneSynced = { viewModel.pruneSyncedEvents() },
                            onForceSync = { triggerImmediateSync() },
                            onClose = {
                                if (backStackEntry.lifecycle.currentState == Lifecycle.State.RESUMED) {
                                    navController.navigateUp()
                                }
                            }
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
        WorkManager.getInstance(this).enqueueUniqueWork(
            "PlotHoleImmediateSync",
            ExistingWorkPolicy.KEEP,
            oneTimeSyncRequest
        )
    }
}