package com.app.plothole.data

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "road_events")
data class RoadEvent(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val timestamp: Long,
    val h3HexagonId: String,
    val speedKmh: Float,
    val riClass: Int,
    val syncStatus: Int = 0,
    val deviceId: String,
    val deviceAlias: String,
    val zMean: Float,
    val zVariance: Float,
    val rawSensorSnapshot: String,
    val gpsAccuracyM: Float
)