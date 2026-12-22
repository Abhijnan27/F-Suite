package com.fsuite.app.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color as AndroidColor
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.ParcelFileDescriptor
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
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
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.Undo
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Brush
import androidx.compose.material.icons.outlined.ChevronLeft
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Draw
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.OpenWith
import androidx.compose.material.icons.outlined.Remove
import androidx.compose.material.icons.outlined.TextFields
import androidx.compose.material.icons.outlined.UploadFile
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
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.fsuite.app.scanner.PageAnnotations
import com.fsuite.app.scanner.SignatureAnnotation
import com.fsuite.app.scanner.StrokeAnnotation
import com.fsuite.app.scanner.TextAnnotation
import com.fsuite.app.ui.theme.BrandVolt
import com.fsuite.app.ui.theme.BrandVoltDarkText
import com.fsuite.app.ui.theme.LocalExtendedColors
import com.fsuite.app.ui.theme.PdfAccent
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import kotlin.math.min
import kotlin.math.roundToInt

private enum class EditorTool { MOVE, PEN, HIGHLIGHT, TEXT, SIGN }

private val EditorColors = listOf(
    Color(0xFF0F172A), // Ink Black
    Color(0xFF1D4ED8), // Corporate Blue
    Color(0xFFDC2626), // Red
    Color(0xFF15803D), // Green
    Color(0xFFFACC15)  // Yellow (great for highlighter)
)

/**
 * Loads an uploaded signature image, strips white/light paper background into clean transparent ink,
 * and saves it as a reusable PNG inside app storage.
 */
private suspend fun processAndSaveSignatureImage(context: Context, uri: Uri): File? =
    withContext(Dispatchers.IO) {
        try {
            val raw = context.contentResolver.openInputStream(uri)?.use { it.readBytes() } ?: return@withContext null
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(raw, 0, raw.size, bounds)
            var sample = 1
            while (bounds.outWidth / sample > 800 || bounds.outHeight / sample > 800) sample *= 2
            val src = BitmapFactory.decodeByteArray(raw, 0, raw.size, BitmapFactory.Options().apply { inSampleSize = sample })
                ?: return@withContext null
            val w = src.width
            val h = src.height
            val pixels = IntArray(w * h)
            src.getPixels(pixels, 0, w, 0, 0, w, h)
            src.recycle()

            // Strip white/light paper pixels cleanly while keeping ink crisp
            for (i in pixels.indices) {
                val c = pixels[i]
                val a = (c ushr 24) and 0xFF
                if (a < 20) continue
                val r = (c shr 16) and 0xFF
                val g = (c shr 8) and 0xFF
                val b = c and 0xFF
                val lum = (0.299f * r + 0.587f * g + 0.114f * b)
                pixels[i] = when {
                    lum >= 218f -> AndroidColor.TRANSPARENT
                    lum >= 170f -> {
                        val alpha = ((218f - lum) / 48f * 255f).toInt().coerceIn(0, 255)
                        AndroidColor.argb(alpha, r, g, b)
                    }
                    else -> c
                }
            }
            val clean = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            clean.setPixels(pixels, 0, w, 0, 0, w, h)

            val outDir = File(context.filesDir, "signatures").apply { mkdirs() }
            val savedFile = File(outDir, "sig_${System.currentTimeMillis()}.png")
            FileOutputStream(savedFile).use { fos ->
                clean.compress(Bitmap.CompressFormat.PNG, 100, fos)
            }
            // Keep a copy as the latest reusable signature
            val latest = File(outDir, "saved_signature.png")
            savedFile.copyTo(latest, overwrite = true)
            clean.recycle()
            savedFile
        } catch (_: Exception) {
            null
        }
    }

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
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val colors = MaterialTheme.colorScheme
    val ext = LocalExtendedColors.current
    val neutralInk = if (ext.isDark) Color(0xFFECEEF2) else Color(0xFF0F172A)

    var pageCount by remember { mutableIntStateOf(0) }
    var currentPageIdx by remember { mutableIntStateOf(0) }
    var renderer by remember { mutableStateOf<PdfRenderer?>(null) }
    var pfd by remember { mutableStateOf<ParcelFileDescriptor?>(null) }
    var pageBitmap by remember { mutableStateOf<Bitmap?>(null) }

    var activeTool by remember { mutableStateOf(if (initialSignMode) EditorTool.SIGN else EditorTool.PEN) }
    var selectedColor by remember { mutableStateOf(EditorColors[0]) }
    val annotations = remember { mutableStateMapOf<Int, PageAnnotations>() }
    val currentStrokePts = remember { mutableStateListOf<Pair<Float, Float>>() }

    // Selection for dragging/deleting text & signatures
    var selectedTextIdx by remember { mutableIntStateOf(-1) }
    var selectedSigIdx by remember { mutableIntStateOf(-1) }

    // Smooth zoom & pan state (1x - 4x)
    var zoomScale by remember { mutableFloatStateOf(1f) }
    var offsetX by remember { mutableFloatStateOf(0f) }
    var offsetY by remember { mutableFloatStateOf(0f) }

    // Cache decoded image signatures for instant smooth rendering
    val sigBitmapCache = remember { mutableStateMapOf<String, Bitmap>() }
    val latestSavedSigFile = remember { File(context.filesDir, "signatures/saved_signature.png") }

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
            sigBitmapCache.values.forEach { if (!it.isRecycled) it.recycle() }
            sigBitmapCache.clear()
            renderer = null
            pfd = null
        }
    }

    LaunchedEffect(renderer, currentPageIdx) {
        val r = renderer ?: return@LaunchedEffect
        if (currentPageIdx !in 0 until pageCount) return@LaunchedEffect
        selectedTextIdx = -1
        selectedSigIdx = -1
        pageBitmap = withContext(Dispatchers.IO) {
            try {
                synchronized(r) {
                    val p = r.openPage(currentPageIdx)
                    p.use { pg ->
                        val ratio = pg.width.toFloat() / pg.height.coerceAtLeast(1)
                        val tw = 1600
                        val th = (tw / ratio).toInt().coerceIn(200, 2600)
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

    // Ensure any image signature bitmaps are decoded
    LaunchedEffect(currentAnn.signatures) {
        currentAnn.signatures.forEach { sig ->
            val path = sig.imageFilePath ?: return@forEach
            if (!sigBitmapCache.containsKey(path)) {
                val bmp = withContext(Dispatchers.IO) {
                    try { BitmapFactory.decodeFile(path) } catch (_: Exception) { null }
                }
                if (bmp != null) sigBitmapCache[path] = bmp
            }
        }
    }

    fun resetZoom() {
        zoomScale = 1f
        offsetX = 0f
        offsetY = 0f
    }

    Column(modifier = Modifier.fillMaxSize().background(colors.background)) {
        // Top header bar
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(colors.surface)
                .statusBarsPadding()
                .padding(horizontal = 6.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onBack, modifier = Modifier.size(40.dp)) {
                Icon(Icons.AutoMirrored.Outlined.ArrowBack, "Back", tint = colors.onSurface)
            }
            Column(modifier = Modifier.weight(1f)) {
                Text("Edit PDF", color = colors.onSurface, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                Text(
                    text = "Page ${currentPageIdx + 1} of ${pageCount.coerceAtLeast(1)}  •  ${(zoomScale * 100).roundToInt()}%",
                    color = ext.subtleValueText,
                    fontSize = 11.sp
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
                    selectedTextIdx = -1
                    selectedSigIdx = -1
                },
                modifier = Modifier.size(38.dp)
            ) {
                Icon(Icons.AutoMirrored.Outlined.Undo, "Undo", tint = colors.onSurface, modifier = Modifier.size(20.dp))
            }
            Button(
                onClick = { showSaveDialog = true },
                enabled = !isSaving,
                shape = RoundedCornerShape(999.dp),
                colors = ButtonDefaults.buttonColors(containerColor = BrandVolt, contentColor = BrandVoltDarkText),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 7.dp)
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

        // Main interactive PDF page canvas with pinch-to-zoom, pan, double-tap, draggable text & signatures
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .clipToBounds()
                .background(if (ext.isDark) Color(0xFF0A0C10) else Color(0xFFE4E7ED))
                .padding(10.dp),
            contentAlignment = Alignment.Center
        ) {
            val bmp = pageBitmap
            if (bmp != null && !bmp.isRecycled) {
                val density = LocalDensity.current
                BoxWithConstraints(
                    modifier = Modifier
                        .fillMaxSize()
                        .pointerInput(Unit) {
                            detectTapGestures(
                                onDoubleTap = { tapOffset ->
                                    if (zoomScale > 1.05f) {
                                        resetZoom()
                                    } else {
                                        val target = 2.2f
                                        val maxX = (size.width * (target - 1f)) * 0.5f
                                        val maxY = (size.height * (target - 1f)) * 0.5f
                                        zoomScale = target
                                        offsetX = ((size.width / 2f - tapOffset.x) * (target - 1f)).coerceIn(-maxX, maxX)
                                        offsetY = ((size.height / 2f - tapOffset.y) * (target - 1f)).coerceIn(-maxY, maxY)
                                    }
                                }
                            )
                        }
                        .pointerInput(activeTool) {
                            // 2-finger pinch zoom works in ANY mode; 1-finger pan works in MOVE mode
                            awaitEachGesture {
                                awaitFirstDown(requireUnconsumed = false)
                                do {
                                    val event = awaitPointerEvent()
                                    val pressed = event.changes.count { it.pressed }
                                    if (pressed >= 2 || activeTool == EditorTool.MOVE) {
                                        val z = event.calculateZoom()
                                        val pan = event.calculatePan()
                                        if (z != 1f || (pressed >= 2) || (activeTool == EditorTool.MOVE && zoomScale > 1.02f)) {
                                            val next = (zoomScale * z).coerceIn(1f, 4f)
                                            zoomScale = next
                                            if (next <= 1.02f) {
                                                resetZoom()
                                            } else {
                                                val maxX = (size.width * (next - 1f)) * 0.5f
                                                val maxY = (size.height * (next - 1f)) * 0.5f
                                                offsetX = (offsetX + pan.x).coerceIn(-maxX, maxX)
                                                offsetY = (offsetY + pan.y).coerceIn(-maxY, maxY)
                                            }
                                            if (pressed >= 2 || activeTool == EditorTool.MOVE) {
                                                event.changes.forEach { it.consume() }
                                            }
                                        }
                                    }
                                } while (event.changes.any { it.pressed })
                            }
                        },
                    contentAlignment = Alignment.Center
                ) {
                    val bw = with(density) { maxWidth.toPx() }
                    val bh = with(density) { maxHeight.toPx() }
                    val fitScale = min(bw / bmp.width.toFloat(), bh / bmp.height.toFloat())
                    val dw = bmp.width * fitScale
                    val dh = bmp.height * fitScale
                    val left = (bw - dw) * 0.5f
                    val top = (bh - dh) * 0.5f

                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .graphicsLayer {
                                scaleX = zoomScale
                                scaleY = zoomScale
                                translationX = offsetX
                                translationY = offsetY
                            }
                    ) {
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
                                            selectedTextIdx = -1
                                            selectedSigIdx = -1
                                            val nx = ((pos.x - left) / dw).coerceIn(0.03f, 0.90f)
                                            val ny = ((pos.y - top) / dh).coerceIn(0.05f, 0.94f)
                                            textDraft = ""
                                            pendingTextPos = nx to ny
                                        }
                                    } else if (activeTool == EditorTool.PEN || activeTool == EditorTool.HIGHLIGHT) {
                                        detectDragGestures(
                                            onDragStart = { start ->
                                                selectedTextIdx = -1
                                                selectedSigIdx = -1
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
                                    } else {
                                        detectTapGestures {
                                            selectedTextIdx = -1
                                            selectedSigIdx = -1
                                        }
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
                        }

                        // Draggable + Resizable Signatures (drawn strokes OR uploaded transparent PNG!)
                        currentAnn.signatures.forEachIndexed { idx, sig ->
                            val isSelected = selectedSigIdx == idx
                            val xPx = left + sig.xFrac * dw
                            val yPx = top + sig.yFrac * dh
                            val wDp = with(density) { (sig.widthFrac * dw).toDp() }
                            val hDp = with(density) { (sig.heightFrac * dh).toDp() }

                            Box(
                                modifier = Modifier
                                    .offset { IntOffset(xPx.roundToInt(), yPx.roundToInt()) }
                                    .size(width = wDp, height = hDp)
                                    .border(
                                        width = if (isSelected) 1.5.dp else 0.dp,
                                        color = if (isSelected) Color(0xFF0F172A) else Color.Transparent,
                                        shape = RoundedCornerShape(4.dp)
                                    )
                                    .pointerInput(currentPageIdx, idx, dw, dh) {
                                        detectTapGestures {
                                            selectedSigIdx = idx
                                            selectedTextIdx = -1
                                        }
                                    }
                                    .pointerInput(currentPageIdx, idx, dw, dh) {
                                        detectDragGestures(
                                            onDragStart = {
                                                selectedSigIdx = idx
                                                selectedTextIdx = -1
                                            },
                                            onDrag = { change, drag ->
                                                change.consume()
                                                val ann = annotations[currentPageIdx] ?: return@detectDragGestures
                                                val list = ann.signatures.toMutableList()
                                                val cur = list.getOrNull(idx) ?: return@detectDragGestures
                                                val nx = (cur.xFrac + drag.x / dw).coerceIn(0f, (1f - cur.widthFrac).coerceAtLeast(0f))
                                                val ny = (cur.yFrac + drag.y / dh).coerceIn(0f, (1f - cur.heightFrac).coerceAtLeast(0f))
                                                list[idx] = cur.copy(xFrac = nx, yFrac = ny)
                                                annotations[currentPageIdx] = ann.copy(signatures = list)
                                            }
                                        )
                                    }
                            ) {
                                val imgPath = sig.imageFilePath
                                val imgBmp = if (imgPath != null) sigBitmapCache[imgPath] else null
                                if (imgBmp != null && !imgBmp.isRecycled) {
                                    Image(
                                        bitmap = imgBmp.asImageBitmap(),
                                        contentDescription = "Signature",
                                        contentScale = ContentScale.Fit,
                                        modifier = Modifier.fillMaxSize()
                                    )
                                } else {
                                    Canvas(modifier = Modifier.fillMaxSize()) {
                                        sig.strokes.forEach { stroke ->
                                            if (stroke.size < 2) return@forEach
                                            val path = Path().apply {
                                                moveTo(stroke[0].first * size.width, stroke[0].second * size.height)
                                                for (k in 1 until stroke.size) {
                                                    lineTo(stroke[k].first * size.width, stroke[k].second * size.height)
                                                }
                                            }
                                            drawPath(
                                                path = path,
                                                color = Color(sig.colorArgb),
                                                style = Stroke(width = 2.5.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
                                            )
                                        }
                                    }
                                }

                                // Tiny floating delete & resize controls when selected
                                if (isSelected) {
                                    Row(
                                        modifier = Modifier
                                            .align(Alignment.TopEnd)
                                            .offset(x = 4.dp, y = (-26).dp)
                                            .clip(RoundedCornerShape(8.dp))
                                            .background(Color(0xFF0F172A)),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Icon(
                                            Icons.Outlined.Remove, "Smaller",
                                            tint = Color.White,
                                            modifier = Modifier
                                                .size(22.dp)
                                                .clickable {
                                                    val ann = annotations[currentPageIdx] ?: return@clickable
                                                    val list = ann.signatures.toMutableList()
                                                    val cur = list.getOrNull(idx) ?: return@clickable
                                                    list[idx] = cur.copy(
                                                        widthFrac = (cur.widthFrac * 0.85f).coerceIn(0.12f, 0.78f),
                                                        heightFrac = (cur.heightFrac * 0.85f).coerceIn(0.05f, 0.40f)
                                                    )
                                                    annotations[currentPageIdx] = ann.copy(signatures = list)
                                                }
                                                .padding(3.dp)
                                        )
                                        Icon(
                                            Icons.Outlined.Add, "Larger",
                                            tint = Color.White,
                                            modifier = Modifier
                                                .size(22.dp)
                                                .clickable {
                                                    val ann = annotations[currentPageIdx] ?: return@clickable
                                                    val list = ann.signatures.toMutableList()
                                                    val cur = list.getOrNull(idx) ?: return@clickable
                                                    list[idx] = cur.copy(
                                                        widthFrac = (cur.widthFrac * 1.18f).coerceIn(0.12f, 0.78f),
                                                        heightFrac = (cur.heightFrac * 1.18f).coerceIn(0.05f, 0.40f)
                                                    )
                                                    annotations[currentPageIdx] = ann.copy(signatures = list)
                                                }
                                                .padding(3.dp)
                                        )
                                        Icon(
                                            Icons.Outlined.Close, "Delete",
                                            tint = Color(0xFFF87171),
                                            modifier = Modifier
                                                .size(22.dp)
                                                .clickable {
                                                    val ann = annotations[currentPageIdx] ?: return@clickable
                                                    val list = ann.signatures.toMutableList()
                                                    if (idx in list.indices) list.removeAt(idx)
                                                    annotations[currentPageIdx] = ann.copy(signatures = list)
                                                    selectedSigIdx = -1
                                                }
                                                .padding(3.dp)
                                        )
                                    }
                                }
                            }
                        }

                        // Draggable Text Notes (grab any note and move freely!)
                        currentAnn.texts.forEachIndexed { idx, t ->
                            val isSelected = selectedTextIdx == idx
                            val xPx = left + t.xFrac * dw
                            val yPx = top + t.yFrac * dh - 18f
                            Box(
                                modifier = Modifier
                                    .offset { IntOffset(xPx.roundToInt(), yPx.roundToInt()) }
                                    .border(
                                        width = if (isSelected) 1.dp else 0.dp,
                                        color = if (isSelected) Color(0xFF0F172A) else Color.Transparent,
                                        shape = RoundedCornerShape(4.dp)
                                    )
                                    .background(if (isSelected) Color.White.copy(alpha = 0.75f) else Color.Transparent, RoundedCornerShape(4.dp))
                                    .pointerInput(currentPageIdx, idx, dw, dh) {
                                        detectTapGestures {
                                            selectedTextIdx = idx
                                            selectedSigIdx = -1
                                        }
                                    }
                                    .pointerInput(currentPageIdx, idx, dw, dh) {
                                        detectDragGestures(
                                            onDragStart = {
                                                selectedTextIdx = idx
                                                selectedSigIdx = -1
                                            },
                                            onDrag = { change, drag ->
                                                change.consume()
                                                val ann = annotations[currentPageIdx] ?: return@detectDragGestures
                                                val list = ann.texts.toMutableList()
                                                val cur = list.getOrNull(idx) ?: return@detectDragGestures
                                                val nx = (cur.xFrac + drag.x / dw).coerceIn(0.01f, 0.92f)
                                                val ny = (cur.yFrac + drag.y / dh).coerceIn(0.03f, 0.96f)
                                                list[idx] = cur.copy(xFrac = nx, yFrac = ny)
                                                annotations[currentPageIdx] = ann.copy(texts = list)
                                            }
                                        )
                                    }
                                    .padding(horizontal = 3.dp, vertical = 1.dp)
                            ) {
                                Text(
                                    text = t.text,
                                    color = Color(t.colorArgb),
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.Medium
                                )
                                if (isSelected) {
                                    Box(
                                        modifier = Modifier
                                            .align(Alignment.TopEnd)
                                            .offset(x = 12.dp, y = (-12).dp)
                                            .size(18.dp)
                                            .clip(CircleShape)
                                            .background(Color(0xFF0F172A))
                                            .clickable {
                                                val ann = annotations[currentPageIdx] ?: return@clickable
                                                val list = ann.texts.toMutableList()
                                                if (idx in list.indices) list.removeAt(idx)
                                                annotations[currentPageIdx] = ann.copy(texts = list)
                                                selectedTextIdx = -1
                                            },
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Icon(Icons.Outlined.Close, "Delete", tint = Color.White, modifier = Modifier.size(11.dp))
                                    }
                                }
                            }
                        }
                    }
                }

                // Compact floating zoom controls pill
                Surface(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(6.dp),
                    shape = RoundedCornerShape(999.dp),
                    color = colors.surface.copy(alpha = 0.92f),
                    shadowElevation = 2.dp
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp)) {
                        Icon(
                            Icons.Outlined.Remove, "Zoom out",
                            tint = colors.onSurface,
                            modifier = Modifier
                                .size(24.dp)
                                .clip(CircleShape)
                                .clickable {
                                    val next = (zoomScale - 0.5f).coerceAtLeast(1f)
                                    zoomScale = next
                                    if (next <= 1.02f) resetZoom()
                                }
                                .padding(4.dp)
                        )
                        Text(
                            text = "${String.format("%.1f", zoomScale)}x",
                            color = colors.onSurface,
                            fontSize = 10.5.sp,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier
                                .clickable { resetZoom() }
                                .padding(horizontal = 4.dp)
                        )
                        Icon(
                            Icons.Outlined.Add, "Zoom in",
                            tint = colors.onSurface,
                            modifier = Modifier
                                .size(24.dp)
                                .clip(CircleShape)
                                .clickable { zoomScale = (zoomScale + 0.5f).coerceAtMost(4f) }
                                .padding(4.dp)
                        )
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
                .padding(horizontal = 14.dp, vertical = 7.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(9.dp), verticalAlignment = Alignment.CenterVertically) {
                EditorColors.forEach { c ->
                    val chosen = selectedColor == c
                    Box(
                        modifier = Modifier
                            .size(if (chosen) 24.dp else 20.dp)
                            .clip(CircleShape)
                            .background(c)
                            .border(if (chosen) 2.dp else 1.dp, if (chosen) neutralInk else Color.LightGray, CircleShape)
                            .clickable { selectedColor = c }
                    )
                }
            }
            if (pageCount > 1) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = { if (currentPageIdx > 0) currentPageIdx-- }, modifier = Modifier.size(30.dp)) {
                        Icon(Icons.Outlined.ChevronLeft, "Previous", tint = colors.onSurface)
                    }
                    Text("${currentPageIdx + 1}/$pageCount", color = colors.onSurface, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                    IconButton(onClick = { if (currentPageIdx < pageCount - 1) currentPageIdx++ }, modifier = Modifier.size(30.dp)) {
                        Icon(Icons.Outlined.ChevronRight, "Next", tint = colors.onSurface)
                    }
                }
            }
        }

        HorizontalDivider(color = ext.dividerColor)

        // Clean tool dock with Move/Zoom + Pen + Highlight + Text + Sign
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(colors.surface)
                .navigationBarsPadding()
                .padding(horizontal = 8.dp, vertical = 7.dp),
            horizontalArrangement = Arrangement.SpaceAround
        ) {
            EditorToolButton(Icons.Outlined.OpenWith, "Move", activeTool == EditorTool.MOVE) { activeTool = EditorTool.MOVE }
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
            title = { Text("Add text", color = colors.onSurface, fontWeight = FontWeight.SemiBold) },
            text = {
                OutlinedTextField(
                    value = textDraft,
                    onValueChange = { textDraft = it },
                    placeholder = { Text("Type text...") },
                    singleLine = true,
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = neutralInk,
                        focusedLabelColor = neutralInk,
                        cursorColor = neutralInk,
                        unfocusedBorderColor = ext.cardBorder
                    ),
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        if (textDraft.isNotBlank()) {
                            val prev = annotations[currentPageIdx] ?: PageAnnotations()
                            val newList = prev.texts + TextAnnotation(textDraft.trim(), nx, ny, selectedColor.toArgb())
                            annotations[currentPageIdx] = prev.copy(texts = newList)
                            selectedTextIdx = newList.lastIndex
                            selectedSigIdx = -1
                        }
                        pendingTextPos = null
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = BrandVolt, contentColor = BrandVoltDarkText)
                ) { Text("Add", fontWeight = FontWeight.Bold) }
            },
            dismissButton = {
                TextButton(onClick = { pendingTextPos = null }) { Text("Cancel", color = colors.onSurface) }
            }
        )
    }

    // Signature dialog: Draw, Upload Photo (transparent ink!), or Reuse Saved Signature
    if (showSignatureDialog) {
        val sigStrokes = remember { mutableStateListOf<List<Pair<Float, Float>>>() }
        val activeSig = remember { mutableStateListOf<Pair<Float, Float>>() }
        val hasSavedSig = remember(showSignatureDialog) { latestSavedSigFile.exists() && latestSavedSigFile.length() > 0 }

        val sigImagePicker = rememberLauncherForActivityResult(
            contract = ActivityResultContracts.GetContent()
        ) { uri: Uri? ->
            if (uri == null) return@rememberLauncherForActivityResult
            scope.launch {
                val saved = processAndSaveSignatureImage(context, uri)
                if (saved != null && saved.exists()) {
                    val prev = annotations[currentPageIdx] ?: PageAnnotations()
                    val list = prev.signatures + SignatureAnnotation(
                        xFrac = 0.30f,
                        yFrac = 0.42f,
                        widthFrac = 0.36f,
                        heightFrac = 0.14f,
                        imageFilePath = saved.absolutePath
                    )
                    annotations[currentPageIdx] = prev.copy(signatures = list)
                    selectedSigIdx = list.lastIndex
                    selectedTextIdx = -1
                    showSignatureDialog = false
                }
            }
        }

        AlertDialog(
            onDismissRequest = { showSignatureDialog = false },
            containerColor = colors.surface,
            title = { Text("Add signature", color = colors.onSurface, fontWeight = FontWeight.SemiBold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(145.dp)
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
                        if (sigStrokes.isEmpty() && activeSig.isEmpty()) {
                            Text(
                                text = "Draw your signature here",
                                color = Color(0xFF94A3B8),
                                fontSize = 12.sp,
                                modifier = Modifier.align(Alignment.Center)
                            )
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Row(
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(10.dp))
                                .background(colors.surfaceVariant)
                                .clickable { sigImagePicker.launch("image/*") }
                                .padding(horizontal = 10.dp, vertical = 9.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.Center
                        ) {
                            Icon(Icons.Outlined.UploadFile, null, tint = colors.onSurface, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(5.dp))
                            Text("Upload photo", color = colors.onSurface, fontSize = 12.sp, fontWeight = FontWeight.Medium)
                        }
                        if (sigStrokes.isNotEmpty()) {
                            TextButton(onClick = { sigStrokes.clear(); activeSig.clear() }) {
                                Text("Clear", color = ext.subtleValueText, fontSize = 12.sp)
                            }
                        }
                    }

                    if (hasSavedSig) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .border(1.dp, ext.cardBorder, RoundedCornerShape(10.dp))
                                .clickable {
                                    val prev = annotations[currentPageIdx] ?: PageAnnotations()
                                    val list = prev.signatures + SignatureAnnotation(
                                        xFrac = 0.30f,
                                        yFrac = 0.42f,
                                        widthFrac = 0.36f,
                                        heightFrac = 0.14f,
                                        imageFilePath = latestSavedSigFile.absolutePath
                                    )
                                    annotations[currentPageIdx] = prev.copy(signatures = list)
                                    selectedSigIdx = list.lastIndex
                                    selectedTextIdx = -1
                                    showSignatureDialog = false
                                }
                                .padding(horizontal = 12.dp, vertical = 9.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.Center
                        ) {
                            Text("Use saved signature", color = colors.onSurface, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                        }
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        if (sigStrokes.isNotEmpty()) {
                            val prev = annotations[currentPageIdx] ?: PageAnnotations()
                            val list = prev.signatures + SignatureAnnotation(
                                strokes = sigStrokes.toList(),
                                xFrac = 0.32f,
                                yFrac = 0.44f,
                                colorArgb = AndroidColor.rgb(15, 23, 42)
                            )
                            annotations[currentPageIdx] = prev.copy(signatures = list)
                            selectedSigIdx = list.lastIndex
                            selectedTextIdx = -1
                        }
                        showSignatureDialog = false
                    },
                    enabled = sigStrokes.isNotEmpty(),
                    colors = ButtonDefaults.buttonColors(containerColor = BrandVolt, contentColor = BrandVoltDarkText)
                ) { Text("Place", fontWeight = FontWeight.Bold) }
            },
            dismissButton = {
                TextButton(onClick = { showSignatureDialog = false }) { Text("Cancel", color = colors.onSurface) }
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
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = neutralInk,
                        focusedLabelColor = neutralInk,
                        cursorColor = neutralInk,
                        unfocusedBorderColor = ext.cardBorder
                    ),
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
                TextButton(onClick = { showSaveDialog = false }) { Text("Cancel", color = colors.onSurface) }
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
            .clip(RoundedCornerShape(10.dp))
            .background(if (selected) colors.surfaceVariant else Color.Transparent)
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 6.dp)
    ) {
        Icon(icon, label, tint = tint, modifier = Modifier.size(19.dp))
        Spacer(Modifier.height(2.dp))
        Text(label, color = tint, fontSize = 10.5.sp, fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium)
    }
}
