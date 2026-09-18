package com.app.plothole.data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface RoadEventDao {
    @Insert
    suspend fun insertEvent(event: RoadEvent)

    // For the Delta Sync WorkManager to grab pending data
    @Query("SELECT * FROM road_events WHERE syncStatus = 0")
    suspend fun getPendingEvents(): List<RoadEvent>

    // For updating status after a successful sync
    @Update
    suspend fun updateEvents(events: List<RoadEvent>)

    // Optional: Keep the DB lean by deleting old synced events
    @Query("DELETE FROM road_events WHERE syncStatus = 1")
    suspend fun deleteSyncedEvents()

    @Query("SELECT COUNT(*) FROM road_events WHERE syncStatus = 0")
    fun getPendingCountFlow(): Flow<Int>

    @Query("SELECT * FROM road_events ORDER BY timestamp DESC LIMIT 100")
    fun getRecentEventsFlow(): kotlinx.coroutines.flow.Flow<List<RoadEvent>>

    @Query("SELECT COUNT(*) FROM road_events")
    fun getTotalCountFlow(): Flow<Int>

    @Query("DELETE FROM road_events")
    suspend fun deleteAllEvents()
}