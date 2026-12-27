package com.app.plothole.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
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
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.app.plothole.ui.components.TelemetryAxisVisualizer
import com.app.plothole.ui.icons.Database
import com.app.plothole.ui.icons.MobileSensorHigh
import com.app.plothole.ui.icons.MobileSensorLow
import com.app.plothole.ui.icons.PlotHoleIcons
import com.app.plothole.ui.icons.Settings
import com.app.plothole.ui.icons.Speed
import com.app.plothole.ui.icons.Sync
import com.app.plothole.ui.theme.AxisXColor
import com.app.plothole.ui.theme.AxisYColor
import com.app.plothole.ui.theme.AxisZColor
import com.app.plothole.ui.theme.RoadModerate
import com.app.plothole.ui.theme.RoadRough
import com.app.plothole.ui.theme.RoadSevere
import com.app.plothole.ui.theme.RoadSmooth
import com.app.plothole.ui.theme.TelemetryTextStyles
import com.app.plothole.ui.theme.TextSecondary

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
    onToggleAdvancedMode: () -> Unit,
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
fun StatusDot(active: Boolean, isTracking: Boolean, label: String) {
    val infiniteTransition = rememberInfiniteTransition(label = "gpsPulse")
    val alpha by infiniteTransition.animateFloat(
        initialValue = 1f,
        targetValue = if (isTracking && active) 0.2f else 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(800),
            repeatMode = RepeatMode.Reverse
        ),
        label = "gpsAlpha"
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