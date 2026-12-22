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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.RotateRight
import androidx.compose.material.icons.outlined.AddAPhoto
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.ChevronLeft
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.Crop
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.PictureAsPdf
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
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.fsuite.app.data.PdfPageSize
import com.fsuite.app.data.ScanFilter
import com.fsuite.app.scanner.DocQuad
import com.fsuite.app.scanner.DocumentProcessor
import com.fsuite.app.scanner.ScannedPage
import com.fsuite.app.ui.theme.BrandVolt
import com.fsuite.app.ui.theme.BrandVoltDarkText
import com.fsuite.app.ui.theme.LocalExtendedColors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.hypot
import kotlin.math.min

@Composable
fun ScanReviewScreen(
    pages: List<ScannedPage>,
    defaultPageSize: PdfPageSize,
    isSavingPdf: Boolean,
    saveProgressText: String,
    saveProgressFraction: Float,
    onUpdatePage: (ScannedPage) -> Unit,
    onDeletePage: (String) -> Unit,
    onKeepScanning: () -> Unit,
    onSavePdf: (fileName: String, pageSize: PdfPageSize) -> Unit,
    onBack: () -> Unit
) {
    val colors = MaterialTheme.colorScheme
    val ext = LocalExtendedColors.current

    var currentIdx by remember { mutableIntStateOf(pages.lastIndex.coerceAtLeast(0)) }
    val safeIdx = currentIdx.coerceIn(0, (pages.size - 1).coerceAtLeast(0))
    val activePage = pages.getOrNull(safeIdx)

    var isCropMode by remember { mutableStateOf(false) }
    var showAdjustSliders by remember { mutableStateOf(false) }
    var showSaveDialog by remember { mutableStateOf(false) }
    var renderedBitmap by remember { mutableStateOf<Bitmap?>(null) }
    var rawBitmap by remember { mutableStateOf<Bitmap?>(null) }
    var isRendering by remember { mutableStateOf(false) }
    var draftFileName by remember {
        mutableStateOf("Scan_${SimpleDateFormat("yyyyMMdd_HHmm", Locale.US).format(Date())}")
    }
    var selectedPageSize by remember { mutableStateOf(defaultPageSize) }

    LaunchedEffect(activePage, isCropMode) {
        val page = activePage ?: return@LaunchedEffect
        isRendering = true
        if (isCropMode) {
            rawBitmap = withContext(Dispatchers.IO) {
                DocumentProcessor.decodeFileBounded(page.rawFile, maxDim = 1400)
            }
        } else {
            renderedBitmap = withContext(Dispatchers.IO) {
                DocumentProcessor.renderProcessedPage(page, maxDim = 1280)
            }
        }
        isRendering = false
    }

    if (activePage == null) {
        Box(
            modifier = Modifier.fillMaxSize().background(colors.background),
            contentAlignment = Alignment.Center
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text("No pages scanned", color = ext.subtleValueText)
                Spacer(Modifier.height(12.dp))
                Button(
                    onClick = onKeepScanning,
                    colors = ButtonDefaults.buttonColors(containerColor = BrandVolt, contentColor = BrandVoltDarkText)
                ) {
                    Text("Scan Page", fontWeight = FontWeight.SemiBold)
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
        // Top Bar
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
                    text = if (isCropMode) "Adjust Corners" else "Review Scan",
                    color = colors.onSurface,
                    fontSize = 16.sp,
                    fontWeight = FontWeight.SemiBold
                )
                Text(
                    text = "Page ${safeIdx + 1} of ${pages.size}",
                    color = ext.subtleValueText,
                    fontSize = 11.5.sp
                )
            }
            Button(
                onClick = { if (isCropMode) isCropMode = false else showSaveDialog = true },
                enabled = !isSavingPdf,
                shape = RoundedCornerShape(999.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = BrandVolt,
                    contentColor = BrandVoltDarkText
                ),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp)
            ) {
                Icon(
                    imageVector = if (isCropMode) Icons.Outlined.Check else Icons.Outlined.PictureAsPdf,
                    contentDescription = null,
                    modifier = Modifier.size(16.dp)
                )
                Spacer(Modifier.width(6.dp))
                Text(
                    text = if (isCropMode) "Apply" else "Save PDF",
                    fontSize = 12.5.sp,
                    fontWeight = FontWeight.Bold
                )
            }
        }
        HorizontalDivider(color = ext.dividerColor)

        // Saving Progress Banner
        if (isSavingPdf) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(colors.surfaceVariant)
                    .padding(horizontal = 16.dp, vertical = 10.dp)
            ) {
                Text(saveProgressText, color = BrandVolt, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.height(6.dp))
                LinearProgressIndicator(
                    progress = { saveProgressFraction },
                    modifier = Modifier.fillMaxWidth().height(5.dp).clip(RoundedCornerShape(999.dp)),
                    color = BrandVolt,
                    trackColor = colors.background
                )
            }
        }

        // Main Preview / Interactive Corner Cropper
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .background(if (ext.isDark) Color(0xFF07080B) else Color(0xFFDFE3EA))
                .padding(14.dp),
            contentAlignment = Alignment.Center
        ) {
            if (isCropMode) {
                val bmp = rawBitmap
                if (bmp != null) {
                    InteractiveQuadCropper(
                        bitmap = bmp,
                        quad = activePage.quad,
                        onQuadChanged = { newQuad -> onUpdatePage(activePage.copy(quad = newQuad)) }
                    )
                } else {
                    CircularProgressIndicator(color = BrandVolt)
                }
            } else {
                val bmp = renderedBitmap
                if (bmp != null && !bmp.isRecycled) {
                    Image(
                        bitmap = bmp.asImageBitmap(),
                        contentDescription = "Scanned page ${safeIdx + 1}",
                        contentScale = ContentScale.Fit,
                        modifier = Modifier
                            .fillMaxSize()
                            .clip(RoundedCornerShape(6.dp))
                    )
                }
                if (isRendering) {
                    CircularProgressIndicator(
                        color = BrandVolt,
                        strokeWidth = 2.5.dp,
                        modifier = Modifier.size(34.dp)
                    )
                }
            }

            // Left / Right page switcher chevrons for multi-page scans
            if (!isCropMode && pages.size > 1) {
                if (safeIdx > 0) {
                    IconButton(
                        onClick = { currentIdx = safeIdx - 1 },
                        modifier = Modifier
                            .align(Alignment.CenterStart)
                            .size(38.dp)
                            .clip(CircleShape)
                            .background(Color.Black.copy(alpha = 0.52f))
                    ) {
                        Icon(Icons.Outlined.ChevronLeft, "Previous page", tint = Color.White)
                    }
                }
                if (safeIdx < pages.lastIndex) {
                    IconButton(
                        onClick = { currentIdx = safeIdx + 1 },
                        modifier = Modifier
                            .align(Alignment.CenterEnd)
                            .size(38.dp)
                            .clip(CircleShape)
                            .background(Color.Black.copy(alpha = 0.52f))
                    ) {
                        Icon(Icons.Outlined.ChevronRight, "Next page", tint = Color.White)
                    }
                }
            }
        }

        // Brightness / Contrast adjustment tray
        if (showAdjustSliders && !isCropMode) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(colors.surfaceVariant)
                    .padding(horizontal = 18.dp, vertical = 10.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Bright", color = ext.subtleValueText, fontSize = 11.5.sp, modifier = Modifier.width(56.dp))
                    Slider(
                        value = activePage.brightness,
                        onValueChange = { onUpdatePage(activePage.copy(brightness = it)) },
                        valueRange = -0.35f..0.35f,
                        colors = SliderDefaults.colors(thumbColor = BrandVolt, activeTrackColor = BrandVolt),
                        modifier = Modifier.weight(1f)
                    )
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Contrast", color = ext.subtleValueText, fontSize = 11.5.sp, modifier = Modifier.width(56.dp))
                    Slider(
                        value = activePage.contrast,
                        onValueChange = { onUpdatePage(activePage.copy(contrast = it)) },
                        valueRange = -0.35f..0.45f,
                        colors = SliderDefaults.colors(thumbColor = BrandVolt, activeTrackColor = BrandVolt),
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }

        // Filter selector strip
        if (!isCropMode) {
            LazyRow(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(colors.surface)
                    .padding(top = 10.dp, bottom = 6.dp),
                contentPadding = PaddingValues(horizontal = 14.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(ScanFilter.entries) { filter ->
                    val selected = activePage.filter == filter
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(10.dp))
                            .background(if (selected) BrandVolt else colors.surfaceVariant)
                            .clickable { onUpdatePage(activePage.copy(filter = filter)) }
                            .padding(horizontal = 14.dp, vertical = 7.dp)
                    ) {
                        Text(
                            text = filter.shortLabel,
                            color = if (selected) BrandVoltDarkText else colors.onSurface,
                            fontSize = 12.sp,
                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium
                        )
                    }
                }
            }
        }

        HorizontalDivider(color = ext.dividerColor)

        // Bottom toolbar: Keep Scanning, Crop, Rotate, Adjust, Delete
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(colors.surface)
                .navigationBarsPadding()
                .padding(horizontal = 12.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.SpaceAround,
            verticalAlignment = Alignment.CenterVertically
        ) {
            ToolActionButton(Icons.Outlined.AddAPhoto, "Add Page", accent = true) { onKeepScanning() }
            ToolActionButton(Icons.Outlined.Crop, "Crop", accent = isCropMode) { isCropMode = !isCropMode }
            ToolActionButton(Icons.AutoMirrored.Outlined.RotateRight, "Rotate") {
                onUpdatePage(activePage.copy(rotationSteps = (activePage.rotationSteps + 1) % 4))
            }
            ToolActionButton(Icons.Outlined.Tune, "Tune", accent = showAdjustSliders) {
                isCropMode = false
                showAdjustSliders = !showAdjustSliders
            }
            ToolActionButton(Icons.Outlined.DeleteOutline, "Delete") {
                onDeletePage(activePage.id)
                if (currentIdx > 0 && currentIdx >= pages.size - 1) currentIdx--
            }
        }
    }

    if (showSaveDialog) {
        AlertDialog(
            onDismissRequest = { showSaveDialog = false },
            containerColor = colors.surface,
            title = { Text("Export PDF (${pages.size} ${if (pages.size == 1) "page" else "pages"})", color = colors.onSurface) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    OutlinedTextField(
                        value = draftFileName,
                        onValueChange = { draftFileName = it },
                        label = { Text("File name") },
                        singleLine = true,
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = BrandVolt,
                            focusedLabelColor = BrandVolt
                        ),
                        modifier = Modifier.fillMaxWidth()
                    )
                    Text("Page Size", color = ext.subtleValueText, fontSize = 12.sp, fontWeight = FontWeight.Medium)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        PdfPageSize.entries.forEach { sz ->
                            val selected = selectedPageSize == sz
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(if (selected) BrandVolt else colors.surfaceVariant)
                                    .clickable { selectedPageSize = sz }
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
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        showSaveDialog = false
                        onSavePdf(draftFileName.trim().ifBlank { "FSuite_Scan" }, selectedPageSize)
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = BrandVolt, contentColor = BrandVoltDarkText)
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
private fun InteractiveQuadCropper(
    bitmap: Bitmap,
    quad: DocQuad,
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
                contentDescription = "Adjust corners",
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
                                var bestDist = 110f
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
                                val nx = ((change.position.x - left) / drawW).coerceIn(0.01f, 0.99f)
                                val ny = ((change.position.y - top) / drawH).coerceIn(0.01f, 0.99f)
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
                val path = Path().apply {
                    moveTo(pts[0].x, pts[0].y)
                    lineTo(pts[1].x, pts[1].y)
                    lineTo(pts[2].x, pts[2].y)
                    lineTo(pts[3].x, pts[3].y)
                    close()
                }
                drawPath(path, BrandVolt.copy(alpha = 0.14f))
                drawPath(
                    path,
                    BrandVolt,
                    style = Stroke(width = 3.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
                )
                pts.forEachIndexed { idx, pt ->
                    val r = if (idx == activeCorner) 15.dp.toPx() else 12.dp.toPx()
                    drawCircle(BrandVolt, radius = r, center = pt)
                    drawCircle(Color.Black, radius = 5.dp.toPx(), center = pt)
                }
            }
        }
    }
}

@Composable
private fun ToolActionButton(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    accent: Boolean = false,
    onClick: () -> Unit
) {
    val colors = MaterialTheme.colorScheme
    val tint = if (accent) BrandVolt else colors.onSurface
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier
            .clip(RoundedCornerShape(10.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 6.dp)
    ) {
        Icon(icon, label, tint = tint, modifier = Modifier.size(21.dp))
        Spacer(Modifier.height(3.dp))
        Text(label, color = tint, fontSize = 10.5.sp, fontWeight = FontWeight.Medium)
    }
}
