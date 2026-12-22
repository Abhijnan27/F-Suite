package com.fsuite.app.ui

import android.content.Context
import android.net.Uri
import android.os.Environment
import android.provider.MediaStore
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.CheckBox
import androidx.compose.material.icons.outlined.CheckBoxOutlineBlank
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.PictureAsPdf
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Slideshow
import androidx.compose.material.icons.outlined.TableChart
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.fsuite.app.model.DocItem
import com.fsuite.app.model.formatBytes
import com.fsuite.app.ui.theme.BrandVolt
import com.fsuite.app.ui.theme.BrandVoltDarkText
import com.fsuite.app.ui.theme.ExcelAccent
import com.fsuite.app.ui.theme.LocalExtendedColors
import com.fsuite.app.ui.theme.PdfAccent
import com.fsuite.app.ui.theme.SlidesAccent
import com.fsuite.app.ui.theme.WordAccent
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

enum class PickerFileType(
    val title: String,
    val emptyLabel: String,
    val extensions: Set<String>,
    val mimeTypes: Array<String>,
    val accent: Color
) {
    PDF(
        title = "Select PDF",
        emptyLabel = "No PDF files found on device",
        extensions = setOf("pdf"),
        mimeTypes = arrayOf("application/pdf"),
        accent = PdfAccent
    ),
    WORD(
        title = "Select Word File",
        emptyLabel = "No Word (.docx / .doc) files found",
        extensions = setOf("docx", "doc", "txt", "md", "rtf"),
        mimeTypes = arrayOf(
            "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
            "application/msword",
            "text/plain",
            "text/markdown",
            "application/rtf"
        ),
        accent = WordAccent
    ),
    PPT(
        title = "Select PowerPoint",
        emptyLabel = "No PPT (.pptx / .ppt) files found",
        extensions = setOf("pptx", "ppt"),
        mimeTypes = arrayOf(
            "application/vnd.openxmlformats-officedocument.presentationml.presentation",
            "application/vnd.ms-powerpoint"
        ),
        accent = SlidesAccent
    ),
    EXCEL(
        title = "Select Excel / CSV",
        emptyLabel = "No Excel (.xlsx / .csv) files found",
        extensions = setOf("xlsx", "xls", "csv", "tsv"),
        mimeTypes = arrayOf(
            "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
            "application/vnd.ms-excel",
            "text/csv",
            "text/tab-separated-values"
        ),
        accent = ExcelAccent
    )
}

data class DeviceFileEntry(
    val uriString: String,
    val name: String,
    val folderLabel: String,
    val sizeBytes: Long,
    val lastModifiedMs: Long,
    val extension: String
)

suspend fun queryMatchingDeviceFiles(
    context: Context,
    type: PickerFileType,
    appScansDir: File,
    indexedDocs: List<DocItem>
): List<DeviceFileEntry> = withContext(Dispatchers.IO) {
    val map = LinkedHashMap<String, DeviceFileEntry>()
    val seenKeys = HashSet<String>()

    fun addEntry(entry: DeviceFileEntry) {
        val ext = entry.extension.lowercase(Locale.US)
        if (ext !in type.extensions) return
        val dedupeKey = "${entry.name.lowercase(Locale.US)}|${entry.sizeBytes}"
        if (!seenKeys.add(dedupeKey)) return
        map[entry.uriString] = entry
    }

    // 1. F-Suite internal scans folder (Documents/F-Suite)
    try {
        appScansDir.listFiles()?.forEach { f ->
            if (f.isFile && f.length() > 0) {
                addEntry(
                    DeviceFileEntry(
                        uriString = Uri.fromFile(f).toString(),
                        name = f.name,
                        folderLabel = "F-Suite",
                        sizeBytes = f.length(),
                        lastModifiedMs = f.lastModified(),
                        extension = f.extension.lowercase(Locale.US)
                    )
                )
            }
        }
    } catch (_: Exception) {}

    // 2. Previously opened / indexed vault documents (keeps persisted SAF URIs!)
    indexedDocs.forEach { d ->
        addEntry(
            DeviceFileEntry(
                uriString = d.uriString,
                name = d.name,
                folderLabel = if (d.isInternalScan) "F-Suite" else "Recent",
                sizeBytes = d.sizeBytes,
                lastModifiedMs = d.lastModifiedMs,
                extension = d.extension.lowercase(Locale.US)
            )
        )
    }

    // 3. Query Android MediaStore strictly for matching extensions
    try {
        val collection = MediaStore.Files.getContentUri("external")
        val projection = arrayOf(
            MediaStore.Files.FileColumns._ID,
            MediaStore.Files.FileColumns.DISPLAY_NAME,
            MediaStore.Files.FileColumns.SIZE,
            MediaStore.Files.FileColumns.DATE_MODIFIED,
            MediaStore.Files.FileColumns.RELATIVE_PATH
        )
        val extClauses = type.extensions.joinToString(" OR ") { "LOWER(${MediaStore.Files.FileColumns.DISPLAY_NAME}) LIKE ?" }
        val extArgs = type.extensions.map { "%.$it" }.toTypedArray()
        val sortOrder = "${MediaStore.Files.FileColumns.DATE_MODIFIED} DESC"

        context.contentResolver.query(collection, projection, extClauses, extArgs, sortOrder)?.use { cursor ->
            val idCol = cursor.getColumnIndexOrThrow(MediaStore.Files.FileColumns._ID)
            val nameCol = cursor.getColumnIndexOrThrow(MediaStore.Files.FileColumns.DISPLAY_NAME)
            val sizeCol = cursor.getColumnIndexOrThrow(MediaStore.Files.FileColumns.SIZE)
            val modCol = cursor.getColumnIndexOrThrow(MediaStore.Files.FileColumns.DATE_MODIFIED)
            val pathCol = cursor.getColumnIndex(MediaStore.Files.FileColumns.RELATIVE_PATH)

            while (cursor.moveToNext()) {
                val id = cursor.getLong(idCol)
                val name = cursor.getString(nameCol) ?: continue
                val size = cursor.getLong(sizeCol)
                val modMs = cursor.getLong(modCol) * 1000L
                val relPath = if (pathCol >= 0) (cursor.getString(pathCol) ?: "").trimEnd('/') else ""
                val folder = relPath.substringAfterLast('/').ifBlank { "Storage" }
                val ext = name.substringAfterLast('.', "").lowercase(Locale.US)
                val contentUri = Uri.withAppendedPath(collection, id.toString())
                addEntry(
                    DeviceFileEntry(
                        uriString = contentUri.toString(),
                        name = name,
                        folderLabel = folder,
                        sizeBytes = size,
                        lastModifiedMs = modMs,
                        extension = ext
                    )
                )
            }
        }
    } catch (_: Exception) {}

    // 4. Also scan common public folders directly (works when storage read permission is granted)
    val dirs = listOf(
        Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS),
        Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOCUMENTS)
    )
    dirs.forEach { root ->
        try {
            if (root != null && root.exists() && root.canRead()) {
                root.walkTopDown().maxDepth(3).forEach { f ->
                    if (f.isFile && f.length() > 0 && f.extension.lowercase(Locale.US) in type.extensions) {
                        addEntry(
                            DeviceFileEntry(
                                uriString = Uri.fromFile(f).toString(),
                                name = f.name,
                                folderLabel = f.parentFile?.name ?: "Storage",
                                sizeBytes = f.length(),
                                lastModifiedMs = f.lastModified(),
                                extension = f.extension.lowercase(Locale.US)
                            )
                        )
                    }
                }
            }
        } catch (_: Exception) {}
    }

    map.values.sortedByDescending { it.lastModifiedMs }
}

@Composable
fun DeviceFilePickerScreen(
    fileType: PickerFileType,
    toolTitle: String,
    multiSelect: Boolean = false,
    minSelection: Int = 2,
    appScansDir: File,
    indexedDocs: List<DocItem>,
    onFilePicked: (Uri) -> Unit = {},
    onFilesPicked: (List<Uri>) -> Unit = {},
    onBrowseSystem: () -> Unit,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val colors = MaterialTheme.colorScheme
    val ext = LocalExtendedColors.current
    val density = LocalDensity.current

    var isLoading by remember { mutableStateOf(true) }
    var files by remember { mutableStateOf<List<DeviceFileEntry>>(emptyList()) }
    var query by remember { mutableStateOf("") }
    val selectedUris = remember { mutableStateListOf<String>() }

    LaunchedEffect(fileType) {
        isLoading = true
        files = queryMatchingDeviceFiles(context, fileType, appScansDir, indexedDocs)
        isLoading = false
    }

    val filtered = remember(files, query) {
        val q = query.trim().lowercase(Locale.US)
        if (q.isEmpty()) files else files.filter {
            it.name.lowercase(Locale.US).contains(q) || it.folderLabel.lowercase(Locale.US).contains(q)
        }
    }

    val dateFmt = remember { SimpleDateFormat("MMM d, yyyy", Locale.US) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.background)
    ) {
        // Header
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(colors.background)
                .statusBarsPadding()
                .padding(horizontal = 6.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onBack, modifier = Modifier.size(40.dp)) {
                Icon(Icons.AutoMirrored.Outlined.ArrowBack, "Back", tint = colors.onBackground)
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = toolTitle,
                    color = colors.onBackground,
                    fontSize = with(density) { 16.dp.toSp() },
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1
                )
                Text(
                    text = fileType.title,
                    color = ext.subtleValueText,
                    fontSize = with(density) { 11.dp.toSp() },
                    maxLines = 1
                )
            }
            TextButton(onClick = onBrowseSystem) {
                Icon(Icons.Outlined.FolderOpen, null, tint = colors.onSurface, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(4.dp))
                Text(
                    text = "Browse",
                    color = colors.onSurface,
                    fontSize = with(density) { 12.dp.toSp() },
                    fontWeight = FontWeight.Medium
                )
            }
        }
        HorizontalDivider(color = ext.dividerColor)

        // Search box
        OutlinedTextField(
            value = query,
            onValueChange = { query = it },
            placeholder = {
                Text(
                    "Search ${fileType.extensions.joinToString(" / ") { ".$it" }}",
                    fontSize = with(density) { 12.5.dp.toSp() }
                )
            },
            leadingIcon = { Icon(Icons.Outlined.Search, null, tint = ext.subtleValueText, modifier = Modifier.size(18.dp)) },
            singleLine = true,
            shape = RoundedCornerShape(12.dp),
            colors = OutlinedTextFieldDefaults.colors(
                focusedBorderColor = if (ext.isDark) BrandVolt else Color(0xFF0F172A),
                unfocusedBorderColor = ext.cardBorder
            ),
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 10.dp)
        )

        when {
            isLoading -> {
                Box(modifier = Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(color = BrandVolt, strokeWidth = 3.dp, modifier = Modifier.size(28.dp))
                }
            }
            filtered.isEmpty() -> {
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .padding(horizontal = 28.dp),
                    verticalArrangement = Arrangement.Center,
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text(
                        text = fileType.emptyLabel,
                        color = colors.onSurface,
                        fontSize = with(density) { 14.dp.toSp() },
                        fontWeight = FontWeight.SemiBold,
                        textAlign = TextAlign.Center
                    )
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = "Tap below to choose from any folder on your phone.",
                        color = ext.subtleValueText,
                        fontSize = with(density) { 12.dp.toSp() },
                        textAlign = TextAlign.Center
                    )
                    Spacer(Modifier.height(14.dp))
                    Button(
                        onClick = onBrowseSystem,
                        shape = RoundedCornerShape(12.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = BrandVolt, contentColor = BrandVoltDarkText)
                    ) {
                        Icon(Icons.Outlined.FolderOpen, null, modifier = Modifier.size(17.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Browse Storage", fontWeight = FontWeight.Bold, fontSize = with(density) { 13.dp.toSp() })
                    }
                }
            }
            else -> {
                LazyColumn(
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                    contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    items(filtered, key = { it.uriString }) { entry ->
                        val isSelected = selectedUris.contains(entry.uriString)
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(colors.surface)
                                .border(
                                    width = if (isSelected) 1.5.dp else 1.dp,
                                    color = if (isSelected) BrandVolt else ext.cardBorder,
                                    shape = RoundedCornerShape(12.dp)
                                )
                                .clickable {
                                    if (multiSelect) {
                                        if (isSelected) selectedUris.remove(entry.uriString)
                                        else selectedUris.add(entry.uriString)
                                    } else {
                                        onFilePicked(Uri.parse(entry.uriString))
                                    }
                                }
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(38.dp)
                                    .clip(RoundedCornerShape(9.dp))
                                    .background(fileType.accent.copy(alpha = 0.13f)),
                                contentAlignment = Alignment.Center
                            ) {
                                val icon = when (fileType) {
                                    PickerFileType.PDF -> Icons.Outlined.PictureAsPdf
                                    PickerFileType.WORD -> Icons.Outlined.Description
                                    PickerFileType.PPT -> Icons.Outlined.Slideshow
                                    PickerFileType.EXCEL -> Icons.Outlined.TableChart
                                }
                                Icon(icon, null, tint = fileType.accent, modifier = Modifier.size(20.dp))
                            }
                            Spacer(Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = entry.name,
                                    color = colors.onSurface,
                                    fontSize = with(density) { 13.dp.toSp() },
                                    fontWeight = FontWeight.Medium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Spacer(Modifier.height(2.dp))
                                Text(
                                    text = "${entry.folderLabel}  •  ${formatBytes(entry.sizeBytes)}  •  ${dateFmt.format(Date(entry.lastModifiedMs))}",
                                    color = ext.subtleValueText,
                                    fontSize = with(density) { 11.dp.toSp() },
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            if (multiSelect) {
                                Spacer(Modifier.width(6.dp))
                                Icon(
                                    imageVector = if (isSelected) Icons.Outlined.CheckBox else Icons.Outlined.CheckBoxOutlineBlank,
                                    contentDescription = null,
                                    tint = if (isSelected) ext.accentInteractive else ext.subtleValueText,
                                    modifier = Modifier.size(22.dp)
                                )
                            }
                        }
                    }
                }
            }
        }

        if (multiSelect) {
            HorizontalDivider(color = ext.dividerColor)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(colors.surface)
                    .navigationBarsPadding()
                    .padding(horizontal = 16.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = "${selectedUris.size} selected",
                    color = colors.onSurface,
                    fontSize = with(density) { 13.dp.toSp() },
                    fontWeight = FontWeight.Medium
                )
                Button(
                    onClick = { onFilesPicked(selectedUris.map { Uri.parse(it) }) },
                    enabled = selectedUris.size >= minSelection,
                    shape = RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = BrandVolt, contentColor = BrandVoltDarkText)
                ) {
                    Text(
                        text = "Continue (${selectedUris.size})",
                        fontWeight = FontWeight.Bold,
                        fontSize = with(density) { 13.dp.toSp() }
                    )
                }
            }
        } else {
            Spacer(Modifier.navigationBarsPadding())
        }
    }
}
