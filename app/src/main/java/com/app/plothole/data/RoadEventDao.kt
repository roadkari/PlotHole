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

    @Query("SELECT * FROM road_events WHERE syncStatus = 0 ORDER BY timestamp ASC LIMIT :limit")
    suspend fun getPendingEventsBatch(limit: Int = 100): List<RoadEvent>

    @Query("UPDATE road_events SET syncStatus = 1 WHERE id IN (:ids)")
    suspend fun markEventsSynced(ids: List<Long>)

    @Query("DELETE FROM road_events WHERE id IN (:ids)")
    suspend fun deleteEventsByIds(ids: List<Long>)

    @Update
    suspend fun updateEvents(events: List<RoadEvent>)

    @Query("DELETE FROM road_events WHERE syncStatus = 1")
    suspend fun deleteSyncedEvents()

    @Query("SELECT COUNT(*) FROM road_events WHERE syncStatus = 0")
    fun getPendingCountFlow(): Flow<Int>

    @Query("SELECT * FROM road_events ORDER BY timestamp DESC LIMIT 100")
    fun getRecentEventsFlow(): Flow<List<RoadEvent>>

    @Query("SELECT COUNT(*) FROM road_events")
    fun getTotalCountFlow(): Flow<Int>

    @Query("DELETE FROM road_events")
    suspend fun deleteAllEvents()
}