package com.fsuite.app.ui

import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.view.MotionEvent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.ImageCapture
import androidx.camera.view.PreviewView
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.FlashAuto
import androidx.compose.material.icons.outlined.FlashOff
import androidx.compose.material.icons.outlined.FlashOn
import androidx.compose.material.icons.outlined.FlashlightOn
import androidx.compose.material.icons.outlined.GridOn
import androidx.compose.material.icons.outlined.PhotoLibrary
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.fsuite.app.data.FSuiteSettings
import com.fsuite.app.data.ScanMode
import com.fsuite.app.scanner.DocQuad
import com.fsuite.app.scanner.DocumentEdgeDetector
import com.fsuite.app.scanner.DocumentProcessor
import com.fsuite.app.scanner.QuadStabilizer
import com.fsuite.app.scanner.ScannedPage
import com.fsuite.app.scanner.ScannerCameraController
import com.fsuite.app.scanner.ScannerHardwareInfo
import com.fsuite.app.ui.theme.BrandVolt
import com.fsuite.app.ui.theme.BrandVoltDarkText
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

@Composable
fun ScannerScreen(
    settings: FSuiteSettings,
    pages: List<ScannedPage>,
    tempDir: File,
    onPageCaptured: (ScannedPage) -> Unit,
    onReviewPages: () -> Unit,
    onClose: () -> Unit
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()

    val controller = remember { ScannerCameraController(context) }
    var previewViewRef by remember { mutableStateOf<PreviewView?>(null) }

    var flashMode by remember { mutableIntStateOf(ImageCapture.FLASH_MODE_OFF) }
    var torchOn by remember { mutableStateOf(false) }
    var autoScan by remember { mutableStateOf(settings.autoScanEnabled) }
    var showGrid by remember { mutableStateOf(settings.showGridOverlay) }
    var scanMode by remember { mutableStateOf(ScanMode.DOCUMENT) }
    var hwInfo by remember { mutableStateOf(ScannerHardwareInfo()) }
    var minZoom by remember { mutableFloatStateOf(1f) }
    var maxZoom by remember { mutableFloatStateOf(4f) }
    var currentZoom by remember { mutableFloatStateOf(1f) }

    // Live edge detection & rock-solid stabilized auto-capture state machine
    val stabilizer = remember { QuadStabilizer(confirmFramesRequired = 3, maxDroppedFrames = 5, deadzoneThreshold = 0.012f) }
    var smoothedQuad by remember { mutableStateOf<DocQuad?>(null) }
    var stableSinceMs by remember { mutableLongStateOf(0L) }
    var lastQuadRef by remember { mutableStateOf<DocQuad?>(null) }
    var stabilityProgress by remember { mutableFloatStateOf(0f) }
    var isCapturing by remember { mutableStateOf(false) }
    var capturePulse by remember { mutableStateOf(false) }
    var lastCaptureTimeMs by remember { mutableLongStateOf(0L) }
    var focusPoint by remember { mutableStateOf<Offset?>(null) }
    var statusText by remember { mutableStateOf("Align document in frame") }
    var latestThumb by remember { mutableStateOf<android.graphics.Bitmap?>(null) }

    val animatedProgress by animateFloatAsState(
        targetValue = stabilityProgress,
        animationSpec = tween(120),
        label = "autoCaptureRing"
    )

    // Update latest thumbnail when pages change
    LaunchedEffect(pages.size) {
        val last = pages.lastOrNull()
        if (last != null) {
            latestThumb = withContext(Dispatchers.IO) {
                DocumentProcessor.decodeFileBounded(last.rawFile, maxDim = 240)
            }
        } else {
            latestThumb = null
        }
    }

    // Auto-clear focus reticle
    LaunchedEffect(focusPoint) {
        if (focusPoint != null) {
            delay(1100)
            focusPoint = null
        }
    }

    // Auto-clear subtle capture confirmation pulse (zero blinding white flash)
    LaunchedEffect(capturePulse) {
        if (capturePulse) {
            delay(180)
            capturePulse = false
        }
    }

    fun vibrate(ms: Long = 35) {
        if (!settings.hapticFeedback) return
        try {
            val vib = context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator ?: return
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                vib.vibrate(VibrationEffect.createOneShot(ms, VibrationEffect.DEFAULT_AMPLITUDE))
            } else {
                @Suppress("DEPRECATION")
                vib.vibrate(ms)
            }
        } catch (_: Exception) {
        }
    }

    fun triggerCapture(activeQuad: DocQuad?) {
        if (isCapturing) return
        isCapturing = true
        controller.setAnalysisPaused(true)
        stabilityProgress = 0f
        stableSinceMs = 0L
        statusText = "Capturing..."
        capturePulse = true
        vibrate(40)

        controller.capturePage(
            onCaptureStarted = { capturePulse = true },
            onCaptured = { frame ->
                scope.launch {
                    val newPage = withContext(Dispatchers.IO) {
                        val rawFile = DocumentProcessor.saveRawCapture(frame.jpegBytes, frame.rotationDegrees, tempDir)
                        val resolvedQuad = activeQuad ?: run {
                            val bmp = DocumentProcessor.decodeFileBounded(rawFile, maxDim = 480)
                            val q = if (bmp != null) {
                                DocumentEdgeDetector.detectFromBitmap(bmp).also { bmp.recycle() }
                            } else DocQuad.defaultInset(0.05f)
                            q
                        }
                        ScannedPage(
                            rawFile = rawFile,
                            quad = resolvedQuad,
                            filter = settings.defaultFilter
                        )
                    }
                    onPageCaptured(newPage)
                    lastCaptureTimeMs = System.currentTimeMillis()
                    isCapturing = false
                    stabilizer.reset()
                    smoothedQuad = null
                    lastQuadRef = null
                    delay(750) // clean cooldown so user can turn page without accidental double-snap
                    controller.setAnalysisPaused(false)
                    statusText = if (autoScan) "Ready for next page" else "Tap shutter to capture"
                }
            },
            onError = { msg ->
                isCapturing = false
                controller.setAnalysisPaused(false)
                statusText = msg
            }
        )
    }

    val galleryLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.GetMultipleContents()
    ) { uris: List<Uri> ->
        if (uris.isEmpty()) return@rememberLauncherForActivityResult
        scope.launch {
            statusText = "Importing ${uris.size} image(s)..."
            uris.forEach { uri ->
                val page = withContext(Dispatchers.IO) {
                    try {
                        val bytes = context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
                            ?: return@withContext null
                        val rawFile = DocumentProcessor.saveRawCapture(bytes, 0, tempDir)
                        val bmp = DocumentProcessor.decodeFileBounded(rawFile, maxDim = 480)
                        val q = if (bmp != null) {
                            DocumentEdgeDetector.detectFromBitmap(bmp).also { bmp.recycle() }
                        } else DocQuad.defaultInset(0.04f)
                        ScannedPage(rawFile = rawFile, quad = q, filter = settings.defaultFilter)
                    } catch (_: Exception) {
                        null
                    }
                }
                if (page != null) onPageCaptured(page)
            }
            onReviewPages()
        }
    }

    DisposableEffect(Unit) {
        onDispose { controller.release() }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
    ) {
        // CameraX PreviewView
        AndroidView(
            factory = { ctx ->
                PreviewView(ctx).apply {
                    implementationMode = PreviewView.ImplementationMode.COMPATIBLE
                    scaleType = PreviewView.ScaleType.FILL_CENTER
                    previewViewRef = this
                    setOnTouchListener { v, event ->
                        if (event.action == MotionEvent.ACTION_UP) {
                            focusPoint = Offset(event.x, event.y)
                            controller.tapToFocus(this, event.x, event.y)
                            v.performClick()
                        }
                        false
                    }
                    controller.bindScanner(
                        lifecycleOwner = lifecycleOwner,
                        previewView = this,
                        quality = settings.cameraQuality,
                        hdrBoostEnabled = settings.hdrBoostEnabled,
                        oisEnabled = settings.oisEnabled,
                        onQuadDetected = { detected ->
                            if (isCapturing) return@bindScanner
                            val stableQuad = stabilizer.update(detected)
                            smoothedQuad = stableQuad
                            if (stableQuad != null) {
                                val now = System.currentTimeMillis()
                                val cooledDown = now - lastCaptureTimeMs > 1800L
                                if (autoScan && cooledDown && stableQuad.confidence >= 0.65f) {
                                    val prev = lastQuadRef
                                    if (prev == null || prev.avgCornerDelta(stableQuad) > 0.024f) {
                                        lastQuadRef = stableQuad
                                        stableSinceMs = now
                                        stabilityProgress = 0.06f
                                        statusText = "Hold steady..."
                                    } else {
                                        val elapsed = (now - stableSinceMs).coerceAtLeast(0L)
                                        val frac = (elapsed.toFloat() / settings.autoCaptureDelayMs.toFloat()).coerceIn(0f, 1f)
                                        stabilityProgress = frac
                                        statusText = if (frac > 0.72f) "Capturing..." else "Locked — hold steady"
                                        if (frac >= 1f) {
                                            triggerCapture(stableQuad)
                                        }
                                    }
                                } else {
                                    stabilityProgress = 0f
                                    statusText = if (autoScan) "Document locked" else "Ready to scan"
                                }
                            } else {
                                lastQuadRef = null
                                stableSinceMs = 0L
                                stabilityProgress = 0f
                                statusText = if (autoScan) "Looking for document..." else "Tap shutter to capture"
                            }
                        },
                        onZoomBoundsReady = { mn, mx, cur ->
                            minZoom = mn
                            maxZoom = mx
                            currentZoom = cur
                        },
                        onHardwareReady = { hwInfo = it },
                        onError = { statusText = it }
                    )
                }
            },
            modifier = Modifier
                .fillMaxSize()
                .pointerInput(Unit) {
                    detectTransformGestures { _, _, zoom, _ ->
                        if (zoom != 1f) {
                            currentZoom = controller.setZoomRatio((currentZoom * zoom).coerceIn(minZoom, maxZoom))
                        }
                    }
                }
        )

        // Live document edge detection overlay + optional grid + focus reticle
        Canvas(modifier = Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height

            if (showGrid) {
                val gridColor = Color.White.copy(alpha = 0.22f)
                drawLine(gridColor, Offset(w / 3f, 0f), Offset(w / 3f, h), 1f)
                drawLine(gridColor, Offset(w * 2f / 3f, 0f), Offset(w * 2f / 3f, h), 1f)
                drawLine(gridColor, Offset(0f, h / 3f), Offset(w, h / 3f), 1f)
                drawLine(gridColor, Offset(0f, h * 2f / 3f), Offset(w, h * 2f / 3f), 1f)
            }

            smoothedQuad?.let { q ->
                // Map normalized sourceAspect (e.g. 4:3) coordinates accurately to FILL_CENTER canvas space
                val viewAspect = w / h.coerceAtLeast(1f)
                val srcAspect = q.sourceAspect.coerceAtLeast(0.1f)
                val drawW: Float
                val drawH: Float
                if (srcAspect > viewAspect) {
                    drawH = h
                    drawW = h * srcAspect
                } else {
                    drawW = w
                    drawH = w / srcAspect
                }
                val offsetX = (w - drawW) * 0.5f
                val offsetY = (h - drawH) * 0.5f

                fun mapPt(pt: android.graphics.PointF) = Offset(
                    x = offsetX + pt.x * drawW,
                    y = offsetY + pt.y * drawH
                )

                val p1 = mapPt(q.topLeft)
                val p2 = mapPt(q.topRight)
                val p3 = mapPt(q.bottomRight)
                val p4 = mapPt(q.bottomLeft)

                val poly = Path().apply {
                    moveTo(p1.x, p1.y)
                    lineTo(p2.x, p2.y)
                    lineTo(p3.x, p3.y)
                    lineTo(p4.x, p4.y)
                    close()
                }
                drawPath(poly, BrandVolt.copy(alpha = 0.08f + animatedProgress * 0.14f))
                drawPath(
                    path = poly,
                    color = BrandVolt,
                    style = Stroke(width = 3.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
                )
                listOf(p1, p2, p3, p4).forEach { corner ->
                    drawCircle(BrandVolt, radius = 6.dp.toPx(), center = corner)
                    drawCircle(Color.Black, radius = 2.5.dp.toPx(), center = corner)
                }
            }

            // Tap-to-focus ring
            focusPoint?.let { pt ->
                drawCircle(
                    color = BrandVolt,
                    radius = 28.dp.toPx(),
                    center = pt,
                    style = Stroke(width = 2.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(14f, 8f)))
                )
            }
        }

        // Subtle BrandVolt frame confirmation pulse (NO blinding white flash!)
        AnimatedVisibility(
            visible = capturePulse,
            enter = fadeIn(tween(40)),
            exit = fadeOut(tween(180)),
            modifier = Modifier.fillMaxSize()
        ) {
            Box(
                Modifier
                    .fillMaxSize()
                    .border(5.dp, BrandVolt)
            )
        }

        // Top controls bar
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(Color.Black.copy(alpha = 0.42f))
                .statusBarsPadding()
                .padding(horizontal = 8.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            IconButton(onClick = onClose) {
                Icon(Icons.Outlined.Close, "Close scanner", tint = Color.White)
            }

            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                IconButton(onClick = { flashMode = controller.toggleFlash() }) {
                    val icon = when (flashMode) {
                        ImageCapture.FLASH_MODE_AUTO -> Icons.Outlined.FlashAuto
                        ImageCapture.FLASH_MODE_ON -> Icons.Outlined.FlashOn
                        else -> Icons.Outlined.FlashOff
                    }
                    Icon(icon, "Flash", tint = if (flashMode == ImageCapture.FLASH_MODE_OFF) Color.White else BrandVolt)
                }
                IconButton(onClick = { torchOn = controller.toggleTorch() }) {
                    Icon(Icons.Outlined.FlashlightOn, "Torch", tint = if (torchOn) BrandVolt else Color.White)
                }
                IconButton(onClick = { showGrid = !showGrid }) {
                    Icon(Icons.Outlined.GridOn, "Grid", tint = if (showGrid) BrandVolt else Color.White)
                }
                // Auto-scan toggle pill
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(999.dp))
                        .background(if (autoScan) BrandVolt else Color.White.copy(alpha = 0.16f))
                        .clickable {
                            autoScan = !autoScan
                            stabilityProgress = 0f
                            stableSinceMs = 0L
                        }
                        .padding(horizontal = 11.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        Icons.Outlined.AutoAwesome,
                        contentDescription = null,
                        tint = if (autoScan) BrandVoltDarkText else Color.White,
                        modifier = Modifier.size(14.dp)
                    )
                    Spacer(Modifier.width(4.dp))
                    Text(
                        text = if (autoScan) "AUTO" else "MANUAL",
                        color = if (autoScan) BrandVoltDarkText else Color.White,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
            }
        }

        // Live status + hardware badge pill
        Column(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .statusBarsPadding()
                .padding(top = 64.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(999.dp))
                    .background(Color.Black.copy(alpha = 0.58f))
                    .border(
                        1.dp,
                        if (smoothedQuad != null) BrandVolt.copy(alpha = 0.7f) else Color.White.copy(alpha = 0.18f),
                        RoundedCornerShape(999.dp)
                    )
                    .padding(horizontal = 14.dp, vertical = 6.dp)
            ) {
                Text(
                    text = statusText,
                    color = if (smoothedQuad != null) BrandVolt else Color.White,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Medium
                )
            }
            Text(
                text = buildString {
                    append(hwInfo.modeLabel)
                    if (hwInfo.supportsOis) append("  •  OIS")
                    if (currentZoom > 1.05f) append("  •  %.1fx".format(currentZoom))
                },
                color = Color.White.copy(alpha = 0.7f),
                fontSize = 10.sp,
                fontWeight = FontWeight.Medium
            )
        }

        // Bottom dock: scan mode strip + gallery / shutter / review batch button
        Column(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .background(Color.Black.copy(alpha = 0.62f))
                .navigationBarsPadding()
                .padding(top = 12.dp, bottom = 18.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            LazyRow(
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.padding(bottom = 16.dp)
            ) {
                items(ScanMode.entries) { mode ->
                    val selected = mode == scanMode
                    Text(
                        text = mode.label,
                        color = if (selected) BrandVoltDarkText else Color.White.copy(alpha = 0.8f),
                        fontSize = 12.sp,
                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                        modifier = Modifier
                            .clip(RoundedCornerShape(999.dp))
                            .background(if (selected) BrandVolt else Color.Transparent)
                            .clickable { scanMode = mode }
                            .padding(horizontal = 14.dp, vertical = 6.dp)
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 28.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                // Gallery import
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier.clickable { galleryLauncher.launch("image/*") }
                ) {
                    Box(
                        modifier = Modifier
                            .size(48.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .background(Color.White.copy(alpha = 0.14f)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(Icons.Outlined.PhotoLibrary, "Import", tint = Color.White, modifier = Modifier.size(22.dp))
                    }
                    Spacer(Modifier.height(4.dp))
                    Text("Import", color = Color.White.copy(alpha = 0.8f), fontSize = 10.5.sp)
                }

                // Shutter button with BrandVolt auto-capture progress ring
                Box(
                    modifier = Modifier
                        .size(82.dp)
                        .clickable(enabled = !isCapturing) { triggerCapture(smoothedQuad) },
                    contentAlignment = Alignment.Center
                ) {
                    Canvas(modifier = Modifier.fillMaxSize()) {
                        drawCircle(
                            color = Color.White.copy(alpha = 0.35f),
                            style = Stroke(width = 4.dp.toPx())
                        )
                        if (animatedProgress > 0.01f) {
                            drawArc(
                                color = BrandVolt,
                                startAngle = -90f,
                                sweepAngle = animatedProgress * 360f,
                                useCenter = false,
                                style = Stroke(width = 4.5.dp.toPx(), cap = StrokeCap.Round),
                                topLeft = Offset(2.dp.toPx(), 2.dp.toPx()),
                                size = Size(size.width - 4.dp.toPx(), size.height - 4.dp.toPx())
                            )
                        }
                    }
                    Box(
                        modifier = Modifier
                            .size(62.dp)
                            .clip(CircleShape)
                            .background(if (smoothedQuad != null && autoScan) BrandVolt else Color.White)
                    )
                }

                // Keep Scanning batch review button
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier.clickable(enabled = pages.isNotEmpty()) { onReviewPages() }
                ) {
                    Box(modifier = Modifier.size(48.dp), contentAlignment = Alignment.Center) {
                        if (pages.isNotEmpty()) {
                            Box(
                                modifier = Modifier
                                    .size(46.dp)
                                    .clip(RoundedCornerShape(12.dp))
                                    .border(2.dp, BrandVolt, RoundedCornerShape(12.dp))
                                    .background(Color(0xFF1B1F28)),
                                contentAlignment = Alignment.Center
                            ) {
                                latestThumb?.let { bmp ->
                                    Image(
                                        bitmap = bmp.asImageBitmap(),
                                        contentDescription = null,
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier.fillMaxSize()
                                    )
                                }
                            }
                            Box(
                                modifier = Modifier
                                    .align(Alignment.TopEnd)
                                    .size(20.dp)
                                    .clip(CircleShape)
                                    .background(BrandVolt),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = "${pages.size}",
                                    color = BrandVoltDarkText,
                                    fontSize = 10.5.sp,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        } else {
                            Box(
                                modifier = Modifier
                                    .size(48.dp)
                                    .clip(RoundedCornerShape(14.dp))
                                    .background(Color.White.copy(alpha = 0.08f)),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(Icons.Outlined.Check, null, tint = Color.White.copy(alpha = 0.4f), modifier = Modifier.size(22.dp))
                            }
                        }
                    }
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = if (pages.isEmpty()) "Done" else "Review",
                        color = if (pages.isEmpty()) Color.White.copy(alpha = 0.4f) else BrandVolt,
                        fontSize = 10.5.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }
        }
    }
}
