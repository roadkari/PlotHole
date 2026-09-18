package com.app.plothole.ui.screens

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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalLocale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.app.plothole.data.RoadEvent
import com.app.plothole.ui.icons.ArrowBack
import com.app.plothole.ui.icons.CloudOff
import com.app.plothole.ui.icons.CloudSync
import com.app.plothole.ui.icons.CloudSynced
import com.app.plothole.ui.icons.Hexagon
import com.app.plothole.ui.icons.PlotHoleIcons
import com.app.plothole.ui.icons.Speed
import com.app.plothole.ui.theme.RoadModerate
import com.app.plothole.ui.theme.RoadRough
import com.app.plothole.ui.theme.RoadSevere
import com.app.plothole.ui.theme.RoadSmooth
import com.app.plothole.ui.theme.TextSecondary
import java.text.SimpleDateFormat
import java.util.Date

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TelemetryInspector(
    totalEventsCount: Int,
    pendingSyncs: Int,
    events: List<RoadEvent>,
    onClose: () -> Unit
) {
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Local Database Logs") },
                navigationIcon = {
                    IconButton(onClick = onClose) {
                        Icon(
                            imageVector = PlotHoleIcons.ArrowBack,
                            contentDescription = "Going Back",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surface,
                    titleContentColor = MaterialTheme.colorScheme.onSurface
                )
            )
        }
    ) { paddingValues ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(paddingValues)
        ) {
            // Apply horizontal padding ONLY to the header so the list dividers go edge-to-edge
            Column(modifier = Modifier.padding(horizontal = 16.dp)) {
                Spacer(modifier = Modifier.height(8.dp))
                SummaryHeader(totalCount = totalEventsCount, pendingCount = pendingSyncs)
            }

            if (events.isEmpty()) {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text("No data logged yet.", color = TextSecondary)
                }
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxSize()
                ) {
                    items(events) { event ->
                        LogListItem(event)
                        HorizontalDivider(
                            color = MaterialTheme.colorScheme.surfaceVariant,
                            thickness = 1.dp
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun LogListItem(event: RoadEvent) {
    val riColor = when (event.riClass) {
        0 -> RoadSmooth
        1 -> RoadModerate
        2 -> RoadRough
        3 -> RoadSevere
        else -> Color.Gray
    }

    val riText = when (event.riClass) {
        0 -> "SMOOTH"
        1 -> "MODERATE"
        2 -> "ROUGH"
        3 -> "SEVERE"
        else -> "UNKNOWN"
    }

    val timeString = SimpleDateFormat(
        "HH:mm:ss",
        LocalLocale.current.platformLocale
    ).format(Date(event.timestamp))

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.background)
            .padding(horizontal = 16.dp, vertical = 12.dp), // Replaces card padding
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        // LEFT & MIDDLE COLUMNS (Grouped to prevent pushing the right badge)
        Row(
            modifier = Modifier.weight(1f),
            verticalAlignment = Alignment.CenterVertically
        ) {

            // 1. LEFT COLUMN: Sync Status & Time (Fixed width for clean vertical alignment down the list)
            Row(
                modifier = Modifier.width(85.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                val syncIcon =
                    if (event.syncStatus == 0) PlotHoleIcons.CloudSync else PlotHoleIcons.CloudSynced
                val syncColor = if (event.syncStatus == 0) RoadModerate else RoadSmooth

                Icon(
                    imageVector = syncIcon,
                    contentDescription = "Sync Status",
                    tint = syncColor,
                    modifier = Modifier.size(14.dp)
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = timeString,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onBackground
                )
            }

            Spacer(modifier = Modifier.width(12.dp))

            // 2. MIDDLE COLUMN: Hex ID & Speed (Stacked, De-emphasized)
            Column(
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = PlotHoleIcons.Hexagon,
                        contentDescription = "Hexagon ID",
                        tint = TextSecondary,
                        modifier = Modifier.size(12.dp)
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(
                        text = event.h3HexagonId,
                        style = MaterialTheme.typography.bodySmall, // Smaller text
                        color = TextSecondary, // De-emphasized color
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = PlotHoleIcons.Speed,
                        contentDescription = "Speed",
                        tint = TextSecondary,
                        modifier = Modifier.size(12.dp)
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(
                        text = "%.1f km/h".format(event.speedKmh),
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondary
                    )
                }
            }
        }

        // 3. RIGHT COLUMN: The AI Badge wrapper (Untouched, maintains hierarchy)
        Box(
            modifier = Modifier
                .background(
                    riColor.copy(alpha = 0.15f),
                    RoundedCornerShape(6.dp)
                ) // Slightly tighter rounding for dense lists
                .padding(horizontal = 10.dp, vertical = 6.dp),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = riText,
                color = riColor,
                fontWeight = FontWeight.Bold,
                style = MaterialTheme.typography.labelSmall, // Smaller, crisper text for dense rows
                maxLines = 1
            )
        }
    }
}

@Composable
fun SummaryHeader(totalCount: Int, pendingCount: Int) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(bottom = 16.dp),
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        // Total Logs Metric
        Card(
            modifier = Modifier.weight(1f),
            shape = RoundedCornerShape(12.dp),
            colors = CardDefaults.cardColors(
                containerColor = MaterialTheme.colorScheme.surfaceVariant
            )
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                horizontalAlignment = Alignment.Start
            ) {
                Text(
                    "TOTAL LOGS",
                    style = MaterialTheme.typography.labelSmall,
                    color = TextSecondary
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text("$totalCount", style = MaterialTheme.typography.headlineLarge)
            }
        }

        Spacer(modifier = Modifier.width(12.dp))

        // Pending Sync Metric
        Card(
            modifier = Modifier.weight(1f),
            shape = RoundedCornerShape(12.dp),
            colors = CardDefaults.cardColors(
                containerColor = RoadModerate.copy(alpha = 0.15f) // Yellow tint
            )
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                horizontalAlignment = Alignment.Start
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = PlotHoleIcons.CloudOff,
                        contentDescription = null,
                        tint = RoadModerate,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(
                        "PENDING",
                        style = MaterialTheme.typography.labelSmall,
                        color = RoadModerate
                    )
                }
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    "$pendingCount",
                    style = MaterialTheme.typography.headlineLarge,
                    color = RoadModerate
                )
            }
        }
    }
}