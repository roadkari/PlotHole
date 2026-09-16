package com.app.plothole.data

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "road_events")
data class RoadEvent(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val timestamp: Long,
    val h3HexagonId: String, // We'll populate this in Step 4
    val speedKmh: Float,
    val riClass: Int,
    val syncStatus: Int = 0, // 0 = PENDING, 1 = SYNCED
    val deviceId: String,
    val deviceAlias: String
)