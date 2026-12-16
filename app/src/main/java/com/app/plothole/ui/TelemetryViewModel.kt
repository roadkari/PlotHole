package com.app.plothole.ui

import android.app.Application
import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.app.plothole.DeviceConfig
import com.app.plothole.data.AppDatabase
import com.app.plothole.data.RoadEvent
import com.app.plothole.service.TelemetryState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class TelemetryViewModel(application: Application) : AndroidViewModel(application) {
    private val database = AppDatabase.getDatabase(application)
    private val roadEventDao = database.roadEventDao()

    // 1. Instant Alias State
    private val _deviceAlias = MutableStateFlow(DeviceConfig.getDeviceAlias(application))
    private val _isAdvancedMode = MutableStateFlow(DeviceConfig.isAdvancedMode(application))

    private val sensorManager =
        application.getSystemService(Context.SENSOR_SERVICE) as SensorManager
    private val linearAccelSensor = sensorManager.getDefaultSensor(Sensor.TYPE_LINEAR_ACCELERATION)

    val uiState: StateFlow<TelemetryUiState> = combine(
        TelemetryState.isTracking,
        TelemetryState.hasGpsLock,
        TelemetryState.speedKmh,
        TelemetryState.riClass,
        roadEventDao.getPendingCountFlow(),
        roadEventDao.getTotalCountFlow(),
        roadEventDao.getRecentEventsFlow(),
        TelemetryState.accelX,
        TelemetryState.accelY,
        TelemetryState.accelZ,
        _deviceAlias, // Bind the new alias flow
        _isAdvancedMode
    ) { values ->
        @Suppress("UNCHECKED_CAST")
        TelemetryUiState(
            isTracking = values[0] as Boolean,
            hasGpsLock = values[1] as Boolean,
            speed = values[2] as Float,
            riClass = values[3] as Int,
            pendingSyncs = values[4] as Int,
            totalEventsCount = values[5] as Int,
            recentEvents = values[6] as List<RoadEvent>,
            accelX = values[7] as Float,
            accelY = values[8] as Float,
            accelZ = values[9] as Float,
            deviceAlias = values[10] as String,
            isAdvancedMode = values[11] as Boolean
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = TelemetryUiState()
    )

    fun updateDeviceAlias(newAlias: String) {
        DeviceConfig.setDeviceAlias(getApplication(), newAlias)
        _deviceAlias.value = newAlias // Instantly updates the UI
    }

    // 2. Payload Size Calculator
    fun getDatabaseSizeFormatted(): String {
        val dbFile = getApplication<Application>().getDatabasePath("plothole_database")
        if (!dbFile.exists()) return "0 KB"
        val sizeKb = dbFile.length() / 1024.0
        return if (sizeKb > 1024) "%.2f MB".format(sizeKb / 1024.0) else "%.2f KB".format(sizeKb)
    }

    // 3. Standby Sensor Mode
    private val standbySensorListener = object : SensorEventListener {
        override fun onSensorChanged(event: SensorEvent?) {
            if (event != null && !TelemetryState.isTracking.value) { // Only update if service isn't running
                TelemetryState.accelX.value = event.values[0]
                TelemetryState.accelY.value = event.values[1]
                TelemetryState.accelZ.value = event.values[2]
            }
        }

        override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {}
    }

    fun startStandbySensors() {
        linearAccelSensor?.let {
            sensorManager.registerListener(
                standbySensorListener,
                it,
                SensorManager.SENSOR_DELAY_NORMAL
            )
        }
    }

    fun stopStandbySensors() {
        sensorManager.unregisterListener(standbySensorListener)
    }

    fun clearDatabase() {
        viewModelScope.launch(Dispatchers.IO) {
            roadEventDao.deleteAllEvents()
        }
    }

    fun setTrackingStatus(isTracking: Boolean) {
        TelemetryState.isTracking.value = isTracking
    }

    fun setAdvancedMode(enabled: Boolean) {
        DeviceConfig.setAdvancedMode(getApplication(), enabled)
        _isAdvancedMode.value = enabled
    }

    fun pruneSyncedEvents() {
        viewModelScope.launch(Dispatchers.IO) {
            roadEventDao.deleteSyncedEvents()
        }
    }
}