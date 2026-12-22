package com.fsuite.app.update

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.widget.Toast
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale

data class UpdateInfo(
    val versionCode: Int,
    val versionName: String,
    val apkUrl: String,
    val sizeBytes: Long,
    val releaseNotes: String
)

sealed interface UpdateCheckResult {
    data class Available(val info: UpdateInfo) : UpdateCheckResult
    data object UpToDate : UpdateCheckResult
    data object Error : UpdateCheckResult
}

object AppUpdater {

    const val GITHUB_REPO = "Abhijnan27/F-Suite"
    const val UPDATE_MANIFEST_URL =
        "https://raw.githubusercontent.com/$GITHUB_REPO/main/version.json"

    private const val CONNECT_TIMEOUT_MS = 25_000
    private const val READ_TIMEOUT_MS = 20_000
    private const val DOWNLOAD_READ_TIMEOUT_MS = 60_000
    private const val MAX_REDIRECTS = 6
    private const val UPDATE_DIR_NAME = "updates"
    private const val UPDATE_APK_NAME = "F-Suite-update.apk"

    fun formatFileSize(bytes: Long): String {
        if (bytes <= 0L) return "Latest"
        val kb = bytes / 1024.0
        val mb = kb / 1024.0
        return if (mb >= 1.0) {
            String.format(Locale.US, "%.1f MB", mb)
        } else {
            String.format(Locale.US, "%.0f KB", kb.coerceAtLeast(1.0))
        }
    }

    suspend fun checkForUpdate(currentVersionCode: Int): UpdateInfo? {
        return when (val result = checkForUpdateResult(currentVersionCode)) {
            is UpdateCheckResult.Available -> result.info
            else -> null
        }
    }

    suspend fun checkForUpdateResult(currentVersionCode: Int): UpdateCheckResult =
        withContext(Dispatchers.IO) {
            var connection: HttpURLConnection? = null
            try {
                val freshUrl = "$UPDATE_MANIFEST_URL?t=${System.currentTimeMillis()}"
                val conn = openConnectionWithRedirects(
                    initialUrl = freshUrl,
                    connectTimeoutMs = CONNECT_TIMEOUT_MS,
                    readTimeoutMs = READ_TIMEOUT_MS
                ) ?: return@withContext UpdateCheckResult.Error
                connection = conn
                if (conn.responseCode != HttpURLConnection.HTTP_OK) {
                    return@withContext UpdateCheckResult.Error
                }
                val body = conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
                    .removePrefix("\uFEFF")
                    .trim()
                val json = JSONObject(body)
                val versionCode = json.optInt("versionCode", 0)
                val versionName = json.optString("versionName", "").trim()
                val apkUrl = json.optString("apkUrl", "").trim()
                val sizeBytes = json.optLong("sizeBytes", 0L)
                val releaseNotes = json.optString("releaseNotes", "").trim()

                if (versionCode <= 0 || versionName.isEmpty() || !apkUrl.startsWith("https://")) {
                    return@withContext UpdateCheckResult.Error
                }
                if (versionCode > currentVersionCode) {
                    UpdateCheckResult.Available(
                        UpdateInfo(versionCode, versionName, apkUrl, sizeBytes, releaseNotes)
                    )
                } else {
                    UpdateCheckResult.UpToDate
                }
            } catch (_: Exception) {
                UpdateCheckResult.Error
            } finally {
                connection?.disconnect()
            }
        }

    suspend fun downloadApk(
        context: Context,
        updateInfo: UpdateInfo,
        onProgress: (percent: Int, downloadedBytes: Long, totalBytes: Long) -> Unit
    ): File? = withContext(Dispatchers.IO) {
        val updatesDir = File(context.cacheDir, UPDATE_DIR_NAME).apply { mkdirs() }
        val targetFile = File(updatesDir, UPDATE_APK_NAME)
        if (targetFile.exists()) targetFile.delete()

        repeat(2) { attempt ->
            var connection: HttpURLConnection? = null
            try {
                val conn = openConnectionWithRedirects(
                    initialUrl = updateInfo.apkUrl,
                    connectTimeoutMs = CONNECT_TIMEOUT_MS,
                    readTimeoutMs = DOWNLOAD_READ_TIMEOUT_MS
                ) ?: if (attempt == 0) return@repeat else return@withContext null
                connection = conn
                if (conn.responseCode != HttpURLConnection.HTTP_OK) {
                    if (attempt == 0) return@repeat else return@withContext null
                }

                val contentLength = conn.contentLengthLong
                val totalBytes = when {
                    contentLength > 0L -> contentLength
                    updateInfo.sizeBytes > 0L -> updateInfo.sizeBytes
                    else -> -1L
                }
                var downloadedBytes = 0L
                var lastPct = -1

                withContext(Dispatchers.Main) { onProgress(0, 0L, totalBytes.coerceAtLeast(0L)) }

                conn.inputStream.use { input ->
                    FileOutputStream(targetFile).use { output ->
                        val buffer = ByteArray(16 * 1024)
                        while (true) {
                            if (!currentCoroutineContext().isActive) {
                                output.close()
                                targetFile.delete()
                                return@withContext null
                            }
                            val read = input.read(buffer)
                            if (read == -1) break
                            output.write(buffer, 0, read)
                            downloadedBytes += read
                            if (totalBytes > 0L) {
                                val pct = ((downloadedBytes * 100L) / totalBytes).toInt().coerceIn(0, 100)
                                if (pct != lastPct) {
                                    lastPct = pct
                                    val snapDone = downloadedBytes
                                    withContext(Dispatchers.Main) {
                                        onProgress(pct, snapDone, totalBytes)
                                    }
                                }
                            }
                        }
                        output.flush()
                    }
                }
                if (downloadedBytes <= 0L) {
                    targetFile.delete()
                    if (attempt == 0) return@repeat else return@withContext null
                }
                withContext(Dispatchers.Main) { onProgress(100, downloadedBytes, downloadedBytes) }
                return@withContext targetFile
            } catch (_: Exception) {
                targetFile.delete()
                if (attempt == 1) return@withContext null
            } finally {
                connection?.disconnect()
            }
        }
        null
    }

    fun installApk(context: Context, apkFile: File): Boolean {
        if (!apkFile.exists()) {
            Toast.makeText(context, "Update file not found. Please download again.", Toast.LENGTH_SHORT).show()
            return false
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
            !context.packageManager.canRequestPackageInstalls()
        ) {
            Toast.makeText(context, "Allow F-Suite to install updates, then tap Install Update.", Toast.LENGTH_LONG).show()
            return try {
                val intent = Intent(
                    Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                    Uri.parse("package:${context.packageName}")
                ).apply { addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) }
                context.startActivity(intent)
                false
            } catch (_: Exception) {
                false
            }
        }
        return try {
            val apkUri = FileProvider.getUriForFile(
                context,
                "${context.packageName}.fileprovider",
                apkFile
            )
            val intent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(apkUri, "application/vnd.android.package-archive")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
            true
        } catch (_: Exception) {
            Toast.makeText(context, "Could not launch the installer.", Toast.LENGTH_SHORT).show()
            false
        }
    }

    private fun openConnectionWithRedirects(
        initialUrl: String,
        connectTimeoutMs: Int,
        readTimeoutMs: Int
    ): HttpURLConnection? {
        var currentUrl = initialUrl
        repeat(MAX_REDIRECTS) {
            val url = URL(currentUrl)
            if (!url.protocol.equals("https", ignoreCase = true)) return null
            val conn = (url.openConnection() as HttpURLConnection).apply {
                instanceFollowRedirects = false
                connectTimeout = connectTimeoutMs
                readTimeout = readTimeoutMs
                requestMethod = "GET"
                useCaches = false
                setRequestProperty("Cache-Control", "no-cache")
                setRequestProperty("User-Agent", "FSuite-Android")
            }
            conn.connect()
            val code = conn.responseCode
            if (code in listOf(301, 302, 303, 307, 308)) {
                val location = conn.getHeaderField("Location")
                conn.disconnect()
                if (location.isNullOrBlank()) return null
                currentUrl = URL(url, location).toString()
            } else {
                return conn
            }
        }
        return null
    }
}
