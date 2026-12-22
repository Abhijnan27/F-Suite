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
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Compress
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.DocumentScanner
import androidx.compose.material.icons.outlined.DriveFileRenameOutline
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.MergeType
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material.icons.outlined.PhotoLibrary
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.outlined.SystemUpdate
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import com.fsuite.app.scanner.DocPreviewCache
import com.fsuite.app.scanner.DocVisualPreview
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
    onEditPdf: (DocItem?) -> Unit,
    onOpenAnyFile: () -> Unit,
    onOpenDoc: (DocItem) -> Unit,
    onShareDoc: (DocItem) -> Unit,
    onRenameDoc: (DocItem, String) -> Unit,
    onDeleteDoc: (DocItem) -> Unit,
    onSeeAllFiles: () -> Unit,
    onOpenAccount: () -> Unit = {}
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
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .clip(CircleShape)
                    .background(colors.surface)
                    .border(1.dp, ext.cardBorder, CircleShape)
                    .clickable { onOpenAccount() },
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Outlined.Person,
                    contentDescription = "Account",
                    tint = colors.onSurface,
                    modifier = Modifier.size(21.dp)
                )
            }
        }

        LazyColumn(
            modifier = Modifier.weight(1f).fillMaxWidth(),
            contentPadding = PaddingValues(top = 6.dp, bottom = 108.dp)
        ) {
            // Clean 2×2 PDF tools grid — full labels, zero truncation, compact vertical footprint
            item {
                Spacer(Modifier.height(4.dp))
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        ToolGridCard(
                            label = "Create PDF",
                            accent = WordAccent,
                            icon = Icons.Outlined.PhotoLibrary,
                            modifier = Modifier.weight(1f),
                            onClick = onPhotosToPdf
                        )
                        ToolGridCard(
                            label = "Merge PDF",
                            accent = SlidesAccent,
                            icon = Icons.Outlined.MergeType,
                            modifier = Modifier.weight(1f),
                            onClick = onMergePdfs
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        ToolGridCard(
                            label = "Compress PDF",
                            accent = ExcelAccent,
                            icon = Icons.Outlined.Compress,
                            modifier = Modifier.weight(1f),
                            onClick = { onCompressPdf(null) }
                        )
                        ToolGridCard(
                            label = "Edit PDF",
                            accent = PdfAccent,
                            icon = Icons.Outlined.Edit,
                            modifier = Modifier.weight(1f),
                            onClick = { onEditPdf(null) }
                        )
                    }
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
                    PdfVisualCard(
                        doc = doc,
                        onClick = { onOpenDoc(doc) },
                        onShare = { onShareDoc(doc) },
                        onEdit = { onEditPdf(doc) },
                        onCompress = { onCompressPdf(doc) },
                        onRename = { newName -> onRenameDoc(doc, newName) },
                        onDelete = { onDeleteDoc(doc) }
                    )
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
                contentPadding = PaddingValues(top = 4.dp, bottom = 108.dp)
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
    onCheckUpdates: () -> Unit,
    onBack: () -> Unit = {}
) {
    val colors = MaterialTheme.colorScheme
    val ext = LocalExtendedColors.current

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.background)
    ) {
        // Solid pinned header with back arrow
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(colors.background)
                .statusBarsPadding()
                .padding(horizontal = 8.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Outlined.ArrowBack, "Back", tint = colors.onBackground)
            }
            Column {
                Text(
                    text = "Account & Settings",
                    color = colors.onBackground,
                    fontSize = 20.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = (-0.3).sp
                )
                Text(
                    text = "F-Suite v${BuildConfig.VERSION_NAME}",
                    color = ext.subtleValueText,
                    fontSize = 12.sp
                )
            }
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
                        subtitle = "",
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
                        title = "Grid guide",
                        subtitle = "",
                        checked = settings.showGridOverlay
                    ) { v -> onUpdateSettings { it.copy(showGridOverlay = v) } }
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
                                .size(38.dp)
                                .clip(RoundedCornerShape(11.dp))
                                .background(if (ext.isDark) BrandVolt.copy(alpha = 0.14f) else Color(0xFF0F172A)),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.SystemUpdate,
                                contentDescription = null,
                                tint = BrandVolt,
                                modifier = Modifier.size(19.dp)
                            )
                        }
                        Spacer(Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = if (isCheckingUpdate) "Checking..." else "Check for updates",
                                color = colors.onSurface,
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Medium
                            )
                            if (updateStatusMessage != null) {
                                Text(
                                    text = updateStatusMessage,
                                    color = ext.subtleValueText,
                                    fontSize = 12.sp
                                )
                            }
                        }
                    }
                }
            }

            item {
                Spacer(Modifier.height(36.dp))
                Text(
                    text = "Built by Abhijnan Baidya",
                    color = ext.subtleValueText.copy(alpha = 0.78f),
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Medium,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth()
                )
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
private fun ToolGridCard(
    label: String,
    accent: Color,
    icon: ImageVector,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    val colors = MaterialTheme.colorScheme
    val ext = LocalExtendedColors.current
    val density = androidx.compose.ui.platform.LocalDensity.current
    // Lock label to dp-scaled sp so phone font-scale settings never truncate tool names into "..."
    val crispLabelSize = with(density) { 12.dp.toSp() }
    Row(
        modifier = modifier
            .clip(RoundedCornerShape(14.dp))
            .background(colors.surface)
            .border(1.dp, ext.cardBorder, RoundedCornerShape(14.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(30.dp)
                .clip(RoundedCornerShape(9.dp))
                .background(accent.copy(alpha = 0.12f)),
            contentAlignment = Alignment.Center
        ) {
            Icon(icon, label, tint = accent, modifier = Modifier.size(16.dp))
        }
        Spacer(Modifier.width(8.dp))
        Text(
            text = label,
            color = colors.onSurface,
            fontSize = crispLabelSize,
            lineHeight = with(density) { 15.dp.toSp() },
            fontWeight = FontWeight.SemiBold,
            letterSpacing = (-0.2).sp,
            maxLines = 1,
            softWrap = false,
            modifier = Modifier.weight(1f)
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
            .clip(RoundedCornerShape(14.dp))
            .background(colors.surface)
            .border(1.dp, ext.cardBorder, RoundedCornerShape(14.dp))
            .clickable(onClick = onClick)
            .padding(vertical = 10.dp, horizontal = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Box(
            modifier = Modifier
                .size(32.dp)
                .clip(RoundedCornerShape(9.dp))
                .background(accent.copy(alpha = 0.12f)),
            contentAlignment = Alignment.Center
        ) {
            Icon(icon, label, tint = accent, modifier = Modifier.size(17.dp))
        }
        Spacer(Modifier.height(5.dp))
        Text(
            text = label,
            color = colors.onSurface,
            fontSize = 10.5.sp,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Clip
        )
    }
}

/**
 * Universal visual document card showing live miniature previews for PDF, Images,
 * Excel/CSV, Word, PowerPoint, Text/Code, and styled badges for other file types.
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
    var preview by remember(doc.uriString) { mutableStateOf<DocVisualPreview?>(null) }
    var menuOpen by remember { mutableStateOf(false) }
    var renameOpen by remember { mutableStateOf(false) }
    var renameDraft by remember { mutableStateOf(doc.name.substringBeforeLast('.')) }
    val isPdf = doc.category == DocCategory.PDF

    LaunchedEffect(doc.uriString) {
        preview = DocPreviewCache.getPreview(context, doc)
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
        // Live visual preview card for ALL file types
        Box(
            modifier = Modifier
                .size(width = 80.dp, height = 104.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(if (preview != null) Color.White else doc.category.accent.copy(alpha = 0.12f))
                .border(1.dp, ext.cardBorder, RoundedCornerShape(10.dp)),
            contentAlignment = Alignment.Center
        ) {
            val res = preview
            if (res != null && !res.bitmap.isRecycled) {
                Image(
                    bitmap = res.bitmap.asImageBitmap(),
                    contentDescription = doc.name,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
            } else {
                Text(
                    text = doc.category.badge,
                    color = doc.category.accent,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Bold
                )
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
                        preview?.badgeCount?.let { append("  •  $it") }
                    },
                    color = ext.subtleValueText,
                    fontSize = 11.5.sp,
                    maxLines = 1
                )
            }

            // Clean quick action row: Share, (Edit for PDF), More
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                IconButton(onClick = onShare, modifier = Modifier.size(34.dp)) {
                    Icon(Icons.Outlined.Share, "Share", tint = ext.rowIconTint, modifier = Modifier.size(18.dp))
                }
                if (isPdf) {
                    IconButton(onClick = onEdit, modifier = Modifier.size(34.dp)) {
                        Icon(Icons.Outlined.Edit, "Edit PDF", tint = ext.accentInteractive, modifier = Modifier.size(18.dp))
                    }
                }
                Box {
                    IconButton(onClick = { menuOpen = true }, modifier = Modifier.size(34.dp)) {
                        Icon(Icons.Outlined.MoreVert, "More", tint = ext.subtleValueText, modifier = Modifier.size(18.dp))
                    }
                    DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                        if (isPdf) {
                            DropdownMenuItem(
                                text = { Text("Compress PDF") },
                                leadingIcon = { Icon(Icons.Outlined.Compress, null) },
                                onClick = { menuOpen = false; onCompress() }
                            )
                        }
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
            if (subtitle.isNotBlank()) {
                Spacer(Modifier.height(2.dp))
                Text(subtitle, color = ext.subtleValueText, fontSize = 12.sp, lineHeight = 16.sp)
            }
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
