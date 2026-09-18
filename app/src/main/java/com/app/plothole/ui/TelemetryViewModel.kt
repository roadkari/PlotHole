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
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class TelemetryViewModel(application: Application) : AndroidViewModel(application) {
    private val database = AppDatabase.getDatabase(application)
    private val roadEventDao = database.roadEventDao()

    val uiState: StateFlow<TelemetryUiState> = combine(
        TelemetryState.isTracking,
        TelemetryState.hasGpsLock,
        TelemetryState.speedKmh,
        TelemetryState.riClass,
        roadEventDao.getPendingCountFlow(),
        roadEventDao.getRecentEventsFlow(),
        roadEventDao.getTotalCountFlow()
    ) { values ->
        @Suppress("UNCHECKED_CAST")
        val recentEventsList = values[5] as List<RoadEvent>

        // Format the timestamp into a Date String and group the list
        val dateFormat = SimpleDateFormat("MMM dd, yyyy", Locale.getDefault())
        val groupedMap = recentEventsList.groupBy { event ->
            dateFormat.format(Date(event.timestamp))
        }

        TelemetryUiState(
            isTracking = values[0] as Boolean,
            hasGpsLock = values[1] as Boolean,
            speed = values[2] as Float,
            riClass = values[3] as Int,
            pendingSyncs = values[4] as Int,
            recentEvents = recentEventsList,
            totalEventsCount = values[6] as Int,
            groupedEvents = groupedMap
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