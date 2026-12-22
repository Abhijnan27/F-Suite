package com.fsuite.app.ui

import androidx.compose.foundation.Image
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Compress
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.DocumentScanner
import androidx.compose.material.icons.outlined.DriveFileRenameOutline
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.MergeType
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.PhotoLibrary
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.outlined.SystemUpdate
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import com.fsuite.app.scanner.PdfThumbResult
import com.fsuite.app.scanner.PdfThumbnailCache
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.fsuite.app.BuildConfig
import com.fsuite.app.data.AppThemeMode
import com.fsuite.app.data.CameraQuality
import com.fsuite.app.data.FSuiteSettings
import com.fsuite.app.data.FileSortOrder
import com.fsuite.app.data.PdfPageSize
import com.fsuite.app.data.ScanFilter
import com.fsuite.app.data.ScanLook
import com.fsuite.app.model.DocCategory
import com.fsuite.app.model.DocItem
import com.fsuite.app.ui.theme.BrandVolt
import com.fsuite.app.ui.theme.BrandVoltDarkText
import com.fsuite.app.ui.theme.ExcelAccent
import com.fsuite.app.ui.theme.LocalExtendedColors
import com.fsuite.app.ui.theme.PdfAccent
import com.fsuite.app.ui.theme.SlidesAccent
import com.fsuite.app.ui.theme.WordAccent
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun HomeScreen(
    documents: List<DocItem>,
    onStartScan: () -> Unit,
    onPhotosToPdf: () -> Unit,
    onMergePdfs: () -> Unit,
    onCompressPdf: (DocItem?) -> Unit,
    onEditPdf: (DocItem) -> Unit,
    onOpenAnyFile: () -> Unit,
    onOpenDoc: (DocItem) -> Unit,
    onShareDoc: (DocItem) -> Unit,
    onRenameDoc: (DocItem, String) -> Unit,
    onDeleteDoc: (DocItem) -> Unit,
    onSeeAllFiles: () -> Unit
) {
    val colors = MaterialTheme.colorScheme
    val ext = LocalExtendedColors.current
    var selectedCategory by remember { mutableStateOf(DocCategory.ALL) }

    val createdDocs = remember(documents) { documents.filter { it.isInternalScan } }
    val recentDocs = remember(documents) { documents.filter { !it.isInternalScan } }
    var activeSection by remember { mutableStateOf(0) } // 0 = Created, 1 = Recent

    val activeList = remember(createdDocs, recentDocs, activeSection, selectedCategory) {
        if (activeSection == 0) createdDocs
        else if (selectedCategory == DocCategory.ALL) recentDocs
        else recentDocs.filter { it.category == selectedCategory }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.background)
    ) {
        // Pinned solid top header so scrolled content never collides with status bar
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(colors.background)
                .statusBarsPadding()
                .padding(horizontal = 20.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(Color(0xFF0D1015)),
                contentAlignment = Alignment.Center
            ) {
                androidx.compose.foundation.Image(
                    painter = androidx.compose.ui.res.painterResource(id = com.fsuite.app.R.drawable.ic_launcher_foreground),
                    contentDescription = "F-Suite logo",
                    modifier = Modifier.size(38.dp)
                )
            }
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "F-Suite",
                    color = colors.onBackground,
                    fontSize = 20.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = (-0.4).sp,
                    maxLines = 1,
                    softWrap = false
                )
                Text(
                    text = "Scan & read any file",
                    color = ext.subtleValueText,
                    fontSize = 12.sp,
                    maxLines = 1,
                    softWrap = false
                )
            }
            Spacer(Modifier.width(10.dp))
            Row(
                modifier = Modifier
                    .clip(RoundedCornerShape(12.dp))
                    .background(colors.surface)
                    .border(1.dp, ext.cardBorder, RoundedCornerShape(12.dp))
                    .clickable { onOpenAnyFile() }
                    .padding(horizontal = 13.dp, vertical = 9.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    imageVector = Icons.Outlined.FolderOpen,
                    contentDescription = "Open file",
                    tint = colors.onSurface,
                    modifier = Modifier.size(16.dp)
                )
                Spacer(Modifier.width(6.dp))
                Text(
                    text = "Open",
                    color = colors.onSurface,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    softWrap = false
                )
            }
        }

        LazyColumn(
            modifier = Modifier.weight(1f).fillMaxWidth(),
            contentPadding = PaddingValues(top = 6.dp, bottom = 24.dp)
        ) {
            // Ultra-compact sleek Scan banner (~78dp tall — leaves tons of space for files!)
            item {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp)
                        .clip(RoundedCornerShape(18.dp))
                        .background(if (ext.isDark) Color(0xFF161B15) else Color(0xFF11151B))
                        .border(
                            width = 1.dp,
                            color = if (ext.isDark) BrandVolt.copy(alpha = 0.25f) else Color.Transparent,
                            shape = RoundedCornerShape(18.dp)
                        )
                        .clickable { onStartScan() }
                        .padding(horizontal = 18.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Scan document",
                            color = Color.White,
                            fontSize = 16.5.sp,
                            fontWeight = FontWeight.Bold,
                            letterSpacing = (-0.25).sp,
                            maxLines = 1,
                            softWrap = false
                        )
                        Spacer(Modifier.height(2.dp))
                        Text(
                            text = "Auto-crop  •  Natural PDF",
                            color = Color(0xFFA1ACBD),
                            fontSize = 12.sp,
                            maxLines = 1,
                            softWrap = false
                        )
                    }
                    Spacer(Modifier.width(12.dp))
                    Box(
                        modifier = Modifier
                            .size(44.dp)
                            .clip(RoundedCornerShape(13.dp))
                            .background(BrandVolt),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.DocumentScanner,
                            contentDescription = "Scan document",
                            tint = BrandVoltDarkText,
                            modifier = Modifier.size(22.dp)
                        )
                    }
                }
            }

            // PDF Power Tools row
            item {
                Spacer(Modifier.height(14.dp))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp),
                    horizontalArrangement = Arrangement.spacedBy(9.dp)
                ) {
                    QuickTypeCard("Photos", WordAccent, Icons.Outlined.PhotoLibrary, Modifier.weight(1f)) { onPhotosToPdf() }
                    QuickTypeCard("Merge", SlidesAccent, Icons.Outlined.MergeType, Modifier.weight(1f)) { onMergePdfs() }
                    QuickTypeCard("Compress", ExcelAccent, Icons.Outlined.Compress, Modifier.weight(1f)) { onCompressPdf(null) }
                    QuickTypeCard("Open", PdfAccent, Icons.Outlined.FolderOpen, Modifier.weight(1f)) { onOpenAnyFile() }
                }
            }

            // Segmented Created vs Recent switcher
            item {
                Spacer(Modifier.height(18.dp))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(12.dp))
                            .background(colors.surfaceVariant)
                            .padding(3.dp),
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        listOf("Created (${createdDocs.size})", "Recent (${recentDocs.size})").forEachIndexed { idx, label ->
                            val selected = activeSection == idx
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(9.dp))
                                    .background(
                                        when {
                                            selected && ext.isDark -> BrandVolt
                                            selected -> colors.surface
                                            else -> Color.Transparent
                                        }
                                    )
                                    .clickable { activeSection = idx }
                                    .padding(horizontal = 14.dp, vertical = 7.dp)
                            ) {
                                Text(
                                    text = label,
                                    color = when {
                                        selected && ext.isDark -> BrandVoltDarkText
                                        selected -> colors.onSurface
                                        else -> ext.subtleValueText
                                    },
                                    fontSize = 12.5.sp,
                                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                                    maxLines = 1,
                                    softWrap = false
                                )
                            }
                        }
                    }
                    if (documents.isNotEmpty()) {
                        Text(
                            text = "See all",
                            color = ext.accentInteractive,
                            fontSize = 12.5.sp,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.clickable { onSeeAllFiles() }
                        )
                    }
                }

                // Category filter chips only when viewing Recent external files
                if (activeSection == 1) {
                    Spacer(Modifier.height(10.dp))
                    LazyRow(
                        contentPadding = PaddingValues(horizontal = 20.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        items(
                            listOf(
                                DocCategory.ALL,
                                DocCategory.PDF,
                                DocCategory.EXCEL,
                                DocCategory.WORD,
                                DocCategory.SLIDES,
                                DocCategory.TEXT,
                                DocCategory.IMAGE,
                                DocCategory.ARCHIVE
                            )
                        ) { cat ->
                            val selected = cat == selectedCategory
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(
                                        when {
                                            selected && ext.isDark -> BrandVolt
                                            selected -> Color(0xFF0F172A)
                                            else -> colors.surface
                                        }
                                    )
                                    .border(
                                        width = 1.dp,
                                        color = if (selected) Color.Transparent else ext.cardBorder,
                                        shape = RoundedCornerShape(10.dp)
                                    )
                                    .clickable { selectedCategory = cat }
                                    .padding(horizontal = 12.dp, vertical = 6.dp)
                            ) {
                                Text(
                                    text = cat.label,
                                    color = when {
                                        selected && ext.isDark -> BrandVoltDarkText
                                        selected -> Color.White
                                        else -> colors.onSurface
                                    },
                                    fontSize = 12.sp,
                                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                                    maxLines = 1,
                                    softWrap = false
                                )
                            }
                        }
                    }
                }
                Spacer(Modifier.height(12.dp))
            }

            if (activeList.isEmpty()) {
                item {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 20.dp)
                            .clip(RoundedCornerShape(18.dp))
                            .background(colors.surface)
                            .border(1.dp, ext.cardBorder, RoundedCornerShape(18.dp))
                            .padding(horizontal = 22.dp, vertical = 22.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Box(
                            modifier = Modifier
                                .size(44.dp)
                                .clip(RoundedCornerShape(13.dp))
                                .background(colors.surfaceVariant),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = if (activeSection == 0) Icons.Outlined.DocumentScanner else Icons.Outlined.FolderOpen,
                                contentDescription = null,
                                tint = ext.subtleValueText,
                                modifier = Modifier.size(21.dp)
                            )
                        }
                        Spacer(Modifier.height(10.dp))
                        Text(
                            text = if (activeSection == 0) "No scans created yet"
                            else if (selectedCategory == DocCategory.ALL) "No recent files yet"
                            else "No ${selectedCategory.label} files yet",
                            color = colors.onSurface,
                            fontSize = 14.5.sp,
                            fontWeight = FontWeight.SemiBold,
                            textAlign = TextAlign.Center
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = if (activeSection == 0) "Tap Scan to create a crisp, auto-cropped PDF."
                            else "Open any PDF, Excel, Word, or file to keep it handy.",
                            color = ext.subtleValueText,
                            fontSize = 12.5.sp,
                            textAlign = TextAlign.Center
                        )
                        Spacer(Modifier.height(14.dp))
                        Button(
                            onClick = if (activeSection == 0) onStartScan else onOpenAnyFile,
                            shape = RoundedCornerShape(12.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = BrandVolt,
                                contentColor = BrandVoltDarkText
                            ),
                            contentPadding = PaddingValues(horizontal = 20.dp, vertical = 10.dp)
                        ) {
                            Text(
                                text = if (activeSection == 0) "Scan now" else "Open file",
                                fontWeight = FontWeight.SemiBold,
                                fontSize = 13.sp,
                                maxLines = 1,
                                softWrap = false
                            )
                        }
                    }
                }
            } else {
                items(activeList.take(25), key = { it.id }) { doc ->
                    if (doc.category == DocCategory.PDF) {
                        PdfVisualCard(
                            doc = doc,
                            onClick = { onOpenDoc(doc) },
                            onShare = { onShareDoc(doc) },
                            onEdit = { onEditPdf(doc) },
                            onCompress = { onCompressPdf(doc) },
                            onRename = { newName -> onRenameDoc(doc, newName) },
                            onDelete = { onDeleteDoc(doc) }
                        )
                    } else {
                        DocumentListRow(
                            doc = doc,
                            onClick = { onOpenDoc(doc) },
                            onShare = { onShareDoc(doc) },
                            onRename = { newName -> onRenameDoc(doc, newName) },
                            onDelete = { onDeleteDoc(doc) }
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun FilesVaultScreen(
    documents: List<DocItem>,
    onOpenAnyFile: () -> Unit,
    onOpenDoc: (DocItem) -> Unit,
    onShareDoc: (DocItem) -> Unit,
    onRenameDoc: (DocItem, String) -> Unit,
    onDeleteDoc: (DocItem) -> Unit
) {
    val colors = MaterialTheme.colorScheme
    val ext = LocalExtendedColors.current
    var query by remember { mutableStateOf("") }
    var sortOrder by remember { mutableStateOf(FileSortOrder.DATE_DESC) }

    val sorted = remember(documents, query, sortOrder) {
        val q = query.trim().lowercase(Locale.US)
        val base = if (q.isEmpty()) documents else documents.filter {
            it.name.lowercase(Locale.US).contains(q) || it.extension.lowercase(Locale.US).contains(q)
        }
        when (sortOrder) {
            FileSortOrder.DATE_DESC -> base.sortedByDescending { it.lastModifiedMs }
            FileSortOrder.NAME_ASC -> base.sortedBy { it.name.lowercase(Locale.US) }
            FileSortOrder.SIZE_DESC -> base.sortedByDescending { it.sizeBytes }
            FileSortOrder.TYPE -> base.sortedBy { it.category.label }
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.background)
    ) {
        // Solid pinned header
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(colors.background)
                .statusBarsPadding()
                .padding(horizontal = 20.dp, vertical = 14.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Files",
                        color = colors.onBackground,
                        fontSize = 24.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = (-0.4).sp
                    )
                    Text(
                        text = if (documents.size == 1) "1 document" else "${documents.size} documents",
                        color = ext.subtleValueText,
                        fontSize = 12.5.sp
                    )
                }
                Button(
                    onClick = onOpenAnyFile,
                    shape = RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = if (ext.isDark) BrandVolt else Color(0xFF0F172A),
                        contentColor = if (ext.isDark) BrandVoltDarkText else Color.White
                    ),
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 9.dp)
                ) {
                    Icon(Icons.Outlined.Add, null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(5.dp))
                    Text("Browse", fontWeight = FontWeight.SemiBold, fontSize = 13.sp, maxLines = 1, softWrap = false)
                }
            }

            Spacer(Modifier.height(14.dp))

            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                placeholder = { Text("Search files...", fontSize = 13.5.sp, color = ext.subtleValueText) },
                leadingIcon = {
                    Icon(Icons.Outlined.Search, null, tint = ext.subtleValueText, modifier = Modifier.size(18.dp))
                },
                singleLine = true,
                shape = RoundedCornerShape(13.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = if (ext.isDark) BrandVolt else Color(0xFF0F172A),
                    unfocusedBorderColor = ext.cardBorder,
                    focusedContainerColor = colors.surface,
                    unfocusedContainerColor = colors.surface
                ),
                modifier = Modifier.fillMaxWidth()
            )

            Spacer(Modifier.height(12.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                FileSortOrder.entries.forEach { order ->
                    val selected = sortOrder == order
                    val shortLabel = when (order) {
                        FileSortOrder.DATE_DESC -> "Newest"
                        FileSortOrder.NAME_ASC -> "Name"
                        FileSortOrder.SIZE_DESC -> "Size"
                        FileSortOrder.TYPE -> "Type"
                    }
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(10.dp))
                            .background(
                                when {
                                    selected && ext.isDark -> BrandVolt
                                    selected -> Color(0xFF0F172A)
                                    else -> colors.surface
                                }
                            )
                            .border(1.dp, if (selected) Color.Transparent else ext.cardBorder, RoundedCornerShape(10.dp))
                            .clickable { sortOrder = order }
                            .padding(vertical = 7.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = shortLabel,
                            color = when {
                                selected && ext.isDark -> BrandVoltDarkText
                                selected -> Color.White
                                else -> colors.onSurface
                            },
                            fontSize = 12.sp,
                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                            maxLines = 1,
                            softWrap = false
                        )
                    }
                }
            }
        }

        if (sorted.isEmpty()) {
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .padding(horizontal = 24.dp),
                contentAlignment = Alignment.Center
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Box(
                        modifier = Modifier
                            .size(56.dp)
                            .clip(RoundedCornerShape(16.dp))
                            .background(colors.surface)
                            .border(1.dp, ext.cardBorder, RoundedCornerShape(16.dp)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.FolderOpen,
                            contentDescription = null,
                            tint = ext.subtleValueText,
                            modifier = Modifier.size(26.dp)
                        )
                    }
                    Spacer(Modifier.height(14.dp))
                    Text(
                        text = if (query.isBlank()) "No files yet" else "No matches found",
                        color = colors.onBackground,
                        fontSize = 15.5.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = if (query.isBlank()) "Scanned PDFs and opened files appear here."
                        else "Try another file name or extension.",
                        color = ext.subtleValueText,
                        fontSize = 13.sp,
                        textAlign = TextAlign.Center
                    )
                }
            }
        } else {
            LazyColumn(
                modifier = Modifier.weight(1f).fillMaxWidth(),
                contentPadding = PaddingValues(top = 4.dp, bottom = 20.dp)
            ) {
                items(sorted, key = { it.id }) { doc ->
                    DocumentListRow(
                        doc = doc,
                        onClick = { onOpenDoc(doc) },
                        onShare = { onShareDoc(doc) },
                        onRename = { newName -> onRenameDoc(doc, newName) },
                        onDelete = { onDeleteDoc(doc) }
                    )
                }
            }
        }
    }
}

@Composable
fun SettingsScreen(
    settings: FSuiteSettings,
    isCheckingUpdate: Boolean,
    updateStatusMessage: String?,
    onUpdateSettings: ((FSuiteSettings) -> FSuiteSettings) -> Unit,
    onCheckUpdates: () -> Unit
) {
    val colors = MaterialTheme.colorScheme
    val ext = LocalExtendedColors.current

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.background)
    ) {
        // Solid pinned header
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(colors.background)
                .statusBarsPadding()
                .padding(horizontal = 20.dp, vertical = 14.dp)
        ) {
            Text(
                text = "Settings",
                color = colors.onBackground,
                fontSize = 24.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = (-0.4).sp
            )
            Text(
                text = "F-Suite v${BuildConfig.VERSION_NAME}",
                color = ext.subtleValueText,
                fontSize = 12.5.sp
            )
        }

        LazyColumn(
            modifier = Modifier.weight(1f).fillMaxWidth(),
            contentPadding = PaddingValues(bottom = 28.dp)
        ) {
            item {
                SectionTitle("Appearance")
                SettingsCard {
                    SettingsToggleRow(
                        title = "Dark mode",
                        subtitle = "Switch between light and dark themes",
                        checked = settings.themeMode == AppThemeMode.DARK
                    ) { isDark ->
                        onUpdateSettings { it.copy(themeMode = if (isDark) AppThemeMode.DARK else AppThemeMode.LIGHT) }
                    }
                }
            }

            item {
                SectionTitle("Scanner")
                SettingsCard {
                    SettingsToggleRow(
                        title = "Auto-scan",
                        subtitle = "Detect page edges and snap when steady",
                        checked = settings.autoScanEnabled
                    ) { v -> onUpdateSettings { it.copy(autoScanEnabled = v) } }
                    HorizontalDivider(color = ext.dividerColor, modifier = Modifier.padding(horizontal = 16.dp))
                    SettingsToggleRow(
                        title = "HDR boost",
                        subtitle = "Cleaner text in bright or uneven light",
                        checked = settings.hdrBoostEnabled
                    ) { v -> onUpdateSettings { it.copy(hdrBoostEnabled = v) } }
                    HorizontalDivider(color = ext.dividerColor, modifier = Modifier.padding(horizontal = 16.dp))
                    SettingsToggleRow(
                        title = "Stabilization",
                        subtitle = "Sharper scans when shooting handheld",
                        checked = settings.oisEnabled
                    ) { v -> onUpdateSettings { it.copy(oisEnabled = v) } }
                    HorizontalDivider(color = ext.dividerColor, modifier = Modifier.padding(horizontal = 16.dp))
                    SettingsToggleRow(
                        title = "Grid guide",
                        subtitle = "Show a subtle alignment grid on camera",
                        checked = settings.showGridOverlay
                    ) { v -> onUpdateSettings { it.copy(showGridOverlay = v) } }
                    HorizontalDivider(color = ext.dividerColor, modifier = Modifier.padding(horizontal = 16.dp))
                    SettingsToggleRow(
                        title = "Vibration",
                        subtitle = "Light haptic tap when a page is saved",
                        checked = settings.hapticFeedback
                    ) { v -> onUpdateSettings { it.copy(hapticFeedback = v) } }
                }
            }

            item {
                SectionTitle("Defaults")
                SettingsCard {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Text("Scan look", color = colors.onSurface, fontSize = 13.5.sp, fontWeight = FontWeight.Medium)
                        Text(
                            text = if (settings.scanLook == ScanLook.NATURAL)
                                "Natural keeps 100% original color with zero auto-brightening."
                            else "Enhanced removes shadows and brightens paper.",
                            color = ext.subtleValueText,
                            fontSize = 11.5.sp
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            ScanLook.entries.forEach { look ->
                                SegmentedChip(
                                    label = look.label,
                                    selected = settings.scanLook == look,
                                    isDark = ext.isDark,
                                    modifier = Modifier.weight(1f)
                                ) { onUpdateSettings { it.copy(scanLook = look) } }
                            }
                        }

                        Spacer(Modifier.height(2.dp))
                        Text("Scan filter", color = colors.onSurface, fontSize = 13.5.sp, fontWeight = FontWeight.Medium)
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            ScanFilter.entries.forEach { f ->
                                val selected = settings.defaultFilter == f
                                SegmentedChip(
                                    label = f.shortLabel,
                                    selected = selected,
                                    isDark = ext.isDark,
                                    modifier = Modifier.weight(1f)
                                ) { onUpdateSettings { it.copy(defaultFilter = f) } }
                            }
                        }

                        Spacer(Modifier.height(2.dp))
                        Text("PDF page size", color = colors.onSurface, fontSize = 13.5.sp, fontWeight = FontWeight.Medium)
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            PdfPageSize.entries.forEach { sz ->
                                SegmentedChip(
                                    label = if (sz == PdfPageSize.FIT_IMAGE) "Fit" else sz.label,
                                    selected = settings.defaultPageSize == sz,
                                    isDark = ext.isDark,
                                    modifier = Modifier.weight(1f)
                                ) { onUpdateSettings { it.copy(defaultPageSize = sz) } }
                            }
                        }

                        Spacer(Modifier.height(2.dp))
                        Text("Camera quality", color = colors.onSurface, fontSize = 13.5.sp, fontWeight = FontWeight.Medium)
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            CameraQuality.entries.forEach { q ->
                                SegmentedChip(
                                    label = q.label.substringBefore(" "),
                                    selected = settings.cameraQuality == q,
                                    isDark = ext.isDark,
                                    modifier = Modifier.weight(1f)
                                ) { onUpdateSettings { it.copy(cameraQuality = q) } }
                            }
                        }
                    }
                }
            }

            item {
                SectionTitle("Updates")
                SettingsCard {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable(enabled = !isCheckingUpdate) { onCheckUpdates() }
                            .padding(16.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            modifier = Modifier
                                .size(40.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .background(if (ext.isDark) BrandVolt.copy(alpha = 0.14f) else Color(0xFF0F172A)),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.SystemUpdate,
                                contentDescription = null,
                                tint = BrandVolt,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                        Spacer(Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = if (isCheckingUpdate) "Checking for updates..." else "Check for updates",
                                color = colors.onSurface,
                                fontSize = 14.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                text = updateStatusMessage ?: "Version ${BuildConfig.VERSION_NAME} • Up to date",
                                color = ext.subtleValueText,
                                fontSize = 12.sp
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SegmentedChip(
    label: String,
    selected: Boolean,
    isDark: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    val colors = MaterialTheme.colorScheme
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(10.dp))
            .background(
                when {
                    selected && isDark -> BrandVolt
                    selected -> Color(0xFF0F172A)
                    else -> colors.surfaceVariant
                }
            )
            .clickable(onClick = onClick)
            .padding(vertical = 8.dp, horizontal = 4.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            color = when {
                selected && isDark -> BrandVoltDarkText
                selected -> Color.White
                else -> colors.onSurface
            },
            fontSize = 12.sp,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun QuickTypeCard(
    label: String,
    accent: Color,
    icon: ImageVector,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    val colors = MaterialTheme.colorScheme
    val ext = LocalExtendedColors.current
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(16.dp))
            .background(colors.surface)
            .border(1.dp, ext.cardBorder, RoundedCornerShape(16.dp))
            .clickable(onClick = onClick)
            .padding(vertical = 13.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Box(
            modifier = Modifier
                .size(36.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(accent.copy(alpha = 0.12f)),
            contentAlignment = Alignment.Center
        ) {
            Icon(icon, label, tint = accent, modifier = Modifier.size(18.dp))
        }
        Spacer(Modifier.height(7.dp))
        Text(
            text = label,
            color = colors.onSurface,
            fontSize = 12.sp,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
            softWrap = false
        )
    }
}

/**
 * Adobe Scan-style visual PDF card with live Page 1 thumbnail preview (~3 cards per screen).
 */
@Composable
private fun PdfVisualCard(
    doc: DocItem,
    onClick: () -> Unit,
    onShare: () -> Unit,
    onEdit: () -> Unit,
    onCompress: () -> Unit,
    onRename: (String) -> Unit,
    onDelete: () -> Unit
) {
    val context = LocalContext.current
    val colors = MaterialTheme.colorScheme
    val ext = LocalExtendedColors.current
    var thumbResult by remember(doc.uriString) { mutableStateOf<PdfThumbResult?>(null) }
    var menuOpen by remember { mutableStateOf(false) }
    var renameOpen by remember { mutableStateOf(false) }
    var renameDraft by remember { mutableStateOf(doc.name.substringBeforeLast('.')) }

    LaunchedEffect(doc.uriString) {
        thumbResult = PdfThumbnailCache.getFirstPage(context, doc.uriString, targetWidth = 300)
    }

    val dateStr = remember(doc.lastModifiedMs) {
        SimpleDateFormat("MMM d, yyyy", Locale.US).format(Date(doc.lastModifiedMs))
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp, vertical = 6.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(colors.surface)
            .border(1.dp, ext.cardBorder, RoundedCornerShape(16.dp))
            .clickable(onClick = onClick)
            .padding(12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        // Live Page 1 thumbnail
        Box(
            modifier = Modifier
                .size(width = 80.dp, height = 104.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(Color.White)
                .border(1.dp, ext.cardBorder, RoundedCornerShape(10.dp)),
            contentAlignment = Alignment.Center
        ) {
            val res = thumbResult
            if (res != null && !res.bitmap.isRecycled) {
                Image(
                    bitmap = res.bitmap.asImageBitmap(),
                    contentDescription = doc.name,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
            } else {
                Text("PDF", color = PdfAccent, fontSize = 12.sp, fontWeight = FontWeight.Bold)
            }
        }

        Spacer(Modifier.width(14.dp))

        Column(
            modifier = Modifier.weight(1f).height(104.dp),
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            Column {
                Text(
                    text = doc.name.substringBeforeLast('.'),
                    color = colors.onSurface,
                    fontSize = 14.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    lineHeight = 19.sp
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    text = buildString {
                        append(dateStr)
                        append("  •  ")
                        append(doc.formattedSize)
                        thumbResult?.let {
                            if (it.pageCount > 0) append("  •  ${it.pageCount}p")
                        }
                    },
                    color = ext.subtleValueText,
                    fontSize = 11.5.sp,
                    maxLines = 1
                )
            }

            // Clean quick action row: Share, Edit PDF, More
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                IconButton(onClick = onShare, modifier = Modifier.size(34.dp)) {
                    Icon(Icons.Outlined.Share, "Share", tint = ext.rowIconTint, modifier = Modifier.size(18.dp))
                }
                IconButton(onClick = onEdit, modifier = Modifier.size(34.dp)) {
                    Icon(Icons.Outlined.Edit, "Edit PDF", tint = ext.accentInteractive, modifier = Modifier.size(18.dp))
                }
                Box {
                    IconButton(onClick = { menuOpen = true }, modifier = Modifier.size(34.dp)) {
                        Icon(Icons.Outlined.MoreVert, "More", tint = ext.subtleValueText, modifier = Modifier.size(18.dp))
                    }
                    DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                        DropdownMenuItem(
                            text = { Text("Compress PDF") },
                            leadingIcon = { Icon(Icons.Outlined.Compress, null) },
                            onClick = { menuOpen = false; onCompress() }
                        )
                        if (doc.isInternalScan) {
                            DropdownMenuItem(
                                text = { Text("Rename") },
                                leadingIcon = { Icon(Icons.Outlined.DriveFileRenameOutline, null) },
                                onClick = { menuOpen = false; renameDraft = doc.name.substringBeforeLast('.'); renameOpen = true }
                            )
                        }
                        DropdownMenuItem(
                            text = { Text(if (doc.isInternalScan) "Delete" else "Remove") },
                            leadingIcon = { Icon(Icons.Outlined.DeleteOutline, null) },
                            onClick = { menuOpen = false; onDelete() }
                        )
                    }
                }
            }
        }
    }

    if (renameOpen) {
        AlertDialog(
            onDismissRequest = { renameOpen = false },
            containerColor = colors.surface,
            title = { Text("Rename PDF", color = colors.onSurface) },
            text = {
                OutlinedTextField(
                    value = renameDraft,
                    onValueChange = { renameDraft = it },
                    singleLine = true,
                    colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = if (ext.isDark) BrandVolt else Color(0xFF0F172A))
                )
            },
            confirmButton = {
                Button(
                    onClick = { renameOpen = false; onRename(renameDraft) },
                    colors = ButtonDefaults.buttonColors(containerColor = BrandVolt, contentColor = BrandVoltDarkText)
                ) { Text("Save", fontWeight = FontWeight.Bold) }
            },
            dismissButton = {
                TextButton(onClick = { renameOpen = false }) { Text("Cancel", color = ext.subtleValueText) }
            }
        )
    }
}

@Composable
private fun DocumentListRow(
    doc: DocItem,
    onClick: () -> Unit,
    onShare: () -> Unit,
    onRename: (String) -> Unit,
    onDelete: () -> Unit
) {
    val colors = MaterialTheme.colorScheme
    val ext = LocalExtendedColors.current
    var menuOpen by remember { mutableStateOf(false) }
    var renameOpen by remember { mutableStateOf(false) }
    var renameDraft by remember { mutableStateOf(doc.name.substringBeforeLast('.')) }

    val dateStr = remember(doc.lastModifiedMs) {
        SimpleDateFormat("MMM d, yyyy", Locale.US).format(Date(doc.lastModifiedMs))
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp, vertical = 4.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(colors.surface)
            .border(1.dp, ext.cardBorder, RoundedCornerShape(14.dp))
            .clickable(onClick = onClick)
            .padding(start = 12.dp, end = 4.dp, top = 11.dp, bottom = 11.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(42.dp)
                .clip(RoundedCornerShape(11.dp))
                .background(doc.category.accent.copy(alpha = 0.12f)),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = doc.category.badge.take(4),
                color = doc.category.accent,
                fontSize = 10.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                softWrap = false
            )
        }
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = doc.name,
                color = colors.onSurface,
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(Modifier.height(2.dp))
            Text(
                text = buildString {
                    append(doc.formattedSize)
                    append("  •  ")
                    append(dateStr)
                    if (doc.isInternalScan) append("  •  Scan")
                },
                color = ext.subtleValueText,
                fontSize = 11.5.sp,
                maxLines = 1
            )
        }
        Box {
            IconButton(onClick = { menuOpen = true }) {
                Icon(Icons.Outlined.MoreVert, "More", tint = ext.subtleValueText, modifier = Modifier.size(19.dp))
            }
            DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                DropdownMenuItem(
                    text = { Text("Share") },
                    leadingIcon = { Icon(Icons.Outlined.Share, null) },
                    onClick = { menuOpen = false; onShare() }
                )
                if (doc.isInternalScan) {
                    DropdownMenuItem(
                        text = { Text("Rename") },
                        leadingIcon = { Icon(Icons.Outlined.DriveFileRenameOutline, null) },
                        onClick = { menuOpen = false; renameDraft = doc.name.substringBeforeLast('.'); renameOpen = true }
                    )
                }
                DropdownMenuItem(
                    text = { Text(if (doc.isInternalScan) "Delete" else "Remove") },
                    leadingIcon = { Icon(Icons.Outlined.DeleteOutline, null) },
                    onClick = { menuOpen = false; onDelete() }
                )
            }
        }
    }

    if (renameOpen) {
        AlertDialog(
            onDismissRequest = { renameOpen = false },
            containerColor = colors.surface,
            title = { Text("Rename PDF", color = colors.onSurface) },
            text = {
                OutlinedTextField(
                    value = renameDraft,
                    onValueChange = { renameDraft = it },
                    singleLine = true,
                    colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = if (ext.isDark) BrandVolt else Color(0xFF0F172A))
                )
            },
            confirmButton = {
                Button(
                    onClick = { renameOpen = false; onRename(renameDraft) },
                    colors = ButtonDefaults.buttonColors(containerColor = BrandVolt, contentColor = BrandVoltDarkText)
                ) { Text("Save", fontWeight = FontWeight.Bold) }
            },
            dismissButton = {
                TextButton(onClick = { renameOpen = false }) { Text("Cancel", color = ext.subtleValueText) }
            }
        )
    }
}

@Composable
private fun SectionTitle(text: String) {
    val ext = LocalExtendedColors.current
    Text(
        text = text,
        color = ext.subtleValueText,
        fontSize = 12.sp,
        fontWeight = FontWeight.SemiBold,
        modifier = Modifier.padding(start = 24.dp, top = 16.dp, bottom = 8.dp)
    )
}

@Composable
private fun SettingsCard(content: @Composable () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val ext = LocalExtendedColors.current
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(colors.surface)
            .border(1.dp, ext.cardBorder, RoundedCornerShape(16.dp))
    ) {
        content()
    }
}

@Composable
private fun SettingsToggleRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    val colors = MaterialTheme.colorScheme
    val ext = LocalExtendedColors.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onCheckedChange(!checked) }
            .padding(horizontal = 16.dp, vertical = 13.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(title, color = colors.onSurface, fontSize = 14.sp, fontWeight = FontWeight.Medium)
            Spacer(Modifier.height(2.dp))
            Text(subtitle, color = ext.subtleValueText, fontSize = 12.sp, lineHeight = 16.sp)
        }
        Spacer(Modifier.width(12.dp))
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            colors = SwitchDefaults.colors(
                checkedTrackColor = if (ext.isDark) BrandVolt else Color(0xFF0F172A),
                checkedThumbColor = if (ext.isDark) BrandVoltDarkText else BrandVolt
            )
        )
    }
}
