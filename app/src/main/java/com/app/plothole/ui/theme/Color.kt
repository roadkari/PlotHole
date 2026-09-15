package com.app.plothole.ui.theme

import androidx.compose.ui.graphics.Color

// Core Dashboard Colors (Dark, Low Glare)
val DashboardBackground = Color(0xFF121212) // Deep Space Black
val DashboardSurface = Color(0xFF1E1E1E)    // Elevated Dark Gray for Cards
val DashboardPrimary = Color(0xFF2196F3)    // High-visibility Blue for primary actions
val DashboardOnPrimary = Color.White
val TextSecondary = Color(0xFFAAAAAA)       // Muted gray for labels

// Semantic Road Condition Colors (Glanceable)
val RoadSmooth = Color(0xFF4CAF50)          // Green  (RI: 0)
val RoadModerate = Color(0xFFFFC107)        // Yellow (RI: 1)
val RoadRough = Color(0xFFFF9800)           // Orange (RI: 2)
val RoadSevere = Color(0xFFF44336)          // Red    (RI: 3)