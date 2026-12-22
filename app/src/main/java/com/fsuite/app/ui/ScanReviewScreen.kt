package com.fsuite.app.ui

import android.graphics.Bitmap
import android.graphics.PointF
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
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.RotateRight
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.Refresh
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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.fsuite.app.data.PdfPageSize
import com.fsuite.app.data.ScanFilter
import com.fsuite.app.scanner.DocQuad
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

/**
 * F-Suite branded scan review & inline corner adjustment screen:
 * - Subtle centralized BrandVolt color system (zero Google blue)
 * - Drag corner handles DIRECTLY on the scanned image (no separate Crop button needed)
 * - Simple Rotate & Delete-current-page controls
 * - Multi-page thumbnail strip with instant tap-to-select & "+" Add Page
 * - Fixed single-line "Discard" & "Next" actions
 * - Save PDF dialog with PDF Name, Destination (Documents/F-Suite) & Page Size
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
    onSavePdf: (fileName: String, pageSize: PdfPageSize) -> Unit,
    onBack: () -> Unit
) {
    val colors = MaterialTheme.colorScheme
    val ext = LocalExtendedColors.current
    val subtleAccent = if (ext.isDark) BrandVoltSubtle else Color(0xFF4D7C0F)
    val buttonFill = if (ext.isDark) BrandVoltSubtle else BrandVolt

    var currentIdx by remember { mutableIntStateOf(pages.lastIndex.coerceAtLeast(0)) }
    val safeIdx = currentIdx.coerceIn(0, (pages.size - 1).coerceAtLeast(0))
    val activePage = pages.getOrNull(safeIdx)

    var showSaveDialog by remember { mutableStateOf(false) }
    var showDiscardConfirm by remember { mutableStateOf(false) }
    var baseBitmap by remember { mutableStateOf<Bitmap?>(null) }
    var draftFileName by remember {
        mutableStateOf("Scan_${SimpleDateFormat("yyyyMMdd_HHmm", Locale.US).format(Date())}")
    }
    var selectedPageSize by remember { mutableStateOf(defaultPageSize) }

    // Keep index valid when new pages arrive from ML Kit
    LaunchedEffect(pages.size) {
        if (currentIdx >= pages.size) {
            currentIdx = (pages.size - 1).coerceAtLeast(0)
        }
    }

    // Load rotated source image for direct inline corner dragging (100% natural, zero brightening!)
    LaunchedEffect(activePage?.rawFile?.absolutePath, activePage?.rotationSteps) {
        val page = activePage ?: return@LaunchedEffect
        baseBitmap = withContext(Dispatchers.IO) {
            val raw = DocumentProcessor.decodeFileBounded(page.rawFile, maxDim = 1600) ?: return@withContext null
            val rot = (page.rotationSteps % 4) * 90f
            if (rot != 0f) DocumentProcessor.rotateBitmap(raw, rot, recycleSource = true) else raw
        }
    }

    if (activePage == null) {
        Box(
            modifier = Modifier.fillMaxSize().background(colors.background),
            contentAlignment = Alignment.Center
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text("No pages scanned", color = ext.subtleValueText, fontSize = 14.sp)
                Spacer(Modifier.height(14.dp))
                Button(
                    onClick = onKeepScanning,
                    shape = RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = buttonFill, contentColor = BrandVoltDarkText)
                ) {
                    Text("Scan page", fontWeight = FontWeight.SemiBold)
                }
            }
        }
        return
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.background)
    ) {
        // Clean pinned top header
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(colors.surface)
                .statusBarsPadding()
                .padding(horizontal = 8.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Outlined.ArrowBack, "Back", tint = colors.onSurface)
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Review scan",
                    color = colors.onSurface,
                    fontSize = 16.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1
                )
                Text(
                    text = "Page ${safeIdx + 1} of ${pages.size}  •  Drag corners to adjust",
                    color = ext.subtleValueText,
                    fontSize = 11.5.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            // Simple one-tap Rotate button
            IconButton(
                onClick = {
                    onUpdatePage(
                        activePage.copy(
                            rotationSteps = (activePage.rotationSteps + 1) % 4,
                            quad = DocQuad.defaultInset(0f)
                        )
                    )
                }
            ) {
                Icon(Icons.AutoMirrored.Outlined.RotateRight, "Rotate", tint = colors.onSurface)
            }
            // Delete ONLY the currently selected page
            IconButton(
                onClick = {
                    val targetId = activePage.id
                    onDeletePage(targetId)
                    if (currentIdx > 0 && currentIdx >= pages.size - 1) currentIdx--
                }
            ) {
                Icon(Icons.Outlined.DeleteOutline, "Delete page", tint = colors.onSurface)
            }
        }
        HorizontalDivider(color = ext.dividerColor)

        // Saving progress bar
        if (isSavingPdf) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(colors.surfaceVariant)
                    .padding(horizontal = 16.dp, vertical = 10.dp)
            ) {
                Text(saveProgressText, color = subtleAccent, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.height(6.dp))
                LinearProgressIndicator(
                    progress = { saveProgressFraction },
                    modifier = Modifier.fillMaxWidth().height(5.dp).clip(RoundedCornerShape(999.dp)),
                    color = subtleAccent,
                    trackColor = colors.background
                )
            }
        }

        // Main preview WITH inline draggable corner adjustment handles right on the image!
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .background(if (ext.isDark) Color(0xFF0A0C10) else Color(0xFFE7EAEF))
                .padding(16.dp),
            contentAlignment = Alignment.Center
        ) {
            val bmp = baseBitmap
            if (bmp != null && !bmp.isRecycled) {
                InlineCornerAdjuster(
                    bitmap = bmp,
                    quad = activePage.quad,
                    accentColor = subtleAccent,
                    handleFill = buttonFill,
                    onQuadChanged = { newQuad -> onUpdatePage(activePage.copy(quad = newQuad)) }
                )
            } else {
                CircularProgressIndicator(color = subtleAccent, strokeWidth = 2.5.dp)
            }

            // Subtle reset-corners pill (only shown when user has adjusted corners inward)
            val isAdjusted = activePage.quad.areaFraction() < 0.96f
            if (isAdjusted) {
                Row(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .clip(RoundedCornerShape(999.dp))
                        .background(colors.surface.copy(alpha = 0.92f))
                        .border(1.dp, ext.cardBorder, RoundedCornerShape(999.dp))
                        .clickable { onUpdatePage(activePage.copy(quad = DocQuad.defaultInset(0f))) }
                        .padding(horizontal = 10.dp, vertical = 5.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(Icons.Outlined.Refresh, null, tint = subtleAccent, modifier = Modifier.size(14.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Reset", color = colors.onSurface, fontSize = 11.5.sp, fontWeight = FontWeight.Medium)
                }
            }
        }

        // Subtle filter strip (Natural / Original is default — 100% untouched color)
        LazyRow(
            modifier = Modifier
                .fillMaxWidth()
                .background(colors.surface)
                .padding(top = 10.dp, bottom = 6.dp),
            contentPadding = PaddingValues(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            itemsIndexed(ScanFilter.entries) { _, filter ->
                val selected = activePage.filter == filter
                val displayName = if (filter == ScanFilter.ORIGINAL) "Natural" else filter.shortLabel
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(10.dp))
                        .background(
                            when {
                                selected && ext.isDark -> BrandVoltSubtle.copy(alpha = 0.22f)
                                selected -> Color(0xFF0F172A)
                                else -> colors.surfaceVariant
                            }
                        )
                        .border(
                            width = 1.dp,
                            color = if (selected && ext.isDark) BrandVoltSubtle.copy(alpha = 0.6f) else Color.Transparent,
                            shape = RoundedCornerShape(10.dp)
                        )
                        .clickable { onUpdatePage(activePage.copy(filter = filter)) }
                        .padding(horizontal = 14.dp, vertical = 6.dp)
                ) {
                    Text(
                        text = displayName,
                        color = when {
                            selected && ext.isDark -> BrandVolt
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

        HorizontalDivider(color = ext.dividerColor)

        // Multi-page thumbnail strip + "+" Add Page button
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(colors.surface)
                .padding(horizontal = 16.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            LazyRow(
                modifier = Modifier.weight(1f),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                itemsIndexed(pages, key = { _, p -> p.id }) { idx, page ->
                    PageThumbnailTile(
                        page = page,
                        pageNumber = idx + 1,
                        selected = idx == safeIdx,
                        borderColor = subtleAccent,
                        onClick = { currentIdx = idx }
                    )
                }
            }
            Spacer(Modifier.width(12.dp))
            // Clean "+" Add page button
            Box(
                modifier = Modifier
                    .size(48.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(colors.surfaceVariant)
                    .border(1.dp, ext.cardBorder, RoundedCornerShape(14.dp))
                    .clickable { onKeepScanning() },
                contentAlignment = Alignment.Center
            ) {
                Icon(Icons.Outlined.Add, "Add page", tint = colors.onSurface, modifier = Modifier.size(22.dp))
            }
        }

        HorizontalDivider(color = ext.dividerColor)

        // Fixed single-line Discard & Next buttons (zero wrapping or scrolling!)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(colors.surface)
                .navigationBarsPadding()
                .padding(horizontal = 16.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            OutlinedButton(
                onClick = { showDiscardConfirm = true },
                shape = RoundedCornerShape(14.dp),
                border = androidx.compose.foundation.BorderStroke(1.dp, ext.cardBorder),
                modifier = Modifier.weight(1f).height(48.dp)
            ) {
                Text(
                    text = "Discard",
                    color = colors.onSurface,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    softWrap = false
                )
            }
            Button(
                onClick = { showSaveDialog = true },
                enabled = !isSavingPdf,
                shape = RoundedCornerShape(14.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = buttonFill,
                    contentColor = BrandVoltDarkText
                ),
                modifier = Modifier.weight(1f).height(48.dp)
            ) {
                Text(
                    text = "Next",
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    softWrap = false
                )
            }
        }
    }

    // Discard confirmation
    if (showDiscardConfirm) {
        AlertDialog(
            onDismissRequest = { showDiscardConfirm = false },
            containerColor = colors.surface,
            title = { Text("Discard scan?", color = colors.onSurface, fontWeight = FontWeight.SemiBold) },
            text = {
                Text(
                    text = "All ${pages.size} scanned ${if (pages.size == 1) "page" else "pages"} will be removed.",
                    color = ext.subtleValueText,
                    fontSize = 13.5.sp
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        showDiscardConfirm = false
                        onDiscardAll()
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = colors.error, contentColor = Color.White)
                ) {
                    Text("Discard", fontWeight = FontWeight.SemiBold)
                }
            },
            dismissButton = {
                TextButton(onClick = { showDiscardConfirm = false }) {
                    Text("Cancel", color = ext.subtleValueText)
                }
            }
        )
    }

    // Save PDF Pop-Up: PDF Name + Destination + Page Size
    if (showSaveDialog) {
        AlertDialog(
            onDismissRequest = { showSaveDialog = false },
            containerColor = colors.surface,
            title = {
                Text(
                    text = "Save PDF",
                    color = colors.onSurface,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.SemiBold
                )
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    OutlinedTextField(
                        value = draftFileName,
                        onValueChange = { draftFileName = it },
                        label = { Text("PDF name") },
                        singleLine = true,
                        shape = RoundedCornerShape(12.dp),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = subtleAccent,
                            focusedLabelColor = subtleAccent
                        ),
                        modifier = Modifier.fillMaxWidth()
                    )

                    // Destination folder indicator directly below PDF name
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(colors.surfaceVariant)
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Folder,
                            contentDescription = null,
                            tint = subtleAccent,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(Modifier.width(9.dp))
                        Column {
                            Text("Destination", color = ext.subtleValueText, fontSize = 10.5.sp)
                            Text(
                                text = "Documents/F-Suite",
                                color = colors.onSurface,
                                fontSize = 12.5.sp,
                                fontWeight = FontWeight.Medium
                            )
                        }
                    }

                    Text("Page size", color = ext.subtleValueText, fontSize = 12.sp, fontWeight = FontWeight.Medium)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        PdfPageSize.entries.forEach { sz ->
                            val selected = selectedPageSize == sz
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(
                                        when {
                                            selected && ext.isDark -> BrandVoltSubtle
                                            selected -> Color(0xFF0F172A)
                                            else -> colors.surfaceVariant
                                        }
                                    )
                                    .clickable { selectedPageSize = sz }
                                    .padding(vertical = 8.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = if (sz == PdfPageSize.FIT_IMAGE) "Fit" else sz.label,
                                    color = when {
                                        selected && ext.isDark -> BrandVoltDarkText
                                        selected -> Color.White
                                        else -> colors.onSurface
                                    },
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
                        onSavePdf(draftFileName.trim().ifBlank { "F-Suite_Scan" }, selectedPageSize)
                    },
                    shape = RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = buttonFill, contentColor = BrandVoltDarkText)
                ) {
                    Text("Save PDF", fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { showSaveDialog = false }) {
                    Text("Cancel", color = ext.subtleValueText)
                }
            }
        )
    }
}

@Composable
private fun PageThumbnailTile(
    page: ScannedPage,
    pageNumber: Int,
    selected: Boolean,
    borderColor: Color,
    onClick: () -> Unit
) {
    var thumb by remember(page.rawFile.absolutePath, page.rotationSteps) { mutableStateOf<Bitmap?>(null) }

    LaunchedEffect(page.rawFile.absolutePath, page.rotationSteps) {
        thumb = withContext(Dispatchers.IO) {
            val raw = DocumentProcessor.decodeFileBounded(page.rawFile, maxDim = 200) ?: return@withContext null
            val rot = (page.rotationSteps % 4) * 90f
            if (rot != 0f) DocumentProcessor.rotateBitmap(raw, rot, recycleSource = true) else raw
        }
    }

    Box(
        modifier = Modifier
            .size(width = 48.dp, height = 62.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(Color(0xFF1B1F28))
            .border(
                width = if (selected) 2.dp else 1.dp,
                color = if (selected) borderColor else Color(0x28FFFFFF),
                shape = RoundedCornerShape(10.dp)
            )
            .clickable(onClick = onClick)
    ) {
        thumb?.let { b ->
            if (!b.isRecycled) {
                Image(
                    bitmap = b.asImageBitmap(),
                    contentDescription = "Page $pageNumber",
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
            }
        }
        Box(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = 3.dp)
                .size(18.dp)
                .clip(CircleShape)
                .background(if (selected) borderColor else Color.Black.copy(alpha = 0.65f)),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = "$pageNumber",
                color = if (selected) Color.White else Color.White,
                fontSize = 10.sp,
                fontWeight = FontWeight.Bold
            )
        }
    }
}

@Composable
private fun InlineCornerAdjuster(
    bitmap: Bitmap,
    quad: DocQuad,
    accentColor: Color,
    handleFill: Color,
    onQuadChanged: (DocQuad) -> Unit
) {
    val density = LocalDensity.current
    var activeCorner by remember { mutableIntStateOf(-1) }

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
                contentDescription = "Scanned page preview",
                contentScale = ContentScale.Fit,
                modifier = Modifier.fillMaxSize()
            )
            Canvas(
                modifier = Modifier
                    .fillMaxSize()
                    .pointerInput(quad, drawW, drawH, left, top) {
                        detectDragGestures(
                            onDragStart = { start ->
                                val corners = quad.asList().map {
                                    Offset(left + it.x * drawW, top + it.y * drawH)
                                }
                                var bestIdx = -1
                                var bestDist = 120f
                                corners.forEachIndexed { idx, pt ->
                                    val d = hypot(start.x - pt.x, start.y - pt.y)
                                    if (d < bestDist) {
                                        bestDist = d
                                        bestIdx = idx
                                    }
                                }
                                activeCorner = bestIdx
                            },
                            onDragEnd = { activeCorner = -1 },
                            onDragCancel = { activeCorner = -1 },
                            onDrag = { change, _ ->
                                val idx = activeCorner
                                if (idx < 0) return@detectDragGestures
                                change.consume()
                                val nx = ((change.position.x - left) / drawW).coerceIn(0f, 1f)
                                val ny = ((change.position.y - top) / drawH).coerceIn(0f, 1f)
                                val p = PointF(nx, ny)
                                val updated = when (idx) {
                                    0 -> quad.copy(topLeft = p)
                                    1 -> quad.copy(topRight = p)
                                    2 -> quad.copy(bottomRight = p)
                                    else -> quad.copy(bottomLeft = p)
                                }
                                onQuadChanged(updated)
                            }
                        )
                    }
            ) {
                val pts = quad.asList().map { Offset(left + it.x * drawW, top + it.y * drawH) }
                val poly = Path().apply {
                    moveTo(pts[0].x, pts[0].y)
                    lineTo(pts[1].x, pts[1].y)
                    lineTo(pts[2].x, pts[2].y)
                    lineTo(pts[3].x, pts[3].y)
                    close()
                }
                // Subtle crop border lines right on the image
                drawPath(
                    path = poly,
                    color = accentColor.copy(alpha = 0.85f),
                    style = Stroke(width = 2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
                )
                // Clean draggable corner handles
                pts.forEachIndexed { idx, pt ->
                    val outerR = if (idx == activeCorner) 13.dp.toPx() else 10.dp.toPx()
                    drawCircle(color = handleFill, radius = outerR, center = pt)
                    drawCircle(color = Color(0xFF0F172A), radius = 3.5.dp.toPx(), center = pt)
                }
            }
        }
    }
}
