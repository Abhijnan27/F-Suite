package com.fsuite.app.ui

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
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.DocumentScanner
import androidx.compose.material.icons.outlined.DriveFileRenameOutline
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.GridView
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.PictureAsPdf
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.outlined.SystemUpdate
import androidx.compose.material.icons.outlined.TableChart
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.Slideshow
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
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

    val filtered = remember(documents, selectedCategory) {
        if (selectedCategory == DocCategory.ALL) documents
        else documents.filter { it.category == selectedCategory }
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize().background(colors.background),
        contentPadding = PaddingValues(bottom = 110.dp)
    ) {
        // Brand Header
        item {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .statusBarsPadding()
                    .padding(horizontal = 20.dp, vertical = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        modifier = Modifier
                            .size(36.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(BrandVolt),
                        contentAlignment = Alignment.Center
                    ) {
                        Text("F", color = BrandVoltDarkText, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                    }
                    Spacer(Modifier.width(11.dp))
                    Column {
                        Text(
                            text = "F Suite",
                            color = colors.onBackground,
                            fontSize = 20.sp,
                            fontWeight = FontWeight.Bold,
                            letterSpacing = (-0.4).sp
                        )
                        Text(
                            text = "Scan & Universal Docs  •  Zero Ads",
                            color = ext.subtleValueText,
                            fontSize = 11.sp
                        )
                    }
                }
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(999.dp))
                        .background(colors.surfaceVariant)
                        .border(1.dp, ext.cardBorder, RoundedCornerShape(999.dp))
                        .clickable { onOpenAnyFile() }
                        .padding(horizontal = 12.dp, vertical = 7.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Outlined.FolderOpen, null, tint = BrandVolt, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(5.dp))
                        Text("Open", color = colors.onSurface, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                    }
                }
            }
        }

        // Hero Auto-Scan Card
        item {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp)
                    .clip(RoundedCornerShape(22.dp))
                    .background(
                        Brush.linearGradient(
                            if (ext.isDark) listOf(Color(0xFF171C12), Color(0xFF11151B))
                            else listOf(Color(0xFF11151B), Color(0xFF1B2214))
                        )
                    )
                    .border(1.dp, BrandVolt.copy(alpha = 0.35f), RoundedCornerShape(22.dp))
                    .clickable { onStartScan() }
                    .padding(20.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .clip(RoundedCornerShape(999.dp))
                                .background(BrandVolt.copy(alpha = 0.16f))
                                .padding(horizontal = 9.dp, vertical = 3.dp)
                        ) {
                            Icon(Icons.Outlined.AutoAwesome, null, tint = BrandVolt, modifier = Modifier.size(12.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("AUTO-SCAN PRO", color = BrandVolt, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                        }
                        Spacer(Modifier.height(10.dp))
                        Text(
                            text = "Scan to Crisp PDF",
                            color = Color.White,
                            fontSize = 20.sp,
                            fontWeight = FontWeight.Bold,
                            letterSpacing = (-0.3).sp
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = "Auto edge detect, Magic Color & multi-page batching.",
                            color = Color(0xFF94A3B8),
                            fontSize = 12.5.sp,
                            lineHeight = 17.sp
                        )
                    }
                    Spacer(Modifier.width(14.dp))
                    Box(
                        modifier = Modifier
                            .size(56.dp)
                            .clip(RoundedCornerShape(16.dp))
                            .background(BrandVolt),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.DocumentScanner,
                            contentDescription = "Scan",
                            tint = BrandVoltDarkText,
                            modifier = Modifier.size(28.dp)
                        )
                    }
                }
            }
        }

        // Quick corporate file type launchers
        item {
            Spacer(Modifier.height(16.dp))
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                QuickTypeCard("PDF", PdfAccent, Icons.Outlined.PictureAsPdf, Modifier.weight(1f)) { onOpenAnyFile() }
                QuickTypeCard("Excel", ExcelAccent, Icons.Outlined.TableChart, Modifier.weight(1f)) { onOpenAnyFile() }
                QuickTypeCard("Word", WordAccent, Icons.Outlined.Description, Modifier.weight(1f)) { onOpenAnyFile() }
                QuickTypeCard("Slides", SlidesAccent, Icons.Outlined.Slideshow, Modifier.weight(1f)) { onOpenAnyFile() }
            }
        }

        // Category Filter Chips
        item {
            Spacer(Modifier.height(22.dp))
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("Recent Documents", color = colors.onBackground, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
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
                            .clip(RoundedCornerShape(999.dp))
                            .background(if (selected) BrandVolt else colors.surfaceVariant)
                            .border(
                                1.dp,
                                if (selected) BrandVolt else ext.cardBorder,
                                RoundedCornerShape(999.dp)
                            )
                            .clickable { selectedCategory = cat }
                            .padding(horizontal = 13.dp, vertical = 6.dp)
                    ) {
                        Text(
                            text = cat.label,
                            color = if (selected) BrandVoltDarkText else colors.onSurface,
                            fontSize = 12.sp,
                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium
                        )
                    }
                }
            }
            Spacer(Modifier.height(12.dp))
        }

        if (filtered.isEmpty()) {
            item {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp, vertical = 28.dp)
                        .clip(RoundedCornerShape(18.dp))
                        .background(colors.surface)
                        .border(1.dp, ext.cardBorder, RoundedCornerShape(18.dp))
                        .padding(28.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Icon(Icons.Outlined.GridView, null, tint = ext.subtleValueText, modifier = Modifier.size(34.dp))
                    Spacer(Modifier.height(10.dp))
                    Text(
                        text = if (selectedCategory == DocCategory.ALL) "No documents yet" else "No ${selectedCategory.label} files yet",
                        color = colors.onSurface,
                        fontSize = 14.5.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = "Scan a physical document or open any PDF, Excel, Word, PowerPoint, or file from your phone.",
                        color = ext.subtleValueText,
                        fontSize = 12.5.sp
                    )
                    Spacer(Modifier.height(16.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Button(
                            onClick = onStartScan,
                            shape = RoundedCornerShape(12.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = BrandVolt, contentColor = BrandVoltDarkText)
                        ) {
                            Text("Scan Now", fontWeight = FontWeight.Bold, fontSize = 12.5.sp)
                        }
                        Button(
                            onClick = onOpenAnyFile,
                            shape = RoundedCornerShape(12.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = colors.surfaceVariant, contentColor = colors.onSurface)
                        ) {
                            Text("Open File", fontWeight = FontWeight.SemiBold, fontSize = 12.5.sp)
                        }
                    }
                }
            }
        } else {
            items(filtered.take(20), key = { it.id }) { doc ->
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

    Column(modifier = Modifier.fillMaxSize().background(colors.background)) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .statusBarsPadding()
                .padding(horizontal = 20.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column {
                Text("Files", color = colors.onBackground, fontSize = 24.sp, fontWeight = FontWeight.Bold)
                Text("${documents.size} documents in F Suite", color = ext.subtleValueText, fontSize = 12.sp)
            }
            Button(
                onClick = onOpenAnyFile,
                shape = RoundedCornerShape(12.dp),
                colors = ButtonDefaults.buttonColors(containerColor = BrandVolt, contentColor = BrandVoltDarkText),
                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp)
            ) {
                Icon(Icons.Outlined.FolderOpen, null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text("Browse", fontWeight = FontWeight.Bold, fontSize = 12.5.sp)
            }
        }

        OutlinedTextField(
            value = query,
            onValueChange = { query = it },
            placeholder = { Text("Search documents...", fontSize = 13.sp) },
            leadingIcon = { Icon(Icons.Outlined.Search, null, modifier = Modifier.size(18.dp)) },
            singleLine = true,
            colors = OutlinedTextFieldDefaults.colors(
                focusedBorderColor = BrandVolt,
                unfocusedBorderColor = ext.cardBorder
            ),
            modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp)
        )

        LazyRow(
            contentPadding = PaddingValues(horizontal = 20.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            items(FileSortOrder.entries) { order ->
                val selected = sortOrder == order
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(999.dp))
                        .background(if (selected) BrandVolt else colors.surfaceVariant)
                        .clickable { sortOrder = order }
                        .padding(horizontal = 12.dp, vertical = 5.dp)
                ) {
                    Text(
                        text = order.label,
                        color = if (selected) BrandVoltDarkText else colors.onSurface,
                        fontSize = 11.5.sp,
                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium
                    )
                }
            }
        }

        LazyColumn(
            modifier = Modifier.weight(1f),
            contentPadding = PaddingValues(bottom = 110.dp)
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

    LazyColumn(
        modifier = Modifier.fillMaxSize().background(colors.background),
        contentPadding = PaddingValues(bottom = 110.dp)
    ) {
        item {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .statusBarsPadding()
                    .padding(horizontal = 20.dp, vertical = 16.dp)
            ) {
                Text("Settings", color = colors.onBackground, fontSize = 24.sp, fontWeight = FontWeight.Bold)
                Text("F Suite v${BuildConfig.VERSION_NAME}  •  Ad-free Suite", color = ext.subtleValueText, fontSize = 12.sp)
            }
        }

        item {
            SectionTitle("Appearance")
            SettingsCard {
                SettingsToggleRow(
                    title = "Dark Mode",
                    subtitle = "Official My GPS Camera obsidian + Volt palette",
                    checked = settings.themeMode == AppThemeMode.DARK
                ) { isDark ->
                    onUpdateSettings { it.copy(themeMode = if (isDark) AppThemeMode.DARK else AppThemeMode.LIGHT) }
                }
            }
        }

        item {
            SectionTitle("Auto-Scan Camera Engine")
            SettingsCard {
                SettingsToggleRow(
                    title = "Auto-Scan & Auto-Capture",
                    subtitle = "Automatically detect page edges and snap when steady",
                    checked = settings.autoScanEnabled
                ) { v -> onUpdateSettings { it.copy(autoScanEnabled = v) } }
                HorizontalDivider(color = ext.dividerColor)
                SettingsToggleRow(
                    title = "HDR Boost",
                    subtitle = "Use vendor HDR / AUTO extension when supported",
                    checked = settings.hdrBoostEnabled
                ) { v -> onUpdateSettings { it.copy(hdrBoostEnabled = v) } }
                HorizontalDivider(color = ext.dividerColor)
                SettingsToggleRow(
                    title = "Optical Stabilization (OIS)",
                    subtitle = "Reduces blur when scanning handheld documents",
                    checked = settings.oisEnabled
                ) { v -> onUpdateSettings { it.copy(oisEnabled = v) } }
                HorizontalDivider(color = ext.dividerColor)
                SettingsToggleRow(
                    title = "Alignment Grid",
                    subtitle = "Show 3×3 composition guide in scanner",
                    checked = settings.showGridOverlay
                ) { v -> onUpdateSettings { it.copy(showGridOverlay = v) } }
                HorizontalDivider(color = ext.dividerColor)
                SettingsToggleRow(
                    title = "Haptic Feedback",
                    subtitle = "Subtle vibration when a page is captured",
                    checked = settings.hapticFeedback
                ) { v -> onUpdateSettings { it.copy(hapticFeedback = v) } }
            }
        }

        item {
            SectionTitle("Defaults")
            SettingsCard {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("Default Scan Filter", color = colors.onSurface, fontSize = 13.5.sp, fontWeight = FontWeight.Medium)
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(ScanFilter.entries) { f ->
                            val selected = settings.defaultFilter == f
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(if (selected) BrandVolt else colors.surfaceVariant)
                                    .clickable { onUpdateSettings { it.copy(defaultFilter = f) } }
                                    .padding(horizontal = 12.dp, vertical = 6.dp)
                            ) {
                                Text(
                                    text = f.shortLabel,
                                    color = if (selected) BrandVoltDarkText else colors.onSurface,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                        }
                    }
                    Spacer(Modifier.height(4.dp))
                    Text("Default PDF Page Size", color = colors.onSurface, fontSize = 13.5.sp, fontWeight = FontWeight.Medium)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        PdfPageSize.entries.forEach { sz ->
                            val selected = settings.defaultPageSize == sz
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(if (selected) BrandVolt else colors.surfaceVariant)
                                    .clickable { onUpdateSettings { it.copy(defaultPageSize = sz) } }
                                    .padding(vertical = 8.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = sz.label,
                                    color = if (selected) BrandVoltDarkText else colors.onSurface,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                        }
                    }
                    Spacer(Modifier.height(4.dp))
                    Text("Capture Quality", color = colors.onSurface, fontSize = 13.5.sp, fontWeight = FontWeight.Medium)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        CameraQuality.entries.forEach { q ->
                            val selected = settings.cameraQuality == q
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(if (selected) BrandVolt else colors.surfaceVariant)
                                    .clickable { onUpdateSettings { it.copy(cameraQuality = q) } }
                                    .padding(vertical = 8.dp, horizontal = 4.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = q.label.substringBefore(" "),
                                    color = if (selected) BrandVoltDarkText else colors.onSurface,
                                    fontSize = 11.5.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1
                                )
                            }
                        }
                    }
                }
            }
        }

        item {
            SectionTitle("Updates & OTA")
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
                            .clip(CircleShape)
                            .background(BrandVolt.copy(alpha = 0.14f)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(Icons.Outlined.SystemUpdate, null, tint = BrandVolt, modifier = Modifier.size(20.dp))
                    }
                    Spacer(Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = if (isCheckingUpdate) "Checking GitHub..." else "Check for Updates",
                            color = colors.onSurface,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            text = updateStatusMessage ?: "Auto-syncs with GitHub Releases (v${BuildConfig.VERSION_NAME})",
                            color = ext.subtleValueText,
                            fontSize = 12.sp
                        )
                    }
                }
            }
        }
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
            .padding(vertical = 12.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Box(
            modifier = Modifier
                .size(34.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(accent.copy(alpha = 0.14f)),
            contentAlignment = Alignment.Center
        ) {
            Icon(icon, label, tint = accent, modifier = Modifier.size(18.dp))
        }
        Spacer(Modifier.height(6.dp))
        Text(label, color = colors.onSurface, fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold)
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
                .background(doc.category.accent.copy(alpha = 0.14f)),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = doc.category.badge.take(4),
                color = doc.category.accent,
                fontSize = 10.sp,
                fontWeight = FontWeight.Bold
            )
        }
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = doc.name,
                color = colors.onSurface,
                fontSize = 13.5.sp,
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
                fontSize = 11.sp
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
                    text = { Text(if (doc.isInternalScan) "Delete" else "Remove from recents") },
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
                    colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = BrandVolt)
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        renameOpen = false
                        onRename(renameDraft)
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = BrandVolt, contentColor = BrandVoltDarkText)
                ) { Text("Rename", fontWeight = FontWeight.Bold) }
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
        text = text.uppercase(Locale.US),
        color = ext.subtleValueText,
        fontSize = 11.sp,
        fontWeight = FontWeight.Bold,
        letterSpacing = 0.8.sp,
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
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(title, color = colors.onSurface, fontSize = 14.sp, fontWeight = FontWeight.Medium)
            Spacer(Modifier.height(2.dp))
            Text(subtitle, color = ext.subtleValueText, fontSize = 11.5.sp, lineHeight = 15.sp)
        }
        Spacer(Modifier.width(12.dp))
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            colors = SwitchDefaults.colors(
                checkedTrackColor = ext.switchCheckedTrack,
                checkedThumbColor = ext.switchCheckedThumb
            )
        )
    }
}
