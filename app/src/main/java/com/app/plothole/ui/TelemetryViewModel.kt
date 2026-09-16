package com.app.plothole.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.app.plothole.data.AppDatabase
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch

class TelemetryViewModel(application: Application) : AndroidViewModel(application) {

    private val database = AppDatabase.getDatabase(application)
    private val roadEventDao = database.roadEventDao()

    // Internal mutable state for real-time sensor/service events
    private val _serviceState = MutableStateFlow(
        TelemetryUiState()
    )

    // Combined state: merges Room queries with runtime service state
    val uiState: StateFlow<TelemetryUiState> = combine(
        _serviceState,
        roadEventDao.getPendingCountFlow(),
        roadEventDao.getRecentEventsFlow()
    ) { serviceState, unsyncedCount, events ->
        serviceState.copy(
            pendingSyncs = unsyncedCount,
            recentEvents = events
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = TelemetryUiState()
    )

    fun updateTelemetry(speed: Float, riClass: String, hasGps: Boolean) {
        _serviceState.update { current ->
            current.copy(
                speed = speed,
                riClass = riClass,
                hasGpsLock = hasGps
            )
        }
    }

    fun setTrackingStatus(isTracking: Boolean) {
        _serviceState.update { it.copy(isTracking = isTracking) }
    }
}