package com.app.plothole.ui.screens

import android.widget.Toast
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.app.plothole.ui.TelemetryUiState
import com.app.plothole.ui.icons.APKInstall
import com.app.plothole.ui.icons.ArrowBack
import com.app.plothole.ui.icons.CloudOff
import com.app.plothole.ui.icons.Database
import com.app.plothole.ui.icons.MobileSensorHigh
import com.app.plothole.ui.icons.PlotHoleIcons
import com.app.plothole.ui.icons.Profile
import com.app.plothole.ui.icons.Sync
import com.app.plothole.ui.theme.TextSecondary
import com.app.plothole.utils.OtaUpdater
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    currentVersion: String,
    otaUpdater: OtaUpdater,
    uiState: TelemetryUiState,
    dbSize: String,
    onUpdateAlias: (String) -> Unit,
    onClearData: () -> Unit,
    onForceSync: () -> Unit,
    onClose: () -> Unit
) {
    val context = LocalContext.current
    var updateAvailable by remember { mutableStateOf<Pair<String, String>?>(null) }
    var isCheckingUpdate by remember { mutableStateOf(false) }
    val coroutineScope = rememberCoroutineScope()
    var showAliasDialog by remember { mutableStateOf(false) }
    var showClearDialog by remember { mutableStateOf(false) }
    var tempAliasText by remember { mutableStateOf("") }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { /* Empty to allow the large custom header below */ },
                navigationIcon = {
                    IconButton(onClick = onClose) {
                        Icon(
                            imageVector = PlotHoleIcons.ArrowBack,
                            contentDescription = "Back",
                            tint = MaterialTheme.colorScheme.onSurface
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
                .verticalScroll(rememberScrollState())
        ) {
            // Large Top Header
            Text(
                text = "Settings",
                style = MaterialTheme.typography.displayMedium,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onBackground,
                modifier = Modifier.padding(horizontal = 24.dp, vertical = 16.dp)
            )

            // --- SECTION: PROFILE ---
            SettingsItem(
                icon = PlotHoleIcons.Profile,
                headline = "Device Alias",
                supportingText = uiState.deviceAlias,
                onClick = {
                    tempAliasText = uiState.deviceAlias
                    showAliasDialog = true
                }
            )
            SettingsDivider()

            // --- SECTION: DIAGNOSTICS ---
            SettingsItem(
                icon = PlotHoleIcons.MobileSensorHigh,
                headline = "Hardware Diagnostics",
                supportingText = when {
                    uiState.isTracking && uiState.hasGpsLock -> "GPS Locked • Actively tracking road states"
                    !uiState.isTracking && uiState.hasGpsLock -> "GPS Locked • Tracking is OFF"
                    else -> "Searching for GPS..."
                },
                onClick = { }
            )
            // Flat inline metrics matching the indented style
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 76.dp, end = 24.dp, bottom = 20.dp),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                DiagnosticMetric("X-Axis", uiState.accelX)
                DiagnosticMetric("Y-Axis", uiState.accelY)
                DiagnosticMetric("Z-Axis", uiState.accelZ)
            }
            SettingsDivider()

            // --- SECTION: DATA & SYNC ---
            SettingsItem(
                icon = PlotHoleIcons.Database,
                headline = "Local Database",
                supportingText = "${uiState.totalEventsCount} logs • $dbSize occupied locally",
                onClick = { }
            )
            SettingsItem(
                icon = PlotHoleIcons.Sync,
                headline = "Force Sync Now",
                supportingText = "${uiState.pendingSyncs} logs pending upload",
                onClick = onForceSync
            )
            SettingsItem(
                icon = PlotHoleIcons.CloudOff,
                headline = "Wipe Local Data",
                supportingText = "Permanently delete unsynced device logs",
                onClick = { showClearDialog = true },
                isDestructive = true
            )
            SettingsDivider()

            // --- SECTION: UPDATES ---
            if (updateAvailable != null) {
                SettingsItem(
                    icon = PlotHoleIcons.APKInstall,
                    headline = "Update Available: ${updateAvailable!!.first}",
                    supportingText = "Tap to download and install",
                    onClick = {
                        otaUpdater.downloadAndInstall(
                            updateAvailable!!.second,
                            updateAvailable!!.first
                        )
                    }
                )
            } else {
                SettingsItem(
                    icon = PlotHoleIcons.APKInstall,
                    headline = "App Version",
                    supportingText = if (isCheckingUpdate) "Checking GitHub..." else "$currentVersion • Tap to check for updates",
                    onClick = {
                        if (!isCheckingUpdate) {
                            isCheckingUpdate = true
                            coroutineScope.launch {
                                val latest =
                                    otaUpdater.checkForLatestRelease("anuyashkoli", "PlotHole")
                                if (latest != null && latest.first != "v$currentVersion") {
                                    updateAvailable = latest
                                } else {
                                    // Trigger Toast if up to date
                                    Toast.makeText(
                                        context,
                                        "App is already up-to-date.",
                                        Toast.LENGTH_SHORT
                                    ).show()
                                }
                                isCheckingUpdate = false
                            }
                        }
                    }
                )
            }
        }
    }

    // --- DIALOGS (Remain Unchanged) ---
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
                TextButton(
                    onClick = {
                        val cleanedAlias = tempAliasText.trimEnd() // Removes trailing whitespace
                        if (cleanedAlias.isNotBlank()) {
                            onUpdateAlias(cleanedAlias)
                            showAliasDialog = false
                        }
                    },
                    // Disables the button dynamically if the text is empty or just spaces
                    enabled = tempAliasText.isNotBlank()
                ) {
                    Text("SAVE")
                }
            },
            dismissButton = {
                TextButton(onClick = { showAliasDialog = false }) {
                    Text("CANCEL", color = MaterialTheme.colorScheme.onSurfaceVariant)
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
                }) { Text("DELETE", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = {
                TextButton(onClick = { showClearDialog = false }) {
                    Text(
                        "CANCEL",
                        color = MaterialTheme.colorScheme.onSurfaceVariant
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

@Composable
fun SettingsItem(
    icon: ImageVector,
    headline: String,
    supportingText: String,
    onClick: () -> Unit,
    isDestructive: Boolean = false
) {
    val contentColor =
        if (isDestructive) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface
    val supportingColor =
        if (isDestructive) MaterialTheme.colorScheme.error.copy(alpha = 0.8f) else MaterialTheme.colorScheme.onSurfaceVariant

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 24.dp, vertical = 20.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = contentColor,
            modifier = Modifier.size(28.dp)
        )
        Spacer(modifier = Modifier.width(24.dp))
        Column {
            Text(
                text = headline,
                style = MaterialTheme.typography.titleLarge,
                color = contentColor
            )
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = supportingText,
                style = MaterialTheme.typography.bodyMedium,
                color = supportingColor
            )
        }
    }
}

@Composable
fun SettingsDivider() {
    HorizontalDivider(
        modifier = Modifier.padding(start = 76.dp), // Indents past the icon matching standard Android settings
        thickness = 1.dp,
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)
    )
}