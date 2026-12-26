package com.fsuite.app.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.Image
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.ui.input.pointer.pointerInput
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
import androidx.compose.foundation.layout.offset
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
import androidx.compose.material.icons.outlined.BrandingWatermark
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Compress
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.DeleteSweep
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.DocumentScanner
import androidx.compose.material.icons.outlined.Draw
import androidx.compose.material.icons.outlined.DriveFileRenameOutline
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.LockOpen
import androidx.compose.material.icons.outlined.MailOutline
import androidx.compose.material.icons.outlined.MergeType
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material.icons.outlined.PhotoLibrary
import androidx.compose.material.icons.outlined.Policy
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.outlined.Slideshow
import androidx.compose.material.icons.outlined.SystemUpdate
import androidx.compose.material.icons.outlined.TableChart
import androidx.compose.material.icons.outlined.ChevronRight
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
    onWordToPdf: () -> Unit = {},
    onPptToPdf: () -> Unit = {},
    onExcelToPdf: () -> Unit = {},
    onSignPdf: () -> Unit = {},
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
    var searchQuery by remember { mutableStateOf("") }

    val activeList = remember(createdDocs, recentDocs, activeSection, selectedCategory, searchQuery) {
        val base = if (activeSection == 0) createdDocs
        else if (selectedCategory == DocCategory.ALL) recentDocs
        else recentDocs.filter { it.category == selectedCategory }
        val q = searchQuery.trim()
        if (q.isEmpty()) base else base.filter { it.name.contains(q, ignoreCase = true) }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.background)
    ) {
        // Minimal, airy top header — clean folded-corner logo, bold wordmark, circular Account button
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(colors.background)
                .statusBarsPadding()
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(38.dp)
                    .clip(RoundedCornerShape(11.dp))
                    .background(Color(0xFFF6F7F9))
                    .border(1.dp, ext.cardBorder, RoundedCornerShape(11.dp)),
                contentAlignment = Alignment.Center
            ) {
                androidx.compose.foundation.Image(
                    painter = androidx.compose.ui.res.painterResource(id = com.fsuite.app.R.drawable.fsuite_logo),
                    contentDescription = "F-Suite logo",
                    contentScale = androidx.compose.ui.layout.ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
            }
            Spacer(Modifier.width(11.dp))
            Text(
                text = "F-Suite",
                color = colors.onBackground,
                fontSize = 21.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = (-0.5).sp,
                maxLines = 1,
                softWrap = false,
                modifier = Modifier.weight(1f)
            )
            Box(
                modifier = Modifier
                    .size(38.dp)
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
                    modifier = Modifier.size(20.dp)
                )
            }
        }

        // Compact inline search pill
        OutlinedTextField(
            value = searchQuery,
            onValueChange = { searchQuery = it },
            placeholder = {
                Text(
                    "Search documents...",
                    color = ext.subtleValueText,
                    fontSize = 13.5.sp
                )
            },
            leadingIcon = {
                Icon(
                    Icons.Outlined.Search,
                    contentDescription = "Search",
                    tint = ext.subtleValueText,
                    modifier = Modifier.size(19.dp)
                )
            },
            trailingIcon = {
                if (searchQuery.isNotEmpty()) {
                    IconButton(onClick = { searchQuery = "" }) {
                        Icon(
                            Icons.Outlined.Close,
                            contentDescription = "Clear",
                            tint = ext.subtleValueText,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
            },
            singleLine = true,
            shape = RoundedCornerShape(12.dp),
            colors = OutlinedTextFieldDefaults.colors(
                focusedContainerColor = colors.surfaceVariant.copy(alpha = 0.55f),
                unfocusedContainerColor = colors.surfaceVariant.copy(alpha = 0.45f),
                focusedBorderColor = ext.accentInteractive.copy(alpha = 0.45f),
                unfocusedBorderColor = ext.cardBorder,
                focusedTextColor = colors.onSurface,
                unfocusedTextColor = colors.onSurface,
                cursorColor = ext.accentInteractive
            ),
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
                .padding(bottom = 12.dp)
        )

        LazyColumn(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .pointerInput(activeSection) {
                    var totalDrag = 0f
                    detectHorizontalDragGestures(
                        onDragStart = { totalDrag = 0f },
                        onHorizontalDrag = { _, dragAmount -> totalDrag += dragAmount },
                        onDragEnd = {
                            val threshold = 110f
                            if (totalDrag < -threshold) {
                                // Swipe left: Created -> Recent -> See All Files
                                if (activeSection == 0) activeSection = 1
                                else onSeeAllFiles()
                            } else if (totalDrag > threshold) {
                                // Swipe right: Recent -> Created
                                if (activeSection == 1) activeSection = 0
                            }
                        }
                    )
                },
            contentPadding = PaddingValues(top = 2.dp, bottom = 128.dp)
        ) {
            // Balanced 2-row × 4-column pastel-badged Tools grid (zero clipped labels)
            item {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        HomeMajorTile("Create PDF", Icons.Outlined.PhotoLibrary, Color(0xFF3B82F6), Modifier.weight(1f), onPhotosToPdf)
                        HomeMajorTile("Merge PDF", Icons.Outlined.MergeType, Color(0xFFF59E0B), Modifier.weight(1f), onMergePdfs)
                        HomeMajorTile("Compress", Icons.Outlined.Compress, Color(0xFF10B981), Modifier.weight(1f)) { onCompressPdf(null) }
                        HomeMajorTile("Edit PDF", Icons.Outlined.Edit, Color(0xFFF43F5E), Modifier.weight(1f)) { onEditPdf(null) }
                    }
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        HomeMajorTile("Word to PDF", Icons.Outlined.Description, Color(0xFF6366F1), Modifier.weight(1f), onWordToPdf)
                        HomeMajorTile("PPT to PDF", Icons.Outlined.Slideshow, Color(0xFFEA580C), Modifier.weight(1f), onPptToPdf)
                        HomeMajorTile("Excel to PDF", Icons.Outlined.TableChart, Color(0xFF0D9488), Modifier.weight(1f), onExcelToPdf)
                        HomeMajorTile("Sign PDF", Icons.Outlined.Draw, Color(0xFF8B5CF6), Modifier.weight(1f), onSignPdf)
                    }
                }
            }

            // Segmented Created vs Recent switcher
            item {
                Spacer(Modifier.height(12.dp))
                val density = androidx.compose.ui.platform.LocalDensity.current
                val pillFont = with(density) { 12.dp.toSp() }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(11.dp))
                            .background(colors.surfaceVariant)
                            .padding(3.dp),
                        horizontalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        listOf("Created (${createdDocs.size})", "Recent (${recentDocs.size})").forEachIndexed { idx, label ->
                            val selected = activeSection == idx
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(
                                        when {
                                            selected && ext.isDark -> BrandVolt
                                            selected -> colors.surface
                                            else -> Color.Transparent
                                        }
                                    )
                                    .clickable { activeSection = idx }
                                    .padding(horizontal = 11.dp, vertical = 6.dp)
                            ) {
                                Text(
                                    text = label,
                                    color = when {
                                        selected && ext.isDark -> BrandVoltDarkText
                                        selected -> colors.onSurface
                                        else -> ext.subtleValueText
                                    },
                                    fontSize = pillFont,
                                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                                    maxLines = 1,
                                    softWrap = false
                                )
                            }
                        }
                    }
                    Text(
                        text = "See All Files",
                        color = ext.accentInteractive,
                        fontSize = pillFont,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        softWrap = false,
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .clickable { onSeeAllFiles() }
                            .padding(horizontal = 4.dp, vertical = 6.dp)
                    )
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
fun ToolsScreen(
    onStartScan: () -> Unit,
    onPhotosToPdf: () -> Unit,
    onWordToPdf: () -> Unit,
    onPptToPdf: () -> Unit,
    onExcelToPdf: () -> Unit,
    onMergePdfs: () -> Unit,
    onCompressPdf: () -> Unit,
    onEditPdf: () -> Unit,
    onDeletePages: () -> Unit,
    onSignPdf: () -> Unit,
    onWatermarkPdf: () -> Unit,
    onProtectPdf: () -> Unit,
    onUnlockPdf: () -> Unit,
    onOpenAnyFile: () -> Unit,
    onSeeAllFiles: () -> Unit
) {
    val colors = MaterialTheme.colorScheme
    val ext = LocalExtendedColors.current
    val density = androidx.compose.ui.platform.LocalDensity.current
    val titleSize = with(density) { 19.dp.toSp() }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.background)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(colors.background)
                .statusBarsPadding()
                .padding(horizontal = 18.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "Tools",
                color = colors.onBackground,
                fontSize = titleSize,
                fontWeight = FontWeight.Bold,
                letterSpacing = (-0.3).sp
            )
        }
        HorizontalDivider(color = ext.dividerColor)

        LazyColumn(
            modifier = Modifier.weight(1f).fillMaxWidth(),
            contentPadding = PaddingValues(top = 6.dp, bottom = 128.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            item {
                ToolsCategoryHeader("Scan & Create")
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    CompactToolTile(
                        label = "Scan Doc",
                        icon = Icons.Outlined.DocumentScanner,
                        iconTint = BrandVoltDarkText,
                        iconBg = BrandVolt,
                        modifier = Modifier.weight(1f),
                        onClick = onStartScan
                    )
                    CompactToolTile(
                        label = "Images to PDF",
                        icon = Icons.Outlined.PhotoLibrary,
                        iconTint = WordAccent,
                        iconBg = WordAccent.copy(alpha = 0.13f),
                        modifier = Modifier.weight(1f),
                        onClick = onPhotosToPdf
                    )
                }
            }

            item {
                ToolsCategoryHeader("Convert to PDF")
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    VerticalConvertTile(
                        label = "Word to PDF",
                        icon = Icons.Outlined.Description,
                        accent = WordAccent,
                        modifier = Modifier.weight(1f),
                        onClick = onWordToPdf
                    )
                    VerticalConvertTile(
                        label = "PPT to PDF",
                        icon = Icons.Outlined.Slideshow,
                        accent = SlidesAccent,
                        modifier = Modifier.weight(1f),
                        onClick = onPptToPdf
                    )
                    VerticalConvertTile(
                        label = "Excel to PDF",
                        icon = Icons.Outlined.TableChart,
                        accent = ExcelAccent,
                        modifier = Modifier.weight(1f),
                        onClick = onExcelToPdf
                    )
                }
            }

            item {
                ToolsCategoryHeader("Edit & Organize")
                Column(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        CompactToolTile(
                            label = "Merge PDF",
                            icon = Icons.Outlined.MergeType,
                            iconTint = SlidesAccent,
                            iconBg = SlidesAccent.copy(alpha = 0.13f),
                            modifier = Modifier.weight(1f),
                            onClick = onMergePdfs
                        )
                        CompactToolTile(
                            label = "Compress PDF",
                            icon = Icons.Outlined.Compress,
                            iconTint = ExcelAccent,
                            iconBg = ExcelAccent.copy(alpha = 0.13f),
                            modifier = Modifier.weight(1f),
                            onClick = onCompressPdf
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        CompactToolTile(
                            label = "Edit PDF",
                            icon = Icons.Outlined.Edit,
                            iconTint = PdfAccent,
                            iconBg = PdfAccent.copy(alpha = 0.13f),
                            modifier = Modifier.weight(1f),
                            onClick = onEditPdf
                        )
                        CompactToolTile(
                            label = "Delete Pages",
                            icon = Icons.Outlined.DeleteSweep,
                            iconTint = PdfAccent,
                            iconBg = PdfAccent.copy(alpha = 0.13f),
                            modifier = Modifier.weight(1f),
                            onClick = onDeletePages
                        )
                    }
                }
            }

            item {
                ToolsCategoryHeader("Sign & Mark")
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    CompactToolTile(
                        label = "Sign PDF",
                        icon = Icons.Outlined.Draw,
                        iconTint = Color(0xFF6366F1),
                        iconBg = Color(0xFF6366F1).copy(alpha = 0.13f),
                        modifier = Modifier.weight(1f),
                        onClick = onSignPdf
                    )
                    CompactToolTile(
                        label = "Watermark",
                        icon = Icons.Outlined.BrandingWatermark,
                        iconTint = Color(0xFF0EA5E9),
                        iconBg = Color(0xFF0EA5E9).copy(alpha = 0.13f),
                        modifier = Modifier.weight(1f),
                        onClick = onWatermarkPdf
                    )
                }
            }

            item {
                ToolsCategoryHeader("Security")
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    CompactToolTile(
                        label = "Protect PDF",
                        icon = Icons.Outlined.Lock,
                        iconTint = Color(0xFFD97706),
                        iconBg = Color(0xFFD97706).copy(alpha = 0.13f),
                        modifier = Modifier.weight(1f),
                        onClick = onProtectPdf
                    )
                    CompactToolTile(
                        label = "Unlock PDF",
                        icon = Icons.Outlined.LockOpen,
                        iconTint = Color(0xFF0D9488),
                        iconBg = Color(0xFF0D9488).copy(alpha = 0.13f),
                        modifier = Modifier.weight(1f),
                        onClick = onUnlockPdf
                    )
                }
            }

            item {
                ToolsCategoryHeader("Files")
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    CompactToolTile(
                        label = "Open Any File",
                        icon = Icons.Outlined.FolderOpen,
                        iconTint = ext.rowIconTint,
                        iconBg = colors.surfaceVariant,
                        modifier = Modifier.weight(1f),
                        onClick = onOpenAnyFile
                    )
                    CompactToolTile(
                        label = "See All Files",
                        icon = Icons.Outlined.Search,
                        iconTint = ext.rowIconTint,
                        iconBg = colors.surfaceVariant,
                        modifier = Modifier.weight(1f),
                        onClick = onSeeAllFiles
                    )
                }
            }
        }
    }
}

@Composable
private fun ToolsCategoryHeader(text: String) {
    val ext = LocalExtendedColors.current
    val density = androidx.compose.ui.platform.LocalDensity.current
    Text(
        text = text.uppercase(Locale.US),
        color = ext.subtleValueText,
        fontSize = with(density) { 10.dp.toSp() },
        fontWeight = FontWeight.SemiBold,
        letterSpacing = 0.6.sp,
        modifier = Modifier.padding(start = 18.dp, top = 12.dp, bottom = 6.dp)
    )
}

@Composable
private fun CompactToolTile(
    label: String,
    icon: ImageVector,
    iconTint: Color,
    iconBg: Color,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    val colors = MaterialTheme.colorScheme
    val ext = LocalExtendedColors.current
    val density = androidx.compose.ui.platform.LocalDensity.current
    Row(
        modifier = modifier
            .clip(RoundedCornerShape(12.dp))
            .background(colors.surface)
            .border(1.dp, ext.cardBorder, RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(30.dp)
                .clip(RoundedCornerShape(8.dp))
                .background(iconBg),
            contentAlignment = Alignment.Center
        ) {
            Icon(icon, label, tint = iconTint, modifier = Modifier.size(16.dp))
        }
        Spacer(Modifier.width(8.dp))
        Text(
            text = label,
            color = colors.onSurface,
            fontSize = with(density) { 12.dp.toSp() },
            fontWeight = FontWeight.SemiBold,
            letterSpacing = (-0.2).sp,
            maxLines = 1,
            softWrap = false,
            modifier = Modifier.weight(1f)
        )
    }
}

@Composable
private fun VerticalConvertTile(
    label: String,
    icon: ImageVector,
    accent: Color,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    val colors = MaterialTheme.colorScheme
    val ext = LocalExtendedColors.current
    val density = androidx.compose.ui.platform.LocalDensity.current
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(12.dp))
            .background(colors.surface)
            .border(1.dp, ext.cardBorder, RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 6.dp, vertical = 11.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Box(
            modifier = Modifier
                .size(34.dp)
                .clip(RoundedCornerShape(9.dp))
                .background(accent.copy(alpha = 0.13f)),
            contentAlignment = Alignment.Center
        ) {
            Icon(icon, label, tint = accent, modifier = Modifier.size(18.dp))
        }
        Spacer(Modifier.height(7.dp))
        Text(
            text = label,
            color = colors.onSurface,
            fontSize = with(density) { 10.5.dp.toSp() },
            fontWeight = FontWeight.SemiBold,
            letterSpacing = (-0.2).sp,
            textAlign = TextAlign.Center,
            maxLines = 1,
            softWrap = false
        )
    }
}

@Composable
private fun HomeMajorTile(
    label: String,
    icon: ImageVector,
    accent: Color,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    val colors = MaterialTheme.colorScheme
    val ext = LocalExtendedColors.current
    val density = androidx.compose.ui.platform.LocalDensity.current
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(14.dp))
            .background(colors.surface)
            .border(1.dp, ext.cardBorder, RoundedCornerShape(14.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 4.dp, vertical = 11.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Box(
            modifier = Modifier
                .size(36.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(accent.copy(alpha = if (ext.isDark) 0.18f else 0.12f)),
            contentAlignment = Alignment.Center
        ) {
            Icon(icon, label, tint = accent, modifier = Modifier.size(19.dp))
        }
        Spacer(Modifier.height(7.dp))
        Text(
            text = label,
            color = colors.onSurface,
            fontSize = with(density) { 11.dp.toSp() },
            lineHeight = with(density) { 13.dp.toSp() },
            fontWeight = FontWeight.Medium,
            letterSpacing = (-0.2).sp,
            textAlign = TextAlign.Center,
            maxLines = 1,
            softWrap = false
        )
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
fun GmailSignInGateScreen(
    onSignedIn: (String) -> Unit
) {
    val colors = MaterialTheme.colorScheme
    val ext = LocalExtendedColors.current
    val density = androidx.compose.ui.platform.LocalDensity.current
    var showManualDialog by remember { mutableStateOf(false) }
    var emailDraft by remember { mutableStateOf("") }

    val gmailPickerLauncher = androidx.activity.compose.rememberLauncherForActivityResult(
        contract = androidx.activity.result.contract.ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == android.app.Activity.RESULT_OK) {
            val accountName = result.data?.getStringExtra(android.accounts.AccountManager.KEY_ACCOUNT_NAME)
            if (!accountName.isNullOrBlank()) {
                onSignedIn(accountName.trim())
            }
        }
    }

    fun launchOneClickGmail() {
        try {
            val intent = android.accounts.AccountManager.newChooseAccountIntent(
                null,
                null,
                arrayOf("com.google"),
                null,
                null,
                null,
                null
            )
            gmailPickerLauncher.launch(intent)
        } catch (_: Exception) {
            showManualDialog = true
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.background)
            .statusBarsPadding()
            .padding(horizontal = 28.dp)
    ) {
        Column(
            modifier = Modifier
                .align(Alignment.Center)
                .fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Box(
                modifier = Modifier
                    .size(76.dp)
                    .clip(RoundedCornerShape(22.dp))
                    .background(Color(0xFFF6F7F9))
                    .border(1.dp, colors.outlineVariant.copy(alpha = 0.6f), RoundedCornerShape(22.dp)),
                contentAlignment = Alignment.Center
            ) {
                Image(
                    painter = androidx.compose.ui.res.painterResource(id = com.fsuite.app.R.drawable.fsuite_logo),
                    contentDescription = "F-Suite",
                    contentScale = androidx.compose.ui.layout.ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
            }
            Spacer(Modifier.height(24.dp))
            Text(
                text = "Welcome to F-Suite",
                color = colors.onBackground,
                fontSize = with(density) { 22.dp.toSp() },
                fontWeight = FontWeight.Bold,
                letterSpacing = (-0.4).sp,
                textAlign = TextAlign.Center
            )
            Spacer(Modifier.height(6.dp))
            Text(
                text = "Sign in with Gmail to continue",
                color = ext.subtleValueText,
                fontSize = with(density) { 13.dp.toSp() },
                textAlign = TextAlign.Center
            )
            Spacer(Modifier.height(34.dp))
            Button(
                onClick = { launchOneClickGmail() },
                shape = RoundedCornerShape(14.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = BrandVolt,
                    contentColor = BrandVoltDarkText
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(52.dp)
            ) {
                Icon(Icons.Outlined.MailOutline, null, modifier = Modifier.size(19.dp))
                Spacer(Modifier.width(10.dp))
                Text(
                    text = "Continue with Gmail",
                    fontSize = with(density) { 14.5.dp.toSp() },
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    softWrap = false
                )
            }
            Spacer(Modifier.height(10.dp))
            TextButton(onClick = { showManualDialog = true }) {
                Text(
                    text = "Enter Gmail manually",
                    color = ext.subtleValueText,
                    fontSize = with(density) { 12.dp.toSp() },
                    fontWeight = FontWeight.Medium
                )
            }
        }

        Text(
            text = "Built by Abhijnan Baidya",
            color = ext.subtleValueText.copy(alpha = 0.65f),
            fontSize = with(density) { 11.dp.toSp() },
            textAlign = TextAlign.Center,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = 32.dp)
        )
    }

    if (showManualDialog) {
        val trimmed = emailDraft.trim()
        val isValid = trimmed.contains("@") && trimmed.contains(".") && trimmed.length >= 6
        AlertDialog(
            onDismissRequest = { showManualDialog = false },
            containerColor = colors.surface,
            title = {
                Text(
                    "Enter Gmail",
                    color = colors.onSurface,
                    fontSize = with(density) { 16.dp.toSp() },
                    fontWeight = FontWeight.SemiBold
                )
            },
            text = {
                OutlinedTextField(
                    value = emailDraft,
                    onValueChange = { emailDraft = it },
                    placeholder = { Text("name@gmail.com") },
                    singleLine = true,
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = if (ext.isDark) BrandVolt else Color(0xFF0F172A),
                        unfocusedBorderColor = ext.cardBorder
                    ),
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        showManualDialog = false
                        onSignedIn(trimmed)
                    },
                    enabled = isValid,
                    colors = ButtonDefaults.buttonColors(containerColor = BrandVolt, contentColor = BrandVoltDarkText)
                ) { Text("Continue", fontWeight = FontWeight.Bold) }
            },
            dismissButton = {
                TextButton(onClick = { showManualDialog = false }) {
                    Text("Cancel", color = colors.onSurface, fontWeight = FontWeight.Medium)
                }
            }
        )
    }
}

@Composable
fun SettingsScreen(
    settings: FSuiteSettings,
    isCheckingUpdate: Boolean,
    updateStatusMessage: String?,
    cacheSizeLabel: String = "",
    onClearCache: () -> Unit = {},
    onUpdateSettings: ((FSuiteSettings) -> FSuiteSettings) -> Unit,
    onCheckUpdates: () -> Unit,
    onBack: () -> Unit = {}
) {
    val colors = MaterialTheme.colorScheme
    val ext = LocalExtendedColors.current
    val density = androidx.compose.ui.platform.LocalDensity.current

    // Crisp, system-font-scale-independent sizes for a clean professional layout
    val headerSize = with(density) { 17.dp.toSp() }
    val rowTextSize = with(density) { 13.5.dp.toSp() }
    val metaTextSize = with(density) { 11.5.dp.toSp() }

    var showEmailDialog by remember { mutableStateOf(false) }
    var showClearCacheDialog by remember { mutableStateOf(false) }
    var showLogoutDialog by remember { mutableStateOf(false) }
    var emailDraft by remember(settings.backupEmail) { mutableStateOf(settings.backupEmail) }
    var activePolicyDialog by remember { mutableStateOf<Pair<String, String>?>(null) }
    val ctx = LocalContext.current
    val gmailPickerLauncher = androidx.activity.compose.rememberLauncherForActivityResult(
        contract = androidx.activity.result.contract.ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == android.app.Activity.RESULT_OK) {
            val accountName = result.data?.getStringExtra(android.accounts.AccountManager.KEY_ACCOUNT_NAME)
            if (!accountName.isNullOrBlank()) {
                onUpdateSettings { it.copy(backupEmail = accountName.trim()) }
            }
        }
    }

    fun launchGmailSignIn() {
        try {
            val intent = android.accounts.AccountManager.newChooseAccountIntent(
                null,
                null,
                arrayOf("com.google"),
                null,
                null,
                null,
                null
            )
            gmailPickerLauncher.launch(intent)
        } catch (_: Exception) {
            emailDraft = settings.backupEmail
            showEmailDialog = true
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.background)
    ) {
        // Minimal pinned header
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(colors.background)
                .statusBarsPadding()
                .padding(horizontal = 6.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onBack, modifier = Modifier.size(40.dp)) {
                Icon(
                    Icons.AutoMirrored.Outlined.ArrowBack,
                    "Back",
                    tint = colors.onBackground,
                    modifier = Modifier.size(20.dp)
                )
            }
            Spacer(Modifier.width(2.dp))
            Text(
                text = "Account & Settings",
                color = colors.onBackground,
                fontSize = headerSize,
                fontWeight = FontWeight.SemiBold,
                letterSpacing = (-0.2).sp
            )
        }

        HorizontalDivider(color = ext.dividerColor)

        LazyColumn(
            modifier = Modifier.weight(1f).fillMaxWidth(),
            contentPadding = PaddingValues(top = 8.dp, bottom = 32.dp)
        ) {
            item {
                SectionTitle("Account")
                SettingsCard {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                if (settings.backupEmail.isBlank()) {
                                    launchGmailSignIn()
                                } else {
                                    emailDraft = settings.backupEmail
                                    showEmailDialog = true
                                }
                            }
                            .padding(horizontal = 14.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            modifier = Modifier
                                .size(30.dp)
                                .clip(CircleShape)
                                .background(if (settings.backupEmail.isNotBlank()) BrandVolt else colors.surfaceVariant),
                            contentAlignment = Alignment.Center
                        ) {
                            if (settings.backupEmail.isNotBlank()) {
                                Text(
                                    text = settings.backupEmail.first().uppercaseChar().toString(),
                                    color = BrandVoltDarkText,
                                    fontSize = with(density) { 13.dp.toSp() },
                                    fontWeight = FontWeight.Bold
                                )
                            } else {
                                Icon(Icons.Outlined.Person, null, tint = colors.onSurface, modifier = Modifier.size(16.dp))
                            }
                        }
                        Spacer(Modifier.width(12.dp))
                        Text(
                            text = if (settings.backupEmail.isNotBlank()) settings.backupEmail else "Sign in with Gmail",
                            color = colors.onSurface,
                            fontSize = rowTextSize,
                            fontWeight = FontWeight.Medium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        Icon(Icons.Outlined.ChevronRight, null, tint = ext.subtleValueText, modifier = Modifier.size(17.dp))
                    }
                }
            }

            item {
                SectionTitle("Backup")
                SettingsCard {
                    SettingsToggleRow(
                        title = "Auto-backup to Drive",
                        checked = settings.driveBackupEnabled
                    ) { enabled ->
                        onUpdateSettings { it.copy(driveBackupEnabled = enabled) }
                    }
                }
            }

            item {
                SectionTitle("Appearance")
                SettingsCard {
                    SettingsToggleRow(
                        title = "Dark mode",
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
                        checked = settings.showGridOverlay
                    ) { v -> onUpdateSettings { it.copy(showGridOverlay = v) } }
                }
            }

            item {
                SectionTitle("Storage")
                SettingsCard {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { showClearCacheDialog = true }
                            .padding(horizontal = 14.dp, vertical = 13.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = "Clear cache",
                            color = colors.onSurface,
                            fontSize = rowTextSize,
                            fontWeight = FontWeight.Medium
                        )
                        if (cacheSizeLabel.isNotBlank()) {
                            Text(
                                text = cacheSizeLabel,
                                color = ext.subtleValueText,
                                fontSize = metaTextSize,
                                fontWeight = FontWeight.Normal
                            )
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
                            .padding(horizontal = 14.dp, vertical = 13.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.SystemUpdate,
                            contentDescription = null,
                            tint = ext.rowIconTint,
                            modifier = Modifier.size(17.dp)
                        )
                        Spacer(Modifier.width(12.dp))
                        Text(
                            text = if (isCheckingUpdate) "Checking..." else "Check for updates",
                            color = colors.onSurface,
                            fontSize = rowTextSize,
                            fontWeight = FontWeight.Medium,
                            modifier = Modifier.weight(1f)
                        )
                        if (!isCheckingUpdate && !updateStatusMessage.isNullOrBlank()) {
                            Text(
                                text = updateStatusMessage,
                                color = ext.subtleValueText,
                                fontSize = metaTextSize,
                                maxLines = 1
                            )
                        } else {
                            Icon(Icons.Outlined.ChevronRight, null, tint = ext.subtleValueText, modifier = Modifier.size(17.dp))
                        }
                    }
                }
            }

            item {
                SectionTitle("About")
                SettingsCard {
                    SettingsNavRow(Icons.Outlined.Policy, "Privacy Policy") {
                        activePolicyDialog = "Privacy Policy" to PRIVACY_POLICY_TEXT
                    }
                    HorizontalDivider(color = ext.dividerColor, modifier = Modifier.padding(horizontal = 14.dp))
                    SettingsNavRow(Icons.Outlined.Info, "Terms of Use") {
                        activePolicyDialog = "Terms of Use" to TERMS_OF_USE_TEXT
                    }
                    HorizontalDivider(color = ext.dividerColor, modifier = Modifier.padding(horizontal = 14.dp))
                    SettingsNavRow(Icons.Outlined.MailOutline, "Open Source Licenses") {
                        activePolicyDialog = "Open Source Licenses" to OPEN_SOURCE_TEXT
                    }
                }
            }

            if (settings.backupEmail.isNotBlank()) {
                item {
                    Spacer(Modifier.height(18.dp))
                    SettingsCard {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { showLogoutDialog = true }
                                .padding(horizontal = 14.dp, vertical = 13.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.Center
                        ) {
                            Text(
                                text = "Log out",
                                color = PdfAccent,
                                fontSize = rowTextSize,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }
                }
            }

            item {
                Spacer(Modifier.height(22.dp))
                Text(
                    text = "Built by Abhijnan Baidya",
                    color = ext.subtleValueText.copy(alpha = 0.72f),
                    fontSize = with(density) { 11.dp.toSp() },
                    fontWeight = FontWeight.Normal,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }
    }

    if (showLogoutDialog) {
        AlertDialog(
            onDismissRequest = { showLogoutDialog = false },
            containerColor = colors.surface,
            title = {
                Text(
                    "Log out?",
                    color = colors.onSurface,
                    fontSize = with(density) { 16.dp.toSp() },
                    fontWeight = FontWeight.SemiBold
                )
            },
            text = {
                Text(
                    text = "Log out of ${settings.backupEmail}?",
                    color = ext.subtleValueText,
                    fontSize = with(density) { 13.dp.toSp() }
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        showLogoutDialog = false
                        onUpdateSettings { it.copy(backupEmail = "", driveBackupEnabled = false) }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = PdfAccent, contentColor = Color.White)
                ) { Text("Log out", fontWeight = FontWeight.SemiBold, fontSize = with(density) { 13.dp.toSp() }) }
            },
            dismissButton = {
                TextButton(onClick = { showLogoutDialog = false }) {
                    Text("Cancel", color = colors.onSurface, fontWeight = FontWeight.Medium, fontSize = with(density) { 13.dp.toSp() })
                }
            }
        )
    }

    if (showClearCacheDialog) {
        AlertDialog(
            onDismissRequest = { showClearCacheDialog = false },
            containerColor = colors.surface,
            title = {
                Text(
                    "Clear cache?",
                    color = colors.onSurface,
                    fontSize = with(density) { 16.dp.toSp() },
                    fontWeight = FontWeight.SemiBold
                )
            },
            text = {
                Text(
                    text = if (cacheSizeLabel.isNotBlank()) {
                        "Remove $cacheSizeLabel of temporary cache files? Your saved PDFs and scans will not be deleted."
                    } else {
                        "Remove temporary cache files? Your saved PDFs and scans will not be deleted."
                    },
                    color = ext.subtleValueText,
                    fontSize = with(density) { 13.dp.toSp() },
                    lineHeight = with(density) { 18.dp.toSp() }
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        showClearCacheDialog = false
                        onClearCache()
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = BrandVolt, contentColor = BrandVoltDarkText)
                ) { Text("Clear", fontWeight = FontWeight.SemiBold, fontSize = with(density) { 13.dp.toSp() }) }
            },
            dismissButton = {
                TextButton(onClick = { showClearCacheDialog = false }) {
                    Text("Cancel", color = colors.onSurface, fontWeight = FontWeight.Medium, fontSize = with(density) { 13.dp.toSp() })
                }
            }
        )
    }

    if (showEmailDialog) {
        AlertDialog(
            onDismissRequest = { showEmailDialog = false },
            containerColor = colors.surface,
            title = {
                Text(
                    "Gmail Account",
                    color = colors.onSurface,
                    fontSize = with(density) { 16.dp.toSp() },
                    fontWeight = FontWeight.SemiBold
                )
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(
                        value = emailDraft,
                        onValueChange = { emailDraft = it },
                        placeholder = { Text("name@gmail.com", fontSize = rowTextSize) },
                        singleLine = true,
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = if (ext.isDark) Color(0xFFECEEF2) else Color(0xFF0F172A),
                            focusedLabelColor = if (ext.isDark) Color(0xFFECEEF2) else Color(0xFF0F172A),
                            cursorColor = if (ext.isDark) Color(0xFFECEEF2) else Color(0xFF0F172A),
                            unfocusedBorderColor = ext.cardBorder
                        ),
                        modifier = Modifier.fillMaxWidth()
                    )
                    TextButton(onClick = {
                        showEmailDialog = false
                        launchGmailSignIn()
                    }) {
                        Text(
                            "Choose Google account",
                            color = colors.onSurface,
                            fontSize = with(density) { 12.dp.toSp() },
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        onUpdateSettings { it.copy(backupEmail = emailDraft.trim()) }
                        showEmailDialog = false
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = BrandVolt, contentColor = BrandVoltDarkText)
                ) { Text("Save", fontWeight = FontWeight.SemiBold, fontSize = with(density) { 13.dp.toSp() }) }
            },
            dismissButton = {
                TextButton(onClick = { showEmailDialog = false }) {
                    Text("Cancel", color = colors.onSurface, fontWeight = FontWeight.Medium, fontSize = with(density) { 13.dp.toSp() })
                }
            }
        )
    }

    activePolicyDialog?.let { (title, body) ->
        AlertDialog(
            onDismissRequest = { activePolicyDialog = null },
            containerColor = colors.surface,
            title = {
                Text(
                    title,
                    color = colors.onSurface,
                    fontSize = with(density) { 16.dp.toSp() },
                    fontWeight = FontWeight.SemiBold
                )
            },
            text = {
                Text(
                    text = body,
                    color = colors.onSurface.copy(alpha = 0.86f),
                    fontSize = with(density) { 12.5.dp.toSp() },
                    lineHeight = with(density) { 18.dp.toSp() }
                )
            },
            confirmButton = {
                Button(
                    onClick = { activePolicyDialog = null },
                    colors = ButtonDefaults.buttonColors(containerColor = BrandVolt, contentColor = BrandVoltDarkText)
                ) { Text("Close", fontWeight = FontWeight.SemiBold, fontSize = with(density) { 13.dp.toSp() }) }
            }
        )
    }
}

@Composable
private fun SettingsNavRow(
    icon: ImageVector,
    title: String,
    onClick: () -> Unit
) {
    val colors = MaterialTheme.colorScheme
    val ext = LocalExtendedColors.current
    val density = androidx.compose.ui.platform.LocalDensity.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 12.5.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(icon, null, tint = ext.rowIconTint, modifier = Modifier.size(17.dp))
        Spacer(Modifier.width(12.dp))
        Text(
            text = title,
            color = colors.onSurface,
            fontSize = with(density) { 13.5.dp.toSp() },
            fontWeight = FontWeight.Medium,
            modifier = Modifier.weight(1f)
        )
        Icon(Icons.Outlined.ChevronRight, null, tint = ext.subtleValueText, modifier = Modifier.size(17.dp))
    }
}

private const val PRIVACY_POLICY_TEXT =
    "F-Suite processes all document scanning, PDF creation, compression, editing, and file viewing 100% locally on your device.\n\n" +
        "• Zero ads, zero trackers, zero analytics.\n" +
        "• Your documents and photos are never uploaded to our servers.\n" +
        "• Any backup email you enter stays strictly on your phone and is only used when you tap Email Backup.\n" +
        "• F-Suite only connects to GitHub Releases to check for and download official app updates."

private const val TERMS_OF_USE_TEXT =
    "F-Suite is provided free of charge for personal and corporate document scanning and viewing.\n\n" +
        "• You retain full ownership of all documents you scan, edit, or open.\n" +
        "• Please keep backups of critical records before deleting or overwriting files.\n" +
        "• App updates are delivered through official F-Suite GitHub Releases."

private const val OPEN_SOURCE_TEXT =
    "F-Suite is built with modern open-source Android libraries:\n\n" +
        "• Jetpack Compose & Material 3 (Apache 2.0)\n" +
        "• AndroidX CameraX (Apache 2.0)\n" +
        "• Kotlin Coroutines (Apache 2.0)\n" +
        "• Inter Font Family (SIL Open Font License)"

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
            .padding(horizontal = 16.dp, vertical = 5.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(colors.surface)
            .border(1.dp, ext.cardBorder, RoundedCornerShape(16.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        // Crisp miniature page preview thumbnail
        Box(
            modifier = Modifier
                .size(width = 56.dp, height = 72.dp)
                .clip(RoundedCornerShape(8.dp))
                .background(if (preview != null) Color.White else doc.category.accent.copy(alpha = 0.12f))
                .border(1.dp, ext.cardBorder, RoundedCornerShape(8.dp)),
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
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold
                )
            }
        }

        Spacer(Modifier.width(12.dp))

        Column(
            modifier = Modifier.weight(1f).height(72.dp),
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
    val density = androidx.compose.ui.platform.LocalDensity.current
    Text(
        text = text.uppercase(Locale.US),
        color = ext.subtleValueText,
        fontSize = with(density) { 10.5.dp.toSp() },
        fontWeight = FontWeight.SemiBold,
        letterSpacing = 0.6.sp,
        modifier = Modifier.padding(start = 22.dp, top = 16.dp, bottom = 6.dp)
    )
}

@Composable
private fun SettingsCard(content: @Composable () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val ext = LocalExtendedColors.current
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp)
            .clip(RoundedCornerShape(13.dp))
            .background(colors.surface)
            .border(1.dp, ext.cardBorder, RoundedCornerShape(13.dp))
    ) {
        content()
    }
}

@Composable
private fun SettingsToggleRow(
    title: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    val colors = MaterialTheme.colorScheme
    val ext = LocalExtendedColors.current
    val density = androidx.compose.ui.platform.LocalDensity.current
    val trackColor by animateColorAsState(
        targetValue = if (checked) {
            if (ext.isDark) BrandVolt else Color(0xFF0F172A)
        } else {
            colors.surfaceVariant
        },
        label = "toggleTrack"
    )
    val thumbOffset by animateDpAsState(
        targetValue = if (checked) 16.dp else 2.dp,
        label = "toggleThumb"
    )
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onCheckedChange(!checked) }
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = title,
            color = colors.onSurface,
            fontSize = with(density) { 13.5.dp.toSp() },
            fontWeight = FontWeight.Medium,
            modifier = Modifier.weight(1f)
        )
        Spacer(Modifier.width(12.dp))
        // Compact custom pill toggle instead of chunky Material Switch
        Box(
            modifier = Modifier
                .size(width = 36.dp, height = 20.dp)
                .clip(CircleShape)
                .background(trackColor),
            contentAlignment = Alignment.CenterStart
        ) {
            Box(
                modifier = Modifier
                    .offset(x = thumbOffset)
                    .size(16.dp)
                    .clip(CircleShape)
                    .background(if (checked) { if (ext.isDark) BrandVoltDarkText else Color.White } else colors.onSurface.copy(alpha = 0.72f))
            )
        }
    }
}
