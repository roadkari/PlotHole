# PlotHole Android Architecture

PlotHole is an edge-AI road surface monitoring app (`com.app.plothole`, `minSdk 30`,
`compileSdk/targetSdk 37`, `arm64-v8a`). It collects high-frequency linear acceleration and GPS
telemetry in a Foreground Service, runs on-device ONNX Runtime classification in C++, bins
detections into Uber H3 Resolution 14 cells, buffers events locally in Room, and syncs batches to
Supabase.

## System Dataflow

```text
[TYPE_LINEAR_ACCELERATION @ SENSOR_DELAY_FASTEST (~200 Hz)]
        │  (X, Y, Z in m/s², gravity removed)
        ▼
[TelemetryService (Kotlin)] ──► Triple FloatArray(50) buffers (~250 ms / ~4 Hz window)
        │                               │
        │ Z-axis FloatArray(50)         │ Full X/Y/Z buffers + zMean + zVariance
        ▼                               │ + kotlinx.serialization JSON snapshot
[JNI: AiEngine -> libplothole.so (C++17)]
  ├─ Feature Extraction: norm_rms, norm_variance, entropy -> Tensor [1, 3]
  ├─ ONNX Runtime (CPU, 1 thread): PaveNet_Edge_Model.onnx -> ArgMax (ri_class 0..3)
  └─ Uber H3 v4.5.0 (C): latLngToCell(cachedLat, cachedLng, res=14) -> h3_hexagon_id
        │
        ▼
[Room SQLite: plothole_database (v4)] ──► road_events (syncStatus = 0 PENDING)
        │                                       ▲
        │ StateFlow (TelemetryViewModel)        │ Read/Update syncStatus = 1
        ▼                                       ▼
[Jetpack Compose UI]                  [WorkManager: SyncWorker (OkHttp)]
  ├─ DashboardRoute                             │ POST JSON batch (PostgREST)
  ├─ InspectorRoute                             ▼
  └─ SettingsRoute                    [Supabase: public.road_events]


---

```python
import os, zipfile

print("CWD files:", os.listdir("."))
if os.path.exists("main.zip"):
    with zipfile.ZipFile("main.zip", "r") as z:
        targets = [
            "java/com/app/plothole/service/TelemetryService.kt",
            "java/com/app/plothole/service/TelemetryState.kt",
            "java/com/app/plothole/sync/SyncWorker.kt",
            "java/com/app/plothole/engine/AiEngine.kt",
            "java/com/app/plothole/data/AppDatabase.kt",
            "java/com/app/plothole/data/RoadEvent.kt",
            "java/com/app/plothole/data/RoadEventDao.kt",
            "java/com/app/plothole/utils/DeviceConfig.kt",
            "java/com/app/plothole/utils/OtaUpdater.kt",
            "java/com/app/plothole/ui/TelemetryViewModel.kt",
            "java/com/app/plothole/ui/TelemetryUiState.kt",
            "cpp/native-lib.cpp",
            "cpp/CMakeLists.txt",
            "AndroidManifest.xml",
        ]
        for t in targets:
            if t in z.namelist():
                print(f"\n================ {t} ================")
                print(z.read(t).decode("utf-8", errors="replace"))
            else:
                print(f"MISSING: {t}")


```

```text
CWD files: ['input_file_3.png', 'main.zip', 'screen-20260916-204717.mp4', 'MainActivity.kt', 'TelemetryUiState.kt', 'RoadEventDao.kt', 'RoadEvent.kt', 'build.gradle.kts', 'libs.versions.toml', 'input_file_2.png', 'input_file_1.png', 'input_file_0.png']

================ java/com/app/plothole/service/TelemetryService.kt ================
package com.app.plothole.service

import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.IBinder
import android.os.Looper
import androidx.core.app.NotificationCompat
import com.app.plothole.DeviceConfig
import com.app.plothole.MainActivity
import com.app.plothole.R
import com.app.plothole.data.AppDatabase
import com.app.plothole.data.RoadEvent
import com.app.plothole.engine.AiEngine
import com.google.android.gms.location.FusedLocationProviderClient
import com.google.android.gms.location.LocationCallback
import com.google.android.gms.location.LocationRequest
import com.google.android.gms.location.LocationResult
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

class TelemetryService : Service(), SensorEventListener {

    private val serviceScope = CoroutineScope(Dispatchers.IO + SupervisorJob())
    private lateinit var database: AppDatabase
    
    private lateinit var sensorManager: SensorManager
    private var linearAccelSensor: Sensor? = null
    private lateinit var fusedLocationClient: FusedLocationProviderClient

    private var isModelReady = false
    private val zBuffer = FloatArray(50)
    private var bufferIndex = 0

    private var currentLat = 0.0
    private var currentLng = 0.0

    private val CHANNEL_ID = "TelemetryChannel"

    private lateinit var deviceId: String

    private lateinit var deviceAlias: String

    override fun onCreate() {
        super.onCreate()
        database = AppDatabase.getDatabase(this)
        isModelReady = AiEngine.initModel(assets)

        sensorManager = getSystemService(SENSOR_SERVICE) as SensorManager
        linearAccelSensor = sensorManager.getDefaultSensor(Sensor.TYPE_LINEAR_ACCELERATION)
        fusedLocationClient = LocationServices.getFusedLocationProviderClient(this)
        deviceId = DeviceConfig.getDeviceId(this)
        deviceAlias = DeviceConfig.getDeviceAlias(this)
        
        createNotificationChannel()
    }

    @SuppressLint("MissingPermission")
    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == "STOP_SERVICE") {
            stopSelf()
            return START_NOT_STICKY
        }

        // Start Foreground Notification
        val notification = createNotification()
        startForeground(1, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION)

        // Bind Hardware
        TelemetryState.isTracking.value = true
        val locationRequest = LocationRequest.Builder(Priority.PRIORITY_HIGH_ACCURACY, 1000).build()
        fusedLocationClient.requestLocationUpdates(locationRequest, locationCallback, Looper.getMainLooper())
        linearAccelSensor?.let {
            sensorManager.registerListener(this, it, SensorManager.SENSOR_DELAY_FASTEST)
        }

        return START_STICKY
    }

    private val locationCallback = object : LocationCallback() {
        override fun onLocationResult(locationResult: LocationResult) {
            for (location in locationResult.locations) {
                currentLat = location.latitude
                currentLng = location.longitude
                
                if (currentLat != 0.0 && currentLng != 0.0) {
                    TelemetryState.hasGpsLock.value = true
                }
                if (location.hasSpeed()) {
                    TelemetryState.speedKmh.value = location.speed * 3.6f
                }
            }
        }
    }

    override fun onSensorChanged(event: SensorEvent?) {
        if (!isModelReady || !TelemetryState.hasGpsLock.value || event == null) return

        if (event.sensor.type == Sensor.TYPE_LINEAR_ACCELERATION) {

            TelemetryState.accelX.value = event.values[0]
            TelemetryState.accelY.value = event.values[1]
            TelemetryState.accelZ.value = event.values[2]

            zBuffer[bufferIndex] = event.values[2]
            bufferIndex++

            if (bufferIndex == 50) {
                val speed = TelemetryState.speedKmh.value
                val predictedClass = AiEngine.predict(zBuffer, speed)

                TelemetryState.riClass.value = predictedClass
                val h3HexId = AiEngine.getH3Hexagon(currentLat, currentLng, 14)
                saveEventToDatabase(predictedClass, speed, h3HexId)
                bufferIndex = 0
            }
        }
    }

    private fun saveEventToDatabase(riClass: Int, speed: Float, hexId: String) {
        serviceScope.launch {
            val event = RoadEvent(
                timestamp = System.currentTimeMillis(),
                h3HexagonId = hexId,
                speedKmh = speed,
                riClass = riClass,
                syncStatus = 0,
                deviceId = deviceId,
                deviceAlias = deviceAlias
            )
            database.roadEventDao().insertEvent(event)
        }
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {}

    override fun onDestroy() {
        super.onDestroy()
        TelemetryState.isTracking.value = false
        TelemetryState.hasGpsLock.value = false
        TelemetryState.speedKmh.value = 0.0f
        
        fusedLocationClient.removeLocationUpdates(locationCallback)
        sensorManager.unregisterListener(this)
        serviceScope.cancel()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun createNotificationChannel() {
        val channel = NotificationChannel(
            CHANNEL_ID, "Telemetry Service", NotificationManager.IMPORTANCE_LOW
        ).apply { description = "Keeps the road monitoring engine alive" }
        val manager = getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(channel)
    }

    private fun createNotification(): Notification {
        // 1. Intent to open MainActivity when the notification body is clicked
        val openAppIntent = Intent(this, MainActivity::class.java).apply {
            // Ensures clicking the notification resumes the app instead of launching a new duplicate instance
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val openAppPendingIntent = PendingIntent.getActivity(
            this,
            0,
            openAppIntent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        // 2. Intent for the "Stop Tracking" action button
        val stopIntent = Intent(this, TelemetryService::class.java).apply {
            action = "STOP_SERVICE"
        }
        val stopPendingIntent = PendingIntent.getService(
            this,
            1, // Must be different from the request code above
            stopIntent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_CANCEL_CURRENT
        )

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle("PlotHole Telemetry")
            .setContentText("Actively monitoring road states...")
            .setSmallIcon(R.drawable.plothole_monochrome) // Using your new XML icon
            .setContentIntent(openAppPendingIntent)       // Binds the click-to-open intent
            .addAction(
                0, // You can pass 0 for no icon next to the button text, or use a drawable
                "Stop Tracking",
                stopPendingIntent
            ) // Adds the Stop button
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC) // Ensures it shows fully on the lock screen
            .setPriority(NotificationCompat.PRIORITY_LOW) // Keeps it silent but visible
            .setOngoing(true)
            .build()
    }
}

================ java/com/app/plothole/service/TelemetryState.kt ================
package com.app.plothole.service

import kotlinx.coroutines.flow.MutableStateFlow

object TelemetryState {
    val isTracking = MutableStateFlow(false)
    val hasGpsLock = MutableStateFlow(false)
    val speedKmh = MutableStateFlow(0.0f)
    val riClass = MutableStateFlow(0)

    val accelX = MutableStateFlow(0.0f)
    val accelY = MutableStateFlow(0.0f)
    val accelZ = MutableStateFlow(0.0f)
}

================ java/com/app/plothole/sync/SyncWorker.kt ================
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
        val jsonArray = JSONArray()
        for (event in pendingEvents) {
            val item = JSONObject().apply {
                put("device_id", event.deviceId)
                put("device_alias", event.deviceAlias)
                put("timestamp", event.timestamp)
                put("h3_hexagon_id", event.h3HexagonId)
                put("speed_kmh", event.speedKmh)
                put("ri_class", event.riClass)
                // Note: We don't send the local Room 'id'. Supabase will generate its own.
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

================ java/com/app/plothole/engine/AiEngine.kt ================
package com.app.plothole.engine

import android.content.res.AssetManager

object AiEngine {
    init {
        System.loadLibrary("plothole")
    }

    external fun initModel(assetManager: AssetManager): Boolean
    external fun predict(features: FloatArray, speedKmh: Float): Int
    external fun getH3Hexagon(lat: Double, lng: Double, res: Int): String
}

================ java/com/app/plothole/data/AppDatabase.kt ================
package com.app.plothole.data

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

@Database(entities = [RoadEvent::class], version = 3, exportSchema = false)
abstract class AppDatabase : RoomDatabase() {

    abstract fun roadEventDao(): RoadEventDao

    companion object {
        @Volatile
        private var INSTANCE: AppDatabase? = null

        fun getDatabase(context: Context): AppDatabase {
            return INSTANCE ?: synchronized(this) {
                val instance = Room.databaseBuilder(
                    context.applicationContext,
                    AppDatabase::class.java,
                    "plothole_database"
                ).fallbackToDestructiveMigration(true)
                    .build()
                INSTANCE = instance
                instance
            }
        }
    }
}

================ java/com/app/plothole/data/RoadEvent.kt ================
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

================ java/com/app/plothole/data/RoadEventDao.kt ================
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

================ java/com/app/plothole/utils/DeviceConfig.kt ================
package com.app.plothole

import android.content.Context
import android.os.Build
import androidx.core.content.edit
import java.util.UUID

object DeviceConfig {
    fun getDeviceId(context: Context): String {
        val prefs = context.getSharedPreferences("plothole_prefs", Context.MODE_PRIVATE)
        var id = prefs.getString("device_id", null)

        if (id == null) {
            id = UUID.randomUUID().toString()
            prefs.edit { putString("device_id", id) }
        }
        return id
    }

    // --- NEW: Human-readable Alias ---
    fun getDeviceAlias(context: Context): String {
        val prefs = context.getSharedPreferences("plothole_prefs", Context.MODE_PRIVATE)
        var alias = prefs.getString("device_alias", null)

        if (alias == null) {
            val uuid = getDeviceId(context) // Ensure UUID exists
            val shortId = uuid.take(4).uppercase() // Grab first 4 chars

            // e.g., "Motorola edge 50 neo (A4F2)"
            val manufacturer = Build.MANUFACTURER
            val model = Build.MODEL

            alias = if (model.lowercase().startsWith(manufacturer.lowercase())) {
                "$model ($shortId)"
            } else {
                "$manufacturer $model ($shortId)"
            }

            prefs.edit { putString("device_alias", alias) }
        }
        return alias
    }

    fun setDeviceAlias(context: Context, newAlias: String) {
        val prefs = context.getSharedPreferences("plothole_prefs", Context.MODE_PRIVATE)
        prefs.edit { putString("device_alias", newAlias) }
    }
}

================ java/com/app/plothole/utils/OtaUpdater.kt ================
package com.app.plothole.utils

import android.app.DownloadManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.Uri
import android.os.Environment
import android.provider.Settings
import androidx.core.content.FileProvider
import androidx.core.net.toUri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.io.File

class OtaUpdater(private val context: Context) {

    fun downloadAndInstall(apkUrl: String, version: String) {
        if (!context.packageManager.canRequestPackageInstalls()) {
            val settingsIntent = Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES).apply {
                data = "package:${context.packageName}".toUri()
                flags = Intent.FLAG_ACTIVITY_NEW_TASK
            }
            context.startActivity(settingsIntent)
            return // Stop here until the user grants permission
        }

        // 2. Prepare destination path
        val fileName = "plothole-update-$version.apk"
        val destination =
            File(context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS), fileName)

        if (destination.exists()) destination.delete()

        // 3. Queue the background download
        val request = DownloadManager.Request(apkUrl.toUri())
            .setTitle("PlotHole OTA Update")
            .setDescription("Downloading version $version...")
            .setDestinationUri(Uri.fromFile(destination))
            .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)

        val manager = context.getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager
        val downloadId = manager.enqueue(request)

        // 4. Listen for completion and launch installation prompt
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                if (intent.getLongExtra(DownloadManager.EXTRA_DOWNLOAD_ID, -1) == downloadId) {
                    context.unregisterReceiver(this)
                    installApk(destination)
                }
            }
        }

        context.registerReceiver(
            receiver,
            IntentFilter(DownloadManager.ACTION_DOWNLOAD_COMPLETE),
            Context.RECEIVER_EXPORTED
        )
    }

    private fun installApk(file: File) {
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.provider", file)
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "application/vnd.android.package-archive")
            flags = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK
        }
        context.startActivity(intent)
    }

    suspend fun checkForLatestRelease(
        githubOwner: String,
        repoName: String
    ): Pair<String, String>? {
        return withContext(Dispatchers.IO) {
            val client = OkHttpClient()
            val request = Request.Builder()
                .url("https://api.github.com/repos/$githubOwner/$repoName/releases/latest")
                .addHeader("Accept", "application/vnd.github.v3+json")
                .build()

            try {
                val response = client.newCall(request).execute()
                if (response.isSuccessful) {
                    val responseBody = response.body?.string() ?: return@withContext null
                    val json = JSONObject(responseBody)

                    val latestVersionTag = json.getString("tag_name")

                    // Grab the download URL of the attached APK
                    val assets = json.getJSONArray("assets")
                    if (assets.length() > 0) {
                        val apkDownloadUrl =
                            assets.getJSONObject(0).getString("browser_download_url")
                        return@withContext Pair(latestVersionTag, apkDownloadUrl)
                    }
                }
            } catch (e: Exception) {
                e.printStackTrace()
            }
            return@withContext null
        }
    }
}

================ java/com/app/plothole/ui/TelemetryViewModel.kt ================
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
        _deviceAlias // Bind the new alias flow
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
            deviceAlias = values[10] as String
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
}

================ java/com/app/plothole/ui/TelemetryUiState.kt ================
package com.app.plothole.ui

import com.app.plothole.data.RoadEvent

data class TelemetryUiState(
    val isTracking: Boolean = false,
    val hasGpsLock: Boolean = false,
    val speed: Float = 0f,
    val riClass: Int = 0,
    val pendingSyncs: Int = 0,
    val totalEventsCount: Int = 0,
    val recentEvents: List<RoadEvent> = emptyList(),
    val accelX: Float = 0f,
    val accelY: Float = 0f,
    val accelZ: Float = 0f,
    val deviceAlias: String = ""
)

================ cpp/native-lib.cpp ================
#include "h3api.h"
#include <jni.h>
#include <string>
#include <vector>
#include <algorithm>
#include <memory>
#include <cmath>
#include <numeric>
#include <android/asset_manager.h>
#include <android/asset_manager_jni.h>
#include <android/log.h>
#include "onnxruntime_cxx_api.h"

#ifndef M_PI
#define M_PI 3.14159265358979323846
#endif

#define LOG_TAG "PlotHole_Edge"
#define LOGE(...) __android_log_print(ANDROID_LOG_ERROR, LOG_TAG, __VA_ARGS__)

std::unique_ptr<Ort::Env> g_ortEnv;
std::unique_ptr<Ort::Session> g_session;

// --- Signal Processing Helpers ---

float calculateMean(const std::vector<float>& data) {
    float sum = std::accumulate(data.begin(), data.end(), 0.0f);
    return sum / static_cast<float>(data.size());
}

float calculateVariance(const std::vector<float>& data, float mean) {
    float var_sum = 0.0f;
    for (float x : data) var_sum += (x - mean) * (x - mean);
    return var_sum / static_cast<float>(data.size());
}

float calculateRMS(const std::vector<float>& data) {
    float sq_sum = 0.0f;
    for (float x : data) sq_sum += x * x;
    return std::sqrt(sq_sum / static_cast<float>(data.size()));
}

float calculateEntropy(const std::vector<float>& data) {
    float energy_sum = 0.0f;
    for (float x : data) energy_sum += x * x;
    if (energy_sum == 0.0f) return 0.0f;

    float entropy = 0.0f;
    for (float x : data) {
        float p = (x * x) / energy_sum;
        if (p > 0) entropy -= p * std::log(p);
    }
    return entropy;
}

// --- JNI Bridge ---

extern "C" JNIEXPORT jboolean JNICALL
Java_com_app_plothole_engine_AiEngine_initModel(JNIEnv* env, jobject /* this */, jobject assetManager) {
    if (g_session) return JNI_TRUE;

    AAssetManager* mgr = AAssetManager_fromJava(env, assetManager);
    AAsset* asset = AAssetManager_open(mgr, "PaveNet_Edge_Model.onnx", AASSET_MODE_BUFFER);
    if (!asset) return JNI_FALSE;

    off_t length = AAsset_getLength(asset);
    std::vector<char> modelData(length);
    AAsset_read(asset, modelData.data(), length);
    AAsset_close(asset);

    try {
        g_ortEnv = std::make_unique<Ort::Env>(ORT_LOGGING_LEVEL_WARNING, "PlotHole_Env");
        Ort::SessionOptions sessionOptions;
        sessionOptions.SetIntraOpNumThreads(1);
        sessionOptions.SetGraphOptimizationLevel(GraphOptimizationLevel::ORT_ENABLE_ALL);

        g_session = std::make_unique<Ort::Session>(*g_ortEnv, modelData.data(), length, sessionOptions);
        return JNI_TRUE;
    } catch (const Ort::Exception& e) {
        LOGE("ONNX Exception: %s", e.what());
        return JNI_FALSE;
    }
}

extern "C" JNIEXPORT jint JNICALL
Java_com_app_plothole_engine_AiEngine_predict(JNIEnv* env, jobject /* this */, jfloatArray raw_vibration, jfloat current_speed_kmh) {
    if (!g_session) return -1;

    // 1. Get the 50 raw Z-axis samples from Kotlin
    jsize length = env->GetArrayLength(raw_vibration);
    if (length != 50) return -1;

    jfloat* raw_ptr = env->GetFloatArrayElements(raw_vibration, nullptr);
    std::vector<float> z_data(raw_ptr, raw_ptr + length);
    env->ReleaseFloatArrayElements(raw_vibration, raw_ptr, JNI_ABORT);

    // 2. Feature Extraction (Convert 50 raw samples into 3 statistical features)
    float mean = calculateMean(z_data);
    float norm_variance = calculateVariance(z_data, mean);
    float norm_rms = calculateRMS(z_data);
    float entropy = calculateEntropy(z_data);

    // 3. Package the 3 features into the tensor shape [1, 3]
    std::vector<float> input_values = {norm_rms, norm_variance, entropy};
    std::vector<int64_t> input_shape = {1, 3};

    Ort::MemoryInfo memory_info = Ort::MemoryInfo::CreateCpu(OrtArenaAllocator, OrtMemTypeDefault);
    Ort::Value input_tensor = Ort::Value::CreateTensor<float>(
            memory_info, input_values.data(), input_values.size(), input_shape.data(), input_shape.size());

    Ort::AllocatorWithDefaultOptions allocator;
    auto input_name_ptr = g_session->GetInputNameAllocated(0, allocator);
    auto output_name_ptr = g_session->GetOutputNameAllocated(0, allocator);
    const char* input_names[] = {input_name_ptr.get()};
    const char* output_names[] = {output_name_ptr.get()};

    try {
        // 4. Execute Inference
        std::vector<Ort::Value> output_tensors = g_session->Run(
                Ort::RunOptions{nullptr}, input_names, &input_tensor, 1, output_names, 1);

        // 5. ArgMax Prediction
        auto *output_arr = output_tensors[0].GetTensorMutableData<float>();
        int prediction = static_cast<int>(std::distance(output_arr, std::max_element(output_arr,
                                                                                     output_arr +
                                                                                     4)));

        return (jint)prediction;

    } catch (const Ort::Exception& e) {
        LOGE("ONNX Inference Exception: %s", e.what());
        return -1;
    }
}
extern "C" JNIEXPORT jstring JNICALL
Java_com_app_plothole_engine_AiEngine_getH3Hexagon(JNIEnv *env, jobject /* this */, jdouble lat,
                                                jdouble lng, jint res) {
    LatLng ll;
    ll.lat = lat * (M_PI / 180.0);
    ll.lng = lng * (M_PI / 180.0);

    H3Index index;
    H3Error err = latLngToCell(&ll, res, &index);
    if (err != E_SUCCESS) return env->NewStringUTF("INVALID_H3");

    char hexStr[17];
    H3Error strErr = h3ToString(index, hexStr, sizeof(hexStr));
    if (strErr != E_SUCCESS) return env->NewStringUTF("INVALID_H3");

    return env->NewStringUTF(hexStr);
}

================ cpp/CMakeLists.txt ================
cmake_minimum_required(VERSION 3.22.1)
project("plothole")

# --- 1. ONNX RUNTIME CONFIG ---
add_library(onnxruntime SHARED IMPORTED)
set_target_properties(onnxruntime PROPERTIES
        IMPORTED_LOCATION ${ONNX_DIR}/jni/${ANDROID_ABI}/libonnxruntime.so
)
# This includes your ONNX C++ headers
include_directories(${CMAKE_CURRENT_SOURCE_DIR}/include)

# --- 2. UBER H3 CONFIG (v4.5.0) ---
# Automatically find all the C source files inside the H3 lib folder
file(GLOB_RECURSE H3_SOURCES "h3lib/lib/*.c")

# H3 uses a template file (h3api.h.in). We use CMake to generate the final h3api.h header.
set(H3_VERSION_MAJOR 4)
set(H3_VERSION_MINOR 5)
set(H3_VERSION_PATCH 0)
configure_file(h3lib/include/h3api.h.in ${CMAKE_CURRENT_SOURCE_DIR}/h3lib/include/h3api.h @ONLY)

# --- 3. BUILD THE PLOTHOLE NATIVE ENGINE ---
# Combine your C++ logic and all the Uber H3 C logic into a single library
add_library(plothole SHARED
        native-lib.cpp
        ${H3_SOURCES}
)

# Tell the compiler where to find the newly generated H3 header and the original H3 headers
target_include_directories(plothole PRIVATE
        ${CMAKE_CURRENT_BINARY_DIR}
        h3lib/include
)

# Link the standard Android libraries, the C Math library (m), and ONNX
target_link_libraries(plothole
        android
        log
        m
        onnxruntime
)

================ AndroidManifest.xml ================
<?xml version="1.0" encoding="utf-8"?>
<manifest xmlns:tools="http://schemas.android.com/tools"
    xmlns:android="http://schemas.android.com/apk/res/android">

    <uses-permission android:name="android.permission.ACCESS_COARSE_LOCATION" />
    <uses-permission android:name="android.permission.ACCESS_FINE_LOCATION" />

    <uses-permission
        android:name="android.permission.FOREGROUND_SERVICE"
        tools:ignore="ForegroundServicesPolicy" />
    <uses-permission android:name="android.permission.FOREGROUND_SERVICE_LOCATION" />
    <uses-permission android:name="android.permission.POST_NOTIFICATIONS" />

    <uses-permission android:name="android.permission.INTERNET" />

    <uses-permission
        android:name="android.permission.REQUEST_INSTALL_PACKAGES"
        tools:ignore="RequestInstallPackagesPolicy" />

    <application
        android:allowBackup="true"
        android:dataExtractionRules="@xml/data_extraction_rules"
        android:fullBackupContent="@xml/backup_rules"
        android:icon="@mipmap/ic_launcher"
        android:label="@string/app_name"
        android:roundIcon="@mipmap/ic_launcher_round"
        android:supportsRtl="true"
        android:theme="@style/Theme.PlotHole"
        android:enableOnBackInvokedCallback="false"
        tools:targetApi="33">
        <activity
            android:launchMode="singleTop"
            android:name=".MainActivity"
            android:exported="true">
            <intent-filter>
                <action android:name="android.intent.action.MAIN" />

                <category android:name="android.intent.category.LAUNCHER" />
            </intent-filter>
        </activity>
        <service
            android:name=".service.TelemetryService"
            android:exported="false"
            android:foregroundServiceType="location" />

        <provider
            android:name="androidx.core.content.FileProvider"
            android:authorities="${applicationId}.provider"
            android:exported="false"
            android:grantUriPermissions="true">
            <meta-data
                android:name="android.support.FILE_PROVIDER_PATHS"
                android:resource="@xml/provider_paths" />
        </provider>
    </application>

</manifest>


```

```python
import zipfile
with zipfile.ZipFile("main.zip", "r") as z:
    for t in [
        "java/com/app/plothole/MainActivity.kt",
        "java/com/app/plothole/ui/screens/SettingsScreen.kt",
        "keepRules/rules.keep",
    ]:
        print(f"\n================ {t} ================")
        print(z.read(t).decode("utf-8", errors="replace"))


```

```text

================ java/com/app/plothole/MainActivity.kt ================
package com.app.plothole

import android.Manifest
import android.annotation.SuppressLint
import android.content.Intent
import android.content.IntentSender
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.os.Looper
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.animation.AnimatedContentTransitionScope
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import com.app.plothole.service.TelemetryService
import com.app.plothole.service.TelemetryState
import com.app.plothole.sync.SyncWorker
import com.app.plothole.ui.TelemetryViewModel
import com.app.plothole.ui.icons.Database
import com.app.plothole.ui.icons.PlotHoleIcons
import com.app.plothole.ui.icons.Settings
import com.app.plothole.ui.icons.Speed
import com.app.plothole.ui.icons.Sync
import com.app.plothole.ui.navigation.DashboardRoute
import com.app.plothole.ui.navigation.InspectorRoute
import com.app.plothole.ui.navigation.SettingsRoute
import com.app.plothole.ui.screens.SettingsScreen
import com.app.plothole.ui.screens.TelemetryInspector
import com.app.plothole.ui.theme.PlotHoleTheme
import com.app.plothole.ui.theme.RoadModerate
import com.app.plothole.ui.theme.RoadRough
import com.app.plothole.ui.theme.RoadSevere
import com.app.plothole.ui.theme.RoadSmooth
import com.app.plothole.ui.theme.TextSecondary
import com.app.plothole.utils.OtaUpdater
import com.google.android.gms.common.api.ResolvableApiException
import com.google.android.gms.location.LocationCallback
import com.google.android.gms.location.LocationRequest
import com.google.android.gms.location.LocationResult
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.LocationSettingsRequest
import com.google.android.gms.location.Priority
import java.util.concurrent.TimeUnit

class MainActivity : ComponentActivity() {

    private val viewModel: TelemetryViewModel by viewModels()
    private lateinit var otaUpdater: OtaUpdater

    private lateinit var standbyLocationCallback: LocationCallback

    private val requestPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { permissions ->
        if (permissions[Manifest.permission.ACCESS_FINE_LOCATION] == true) {
            checkDeviceLocationSettingsAndStart()
        } else {
            Toast.makeText(this, "Location permission is required.", Toast.LENGTH_SHORT).show()
        }
    }

    private val resolutionLauncher = registerForActivityResult(
        ActivityResultContracts.StartIntentSenderForResult()
    ) { result ->
        if (result.resultCode == RESULT_OK) {
            startTelemetryService()
        } else {
            Toast.makeText(this, "GPS must be enabled for tracking.", Toast.LENGTH_SHORT).show()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        otaUpdater = OtaUpdater(this)
        scheduleDeltaSync()

        val currentVersion = BuildConfig.VERSION_NAME

        standbyLocationCallback = object : LocationCallback() {
            override fun onLocationResult(locationResult: LocationResult) {
                if (!TelemetryState.isTracking.value) { // Only update if service isn't active
                    for (location in locationResult.locations) {
                        if (location.latitude != 0.0 && location.longitude != 0.0) {
                            TelemetryState.hasGpsLock.value = true
                        }
                    }
                }
            }
        }

        setContent {
            PlotHoleTheme {
                val navController = rememberNavController()
                val uiState by viewModel.uiState.collectAsState()

                NavHost(
                    navController = navController,
                    startDestination = DashboardRoute,
                    enterTransition = {
                        slideIntoContainer(
                            towards = AnimatedContentTransitionScope.SlideDirection.Start,
                            animationSpec = spring(
                                dampingRatio = Spring.DampingRatioNoBouncy,
                                stiffness = Spring.StiffnessMedium
                            )
                        )
                    },
                    exitTransition = {
                        slideOutOfContainer(
                            towards = AnimatedContentTransitionScope.SlideDirection.Start,
                            animationSpec = spring(
                                dampingRatio = Spring.DampingRatioNoBouncy,
                                stiffness = Spring.StiffnessMedium
                            )
                        )
                    },
                    popEnterTransition = {
                        slideIntoContainer(
                            towards = AnimatedContentTransitionScope.SlideDirection.End,
                            animationSpec = spring(
                                dampingRatio = Spring.DampingRatioNoBouncy,
                                stiffness = Spring.StiffnessMedium
                            )
                        )
                    },
                    popExitTransition = {
                        slideOutOfContainer(
                            towards = AnimatedContentTransitionScope.SlideDirection.End,
                            animationSpec = spring(
                                dampingRatio = Spring.DampingRatioNoBouncy,
                                stiffness = Spring.StiffnessMedium
                            )
                        )
                    }
                ) {
                    composable<DashboardRoute> {
                        FleetDashboard(
                            isTracking = uiState.isTracking,
                            hasGpsLock = uiState.hasGpsLock,
                            speed = uiState.speed,
                            riClass = uiState.riClass,
                            pendingSyncs = uiState.pendingSyncs,
                            onToggleTracking = {
                                val willTrack = !uiState.isTracking
                                if (willTrack) checkPermissionsAndStart() else stopTelemetryService()
                                viewModel.setTrackingStatus(willTrack)
                            },
                            onOpenInspector = { navController.navigate(InspectorRoute) },
                            onOpenSettings = { navController.navigate(SettingsRoute) }
                        )
                    }

                    composable<InspectorRoute> {
                        TelemetryInspector(
                            totalEventsCount = uiState.totalEventsCount,
                            pendingSyncs = uiState.pendingSyncs,
                            events = uiState.recentEvents,
                            onClose = { navController.popBackStack() }
                        )
                    }

                    composable<SettingsRoute> {
                        SettingsScreen(
                            currentVersion = currentVersion,
                            otaUpdater = otaUpdater,
                            uiState = uiState,
                            dbSize = viewModel.getDatabaseSizeFormatted(),
                            onUpdateAlias = { newAlias -> viewModel.updateDeviceAlias(newAlias) },
                            onClearData = { viewModel.clearDatabase() },
                            onForceSync = { triggerImmediateSync() },
                            onClose = { navController.popBackStack() }
                        )
                    }
                }
            }
        }
    }

    @SuppressLint("MissingPermission")
    override fun onResume() {
        super.onResume()
        viewModel.startStandbySensors()

        // If permissions are already granted, start searching for GPS immediately on launch
        if (ContextCompat.checkSelfPermission(
                this,
                Manifest.permission.ACCESS_FINE_LOCATION
            ) == PackageManager.PERMISSION_GRANTED
        ) {
            val locationRequest =
                LocationRequest.Builder(Priority.PRIORITY_HIGH_ACCURACY, 2000).build()
            LocationServices.getFusedLocationProviderClient(this)
                .requestLocationUpdates(
                    locationRequest,
                    standbyLocationCallback,
                    Looper.getMainLooper()
                )
        }
    }

    override fun onPause() {
        super.onPause()
        viewModel.stopStandbySensors()
        LocationServices.getFusedLocationProviderClient(this)
            .removeLocationUpdates(standbyLocationCallback)
    }

    // --- PERMISSIONS & HARDWARE ROUTING ---

    private fun checkPermissionsAndStart() {
        val permissions = mutableListOf(
            Manifest.permission.ACCESS_FINE_LOCATION,
            Manifest.permission.ACCESS_COARSE_LOCATION
        )
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            permissions.add(Manifest.permission.POST_NOTIFICATIONS)
        }

        val allGranted = permissions.all {
            ContextCompat.checkSelfPermission(this, it) == PackageManager.PERMISSION_GRANTED
        }

        if (allGranted) {
            checkDeviceLocationSettingsAndStart()
        } else {
            requestPermissionLauncher.launch(permissions.toTypedArray())
        }
    }

    private fun checkDeviceLocationSettingsAndStart() {
        val locationRequest = LocationRequest.Builder(Priority.PRIORITY_HIGH_ACCURACY, 1000).build()
        val builder = LocationSettingsRequest.Builder().addLocationRequest(locationRequest)
        val client = LocationServices.getSettingsClient(this)

        client.checkLocationSettings(builder.build())
            .addOnSuccessListener { startTelemetryService() }
            .addOnFailureListener { exception ->
                if (exception is ResolvableApiException) {
                    try {
                        val intentSenderRequest =
                            IntentSenderRequest.Builder(exception.resolution).build()
                        resolutionLauncher.launch(intentSenderRequest)
                    } catch (_: IntentSender.SendIntentException) {
                    }
                }
            }
    }

    // --- FOREGROUND SERVICE CONTROLLERS ---

    private fun startTelemetryService() {
        val intent = Intent(this, TelemetryService::class.java)
        startForegroundService(intent)
    }

    private fun stopTelemetryService() {
        val intent = Intent(this, TelemetryService::class.java).apply {
            action = "STOP_SERVICE"
        }
        startService(intent)
        triggerImmediateSync()
    }

    // --- WORKMANAGER DELTA SYNC ---

    private fun scheduleDeltaSync() {
        val constraints =
            Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()
        val periodicSyncRequest = PeriodicWorkRequestBuilder<SyncWorker>(15, TimeUnit.MINUTES)
            .setConstraints(constraints).build()
        WorkManager.getInstance(this).enqueueUniquePeriodicWork(
            "PlotHolePeriodicSync", ExistingPeriodicWorkPolicy.KEEP, periodicSyncRequest
        )
    }

    private fun triggerImmediateSync() {
        val constraints =
            Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()
        val oneTimeSyncRequest = OneTimeWorkRequestBuilder<SyncWorker>()
            .setConstraints(constraints).build()
        WorkManager.getInstance(this).enqueue(oneTimeSyncRequest)
    }
}

// --- COMPOSE UI ---

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FleetDashboard(
    isTracking: Boolean,
    hasGpsLock: Boolean,
    speed: Float,
    riClass: Int,
    pendingSyncs: Int,
    onToggleTracking: () -> Unit,
    onOpenInspector: () -> Unit,
    onOpenSettings: () -> Unit
) {
    val riColor = when (riClass) {
        0 -> RoadSmooth
        1 -> RoadModerate
        2 -> RoadRough
        3 -> RoadSevere
        else -> MaterialTheme.colorScheme.outline
    }

    val riText = when (riClass) {
        0 -> "SMOOTH"
        1 -> "MODERATE"
        2 -> "ROUGH"
        3 -> "SEVERE"
        else -> "UNKNOWN"
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = "PlotHole",
                        style = MaterialTheme.typography.displaySmall,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onBackground
                    )
                },
                actions = {
                    IconButton(onClick = onOpenInspector) {
                        // Using Database icon to match the Settings screen design language
                        Icon(
                            imageVector = PlotHoleIcons.Database,
                            contentDescription = "Local Logs",
                            tint = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.size(32.dp)
                        )
                    }
                    IconButton(onClick = onOpenSettings) {
                        Icon(
                            imageVector = PlotHoleIcons.Settings,
                            contentDescription = "Settings",
                            tint = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.size(32.dp)
                        )
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background
                )
            )
        },
        containerColor = MaterialTheme.colorScheme.background
    ) { paddingValues ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(paddingValues)
                .padding(horizontal = 24.dp, vertical = 16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            // --- Top Status Header ---
            Column(modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    StatusDot(active = hasGpsLock, isTracking = isTracking, label = "GPS")

                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = PlotHoleIcons.Sync,
                            contentDescription = null,
                            tint = if (pendingSyncs > 0) RoadModerate else TextSecondary,
                            modifier = Modifier.size(14.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = "$pendingSyncs Pending",
                            style = MaterialTheme.typography.labelMedium,
                            color = if (pendingSyncs > 0) RoadModerate else TextSecondary
                        )
                    }
                }
                Spacer(modifier = Modifier.height(16.dp))
            }

            // --- Center Content: Speed & Road State ---
            Column(
                modifier = Modifier.weight(1f),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center
            ) {
                // Speedometer
                Text(
                    text = "%.1f".format(speed),
                    style = MaterialTheme.typography.displayLarge,
                    color = MaterialTheme.colorScheme.onBackground
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = PlotHoleIcons.Speed,
                        contentDescription = null,
                        tint = TextSecondary,
                        modifier = Modifier.size(20.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("km/h", style = MaterialTheme.typography.titleLarge, color = TextSecondary)
                }

                Spacer(modifier = Modifier.height(48.dp))

                // Road State Panel (Flat architecture)
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(riColor.copy(alpha = 0.15f), RoundedCornerShape(16.dp))
                        .padding(vertical = 24.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(
                            text = "CURRENT ROAD STATE",
                            style = MaterialTheme.typography.labelMedium,
                            color = riColor.copy(alpha = 0.8f),
                            letterSpacing = 2.sp
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                        Text(
                            text = riText,
                            style = MaterialTheme.typography.headlineLarge,
                            color = riColor
                        )
                    }
                }
            }

            // --- Bottom Action (Anchored) ---
            Button(
                onClick = onToggleTracking,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(72.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = if (isTracking) RoadSevere else MaterialTheme.colorScheme.primary
                ),
                shape = RoundedCornerShape(16.dp)
            ) {
                Text(
                    text = when {
                        !isTracking -> "START TRACKING"
                        isTracking && !hasGpsLock -> "ACQUIRING GPS..."
                        else -> "STOP TRACKING"
                    },
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onPrimary
                )
            }
        }
    }
}

@Composable
fun StatusDot(active: Boolean, isTracking: Boolean, label: String) {
    val infiniteTransition = rememberInfiniteTransition()
    val alpha by infiniteTransition.animateFloat(
        initialValue = 1f,
        targetValue = if (isTracking && active) 0.2f else 1f, // Blinks if tracking & locked
        animationSpec = infiniteRepeatable(
            animation = tween(800),
            repeatMode = RepeatMode.Reverse
        )
    )

    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(
            modifier = Modifier
                .size(10.dp)
                .clip(CircleShape)
                .background((if (active) RoadSmooth else RoadModerate).copy(alpha = alpha))
        )
        Spacer(modifier = Modifier.width(6.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = if (active) MaterialTheme.colorScheme.onBackground else TextSecondary
        )
    }
}

================ java/com/app/plothole/ui/screens/SettingsScreen.kt ================
package com.app.plothole.ui.screens

import android.widget.Toast
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.app.plothole.ui.TelemetryUiState
import com.app.plothole.ui.icons.APKInstall
import com.app.plothole.ui.icons.ArrowBack
import com.app.plothole.ui.icons.CloudOff
import com.app.plothole.ui.icons.Database
import com.app.plothole.ui.icons.MobileSensorHigh
import com.app.plothole.ui.icons.PlotHoleIcons
import com.app.plothole.ui.icons.Profile
import com.app.plothole.ui.icons.Sync
import com.app.plothole.ui.theme.TextSecondary
import com.app.plothole.utils.OtaUpdater
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    currentVersion: String,
    otaUpdater: OtaUpdater,
    uiState: TelemetryUiState,
    dbSize: String,
    onUpdateAlias: (String) -> Unit,
    onClearData: () -> Unit,
    onForceSync: () -> Unit,
    onClose: () -> Unit
) {
    val context = LocalContext.current
    var updateAvailable by remember { mutableStateOf<Pair<String, String>?>(null) }
    var isCheckingUpdate by remember { mutableStateOf(false) }
    val coroutineScope = rememberCoroutineScope()
    var showAliasDialog by remember { mutableStateOf(false) }
    var showClearDialog by remember { mutableStateOf(false) }
    var tempAliasText by remember { mutableStateOf("") }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { /* Empty to allow the large custom header below */ },
                navigationIcon = {
                    IconButton(onClick = onClose) {
                        Icon(
                            imageVector = PlotHoleIcons.ArrowBack,
                            contentDescription = "Back",
                            tint = MaterialTheme.colorScheme.onSurface
                        )
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background
                )
            )
        },
        containerColor = MaterialTheme.colorScheme.background
    ) { paddingValues ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(paddingValues)
                .verticalScroll(rememberScrollState())
        ) {
            // Large Top Header
            Text(
                text = "Settings",
                style = MaterialTheme.typography.displayMedium,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onBackground,
                modifier = Modifier.padding(horizontal = 24.dp, vertical = 16.dp)
            )

            // --- SECTION: PROFILE ---
            SettingsItem(
                icon = PlotHoleIcons.Profile,
                headline = "Device Alias",
                supportingText = uiState.deviceAlias,
                onClick = {
                    tempAliasText = uiState.deviceAlias
                    showAliasDialog = true
                }
            )
            SettingsDivider()

            // --- SECTION: DIAGNOSTICS ---
            SettingsItem(
                icon = PlotHoleIcons.MobileSensorHigh,
                headline = "Hardware Diagnostics",
                supportingText = when {
                    uiState.isTracking && uiState.hasGpsLock -> "GPS Locked • Actively tracking road states"
                    !uiState.isTracking && uiState.hasGpsLock -> "GPS Locked • Tracking is OFF"
                    else -> "Searching for GPS..."
                },
                onClick = { }
            )
            // Flat inline metrics matching the indented style
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 76.dp, end = 24.dp, bottom = 20.dp),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                DiagnosticMetric("X-Axis", uiState.accelX)
                DiagnosticMetric("Y-Axis", uiState.accelY)
                DiagnosticMetric("Z-Axis", uiState.accelZ)
            }
            SettingsDivider()

            // --- SECTION: DATA & SYNC ---
            SettingsItem(
                icon = PlotHoleIcons.Database,
                headline = "Local Database",
                supportingText = "${uiState.totalEventsCount} logs • $dbSize occupied locally",
                onClick = { }
            )
            SettingsItem(
                icon = PlotHoleIcons.Sync,
                headline = "Force Sync Now",
                supportingText = "${uiState.pendingSyncs} logs pending upload",
                onClick = onForceSync
            )
            SettingsItem(
                icon = PlotHoleIcons.CloudOff,
                headline = "Wipe Local Data",
                supportingText = "Permanently delete unsynced device logs",
                onClick = { showClearDialog = true },
                isDestructive = true
            )
            SettingsDivider()

            // --- SECTION: UPDATES ---
            if (updateAvailable != null) {
                SettingsItem(
                    icon = PlotHoleIcons.APKInstall,
                    headline = "Update Available: ${updateAvailable!!.first}",
                    supportingText = "Tap to download and install",
                    onClick = {
                        otaUpdater.downloadAndInstall(
                            updateAvailable!!.second,
                            updateAvailable!!.first
                        )
                    }
                )
            } else {
                SettingsItem(
                    icon = PlotHoleIcons.APKInstall,
                    headline = "App Version",
                    supportingText = if (isCheckingUpdate) "Checking GitHub..." else "$currentVersion • Tap to check for updates",
                    onClick = {
                        if (!isCheckingUpdate) {
                            isCheckingUpdate = true
                            coroutineScope.launch {
                                val latest =
                                    otaUpdater.checkForLatestRelease("anuyashkoli", "PlotHole")
                                if (latest != null && latest.first != "v$currentVersion") {
                                    updateAvailable = latest
                                } else {
                                    // Trigger Toast if up to date
                                    Toast.makeText(
                                        context,
                                        "App is already up-to-date.",
                                        Toast.LENGTH_SHORT
                                    ).show()
                                }
                                isCheckingUpdate = false
                            }
                        }
                    }
                )
            }
        }
    }

    // --- DIALOGS (Remain Unchanged) ---
    if (showAliasDialog) {
        AlertDialog(
            onDismissRequest = { showAliasDialog = false },
            title = { Text("Rename Device") },
            text = {
                OutlinedTextField(
                    value = tempAliasText,
                    onValueChange = { tempAliasText = it },
                    label = { Text("Device Alias") },
                    singleLine = true
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        val cleanedAlias = tempAliasText.trimEnd() // Removes trailing whitespace
                        if (cleanedAlias.isNotBlank()) {
                            onUpdateAlias(cleanedAlias)
                            showAliasDialog = false
                        }
                    },
                    // Disables the button dynamically if the text is empty or just spaces
                    enabled = tempAliasText.isNotBlank()
                ) {
                    Text("SAVE")
                }
            },
            dismissButton = {
                TextButton(onClick = { showAliasDialog = false }) {
                    Text("CANCEL", color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        )
    }

    if (showClearDialog) {
        AlertDialog(
            onDismissRequest = { showClearDialog = false },
            title = { Text("Wipe Database?") },
            text = { Text("This will permanently delete all logs on this device. Data that hasn't been synced to the cloud will be lost forever.") },
            confirmButton = {
                TextButton(onClick = {
                    onClearData()
                    showClearDialog = false
                }) { Text("DELETE", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = {
                TextButton(onClick = { showClearDialog = false }) {
                    Text(
                        "CANCEL",
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        )
    }
}

// --- REUSABLE COMPONENTS ---
@Composable
fun SettingsSectionHeader(title: String) {
    Text(
        text = title,
        style = MaterialTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(start = 16.dp, top = 24.dp, bottom = 8.dp)
    )
}

@Composable
fun DiagnosticMetric(label: String, value: Float) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(text = label, style = MaterialTheme.typography.labelSmall, color = TextSecondary)
        Text(
            text = "%+08.4f".format(value), // Formats like +00.00 or -00.00 to prevent layout jumping
            style = MaterialTheme.typography.titleMedium,
            fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace,
            fontWeight = FontWeight.Bold
        )
    }
}

@Composable
fun SettingsItem(
    icon: ImageVector,
    headline: String,
    supportingText: String,
    onClick: () -> Unit,
    isDestructive: Boolean = false
) {
    val contentColor =
        if (isDestructive) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface
    val supportingColor =
        if (isDestructive) MaterialTheme.colorScheme.error.copy(alpha = 0.8f) else MaterialTheme.colorScheme.onSurfaceVariant

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 24.dp, vertical = 20.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = contentColor,
            modifier = Modifier.size(28.dp)
        )
        Spacer(modifier = Modifier.width(24.dp))
        Column {
            Text(
                text = headline,
                style = MaterialTheme.typography.titleLarge,
                color = contentColor
            )
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = supportingText,
                style = MaterialTheme.typography.bodyMedium,
                color = supportingColor
            )
        }
    }
}

@Composable
fun SettingsDivider() {
    HorizontalDivider(
        modifier = Modifier.padding(start = 76.dp), // Indents past the icon matching standard Android settings
        thickness = 1.dp,
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)
    )
}

================ keepRules/rules.keep ================
# Add project specific R8 rules here.
# AGP will combine all keep rule files in src/main/keepRules to pass to R8
#
# For more details, see
#   https://d.android.com/r/tools/r8/keep-rules

# If your project uses WebView with JS, uncomment the following
# and specify the fully qualified class name to the JavaScript interface
# class:
#-keepclassmembers class fqcn.of.javascript.interface.for.webview {
#   public *;
#}


```

Each deliverable below reflects the current Android implementation (`com.app.plothole`, Room v4,
Kotlin triple-buffered `TelemetryService`, C++17 ONNX/H3 engine, and `SyncWorker`) and incorporates
the Supabase production findings.

---

## 1. `ARCHITECTURE.md` (Android Repository)

```markdown
# PlotHole Android Architecture

PlotHole is an edge-AI road surface monitoring app (`com.app.plothole`, `minSdk 30`,
`compileSdk/targetSdk 37`, `arm64-v8a`). It collects high-frequency linear acceleration and GPS
telemetry in a Foreground Service, runs on-device ONNX Runtime classification in C++, bins
detections into Uber H3 Resolution 14 cells, buffers events locally in Room, and syncs batches to
Supabase.

## System Dataflow

```text
[TYPE_LINEAR_ACCELERATION @ SENSOR_DELAY_FASTEST (~200 Hz)]
        │  (X, Y, Z in m/s², gravity removed)
        ▼
[TelemetryService (Kotlin)] ──► Triple FloatArray(50) buffers (~250 ms / ~4 Hz window)
        │                               │
        │ Z-axis FloatArray(50)         │ Full X/Y/Z buffers + zMean + zVariance
        ▼                               │ + kotlinx.serialization JSON snapshot
[JNI: AiEngine -> libplothole.so (C++17)]
  ├─ Feature Extraction: norm_rms, norm_variance, entropy -> Tensor [1, 3]
  ├─ ONNX Runtime (CPU, 1 thread): PaveNet_Edge_Model.onnx -> ArgMax (ri_class 0..3)
  └─ Uber H3 v4.5.0 (C): latLngToCell(cachedLat, cachedLng, res=14) -> h3_hexagon_id
        │
        ▼
[Room SQLite: plothole_database (v4)] ──► road_events (syncStatus = 0 PENDING)
        │                                       ▲
        │ StateFlow (TelemetryViewModel)        │ Read/Update syncStatus = 1
        ▼                                       ▼
[Jetpack Compose UI]                  [WorkManager: SyncWorker (OkHttp)]
  ├─ DashboardRoute                             │ POST JSON batch (PostgREST)
  ├─ InspectorRoute                             ▼
  └─ SettingsRoute                    [Supabase: public.road_events]

```

## 1. Sensor & Location Collection (`service/TelemetryService.kt`)

* **Lifecycle:** Foreground Service (`foregroundServiceType="location"`, `START_STICKY`) with an
  ongoing notification (`TelemetryChannel`) that reopens `MainActivity` (`SINGLE_TOP | CLEAR_TOP`)
  and exposes a `"Stop Tracking"` (`STOP_SERVICE`) action.
* **Accelerometer:** `Sensor.TYPE_LINEAR_ACCELERATION` registered at
  `SensorManager.SENSOR_DELAY_FASTEST` (~200 Hz on typical hardware). Hardware sensor fusion strips
  gravity (9.81 m/s²), outputting pure linear acceleration in m/s².
* **GPS:** `FusedLocationProviderClient` configured with `Priority.PRIORITY_HIGH_ACCURACY` at a
  `1000 ms` (1 Hz) interval. Updates cached `currentLat`, `currentLng`, `TelemetryState.hasGpsLock`
  (true once non-zero coordinates arrive), and `TelemetryState.speedKmh` (`location.speed * 3.6f`).
* **Gating:** Sensor windows are discarded until `isModelReady && TelemetryState.hasGpsLock.value`.
* **Standby Diagnostics:** When tracking is off, `MainActivity.onResume()` polls GPS at `2000 ms`
  and `TelemetryViewModel.startStandbySensors()` registers `TYPE_LINEAR_ACCELERATION` at
  `SENSOR_DELAY_NORMAL` for live Settings diagnostics; both unregister in `onPause()`.

## 2. Buffering, Preprocessing & Serialization

* **Kotlin-Side Triple Buffering:** `TelemetryService` maintains three fixed buffers (`xBuffer`,
  `yBuffer`, `zBuffer`, each `FloatArray(50)`). Keeping X/Y buffering and JSON encoding in Kotlin
  avoids passing dynamically sized strings across JNI.
* **Window Trigger (50 samples ≈ 250 ms ≈ 4 Hz):**
* Passes only `zBuffer` and `speedKmh` over JNI to `AiEngine.predict()`.
* Computes `zMean` and population `zVariance` in Kotlin for fast server-side filtering.
* Encodes `SensorSnapshot(x, y, z)` (`List<Float>`, 50 samples per axis) to JSON via
  `kotlinx.serialization.json.Json.encodeToString`.


* **C++ Feature Extraction (`cpp/native-lib.cpp`):** Validates `length == 50` and computes three
  scalar features from `z_data`:
* `norm_rms`: $\sqrt{\frac{1}{N}\sum z_i^2}$
* `norm_variance`: $\frac{1}{N}\sum (z_i - \bar{z})^2$
* `entropy`: $-\sum p_i \ln (p_i)$ where $p_i = z_i^2 / \sum z_j^2$ (`0.0f` when total energy is
  zero)
* Packages `{norm_rms, norm_variance, entropy}` into a `float32` tensor of shape `[1, 3]`.
  (`current_speed_kmh` is present in the JNI signature for future model iterations but is not
  currently a tensor input.)

## 3. On-Device ONNX Runtime Inference (`cpp/native-lib.cpp`, `engine/AiEngine.kt`)

* **Model Asset:** `app/src/main/assets/PaveNet_Edge_Model.onnx` (packaged uncompressed via
  `androidResources { noCompress.add("onnx") }`).
* **Initialization:** `AiEngine.initModel(assets)` reads the asset via `AAssetManager` into memory
  and initializes a singleton `Ort::Session` (`SetIntraOpNumThreads(1)`, `ORT_ENABLE_ALL`, CPU
  execution provider).
* **Inference:** Runs synchronous `g_session->Run(...)` and takes `ArgMax` over 4 output class
  logits: `0 = SMOOTH`, `1 = MODERATE`, `2 = ROUGH`, `3 = SEVERE` (`-1` on uninitialized/error
  state).
* **Native Build (`cpp/CMakeLists.txt`):** Gradle task `extractOnnx` unpacks `libonnxruntime.so`
  from the ONNX Runtime Android AAR into `build/onnx` before `ExternalNativeBuildTask` links
  `libplothole.so`.

## 4. Spatial Binning (Uber H3 Resolution 14)

* **Library:** Uber H3 v4.5.0 C source compiled directly into `libplothole.so` (`cpp/h3lib/`).
* **Execution:** `AiEngine.getH3Hexagon(currentLat, currentLng, 14)` converts degrees to radians,
  invokes `latLngToCell(&ll, 14, &index)`, and formats via `h3ToString` (15-character hex string;
  `"INVALID_H3"` on error).
* **Rate Coupling:** Because inference fires at ~4 Hz while GPS updates at 1 Hz, up to 4
  consecutive ~250 ms windows reuse the latest cached `(currentLat, currentLng)` and bin into the
  same Res-14 cell.

## 5. Local Storage & UI Architecture

* **Room Database (`data/AppDatabase.kt`, `RoadEvent.kt`, `RoadEventDao.kt`):** Database
  `plothole_database`, **schema version 4**, `fallbackToDestructiveMigration(true)`. `road_events`
  stores telemetry rows with `syncStatus` (`0 = PENDING`, `1 = SYNCED`).
* **Device Identity (`utils/DeviceConfig.kt`):** Persists a random UUID (`device_id`) and editable
  human-readable `device_alias` (default `"<Manufacturer> <Model> (<4-char UUID>)"`) in
  `plothole_prefs`.
* **UI & State (`ui/TelemetryViewModel.kt`, `MainActivity.kt`):** Jetpack Compose + Material 3 with
  Type-Safe Navigation (`@Serializable` `DashboardRoute`, `InspectorRoute`, `SettingsRoute`).
  `TelemetryViewModel` merges live `TelemetryState` flows with Room `Flow`s via
  `SharingStarted.WhileSubscribed(5000)` into a single immutable `TelemetryUiState`.
* **OTA Updates (`utils/OtaUpdater.kt`):** Queries GitHub Releases (`anuyashkoli/PlotHole`),
  downloads signed release APKs via `DownloadManager`, and launches installation via `FileProvider`.
  CI builds signed release APKs in `.github/workflows/release.yml`.

## 6. Cloud Synchronization (`sync/SyncWorker.kt`)

* **Scheduling:**
* Periodic background sync:
  `WorkManager.enqueueUniquePeriodicWork("PlotHolePeriodicSync", ExistingPeriodicWorkPolicy.KEEP, 15 min)`
  requiring `NetworkType.CONNECTED`.
* Immediate sync: triggered on `"STOP_SERVICE"` and Settings `"Force Sync Now"`.


* **Transport:** `OkHttpClient` (10 s connect/write/read timeouts) sends a JSON array of pending
  `RoadEvent` rows to `BuildConfig.SUPABASE_URL` (PostgREST `/rest/v1/road_events`) with `apikey`
  and `Authorization: Bearer` headers. `rawSensorSnapshot` is wrapped as `JSONObject(...)` so
  PostgreSQL stores native `jsonb` without double-escaping.
* **Known Defect & Remediation (Tracked in ADR-0003):**
* *Current issue:* Immediate syncs enqueue non-unique `OneTimeWorkRequest`s that can overlap with
  `PlotHolePeriodicSync` or retries, and plain `POST` (`Prefer: return=minimal`) inserts duplicate
  rows when two workers read `syncStatus = 0` concurrently or after a post-commit timeout.
* *Target behavior:* Serialize all sync jobs under one unique WorkManager chain, chunk uploads
  (e.g., 100–250 rows/request), and perform idempotent PostgREST upserts
  (`?on_conflict=device_alias,timestamp` with `Prefer: resolution=ignore-duplicates,return=minimal`)
  backed by `UNIQUE (device_alias, timestamp)` in Supabase.

### B.3 `raw_sensor_snapshot` JSONB Schema

Each snapshot represents one non-overlapping 50-sample window of `Sensor.TYPE_LINEAR_ACCELERATION`
(device coordinate frame, gravity subtracted, units in $\text{m/s}^2$).

```json
{
  "$schema": "[https://json-schema.org/draft/2020-12/schema](https://json-schema.org/draft/2020-12/schema)",
  "type": "object",
  "required": [
    "x",
    "y",
    "z"
  ],
  "additionalProperties": false,
  "properties": {
    "x": {
      "type": "array",
      "items": {
        "type": "number"
      },
      "minItems": 50,
      "maxItems": 50
    },
    "y": {
      "type": "array",
      "items": {
        "type": "number"
      },
      "minItems": 50,
      "maxItems": 50
    },
    "z": {
      "type": "array",
      "items": {
        "type": "number"
      },
      "minItems": 50,
      "maxItems": 50
    }
  }
}

```

### B.4 Sampling, Inference & GPS Cadence

* **Linear Accelerometer:** `Sensor.TYPE_LINEAR_ACCELERATION` at
  `SensorManager.SENSOR_DELAY_FASTEST` (~200 Hz hardware rate; actual rate varies by handset).
* **Inference & Emission Cadence:** Non-overlapping 50-sample window → ~250 ms/event (**~4 Hz**).
* **GPS Cadence:** `FusedLocationProviderClient` at `Priority.PRIORITY_HIGH_ACCURACY`, `1000 ms`
  (**1 Hz**).
* **Binning Consequence:** Up to 4 consecutive telemetry events (~250 ms apart) share the same
  cached GPS coordinate and `speed_kmh`, producing multiple distinct `(device_alias, timestamp)`
  rows inside the same H3 Resolution 14 hexagon. Downstream views (Section C) must expect multiple
  intra-second events per cell.

### B.5 Idempotent Batch Upsert Specification

To eliminate duplicate rows caused by concurrent WorkManager runs or post-commit network retries:

1. **Database Natural Key (Supabase / Section C):**

```sql
ALTER TABLE public.road_events
ADD CONSTRAINT road_events_device_alias_timestamp_key
UNIQUE (device_alias, "timestamp");

```

2. **Android Request Contract (`SyncWorker`):**

* **URL:** `${BuildConfig.SUPABASE_URL}?on_conflict=device_alias,timestamp`
* **Header:** `Prefer: resolution=ignore-duplicates,return=minimal`
* **Batching:** Chunk pending rows (`syncStatus = 0`) into bounded batches (recommended: `100–250`
  rows per HTTP request) and mark each chunk `syncStatus = 1` immediately upon HTTP `2xx`.
* **Worker Serialization:** Replace anonymous `OneTimeWorkRequest` calls with
  `WorkManager.enqueueUniqueWork("PlotHoleSync", ExistingWorkPolicy.KEEP, ...)` (or
  `APPEND_OR_REPLACE`) so manual, stop-tracking, and periodic syncs cannot overlap.
* **In-Batch Safety:** Deduplicate `(deviceAlias, timestamp)` within a single JSON array before
  sending; PostgreSQL rejects a single `INSERT ... ON CONFLICT DO UPDATE` (and can conflict) if the
  same key appears twice inside one statement.
* **Alias Operational Rule:** Fleet operators must assign distinct `device_alias` values across
  concurrent devices so keys never collide across vehicles.

```

---


* Requires root `local.properties` containing `SUPABASE_URL` and `SUPABASE_KEY`.
* Targets `arm64-v8a` only (`minSdk 30`, `compileSdk 37`, Java 11, C++17, CMake `3.22.1`).

## ONNX & Native (C++/JNI) Rules

* Model path is `app/src/main/assets/PaveNet_Edge_Model.onnx`; keep `noCompress.add("onnx")` in `app/build.gradle.kts`.
* Do not break the `extractOnnx` Gradle task dependency on `ExternalNativeBuildTask`.
* `AiEngine.predict(zBuffer, speedKmh)` requires **exact length 50** Z-axis `FloatArray` and feeds `[1, 3]` (`{norm_rms, norm_variance, entropy}`) into ONNX Runtime.
* Any change to model input shape, feature order, or `ri_class` mapping (`0..3`) MUST be updated simultaneously in `cpp/native-lib.cpp` and `CONTRACTS.md`.
* Uber H3 v4.5.0 C sources live in `cpp/h3lib/`; `h3api.h` is CMake-generated from `h3api.h.in`.

## Always

* Manage all dependencies and plugin versions in `gradle/libs.versions.toml` (`[libraries]` vs `[plugins]` strictly separated).
* Route UI state through `TelemetryViewModel` (`StateFlow<TelemetryUiState>`); keep Composables stateless and previewable.
* Use `@Serializable` objects in `ui/navigation/NavigationRoutes.kt` with Compose `NavHost` for navigation.
* Buffer X/Y/Z axes and serialize `SensorSnapshot` in Kotlin (`kotlinx.serialization`), keeping C++ inference Z-axis only.
* Wrap `rawSensorSnapshot` in `JSONObject(...)` inside `SyncWorker` so Supabase stores native `jsonb`.
* Bump `AppDatabase` `version` whenever modifying `RoadEvent` columns.
* Use idempotent PostgREST upserts (`?on_conflict=device_alias,timestamp`, `Prefer: resolution=ignore-duplicates,return=minimal`) and serialized unique WorkManager jobs in `SyncWorker`.
* Bundle UI icons locally as Kotlin `ImageVector`s under `ui/icons/` (`PlotHoleIcons`).

## Never

* Never hardcode library/plugin versions in `app/build.gradle.kts` or commit `SUPABASE_URL`, `SUPABASE_KEY`, or `.jks` keystores.
* Never pass large or dynamically sized JSON strings across the JNI bridge.
* Never access `AppDatabase` DAOs or `TelemetryState` directly inside Compose UI screens.
* Never reintroduce enum-based screen switching or manual back-button hacks.
* Never enqueue un-keyed `OneTimeWorkRequest`s for `SyncWorker` or send unbounded plain `POST` inserts without `on_conflict`.
* Never publish debug APKs in GitHub Releases (`.github/workflows/release.yml` publishes signed release APKs only).

```

*(Verified line count: 55 lines — well under the 80-line cap.)*