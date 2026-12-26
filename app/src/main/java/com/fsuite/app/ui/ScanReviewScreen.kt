package com.fsuite.app.ui

import android.content.Intent
import android.graphics.Bitmap
import android.graphics.PointF
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.ui.platform.LocalContext
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.RotateRight
import androidx.compose.material.icons.automirrored.outlined.Undo
import androidx.compose.material.icons.outlined.AddPhotoAlternate
import androidx.compose.material.icons.outlined.AutoFixHigh
import androidx.compose.material.icons.outlined.CameraAlt
import androidx.compose.material.icons.outlined.ChevronLeft
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.Crop
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import kotlinx.coroutines.launch
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.fsuite.app.data.PdfPageSize
import com.fsuite.app.data.ScanFilter
import com.fsuite.app.scanner.DocQuad
import com.fsuite.app.scanner.DocumentEdgeDetector
import com.fsuite.app.scanner.DocumentProcessor
import com.fsuite.app.scanner.ScannedPage
import com.fsuite.app.ui.theme.BrandVolt
import com.fsuite.app.ui.theme.BrandVoltDarkText
import com.fsuite.app.ui.theme.BrandVoltSubtle
import com.fsuite.app.ui.theme.LocalExtendedColors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.hypot
import kotlin.math.min

private enum class ReviewTool { CROP, FILTER }

/**
 * Adobe Scan-inspired review screen with F-Suite's subtle BrandVolt theme:
 * - Inline crop frame with 4 corner circles + 4 edge midpoint bars
 * - Page switcher (< Page X of Y >) + quick Add Page & Delete Page
 * - Toolbar: Retake, Crop, Rotate, Filter, Magic Eraser
 * - Fixed single-line "Keep scan" & "Save PDF" pills
 * - Save PDF dialog with PDF name, Destination (Documents/F-Suite) & Page size
 */
@Composable
fun ScanReviewScreen(
    pages: List<ScannedPage>,
    defaultPageSize: PdfPageSize,
    isSavingPdf: Boolean,
    saveProgressText: String,
    saveProgressFraction: Float,
    onUpdatePage: (ScannedPage) -> Unit,
    onDeletePage: (String) -> Unit,
    onDiscardAll: () -> Unit,
    onKeepScanning: () -> Unit,
    onRetakePage: (Int) -> Unit,
    onSavePdf: (fileName: String, pageSize: PdfPageSize, destinationTreeUri: Uri?) -> Unit,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val colors = MaterialTheme.colorScheme
    val ext = LocalExtendedColors.current
    val accent = BrandVoltSubtle
    val cropAccent = Color(0xFFE2E8F0) // Clean subtle slate-white instead of neon green everywhere

    var customDestUri by remember { mutableStateOf<Uri?>(null) }
    var customDestLabel by remember { mutableStateOf("Documents/F-Suite") }

    val folderPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocumentTree()
    ) { treeUri: Uri? ->
        if (treeUri != null) {
            try {
                context.contentResolver.takePersistableUriPermission(
                    treeUri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                )
            } catch (_: Exception) {
            }
            customDestUri = treeUri
            val rawPath = Uri.decode(treeUri.lastPathSegment ?: "")
                .substringAfter(':')
                .ifBlank { "Selected folder" }
            customDestLabel = rawPath
        }
    }

    var currentIdx by remember { mutableIntStateOf(pages.lastIndex.coerceAtLeast(0)) }
    val safeIdx = currentIdx.coerceIn(0, (pages.size - 1).coerceAtLeast(0))
    val activePage = pages.getOrNull(safeIdx)

    var activeTool by remember { mutableStateOf(ReviewTool.CROP) }
    var showSaveDialog by remember { mutableStateOf(false) }
    var showDiscardConfirm by remember { mutableStateOf(false) }
    var previewBitmap by remember { mutableStateOf<Bitmap?>(null) }
    var draftFileName by remember {
        mutableStateOf("F-Suite_${SimpleDateFormat("yyyy-MM-dd_hh.mma", Locale.US).format(Date())}")
    }
    var selectedPageSize by remember { mutableStateOf(defaultPageSize) }

    // Intercept system back button to show Discard / Continue confirmation before losing scanned pages
    androidx.activity.compose.BackHandler(enabled = !showSaveDialog) {
        if (showDiscardConfirm) {
            showDiscardConfirm = false
        } else {
            showDiscardConfirm = true
        }
    }

    LaunchedEffect(pages.size) {
        if (currentIdx >= pages.size) currentIdx = (pages.size - 1).coerceAtLeast(0)
    }

    LaunchedEffect(
        activePage?.rawFile?.absolutePath,
        activePage?.rotationSteps,
        activePage?.filter,
        activePage?.eraseStrokes?.size,
        activeTool
    ) {
        val page = activePage ?: return@LaunchedEffect
        previewBitmap = withContext(Dispatchers.IO) {
            if (activeTool == ReviewTool.CROP) {
                val raw = DocumentProcessor.decodeFileBounded(page.rawFile, maxDim = 1500) ?: return@withContext null
                val rot = (page.rotationSteps % 4) * 90f
                if (rot != 0f) DocumentProcessor.rotateBitmap(raw, rot, recycleSource = true) else raw
            } else {
                DocumentProcessor.renderProcessedPage(page, maxDim = 1400)
            }
        }
    }

    if (activePage == null) {
        Box(
            modifier = Modifier.fillMaxSize().background(Color(0xFF101318)),
            contentAlignment = Alignment.Center
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text("No pages scanned", color = Color(0xFF94A3B8), fontSize = 14.sp)
                Spacer(Modifier.height(14.dp))
                Button(
                    onClick = onKeepScanning,
                    shape = RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = accent, contentColor = BrandVoltDarkText)
                ) { Text("Scan page", fontWeight = FontWeight.SemiBold) }
            }
        }
        return
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xFF0E1116))
    ) {
        // Dark sleek top bar (mirrors Adobe Scan focus mode)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(Color(0xFF0E1116))
                .statusBarsPadding()
                .padding(horizontal = 8.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = { showDiscardConfirm = true }) {
                Icon(Icons.Outlined.Home, "Home", tint = Color.White)
            }
            Text(
                text = draftFileName,
                color = Color.White,
                fontSize = 15.5.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                modifier = Modifier.weight(1f).clickable { showSaveDialog = true }
            )
            if (activeTool == ReviewTool.FILTER) {
                // Keep top bar ultra-clean without eraser undo
            }
            IconButton(
                onClick = {
                    val targetId = activePage.id
                    onDeletePage(targetId)
                    if (currentIdx > 0 && currentIdx >= pages.size - 1) currentIdx--
                }
            ) {
                Icon(Icons.Outlined.DeleteOutline, "Delete page", tint = Color.White.copy(alpha = 0.85f))
            }
        }

        if (isSavingPdf) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(Color(0xFF171B22))
                    .padding(horizontal = 16.dp, vertical = 8.dp)
            ) {
                Text(saveProgressText, color = accent, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.height(5.dp))
                LinearProgressIndicator(
                    progress = { saveProgressFraction },
                    modifier = Modifier.fillMaxWidth().height(4.dp).clip(RoundedCornerShape(999.dp)),
                    color = accent,
                    trackColor = Color(0xFF282E3A)
                )
            }
        }

        // Main preview canvas with inline Adobe-style crop handles OR Magic Eraser
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .background(Color(0xFF1B1F27))
                .padding(horizontal = 18.dp, vertical = 14.dp),
            contentAlignment = Alignment.Center
        ) {
            val bmp = previewBitmap
            if (bmp != null && !bmp.isRecycled) {
                when (activeTool) {
                    ReviewTool.CROP -> AdobeStyleCropper(
                        bitmap = bmp,
                        quad = activePage.quad,
                        accentColor = cropAccent,
                        onQuadChanged = { nextQuad -> onUpdatePage(activePage.copy(quad = nextQuad)) }
                    )
                    ReviewTool.FILTER -> Image(
                        bitmap = bmp.asImageBitmap(),
                        contentDescription = "Scanned page ${safeIdx + 1}",
                        contentScale = ContentScale.Fit,
                        modifier = Modifier.fillMaxSize()
                    )
                }
            } else {
                CircularProgressIndicator(color = accent, strokeWidth = 2.5.dp)
            }
        }

        // Adobe Scan-style quick crop actions: Auto-detect & Full page (shown in Crop mode)
        if (activeTool == ReviewTool.CROP) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(Color(0xFF1B1F27))
                    .padding(top = 8.dp, bottom = 2.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterHorizontally),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .background(Color(0xFF0E1116))
                        .border(1.dp, Color.White.copy(alpha = 0.25f), RoundedCornerShape(8.dp))
                        .clickable {
                            val bmp = previewBitmap ?: return@clickable
                            val pageSnapshot = activePage
                            scope.launch {
                                val detected = withContext(Dispatchers.IO) {
                                    com.fsuite.app.scanner.FairScanSegmenter.initialize(context)
                                    DocumentEdgeDetector.detectFromBitmap(bmp)
                                }
                                onUpdatePage(pageSnapshot.copy(quad = detected))
                            }
                        }
                        .padding(horizontal = 14.dp, vertical = 7.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(Icons.Outlined.AutoFixHigh, null, tint = accent, modifier = Modifier.size(15.dp))
                    Text("Auto-detect", color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Medium)
                }
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .background(Color(0xFF0E1116))
                        .border(1.dp, Color.White.copy(alpha = 0.25f), RoundedCornerShape(8.dp))
                        .clickable {
                            onUpdatePage(activePage.copy(quad = DocQuad.defaultInset(0f)))
                        }
                        .padding(horizontal = 14.dp, vertical = 7.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(Icons.Outlined.Crop, null, tint = Color.White, modifier = Modifier.size(15.dp))
                    Text("Full page", color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Medium)
                }
            }
        }

        // Page switcher row: <  [+]  [Page X of Y]  >
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(Color(0xFF1B1F27))
                .padding(horizontal = 20.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(
                onClick = { if (safeIdx > 0) currentIdx = safeIdx - 1 },
                enabled = safeIdx > 0,
                modifier = Modifier.size(34.dp).clip(CircleShape).background(Color(0xFF0E1116))
            ) {
                Icon(
                    Icons.Outlined.ChevronLeft,
                    "Previous page",
                    tint = if (safeIdx > 0) Color.White else Color.White.copy(alpha = 0.25f)
                )
            }

            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Box(
                    modifier = Modifier
                        .size(34.dp)
                        .clip(CircleShape)
                        .background(Color(0xFF0E1116))
                        .clickable { onKeepScanning() },
                    contentAlignment = Alignment.Center
                ) {
                    Icon(Icons.Outlined.AddPhotoAlternate, "Add page", tint = Color.White, modifier = Modifier.size(18.dp))
                }
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(999.dp))
                        .background(Color(0xFF0E1116))
                        .padding(horizontal = 16.dp, vertical = 7.dp)
                ) {
                    Text(
                        text = "Page ${safeIdx + 1} of ${pages.size}",
                        color = Color.White,
                        fontSize = 12.5.sp,
                        fontWeight = FontWeight.Medium
                    )
                }
            }

            IconButton(
                onClick = { if (safeIdx < pages.lastIndex) currentIdx = safeIdx + 1 },
                enabled = safeIdx < pages.lastIndex,
                modifier = Modifier.size(34.dp).clip(CircleShape).background(Color(0xFF0E1116))
            ) {
                Icon(
                    Icons.Outlined.ChevronRight,
                    "Next page",
                    tint = if (safeIdx < pages.lastIndex) Color.White else Color.White.copy(alpha = 0.25f)
                )
            }
        }

        // Optional Filter tray (shown when Filter tool is tapped)
        if (activeTool == ReviewTool.FILTER) {
            LazyRow(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(Color(0xFF141820))
                    .padding(vertical = 8.dp),
                contentPadding = PaddingValues(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(ScanFilter.entries) { filter ->
                    val selected = activePage.filter == filter
                    val label = if (filter == ScanFilter.ORIGINAL) "Natural" else filter.shortLabel
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(10.dp))
                            .background(if (selected) accent else Color(0xFF232833))
                            .clickable { onUpdatePage(activePage.copy(filter = filter)) }
                            .padding(horizontal = 14.dp, vertical = 7.dp)
                    ) {
                        Text(
                            text = label,
                            color = if (selected) BrandVoltDarkText else Color.White,
                            fontSize = 12.sp,
                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                            maxLines = 1,
                            softWrap = false
                        )
                    }
                }
            }
        }

        // Clean 4-tool bar: Retake, Crop, Rotate, Filter (Eraser removed)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(Color(0xFF0E1116))
                .padding(horizontal = 6.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.SpaceAround,
            verticalAlignment = Alignment.CenterVertically
        ) {
            ScanBarTool(Icons.Outlined.CameraAlt, "Retake", false) { onRetakePage(safeIdx) }
            ScanBarTool(Icons.Outlined.Crop, "Crop", activeTool == ReviewTool.CROP) { activeTool = ReviewTool.CROP }
            ScanBarTool(Icons.AutoMirrored.Outlined.RotateRight, "Rotate", false) {
                onUpdatePage(
                    activePage.copy(
                        rotationSteps = (activePage.rotationSteps + 1) % 4,
                        quad = DocQuad.defaultInset(0f)
                    )
                )
            }
            ScanBarTool(Icons.Outlined.Tune, "Filter", activeTool == ReviewTool.FILTER) { activeTool = ReviewTool.FILTER }
        }

        // Fixed single-line Keep scan & Save PDF buttons (zero wrapping/moving!)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(Color(0xFF0E1116))
                .navigationBarsPadding()
                .padding(start = 16.dp, end = 16.dp, bottom = 14.dp, top = 2.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            OutlinedButton(
                onClick = onKeepScanning,
                shape = RoundedCornerShape(999.dp),
                border = BorderStroke(1.dp, Color.White.copy(alpha = 0.5f)),
                modifier = Modifier.weight(1f).height(46.dp)
            ) {
                Text(
                    text = "Keep scan",
                    color = Color.White,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    softWrap = false
                )
            }
            Button(
                onClick = { showSaveDialog = true },
                enabled = !isSavingPdf,
                shape = RoundedCornerShape(999.dp),
                colors = ButtonDefaults.buttonColors(containerColor = accent, contentColor = BrandVoltDarkText),
                modifier = Modifier.weight(1f).height(46.dp)
            ) {
                Text(
                    text = "Save PDF",
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    softWrap = false
                )
            }
        }
    }

    if (showDiscardConfirm) {
        AlertDialog(
            onDismissRequest = { showDiscardConfirm = false },
            containerColor = colors.surface,
            title = { Text("Leave without saving?", color = colors.onSurface, fontWeight = FontWeight.SemiBold) },
            text = { Text("You have ${pages.size} unsaved scanned page(s).", color = ext.subtleValueText) },
            confirmButton = {
                Button(
                    onClick = { showDiscardConfirm = false },
                    colors = ButtonDefaults.buttonColors(containerColor = BrandVolt, contentColor = BrandVoltDarkText)
                ) { Text("Continue", fontWeight = FontWeight.SemiBold) }
            },
            dismissButton = {
                TextButton(onClick = { showDiscardConfirm = false; onDiscardAll() }) {
                    Text("Discard", color = colors.error, fontWeight = FontWeight.SemiBold)
                }
            }
        )
    }

    if (showSaveDialog) {
        AlertDialog(
            onDismissRequest = { showSaveDialog = false },
            containerColor = colors.surface,
            title = { Text("Save PDF", color = colors.onSurface, fontWeight = FontWeight.SemiBold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    OutlinedTextField(
                        value = draftFileName,
                        onValueChange = { draftFileName = it },
                        label = { Text("PDF name") },
                        singleLine = true,
                        shape = RoundedCornerShape(12.dp),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = Color(0xFF4D7C0F),
                            focusedLabelColor = Color(0xFF4D7C0F)
                        ),
                        modifier = Modifier.fillMaxWidth()
                    )
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(colors.surfaceVariant)
                            .clickable { folderPickerLauncher.launch(customDestUri) }
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(Icons.Outlined.Folder, null, tint = Color(0xFF4D7C0F), modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(9.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Destination", color = ext.subtleValueText, fontSize = 10.5.sp)
                            Text(customDestLabel, color = colors.onSurface, fontSize = 12.5.sp, fontWeight = FontWeight.Medium)
                        }
                        Icon(Icons.Outlined.ChevronRight, "Choose folder", tint = ext.subtleValueText, modifier = Modifier.size(18.dp))
                    }
                    Text("Page size", color = ext.subtleValueText, fontSize = 12.sp, fontWeight = FontWeight.Medium)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        PdfPageSize.entries.forEach { sz ->
                            val selected = selectedPageSize == sz
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(if (selected) accent else colors.surfaceVariant)
                                    .clickable { selectedPageSize = sz }
                                    .padding(vertical = 8.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = if (sz == PdfPageSize.FIT_IMAGE) "Fit" else sz.label,
                                    color = if (selected) BrandVoltDarkText else colors.onSurface,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    softWrap = false
                                )
                            }
                        }
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        showSaveDialog = false
                        onSavePdf(draftFileName.trim().ifBlank { "F-Suite_Scan" }, selectedPageSize, customDestUri)
                    },
                    shape = RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = accent, contentColor = BrandVoltDarkText)
                ) { Text("Save PDF", fontWeight = FontWeight.Bold) }
            },
            dismissButton = {
                TextButton(onClick = { showSaveDialog = false }) {
                    Text("Cancel", color = colors.onSurface, fontWeight = FontWeight.Medium)
                }
            }
        )
    }
}

@Composable
private fun ScanBarTool(
    icon: ImageVector,
    label: String,
    active: Boolean,
    onClick: () -> Unit
) {
    val tint = if (active) BrandVoltSubtle else Color.White.copy(alpha = 0.85f)
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier
            .clip(RoundedCornerShape(10.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 5.dp)
    ) {
        Icon(icon, label, tint = tint, modifier = Modifier.size(21.dp))
        Spacer(Modifier.height(3.dp))
        Text(
            text = label,
            color = tint,
            fontSize = 10.5.sp,
            fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
            maxLines = 1,
            softWrap = false
        )
    }
}

/**
 * Adobe Scan-style crop frame: 4 draggable corner circles + 4 draggable edge midpoint bars.
 * Uses local drag state + stable pointerInput key so dragging is 120fps butter-smooth
 * with ZERO coroutine restarts or parent recompositions mid-drag!
 */
@Composable
private fun AdobeStyleCropper(
    bitmap: Bitmap,
    quad: DocQuad,
    accentColor: Color,
    onQuadChanged: (DocQuad) -> Unit
) {
    val density = LocalDensity.current
    // Local live state updated at 120fps during drag; committed to parent on release!
    var localQuad by remember(bitmap) { mutableStateOf(quad) }
    var activeHandle by remember { mutableIntStateOf(-1) }
    val latestCallback = androidx.compose.runtime.rememberUpdatedState(onQuadChanged)

    // Sync external changes (e.g. page switch or rotate) only when NOT actively dragging
    LaunchedEffect(quad) {
        if (activeHandle == -1) {
            localQuad = quad
        }
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        val boxW = with(density) { maxWidth.toPx() }
        val boxH = with(density) { maxHeight.toPx() }
        val scale = min(boxW / bitmap.width.toFloat(), boxH / bitmap.height.toFloat())
        val drawW = bitmap.width * scale
        val drawH = bitmap.height * scale
        val left = (boxW - drawW) * 0.5f
        val top = (boxH - drawH) * 0.5f

        Box(modifier = Modifier.fillMaxSize()) {
            Image(
                bitmap = bitmap.asImageBitmap(),
                contentDescription = "Adjust document borders",
                contentScale = ContentScale.Fit,
                modifier = Modifier.fillMaxSize()
            )
            Canvas(
                modifier = Modifier
                    .fillMaxSize()
                    // CRITICAL: Do NOT key on quad/localQuad — keeps gesture alive smoothly for entire drag!
                    .pointerInput(drawW, drawH, left, top) {
                        detectDragGestures(
                            onDragStart = { start ->
                                val q = localQuad
                                val c = q.asList().map { Offset(left + it.x * drawW, top + it.y * drawH) }
                                val mids = listOf(
                                    Offset((c[0].x + c[1].x) / 2f, (c[0].y + c[1].y) / 2f),
                                    Offset((c[1].x + c[2].x) / 2f, (c[1].y + c[2].y) / 2f),
                                    Offset((c[2].x + c[3].x) / 2f, (c[2].y + c[3].y) / 2f),
                                    Offset((c[3].x + c[0].x) / 2f, (c[3].y + c[0].y) / 2f)
                                )
                                var bestIdx = -1
                                var bestDist = 140f
                                (c + mids).forEachIndexed { idx, pt ->
                                    val d = hypot(start.x - pt.x, start.y - pt.y)
                                    if (d < bestDist) { bestDist = d; bestIdx = idx }
                                }
                                activeHandle = bestIdx
                            },
                            onDragEnd = {
                                if (activeHandle >= 0) {
                                    activeHandle = -1
                                    latestCallback.value(localQuad)
                                }
                            },
                            onDragCancel = {
                                if (activeHandle >= 0) {
                                    activeHandle = -1
                                    latestCallback.value(localQuad)
                                }
                            },
                            onDrag = { change, drag ->
                                val h = activeHandle
                                if (h < 0) return@detectDragGestures
                                change.consume()
                                val q = localQuad
                                val nx = ((change.position.x - left) / drawW).coerceIn(0f, 1f)
                                val ny = ((change.position.y - top) / drawH).coerceIn(0f, 1f)
                                val dx = drag.x / drawW
                                val dy = drag.y / drawH
                                localQuad = when (h) {
                                    0 -> q.copy(topLeft = PointF(nx, ny))
                                    1 -> q.copy(topRight = PointF(nx, ny))
                                    2 -> q.copy(bottomRight = PointF(nx, ny))
                                    3 -> q.copy(bottomLeft = PointF(nx, ny))
                                    4 -> q.copy(
                                        topLeft = PointF(q.topLeft.x, (q.topLeft.y + dy).coerceIn(0f, 0.96f)),
                                        topRight = PointF(q.topRight.x, (q.topRight.y + dy).coerceIn(0f, 0.96f))
                                    )
                                    5 -> q.copy(
                                        topRight = PointF((q.topRight.x + dx).coerceIn(0.04f, 1f), q.topRight.y),
                                        bottomRight = PointF((q.bottomRight.x + dx).coerceIn(0.04f, 1f), q.bottomRight.y)
                                    )
                                    6 -> q.copy(
                                        bottomLeft = PointF(q.bottomLeft.x, (q.bottomLeft.y + dy).coerceIn(0.04f, 1f)),
                                        bottomRight = PointF(q.bottomRight.x, (q.bottomRight.y + dy).coerceIn(0.04f, 1f))
                                    )
                                    else -> q.copy(
                                        topLeft = PointF((q.topLeft.x + dx).coerceIn(0f, 0.96f), q.topLeft.y),
                                        bottomLeft = PointF((q.bottomLeft.x + dx).coerceIn(0f, 0.96f), q.bottomLeft.y)
                                    )
                                }
                            }
                        )
                    }
            ) {
                val c = localQuad.asList().map { Offset(left + it.x * drawW, top + it.y * drawH) }
                val poly = Path().apply {
                    moveTo(c[0].x, c[0].y)
                    lineTo(c[1].x, c[1].y)
                    lineTo(c[2].x, c[2].y)
                    lineTo(c[3].x, c[3].y)
                    close()
                }
                // Subtle Adobe-style outer dim mask so the selected page pops cleanly
                val mask = Path().apply {
                    fillType = androidx.compose.ui.graphics.PathFillType.EvenOdd
                    addRect(androidx.compose.ui.geometry.Rect(left, top, left + drawW, top + drawH))
                    moveTo(c[0].x, c[0].y)
                    lineTo(c[1].x, c[1].y)
                    lineTo(c[2].x, c[2].y)
                    lineTo(c[3].x, c[3].y)
                    close()
                }
                drawPath(path = mask, color = Color.Black.copy(alpha = 0.42f))
                // Crisp subtle BrandVolt border
                drawPath(
                    path = poly,
                    color = accentColor,
                    style = Stroke(width = 2.4.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
                )
                // Edge midpoint slim rounded pills (Top, Bottom horizontal; Left, Right vertical)
                val topMid = Offset((c[0].x + c[1].x) / 2f, (c[0].y + c[1].y) / 2f)
                val rightMid = Offset((c[1].x + c[2].x) / 2f, (c[1].y + c[2].y) / 2f)
                val botMid = Offset((c[2].x + c[3].x) / 2f, (c[2].y + c[3].y) / 2f)
                val leftMid = Offset((c[3].x + c[0].x) / 2f, (c[3].y + c[0].y) / 2f)

                val barLong = 24.dp.toPx()
                val barThick = 6.dp.toPx()
                listOf(topMid, botMid).forEachIndexed { idx, m ->
                    val active = activeHandle == (if (idx == 0) 4 else 6)
                    val l = if (active) barLong * 1.25f else barLong
                    drawRoundRect(
                        color = Color.White,
                        topLeft = Offset(m.x - l / 2f, m.y - barThick / 2f),
                        size = Size(l, barThick),
                        cornerRadius = CornerRadius(3.dp.toPx())
                    )
                    drawRoundRect(
                        color = accentColor,
                        topLeft = Offset(m.x - l / 2f, m.y - barThick / 2f),
                        size = Size(l, barThick),
                        cornerRadius = CornerRadius(3.dp.toPx()),
                        style = Stroke(width = 1.6.dp.toPx())
                    )
                }
                listOf(leftMid, rightMid).forEachIndexed { idx, m ->
                    val active = activeHandle == (if (idx == 0) 7 else 5)
                    val l = if (active) barLong * 1.25f else barLong
                    drawRoundRect(
                        color = Color.White,
                        topLeft = Offset(m.x - barThick / 2f, m.y - l / 2f),
                        size = Size(barThick, l),
                        cornerRadius = CornerRadius(3.dp.toPx())
                    )
                    drawRoundRect(
                        color = accentColor,
                        topLeft = Offset(m.x - barThick / 2f, m.y - l / 2f),
                        size = Size(barThick, l),
                        cornerRadius = CornerRadius(3.dp.toPx()),
                        style = Stroke(width = 1.6.dp.toPx())
                    )
                }
                // Sleek hollow corner rings
                c.forEachIndexed { idx, pt ->
                    val r = if (idx == activeHandle) 13.dp.toPx() else 10.dp.toPx()
                    drawCircle(color = accentColor, radius = r, center = pt)
                    drawCircle(color = Color.White, radius = r - 2.6.dp.toPx(), center = pt)
                }

                // Real-time floating 2.4x magnifying loupe above the active handle so thumb never hides the edge!
                if (activeHandle in 0..7) {
                    val normPt = when (activeHandle) {
                        0 -> localQuad.topLeft
                        1 -> localQuad.topRight
                        2 -> localQuad.bottomRight
                        3 -> localQuad.bottomLeft
                        4 -> PointF((localQuad.topLeft.x + localQuad.topRight.x) / 2f, (localQuad.topLeft.y + localQuad.topRight.y) / 2f)
                        5 -> PointF((localQuad.topRight.x + localQuad.bottomRight.x) / 2f, (localQuad.topRight.y + localQuad.bottomRight.y) / 2f)
                        6 -> PointF((localQuad.bottomLeft.x + localQuad.bottomRight.x) / 2f, (localQuad.bottomLeft.y + localQuad.bottomRight.y) / 2f)
                        else -> PointF((localQuad.topLeft.x + localQuad.bottomLeft.x) / 2f, (localQuad.topLeft.y + localQuad.bottomLeft.y) / 2f)
                    }
                    val screenPt = Offset(left + normPt.x * drawW, top + normPt.y * drawH)
                    val loupeR = 46.dp.toPx()
                    val loupeCenter = Offset(
                        x = screenPt.x.coerceIn(loupeR + 8.dp.toPx(), size.width - loupeR - 8.dp.toPx()),
                        y = (screenPt.y - loupeR - 36.dp.toPx()).let { above ->
                            if (above < loupeR + 8.dp.toPx()) screenPt.y + loupeR + 36.dp.toPx() else above
                        }.coerceIn(loupeR + 8.dp.toPx(), size.height - loupeR - 8.dp.toPx())
                    )
                    val cropHalf = (bitmap.width / 10f).coerceAtLeast(36f)
                    val srcCx = (normPt.x * bitmap.width).coerceIn(0f, bitmap.width.toFloat())
                    val srcCy = (normPt.y * bitmap.height).coerceIn(0f, bitmap.height.toFloat())
                    val sx = (srcCx - cropHalf).toInt().coerceAtLeast(0)
                    val sy = (srcCy - cropHalf).toInt().coerceAtLeast(0)
                    val sw = (cropHalf * 2).toInt().coerceAtMost(bitmap.width - sx).coerceAtLeast(1)
                    val sh = (cropHalf * 2).toInt().coerceAtMost(bitmap.height - sy).coerceAtLeast(1)

                    val loupePath = Path().apply {
                        addOval(androidx.compose.ui.geometry.Rect(loupeCenter.x - loupeR, loupeCenter.y - loupeR, loupeCenter.x + loupeR, loupeCenter.y + loupeR))
                    }
                    drawContext.canvas.save()
                    drawContext.canvas.clipPath(loupePath)
                    drawImage(
                        image = bitmap.asImageBitmap(),
                        srcOffset = androidx.compose.ui.unit.IntOffset(sx, sy),
                        srcSize = androidx.compose.ui.unit.IntSize(sw, sh),
                        dstOffset = androidx.compose.ui.unit.IntOffset((loupeCenter.x - loupeR).toInt(), (loupeCenter.y - loupeR).toInt()),
                        dstSize = androidx.compose.ui.unit.IntSize((loupeR * 2).toInt(), (loupeR * 2).toInt())
                    )
                    drawContext.canvas.restore()
                    // Precision crosshair inside loupe
                    val ch = 10.dp.toPx()
                    drawLine(accentColor, Offset(loupeCenter.x - ch, loupeCenter.y), Offset(loupeCenter.x + ch, loupeCenter.y), strokeWidth = 2.dp.toPx())
                    drawLine(accentColor, Offset(loupeCenter.x, loupeCenter.y - ch), Offset(loupeCenter.x, loupeCenter.y + ch), strokeWidth = 2.dp.toPx())
                    drawCircle(color = accentColor, radius = loupeR, center = loupeCenter, style = Stroke(width = 2.8.dp.toPx()))
                }
            }
        }
    }
}

@Composable
private fun MagicEraserCanvas(
    bitmap: Bitmap,
    accentColor: Color,
    liveStroke: MutableList<Pair<Float, Float>>,
    onStrokeFinished: (List<Pair<Float, Float>>) -> Unit
) {
    val density = LocalDensity.current
    BoxWithConstraints(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        val boxW = with(density) { maxWidth.toPx() }
        val boxH = with(density) { maxHeight.toPx() }
        val scale = min(boxW / bitmap.width.toFloat(), boxH / bitmap.height.toFloat())
        val drawW = bitmap.width * scale
        val drawH = bitmap.height * scale
        val left = (boxW - drawW) * 0.5f
        val top = (boxH - drawH) * 0.5f

        Box(modifier = Modifier.fillMaxSize()) {
            Image(
                bitmap = bitmap.asImageBitmap(),
                contentDescription = "Magic eraser",
                contentScale = ContentScale.Fit,
                modifier = Modifier.fillMaxSize()
            )
            Canvas(
                modifier = Modifier
                    .fillMaxSize()
                    .pointerInput(drawW, drawH, left, top) {
                        detectDragGestures(
                            onDragStart = { start ->
                                liveStroke.clear()
                                liveStroke.add(
                                    ((start.x - left) / drawW).coerceIn(0f, 1f) to
                                        ((start.y - top) / drawH).coerceIn(0f, 1f)
                                )
                            },
                            onDrag = { change, _ ->
                                change.consume()
                                liveStroke.add(
                                    ((change.position.x - left) / drawW).coerceIn(0f, 1f) to
                                        ((change.position.y - top) / drawH).coerceIn(0f, 1f)
                                )
                            },
                            onDragEnd = {
                                onStrokeFinished(liveStroke.toList())
                                liveStroke.clear()
                            },
                            onDragCancel = { liveStroke.clear() }
                        )
                    }
            ) {
                if (liveStroke.size >= 2) {
                    val p = Path().apply {
                        moveTo(left + liveStroke[0].first * drawW, top + liveStroke[0].second * drawH)
                        for (i in 1 until liveStroke.size) {
                            lineTo(left + liveStroke[i].first * drawW, top + liveStroke[i].second * drawH)
                        }
                    }
                    drawPath(
                        path = p,
                        color = accentColor.copy(alpha = 0.5f),
                        style = Stroke(width = (drawW * 0.042f).coerceAtLeast(18f), cap = StrokeCap.Round, join = StrokeJoin.Round)
                    )
                }
            }
            Text(
                text = "Drag over marks to erase",
                color = Color.White,
                fontSize = 11.5.sp,
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .padding(top = 6.dp)
                    .clip(RoundedCornerShape(999.dp))
                    .background(Color.Black.copy(alpha = 0.65f))
                    .padding(horizontal = 12.dp, vertical = 5.dp)
            )
        }
    }
}
