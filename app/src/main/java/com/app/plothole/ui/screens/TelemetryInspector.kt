package com.app.plothole.ui.screens

import androidx.compose.foundation.ExperimentalFoundationApi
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
import androidx.compose.ui.unit.dp
import com.app.plothole.data.RoadEvent
import com.app.plothole.ui.icons.ArrowBack
import com.app.plothole.ui.icons.CalendarClock
import com.app.plothole.ui.icons.CloudOff
import com.app.plothole.ui.icons.CloudSync
import com.app.plothole.ui.icons.CloudSynced
import com.app.plothole.ui.icons.Hexagon
import com.app.plothole.ui.icons.Mobile
import com.app.plothole.ui.icons.PlotHoleIcons
import com.app.plothole.ui.icons.Speed
import com.app.plothole.ui.theme.RoadModerate
import com.app.plothole.ui.theme.RoadRough
import com.app.plothole.ui.theme.RoadSevere
import com.app.plothole.ui.theme.RoadSmooth
import com.app.plothole.ui.theme.TextSecondary
import java.text.SimpleDateFormat
import java.util.Date

@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun TelemetryInspector(
    totalEventsCount: Int,
    pendingSyncs: Int,
    groupedEvents: Map<String, List<RoadEvent>>,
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
                .padding(horizontal = 16.dp)
        ) {
            Spacer(modifier = Modifier.height(8.dp))

            // Insert Phase 2 Component
            SummaryHeader(totalCount = totalEventsCount, pendingCount = pendingSyncs)

            if (groupedEvents.isEmpty()) {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text("No data logged yet.", color = TextSecondary)
                }
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    // Iterate through the Map keys (Dates) and values (Lists)
                    groupedEvents.forEach { (dateString, eventsForDate) ->
                        stickyHeader {
                            DateHeader(dateString = dateString)
                        }

                        items(eventsForDate) { event ->
                            EventCard(event)
                        }
                    }
                }
            }
        }
    }
}

// New Sticky Header Composable
@Composable
fun DateHeader(dateString: String) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.background.copy(alpha = 0.95f))
            .padding(vertical = 8.dp)
    ) {
        Text(
            text = dateString,
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.primary,
            fontWeight = FontWeight.Bold
        )
    }
}

@Composable
fun EventCard(event: RoadEvent) {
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

    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(12.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            // Left side: Icon-based metadata stack
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {

                // 1. Time & Sync Status
                Row(verticalAlignment = Alignment.CenterVertically) {
                    val syncIcon =
                        if (event.syncStatus == 0) PlotHoleIcons.CloudSync else PlotHoleIcons.CloudSynced
                    val syncColor = if (event.syncStatus == 0) RoadModerate else RoadSmooth

                    Icon(
                        imageVector = syncIcon,
                        contentDescription = "Sync Status",
                        tint = syncColor,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Icon(
                        imageVector = PlotHoleIcons.CalendarClock,
                        contentDescription = "Time",
                        tint = TextSecondary,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = timeString,
                        style = MaterialTheme.typography.labelMedium,
                        color = TextSecondary
                    )
                }

                // 2. Hexagon ID
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = PlotHoleIcons.Hexagon,
                        contentDescription = "Hexagon ID",
                        tint = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = event.h3HexagonId,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                }

                // 3. Speed & Device Type (Inline to save vertical space)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = PlotHoleIcons.Speed,
                        contentDescription = "Speed",
                        tint = TextSecondary,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = "%.1f km/h".format(event.speedKmh),
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondary
                    )

                    Spacer(modifier = Modifier.width(16.dp))

                    Icon(
                        imageVector = PlotHoleIcons.Mobile,
                        contentDescription = "Device",
                        tint = TextSecondary,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = event.deviceAlias,
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondary
                    )
                }
            }

            // Right side: AI Prediction Badge (Untouched, maintains visual hierarchy)
            Box(
                modifier = Modifier
                    .background(riColor.copy(alpha = 0.2f), RoundedCornerShape(8.dp))
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(text = riText, color = riColor, fontWeight = FontWeight.Bold)
            }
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