package com.app.plothole.ui.theme

import android.app.Activity
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat

private val FleetDarkColorScheme = darkColorScheme(
    primary = DashboardPrimary,
    onPrimary = DashboardOnPrimary,
    background = DashboardBackground,
    surface = DashboardSurface,
    onBackground = DashboardOnPrimary,
    onSurface = DashboardOnPrimary
)

@Composable
fun PlotHoleTheme(
    content: @Composable () -> Unit
) {
    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val window = (view.context as Activity).window
            window.statusBarColor = FleetDarkColorScheme.background.toArgb()
            window.decorView.setBackgroundColor(FleetDarkColorScheme.background.toArgb())
            WindowCompat.getInsetsController(window, view).isAppearanceLightStatusBars = false
        }
    }

    MaterialTheme(
        colorScheme = FleetDarkColorScheme,
        typography = Typography,
        content = content
    )
}