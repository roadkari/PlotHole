package com.app.plothole.service

import kotlinx.coroutines.flow.MutableStateFlow

object TelemetryState {
    val isTracking = MutableStateFlow(false)
    val hasGpsLock = MutableStateFlow(false)
    val speedKmh = MutableStateFlow(0.0f)
    val riClass = MutableStateFlow(0)

    val accelX = MutableStateFlow(0.0f)
    val accelY = MutableStateFlow(0.0f)
    val accelZ = MutableStateFlow(0.0f)
}