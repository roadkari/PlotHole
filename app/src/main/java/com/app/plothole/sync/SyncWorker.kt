package com.app.plothole.sync

import android.content.Context
import android.util.Log
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.app.plothole.BuildConfig
import com.app.plothole.data.AppDatabase
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.util.concurrent.TimeUnit

class SyncWorker(
    context: Context,
    workerParams: WorkerParameters
) : CoroutineWorker(context, workerParams) {

    // A single OkHttpClient instance is best practice
    private val client = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .writeTimeout(10, TimeUnit.SECONDS)
        .readTimeout(10, TimeUnit.SECONDS)
        .build()

    override suspend fun doWork(): Result {
        val supabaseUrl = BuildConfig.SUPABASE_URL
        val supabaseKey = BuildConfig.SUPABASE_KEY

        val database = AppDatabase.getDatabase(applicationContext)
        val dao = database.roadEventDao()

        val pendingEvents = dao.getPendingEvents()
        if (pendingEvents.isEmpty()) return Result.success()

        // 1. Map Kotlin variables to PostgreSQL columns
        // 1. Map Kotlin variables to PostgreSQL columns
        val jsonArray = JSONArray()
        for (event in pendingEvents) {
            val item = JSONObject().apply {
                put("device_id", event.deviceId)
                put("device_alias", event.deviceAlias)
                put("timestamp", event.timestamp)
                put("h3_hexagon_id", event.h3HexagonId)
                put("speed_kmh", event.speedKmh)
                put("ri_class", event.riClass)

                put("z_mean", event.zMean)
                put("z_variance", event.zVariance)

                put("raw_sensor_snapshot", JSONObject(event.rawSensorSnapshot))
            }
            jsonArray.put(item)
        }

        val payload = jsonArray.toString()
        val mediaType = "application/json; charset=utf-8".toMediaType()
        val requestBody = payload.toRequestBody(mediaType)

        // 2. Build the Supabase REST request
        val request = Request.Builder()
            .url(supabaseUrl)
            .post(requestBody)
            .addHeader("apikey", supabaseKey)
            .addHeader("Authorization", "Bearer $supabaseKey")
            .addHeader("Content-Type", "application/json")
            .addHeader(
                "Prefer",
                "return=minimal"
            ) // Tells Supabase not to send the whole payload back
            .build()

        return try {
            // 3. Execute Network Call
            val response = client.newCall(request).execute()

            if (response.isSuccessful) {
                // 4. If cloud accepts it, update local SQLite rows to synced
                val syncedEvents = pendingEvents.map { it.copy(syncStatus = 1) }
                dao.updateEvents(syncedEvents)
                Log.d(
                    "SyncWorker",
                    "Successfully uploaded ${syncedEvents.size} events to Supabase."
                )
                Result.success()
            } else {
                Log.e(
                    "SyncWorker",
                    "Supabase rejected payload: ${response.code} - ${response.message}"
                )
                Result.retry() // WorkManager will try again later!
            }
        } catch (e: IOException) {
            Log.e("SyncWorker", "Network failure during sync", e)
            Result.retry()
        }
    }
}