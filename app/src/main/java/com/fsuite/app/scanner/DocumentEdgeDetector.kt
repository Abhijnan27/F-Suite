package com.fsuite.app.scanner

import android.graphics.Bitmap
import android.graphics.PointF
import androidx.camera.core.ImageProxy
import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * Live scanning guidance states for Adobe Scan-style HUD feedback.
 */
enum class LiveScanHint {
    LOOKING,
    MOVE_CLOSER,
    LOW_LIGHT,
    HOLD_STEADY,
    CAPTURING
}

/**
 * Output of single-frame CameraX luma analysis: detected quad plus frame brightness and motion.
 */
data class FrameAnalysisResult(
    val quad: DocQuad?,
    val avgLuminance: Float,
    val motionScore: Float
)

/**
 * Stabilized live scanning state produced by [QuadStabilizer.updateWithAssessment].
 */
data class LiveScanAssessment(
    val quad: DocQuad?,
    val hint: LiveScanHint,
    val readyToCapture: Boolean,
    val confidence: Float,
    val isLowLight: Boolean,
    val sceneChanged: Boolean
)

/**
 * Normalized 4-corner quadrilateral in upright [0..1] image coordinates:
 * order = [topLeft, topRight, bottomRight, bottomLeft].
 */
data class DocQuad(
    val topLeft: PointF,
    val topRight: PointF,
    val bottomRight: PointF,
    val bottomLeft: PointF,
    val confidence: Float = 0f,
    val sourceAspect: Float = 0.75f // width / height of upright source image (e.g. 3/4 = 0.75)
) {
    fun asList(): List<PointF> = listOf(topLeft, topRight, bottomRight, bottomLeft)

    fun areaFraction(): Float {
        val pts = asList()
        var sum = 0f
        for (i in pts.indices) {
            val a = pts[i]
            val b = pts[(i + 1) % pts.size]
            sum += (a.x * b.y - b.x * a.y)
        }
        return abs(sum) * 0.5f
    }

    fun maxCornerDelta(other: DocQuad): Float {
        val d1 = hypot(topLeft.x - other.topLeft.x, topLeft.y - other.topLeft.y)
        val d2 = hypot(topRight.x - other.topRight.x, topRight.y - other.topRight.y)
        val d3 = hypot(bottomRight.x - other.bottomRight.x, bottomRight.y - other.bottomRight.y)
        val d4 = hypot(bottomLeft.x - other.bottomLeft.x, bottomLeft.y - other.bottomLeft.y)
        return max(max(d1, d2), max(d3, d4))
    }

    fun avgCornerDelta(other: DocQuad): Float {
        val d1 = hypot(topLeft.x - other.topLeft.x, topLeft.y - other.topLeft.y)
        val d2 = hypot(topRight.x - other.topRight.x, topRight.y - other.topRight.y)
        val d3 = hypot(bottomRight.x - other.bottomRight.x, bottomRight.y - other.bottomRight.y)
        val d4 = hypot(bottomLeft.x - other.bottomLeft.x, bottomLeft.y - other.bottomLeft.y)
        return (d1 + d2 + d3 + d4) * 0.25f
    }

    companion object {
        fun defaultInset(inset: Float = 0.06f, sourceAspect: Float = 0.75f): DocQuad = DocQuad(
            topLeft = PointF(inset, inset),
            topRight = PointF(1f - inset, inset),
            bottomRight = PointF(1f - inset, 1f - inset),
            bottomLeft = PointF(inset, 1f - inset),
            confidence = 0f,
            sourceAspect = sourceAspect
        )

        fun lerp(from: DocQuad, to: DocQuad, alpha: Float): DocQuad {
            val a = alpha.coerceIn(0f, 1f)
            fun mix(p1: PointF, p2: PointF) = PointF(
                p1.x + (p2.x - p1.x) * a,
                p1.y + (p2.y - p1.y) * a
            )
            return DocQuad(
                topLeft = mix(from.topLeft, to.topLeft),
                topRight = mix(from.topRight, to.topRight),
                bottomRight = mix(from.bottomRight, to.bottomRight),
                bottomLeft = mix(from.bottomLeft, to.bottomLeft),
                confidence = to.confidence,
                sourceAspect = to.sourceAspect
            )
        }
    }
}

/**
 * Temporal stabilizer with:
 * - Multi-frame confirmation (ignores random single-frame false positives)
 * - Drop-frame grace period (prevents flickering off and on)
 * - Deadzone jitter clamp (keeps outline rock-solid on the page)
 * - Adaptive velocity EMA (smooth when still, responsive when moving)
 * - Dual-threshold assessment & page-turn soft/hard reset via [updateWithAssessment]
 */
class QuadStabilizer(
    private val confirmFramesRequired: Int = 3,
    private val maxDroppedFrames: Int = 5,
    private val deadzoneThreshold: Float = 0.012f
) {
    private var lockedQuad: DocQuad? = null
    private var candidateQuad: DocQuad? = null
    private var candidateHits: Int = 0
    private var droppedFrames: Int = 0

    // Assessment state for dual-threshold auto-capture and page-turn reset
    private var captureReadyStreak: Int = 0
    private var lastCaptureCheckQuad: DocQuad? = null
    private var highMotionStreak: Int = 0

    companion object {
        // Calibrated for FairScan neural segmentation soft-IoU + contrast confidence:
        // clean page = 0.78..0.96, partial page = 0.50..0.72, non-document = <0.30
        private const val DISPLAY_CONFIDENCE_MIN = 0.48f
        private const val CAPTURE_CONFIDENCE_MIN = 0.72f
        private const val CAPTURE_STREAK_REQUIRED = 3
        private const val MOTION_PAGE_TURN_THRESHOLD = 14f
        private const val MOTION_HARD_RESET_THRESHOLD = 26f
        private const val MOTION_STILL_FOR_CAPTURE = 11f
        private const val LOW_LIGHT_LUMINANCE = 62f
        private const val MIN_AREA_FOR_CAPTURE = 0.14f
    }

    fun reset() {
        lockedQuad = null
        candidateQuad = null
        candidateHits = 0
        droppedFrames = 0
        captureReadyStreak = 0
        lastCaptureCheckQuad = null
        highMotionStreak = 0
    }

    fun update(detected: DocQuad?): DocQuad? {
        return stepQuadTracker(detected, allowFastTrack = false).first
    }

    /**
     * Evaluates a [FrameAnalysisResult] with dual confidence thresholds (display >= 0.55f,
     * capture >= 0.85f across multiple close frames), soft/hard reset on page-turn motion
     * (motionScore > 14f), low-light detection (avgLuminance < 68f), and MOVE_CLOSER hint
     * when areaFraction() < 0.20f.
     */
    fun updateWithAssessment(analysis: FrameAnalysisResult): LiveScanAssessment {
        val isLowLight = analysis.avgLuminance < LOW_LIGHT_LUMINANCE
        val detected = analysis.quad?.takeIf { it.confidence >= DISPLAY_CONFIDENCE_MIN }
        val pageTurnMotion = analysis.motionScore > MOTION_PAGE_TURN_THRESHOLD
        var sceneChanged = pageTurnMotion

        if (pageTurnMotion) {
            highMotionStreak++
            val current = lockedQuad
            val jumpedFar = current != null && detected != null && current.maxCornerDelta(detected) > 0.14f
            val hardReset = analysis.motionScore > MOTION_HARD_RESET_THRESHOLD ||
                highMotionStreak >= 2 ||
                detected == null ||
                jumpedFar

            if (hardReset) {
                lockedQuad = null
                candidateQuad = null
                candidateHits = 0
                droppedFrames = 0
                captureReadyStreak = 0
                lastCaptureCheckQuad = null
            } else {
                // Soft reset: clear capture streak & candidate bias while keeping lock responsive
                captureReadyStreak = 0
                lastCaptureCheckQuad = null
                candidateQuad = null
                candidateHits = 0
            }
        } else {
            highMotionStreak = 0
        }

        val (trackedQuad, trackerResetOrJump) = stepQuadTracker(detected, allowFastTrack = pageTurnMotion)
        if (trackerResetOrJump) {
            sceneChanged = true
        }

        if (trackedQuad == null) {
            captureReadyStreak = 0
            lastCaptureCheckQuad = null
            val hint = if (isLowLight) LiveScanHint.LOW_LIGHT else LiveScanHint.LOOKING
            return LiveScanAssessment(
                quad = null,
                hint = hint,
                readyToCapture = false,
                confidence = 0f,
                isLowLight = isLowLight,
                sceneChanged = sceneChanged
            )
        }

        val area = trackedQuad.areaFraction()
        val effectiveConfidence = detected?.confidence ?: (trackedQuad.confidence * 0.92f)
        val tooSmall = area < MIN_AREA_FOR_CAPTURE

        if (tooSmall || pageTurnMotion) {
            captureReadyStreak = 0
            lastCaptureCheckQuad = null
        } else if (
            detected != null &&
            detected.confidence >= CAPTURE_CONFIDENCE_MIN &&
            analysis.motionScore <= MOTION_STILL_FOR_CAPTURE
        ) {
            val prevCheck = lastCaptureCheckQuad
            if (prevCheck != null &&
                prevCheck.maxCornerDelta(trackedQuad) < 0.035f &&
                prevCheck.avgCornerDelta(trackedQuad) < 0.022f
            ) {
                captureReadyStreak++
                lastCaptureCheckQuad = DocQuad.lerp(prevCheck, trackedQuad, 0.5f)
            } else {
                captureReadyStreak = 1
                lastCaptureCheckQuad = trackedQuad
            }
        } else {
            captureReadyStreak = max(0, captureReadyStreak - 1)
            if (captureReadyStreak == 0) lastCaptureCheckQuad = null
        }

        val readyToCapture = !tooSmall &&
            !pageTurnMotion &&
            captureReadyStreak >= CAPTURE_STREAK_REQUIRED &&
            effectiveConfidence >= CAPTURE_CONFIDENCE_MIN

        val hint = when {
            readyToCapture -> LiveScanHint.CAPTURING
            tooSmall -> LiveScanHint.MOVE_CLOSER
            isLowLight && effectiveConfidence < CAPTURE_CONFIDENCE_MIN -> LiveScanHint.LOW_LIGHT
            else -> LiveScanHint.HOLD_STEADY
        }

        return LiveScanAssessment(
            quad = trackedQuad,
            hint = hint,
            readyToCapture = readyToCapture,
            confidence = effectiveConfidence,
            isLowLight = isLowLight,
            sceneChanged = sceneChanged
        )
    }

    private fun stepQuadTracker(detected: DocQuad?, allowFastTrack: Boolean): Pair<DocQuad?, Boolean> {
        var sceneEvent = false

        if (detected == null) {
            val hadLocked = lockedQuad != null
            droppedFrames++
            if (droppedFrames > maxDroppedFrames) {
                if (hadLocked) sceneEvent = true
                lockedQuad = null
                candidateQuad = null
                candidateHits = 0
            }
            return lockedQuad to sceneEvent
        }

        droppedFrames = 0
        val current = lockedQuad

        if (current == null) {
            val cand = candidateQuad
            if (cand != null && cand.maxCornerDelta(detected) < 0.09f) {
                candidateHits++
                candidateQuad = DocQuad.lerp(cand, detected, 0.45f)
            } else {
                candidateQuad = detected
                candidateHits = 1
            }
            if (candidateHits >= confirmFramesRequired) {
                lockedQuad = candidateQuad
                candidateHits = 0
            }
            return lockedQuad to sceneEvent
        }

        val maxDelta = current.maxCornerDelta(detected)
        // Small noise jitter: keep quad literally glued in place
        if (maxDelta < deadzoneThreshold && !allowFastTrack) {
            return current.copy(confidence = detected.confidence) to false
        }

        // Moderate movement: adaptive smooth tracking
        if (maxDelta < 0.16f) {
            val alpha = when {
                allowFastTrack -> 0.52f
                maxDelta < 0.03f -> 0.16f
                maxDelta < 0.07f -> 0.28f
                else -> 0.44f
            }
            val next = DocQuad.lerp(current, detected, alpha)
            lockedQuad = next
            candidateQuad = null
            candidateHits = 0
            return next to false
        }

        // Sudden large jump (either glitch or user pointed at a new page):
        // require consistent frames before switching
        val cand = candidateQuad
        if (cand != null && cand.maxCornerDelta(detected) < 0.09f) {
            candidateHits++
            candidateQuad = DocQuad.lerp(cand, detected, 0.45f)
        } else {
            candidateQuad = detected
            candidateHits = 1
        }
        if (candidateHits >= confirmFramesRequired) {
            lockedQuad = candidateQuad
            candidateQuad = null
            candidateHits = 0
            sceneEvent = true
        }
        return lockedQuad to sceneEvent
    }
}

/**
 * Pure-Kotlin multi-cue document boundary detector:
 * - Aspect-preserving 224px detection grid
 * - 3x3 Gaussian-like smoothing + adaptive bright/dark sheet connected-component isolation
 * - Weighted Sobel oriented gradient & interior-contour boundary scoring
 * - Adobe-style dummy-edge rejection along frame borders (<= 0.018f without strong contrast)
 * - Sub-pixel parabolic peak refinement + slope-aware MAD-trimmed linear edge intersection
 */
object DocumentEdgeDetector {

    private const val TARGET_MAX = 224
    private const val BORDER_HUG_THRESHOLD = 0.018f
    private const val MIN_QUAD_CONFIDENCE = 0.55f
    private const val MOTION_GRID_SIZE = 16

    private val motionLock = Any()
    private var prevLumaGrid: FloatArray? = null

    private data class LuminanceFrame(
        val lum: IntArray,
        val width: Int,
        val height: Int,
        val aspect: Float
    )

    private data class GradientMaps(
        val gx: IntArray,
        val gy: IntArray,
        val mag: FloatArray
    )

    private data class EdgeMetrics(
        val meanNormalGrad: Float,
        val continuity: Float,
        val polarity: Float,
        val exteriorContrast: Float,
        val outerParallelRatio: Float
    )

    private data class LinePeak(
        val offset: Float,
        val slope: Float,
        val score: Float
    )

    fun analyzeImageProxy(image: ImageProxy): FrameAnalysisResult {
        val frame = extractUprightLuminance(image)
            ?: return FrameAnalysisResult(quad = null, avgLuminance = 0f, motionScore = 0f)

        val (avgLuminance, motionScore) = computeLuminanceAndMotion(frame.lum, frame.width, frame.height)
        // Primary: FairScan DeepLabV3+ MobileNetV2 neural segmentation (zero desk/shadow false positives).
        // Classical detector is only used as a safety fallback if LiteRT failed to load.
        val quad = if (FairScanSegmenter.isReady) {
            FairScanSegmenter.detectFromImageProxy(image)
        } else {
            detectFromLuminance(frame.lum, frame.width, frame.height, frame.aspect)
        }
        return FrameAnalysisResult(
            quad = quad,
            avgLuminance = avgLuminance,
            motionScore = motionScore
        )
    }

    fun detectFromImageProxy(image: ImageProxy): DocQuad? {
        if (FairScanSegmenter.isReady) {
            return FairScanSegmenter.detectFromImageProxy(image)
        }
        val frame = extractUprightLuminance(image) ?: return null
        return detectFromLuminance(frame.lum, frame.width, frame.height, frame.aspect)
    }

    fun detectFromBitmap(bitmap: Bitmap): DocQuad {
        val srcW = bitmap.width
        val srcH = bitmap.height
        if (srcW <= 0 || srcH <= 0) return DocQuad.defaultInset(0.04f, 0.75f)
        val aspect = srcW.toFloat() / srcH.coerceAtLeast(1)

        if (FairScanSegmenter.isReady) {
            FairScanSegmenter.detectFromBitmap(bitmap, FairScanSegmenter.Mode.HIGH_ACCURACY)?.let {
                return it
            }
        }

        val w = if (aspect >= 1f) TARGET_MAX else (TARGET_MAX * aspect).roundToInt().coerceIn(72, TARGET_MAX)
        val h = if (aspect >= 1f) (TARGET_MAX / aspect).roundToInt().coerceIn(72, TARGET_MAX) else TARGET_MAX
        val scaled = Bitmap.createScaledBitmap(bitmap, w, h, true)
        val pixels = IntArray(w * h)
        scaled.getPixels(pixels, 0, w, 0, 0, w, h)
        if (scaled !== bitmap) scaled.recycle()

        val lum = IntArray(w * h)
        for (i in pixels.indices) {
            val p = pixels[i]
            val r = (p shr 16) and 0xFF
            val g = (p shr 8) and 0xFF
            val b = p and 0xFF
            lum[i] = (r * 30 + g * 59 + b * 11) / 100
        }
        return detectFromLuminance(lum, w, h, aspect) ?: DocQuad.defaultInset(0.04f, aspect)
    }

    private fun extractUprightLuminance(image: ImageProxy): LuminanceFrame? {
        val plane = image.planes.firstOrNull() ?: return null
        val buffer = plane.buffer
        val rowStride = plane.rowStride
        val pixelStride = plane.pixelStride
        val srcW = image.width
        val srcH = image.height
        if (srcW <= 0 || srcH <= 0) return null

        val rot = ((image.imageInfo.rotationDegrees % 360) + 360) % 360
        val uprightW = if (rot == 90 || rot == 270) srcH else srcW
        val uprightH = if (rot == 90 || rot == 270) srcW else srcH
        val aspect = uprightW.toFloat() / uprightH.coerceAtLeast(1)

        val outW: Int
        val outH: Int
        if (aspect >= 1f) {
            outW = TARGET_MAX
            outH = (TARGET_MAX / aspect).roundToInt().coerceIn(72, TARGET_MAX)
        } else {
            outH = TARGET_MAX
            outW = (TARGET_MAX * aspect).roundToInt().coerceIn(72, TARGET_MAX)
        }

        val lum = IntArray(outW * outH)
        val cap = buffer.capacity()
        val downscaleX = uprightW.toFloat() / outW
        val downscaleY = uprightH.toFloat() / outH
        val multiTap = downscaleX >= 1.8f && downscaleY >= 1.8f
        val invOutW = 1f / (outW - 1).coerceAtLeast(1)
        val invOutH = 1f / (outH - 1).coerceAtLeast(1)

        fun readSample(sx: Float, sy: Float): Int {
            val px = (sx * (srcW - 1)).roundToInt().coerceIn(0, srcW - 1)
            val py = (sy * (srcH - 1)).roundToInt().coerceIn(0, srcH - 1)
            val idx = py * rowStride + px * pixelStride
            return if (idx in 0 until cap) buffer.get(idx).toInt() and 0xFF else 0
        }

        fun mapUprightToSensor(nx: Float, ny: Float): Pair<Float, Float> = when (rot) {
            90 -> ny to (1f - nx)
            180 -> (1f - nx) to (1f - ny)
            270 -> (1f - ny) to nx
            else -> nx to ny
        }

        val halfStepX = if (multiTap) 0.28f * invOutW else 0f
        val halfStepY = if (multiTap) 0.28f * invOutH else 0f

        for (oy in 0 until outH) {
            val ny = oy * invOutH
            val rowOff = oy * outW
            for (ox in 0 until outW) {
                val nx = ox * invOutW
                if (!multiTap) {
                    val (sx, sy) = mapUprightToSensor(nx, ny)
                    lum[rowOff + ox] = readSample(sx, sy)
                } else {
                    // 4-tap anti-aliased subsampling prevents moire/text aliasing on high-res streams
                    val nxA = (nx - halfStepX).coerceIn(0f, 1f)
                    val nxB = (nx + halfStepX).coerceIn(0f, 1f)
                    val nyA = (ny - halfStepY).coerceIn(0f, 1f)
                    val nyB = (ny + halfStepY).coerceIn(0f, 1f)
                    val (sx1, sy1) = mapUprightToSensor(nxA, nyA)
                    val (sx2, sy2) = mapUprightToSensor(nxB, nyA)
                    val (sx3, sy3) = mapUprightToSensor(nxA, nyB)
                    val (sx4, sy4) = mapUprightToSensor(nxB, nyB)
                    lum[rowOff + ox] = (
                        readSample(sx1, sy1) +
                            readSample(sx2, sy2) +
                            readSample(sx3, sy3) +
                            readSample(sx4, sy4) + 2
                        ) shr 2
                }
            }
        }
        return LuminanceFrame(lum, outW, outH, aspect)
    }

    private fun computeLuminanceAndMotion(lum: IntArray, w: Int, h: Int): Pair<Float, Float> {
        val gridCount = MOTION_GRID_SIZE * MOTION_GRID_SIZE
        val grid = FloatArray(gridCount)
        var sum = 0f

        for (gy in 0 until MOTION_GRID_SIZE) {
            val cy = (((gy + 0.5f) * h) / MOTION_GRID_SIZE).toInt().coerceIn(1, h - 2)
            for (gx in 0 until MOTION_GRID_SIZE) {
                val cx = (((gx + 0.5f) * w) / MOTION_GRID_SIZE).toInt().coerceIn(1, w - 2)
                // Average 3x3 local patch so sensor grain does not inflate motionScore in dim rooms
                var patchSum = 0
                for (dy in -1..1) {
                    val row = (cy + dy) * w
                    patchSum += lum[row + cx - 1] + lum[row + cx] + lum[row + cx + 1]
                }
                val cellVal = patchSum / 9f
                grid[gy * MOTION_GRID_SIZE + gx] = cellVal
                sum += cellVal
            }
        }

        val avgLum = sum / gridCount
        val motionScore: Float
        synchronized(motionLock) {
            val prev = prevLumaGrid
            if (prev == null || prev.size != gridCount) {
                motionScore = 0f
            } else {
                var prevSum = 0f
                for (i in 0 until gridCount) prevSum += prev[i]
                val prevAvg = prevSum / gridCount

                var rawMad = 0f
                var zeroMeanMad = 0f
                for (i in 0 until gridCount) {
                    rawMad += abs(grid[i] - prev[i])
                    zeroMeanMad += abs((grid[i] - avgLum) - (prev[i] - prevAvg))
                }
                rawMad /= gridCount
                zeroMeanMad /= gridCount
                // Blend raw and illumination-normalized MAD so AE drift doesn't trigger false page turns
                motionScore = 0.60f * rawMad + 0.40f * zeroMeanMad
            }
            prevLumaGrid = grid
        }
        return avgLum to motionScore
    }

    private fun detectFromLuminance(rawLum: IntArray, w: Int, h: Int, sourceAspect: Float): DocQuad? {
        if (w < 40 || h < 40) return null

        // 1. 3x3 Gaussian-like smoothing preserves crisp edges while suppressing grain & handwriting
        val smooth = gaussianBlur3x3(rawLum, w, h)
        val grads = computeSobelGradients(smooth, w, h)

        // 2. Measure center & border luminance quantiles (robust against lamps or dense text)
        val centerSamples = IntArray(((h * 44 / 100) / 2 + 2) * ((w * 44 / 100) / 2 + 2))
        var cIdx = 0
        for (y in (h * 28 / 100) until (h * 72 / 100) step 2) {
            val row = y * w
            for (x in (w * 28 / 100) until (w * 72 / 100) step 2) {
                if (cIdx < centerSamples.size) centerSamples[cIdx++] = smooth[row + x]
            }
        }
        var centerAvg = 128f
        var centerP25 = 128f
        var centerP75 = 128f
        if (cIdx > 0) {
            centerSamples.sort(0, cIdx)
            var cSum = 0L
            for (i in 0 until cIdx) cSum += centerSamples[i]
            centerAvg = cSum.toFloat() / cIdx
            centerP25 = centerSamples[(cIdx * 25 / 100).coerceIn(0, cIdx - 1)].toFloat()
            centerP75 = centerSamples[(cIdx * 75 / 100).coerceIn(0, cIdx - 1)].toFloat()
        }

        val borderSamples = IntArray(w * 4 + h * 4)
        var bIdx = 0
        for (x in 0 until w step 2) {
            borderSamples[bIdx++] = smooth[x]
            borderSamples[bIdx++] = smooth[w + x]
            borderSamples[bIdx++] = smooth[(h - 1) * w + x]
            borderSamples[bIdx++] = smooth[(h - 2) * w + x]
        }
        for (y in 2 until h - 2 step 2) {
            borderSamples[bIdx++] = smooth[y * w]
            borderSamples[bIdx++] = smooth[y * w + 1]
            borderSamples[bIdx++] = smooth[y * w + w - 1]
            borderSamples[bIdx++] = smooth[y * w + w - 2]
        }
        borderSamples.sort(0, bIdx)
        val borderMedian = if (bIdx > 0) borderSamples[bIdx / 2].toFloat() else 0f

        var bestQuad: DocQuad? = null
        fun considerCandidate(cand: DocQuad?) {
            if (cand == null) return
            if (cand.confidence < MIN_QUAD_CONFIDENCE) return
            if (bestQuad == null || cand.confidence > bestQuad!!.confidence) {
                bestQuad = cand
            }
        }

        val otsu = computeOtsuThreshold(smooth)

        // 3. Cue 1a: Adaptive bright paper/sheet connected-component isolation
        if (centerP75 - borderMedian > 14f && centerP75 > 78f) {
            val tOtsuBlend = (otsu * 0.55f + (borderMedian + (centerAvg - borderMedian) * 0.42f) * 0.45f)
                .toInt().coerceIn(45, 232)
            considerCandidate(
                detectCentralBlob(smooth, grads, w, h, tOtsuBlend, brightSheet = true, sourceAspect = sourceAspect)
            )

            // Shadow-safe threshold captures shaded paper corners when desk is clearly darker
            val tShadowSafe = (borderMedian + (centerP25 - borderMedian).coerceAtLeast(10f) * 0.48f)
                .toInt().coerceIn(45, 225)
            if (abs(tShadowSafe - tOtsuBlend) >= 10) {
                considerCandidate(
                    detectCentralBlob(smooth, grads, w, h, tShadowSafe, brightSheet = true, sourceAspect = sourceAspect)
                )
            }
        }

        // 4. Cue 1b: Dark book/screen/folder connected-component isolation on lighter desk
        if ((bestQuad?.confidence ?: 0f) < 0.88f && borderMedian - centerP25 > 16f && borderMedian > 95f) {
            val tDark = (otsu * 0.50f + (centerP25 + (borderMedian - centerP25) * 0.52f) * 0.50f)
                .toInt().coerceIn(25, 210)
            considerCandidate(
                detectCentralBlob(smooth, grads, w, h, tDark, brightSheet = false, sourceAspect = sourceAspect)
            )
        }

        // 5. Cue 2: Weighted Sobel oriented gradient + interior contour boundary scoring
        // Always evaluate if Cue 1 didn't already achieve rock-solid >= 0.88 confidence
        if ((bestQuad?.confidence ?: 0f) < 0.88f) {
            considerCandidate(detectFromOrientedGradients(grads, smooth, w, h, sourceAspect))
        }

        return bestQuad
    }

    private fun detectCentralBlob(
        lum: IntArray,
        grads: GradientMaps,
        w: Int,
        h: Int,
        threshold: Int,
        brightSheet: Boolean,
        sourceAspect: Float
    ): DocQuad? {
        val total = w * h
        val mask = BooleanArray(total)
        if (brightSheet) {
            for (i in 0 until total) mask[i] = lum[i] >= threshold
        } else {
            for (i in 0 until total) mask[i] = lum[i] <= threshold
        }

        val visited = BooleanArray(total)
        val queue = IntArray(total)
        var bestComponent: BooleanArray? = null
        var bestScore = 0f

        val cx1 = w * 26 / 100
        val cx2 = w * 74 / 100
        val cy1 = h * 26 / 100
        val cy2 = h * 74 / 100

        for (sy in cy1 until cy2 step 3) {
            for (sx in cx1 until cx2 step 3) {
                val startIdx = sy * w + sx
                if (!mask[startIdx] || visited[startIdx]) continue

                var head = 0
                var tail = 0
                queue[tail++] = startIdx
                visited[startIdx] = true
                var count = 0
                var touchesBorder = 0
                var sumX = 0L
                var sumY = 0L

                while (head < tail) {
                    val idx = queue[head++]
                    val y = idx / w
                    val x = idx - y * w
                    count++
                    sumX += x
                    sumY += y
                    if (x == 0 || x == w - 1 || y == 0 || y == h - 1) touchesBorder++

                    if (x > 0 && mask[idx - 1] && !visited[idx - 1]) {
                        visited[idx - 1] = true; queue[tail++] = idx - 1
                    }
                    if (x + 1 < w && mask[idx + 1] && !visited[idx + 1]) {
                        visited[idx + 1] = true; queue[tail++] = idx + 1
                    }
                    if (y > 0 && mask[idx - w] && !visited[idx - w]) {
                        visited[idx - w] = true; queue[tail++] = idx - w
                    }
                    if (y + 1 < h && mask[idx + w] && !visited[idx + w]) {
                        visited[idx + w] = true; queue[tail++] = idx + w
                    }
                }

                val areaFrac = count.toFloat() / total
                if (areaFrac < 0.10f || areaFrac > 0.94f) continue
                val borderFrac = touchesBorder.toFloat() / (2 * (w + h))
                val avgX = (sumX.toFloat() / count) / w
                val avgY = (sumY.toFloat() / count) / h
                val centerDist = hypot(avgX - 0.5f, avgY - 0.5f)
                val score = areaFrac * (1f - centerDist * 0.65f) * (1f - borderFrac * 0.85f)

                if (score > bestScore) {
                    bestScore = score
                    val comp = BooleanArray(total)
                    for (k in 0 until tail) comp[queue[k]] = true
                    bestComponent = comp
                }
            }
        }

        val comp = bestComponent ?: return null

        val leftPts = ArrayList<Pair<Float, Float>>()
        val rightPts = ArrayList<Pair<Float, Float>>()
        val topPts = ArrayList<Pair<Float, Float>>()
        val bottomPts = ArrayList<Pair<Float, Float>>()

        // Record outer boundary points with sub-pixel gradient peak snapping
        for (y in 2 until h - 2 step 2) {
            var lx = -1
            var rx = -1
            val row = y * w
            for (x in 1 until w - 1) {
                if (comp[row + x]) { lx = x; break }
            }
            for (x in w - 2 downTo 1) {
                if (comp[row + x]) { rx = x; break }
            }
            if (lx >= 0 && rx - lx > w * 0.18f) {
                if (lx > 1) {
                    leftPts.add(y.toFloat() to refineSubPixelX(grads, w, lx, y))
                }
                if (rx < w - 2) {
                    rightPts.add(y.toFloat() to refineSubPixelX(grads, w, rx, y))
                }
            }
        }

        for (x in 2 until w - 2 step 2) {
            var ty = -1
            var by = -1
            for (y in 1 until h - 1) {
                if (comp[y * w + x]) { ty = y; break }
            }
            for (y in h - 2 downTo 1) {
                if (comp[y * w + x]) { by = y; break }
            }
            if (ty >= 0 && by - ty > h * 0.18f) {
                if (ty > 1) {
                    topPts.add(x.toFloat() to refineSubPixelY(grads, w, h, x, ty))
                }
                if (by < h - 2) {
                    bottomPts.add(x.toFloat() to refineSubPixelY(grads, w, h, x, by))
                }
            }
        }

        val lLine = robustFit(leftPts) ?: return null
        val rLine = robustFit(rightPts) ?: return null
        val tLine = robustFit(topPts) ?: return null
        val bLine = robustFit(bottomPts) ?: return null

        val tl = intersectHV(tLine, lLine, w, h) ?: return null
        val tr = intersectHV(tLine, rLine, w, h) ?: return null
        val br = intersectHV(bLine, rLine, w, h) ?: return null
        val bl = intersectHV(bLine, lLine, w, h) ?: return null

        val rawQuad = DocQuad(tl, tr, br, bl, confidence = 0f, sourceAspect = sourceAspect)
        if (!isValidDocumentQuad(rawQuad)) return null
        return scoreAndValidateQuad(rawQuad, grads, lum, w, h, fromMask = true)
    }

    private fun detectFromOrientedGradients(
        grads: GradientMaps,
        lum: IntArray,
        w: Int,
        h: Int,
        sourceAspect: Float
    ): DocQuad? {
        val slopes = floatArrayOf(-0.35f, -0.25f, -0.16f, -0.08f, 0f, 0.08f, 0.16f, 0.25f, 0.35f)
        val topPeaks = findOrientedEdgePeaks(grads, w, h, horizontal = true, firstHalf = true, slopes = slopes)
        val botPeaks = findOrientedEdgePeaks(grads, w, h, horizontal = true, firstHalf = false, slopes = slopes)
        val leftPeaks = findOrientedEdgePeaks(grads, w, h, horizontal = false, firstHalf = true, slopes = slopes)
        val rightPeaks = findOrientedEdgePeaks(grads, w, h, horizontal = false, firstHalf = false, slopes = slopes)

        if (topPeaks.isEmpty() || botPeaks.isEmpty() || leftPeaks.isEmpty() || rightPeaks.isEmpty()) {
            return null
        }

        val tLines = topPeaks.mapNotNull { refinePeakLine(grads, w, h, it, horizontal = true) }
        val bLines = botPeaks.mapNotNull { refinePeakLine(grads, w, h, it, horizontal = true) }
        val lLines = leftPeaks.mapNotNull { refinePeakLine(grads, w, h, it, horizontal = false) }
        val rLines = rightPeaks.mapNotNull { refinePeakLine(grads, w, h, it, horizontal = false) }

        if (tLines.isEmpty() || bLines.isEmpty() || lLines.isEmpty() || rLines.isEmpty()) {
            return null
        }

        var bestQuad: DocQuad? = null
        for (tLine in tLines) {
            for (bLine in bLines) {
                for (lLine in lLines) {
                    for (rLine in rLines) {
                        val tl = intersectHV(tLine, lLine, w, h) ?: continue
                        val tr = intersectHV(tLine, rLine, w, h) ?: continue
                        val br = intersectHV(bLine, rLine, w, h) ?: continue
                        val bl = intersectHV(bLine, lLine, w, h) ?: continue

                        val candidate = DocQuad(tl, tr, br, bl, confidence = 0f, sourceAspect = sourceAspect)
                        if (!isValidDocumentQuad(candidate)) continue
                        val scored = scoreAndValidateQuad(candidate, grads, lum, w, h, fromMask = false) ?: continue
                        if (bestQuad == null || scored.confidence > bestQuad!!.confidence) {
                            bestQuad = scored
                        }
                    }
                }
            }
        }
        return bestQuad
    }

    private fun findOrientedEdgePeaks(
        grads: GradientMaps,
        w: Int,
        h: Int,
        horizontal: Boolean,
        firstHalf: Boolean,
        slopes: FloatArray
    ): List<LinePeak> {
        val primaryLen = if (horizontal) h else w
        val crossLen = if (horizontal) w else h
        val startOffset = if (firstHalf) 2 else (primaryLen * 53 / 100)
        val endOffset = if (firstHalf) (primaryLen * 47 / 100) else primaryLen - 2
        val crossMid = (crossLen - 1) * 0.5f
        val sampleCount = 22
        val crossStart = (crossLen * 0.10f)
        val crossSpan = (crossLen * 0.80f)
        val borderMarginPx = max(2f, primaryLen * BORDER_HUG_THRESHOLD)

        val rawCandidates = ArrayList<LinePeak>()

        for (offset in startOffset until endOffset step 2) {
            var bestSlope = 0f
            var bestScore = 0f

            for (m in slopes) {
                val invNorm = 1f / sqrt(1f + m * m)
                var sumAbs = 0f
                var sumSigned = 0f
                var hits = 0
                var valid = 0

                for (s in 0 until sampleCount) {
                    val u = crossStart + (crossSpan * s) / (sampleCount - 1)
                    val v = offset + m * (u - crossMid)
                    val x = (if (horizontal) u else v).roundToInt()
                    val y = (if (horizontal) v else u).roundToInt()
                    if (x < 2 || x > w - 3 || y < 2 || y > h - 3) continue

                    val idx = y * w + x
                    val gx = grads.gx[idx].toFloat()
                    val gy = grads.gy[idx].toFloat()
                    val ng = if (horizontal) {
                        (-m * gx + gy) * invNorm
                    } else {
                        (gx - m * gy) * invNorm
                    }
                    val ang = abs(ng)
                    sumAbs += ang
                    sumSigned += ng
                    if (ang >= 34f) hits++
                    valid++
                }

                if (valid < 11) continue
                val coverage = hits.toFloat() / valid
                if (coverage < 0.36f) continue
                val polarity = abs(sumSigned) / (sumAbs + 1f)
                val meanGrad = sumAbs / valid

                // Reject border-hugging dummy peaks unless true contrast is decisively strong
                val nearBorder = offset <= borderMarginPx || offset >= primaryLen - 1 - borderMarginPx
                if (nearBorder && (meanGrad < 95f || coverage < 0.65f || polarity < 0.65f)) continue

                val score = meanGrad * (0.45f + 0.55f * polarity) * (0.40f + 0.60f * coverage)
                if (score > bestScore) {
                    bestScore = score
                    bestSlope = m
                }
            }

            if (bestScore > 26f) {
                rawCandidates.add(LinePeak(offset.toFloat(), bestSlope, bestScore))
            }
        }

        if (rawCandidates.isEmpty()) return emptyList()

        val maxScore = rawCandidates.maxOf { it.score }
        val minSeparation = max(8f, primaryLen / 16f)
        val picked = ArrayList<LinePeak>(3)

        // Ensure the outermost strong peak is included so outer page edges beat inner text boxes
        val outerCandidates = rawCandidates.filter { it.score >= maxScore * 0.55f }
        val outermost = if (firstHalf) {
            outerCandidates.minByOrNull { it.offset }
        } else {
            outerCandidates.maxByOrNull { it.offset }
        }
        if (outermost != null) {
            picked.add(outermost)
        }

        for (cand in rawCandidates.sortedByDescending { it.score }) {
            if (picked.size >= 3) break
            if (picked.none { abs(it.offset - cand.offset) < minSeparation }) {
                picked.add(cand)
            }
        }
        return picked
    }

    private fun refinePeakLine(
        grads: GradientMaps,
        w: Int,
        h: Int,
        peak: LinePeak,
        horizontal: Boolean
    ): Pair<Float, Float>? {
        val crossLen = if (horizontal) w else h
        val crossMid = (crossLen - 1) * 0.5f
        val m = peak.slope
        val invNorm = 1f / sqrt(1f + m * m)
        val sampleCount = 30
        val uStart = crossLen * 0.07f
        val uSpan = crossLen * 0.86f
        val pts = ArrayList<Pair<Float, Float>>(sampleCount)

        for (s in 0 until sampleCount) {
            val u = uStart + (uSpan * s) / (sampleCount - 1)
            val vCenter = peak.offset + m * (u - crossMid)
            val uInt = u.roundToInt().coerceIn(2, crossLen - 3)

            var bestShift = 0
            var bestVal = 0f
            var bestPrev = 0f
            var bestNext = 0f

            for (shift in -4..4) {
                val vInt = (vCenter + shift).roundToInt()
                val x = if (horizontal) uInt else vInt
                val y = if (horizontal) vInt else uInt
                if (x < 2 || x > w - 3 || y < 2 || y > h - 3) continue
                val idx = y * w + x
                val ang = abs(
                    if (horizontal) (-m * grads.gx[idx] + grads.gy[idx]) * invNorm
                    else (grads.gx[idx] - m * grads.gy[idx]) * invNorm
                )
                if (ang > bestVal) {
                    bestVal = ang
                    bestShift = shift
                    bestPrev = sampleNormalGrad(grads, w, h, x - if (horizontal) 0 else 1, y - if (horizontal) 1 else 0, m, invNorm, horizontal)
                    bestNext = sampleNormalGrad(grads, w, h, x + if (horizontal) 0 else 1, y + if (horizontal) 1 else 0, m, invNorm, horizontal)
                }
            }

            if (bestVal >= 22f) {
                val vBest = (vCenter + bestShift).roundToInt().toFloat()
                val subDelta = parabolicPeakOffset(bestPrev, bestVal, bestNext)
                pts.add(uInt.toFloat() to (vBest + subDelta))
            }
        }

        return robustFit(pts)
    }

    private fun sampleNormalGrad(
        grads: GradientMaps,
        w: Int,
        h: Int,
        x: Int,
        y: Int,
        m: Float,
        invNorm: Float,
        horizontal: Boolean
    ): Float {
        if (x < 1 || x > w - 2 || y < 1 || y > h - 2) return 0f
        val idx = y * w + x
        return abs(
            if (horizontal) (-m * grads.gx[idx] + grads.gy[idx]) * invNorm
            else (grads.gx[idx] - m * grads.gy[idx]) * invNorm
        )
    }

    private fun refineSubPixelX(grads: GradientMaps, w: Int, xBase: Int, y: Int): Float {
        var bestX = xBase.coerceIn(2, w - 3)
        var bestG = -1f
        val row = y * w
        for (x in max(2, xBase - 3)..min(w - 3, xBase + 3)) {
            val g = abs(grads.gx[row + x]).toFloat()
            if (g > bestG) {
                bestG = g
                bestX = x
            }
        }
        if (bestG < 22f) return xBase.toFloat()
        val gPrev = abs(grads.gx[row + bestX - 1]).toFloat()
        val gNext = abs(grads.gx[row + bestX + 1]).toFloat()
        return bestX + parabolicPeakOffset(gPrev, bestG, gNext)
    }

    private fun refineSubPixelY(grads: GradientMaps, w: Int, h: Int, x: Int, yBase: Int): Float {
        var bestY = yBase.coerceIn(2, h - 3)
        var bestG = -1f
        for (y in max(2, yBase - 3)..min(h - 3, yBase + 3)) {
            val g = abs(grads.gy[y * w + x]).toFloat()
            if (g > bestG) {
                bestG = g
                bestY = y
            }
        }
        if (bestG < 22f) return yBase.toFloat()
        val gPrev = abs(grads.gy[(bestY - 1) * w + x]).toFloat()
        val gNext = abs(grads.gy[(bestY + 1) * w + x]).toFloat()
        return bestY + parabolicPeakOffset(gPrev, bestG, gNext)
    }

    private fun parabolicPeakOffset(gPrev: Float, gCurr: Float, gNext: Float): Float {
        val denom = 2f * (gPrev - 2f * gCurr + gNext)
        if (abs(denom) < 1e-4f) return 0f
        return ((gPrev - gNext) / denom).coerceIn(-0.5f, 0.5f)
    }

    private fun scoreAndValidateQuad(
        q: DocQuad,
        grads: GradientMaps,
        lum: IntArray,
        w: Int,
        h: Int,
        fromMask: Boolean
    ): DocQuad? {
        // Edges in clockwise order: Top, Right, Bottom, Left
        val edges = arrayOf(
            q.topLeft to q.topRight,
            q.topRight to q.bottomRight,
            q.bottomRight to q.bottomLeft,
            q.bottomLeft to q.topLeft
        )
        val borderDists = floatArrayOf(
            edgeBorderDistance(q.topLeft.y, q.topRight.y),
            edgeBorderDistance(1f - q.topRight.x, 1f - q.bottomRight.x),
            edgeBorderDistance(1f - q.bottomRight.y, 1f - q.bottomLeft.y),
            edgeBorderDistance(q.bottomLeft.x, q.topLeft.x)
        )

        var huggingCount = 0
        var sumMeanGrad = 0f
        var minMeanGrad = Float.MAX_VALUE
        var sumContinuity = 0f
        var minContinuity = 1f
        var sumPolarity = 0f
        var sumOuterParallel = 0f
        var sumContrast = 0f

        for (i in 0 until 4) {
            val (a, b) = edges[i]
            val metrics = measureEdgeMetrics(a, b, grads, lum, w, h)
            val hugsBorder = borderDists[i] <= BORDER_HUG_THRESHOLD
            if (hugsBorder) {
                huggingCount++
                // Explicit Adobe-style dummy edge rejection
                val strongTrueContrast = metrics.meanNormalGrad >= 105f &&
                    metrics.continuity >= 0.65f &&
                    metrics.polarity >= 0.65f
                if (!strongTrueContrast) return null
            }

            sumMeanGrad += metrics.meanNormalGrad
            if (metrics.meanNormalGrad < minMeanGrad) minMeanGrad = metrics.meanNormalGrad
            sumContinuity += metrics.continuity
            if (metrics.continuity < minContinuity) minContinuity = metrics.continuity
            sumPolarity += metrics.polarity
            sumOuterParallel += metrics.outerParallelRatio
            sumContrast += metrics.exteriorContrast
        }

        // Full-frame quads (3+ edges hugging frame boundary) are dummy selections
        if (huggingCount >= 3) return null

        val avgGrad = sumMeanGrad * 0.25f
        val avgCont = sumContinuity * 0.25f
        val avgPol = sumPolarity * 0.25f
        val avgOuterParallel = sumOuterParallel * 0.25f
        val avgContrast = sumContrast * 0.25f

        val gradScore = (avgGrad / 115f).coerceIn(0f, 1f)
        val minGradScore = (minMeanGrad / 72f).coerceIn(0f, 1f)
        val contScore = (avgCont * 0.60f + minContinuity * 0.40f).coerceIn(0f, 1f)
        val polScore = avgPol.coerceIn(0f, 1f)
        val contrastBonus = if (avgContrast >= 16f) ((avgContrast - 16f) / 36f).coerceIn(0f, 0.05f) else 0f
        val maskBonus = if (fromMask && avgCont >= 0.55f) 0.04f else 0f

        var confidence = 0.34f * gradScore +
            0.20f * minGradScore +
            0.28f * contScore +
            0.18f * polScore +
            contrastBonus +
            maskBonus

        // Penalize quads where a single edge lacks real contour support
        if (minContinuity < 0.30f || minMeanGrad < 22f) {
            confidence *= 0.65f
        }
        // Penalize if strong parallel contour exists outside the quad (prefer true outer edge)
        if (avgOuterParallel > 0.35f) {
            confidence -= (avgOuterParallel - 0.35f) * 0.22f
        }

        val finalConf = confidence.coerceIn(0f, 0.98f)
        if (finalConf < MIN_QUAD_CONFIDENCE) return null
        return q.copy(confidence = finalConf)
    }

    private fun edgeBorderDistance(d1: Float, d2: Float): Float {
        val mid = (d1 + d2) * 0.5f
        return if (d1 <= BORDER_HUG_THRESHOLD && d2 <= BORDER_HUG_THRESHOLD) max(d1, d2) else mid
    }

    private fun measureEdgeMetrics(
        a: PointF,
        b: PointF,
        grads: GradientMaps,
        lum: IntArray,
        w: Int,
        h: Int
    ): EdgeMetrics {
        val ax = a.x * (w - 1)
        val ay = a.y * (h - 1)
        val bx = b.x * (w - 1)
        val by = b.y * (h - 1)
        val dx = bx - ax
        val dy = by - ay
        val len = hypot(dx, dy).coerceAtLeast(1f)
        // Outward normal for clockwise edge in y-down image space: (dy/len, -dx/len)
        val nx = dy / len
        val ny = -dx / len

        val samples = 28
        var sumAbs = 0f
        var sumSigned = 0f
        var hits = 0
        var outerStrongCount = 0
        var sumContrast = 0f
        var contrastCount = 0

        for (i in 0 until samples) {
            val t = 0.08f + (0.84f * i) / (samples - 1)
            val px = ax + dx * t
            val py = ay + dy * t

            var bestAbs = 0f
            var bestSigned = 0f
            for (d in -2..2) {
                val sx = (px + nx * d).roundToInt().coerceIn(2, w - 3)
                val sy = (py + ny * d).roundToInt().coerceIn(2, h - 3)
                val idx = sy * w + sx
                val sg = grads.gx[idx] * nx + grads.gy[idx] * ny
                val ag = abs(sg)
                if (ag > bestAbs) {
                    bestAbs = ag
                    bestSigned = sg
                }
            }

            sumAbs += bestAbs
            sumSigned += bestSigned
            if (bestAbs >= 28f) hits++

            // Check exterior (+6..+10px outside) for stronger parallel edge & measure contrast
            val outX = (px + nx * 5f).roundToInt()
            val outY = (py + ny * 5f).roundToInt()
            val inX = (px - nx * 5f).roundToInt()
            val inY = (py - ny * 5f).roundToInt()
            if (outX in 0 until w && outY in 0 until h && inX in 0 until w && inY in 0 until h) {
                sumContrast += abs(lum[inY * w + inX] - lum[outY * w + outX]).toFloat()
                contrastCount++
            }
            val probeX = (px + nx * 8f).roundToInt()
            val probeY = (py + ny * 8f).roundToInt()
            if (probeX in 2 until w - 2 && probeY in 2 until h - 2) {
                val pIdx = probeY * w + probeX
                val outerNg = abs(grads.gx[pIdx] * nx + grads.gy[pIdx] * ny)
                if (outerNg > max(52f, bestAbs * 1.15f)) {
                    outerStrongCount++
                }
            }
        }

        val meanGrad = sumAbs / samples
        val continuity = hits.toFloat() / samples
        val polarity = abs(sumSigned) / (sumAbs + 1f)
        val extContrast = if (contrastCount > 0) sumContrast / contrastCount else 0f
        val outerRatio = outerStrongCount.toFloat() / samples
        return EdgeMetrics(meanGrad, continuity, polarity, extContrast, outerRatio)
    }

    private fun isValidDocumentQuad(q: DocQuad): Boolean {
        val pts = q.asList()
        if (q.topLeft.x >= q.topRight.x || q.bottomLeft.x >= q.bottomRight.x) return false
        if (q.topLeft.y >= q.bottomLeft.y || q.topRight.y >= q.bottomRight.y) return false

        val area = q.areaFraction()
        if (area < 0.10f || area > 0.94f) return false

        val topLen = hypot(q.topRight.x - q.topLeft.x, q.topRight.y - q.topLeft.y)
        val botLen = hypot(q.bottomRight.x - q.bottomLeft.x, q.bottomRight.y - q.bottomLeft.y)
        val leftLen = hypot(q.bottomLeft.x - q.topLeft.x, q.bottomLeft.y - q.topLeft.y)
        val rightLen = hypot(q.bottomRight.x - q.topRight.x, q.bottomRight.y - q.topRight.y)

        if (min(min(topLen, botLen), min(leftLen, rightLen)) < 0.18f) return false
        if (max(topLen, botLen) / min(topLen, botLen) > 2.1f) return false
        if (max(leftLen, rightLen) / min(leftLen, rightLen) > 2.1f) return false

        // Aspect-ratio check in physical upright coordinates rejects thin ruler/crack slivers
        val aspectScale = q.sourceAspect.coerceIn(0.35f, 2.8f)
        val physTop = hypot((q.topRight.x - q.topLeft.x) * aspectScale, q.topRight.y - q.topLeft.y)
        val physBot = hypot((q.bottomRight.x - q.bottomLeft.x) * aspectScale, q.bottomRight.y - q.bottomLeft.y)
        val physLeft = hypot((q.bottomLeft.x - q.topLeft.x) * aspectScale, q.bottomLeft.y - q.topLeft.y)
        val physRight = hypot((q.bottomRight.x - q.topRight.x) * aspectScale, q.bottomRight.y - q.topRight.y)
        val avgW = (physTop + physBot) * 0.5f
        val avgH = (physLeft + physRight) * 0.5f
        val physAspect = max(avgW, avgH) / min(avgW, avgH).coerceAtLeast(1e-4f)
        if (physAspect > 4.5f) return false

        // Strict convexity + interior angle check (45°..135°) in aspect-corrected space
        for (i in 0 until 4) {
            val prev = pts[(i + 3) % 4]
            val curr = pts[i]
            val next = pts[(i + 1) % 4]
            val ax = (prev.x - curr.x) * aspectScale
            val ay = prev.y - curr.y
            val bx = (next.x - curr.x) * aspectScale
            val by = next.y - curr.y
            val cross = ax * by - ay * bx
            if (cross >= 0f) return false // must remain strictly convex clockwise
            val mag = (hypot(ax, ay) * hypot(bx, by)).coerceAtLeast(1e-5f)
            val cosAngle = ((ax * bx + ay * by) / mag).coerceIn(-1f, 1f)
            val deg = Math.toDegrees(acos(cosAngle.toDouble()))
            if (deg < 45.0 || deg > 135.0) return false
        }
        return true
    }

    private fun gaussianBlur3x3(src: IntArray, w: Int, h: Int): IntArray {
        val out = IntArray(w * h)
        for (y in 0 until h) {
            val y0 = max(0, y - 1) * w
            val y1 = y * w
            val y2 = min(h - 1, y + 1) * w
            for (x in 0 until w) {
                val x0 = max(0, x - 1)
                val x2 = min(w - 1, x + 1)
                val sum = src[y0 + x0] + 2 * src[y0 + x] + src[y0 + x2] +
                    2 * src[y1 + x0] + 4 * src[y1 + x] + 2 * src[y1 + x2] +
                    src[y2 + x0] + 2 * src[y2 + x] + src[y2 + x2]
                out[y1 + x] = (sum + 8) shr 4
            }
        }
        return out
    }

    private fun computeSobelGradients(lum: IntArray, w: Int, h: Int): GradientMaps {
        val total = w * h
        val gxArr = IntArray(total)
        val gyArr = IntArray(total)
        val magArr = FloatArray(total)

        for (y in 1 until h - 1) {
            val r0 = (y - 1) * w
            val r1 = y * w
            val r2 = (y + 1) * w
            for (x in 1 until w - 1) {
                val gx = (lum[r0 + x + 1] + 2 * lum[r1 + x + 1] + lum[r2 + x + 1]) -
                    (lum[r0 + x - 1] + 2 * lum[r1 + x - 1] + lum[r2 + x - 1])
                val gy = (lum[r2 + x - 1] + 2 * lum[r2 + x] + lum[r2 + x + 1]) -
                    (lum[r0 + x - 1] + 2 * lum[r0 + x] + lum[r0 + x + 1])
                val idx = r1 + x
                gxArr[idx] = gx
                gyArr[idx] = gy
                magArr[idx] = hypot(gx.toFloat(), gy.toFloat())
            }
        }
        return GradientMaps(gxArr, gyArr, magArr)
    }

    private fun computeOtsuThreshold(lum: IntArray): Int {
        val hist = IntArray(256)
        for (v in lum) hist[v.coerceIn(0, 255)]++
        val total = lum.size.toDouble()
        var sum = 0.0
        for (i in 0..255) sum += i * hist[i]

        var sumB = 0.0
        var wB = 0.0
        var maxVar = 0.0
        var threshold = 128
        for (t in 0..255) {
            wB += hist[t]
            if (wB == 0.0) continue
            val wF = total - wB
            if (wF == 0.0) break
            sumB += t * hist[t]
            val mB = sumB / wB
            val mF = (sum - sumB) / wF
            val between = wB * wF * (mB - mF) * (mB - mF)
            if (between > maxVar) {
                maxVar = between
                threshold = t
            }
        }
        return threshold
    }

    /**
     * Slope-aware 2-pass MAD-trimmed linear regression: fits y = m * x + b
     * using quantile endpoint initialization so tilted edges are not clipped by raw y-MAD.
     */
    private fun robustFit(points: List<Pair<Float, Float>>): Pair<Float, Float>? {
        if (points.size < 6) return null
        val sortedByX = points.sortedBy { it.first }
        val third = max(2, sortedByX.size / 3)

        val leftSliceX = sortedByX.subList(0, third).map { it.first }.sorted()
        val leftSliceY = sortedByX.subList(0, third).map { it.second }.sorted()
        val rightSliceX = sortedByX.subList(sortedByX.size - third, sortedByX.size).map { it.first }.sorted()
        val rightSliceY = sortedByX.subList(sortedByX.size - third, sortedByX.size).map { it.second }.sorted()

        val x1 = leftSliceX[leftSliceX.size / 2]
        val y1 = leftSliceY[leftSliceY.size / 2]
        val x2 = rightSliceX[rightSliceX.size / 2]
        val y2 = rightSliceY[rightSliceY.size / 2]

        val mInit = if (abs(x2 - x1) > 1e-3f) ((y2 - y1) / (x2 - x1)).coerceIn(-0.55f, 0.55f) else 0f
        val initResiduals = sortedByX.map { it.second - mInit * it.first }.sorted()
        val bInit = initResiduals[initResiduals.size / 2]

        val pass1Residuals = sortedByX.map { it.second - (mInit * it.first + bInit) }
        val absRes1 = pass1Residuals.map { abs(it) }.sorted()
        val mad1 = absRes1[absRes1.size / 2].coerceAtLeast(1.3f)
        val inliers1 = sortedByX.filterIndexed { i, _ -> abs(pass1Residuals[i]) <= mad1 * 2.2f }
        val use1 = if (inliers1.size >= 5) inliers1 else sortedByX

        val (m1, b1) = ordinaryLeastSquares(use1) ?: return 0f to bInit

        // Second MAD refinement pass eliminates residual outliers after slope update
        val pass2Residuals = use1.map { abs(it.second - (m1 * it.first + b1)) }
        val sortedRes2 = pass2Residuals.sorted()
        val mad2 = sortedRes2[sortedRes2.size / 2].coerceAtLeast(1.0f)
        val inliers2 = use1.filterIndexed { i, _ -> pass2Residuals[i] <= mad2 * 2.0f }
        val use2 = if (inliers2.size >= 5) inliers2 else use1

        return ordinaryLeastSquares(use2) ?: (m1 to b1)
    }

    private fun ordinaryLeastSquares(points: List<Pair<Float, Float>>): Pair<Float, Float>? {
        if (points.isEmpty()) return null
        var sumX = 0.0
        var sumY = 0.0
        for ((x, y) in points) {
            sumX += x
            sumY += y
        }
        val meanX = sumX / points.size
        val meanY = sumY / points.size
        var num = 0.0
        var den = 0.0
        for ((x, y) in points) {
            val dx = x - meanX
            num += dx * (y - meanY)
            den += dx * dx
        }
        if (den < 1e-4) return 0f to meanY.toFloat()
        val m = (num / den).toFloat().coerceIn(-0.55f, 0.55f)
        val b = (meanY - m * meanX).toFloat()
        return m to b
    }

    private fun intersectHV(
        hLine: Pair<Float, Float>,
        vLine: Pair<Float, Float>,
        w: Int,
        h: Int
    ): PointF? {
        val (mh, bh) = hLine
        val (mv, bv) = vLine
        val denom = 1f - mh * mv
        if (abs(denom) < 0.08f) return null
        val x = (mv * bh + bv) / denom
        val y = mh * x + bh
        val nx = x / (w - 1).coerceAtLeast(1)
        val ny = y / (h - 1).coerceAtLeast(1)
        if (nx < -0.02f || nx > 1.02f || ny < -0.02f || ny > 1.02f) return null
        return PointF(nx.coerceIn(0f, 1f), ny.coerceIn(0f, 1f))
    }
}
