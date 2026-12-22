package com.fsuite.app.data

import android.accounts.Account
import android.content.Context
import com.google.android.gms.auth.GoogleAuthUtil
import com.google.android.gms.auth.UserRecoverableAuthException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.BufferedOutputStream
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

sealed interface DriveBackupResult {
    data class Uploaded(val fileId: String, val folderId: String) : DriveBackupResult
    data object InsufficientSpace : DriveBackupResult
    data class ConsentRequired(val recoveryIntent: android.content.Intent) : DriveBackupResult
    data object AuthRequired : DriveBackupResult
    data class Error(val message: String) : DriveBackupResult
}

/**
 * Google Drive REST API v3 backup helper.
 * Obtains a user-scoped OAuth 2.0 token (drive.file) for the user's signed-in Gmail,
 * checks available quota, finds or creates the "F-Suite" folder in Drive,
 * and uploads scanned PDFs directly into it.
 */
object GoogleDriveBackup {

    const val FOLDER_NAME = "F-Suite"
    const val DRIVE_FILE_SCOPE = "oauth2:https://www.googleapis.com/auth/drive.file"
    const val OAUTH_CLIENT_ID = "773751264155-fqo7pcepa7b2r1j91fjltcpjqprkbidd.apps.googleusercontent.com"
    private const val DRIVE_API = "https://www.googleapis.com/drive/v3"
    private const val DRIVE_UPLOAD_API = "https://www.googleapis.com/upload/drive/v3/files?uploadType=multipart"
    private const val TIMEOUT_MS = 20_000

    suspend fun backupPdfForAccount(
        context: Context,
        email: String,
        file: File
    ): DriveBackupResult = withContext(Dispatchers.IO) {
        if (email.isBlank()) return@withContext DriveBackupResult.AuthRequired
        val token = try {
            val account = Account(email.trim(), "com.google")
            GoogleAuthUtil.getToken(context, account, DRIVE_FILE_SCOPE)
        } catch (e: UserRecoverableAuthException) {
            val intent = e.intent
            return@withContext if (intent != null) {
                DriveBackupResult.ConsentRequired(intent)
            } else {
                DriveBackupResult.AuthRequired
            }
        } catch (e: Exception) {
            return@withContext DriveBackupResult.Error(e.message ?: "Auth error")
        }

        val result = backupPdf(file, token)
        if (result is DriveBackupResult.Error && result.message.contains("401")) {
            try { GoogleAuthUtil.clearToken(context, token) } catch (_: Exception) {}
        }
        result
    }

    suspend fun backupPdf(file: File, accessToken: String?): DriveBackupResult =
        withContext(Dispatchers.IO) {
            if (accessToken.isNullOrBlank()) return@withContext DriveBackupResult.AuthRequired
            if (!file.exists() || file.length() <= 0L) {
                return@withContext DriveBackupResult.Error("File not found")
            }
            try {
                // 1. Check available Google Drive space
                val freeBytes = getAvailableSpaceBytes(accessToken)
                if (freeBytes != null && freeBytes < file.length()) {
                    return@withContext DriveBackupResult.InsufficientSpace
                }

                // 2. Find or create the "F-Suite" folder in Drive
                val folderId = findOrCreateFolder(accessToken, FOLDER_NAME)
                    ?: return@withContext DriveBackupResult.Error("Could not create Drive folder")

                // 3. Multipart upload PDF into the "F-Suite" folder
                val fileId = uploadMultipartPdf(accessToken, file, folderId)
                    ?: return@withContext DriveBackupResult.Error("Upload failed")

                DriveBackupResult.Uploaded(fileId = fileId, folderId = folderId)
            } catch (e: Exception) {
                DriveBackupResult.Error(e.message ?: "Drive backup error")
            }
        }

    private fun getAvailableSpaceBytes(token: String): Long? {
        val conn = (URL("$DRIVE_API/about?fields=storageQuota").openConnection() as HttpURLConnection).apply {
            connectTimeout = TIMEOUT_MS
            readTimeout = TIMEOUT_MS
            requestMethod = "GET"
            setRequestProperty("Authorization", "Bearer $token")
        }
        return try {
            if (conn.responseCode != HttpURLConnection.HTTP_OK) return null
            val body = conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
            val quota = JSONObject(body).optJSONObject("storageQuota") ?: return null
            val limit = quota.optString("limit", "").toLongOrNull() ?: return null // Unlimited
            val usage = quota.optString("usage", "0").toLongOrNull() ?: 0L
            (limit - usage).coerceAtLeast(0L)
        } finally {
            conn.disconnect()
        }
    }

    private fun findOrCreateFolder(token: String, name: String): String? {
        val q = URLEncoder.encode(
            "name='$name' and mimeType='application/vnd.google-apps.folder' and trashed=false",
            "UTF-8"
        )
        val searchConn = (URL("$DRIVE_API/files?q=$q&fields=files(id,name)&pageSize=1").openConnection() as HttpURLConnection).apply {
            connectTimeout = TIMEOUT_MS
            readTimeout = TIMEOUT_MS
            requestMethod = "GET"
            setRequestProperty("Authorization", "Bearer $token")
        }
        try {
            if (searchConn.responseCode == HttpURLConnection.HTTP_OK) {
                val body = searchConn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
                val files = JSONObject(body).optJSONArray("files")
                if (files != null && files.length() > 0) {
                    return files.getJSONObject(0).optString("id").takeIf { it.isNotBlank() }
                }
            }
        } finally {
            searchConn.disconnect()
        }

        // Create folder
        val createConn = (URL("$DRIVE_API/files").openConnection() as HttpURLConnection).apply {
            connectTimeout = TIMEOUT_MS
            readTimeout = TIMEOUT_MS
            requestMethod = "POST"
            doOutput = true
            setRequestProperty("Authorization", "Bearer $token")
            setRequestProperty("Content-Type", "application/json; charset=UTF-8")
        }
        return try {
            val payload = JSONObject()
                .put("name", name)
                .put("mimeType", "application/vnd.google-apps.folder")
                .toString()
            createConn.outputStream.use { it.write(payload.toByteArray(Charsets.UTF_8)) }
            if (createConn.responseCode !in 200..299) return null
            val body = createConn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
            JSONObject(body).optString("id").takeIf { it.isNotBlank() }
        } finally {
            createConn.disconnect()
        }
    }

    private fun uploadMultipartPdf(token: String, file: File, folderId: String): String? {
        val boundary = "FSuiteBoundary${System.currentTimeMillis()}"
        val conn = (URL(DRIVE_UPLOAD_API).openConnection() as HttpURLConnection).apply {
            connectTimeout = TIMEOUT_MS
            readTimeout = 60_000
            requestMethod = "POST"
            doOutput = true
            setRequestProperty("Authorization", "Bearer $token")
            setRequestProperty("Content-Type", "multipart/related; boundary=$boundary")
        }
        return try {
            val metadata = JSONObject()
                .put("name", file.name)
                .put("parents", org.json.JSONArray().put(folderId))
                .toString()
            BufferedOutputStream(conn.outputStream).use { out ->
                fun writeStr(s: String) = out.write(s.toByteArray(Charsets.UTF_8))
                writeStr("--$boundary\r\n")
                writeStr("Content-Type: application/json; charset=UTF-8\r\n\r\n")
                writeStr(metadata)
                writeStr("\r\n--$boundary\r\n")
                writeStr("Content-Type: application/pdf\r\n\r\n")
                file.inputStream().use { input -> input.copyTo(out) }
                writeStr("\r\n--$boundary--\r\n")
                out.flush()
            }
            if (conn.responseCode !in 200..299) return null
            val body = conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
            JSONObject(body).optString("id").takeIf { it.isNotBlank() }
        } finally {
            conn.disconnect()
        }
    }
}
