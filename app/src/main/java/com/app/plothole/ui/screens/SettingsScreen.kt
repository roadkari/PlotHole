package com.app.plothole.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.unit.dp
import com.app.plothole.ui.icons.ArrowBack
import com.app.plothole.ui.icons.PlotHoleIcons
import com.app.plothole.ui.theme.RoadSmooth
import com.app.plothole.ui.theme.TextSecondary
import com.app.plothole.utils.OtaUpdater
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    currentVersion: String,
    otaUpdater: OtaUpdater,
    onClose: () -> Unit
) {
    // OTA State Variables
    var updateAvailable by remember { mutableStateOf<Pair<String, String>?>(null) }
    var isCheckingUpdate by remember { mutableStateOf(false) }
    val coroutineScope = rememberCoroutineScope()

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Settings") },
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
                .padding(24.dp),
            verticalArrangement = Arrangement.SpaceBetween,
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            // TOP: Future Settings (e.g., Device Alias, Sensitivity)
            Column(modifier = Modifier.fillMaxWidth()) {
                Text("Device Configuration", style = MaterialTheme.typography.titleLarge)
                Spacer(modifier = Modifier.height(8.dp))
                Text("More settings coming soon...", color = TextSecondary)
            }

            // BOTTOM: OTA Updater
            Column(
                modifier = Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                if (updateAvailable != null) {
                    Button(
                        onClick = {
                            otaUpdater.downloadAndInstall(
                                updateAvailable!!.second,
                                updateAvailable!!.first
                            )
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(56.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = RoadSmooth),
                        shape = MaterialTheme.shapes.medium
                    ) {
                        Text("INSTALL UPDATE: ${updateAvailable!!.first}")
                    }
                } else {
                    TextButton(
                        onClick = {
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
                        },
                        enabled = !isCheckingUpdate,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(56.dp)
                    ) {
                        Text(
                            text = if (isCheckingUpdate) "Checking GitHub..." else "App Version: $currentVersion (Check for Updates)",
                            color = TextSecondary
                        )
                    }
                }
            }
        }
    }
}