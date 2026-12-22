package com.fsuite.app.ui

import android.graphics.Bitmap
import android.graphics.Color as AndroidColor
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.Undo
import androidx.compose.material.icons.outlined.Brush
import androidx.compose.material.icons.outlined.ChevronLeft
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.Draw
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.TextFields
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
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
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
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.fsuite.app.scanner.PageAnnotations
import com.fsuite.app.scanner.SignatureAnnotation
import com.fsuite.app.scanner.StrokeAnnotation
import com.fsuite.app.scanner.TextAnnotation
import com.fsuite.app.ui.theme.BrandVolt
import com.fsuite.app.ui.theme.BrandVoltDarkText
import com.fsuite.app.ui.theme.LocalExtendedColors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.min

private enum class EditorTool { PEN, HIGHLIGHT, TEXT, SIGN }

private val EditorColors = listOf(
    Color(0xFF0F172A), // Ink Black
    Color(0xFF1D4ED8), // Corporate Blue
    Color(0xFFDC2626), // Red
    Color(0xFF15803D), // Green
    Color(0xFFFACC15)  // Yellow (great for highlighter)
)

@Composable
fun PdfEditorScreen(
    file: File,
    docName: String,
    isSaving: Boolean,
    saveProgress: Float,
    initialSignMode: Boolean = false,
    onSave: (annotations: Map<Int, PageAnnotations>, outputName: String) -> Unit,
    onBack: () -> Unit
) {
    val colors = MaterialTheme.colorScheme
    val ext = LocalExtendedColors.current

    var pageCount by remember { mutableIntStateOf(0) }
    var currentPageIdx by remember { mutableIntStateOf(0) }
    var renderer by remember { mutableStateOf<PdfRenderer?>(null) }
    var pfd by remember { mutableStateOf<ParcelFileDescriptor?>(null) }
    var pageBitmap by remember { mutableStateOf<Bitmap?>(null) }

    var activeTool by remember { mutableStateOf(if (initialSignMode) EditorTool.SIGN else EditorTool.PEN) }
    var selectedColor by remember { mutableStateOf(EditorColors[0]) }
    val annotations = remember { mutableStateMapOf<Int, PageAnnotations>() }
    val currentStrokePts = remember { mutableStateListOf<Pair<Float, Float>>() }

    var pendingTextPos by remember { mutableStateOf<Pair<Float, Float>?>(null) }
    var textDraft by remember { mutableStateOf("") }
    var showSignatureDialog by remember { mutableStateOf(initialSignMode) }
    var showSaveDialog by remember { mutableStateOf(false) }
    var outputNameDraft by remember { mutableStateOf("${docName.substringBeforeLast('.')}_edited") }

    DisposableEffect(file.absolutePath) {
        try {
            val fd = ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
            val r = PdfRenderer(fd)
            pfd = fd
            renderer = r
            pageCount = r.pageCount
        } catch (_: Exception) {
        }
        onDispose {
            try { renderer?.close() } catch (_: Exception) {}
            try { pfd?.close() } catch (_: Exception) {}
            renderer = null
            pfd = null
        }
    }

    LaunchedEffect(renderer, currentPageIdx) {
        val r = renderer ?: return@LaunchedEffect
        if (currentPageIdx !in 0 until pageCount) return@LaunchedEffect
        pageBitmap = withContext(Dispatchers.IO) {
            try {
                synchronized(r) {
                    val p = r.openPage(currentPageIdx)
                    p.use { pg ->
                        val ratio = pg.width.toFloat() / pg.height.coerceAtLeast(1)
                        val tw = 1280
                        val th = (tw / ratio).toInt().coerceIn(200, 2200)
                        Bitmap.createBitmap(tw, th, Bitmap.Config.ARGB_8888).also { b ->
                            b.eraseColor(AndroidColor.WHITE)
                            pg.render(b, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                        }
                    }
                }
            } catch (_: Exception) {
                null
            }
        }
    }

    val currentAnn = annotations[currentPageIdx] ?: PageAnnotations()

    Column(modifier = Modifier.fillMaxSize().background(colors.background)) {
        // Top header bar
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
                Text("Edit PDF", color = colors.onSurface, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                Text(
                    text = "Page ${currentPageIdx + 1} of ${pageCount.coerceAtLeast(1)}",
                    color = ext.subtleValueText,
                    fontSize = 11.5.sp
                )
            }
            IconButton(
                onClick = {
                    val ann = annotations[currentPageIdx] ?: return@IconButton
                    val next = when {
                        ann.signatures.isNotEmpty() && activeTool == EditorTool.SIGN -> ann.copy(signatures = ann.signatures.dropLast(1))
                        ann.texts.isNotEmpty() && activeTool == EditorTool.TEXT -> ann.copy(texts = ann.texts.dropLast(1))
                        ann.strokes.isNotEmpty() -> ann.copy(strokes = ann.strokes.dropLast(1))
                        ann.texts.isNotEmpty() -> ann.copy(texts = ann.texts.dropLast(1))
                        ann.signatures.isNotEmpty() -> ann.copy(signatures = ann.signatures.dropLast(1))
                        else -> ann
                    }
                    annotations[currentPageIdx] = next
                }
            ) {
                Icon(Icons.AutoMirrored.Outlined.Undo, "Undo", tint = colors.onSurface)
            }
            Button(
                onClick = { showSaveDialog = true },
                enabled = !isSaving,
                shape = RoundedCornerShape(999.dp),
                colors = ButtonDefaults.buttonColors(containerColor = BrandVolt, contentColor = BrandVoltDarkText),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp)
            ) {
                Text("Save", fontSize = 13.sp, fontWeight = FontWeight.Bold)
            }
        }
        HorizontalDivider(color = ext.dividerColor)

        if (isSaving) {
            LinearProgressIndicator(
                progress = { saveProgress },
                color = BrandVolt,
                modifier = Modifier.fillMaxWidth().height(4.dp)
            )
        }

        // Main interactive PDF page canvas
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .background(if (ext.isDark) Color(0xFF0A0C10) else Color(0xFFE4E7ED))
                .padding(12.dp),
            contentAlignment = Alignment.Center
        ) {
            val bmp = pageBitmap
            if (bmp != null && !bmp.isRecycled) {
                val density = LocalDensity.current
                BoxWithConstraints(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    val bw = with(density) { maxWidth.toPx() }
                    val bh = with(density) { maxHeight.toPx() }
                    val scale = min(bw / bmp.width.toFloat(), bh / bmp.height.toFloat())
                    val dw = bmp.width * scale
                    val dh = bmp.height * scale
                    val left = (bw - dw) * 0.5f
                    val top = (bh - dh) * 0.5f

                    Box(modifier = Modifier.fillMaxSize()) {
                        Image(
                            bitmap = bmp.asImageBitmap(),
                            contentDescription = "PDF Page",
                            contentScale = ContentScale.Fit,
                            modifier = Modifier.fillMaxSize()
                        )
                        Canvas(
                            modifier = Modifier
                                .fillMaxSize()
                                .pointerInput(activeTool, currentPageIdx, selectedColor, dw, dh, left, top) {
                                    if (activeTool == EditorTool.TEXT) {
                                        detectTapGestures { pos ->
                                            val nx = ((pos.x - left) / dw).coerceIn(0.03f, 0.92f)
                                            val ny = ((pos.y - top) / dh).coerceIn(0.05f, 0.95f)
                                            textDraft = ""
                                            pendingTextPos = nx to ny
                                        }
                                    } else if (activeTool == EditorTool.PEN || activeTool == EditorTool.HIGHLIGHT) {
                                        detectDragGestures(
                                            onDragStart = { start ->
                                                currentStrokePts.clear()
                                                val nx = ((start.x - left) / dw).coerceIn(0f, 1f)
                                                val ny = ((start.y - top) / dh).coerceIn(0f, 1f)
                                                currentStrokePts.add(nx to ny)
                                            },
                                            onDrag = { change, _ ->
                                                change.consume()
                                                val nx = ((change.position.x - left) / dw).coerceIn(0f, 1f)
                                                val ny = ((change.position.y - top) / dh).coerceIn(0f, 1f)
                                                currentStrokePts.add(nx to ny)
                                            },
                                            onDragEnd = {
                                                if (currentStrokePts.size >= 2) {
                                                    val isHl = activeTool == EditorTool.HIGHLIGHT
                                                    val newStroke = StrokeAnnotation(
                                                        points = currentStrokePts.toList(),
                                                        colorArgb = (if (isHl) Color(0xFFFACC15) else selectedColor).toArgb(),
                                                        widthFrac = if (isHl) 0.038f else 0.006f,
                                                        isHighlighter = isHl
                                                    )
                                                    val prev = annotations[currentPageIdx] ?: PageAnnotations()
                                                    annotations[currentPageIdx] = prev.copy(strokes = prev.strokes + newStroke)
                                                }
                                                currentStrokePts.clear()
                                            },
                                            onDragCancel = { currentStrokePts.clear() }
                                        )
                                    }
                                }
                        ) {
                            // Existing strokes
                            currentAnn.strokes.forEach { s ->
                                if (s.points.size < 2) return@forEach
                                val path = Path().apply {
                                    moveTo(left + s.points[0].first * dw, top + s.points[0].second * dh)
                                    for (k in 1 until s.points.size) {
                                        lineTo(left + s.points[k].first * dw, top + s.points[k].second * dh)
                                    }
                                }
                                drawPath(
                                    path = path,
                                    color = Color(s.colorArgb).copy(alpha = if (s.isHighlighter) 0.36f else 1f),
                                    style = Stroke(width = s.widthFrac * dw, cap = StrokeCap.Round, join = StrokeJoin.Round)
                                )
                            }
                            // Active live stroke
                            if (currentStrokePts.size >= 2) {
                                val isHl = activeTool == EditorTool.HIGHLIGHT
                                val path = Path().apply {
                                    moveTo(left + currentStrokePts[0].first * dw, top + currentStrokePts[0].second * dh)
                                    for (k in 1 until currentStrokePts.size) {
                                        lineTo(left + currentStrokePts[k].first * dw, top + currentStrokePts[k].second * dh)
                                    }
                                }
                                drawPath(
                                    path = path,
                                    color = (if (isHl) Color(0xFFFACC15) else selectedColor).copy(alpha = if (isHl) 0.36f else 1f),
                                    style = Stroke(width = (if (isHl) 0.038f else 0.006f) * dw, cap = StrokeCap.Round, join = StrokeJoin.Round)
                                )
                            }
                            // Signatures
                            currentAnn.signatures.forEach { sig ->
                                sig.strokes.forEach { stroke ->
                                    if (stroke.size < 2) return@forEach
                                    val path = Path().apply {
                                        moveTo(
                                            left + (sig.xFrac + stroke[0].first * sig.widthFrac) * dw,
                                            top + (sig.yFrac + stroke[0].second * sig.heightFrac) * dh
                                        )
                                        for (k in 1 until stroke.size) {
                                            lineTo(
                                                left + (sig.xFrac + stroke[k].first * sig.widthFrac) * dw,
                                                top + (sig.yFrac + stroke[k].second * sig.heightFrac) * dh
                                            )
                                        }
                                    }
                                    drawPath(
                                        path = path,
                                        color = Color(sig.colorArgb),
                                        style = Stroke(width = dw * 0.005f, cap = StrokeCap.Round, join = StrokeJoin.Round)
                                    )
                                }
                            }
                        }

                        // Render text notes crisply on top
                        currentAnn.texts.forEach { t ->
                            val xDp = with(density) { (left + t.xFrac * dw).toDp() }
                            val yDp = with(density) { (top + t.yFrac * dh - 14f).toDp() }
                            Text(
                                text = t.text,
                                color = Color(t.colorArgb),
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Medium,
                                modifier = Modifier.padding(start = xDp, top = yDp)
                            )
                        }
                    }
                }
            } else {
                CircularProgressIndicator(color = BrandVolt)
            }
        }

        // Color swatches + page switcher
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(colors.surface)
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                EditorColors.forEach { c ->
                    val chosen = selectedColor == c
                    Box(
                        modifier = Modifier
                            .size(if (chosen) 26.dp else 22.dp)
                            .clip(CircleShape)
                            .background(c)
                            .border(if (chosen) 2.5.dp else 1.dp, if (chosen) BrandVolt else Color.LightGray, CircleShape)
                            .clickable { selectedColor = c }
                    )
                }
            }
            if (pageCount > 1) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = { if (currentPageIdx > 0) currentPageIdx-- }, modifier = Modifier.size(32.dp)) {
                        Icon(Icons.Outlined.ChevronLeft, "Previous", tint = colors.onSurface)
                    }
                    Text("${currentPageIdx + 1}/$pageCount", color = colors.onSurface, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                    IconButton(onClick = { if (currentPageIdx < pageCount - 1) currentPageIdx++ }, modifier = Modifier.size(32.dp)) {
                        Icon(Icons.Outlined.ChevronRight, "Next", tint = colors.onSurface)
                    }
                }
            }
        }

        HorizontalDivider(color = ext.dividerColor)

        // Clean tool dock
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(colors.surface)
                .navigationBarsPadding()
                .padding(horizontal = 12.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.SpaceAround
        ) {
            EditorToolButton(Icons.Outlined.Edit, "Pen", activeTool == EditorTool.PEN) { activeTool = EditorTool.PEN }
            EditorToolButton(Icons.Outlined.Brush, "Highlight", activeTool == EditorTool.HIGHLIGHT) { activeTool = EditorTool.HIGHLIGHT }
            EditorToolButton(Icons.Outlined.TextFields, "Text", activeTool == EditorTool.TEXT) { activeTool = EditorTool.TEXT }
            EditorToolButton(Icons.Outlined.Draw, "Sign", activeTool == EditorTool.SIGN) {
                activeTool = EditorTool.SIGN
                showSignatureDialog = true
            }
        }
    }

    // Add text note dialog
    pendingTextPos?.let { (nx, ny) ->
        AlertDialog(
            onDismissRequest = { pendingTextPos = null },
            containerColor = colors.surface,
            title = { Text("Add text note", color = colors.onSurface) },
            text = {
                OutlinedTextField(
                    value = textDraft,
                    onValueChange = { textDraft = it },
                    placeholder = { Text("Type note...") },
                    singleLine = true,
                    colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = BrandVolt),
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        if (textDraft.isNotBlank()) {
                            val prev = annotations[currentPageIdx] ?: PageAnnotations()
                            annotations[currentPageIdx] = prev.copy(
                                texts = prev.texts + TextAnnotation(textDraft.trim(), nx, ny, selectedColor.toArgb())
                            )
                        }
                        pendingTextPos = null
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = BrandVolt, contentColor = BrandVoltDarkText)
                ) { Text("Add", fontWeight = FontWeight.Bold) }
            },
            dismissButton = {
                TextButton(onClick = { pendingTextPos = null }) { Text("Cancel", color = ext.subtleValueText) }
            }
        )
    }

    // Signature pad dialog
    if (showSignatureDialog) {
        val sigStrokes = remember { mutableStateListOf<List<Pair<Float, Float>>>() }
        val activeSig = remember { mutableStateListOf<Pair<Float, Float>>() }
        AlertDialog(
            onDismissRequest = { showSignatureDialog = false },
            containerColor = colors.surface,
            title = { Text("Draw signature", color = colors.onSurface, fontWeight = FontWeight.SemiBold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(150.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(Color.White)
                            .border(1.dp, ext.cardBorder, RoundedCornerShape(12.dp))
                    ) {
                        Canvas(
                            modifier = Modifier
                                .fillMaxSize()
                                .pointerInput(Unit) {
                                    detectDragGestures(
                                        onDragStart = { start ->
                                            activeSig.clear()
                                            activeSig.add((start.x / size.width).coerceIn(0f, 1f) to (start.y / size.height).coerceIn(0f, 1f))
                                        },
                                        onDrag = { change, _ ->
                                            change.consume()
                                            activeSig.add((change.position.x / size.width).coerceIn(0f, 1f) to (change.position.y / size.height).coerceIn(0f, 1f))
                                        },
                                        onDragEnd = {
                                            if (activeSig.size >= 2) sigStrokes.add(activeSig.toList())
                                            activeSig.clear()
                                        }
                                    )
                                }
                        ) {
                            (sigStrokes + listOf(activeSig.toList())).forEach { stroke ->
                                if (stroke.size < 2) return@forEach
                                val path = Path().apply {
                                    moveTo(stroke[0].first * size.width, stroke[0].second * size.height)
                                    for (k in 1 until stroke.size) {
                                        lineTo(stroke[k].first * size.width, stroke[k].second * size.height)
                                    }
                                }
                                drawPath(path, Color(0xFF0F172A), style = Stroke(width = 3.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
                            }
                        }
                    }
                    TextButton(onClick = { sigStrokes.clear(); activeSig.clear() }) {
                        Text("Clear", color = ext.subtleValueText)
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        if (sigStrokes.isNotEmpty()) {
                            val prev = annotations[currentPageIdx] ?: PageAnnotations()
                            annotations[currentPageIdx] = prev.copy(
                                signatures = prev.signatures + SignatureAnnotation(
                                    strokes = sigStrokes.toList(),
                                    xFrac = 0.56f,
                                    yFrac = 0.78f,
                                    colorArgb = AndroidColor.rgb(15, 23, 42)
                                )
                            )
                        }
                        showSignatureDialog = false
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = BrandVolt, contentColor = BrandVoltDarkText)
                ) { Text("Place signature", fontWeight = FontWeight.Bold) }
            },
            dismissButton = {
                TextButton(onClick = { showSignatureDialog = false }) { Text("Cancel", color = ext.subtleValueText) }
            }
        )
    }

    // Save edited PDF dialog
    if (showSaveDialog) {
        AlertDialog(
            onDismissRequest = { showSaveDialog = false },
            containerColor = colors.surface,
            title = { Text("Save edited PDF", color = colors.onSurface, fontWeight = FontWeight.SemiBold) },
            text = {
                OutlinedTextField(
                    value = outputNameDraft,
                    onValueChange = { outputNameDraft = it },
                    label = { Text("PDF name") },
                    singleLine = true,
                    colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = BrandVolt),
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        showSaveDialog = false
                        onSave(annotations.toMap(), outputNameDraft.trim().ifBlank { "F-Suite_Edited" })
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = BrandVolt, contentColor = BrandVoltDarkText)
                ) { Text("Save PDF", fontWeight = FontWeight.Bold) }
            },
            dismissButton = {
                TextButton(onClick = { showSaveDialog = false }) { Text("Cancel", color = ext.subtleValueText) }
            }
        )
    }
}

@Composable
private fun EditorToolButton(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    selected: Boolean,
    onClick: () -> Unit
) {
    val colors = MaterialTheme.colorScheme
    val ext = LocalExtendedColors.current
    val tint = if (selected) {
        if (ext.isDark) BrandVolt else Color(0xFF0F172A)
    } else ext.subtleValueText
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier
            .clip(RoundedCornerShape(12.dp))
            .background(if (selected) colors.surfaceVariant else Color.Transparent)
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 7.dp)
    ) {
        Icon(icon, label, tint = tint, modifier = Modifier.size(20.dp))
        Spacer(Modifier.height(2.dp))
        Text(label, color = tint, fontSize = 11.sp, fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium)
    }
}
