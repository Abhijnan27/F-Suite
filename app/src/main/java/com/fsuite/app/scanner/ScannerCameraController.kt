package com.fsuite.app.scanner

import android.content.Context
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraMetadata
import android.hardware.camera2.CaptureRequest
import android.os.SystemClock
import android.util.Log
import android.view.Surface
import androidx.annotation.OptIn
import androidx.camera.camera2.interop.Camera2CameraControl
import androidx.camera.camera2.interop.Camera2CameraInfo
import androidx.camera.camera2.interop.Camera2Interop
import androidx.camera.camera2.interop.CaptureRequestOptions
import androidx.camera.camera2.interop.ExperimentalCamera2Interop
import androidx.camera.core.Camera
import androidx.camera.core.CameraInfo
import androidx.camera.core.CameraSelector
import androidx.camera.core.FocusMeteringAction
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.core.resolutionselector.AspectRatioStrategy
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.extensions.ExtensionMode
import androidx.camera.extensions.ExtensionsManager
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.core.content.ContextCompat
import androidx.lifecycle.LifecycleOwner
import com.fsuite.app.data.CameraQuality
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlin.math.roundToInt

data class CapturedScanFrame(
    val jpegBytes: ByteArray,
    val rotationDegrees: Int
)

data class ScannerHardwareInfo(
    val supportsOis: Boolean = false,
    val supportsZsl: Boolean = false,
    val supportsHdrExtension: Boolean = false,
    val modeLabel: String = "HQ ISP"
)

/**
 * Fine-tuned document scanner camera controller directly inheriting the CameraX + Camera2Interop
 * optimizations from My GPS Camera (OIS, HQ Edge/NR/Aberration, 4:3 sensor-native framing,
 * vendor HDR/AUTO extensions, AF/AE/AWB metering), enhanced with real-time ImageAnalysis
 * for Adobe Scan-style auto-detection and auto-capture.
 */
class ScannerCameraController(private val context: Context) {

    private var cameraProvider: ProcessCameraProvider? = null
    private var camera: Camera? = null
    private var imageCapture: ImageCapture? = null
    private var imageAnalysis: ImageAnalysis? = null
    private var extensionsManager: ExtensionsManager? = null

    private var ioExecutor: ExecutorService? = null
    private var analysisExecutor: ExecutorService? = null

    var currentFlashMode: Int = ImageCapture.FLASH_MODE_OFF
        private set
    var isTorchOn: Boolean = false
        private set
    var currentExposureFraction: Float = 0.5f
        private set

    private var lastAutoFocusAtMs: Long = 0L
    private var focusGeneration: Long = 0L
    private var aeLockedByTap: Boolean = false

    @Volatile
    private var analysisPaused: Boolean = false

    private var lastAnalysisTimestampMs: Long = 0L

    companion object {
        private const val ANALYSIS_INTERVAL_MS = 100L
        private const val AE_LOCK_SETTLE_WINDOW_MS = 4000L
    }

    private fun ensureIoExecutor(): ExecutorService {
        val current = ioExecutor
        if (current != null && !current.isShutdown) return current
        return Executors.newFixedThreadPool(2) { r ->
            Thread(r, "FSuiteCamIO").apply { priority = Thread.NORM_PRIORITY + 1 }
        }.also { ioExecutor = it }
    }

    private fun ensureAnalysisExecutor(): ExecutorService {
        val current = analysisExecutor
        if (current != null && !current.isShutdown) return current
        return Executors.newSingleThreadExecutor { r ->
            Thread(r, "FSuiteDocDetect").apply { priority = Thread.NORM_PRIORITY }
        }.also { analysisExecutor = it }
    }

    fun setAnalysisPaused(paused: Boolean) {
        analysisPaused = paused
    }

    fun release() {
        clearAeLock()
        try {
            cameraProvider?.unbindAll()
        } catch (_: Exception) {
        }
        camera = null
        imageCapture = null
        imageAnalysis = null
        try {
            ioExecutor?.shutdownNow()
        } catch (_: Exception) {
        }
        ioExecutor = null
        try {
            analysisExecutor?.shutdownNow()
        } catch (_: Exception) {
        }
        analysisExecutor = null
    }

    fun bindScanner(
        lifecycleOwner: LifecycleOwner,
        previewView: PreviewView,
        quality: CameraQuality = CameraQuality.HIGH,
        hdrBoostEnabled: Boolean = true,
        oisEnabled: Boolean = true,
        onQuadDetected: (DocQuad?) -> Unit = {},
        onFrameAnalyzed: (FrameAnalysisResult) -> Unit = {},
        onZoomBoundsReady: (minZoom: Float, maxZoom: Float, currentZoom: Float) -> Unit = { _, _, _ -> },
        onHardwareReady: (ScannerHardwareInfo) -> Unit = {},
        onError: (String) -> Unit = {}
    ) {
        val providerFuture = ProcessCameraProvider.getInstance(context)
        providerFuture.addListener({
            try {
                val provider = providerFuture.get()
                cameraProvider = provider
                val extFuture = ExtensionsManager.getInstanceAsync(context, provider)
                extFuture.addListener({
                    val ext = try {
                        extFuture.get()
                    } catch (_: Exception) {
                        null
                    }
                    extensionsManager = ext
                    performBind(
                        provider = provider,
                        extManager = ext,
                        lifecycleOwner = lifecycleOwner,
                        previewView = previewView,
                        quality = quality,
                        hdrBoostEnabled = hdrBoostEnabled,
                        oisEnabled = oisEnabled,
                        onQuadDetected = onQuadDetected,
                        onFrameAnalyzed = onFrameAnalyzed,
                        onZoomBoundsReady = onZoomBoundsReady,
                        onHardwareReady = onHardwareReady,
                        onError = onError
                    )
                }, ContextCompat.getMainExecutor(context))
            } catch (e: Exception) {
                Log.e("ScannerCamera", "Failed to get camera provider", e)
                onError("Unable to open camera on this device.")
            }
        }, ContextCompat.getMainExecutor(context))
    }

    @OptIn(ExperimentalCamera2Interop::class)
    private fun extractCharacteristicsSafely(camInfo: CameraInfo?): CameraCharacteristics? {
        if (camInfo == null) return null
        return try {
            Camera2CameraInfo.extractCameraCharacteristics(camInfo)
        } catch (_: Exception) {
            null
        }
    }

    @OptIn(ExperimentalCamera2Interop::class)
    private fun supportsOis(chars: CameraCharacteristics?): Boolean {
        val modes = chars?.get(CameraCharacteristics.LENS_INFO_AVAILABLE_OPTICAL_STABILIZATION)
            ?: return false
        return modes.contains(CameraMetadata.LENS_OPTICAL_STABILIZATION_MODE_ON)
    }

    @OptIn(ExperimentalCamera2Interop::class)
    private fun disableEisIfSupported(
        ext: Camera2Interop.Extender<*>,
        chars: CameraCharacteristics?
    ) {
        val videoStabModes = chars?.get(CameraCharacteristics.CONTROL_AVAILABLE_VIDEO_STABILIZATION_MODES)
        if (videoStabModes != null &&
            videoStabModes.contains(CameraMetadata.CONTROL_VIDEO_STABILIZATION_MODE_OFF)
        ) {
            ext.setCaptureRequestOption(
                CaptureRequest.CONTROL_VIDEO_STABILIZATION_MODE,
                CameraMetadata.CONTROL_VIDEO_STABILIZATION_MODE_OFF
            )
        }
    }

    @OptIn(ExperimentalCamera2Interop::class)
    private fun applyPreviewTuning(
        builder: Preview.Builder,
        chars: CameraCharacteristics?,
        oisEnabled: Boolean
    ) {
        try {
            val ext = Camera2Interop.Extender(builder)
            // Keep 4:3 FOV completely uncropped by disabling EIS on preview
            disableEisIfSupported(ext, chars)
            if (oisEnabled && supportsOis(chars)) {
                ext.setCaptureRequestOption(
                    CaptureRequest.LENS_OPTICAL_STABILIZATION_MODE,
                    CameraMetadata.LENS_OPTICAL_STABILIZATION_MODE_ON
                )
            }
        } catch (_: Exception) {
        }
    }

    @OptIn(ExperimentalCamera2Interop::class)
    private fun applyImageCaptureTuning(
        builder: ImageCapture.Builder,
        chars: CameraCharacteristics?,
        quality: CameraQuality,
        oisEnabled: Boolean
    ) {
        try {
            val ext = Camera2Interop.Extender(builder)
            disableEisIfSupported(ext, chars)
            if (oisEnabled && supportsOis(chars)) {
                ext.setCaptureRequestOption(
                    CaptureRequest.LENS_OPTICAL_STABILIZATION_MODE,
                    CameraMetadata.LENS_OPTICAL_STABILIZATION_MODE_ON
                )
            }
            val preferHq = quality == CameraQuality.HIGH
            val edgeModes = chars?.get(CameraCharacteristics.EDGE_AVAILABLE_EDGE_MODES)
            if (edgeModes != null) {
                val desiredEdge = when {
                    preferHq && edgeModes.contains(CameraMetadata.EDGE_MODE_HIGH_QUALITY) ->
                        CameraMetadata.EDGE_MODE_HIGH_QUALITY
                    edgeModes.contains(CameraMetadata.EDGE_MODE_FAST) ->
                        CameraMetadata.EDGE_MODE_FAST
                    else -> null
                }
                desiredEdge?.let { ext.setCaptureRequestOption(CaptureRequest.EDGE_MODE, it) }
            }

            val nrModes = chars?.get(CameraCharacteristics.NOISE_REDUCTION_AVAILABLE_NOISE_REDUCTION_MODES)
            if (nrModes != null) {
                val desiredNr = when {
                    preferHq && nrModes.contains(CameraMetadata.NOISE_REDUCTION_MODE_HIGH_QUALITY) ->
                        CameraMetadata.NOISE_REDUCTION_MODE_HIGH_QUALITY
                    nrModes.contains(CameraMetadata.NOISE_REDUCTION_MODE_FAST) ->
                        CameraMetadata.NOISE_REDUCTION_MODE_FAST
                    else -> null
                }
                desiredNr?.let { ext.setCaptureRequestOption(CaptureRequest.NOISE_REDUCTION_MODE, it) }
            }

            if (preferHq) {
                val abModes = chars?.get(CameraCharacteristics.COLOR_CORRECTION_AVAILABLE_ABERRATION_MODES)
                if (abModes != null &&
                    abModes.contains(CameraMetadata.COLOR_CORRECTION_ABERRATION_MODE_HIGH_QUALITY)
                ) {
                    ext.setCaptureRequestOption(
                        CaptureRequest.COLOR_CORRECTION_ABERRATION_MODE,
                        CameraMetadata.COLOR_CORRECTION_ABERRATION_MODE_HIGH_QUALITY
                    )
                }
            }
        } catch (_: Exception) {
        }
    }

    private fun performBind(
        provider: ProcessCameraProvider,
        extManager: ExtensionsManager?,
        lifecycleOwner: LifecycleOwner,
        previewView: PreviewView,
        quality: CameraQuality,
        hdrBoostEnabled: Boolean,
        oisEnabled: Boolean,
        onQuadDetected: (DocQuad?) -> Unit,
        onFrameAnalyzed: (FrameAnalysisResult) -> Unit,
        onZoomBoundsReady: (Float, Float, Float) -> Unit,
        onHardwareReady: (ScannerHardwareInfo) -> Unit,
        onError: (String) -> Unit
    ) {
        try {
            val ratioStrategy = AspectRatioStrategy.RATIO_4_3_FALLBACK_AUTO_STRATEGY
            val previewSelector = ResolutionSelector.Builder()
                .setAspectRatioStrategy(ratioStrategy)
                .build()
            val highResCaptureSelector = ResolutionSelector.Builder()
                .setAspectRatioStrategy(ratioStrategy)
                .setResolutionStrategy(ResolutionStrategy.HIGHEST_AVAILABLE_STRATEGY)
                .setAllowedResolutionMode(
                    ResolutionSelector.PREFER_HIGHER_RESOLUTION_OVER_CAPTURE_RATE
                )
                .build()
            val standardCaptureSelector = ResolutionSelector.Builder()
                .setAspectRatioStrategy(ratioStrategy)
                .setResolutionStrategy(ResolutionStrategy.HIGHEST_AVAILABLE_STRATEGY)
                .build()

            val baseSelector = CameraSelector.Builder()
                .requireLensFacing(CameraSelector.LENS_FACING_BACK)
                .build()

            provider.unbindAll()

            val selectedCamInfo = try {
                baseSelector.filter(provider.availableCameraInfos).firstOrNull()
            } catch (_: Exception) {
                null
            }
            val chars = extractCharacteristicsSafely(selectedCamInfo)
            val oisSupported = supportsOis(chars)
            val zslSupported = try {
                selectedCamInfo?.isZslSupported == true
            } catch (_: Exception) {
                false
            }
            val hdrExtensionMode = extManager?.let { mgr ->
                listOf(ExtensionMode.HDR, ExtensionMode.AUTO).firstOrNull { m ->
                    try {
                        mgr.isExtensionAvailable(baseSelector, m)
                    } catch (_: Exception) {
                        false
                    }
                }
            }

            val displayRotation = previewView.display?.rotation ?: Surface.ROTATION_0
            val ioExec = ensureIoExecutor()
            val analysisExec = ensureAnalysisExecutor()
            val mainExec = ContextCompat.getMainExecutor(context)

            // Warm up FairScan DeepLabV3+ LiteRT neural segmentation model off the main thread
            if (!FairScanSegmenter.isReady) {
                analysisExec.execute { FairScanSegmenter.initialize(context) }
            }

            val analysis = ImageAnalysis.Builder()
                .setResolutionSelector(previewSelector)
                .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                .setOutputImageFormat(ImageAnalysis.OUTPUT_IMAGE_FORMAT_YUV_420_888)
                .setTargetRotation(displayRotation)
                .build().also { ia ->
                    ia.setAnalyzer(analysisExec) { imageProxy ->
                        try {
                            val now = SystemClock.elapsedRealtime()
                            // ~11 FPS throttled analysis keeps CPU/battery cool and CameraX pipeline non-blocking
                            if (!analysisPaused && now - lastAnalysisTimestampMs >= ANALYSIS_INTERVAL_MS) {
                                lastAnalysisTimestampMs = now
                                val analysisResult = DocumentEdgeDetector.analyzeImageProxy(imageProxy)
                                mainExec.execute {
                                    if (!analysisPaused) {
                                        onFrameAnalyzed(analysisResult)
                                        onQuadDetected(analysisResult.quad)
                                    }
                                }
                            }
                        } catch (_: Exception) {
                        } finally {
                            imageProxy.close()
                        }
                    }
                }
            imageAnalysis = analysis

            val captureMode = when (quality) {
                CameraQuality.HIGH -> ImageCapture.CAPTURE_MODE_MAXIMIZE_QUALITY
                CameraQuality.BALANCED -> if (zslSupported) {
                    ImageCapture.CAPTURE_MODE_ZERO_SHUTTER_LAG
                } else {
                    ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY
                }
                CameraQuality.FAST -> ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY
            }

            var modeLabel = when (captureMode) {
                ImageCapture.CAPTURE_MODE_ZERO_SHUTTER_LAG -> "ZSL"
                ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY -> "FAST"
                else -> "HQ ISP"
            }

            val preview = Preview.Builder()
                .setResolutionSelector(previewSelector)
                .setTargetRotation(displayRotation)
                .also { applyPreviewTuning(it, chars, oisEnabled) }
                .build()
                .also { it.surfaceProvider = previewView.surfaceProvider }

            val effectiveCaptureFlashMode = if (currentFlashMode == ImageCapture.FLASH_MODE_ON) {
                ImageCapture.FLASH_MODE_OFF
            } else {
                currentFlashMode
            }

            val capture = ImageCapture.Builder()
                .setIoExecutor(ioExec)
                .setResolutionSelector(highResCaptureSelector)
                .setCaptureMode(captureMode)
                .setJpegQuality(quality.jpegQuality)
                .setTargetRotation(displayRotation)
                .setFlashMode(effectiveCaptureFlashMode)
                .also { applyImageCaptureTuning(it, chars, quality, oisEnabled) }
                .build()

            val boundCamera = try {
                // Attempt vendor HDR extension with live analysis if available and requested
                val useExt = hdrBoostEnabled &&
                    quality == CameraQuality.HIGH &&
                    currentFlashMode != ImageCapture.FLASH_MODE_ON &&
                    extManager != null &&
                    hdrExtensionMode != null
                if (useExt && extManager != null && hdrExtensionMode != null) {
                    try {
                        val extSelector = extManager.getExtensionEnabledCameraSelector(baseSelector, hdrExtensionMode)
                        val extPreview = Preview.Builder()
                            .setResolutionSelector(previewSelector)
                            .setTargetRotation(displayRotation)
                            .build()
                            .also { it.surfaceProvider = previewView.surfaceProvider }
                        val extCapture = ImageCapture.Builder()
                            .setIoExecutor(ioExec)
                            .setResolutionSelector(standardCaptureSelector)
                            .setCaptureMode(captureMode)
                            .setJpegQuality(quality.jpegQuality)
                            .setTargetRotation(displayRotation)
                            .setFlashMode(effectiveCaptureFlashMode)
                            .build()
                        val bound = provider.bindToLifecycle(lifecycleOwner, extSelector, extPreview, extCapture, analysis)
                        imageCapture = extCapture
                        modeLabel = if (hdrExtensionMode == ExtensionMode.HDR) "HDR" else "AUTO"
                        bound
                    } catch (_: Exception) {
                        provider.unbindAll()
                        imageCapture = capture
                        provider.bindToLifecycle(lifecycleOwner, baseSelector, preview, capture, analysis)
                    }
                } else {
                    imageCapture = capture
                    provider.bindToLifecycle(lifecycleOwner, baseSelector, preview, capture, analysis)
                }
            } catch (_: Exception) {
                provider.unbindAll()
                val fallbackPreview = Preview.Builder()
                    .setResolutionSelector(previewSelector)
                    .setTargetRotation(displayRotation)
                    .build()
                    .also { it.surfaceProvider = previewView.surfaceProvider }
                val fallbackCapture = ImageCapture.Builder()
                    .setIoExecutor(ioExec)
                    .setResolutionSelector(standardCaptureSelector)
                    .setCaptureMode(ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY)
                    .setJpegQuality(quality.jpegQuality)
                    .setTargetRotation(displayRotation)
                    .setFlashMode(effectiveCaptureFlashMode)
                    .build()
                imageCapture = fallbackCapture
                modeLabel = "STD"
                provider.bindToLifecycle(lifecycleOwner, baseSelector, fallbackPreview, fallbackCapture, analysis)
            }

            camera = boundCamera
            aeLockedByTap = false
            currentExposureFraction = computeNeutralExposureFraction(boundCamera)
            if (isTorchOn && boundCamera.cameraInfo.hasFlashUnit()) {
                try {
                    boundCamera.cameraControl.enableTorch(true)
                } catch (_: Exception) {
                }
            }

            val zoomState = boundCamera.cameraInfo.zoomState.value
            val minZ = zoomState?.minZoomRatio ?: 1f
            val maxZ = zoomState?.maxZoomRatio ?: 4f
            val initialZoom = 1.0f.coerceIn(minZ, maxZ)
            boundCamera.cameraControl.setZoomRatio(initialZoom)
            onZoomBoundsReady(minZ, maxZ, initialZoom)

            onHardwareReady(
                ScannerHardwareInfo(
                    supportsOis = oisSupported,
                    supportsZsl = zslSupported,
                    supportsHdrExtension = hdrExtensionMode != null,
                    modeLabel = modeLabel
                )
            )

            previewView.post { triggerCenterFocus(previewView, force = true) }
        } catch (e: Exception) {
            Log.e("ScannerCamera", "Bind failed", e)
            onError("Unable to start scanner camera.")
        }
    }

    fun toggleFlash(): Int {
        focusGeneration++
        clearAeLock()
        currentFlashMode = when (currentFlashMode) {
            ImageCapture.FLASH_MODE_OFF -> ImageCapture.FLASH_MODE_AUTO
            ImageCapture.FLASH_MODE_AUTO -> ImageCapture.FLASH_MODE_ON
            else -> ImageCapture.FLASH_MODE_OFF
        }
        val cam = camera
        val hasFlash = cam?.cameraInfo?.hasFlashUnit() == true
        when (currentFlashMode) {
            ImageCapture.FLASH_MODE_ON -> {
                // Continuous soft light while framing prevents harsh blinding flash bursts on paper
                isTorchOn = true
                if (hasFlash) {
                    try { cam?.cameraControl?.enableTorch(true) } catch (_: Exception) {}
                }
                imageCapture?.flashMode = ImageCapture.FLASH_MODE_OFF
            }
            ImageCapture.FLASH_MODE_AUTO -> {
                isTorchOn = false
                if (hasFlash) {
                    try { cam?.cameraControl?.enableTorch(false) } catch (_: Exception) {}
                }
                imageCapture?.flashMode = ImageCapture.FLASH_MODE_AUTO
            }
            else -> {
                isTorchOn = false
                if (hasFlash) {
                    try { cam?.cameraControl?.enableTorch(false) } catch (_: Exception) {}
                }
                imageCapture?.flashMode = ImageCapture.FLASH_MODE_OFF
            }
        }
        return currentFlashMode
    }

    fun toggleTorch(): Boolean {
        val cam = camera ?: return false
        if (!cam.cameraInfo.hasFlashUnit()) return false
        isTorchOn = !isTorchOn
        cam.cameraControl.enableTorch(isTorchOn)
        return isTorchOn
    }

    fun setZoomRatio(ratio: Float): Float {
        val cam = camera ?: return 1f
        val state = cam.cameraInfo.zoomState.value ?: return 1f
        val clamped = ratio.coerceIn(state.minZoomRatio, state.maxZoomRatio)
        cam.cameraControl.setZoomRatio(clamped)
        return clamped
    }

    fun adjustExposureByFraction(fraction: Float): Float {
        val clamped = fraction.coerceIn(0f, 1f)
        currentExposureFraction = clamped
        val cam = camera ?: return 0f
        val expState = cam.cameraInfo.exposureState
        if (!expState.isExposureCompensationSupported) return 0f
        val range = expState.exposureCompensationRange
        val span = range.upper - range.lower
        if (span <= 0) return 0f
        val idx = (range.lower + clamped * span).roundToInt().coerceIn(range.lower, range.upper)
        cam.cameraControl.setExposureCompensationIndex(idx)
        return idx * expState.exposureCompensationStep.toFloat()
    }

    private fun computeNeutralExposureFraction(cam: Camera): Float {
        val expState = cam.cameraInfo.exposureState
        val range = expState.exposureCompensationRange
        val span = range.upper - range.lower
        if (span <= 0) return 0.5f
        return ((-range.lower).toFloat() / span.toFloat()).coerceIn(0f, 1f)
    }

    @OptIn(ExperimentalCamera2Interop::class)
    private fun setAeLock(locked: Boolean) {
        val cam = camera ?: return
        if (aeLockedByTap == locked) return
        try {
            val opts = CaptureRequestOptions.Builder()
                .setCaptureRequestOption(CaptureRequest.CONTROL_AE_LOCK, locked)
                .build()
            Camera2CameraControl.from(cam.cameraControl).setCaptureRequestOptions(opts)
            aeLockedByTap = locked
        } catch (_: Exception) {
        }
    }

    @OptIn(ExperimentalCamera2Interop::class)
    fun clearAeLock() {
        val cam = camera ?: run {
            aeLockedByTap = false
            return
        }
        if (!aeLockedByTap) return
        try {
            Camera2CameraControl.from(cam.cameraControl).clearCaptureRequestOptions()
        } catch (_: Exception) {
        } finally {
            aeLockedByTap = false
        }
    }

    fun triggerCenterFocus(previewView: PreviewView, force: Boolean = false) {
        val cam = camera ?: return
        val w = previewView.width
        val h = previewView.height
        if (w <= 0 || h <= 0) return
        val now = SystemClock.elapsedRealtime()
        if (!force && now - lastAutoFocusAtMs < 2000L) return
        lastAutoFocusAtMs = now
        focusGeneration++
        clearAeLock()
        try {
            val point = previewView.meteringPointFactory.createPoint(w * 0.5f, h * 0.5f, 0.22f)
            val action = FocusMeteringAction.Builder(
                point,
                FocusMeteringAction.FLAG_AF or FocusMeteringAction.FLAG_AE or FocusMeteringAction.FLAG_AWB
            ).setAutoCancelDuration(2500, TimeUnit.MILLISECONDS).build()
            cam.cameraControl.startFocusAndMetering(action)
        } catch (_: Exception) {
        }
    }

    fun tapToFocus(
        previewView: PreviewView,
        localX: Float,
        localY: Float,
        lockAeOnSettle: Boolean = false,
        onResult: (Boolean) -> Unit = {}
    ) {
        val cam = camera ?: return
        val w = previewView.width.toFloat().coerceAtLeast(1f)
        val h = previewView.height.toFloat().coerceAtLeast(1f)
        val clampedX = localX.coerceIn(0f, w)
        val clampedY = localY.coerceIn(0f, h)
        lastAutoFocusAtMs = SystemClock.elapsedRealtime()
        val gen = ++focusGeneration
        clearAeLock()
        try {
            val afPoint = previewView.meteringPointFactory.createPoint(clampedX, clampedY, 0.13f)
            val aePoint = previewView.meteringPointFactory.createPoint(clampedX, clampedY, 0.22f)
            val action = FocusMeteringAction.Builder(afPoint, FocusMeteringAction.FLAG_AF)
                .addPoint(aePoint, FocusMeteringAction.FLAG_AE or FocusMeteringAction.FLAG_AWB)
                .setAutoCancelDuration(AE_LOCK_SETTLE_WINDOW_MS, TimeUnit.MILLISECONDS)
                .build()
            val future = cam.cameraControl.startFocusAndMetering(action)
            future.addListener({
                if (gen != focusGeneration) return@addListener
                val focused = try {
                    future.get().isFocusSuccessful
                } catch (_: Exception) {
                    false
                }
                if (focused && lockAeOnSettle) {
                    setAeLock(true)
                    previewView.postDelayed({
                        if (gen == focusGeneration) {
                            clearAeLock()
                        }
                    }, AE_LOCK_SETTLE_WINDOW_MS)
                }
                onResult(focused)
            }, ContextCompat.getMainExecutor(context))
        } catch (_: Exception) {
            onResult(false)
        }
    }

    fun capturePage(
        onCaptureStarted: () -> Unit = {},
        onCaptured: (CapturedScanFrame) -> Unit,
        onError: (String) -> Unit
    ) {
        val capture = imageCapture
        if (capture == null) {
            onError("Camera is still initializing.")
            return
        }
        val mainExec = ContextCompat.getMainExecutor(context)
        capture.takePicture(
            ensureIoExecutor(),
            object : ImageCapture.OnImageCapturedCallback() {
                override fun onCaptureStarted() {
                    mainExec.execute { onCaptureStarted() }
                }

                override fun onCaptureSuccess(image: ImageProxy) {
                    try {
                        val buffer = image.planes[0].buffer
                        buffer.rewind()
                        val bytes = ByteArray(buffer.remaining())
                        buffer.get(bytes)
                        val rot = image.imageInfo.rotationDegrees
                        image.close()
                        mainExec.execute {
                            clearAeLock()
                            onCaptured(CapturedScanFrame(bytes, rot))
                        }
                    } catch (e: Exception) {
                        try { image.close() } catch (_: Exception) {}
                        mainExec.execute {
                            clearAeLock()
                            onError("Failed to read scanned image.")
                        }
                    }
                }

                override fun onError(exception: ImageCaptureException) {
                    Log.e("ScannerCamera", "Capture failed", exception)
                    mainExec.execute {
                        clearAeLock()
                        onError(exception.message ?: "Scan capture failed.")
                    }
                }
            }
        )
    }
}
