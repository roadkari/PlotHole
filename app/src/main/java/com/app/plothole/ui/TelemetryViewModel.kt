package com.app.plothole.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.app.plothole.DeviceConfig
import com.app.plothole.data.AppDatabase
import com.app.plothole.service.TelemetryState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class TelemetryViewModel(application: Application) : AndroidViewModel(application) {
    private val database = AppDatabase.getDatabase(application)
    private val roadEventDao = database.roadEventDao()

    val uiState: StateFlow<TelemetryUiState> = combine(
        TelemetryState.isTracking,
        TelemetryState.hasGpsLock,
        TelemetryState.speedKmh,
        TelemetryState.riClass,
        roadEventDao.getPendingCountFlow(),
        roadEventDao.getTotalCountFlow(),
        TelemetryState.accelX,
        TelemetryState.accelY,
        TelemetryState.accelZ
    ) { values ->
        TelemetryUiState(
            isTracking = values[0] as Boolean,
            hasGpsLock = values[1] as Boolean,
            speed = values[2] as Float,
            riClass = values[3] as Int,
            pendingSyncs = values[4] as Int,
            totalEventsCount = values[5] as Int,
            accelX = values[6] as Float,
            accelY = values[7] as Float,
            accelZ = values[8] as Float,
            deviceAlias = DeviceConfig.getDeviceAlias(application) // Fetch fresh on state update
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = TelemetryUiState()
    )

    // NEW: Actions for Settings Screen
    fun updateDeviceAlias(newAlias: String) {
        DeviceConfig.setDeviceAlias(getApplication(), newAlias)
        // TODO: Manual or Compose Recomposition for Instant Update
    }

    fun clearDatabase() {
        viewModelScope.launch(Dispatchers.IO) {
            roadEventDao.deleteAllEvents()
        }
    }

    fun setTrackingStatus(isTracking: Boolean) {
        TelemetryState.isTracking.value = isTracking
    }
}