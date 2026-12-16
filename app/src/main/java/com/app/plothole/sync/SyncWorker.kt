package com.app.plothole.sync

import android.content.Context
import android.util.Log
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.app.plothole.BuildConfig
import com.app.plothole.data.AppDatabase
import com.app.plothole.data.RoadEvent
import kotlinx.coroutines.sync.Mutex
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.io.IOException
import java.util.concurrent.TimeUnit

class SyncWorker(
    context: Context,
    workerParams: WorkerParameters
) : CoroutineWorker(context, workerParams) {

    companion object {
        private const val TAG = "SyncWorker"
        private const val BATCH_SIZE = 100
        private val syncMutex = Mutex()

        private val client = OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .writeTimeout(30, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .build()
    }

    override suspend fun doWork(): Result {
        // Prevent concurrent execution between periodic and immediate workers
        if (!syncMutex.tryLock()) {
            Log.d(TAG, "Sync already in progress; skipping overlapping run.")
            return Result.success()
        }

        try {
            val upsertUrl = BuildConfig.SUPABASE_URL.toHttpUrlOrNull()
                ?.newBuilder()
                ?.setQueryParameter("on_conflict", "device_id,timestamp")
                ?.build()

            if (upsertUrl == null) {
                Log.e(TAG, "Invalid SUPABASE_URL in BuildConfig.")
                return Result.failure()
            }

            val supabaseKey = BuildConfig.SUPABASE_KEY
            val dao = AppDatabase.getDatabase(applicationContext).roadEventDao()
            val mediaType = "application/json; charset=utf-8".toMediaType()
            var totalUploaded = 0

            while (true) {
                val batch = dao.getPendingEventsBatch(BATCH_SIZE)
                if (batch.isEmpty()) break

                val invalidIds = mutableListOf<Long>()
                val validEvents = mutableListOf<RoadEvent>()
                val seenKeys = HashSet<Pair<String, Long>>(batch.size)
                val jsonArray = JSONArray()

                for (event in batch) {
                    val snapshotObj = parseSnapshotOrNull(event.rawSensorSnapshot)
                    val isValid = event.riClass in 0..3 &&
                            event.h3HexagonId != "INVALID_H3" &&
                            event.h3HexagonId.length == 15 &&
                            event.zMean.isFinite() &&
                            event.zVariance.isFinite() &&
                            event.gpsAccuracyM.isFinite() &&
                            snapshotObj != null

                    if (!isValid) {
                        invalidIds.add(event.id)
                        continue
                    }

                    validEvents.add(event)

                    // Deduplicate within the same HTTP payload
                    if (seenKeys.add(event.deviceId to event.timestamp)) {
                        val item = JSONObject().apply {
                            put("device_id", event.deviceId)
                            put("device_alias", event.deviceAlias)
                            put("timestamp", event.timestamp)
                            put("h3_hexagon_id", event.h3HexagonId)
                            put("speed_kmh", event.speedKmh)
                            put("ri_class", event.riClass)
                            put("z_mean", event.zMean)
                            put("z_variance", event.zVariance)
                            put("raw_sensor_snapshot", snapshotObj)
                            put("gps_accuracy_m", event.gpsAccuracyM)
                        }
                        jsonArray.put(item)
                    }
                }

                if (invalidIds.isNotEmpty()) {
                    dao.deleteEventsByIds(invalidIds)
                    Log.w(TAG, "Purged ${invalidIds.size} invalid/sentinel local rows.")
                }

                if (jsonArray.length() == 0) continue

                val request = Request.Builder()
                    .url(upsertUrl)
                    .post(jsonArray.toString().toRequestBody(mediaType))
                    .addHeader("apikey", supabaseKey)
                    .addHeader("Authorization", "Bearer $supabaseKey")
                    .addHeader("Content-Type", "application/json")
                    .addHeader("Prefer", "resolution=ignore-duplicates,return=minimal")
                    .build()

                try {
                    client.newCall(request).execute().use { response ->
                        if (response.isSuccessful) {
                            dao.markEventsSynced(validEvents.map { it.id })
                            totalUploaded += jsonArray.length()
                        } else {
                            val errBody = response.body?.string()
                            Log.e(
                                TAG,
                                "Supabase rejected batch (${response.code}): $errBody"
                            )
                            return Result.retry()
                        }
                    }
                } catch (e: IOException) {
                    Log.e(TAG, "Network failure after uploading $totalUploaded events", e)
                    return Result.retry()
                }
            }

            if (totalUploaded > 0) {
                Log.d(TAG, "Successfully synced $totalUploaded events to Supabase.")
            }
            return Result.success()
        } finally {
            syncMutex.unlock()
        }
    }

    private fun parseSnapshotOrNull(raw: String): JSONObject? {
        return try {
            JSONObject(raw)
        } catch (_: JSONException) {
            null
        }
    }
}