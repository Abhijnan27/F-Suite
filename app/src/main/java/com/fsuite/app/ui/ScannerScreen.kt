package com.fsuite.app.ui

import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.SystemClock
import android.os.VibrationEffect
import android.os.Vibrator
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.ImageCapture
import androidx.camera.view.PreviewView
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.VectorConverter
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.interaction.MutableInteractionSource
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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.FlashAuto
import androidx.compose.material.icons.outlined.FlashOff
import androidx.compose.material.icons.outlined.FlashOn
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
import com.fsuite.app.scanner.LiveScanAssessment
import com.fsuite.app.scanner.LiveScanHint
import com.fsuite.app.scanner.QuadStabilizer
import com.fsuite.app.scanner.ScannedPage
import com.fsuite.app.scanner.ScannerCameraController
import com.fsuite.app.ui.theme.BrandVolt
import com.fsuite.app.ui.theme.BrandVoltDarkText
import com.fsuite.app.ui.theme.BrandVoltSubtle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.abs

@Composable
fun ScannerScreen(
    settings: FSuiteSettings,
    pages: List<ScannedPage>,
    tempDir: File,
    onPageCaptured: (ScannedPage) -> Unit,
    onReviewPages: () -> Unit,
    @Suppress("UNUSED_PARAMETER") onClose: () -> Unit
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()

    val controller = remember { ScannerCameraController(context) }
    var previewViewRef by remember { mutableStateOf<PreviewView?>(null) }

    var flashMode by remember { mutableIntStateOf(ImageCapture.FLASH_MODE_OFF) }
    val autoScan = settings.autoScanEnabled
    val showGrid = settings.showGridOverlay
    var scanMode by remember { mutableStateOf(ScanMode.DOCUMENT) }
    var minZoom by remember { mutableFloatStateOf(1f) }
    var maxZoom by remember { mutableFloatStateOf(4f) }
    var currentZoom by remember { mutableFloatStateOf(1f) }

    // Live FairScan neural segmentation & decisive auto-capture state machine
    val stabilizer = remember {
        QuadStabilizer(confirmFramesRequired = 2, maxDroppedFrames = 4, deadzoneThreshold = 0.010f)
    }
    var smoothedQuad by remember { mutableStateOf<DocQuad?>(null) }
    var lastAssessment by remember { mutableStateOf<LiveScanAssessment?>(null) }
    var lastQuadRef by remember { mutableStateOf<DocQuad?>(null) }
    var stableSinceMs by remember { mutableLongStateOf(0L) }
    var stabilityProgress by remember { mutableFloatStateOf(0f) }
    var autoFocusedForQuad by remember { mutableStateOf(false) }
    var lastAutoFocusMs by remember { mutableLongStateOf(0L) }
    // FairScan outputs calibrated mask confidence, so auto-capture can snap decisively in ~800ms
    val settleDelayMs = remember { 800L }

    var isCapturing by remember { mutableStateOf(false) }
    var capturePulse by remember { mutableStateOf(false) }

    // Smart post-capture cooldown + scene-change lock to prevent double-capturing the same sheet
    var waitingForPageTurn by remember { mutableStateOf(false) }
    var sawDecenterOrDrop by remember { mutableStateOf(false) }
    var lastCapturedQuad by remember { mutableStateOf<DocQuad?>(null) }
    var lastCaptureTimeMs by remember { mutableLongStateOf(0L) }

    var focusPoint by remember { mutableStateOf<Offset?>(null) }
    var focusSucceeded by remember { mutableStateOf<Boolean?>(null) }
    var statusText by remember {
        mutableStateOf(if (autoScan) "Looking for document" else "Tap shutter to capture")
    }
    var latestThumb by remember { mutableStateOf<android.graphics.Bitmap?>(null) }

    val animatedProgress by animateFloatAsState(
        targetValue = stabilityProgress,
        animationSpec = tween(120),
        label = "autoCaptureRing"
    )

    // Smooth 60/120fps corner interpolation between ~90ms analysis frames
    val tlAnim = remember { Animatable(Offset(0.1f, 0.1f), Offset.VectorConverter) }
    val trAnim = remember { Animatable(Offset(0.9f, 0.1f), Offset.VectorConverter) }
    val brAnim = remember { Animatable(Offset(0.9f, 0.9f), Offset.VectorConverter) }
    val blAnim = remember { Animatable(Offset(0.1f, 0.9f), Offset.VectorConverter) }
    val quadAlphaAnim = remember { Animatable(0f) }
    var hadVisibleQuad by remember { mutableStateOf(false) }
    var renderedQuadAspect by remember { mutableFloatStateOf(0.75f) }

    LaunchedEffect(smoothedQuad) {
        val q = smoothedQuad
        if (q == null) {
            hadVisibleQuad = false
            quadAlphaAnim.animateTo(0f, tween(150))
        } else {
            renderedQuadAspect = q.sourceAspect
            val tl = Offset(q.topLeft.x, q.topLeft.y)
            val tr = Offset(q.topRight.x, q.topRight.y)
            val br = Offset(q.bottomRight.x, q.bottomRight.y)
            val bl = Offset(q.bottomLeft.x, q.bottomLeft.y)
            if (!hadVisibleQuad) {
                hadVisibleQuad = true
                tlAnim.snapTo(tl)
                trAnim.snapTo(tr)
                brAnim.snapTo(br)
                blAnim.snapTo(bl)
                quadAlphaAnim.animateTo(1f, tween(120))
            } else {
                launch { tlAnim.animateTo(tl, tween(115)) }
                launch { trAnim.animateTo(tr, tween(115)) }
                launch { brAnim.animateTo(br, tween(115)) }
                launch { blAnim.animateTo(bl, tween(115)) }
                if (quadAlphaAnim.value < 1f) {
                    launch { quadAlphaAnim.animateTo(1f, tween(115)) }
                }
            }
        }
    }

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
            delay(1200)
            focusPoint = null
            focusSucceeded = null
        }
    }

    // Auto-clear subtle capture confirmation pulse (zero blinding white flash)
    LaunchedEffect(capturePulse) {
        if (capturePulse) {
            delay(180)
            capturePulse = false
        }
    }

    fun hintTextFor(hint: LiveScanHint): String = when (hint) {
        LiveScanHint.LOOKING -> "Looking for document"
        LiveScanHint.MOVE_CLOSER -> "Move closer"
        LiveScanHint.LOW_LIGHT -> if (flashMode == ImageCapture.FLASH_MODE_ON) {
            "Low light"
        } else {
            "Low light — tap Flash"
        }
        LiveScanHint.HOLD_STEADY -> "Hold steady..."
        LiveScanHint.CAPTURING -> "Capturing..."
    }

    fun isQuadCentered(q: DocQuad): Boolean {
        val cx = (q.topLeft.x + q.topRight.x + q.bottomRight.x + q.bottomLeft.x) * 0.25f
        val cy = (q.topLeft.y + q.topRight.y + q.bottomRight.y + q.bottomLeft.y) * 0.25f
        return cx in 0.28f..0.72f && cy in 0.28f..0.72f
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
        waitingForPageTurn = true
        sawDecenterOrDrop = false
        lastCapturedQuad = activeQuad
        lastCaptureTimeMs = SystemClock.elapsedRealtime()
        controller.setAnalysisPaused(true)
        stabilityProgress = 0f
        stableSinceMs = 0L
        autoFocusedForQuad = false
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
                            com.fsuite.app.scanner.FairScanSegmenter.initialize(context)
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
                    lastCaptureTimeMs = SystemClock.elapsedRealtime()
                    isCapturing = false
                    stabilizer.reset()
                    smoothedQuad = null
                    lastQuadRef = null
                    lastAssessment = null
                    delay(650) // brief cooldown so user can turn page without accidental double-snap
                    controller.setAnalysisPaused(false)
                    statusText = if (autoScan) "Ready for next page" else "Tap shutter to capture"
                }
            },
            onError = { msg ->
                isCapturing = false
                waitingForPageTurn = false
                sawDecenterOrDrop = false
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
                        com.fsuite.app.scanner.FairScanSegmenter.initialize(context)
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
        // CameraX PreviewView with FIT_CENTER uncropped 4:3 framing
        AndroidView(
            factory = { ctx ->
                PreviewView(ctx).apply {
                    implementationMode = PreviewView.ImplementationMode.COMPATIBLE
                    scaleType = PreviewView.ScaleType.FIT_CENTER
                    previewViewRef = this
                    controller.bindScanner(
                        lifecycleOwner = lifecycleOwner,
                        previewView = this,
                        quality = settings.cameraQuality,
                        hdrBoostEnabled = settings.hdrBoostEnabled,
                        oisEnabled = settings.oisEnabled,
                        onFrameAnalyzed = { analysis ->
                            if (isCapturing) return@bindScanner
                            val assessment = stabilizer.updateWithAssessment(analysis)
                            lastAssessment = assessment
                            smoothedQuad = assessment.quad

                            val now = SystemClock.elapsedRealtime()

                            if (waitingForPageTurn) {
                                val elapsedSinceCapture = now - lastCaptureTimeMs
                                val q = assessment.quad
                                val prevCaptured = lastCapturedQuad
                                if (q == null ||
                                    analysis.motionScore >= 6f ||
                                    (prevCaptured != null && q.avgCornerDelta(prevCaptured) > 0.045f) ||
                                    !isQuadCentered(q)
                                ) {
                                    sawDecenterOrDrop = true
                                }

                                val unlockedByScene = assessment.sceneChanged && elapsedSinceCapture >= 650L
                                val unlockedByTimeoutRecenter = elapsedSinceCapture >= 2400L &&
                                    sawDecenterOrDrop &&
                                    q != null &&
                                    isQuadCentered(q)

                                if (unlockedByScene || unlockedByTimeoutRecenter) {
                                    waitingForPageTurn = false
                                    sawDecenterOrDrop = false
                                    lastQuadRef = null
                                    stableSinceMs = 0L
                                    stabilityProgress = 0f
                                    autoFocusedForQuad = false
                                } else {
                                    stabilityProgress = 0f
                                    stableSinceMs = 0L
                                    autoFocusedForQuad = false
                                    statusText = when {
                                        !autoScan -> "Tap shutter to capture"
                                        assessment.hint == LiveScanHint.LOW_LIGHT -> hintTextFor(LiveScanHint.LOW_LIGHT)
                                        assessment.hint == LiveScanHint.LOOKING -> hintTextFor(LiveScanHint.LOOKING)
                                        else -> "Ready for next page"
                                    }
                                    return@bindScanner
                                }
                            }

                            val q = assessment.quad
                            if (!autoScan) {
                                lastQuadRef = null
                                stableSinceMs = 0L
                                stabilityProgress = 0f
                                autoFocusedForQuad = false
                                statusText = when (assessment.hint) {
                                    LiveScanHint.MOVE_CLOSER,
                                    LiveScanHint.LOW_LIGHT,
                                    LiveScanHint.LOOKING -> hintTextFor(assessment.hint)
                                    LiveScanHint.HOLD_STEADY,
                                    LiveScanHint.CAPTURING -> "Tap shutter to capture"
                                }
                                return@bindScanner
                            }

                            if (q == null ||
                                assessment.hint == LiveScanHint.LOOKING ||
                                assessment.hint == LiveScanHint.MOVE_CLOSER ||
                                assessment.hint == LiveScanHint.LOW_LIGHT
                            ) {
                                lastQuadRef = null
                                stableSinceMs = 0L
                                stabilityProgress = 0f
                                autoFocusedForQuad = false
                                statusText = hintTextFor(assessment.hint)
                                return@bindScanner
                            }

                            val prev = lastQuadRef
                            if (prev == null || prev.avgCornerDelta(q) > 0.020f) {
                                lastQuadRef = q
                                stableSinceMs = now
                                stabilityProgress = 0.12f
                                autoFocusedForQuad = false
                                statusText = "Hold steady..."
                                // Quietly trigger AF/AE lock on the center of the detected page once settled
                                val pv = previewViewRef
                                if (pv != null && pv.width > 0 && pv.height > 0 && (now - lastAutoFocusMs) > 1800L) {
                                    lastAutoFocusMs = now
                                    autoFocusedForQuad = true
                                    val viewAspect = pv.width.toFloat() / pv.height.toFloat().coerceAtLeast(1f)
                                    val srcAspect = q.sourceAspect.coerceAtLeast(0.1f)
                                    val drawW = if (srcAspect > viewAspect) pv.width.toFloat() else pv.height.toFloat() * srcAspect
                                    val drawH = if (srcAspect > viewAspect) pv.width.toFloat() / srcAspect else pv.height.toFloat()
                                    val offX = (pv.width.toFloat() - drawW) * 0.5f
                                    val offY = (pv.height.toFloat() - drawH) * 0.5f
                                    val cx = (q.topLeft.x + q.topRight.x + q.bottomRight.x + q.bottomLeft.x) * 0.25f
                                    val cy = (q.topLeft.y + q.topRight.y + q.bottomRight.y + q.bottomLeft.y) * 0.25f
                                    controller.tapToFocus(
                                        previewView = pv,
                                        localX = offX + cx * drawW,
                                        localY = offY + cy * drawH,
                                        lockAeOnSettle = true
                                    ) {}
                                }
                            } else {
                                if (!autoFocusedForQuad && (now - lastAutoFocusMs) > 1800L) {
                                    val pv = previewViewRef
                                    if (pv != null && pv.width > 0 && pv.height > 0) {
                                        lastAutoFocusMs = now
                                        autoFocusedForQuad = true
                                        val viewAspect = pv.width.toFloat() / pv.height.toFloat().coerceAtLeast(1f)
                                        val srcAspect = q.sourceAspect.coerceAtLeast(0.1f)
                                        val drawW = if (srcAspect > viewAspect) pv.width.toFloat() else pv.height.toFloat() * srcAspect
                                        val drawH = if (srcAspect > viewAspect) pv.width.toFloat() / srcAspect else pv.height.toFloat()
                                        val offX = (pv.width.toFloat() - drawW) * 0.5f
                                        val offY = (pv.height.toFloat() - drawH) * 0.5f
                                        val cx = (q.topLeft.x + q.topRight.x + q.bottomRight.x + q.bottomLeft.x) * 0.25f
                                        val cy = (q.topLeft.y + q.topRight.y + q.bottomRight.y + q.bottomLeft.y) * 0.25f
                                        controller.tapToFocus(
                                            previewView = pv,
                                            localX = offX + cx * drawW,
                                            localY = offY + cy * drawH,
                                            lockAeOnSettle = true
                                        ) {}
                                    }
                                }
                                val elapsed = (now - stableSinceMs).coerceAtLeast(0L)
                                val frac = (elapsed.toFloat() / settleDelayMs.toFloat()).coerceIn(0f, 1f)
                                if (frac >= 1f && assessment.readyToCapture) {
                                    stabilityProgress = 1f
                                    statusText = hintTextFor(LiveScanHint.CAPTURING)
                                    triggerCapture(q)
                                } else {
                                    stabilityProgress = if (assessment.readyToCapture) frac else frac.coerceAtMost(0.90f)
                                    statusText = when {
                                        frac > 0.85f && assessment.readyToCapture -> hintTextFor(LiveScanHint.CAPTURING)
                                        frac < 0.35f -> "Hold steady — focusing..."
                                        else -> hintTextFor(LiveScanHint.HOLD_STEADY)
                                    }
                                }
                            }
                        },
                        onZoomBoundsReady = { mn, mx, cur ->
                            minZoom = mn
                            maxZoom = mx
                            currentZoom = cur
                        },
                        onError = { statusText = it }
                    )
                }
            },
            modifier = Modifier.fillMaxSize()
        )

        // Dedicated gesture layer above PreviewView for clean pinch-to-zoom and tap-to-focus
        Box(
            modifier = Modifier
                .fillMaxSize()
                .pointerInput(Unit) {
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        val startPos = down.position
                        var lastPos = startPos
                        var maxPointers = 1
                        var movedBeyondSlop = false

                        while (true) {
                            val event = awaitPointerEvent()
                            val activeCount = event.changes.count { it.pressed }
                            if (event.changes.size > maxPointers) {
                                maxPointers = event.changes.size
                            }
                            if (activeCount >= 2) {
                                val zoomChange = event.calculateZoom()
                                if (abs(zoomChange - 1f) > 0.005f) {
                                    movedBeyondSlop = true
                                    currentZoom = controller.setZoomRatio(
                                        (currentZoom * zoomChange).coerceIn(minZoom, maxZoom)
                                    )
                                }
                                event.changes.forEach { it.consume() }
                            } else if (event.changes.size == 1) {
                                val ch = event.changes[0]
                                lastPos = ch.position
                                if ((ch.position - startPos).getDistance() > viewConfiguration.touchSlop) {
                                    movedBeyondSlop = true
                                }
                            }
                            if (activeCount == 0) break
                        }

                        if (maxPointers == 1 && !movedBeyondSlop) {
                            focusPoint = lastPos
                            focusSucceeded = null
                            previewViewRef?.let { pv ->
                                controller.tapToFocus(
                                    previewView = pv,
                                    localX = lastPos.x,
                                    localY = lastPos.y,
                                    lockAeOnSettle = true
                                ) { ok ->
                                    focusSucceeded = ok
                                }
                            }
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

            val quadAlpha = quadAlphaAnim.value
            if (quadAlpha > 0.01f) {
                // Map normalized sourceAspect (4:3) coordinates accurately to FIT_CENTER canvas space
                val viewAspect = w / h.coerceAtLeast(1f)
                val srcAspect = renderedQuadAspect.coerceAtLeast(0.1f)
                val drawW: Float
                val drawH: Float
                if (srcAspect > viewAspect) {
                    drawW = w
                    drawH = w / srcAspect
                } else {
                    drawH = h
                    drawW = h * srcAspect
                }
                val offsetX = (w - drawW) * 0.5f
                val offsetY = (h - drawH) * 0.5f

                fun mapNorm(pt: Offset) = Offset(
                    x = offsetX + pt.x * drawW,
                    y = offsetY + pt.y * drawH
                )

                val p1 = mapNorm(tlAnim.value)
                val p2 = mapNorm(trAnim.value)
                val p3 = mapNorm(brAnim.value)
                val p4 = mapNorm(blAnim.value)

                val poly = Path().apply {
                    moveTo(p1.x, p1.y)
                    lineTo(p2.x, p2.y)
                    lineTo(p3.x, p3.y)
                    lineTo(p4.x, p4.y)
                    close()
                }
                // Adobe Scan-style clean 4-corner live viewfinder: subtle translucent fill,
                // crisp thin connecting lines, and gliding circular corner dots/rings.
                val lockFactor = animatedProgress.coerceIn(0f, 1f)
                val fillAlpha = (0.03f + lockFactor * 0.09f) * quadAlpha
                val lineColor = if (lockFactor > 0.08f) {
                    BrandVoltSubtle.copy(alpha = (0.72f + lockFactor * 0.28f) * quadAlpha)
                } else {
                    Color.White.copy(alpha = 0.65f * quadAlpha)
                }
                val lineWidth = (1.6f + lockFactor * 0.8f).dp.toPx()

                drawPath(poly, BrandVoltSubtle.copy(alpha = fillAlpha))
                drawPath(
                    path = poly,
                    color = lineColor,
                    style = Stroke(width = lineWidth, cap = StrokeCap.Round, join = StrokeJoin.Round)
                )

                val outerRadius = (9.5f - lockFactor * 1.8f).dp.toPx()
                val innerRadius = (4.2f + lockFactor * 0.8f).dp.toPx()
                val haloRadius = (14.5f - lockFactor * 2.0f).dp.toPx()
                val dotFill = if (lockFactor > 0.08f) {
                    BrandVoltSubtle.copy(alpha = quadAlpha)
                } else {
                    Color.White.copy(alpha = 0.90f * quadAlpha)
                }
                listOf(p1, p2, p3, p4).forEach { corner ->
                    if (lockFactor > 0.04f) {
                        drawCircle(
                            color = BrandVoltSubtle.copy(alpha = (0.14f + lockFactor * 0.14f) * quadAlpha),
                            radius = haloRadius,
                            center = corner
                        )
                    }
                    drawCircle(
                        color = Color.White.copy(alpha = 0.92f * quadAlpha),
                        radius = outerRadius,
                        center = corner,
                        style = Stroke(width = 1.8.dp.toPx())
                    )
                    drawCircle(
                        color = dotFill,
                        radius = innerRadius,
                        center = corner
                    )
                }
            }

            // Tap-to-focus ring
            focusPoint?.let { pt ->
                val ringColor = if (focusSucceeded == true) BrandVoltSubtle else BrandVolt
                drawCircle(
                    color = ringColor,
                    radius = 28.dp.toPx(),
                    center = pt,
                    style = Stroke(
                        width = 2.dp.toPx(),
                        pathEffect = if (focusSucceeded == true) null else PathEffect.dashPathEffect(floatArrayOf(14f, 8f))
                    )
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

        // Clean minimal top controls bar (single unified Flash control in top-right)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(Color.Black.copy(alpha = 0.42f))
                .statusBarsPadding()
                .padding(horizontal = 12.dp, vertical = 8.dp)
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = {}
                ),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.End
        ) {
            IconButton(onClick = { flashMode = controller.toggleFlash() }) {
                val icon = when (flashMode) {
                    ImageCapture.FLASH_MODE_AUTO -> Icons.Outlined.FlashAuto
                    ImageCapture.FLASH_MODE_ON -> Icons.Outlined.FlashOn
                    else -> Icons.Outlined.FlashOff
                }
                Icon(
                    imageVector = icon,
                    contentDescription = "Flash",
                    tint = if (flashMode == ImageCapture.FLASH_MODE_OFF) Color.White else BrandVoltSubtle
                )
            }
        }

        // Calm live status pill
        val pillHighlighted = smoothedQuad != null || lastAssessment?.hint == LiveScanHint.LOW_LIGHT
        Column(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .statusBarsPadding()
                .padding(top = 64.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(999.dp))
                    .background(Color.Black.copy(alpha = 0.58f))
                    .border(
                        1.dp,
                        if (pillHighlighted) BrandVoltSubtle.copy(alpha = 0.7f) else Color.White.copy(alpha = 0.18f),
                        RoundedCornerShape(999.dp)
                    )
                    .padding(horizontal = 14.dp, vertical = 6.dp)
            ) {
                Text(
                    text = statusText,
                    color = if (smoothedQuad != null) BrandVoltSubtle else Color.White,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Medium
                )
            }
        }

        // Bottom dock: scan mode strip + gallery / shutter / review batch button
        Column(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .background(Color.Black.copy(alpha = 0.62f))
                .navigationBarsPadding()
                .padding(top = 12.dp, bottom = 18.dp)
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = {}
                ),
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
                            .background(BrandVoltSubtle)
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
