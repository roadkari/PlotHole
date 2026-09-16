package com.app.plothole.ui

import com.app.plothole.data.RoadEvent

data class TelemetryUiState(
    val isTracking: Boolean = false,
    val hasGpsLock: Boolean = false,
    val speed: Float = 0f,
    val riClass: String = "Smooth",
    val pendingSyncs: Int = 0,
    val recentEvents: List<RoadEvent> = emptyList()
)