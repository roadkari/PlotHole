package com.app.plothole.utils

import android.app.DownloadManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Environment
import android.provider.Settings
import androidx.core.content.FileProvider
import androidx.core.content.edit
import androidx.core.net.toUri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.io.File
import kotlin.time.Duration.Companion.milliseconds

sealed interface OtaDownloadState {
    data object Idle : OtaDownloadState
    data class Downloading(
        val progress: Float?, // null while server total size is not yet known
        val downloadedBytes: Long,
        val totalBytes: Long
    ) : OtaDownloadState

    data class ReadyToInstall(val apkFile: File) : OtaDownloadState
    data class Failed(val message: String) : OtaDownloadState
}

class OtaUpdater(context: Context) {

    private val appContext = context.applicationContext
    private val prefs = appContext.getSharedPreferences("plothole_prefs", Context.MODE_PRIVATE)
    private val client = OkHttpClient()

    companion object {
        private const val KEY_ACTIVE_DOWNLOAD_ID = "active_ota_download_id"
    }

    fun canInstallPackages(): Boolean = appContext.packageManager.canRequestPackageInstalls()

    fun createUnknownSourcesIntent(): Intent =
        Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES).apply {
            data = "package:${appContext.packageName}".toUri()
        }

    fun downloadAndObserve(apkUrl: String, version: String): Flow<OtaDownloadState> = flow {
        val manager = appContext.getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager

        // Cancel any lingering previous OTA download so jobs never pile up
        val previousId = prefs.getLong(KEY_ACTIVE_DOWNLOAD_ID, -1L)
        if (previousId != -1L) {
            manager.remove(previousId)
            prefs.edit { remove(KEY_ACTIVE_DOWNLOAD_ID) }
        }

        val safeVersion = version.replace(Regex("[^A-Za-z0-9._-]"), "_")
        val destination = File(
            appContext.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS),
            "plothole-update-$safeVersion.apk"
        )
        if (destination.exists()) destination.delete()

        val request = DownloadManager.Request(apkUrl.toUri())
            .setTitle("PlotHole $version")
            .setDescription("Downloading update...")
            .setDestinationUri(Uri.fromFile(destination))
            .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE)

        val downloadId = manager.enqueue(request)
        prefs.edit { putLong(KEY_ACTIVE_DOWNLOAD_ID, downloadId) }

        emit(OtaDownloadState.Downloading(progress = null, downloadedBytes = 0L, totalBytes = -1L))

        val query = DownloadManager.Query().setFilterById(downloadId)
        while (currentCoroutineContext().isActive) {
            var finished = false
            var state: OtaDownloadState? = null

            manager.query(query)?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val status =
                        cursor.getInt(cursor.getColumnIndexOrThrow(DownloadManager.COLUMN_STATUS))
                    val downloaded = cursor.getLong(
                        cursor.getColumnIndexOrThrow(DownloadManager.COLUMN_BYTES_DOWNLOADED_SO_FAR)
                    )
                    val total = cursor.getLong(
                        cursor.getColumnIndexOrThrow(DownloadManager.COLUMN_TOTAL_SIZE_BYTES)
                    )

                    when (status) {
                        DownloadManager.STATUS_PENDING,
                        DownloadManager.STATUS_RUNNING,
                        DownloadManager.STATUS_PAUSED -> {
                            val fraction = if (total > 0L) {
                                (downloaded.toFloat() / total.toFloat()).coerceIn(0f, 1f)
                            } else {
                                null
                            }
                            state = OtaDownloadState.Downloading(fraction, downloaded, total)
                        }

                        DownloadManager.STATUS_SUCCESSFUL -> {
                            prefs.edit { remove(KEY_ACTIVE_DOWNLOAD_ID) }
                            state = OtaDownloadState.ReadyToInstall(destination)
                            finished = true
                        }

                        DownloadManager.STATUS_FAILED -> {
                            val reason = cursor.getInt(
                                cursor.getColumnIndexOrThrow(DownloadManager.COLUMN_REASON)
                            )
                            prefs.edit { remove(KEY_ACTIVE_DOWNLOAD_ID) }
                            state = OtaDownloadState.Failed("Download failed (code $reason)")
                            finished = true
                        }
                    }
                } else {
                    prefs.edit { remove(KEY_ACTIVE_DOWNLOAD_ID) }
                    state = OtaDownloadState.Failed("Download was cancelled")
                    finished = true
                }
            }

            state?.let { emit(it) }
            if (finished) {
                if (state is OtaDownloadState.ReadyToInstall) {
                    withContext(Dispatchers.Main) { installApk(destination) }
                }
                break
            }
            delay(300.milliseconds)
        }
    }.flowOn(Dispatchers.IO)

    fun installApk(file: File) {
        if (!file.exists()) return
        val uri = FileProvider.getUriForFile(appContext, "${appContext.packageName}.provider", file)
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "application/vnd.android.package-archive")
            flags = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK
        }
        appContext.startActivity(intent)
    }

    suspend fun checkForLatestRelease(
        githubOwner: String,
        repoName: String
    ): Pair<String, String>? = withContext(Dispatchers.IO) {
        val request = Request.Builder()
            .url("https://api.github.com/repos/$githubOwner/$repoName/releases/latest")
            .addHeader("Accept", "application/vnd.github.v3+json")
            .build()

        try {
            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) return@withContext null
                val responseBody = response.body?.string() ?: return@withContext null
                val json = JSONObject(responseBody)
                val latestVersionTag = json.getString("tag_name")
                val assets = json.getJSONArray("assets")
                if (assets.length() > 0) {
                    val apkDownloadUrl = assets.getJSONObject(0).getString("browser_download_url")
                    return@withContext Pair(latestVersionTag, apkDownloadUrl)
                }
            }
        } catch (e: Exception) {
            e.printStackTrace()
        }
        null
    }
}