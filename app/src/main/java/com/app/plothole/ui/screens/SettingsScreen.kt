package com.app.plothole.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.app.plothole.ui.TelemetryUiState
import com.app.plothole.ui.theme.RoadSevere
import com.app.plothole.ui.theme.RoadSmooth
import com.app.plothole.ui.theme.TextSecondary
import com.app.plothole.utils.OtaUpdater
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    currentVersion: String,
    otaUpdater: OtaUpdater,
    uiState: TelemetryUiState,
    onUpdateAlias: (String) -> Unit,
    onClearData: () -> Unit,
    onForceSync: () -> Unit,
    onClose: () -> Unit
) {
    var updateAvailable by remember { mutableStateOf<Pair<String, String>?>(null) }
    var isCheckingUpdate by remember { mutableStateOf(false) }
    val coroutineScope = rememberCoroutineScope()

    // Dialog States
    var showAliasDialog by remember { mutableStateOf(false) }
    var showClearDialog by remember { mutableStateOf(false) }
    var tempAliasText by remember { mutableStateOf("") }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Settings") },
                navigationIcon = {
                    TextButton(onClick = onClose) {
                        Text("BACK", color = MaterialTheme.colorScheme.onSurface)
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
                .verticalScroll(rememberScrollState())
        ) {
            // --- SECTION 1: IDENTITY ---
            SettingsSectionHeader("PROFILE & IDENTITY")
            ListItem(
                headlineContent = { Text("Device Alias") },
                supportingContent = { Text(uiState.deviceAlias) },
                modifier = Modifier.clickable {
                    tempAliasText = uiState.deviceAlias
                    showAliasDialog = true
                }
            )

            HorizontalDivider(color = MaterialTheme.colorScheme.surfaceVariant)

            // --- SECTION 2: DIAGNOSTICS ---
            SettingsSectionHeader("HARDWARE DIAGNOSTICS")
            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                shape = RoundedCornerShape(12.dp)
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Text(
                        "Linear Acceleration (m/s²)",
                        style = MaterialTheme.typography.labelMedium,
                        color = TextSecondary
                    )
                    Spacer(modifier = Modifier.height(12.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        DiagnosticMetric("X-Axis", uiState.accelX)
                        DiagnosticMetric("Y-Axis", uiState.accelY)
                        DiagnosticMetric("Z-Axis", uiState.accelZ)
                    }
                    Spacer(modifier = Modifier.height(16.dp))
                    Text(
                        text = if (uiState.hasGpsLock) "GPS: LOCKED" else "GPS: SEARCHING...",
                        color = if (uiState.hasGpsLock) RoadSmooth else RoadSevere,
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold
                    )
                }
            }

            HorizontalDivider(
                modifier = Modifier.padding(top = 8.dp),
                color = MaterialTheme.colorScheme.surfaceVariant
            )

            // --- SECTION 3: DATA & SYNC ---
            SettingsSectionHeader("DATA MANAGEMENT")
            ListItem(
                headlineContent = { Text("Local Database Size") },
                supportingContent = { Text("${uiState.totalEventsCount} total logs") }
            )
            ListItem(
                headlineContent = { Text("Force Sync Now") },
                supportingContent = { Text("${uiState.pendingSyncs} logs pending upload") },
                modifier = Modifier.clickable { onForceSync() }
            )
            ListItem(
                headlineContent = { Text("Wipe Local Data", color = RoadSevere) },
                supportingContent = { Text("Deletes all historical logs from this device") },
                modifier = Modifier.clickable { showClearDialog = true }
            )

            HorizontalDivider(color = MaterialTheme.colorScheme.surfaceVariant)

            // --- SECTION 4: SYSTEM & UPDATES ---
            SettingsSectionHeader("SYSTEM")
            if (updateAvailable != null) {
                ListItem(
                    headlineContent = {
                        Text(
                            "Install Update ${updateAvailable!!.first}",
                            color = RoadSmooth
                        )
                    },
                    supportingContent = { Text("Tap to download and install") },
                    modifier = Modifier.clickable {
                        otaUpdater.downloadAndInstall(
                            updateAvailable!!.second,
                            updateAvailable!!.first
                        )
                    }
                )
            } else {
                ListItem(
                    headlineContent = { Text("App Version: $currentVersion") },
                    supportingContent = { Text(if (isCheckingUpdate) "Checking GitHub..." else "Tap to check for updates") },
                    modifier = Modifier.clickable {
                        if (!isCheckingUpdate) {
                            isCheckingUpdate = true
                            coroutineScope.launch {
                                // REPLACE "YOUR_GITHUB_NAME" with your actual GitHub username!
                                val latest =
                                    otaUpdater.checkForLatestRelease("YOUR_GITHUB_NAME", "PlotHole")
                                if (latest != null && latest.first != "v$currentVersion") {
                                    updateAvailable = latest
                                }
                                isCheckingUpdate = false
                            }
                        }
                    }
                )
            }
        }
    }

    // --- DIALOGS ---
    if (showAliasDialog) {
        AlertDialog(
            onDismissRequest = { showAliasDialog = false },
            title = { Text("Rename Device") },
            text = {
                OutlinedTextField(
                    value = tempAliasText,
                    onValueChange = { tempAliasText = it },
                    label = { Text("Device Alias") },
                    singleLine = true
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    onUpdateAlias(tempAliasText)
                    showAliasDialog = false
                }) { Text("SAVE") }
            },
            dismissButton = {
                TextButton(onClick = { showAliasDialog = false }) {
                    Text(
                        "CANCEL",
                        color = TextSecondary
                    )
                }
            }
        )
    }

    if (showClearDialog) {
        AlertDialog(
            onDismissRequest = { showClearDialog = false },
            title = { Text("Wipe Database?") },
            text = { Text("This will permanently delete all logs on this device. Data that hasn't been synced to the cloud will be lost forever.") },
            confirmButton = {
                TextButton(onClick = {
                    onClearData()
                    showClearDialog = false
                }) { Text("DELETE", color = RoadSevere) }
            },
            dismissButton = {
                TextButton(onClick = { showClearDialog = false }) {
                    Text(
                        "CANCEL",
                        color = TextSecondary
                    )
                }
            }
        )
    }
}

// --- REUSABLE COMPONENTS ---
@Composable
fun SettingsSectionHeader(title: String) {
    Text(
        text = title,
        style = MaterialTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(start = 16.dp, top = 24.dp, bottom = 8.dp)
    )
}

@Composable
fun DiagnosticMetric(label: String, value: Float) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(text = label, style = MaterialTheme.typography.labelSmall, color = TextSecondary)
        Text(
            text = "%+08.4f".format(value), // Formats like +00.00 or -00.00 to prevent layout jumping
            style = MaterialTheme.typography.titleMedium,
            fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace,
            fontWeight = FontWeight.Bold
        )
    }
}