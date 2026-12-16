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
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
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
import com.app.plothole.ui.components.TelemetryAxisVisualizer
import com.app.plothole.ui.icons.Database
import com.app.plothole.ui.icons.MobileSensorHigh
import com.app.plothole.ui.icons.MobileSensorLow
import com.app.plothole.ui.icons.PlotHoleIcons
import com.app.plothole.ui.icons.Settings
import com.app.plothole.ui.icons.Speed
import com.app.plothole.ui.icons.Sync
import com.app.plothole.ui.navigation.DashboardRoute
import com.app.plothole.ui.navigation.InspectorRoute
import com.app.plothole.ui.navigation.SettingsRoute
import com.app.plothole.ui.screens.SettingsScreen
import com.app.plothole.ui.screens.TelemetryInspector
import com.app.plothole.ui.theme.AxisXColor
import com.app.plothole.ui.theme.AxisYColor
import com.app.plothole.ui.theme.AxisZColor
import com.app.plothole.ui.theme.PlotHoleTheme
import com.app.plothole.ui.theme.RoadModerate
import com.app.plothole.ui.theme.RoadRough
import com.app.plothole.ui.theme.RoadSevere
import com.app.plothole.ui.theme.RoadSmooth
import com.app.plothole.ui.theme.TelemetryTextStyles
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
                            onPruneSynced = { viewModel.pruneSyncedEvents() },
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
        WorkManager.getInstance(this).enqueueUniqueWork(
            "PlotHoleImmediateSync",
            ExistingWorkPolicy.KEEP,
            oneTimeSyncRequest
        )
    }
}

// --- COMPOSE UI ---

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FleetDashboard(
    isTracking: Boolean,
    hasGpsLock: Boolean,
    speed: Float,
    riClass: Int,
    pendingSyncs: Int,
    isAdvancedMode: Boolean,
    accelX: Float,
    accelY: Float,
    accelZ: Float,
    onToggleTracking: () -> Unit,
    onOpenInspector: () -> Unit,
    onOpenSettings: () -> Unit,
    onToggleAdvancedMode: () -> Unit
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

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = "PlotHole",
                        style = MaterialTheme.typography.displaySmall,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onBackground
                    )
                },
                actions = {
                    IconButton(onClick = onToggleAdvancedMode) {
                        Icon(
                            imageVector = if (isAdvancedMode) {
                                PlotHoleIcons.MobileSensorHigh
                            } else {
                                PlotHoleIcons.MobileSensorLow
                            },
                            contentDescription = "Toggle 3D Axis View",
                            tint = if (isAdvancedMode) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.onSurface
                            },
                            modifier = Modifier.size(30.dp)
                        )
                    }
                    IconButton(onClick = onOpenInspector) {
                        // Using Database icon to match the Settings screen design language
                        Icon(
                            imageVector = PlotHoleIcons.Database,
                            contentDescription = "Local Logs",
                            tint = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.size(32.dp)
                        )
                    }
                    IconButton(onClick = onOpenSettings) {
                        Icon(
                            imageVector = PlotHoleIcons.Settings,
                            contentDescription = "Settings",
                            tint = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.size(32.dp)
                        )
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background
                )
            )
        },
        containerColor = MaterialTheme.colorScheme.background
    ) { paddingValues ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(paddingValues)
                .padding(horizontal = 24.dp, vertical = 16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            // --- Top Status Header ---
            Column(modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    StatusDot(active = hasGpsLock, isTracking = isTracking, label = "GPS")

                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = PlotHoleIcons.Sync,
                            contentDescription = null,
                            tint = if (pendingSyncs > 0) RoadModerate else TextSecondary,
                            modifier = Modifier.size(14.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = "$pendingSyncs Pending",
                            style = MaterialTheme.typography.labelMedium,
                            color = if (pendingSyncs > 0) RoadModerate else TextSecondary
                        )
                    }
                }
                Spacer(modifier = Modifier.height(16.dp))
            }

            // --- Center Content: Speed, 3D Visualizer & Road State ---
            BoxWithConstraints(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
            ) {
                val isCompact = maxHeight < 560.dp

                val topGap by animateDpAsState(
                    targetValue = when {
                        !isAdvancedMode -> 48.dp
                        isCompact -> 8.dp
                        else -> 16.dp
                    },
                    label = "topGap"
                )
                val visualizerHeight by animateDpAsState(
                    targetValue = if (isCompact) 144.dp else 190.dp,
                    label = "visualizerHeight"
                )
                val roadCardVertPadding by animateDpAsState(
                    targetValue = if (isAdvancedMode && isCompact) 14.dp else 24.dp,
                    label = "roadCardVertPadding"
                )
                val itemGap by animateDpAsState(
                    targetValue = if (isCompact) 10.dp else 16.dp,
                    label = "itemGap"
                )

                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .verticalScroll(rememberScrollState()),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center
                ) {
                    // Speedometer
                    Text(
                        text = "%.1f".format(speed),
                        style = if (isAdvancedMode && isCompact) {
                            TelemetryTextStyles.speedCompact
                        } else {
                            MaterialTheme.typography.displayLarge
                        },
                        color = MaterialTheme.colorScheme.onBackground
                    )
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = PlotHoleIcons.Speed,
                            contentDescription = null,
                            tint = TextSecondary,
                            modifier = Modifier.size(20.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = "km/h",
                            style = MaterialTheme.typography.titleLarge,
                            color = TextSecondary
                        )
                    }

                    Spacer(modifier = Modifier.height(topGap))

                    // 3D Perspective Axis Visualizer
                    AnimatedVisibility(
                        visible = isAdvancedMode,
                        enter = expandVertically() + fadeIn(),
                        exit = shrinkVertically() + fadeOut()
                    ) {
                        Column {
                            TelemetryAxisVisualizer(
                                accelX = accelX,
                                accelY = accelY,
                                accelZ = accelZ,
                                modifier = Modifier.height(visualizerHeight)
                            )
                            Spacer(modifier = Modifier.height(itemGap))
                        }
                    }

                    // Road State Panel
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(riColor.copy(alpha = 0.15f), RoundedCornerShape(16.dp))
                            .padding(vertical = roadCardVertPadding),
                        contentAlignment = Alignment.Center
                    ) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(
                                text = "CURRENT ROAD STATE",
                                style = MaterialTheme.typography.labelMedium,
                                color = riColor.copy(alpha = 0.8f),
                                letterSpacing = 2.sp
                            )
                            Spacer(modifier = Modifier.height(if (isAdvancedMode && isCompact) 4.dp else 8.dp))
                            Text(
                                text = riText,
                                style = MaterialTheme.typography.headlineLarge,
                                color = riColor
                            )
                        }
                    }

                    // Color-Coded Axis Numerical Readouts (same smooth animation)
                    AnimatedVisibility(
                        visible = isAdvancedMode,
                        enter = expandVertically() + fadeIn(),
                        exit = shrinkVertically() + fadeOut()
                    ) {
                        Column {
                            Spacer(modifier = Modifier.height(itemGap))
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .background(
                                        MaterialTheme.colorScheme.surface,
                                        RoundedCornerShape(16.dp)
                                    )
                                    .padding(
                                        horizontal = 20.dp,
                                        vertical = if (isCompact) 10.dp else 14.dp
                                    ),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                DashboardAxisReadout("X", accelX, AxisXColor)
                                DashboardAxisReadout("Y", accelY, AxisYColor)
                                DashboardAxisReadout("Z", accelZ, AxisZColor)
                            }
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(12.dp))

            // --- Bottom Action (Anchored) ---
            Button(
                onClick = onToggleTracking,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(72.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = if (isTracking) RoadSevere else MaterialTheme.colorScheme.primary
                ),
                shape = RoundedCornerShape(16.dp)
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
private fun DashboardAxisReadout(
    axis: String,
    value: Float,
    axisColor: Color
) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(
            text = "$axis-AXIS",
            style = TelemetryTextStyles.axisLabel,
            color = axisColor.copy(alpha = 0.78f)
        )
        Spacer(modifier = Modifier.height(2.dp))
        Text(
            text = "%+07.3f".format(value),
            style = TelemetryTextStyles.axisReadout,
            color = axisColor
        )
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