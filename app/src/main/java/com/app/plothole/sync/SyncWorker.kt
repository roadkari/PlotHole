package com.app.plothole.sync

import android.content.Context
import android.util.Log
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.app.plothole.data.AppDatabase
import kotlinx.coroutines.delay
import org.json.JSONArray
import org.json.JSONObject

class SyncWorker(
    context: Context,
    workerParams: WorkerParameters
) : CoroutineWorker(context, workerParams) {

    override suspend fun doWork(): Result {
        val database = AppDatabase.getDatabase(applicationContext)
        val dao = database.roadEventDao()

        // 1. Fetch all pending un-synced events
        val pendingEvents = dao.getPendingEvents()
        if (pendingEvents.isEmpty()) {
            Log.d("SyncWorker", "No pending road events to sync.")
            return Result.success()
        }

        Log.d("SyncWorker", "Found ${pendingEvents.size} pending events. Preparing JSON...")

        // 2. Serialize to a standard JSON Array using built-in Android JSON
        val jsonArray = JSONArray()
        for (event in pendingEvents) {
            val item = JSONObject().apply {
                put("id", event.id)
                put("deviceId", event.deviceId)
                put("deviceAlias", event.deviceAlias)
                put("timestamp", event.timestamp)
                put("h3HexagonId", event.h3HexagonId)
                put("speedKmh", event.speedKmh)
                put("riClass", event.riClass)
            }
            jsonArray.put(item)
        }

        val payload = jsonArray.toString()
        Log.d("SyncWorker", "Outgoing Payload: $payload")

        return try {
            // 3. Mock network transmission (Simulating endpoint request)
            delay(1500)

            // 4. Update the local delta state upon successful transmission
            val syncedEvents = pendingEvents.map { it.copy(syncStatus = 1) }
            dao.updateEvents(syncedEvents)

            Log.d("SyncWorker", "Successfully synced and updated ${syncedEvents.size} events.")
            Result.success()
        } catch (e: Exception) {
            Log.e("SyncWorker", "Delta sync failed, will retry later.", e)
            Result.retry()
        }
    }
}