package com.fsuite.app.data

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.provider.OpenableColumns
import com.fsuite.app.model.DocItem
import com.fsuite.app.model.extractExtension
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID

/**
 * Manages F Suite's internal scanned PDF vault (filesDir/scans) AND recently opened
 * external documents from storage/WhatsApp/Drive with persisted metadata.
 */
class DocumentRepository(private val context: Context) {

    private val prefs = context.getSharedPreferences("fsuite_recents", Context.MODE_PRIVATE)
    val scansDir: File = File(context.filesDir, "scans").apply { mkdirs() }
    val tempScansDir: File = File(context.cacheDir, "scan_pages").apply { mkdirs() }

    private val _documents = MutableStateFlow<List<DocItem>>(emptyList())
    val documents: StateFlow<List<DocItem>> = _documents.asStateFlow()

    suspend fun refresh() = withContext(Dispatchers.IO) {
        val internal = scansDir.listFiles()
            ?.filter { it.isFile && !it.name.startsWith(".") }
            ?.map { file ->
                DocItem(
                    id = "scan_${file.name}",
                    name = file.name,
                    uriString = Uri.fromFile(file).toString(),
                    mimeType = "application/pdf",
                    extension = extractExtension(file.name).ifBlank { "pdf" },
                    sizeBytes = file.length(),
                    lastModifiedMs = file.lastModified(),
                    isInternalScan = true
                )
            }.orEmpty()

        val recents = loadRecents()
        val combined = (internal + recents)
            .distinctBy { it.uriString }
            .sortedByDescending { it.lastModifiedMs }
        _documents.value = combined
    }

    suspend fun registerOpenedUri(uri: Uri): DocItem = withContext(Dispatchers.IO) {
        try {
            if (uri.scheme == "content") {
                context.contentResolver.takePersistableUriPermission(
                    uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION
                )
            }
        } catch (_: Exception) {
        }

        val (name, size) = queryDisplayNameAndSize(uri)
        val mime = try {
            context.contentResolver.getType(uri) ?: guessMimeType(name)
        } catch (_: Exception) {
            guessMimeType(name)
        }
        val item = DocItem(
            id = "ext_${UUID.nameUUIDFromBytes(uri.toString().toByteArray())}",
            name = name,
            uriString = uri.toString(),
            mimeType = mime,
            extension = extractExtension(name),
            sizeBytes = size,
            lastModifiedMs = System.currentTimeMillis(),
            isInternalScan = uri.scheme == "file" && uri.path?.startsWith(scansDir.absolutePath) == true
        )

        if (!item.isInternalScan) {
            val existing = loadRecents().filterNot { it.uriString == item.uriString }
            saveRecents((listOf(item) + existing).take(40))
        }
        refresh()
        item
    }

    suspend fun registerSavedScan(file: File, pageCount: Int = 1): DocItem = withContext(Dispatchers.IO) {
        // Also export a copy to public Documents/F Suite so the user can find it in any file manager
        exportToPublicDocuments(file)

        val item = DocItem(
            id = "scan_${file.name}",
            name = file.name,
            uriString = Uri.fromFile(file).toString(),
            mimeType = "application/pdf",
            extension = "pdf",
            sizeBytes = file.length(),
            lastModifiedMs = file.lastModified(),
            pageCount = pageCount,
            isInternalScan = true
        )
        refresh()
        item
    }

    private fun exportToPublicDocuments(file: File) {
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val values = ContentValues().apply {
                    put(MediaStore.MediaColumns.DISPLAY_NAME, file.name)
                    put(MediaStore.MediaColumns.MIME_TYPE, "application/pdf")
                    put(MediaStore.MediaColumns.RELATIVE_PATH, "${Environment.DIRECTORY_DOCUMENTS}/F-Suite")
                    put(MediaStore.MediaColumns.IS_PENDING, 1)
                }
                val resolver = context.contentResolver
                val destUri = resolver.insert(MediaStore.Files.getContentUri("external"), values) ?: return
                resolver.openOutputStream(destUri)?.use { out ->
                    file.inputStream().use { input -> input.copyTo(out) }
                }
                values.clear()
                values.put(MediaStore.MediaColumns.IS_PENDING, 0)
                resolver.update(destUri, values, null, null)
            } else {
                @Suppress("DEPRECATION")
                val pubDir = File(
                    Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOCUMENTS),
                    "F-Suite"
                ).apply { mkdirs() }
                file.copyTo(File(pubDir, file.name), overwrite = true)
            }
        } catch (_: Exception) {
            // Non-fatal: internal copy in scansDir is always preserved
        }
    }

    suspend fun deleteDocument(doc: DocItem) = withContext(Dispatchers.IO) {
        if (doc.isInternalScan) {
            val file = Uri.parse(doc.uriString).path?.let { File(it) }
            if (file != null && file.exists()) {
                file.delete()
            }
        } else {
            val remaining = loadRecents().filterNot { it.uriString == doc.uriString }
            saveRecents(remaining)
        }
        refresh()
    }

    suspend fun renameInternalScan(doc: DocItem, newBaseName: String): DocItem? = withContext(Dispatchers.IO) {
        if (!doc.isInternalScan) return@withContext null
        val oldFile = Uri.parse(doc.uriString).path?.let { File(it) } ?: return@withContext null
        if (!oldFile.exists()) return@withContext null
        val sanitized = newBaseName.trim()
            .replace(Regex("[\\\\/:*?\"<>|]"), "_")
            .ifBlank { return@withContext null }
        val ext = if (sanitized.lowercase().endsWith(".pdf")) "" else ".pdf"
        var target = File(scansDir, "$sanitized$ext")
        var counter = 1
        while (target.exists() && target.absolutePath != oldFile.absolutePath) {
            target = File(scansDir, "$sanitized ($counter).pdf")
            counter++
        }
        if (oldFile.renameTo(target)) {
            refresh()
            doc.copy(
                id = "scan_${target.name}",
                name = target.name,
                uriString = Uri.fromFile(target).toString(),
                lastModifiedMs = target.lastModified()
            )
        } else null
    }

    fun getFileForDoc(doc: DocItem): File? {
        val uri = Uri.parse(doc.uriString)
        return if (uri.scheme == "file") uri.path?.let { File(it) } else null
    }

    suspend fun materializeToCache(uri: Uri, suggestedName: String): File? = withContext(Dispatchers.IO) {
        if (uri.scheme == "file") {
            val f = uri.path?.let { File(it) }
            if (f != null && f.exists() && f.canRead()) return@withContext f
        }
        try {
            val safeName = suggestedName.replace(Regex("[\\\\/:*?\"<>|]"), "_").ifBlank { "document.bin" }
            val cacheDir = File(context.cacheDir, "viewer_cache").apply { mkdirs() }
            trimDirectory(cacheDir, maxFiles = 5, maxBytes = 40L * 1024L * 1024L)
            val target = File(cacheDir, "${uri.toString().hashCode().toUInt()}_$safeName")
            context.contentResolver.openInputStream(uri)?.use { input ->
                target.outputStream().use { output -> input.copyTo(output) }
            } ?: return@withContext null
            target
        } catch (_: Exception) {
            null
        }
    }

    /**
     * Automatically keeps F-Suite's cache lean:
     * - removes leftover update APKs
     * - caps viewer_cache to 5 files / 40 MB
     * - caps thumb_tmp to 15 MB
     * - removes orphan temp scan images older than 12 hours
     */
    suspend fun cleanupOldCaches() = withContext(Dispatchers.IO) {
        try {
            File(context.cacheDir, "updates").listFiles()?.forEach { it.delete() }
            trimDirectory(File(context.cacheDir, "viewer_cache"), maxFiles = 5, maxBytes = 40L * 1024L * 1024L)
            trimDirectory(File(context.cacheDir, "thumb_tmp"), maxFiles = 20, maxBytes = 15L * 1024L * 1024L)
            val cutoff = System.currentTimeMillis() - 12L * 60L * 60L * 1000L
            tempScansDir.listFiles()?.filter { it.lastModified() < cutoff }?.forEach { it.delete() }
        } catch (_: Exception) {
        }
    }

    suspend fun clearScanTempFiles() = withContext(Dispatchers.IO) {
        try {
            tempScansDir.listFiles()?.forEach { it.delete() }
        } catch (_: Exception) {
        }
    }

    suspend fun getCacheSizeBytes(): Long = withContext(Dispatchers.IO) {
        dirSize(context.cacheDir)
    }

    suspend fun clearAllCache(): Long = withContext(Dispatchers.IO) {
        listOf("updates", "viewer_cache", "thumb_tmp", "scan_pages").forEach { name ->
            File(context.cacheDir, name).listFiles()?.forEach { it.delete() }
        }
        dirSize(context.cacheDir)
    }

    private fun trimDirectory(dir: File, maxFiles: Int, maxBytes: Long) {
        if (!dir.exists()) return
        val files = dir.listFiles()?.filter { it.isFile }?.sortedByDescending { it.lastModified() } ?: return
        var runningBytes = 0L
        files.forEachIndexed { idx, f ->
            runningBytes += f.length()
            if (idx >= maxFiles || runningBytes > maxBytes) {
                f.delete()
            }
        }
    }

    private fun dirSize(dir: File): Long {
        if (!dir.exists()) return 0L
        var total = 0L
        dir.listFiles()?.forEach { f ->
            total += if (f.isDirectory) dirSize(f) else f.length()
        }
        return total
    }

    private fun queryDisplayNameAndSize(uri: Uri): Pair<String, Long> {
        var name = uri.lastPathSegment?.substringAfterLast('/') ?: "Document"
        var size = 0L
        if (uri.scheme == "file") {
            val f = uri.path?.let { File(it) }
            if (f != null) {
                name = f.name
                size = f.length()
            }
            return name to size
        }
        try {
            context.contentResolver.query(
                uri,
                arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE),
                null, null, null
            )?.use { c ->
                if (c.moveToFirst()) {
                    val nameIdx = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    val sizeIdx = c.getColumnIndex(OpenableColumns.SIZE)
                    if (nameIdx >= 0 && !c.isNull(nameIdx)) name = c.getString(nameIdx)
                    if (sizeIdx >= 0 && !c.isNull(sizeIdx)) size = c.getLong(sizeIdx)
                }
            }
        } catch (_: Exception) {
        }
        return name to size
    }

    private fun loadRecents(): List<DocItem> {
        val raw = prefs.getString("recents_json", null) ?: return emptyList()
        return try {
            val arr = JSONArray(raw)
            buildList {
                for (i in 0 until arr.length()) {
                    val obj = arr.getJSONObject(i)
                    add(
                        DocItem(
                            id = obj.optString("id"),
                            name = obj.optString("name", "Document"),
                            uriString = obj.optString("uri"),
                            mimeType = obj.optString("mime", "application/octet-stream"),
                            extension = obj.optString("ext"),
                            sizeBytes = obj.optLong("size", 0L),
                            lastModifiedMs = obj.optLong("mtime", 0L),
                            isInternalScan = false
                        )
                    )
                }
            }.filter { it.uriString.isNotBlank() }
        } catch (_: Exception) {
            emptyList()
        }
    }

    fun savePendingScanSession(pages: List<com.fsuite.app.scanner.ScannedPage>) {
        if (pages.isEmpty()) {
            clearPendingScanSession()
            return
        }
        val arr = JSONArray()
        pages.forEach { p ->
            arr.put(
                JSONObject()
                    .put("id", p.id)
                    .put("path", p.rawFile.absolutePath)
                    .put("tlx", p.quad.topLeft.x.toDouble())
                    .put("tly", p.quad.topLeft.y.toDouble())
                    .put("trx", p.quad.topRight.x.toDouble())
                    .put("try", p.quad.topRight.y.toDouble())
                    .put("brx", p.quad.bottomRight.x.toDouble())
                    .put("bry", p.quad.bottomRight.y.toDouble())
                    .put("blx", p.quad.bottomLeft.x.toDouble())
                    .put("bly", p.quad.bottomLeft.y.toDouble())
                    .put("aspect", p.quad.sourceAspect.toDouble())
                    .put("filter", p.filter.name)
                    .put("rot", p.rotationSteps)
                    .put("bri", p.brightness.toDouble())
                    .put("con", p.contrast.toDouble())
            )
        }
        prefs.edit().putString("pending_scan_session_v1", arr.toString()).apply()
    }

    fun loadPendingScanSession(): List<com.fsuite.app.scanner.ScannedPage> {
        val raw = prefs.getString("pending_scan_session_v1", null) ?: return emptyList()
        return try {
            val arr = JSONArray(raw)
            buildList {
                for (i in 0 until arr.length()) {
                    val o = arr.getJSONObject(i)
                    val f = File(o.optString("path"))
                    if (!f.exists() || f.length() <= 0L) continue
                    val quad = com.fsuite.app.scanner.DocQuad(
                        topLeft = android.graphics.PointF(o.optDouble("tlx", 0.0).toFloat(), o.optDouble("tly", 0.0).toFloat()),
                        topRight = android.graphics.PointF(o.optDouble("trx", 1.0).toFloat(), o.optDouble("try", 0.0).toFloat()),
                        bottomRight = android.graphics.PointF(o.optDouble("brx", 1.0).toFloat(), o.optDouble("bry", 1.0).toFloat()),
                        bottomLeft = android.graphics.PointF(o.optDouble("blx", 0.0).toFloat(), o.optDouble("bly", 1.0).toFloat()),
                        sourceAspect = o.optDouble("aspect", 0.75).toFloat()
                    )
                    val filter = try {
                        ScanFilter.valueOf(o.optString("filter", ScanFilter.ORIGINAL.name))
                    } catch (_: Exception) {
                        ScanFilter.ORIGINAL
                    }
                    add(
                        com.fsuite.app.scanner.ScannedPage(
                            id = o.optString("id", UUID.randomUUID().toString()),
                            rawFile = f,
                            quad = quad,
                            filter = filter,
                            rotationSteps = o.optInt("rot", 0),
                            brightness = o.optDouble("bri", 0.0).toFloat(),
                            contrast = o.optDouble("con", 0.0).toFloat()
                        )
                    )
                }
            }
        } catch (_: Exception) {
            emptyList()
        }
    }

    fun clearPendingScanSession() {
        prefs.edit().remove("pending_scan_session_v1").apply()
    }

    private fun saveRecents(items: List<DocItem>) {
        val arr = JSONArray()
        items.forEach { item ->
            arr.put(
                JSONObject()
                    .put("id", item.id)
                    .put("name", item.name)
                    .put("uri", item.uriString)
                    .put("mime", item.mimeType)
                    .put("ext", item.extension)
                    .put("size", item.sizeBytes)
                    .put("mtime", item.lastModifiedMs)
            )
        }
        prefs.edit().putString("recents_json", arr.toString()).apply()
    }

    private fun guessMimeType(name: String): String = when (extractExtension(name)) {
        "pdf" -> "application/pdf"
        "xlsx", "xlsm" -> "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"
        "xls" -> "application/vnd.ms-excel"
        "csv" -> "text/csv"
        "docx" -> "application/vnd.openxmlformats-officedocument.wordprocessingml.document"
        "doc" -> "application/msword"
        "pptx" -> "application/vnd.openxmlformats-officedocument.presentationml.presentation"
        "ppt" -> "application/vnd.ms-powerpoint"
        "txt", "md", "log" -> "text/plain"
        "json" -> "application/json"
        "xml" -> "application/xml"
        "html", "htm" -> "text/html"
        "zip" -> "application/zip"
        "jpg", "jpeg" -> "image/jpeg"
        "png" -> "image/png"
        "webp" -> "image/webp"
        else -> "application/octet-stream"
    }
}
