package com.app.plothole.ui

import com.app.plothole.data.RoadEvent

data class TelemetryUiState(
    val isTracking: Boolean = false,
    val hasGpsLock: Boolean = false,
    val speed: Float = 0f,
    val riClass: Int = 0,
    val pendingSyncs: Int = 0,
    val totalEventsCount: Int = 0,
    val recentEvents: List<RoadEvent> = emptyList(),
    val accelX: Float = 0f,
    val accelY: Float = 0f,
    val accelZ: Float = 0f,
    val deviceAlias: String = "",
    val isAdvancedMode: Boolean = false
)