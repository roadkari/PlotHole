package com.app.plothole.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.app.plothole.data.AppDatabase
import com.app.plothole.data.RoadEvent
import com.app.plothole.service.TelemetryState
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn

class TelemetryViewModel(application: Application) : AndroidViewModel(application) {

    private val database = AppDatabase.getDatabase(application)
    private val roadEventDao = database.roadEventDao()

    // Combined state: merges TelemetryState (from Service) with Room queries
    val uiState: StateFlow<TelemetryUiState> = combine(
        TelemetryState.isTracking,
        TelemetryState.hasGpsLock,
        TelemetryState.speedKmh,
        TelemetryState.riClass,
        roadEventDao.getPendingCountFlow(),
        roadEventDao.getRecentEventsFlow()
    ) { values ->
        @Suppress("UNCHECKED_CAST")
        TelemetryUiState(
            isTracking = values[0] as Boolean,
            hasGpsLock = values[1] as Boolean,
            speed = values[2] as Float,
            riClass = values[3] as Int,
            pendingSyncs = values[4] as Int,
            recentEvents = values[5] as List<RoadEvent>
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = TelemetryUiState()
    )

    fun setTrackingStatus(isTracking: Boolean) {
        TelemetryState.isTracking.value = isTracking
    }
}