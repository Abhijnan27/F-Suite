package com.fsuite.app.scanner

import android.content.Context
import android.graphics.Bitmap
import android.graphics.PointF
import android.util.Log
import androidx.camera.core.ImageProxy
import org.tensorflow.lite.Interpreter
import java.io.FileInputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.MappedByteBuffer
import java.nio.channels.FileChannel
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * On-device neural document segmentation engine powered by the open-source
 * FairScan DeepLabV3+ (MobileNetV2) LiteRT / TFLite model (GPL-3.0, v1.2.0).
 *
 * Replaces fragile classical Sobel/threshold heuristics with true semantic pixel
 * classification ("which pixels belong to the sheet of paper?"), followed by
 * pure-Kotlin (zero OpenCV) morphological cleanup, largest-component selection,
 * aspect-corrected convex hull, dominant 4-line TLS intersection fitting, and
 * probability-map IoU confidence scoring.
 */
object FairScanSegmenter {

    private const val TAG = "FairScanSegmenter"
    private const val MODEL_ASSET_NAME = "fairscan-segmentation-model.tflite"
    private const val DEFAULT_INPUT_SIZE = 256

    // ImageNet normalization matching train.py & FairScan ImageSegmentation.kt
    private const val MEAN_R = 123.675f
    private const val MEAN_G = 116.28f
    private const val MEAN_B = 103.53f
    private const val STD_R = 58.395f
    private const val STD_G = 57.12f
    private const val STD_B = 57.375f

    private val lock = Any()
    private var interpreter: Interpreter? = null
    private var initFailed = false
    private var inputSize = DEFAULT_INPUT_SIZE
    private var inputBuffer: ByteBuffer? = null
    private var outputBuffer: ByteBuffer? = null
    private var probArray: FloatArray = FloatArray(DEFAULT_INPUT_SIZE * DEFAULT_INPUT_SIZE)

    // Reusable scratch arrays for zero-GC live mask processing
    private var maskA = BooleanArray(DEFAULT_INPUT_SIZE * DEFAULT_INPUT_SIZE)
    private var maskB = BooleanArray(DEFAULT_INPUT_SIZE * DEFAULT_INPUT_SIZE)
    private var visited = IntArray(DEFAULT_INPUT_SIZE * DEFAULT_INPUT_SIZE)
    private var bfsQueue = IntArray(DEFAULT_INPUT_SIZE * DEFAULT_INPUT_SIZE)
    private var visitStamp = 1

    enum class Mode {
        LIVE_ANALYSIS,
        HIGH_ACCURACY
    }

    @Volatile
    var isReady: Boolean = false
        private set

    fun initialize(context: Context): Boolean {
        synchronized(lock) {
            if (interpreter != null) return true
            if (initFailed) return false
            return try {
                val modelBuffer = loadModelFile(context.applicationContext, MODEL_ASSET_NAME)
                val options = Interpreter.Options().apply {
                    numThreads = 2
                    setUseXNNPACK(true)
                }
                val interp = Interpreter(modelBuffer, options)
                val outShape = interp.getOutputTensor(0).shape() // [1, H, W, 1]
                val sz = if (outShape.size >= 3 && outShape[1] > 0) outShape[1] else DEFAULT_INPUT_SIZE
                inputSize = sz
                val pixelCount = sz * sz

                inputBuffer = ByteBuffer.allocateDirect(4 * pixelCount * 3).order(ByteOrder.nativeOrder())
                outputBuffer = ByteBuffer.allocateDirect(4 * pixelCount).order(ByteOrder.nativeOrder())
                probArray = FloatArray(pixelCount)
                maskA = BooleanArray(pixelCount)
                maskB = BooleanArray(pixelCount)
                visited = IntArray(pixelCount)
                bfsQueue = IntArray(pixelCount)

                interpreter = interp
                isReady = true
                Log.i(TAG, "FairScan LiteRT model initialized (${sz}x${sz})")
                true
            } catch (t: Throwable) {
                initFailed = true
                isReady = false
                Log.e(TAG, "Failed to initialize FairScan LiteRT model", t)
                false
            }
        }
    }

    private fun loadModelFile(context: Context, assetName: String): MappedByteBuffer {
        context.assets.openFd(assetName).use { afd ->
            FileInputStream(afd.fileDescriptor).use { fis ->
                return fis.channel.map(
                    FileChannel.MapMode.READ_ONLY,
                    afd.startOffset,
                    afd.declaredLength
                )
            }
        }
    }

    /**
     * Runs neural segmentation directly on a CameraX YUV_420_888 [ImageProxy],
     * rotating upright on the fly into the reusable NHWC FLOAT32 input buffer.
     * Returns null if the model is not initialized or inference fails.
     */
    fun detectFromImageProxy(imageProxy: ImageProxy): DocQuad? {
        synchronized(lock) {
            val interp = interpreter ?: return null
            val inBuf = inputBuffer ?: return null
            val outBuf = outputBuffer ?: return null

            val srcW = imageProxy.width
            val srcH = imageProxy.height
            if (srcW < 8 || srcH < 8) return null
            val rotation = ((imageProxy.imageInfo.rotationDegrees % 360) + 360) % 360
            val uprightW = if (rotation == 90 || rotation == 270) srcH else srcW
            val uprightH = if (rotation == 90 || rotation == 270) srcW else srcH
            val sourceAspect = uprightW.toFloat() / uprightH.toFloat().coerceAtLeast(1f)

            fillInputBufferFromYuv(imageProxy, rotation, inBuf, inputSize)
            val probs = runInferenceLocked(interp, inBuf, outBuf) ?: return null
            return extractBestQuad(probs, inputSize, sourceAspect, Mode.LIVE_ANALYSIS)
        }
    }

    /**
     * Runs high-accuracy neural segmentation on an upright [Bitmap] (for post-capture,
     * gallery import, and the ScanReview "Auto-detect" button).
     */
    fun detectFromBitmap(bitmap: Bitmap, mode: Mode = Mode.HIGH_ACCURACY): DocQuad? {
        synchronized(lock) {
            val interp = interpreter ?: return null
            val inBuf = inputBuffer ?: return null
            val outBuf = outputBuffer ?: return null

            val bw = bitmap.width
            val bh = bitmap.height
            if (bw < 8 || bh < 8) return null
            val sourceAspect = bw.toFloat() / bh.toFloat().coerceAtLeast(1f)

            fillInputBufferFromBitmap(bitmap, inBuf, inputSize)
            val probs = runInferenceLocked(interp, inBuf, outBuf) ?: return null
            return extractBestQuad(probs, inputSize, sourceAspect, mode)
        }
    }

    private fun runInferenceLocked(
        interp: Interpreter,
        inBuf: ByteBuffer,
        outBuf: ByteBuffer
    ): FloatArray? {
        return try {
            inBuf.rewind()
            outBuf.rewind()
            interp.run(inBuf, outBuf)
            outBuf.rewind()
            outBuf.asFloatBuffer().get(probArray)
            for (i in probArray.indices) {
                val v = probArray[i]
                probArray[i] = when {
                    v.isNaN() -> 0f
                    v < 0f -> 0f
                    v > 1f -> 1f
                    else -> v
                }
            }
            probArray
        } catch (t: Throwable) {
            Log.w(TAG, "LiteRT inference error", t)
            null
        }
    }

    private fun fillInputBufferFromYuv(
        imageProxy: ImageProxy,
        rotationDegrees: Int,
        out: ByteBuffer,
        dstSize: Int
    ) {
        out.rewind()
        val yPlane = imageProxy.planes[0]
        val uPlane = imageProxy.planes[1]
        val vPlane = imageProxy.planes[2]

        val yBuf = yPlane.buffer
        val uBuf = uPlane.buffer
        val vBuf = vPlane.buffer

        val yRowStride = yPlane.rowStride
        val yPixStride = yPlane.pixelStride
        val uRowStride = uPlane.rowStride
        val uPixStride = uPlane.pixelStride
        val vRowStride = vPlane.rowStride
        val vPixStride = vPlane.pixelStride

        val srcW = imageProxy.width
        val srcH = imageProxy.height
        val invDst = 1f / dstSize.toFloat()

        val yMax = yBuf.limit() - 1
        val uMax = uBuf.limit() - 1
        val vMax = vBuf.limit() - 1

        for (dy in 0 until dstSize) {
            val ny = (dy + 0.5f) * invDst
            for (dx in 0 until dstSize) {
                val nx = (dx + 0.5f) * invDst

                val sx: Int
                val sy: Int
                when (rotationDegrees) {
                    90 -> {
                        sx = (ny * (srcW - 1)).toInt().coerceIn(0, srcW - 1)
                        sy = ((1f - nx) * (srcH - 1)).toInt().coerceIn(0, srcH - 1)
                    }
                    180 -> {
                        sx = ((1f - nx) * (srcW - 1)).toInt().coerceIn(0, srcW - 1)
                        sy = ((1f - ny) * (srcH - 1)).toInt().coerceIn(0, srcH - 1)
                    }
                    270 -> {
                        sx = ((1f - ny) * (srcW - 1)).toInt().coerceIn(0, srcW - 1)
                        sy = (nx * (srcH - 1)).toInt().coerceIn(0, srcH - 1)
                    }
                    else -> {
                        sx = (nx * (srcW - 1)).toInt().coerceIn(0, srcW - 1)
                        sy = (ny * (srcH - 1)).toInt().coerceIn(0, srcH - 1)
                    }
                }

                val yIdx = (sy * yRowStride + sx * yPixStride).coerceIn(0, yMax)
                val cx = sx shr 1
                val cy = sy shr 1
                val uIdx = (cy * uRowStride + cx * uPixStride).coerceIn(0, uMax)
                val vIdx = (cy * vRowStride + cx * vPixStride).coerceIn(0, vMax)

                val y = (yBuf.get(yIdx).toInt() and 0xFF)
                val u = (uBuf.get(uIdx).toInt() and 0xFF) - 128
                val v = (vBuf.get(vIdx).toInt() and 0xFF) - 128

                // BT.601 YUV -> RGB
                val r = (y + 1.402f * v).coerceIn(0f, 255f)
                val g = (y - 0.344136f * u - 0.714136f * v).coerceIn(0f, 255f)
                val b = (y + 1.772f * u).coerceIn(0f, 255f)

                out.putFloat((r - MEAN_R) / STD_R)
                out.putFloat((g - MEAN_G) / STD_G)
                out.putFloat((b - MEAN_B) / STD_B)
            }
        }
    }

    private fun fillInputBufferFromBitmap(bitmap: Bitmap, out: ByteBuffer, dstSize: Int) {
        out.rewind()
        val scaled = if (bitmap.width == dstSize && bitmap.height == dstSize) {
            bitmap
        } else {
            Bitmap.createScaledBitmap(bitmap, dstSize, dstSize, true)
        }
        val pixels = IntArray(dstSize * dstSize)
        scaled.getPixels(pixels, 0, dstSize, 0, 0, dstSize, dstSize)
        if (scaled !== bitmap) scaled.recycle()

        for (px in pixels) {
            val r = ((px ushr 16) and 0xFF).toFloat()
            val g = ((px ushr 8) and 0xFF).toFloat()
            val b = (px and 0xFF).toFloat()
            out.putFloat((r - MEAN_R) / STD_R)
            out.putFloat((g - MEAN_G) / STD_G)
            out.putFloat((b - MEAN_B) / STD_B)
        }
    }

    private fun extractBestQuad(
        probs: FloatArray,
        size: Int,
        sourceAspect: Float,
        mode: Mode
    ): DocQuad? {
        // Quick global presence check: if very few pixels look like paper, skip heavy geometry work
        var strongPixels = 0
        val step = 4
        var totalSamples = 0
        var y = 0
        while (y < size) {
            val row = y * size
            var x = 0
            while (x < size) {
                if (probs[row + x] >= 0.5f) strongPixels++
                totalSamples++
                x += step
            }
            y += step
        }
        if (strongPixels < (totalSamples * 0.035f).toInt()) return null

        val thresholds = if (mode == Mode.LIVE_ANALYSIS) {
            floatArrayOf(0.80f, 0.60f)
        } else {
            floatArrayOf(0.90f, 0.80f, 0.70f, 0.55f)
        }

        var bestQuad: DocQuad? = null
        var bestScore = 0f

        for (thr in thresholds) {
            val q = extractQuadAtThreshold(probs, size, sourceAspect, thr) ?: continue
            if (q.confidence > bestScore) {
                bestScore = q.confidence
                bestQuad = q
            }
        }
        return if (bestQuad != null && bestQuad.confidence >= 0.35f) bestQuad else null
    }

    private fun extractQuadAtThreshold(
        probs: FloatArray,
        size: Int,
        sourceAspect: Float,
        threshold: Float
    ): DocQuad? {
        val total = size * size
        for (i in 0 until total) {
            maskA[i] = probs[i] >= threshold
        }

        // Morphological close (radius 2) to fill small holes/text gaps
        dilate(maskA, maskB, size, radius = 2)
        erode(maskB, maskA, size, radius = 2)
        // Gentle open (radius 1) to clear isolated specks
        erode(maskA, maskB, size, radius = 1)
        dilate(maskB, maskA, size, radius = 1)

        // Find largest connected component via iterative BFS
        val componentMask = extractLargestComponent(maskA, size, maskB) ?: return null

        // Collect boundary points in aspect-corrected pixel space for accurate angles
        val boundary = ArrayList<PointF>(512)
        val invAspect = sourceAspect.coerceIn(0.25f, 4.0f)
        for (y in 0 until size) {
            val row = y * size
            for (x in 0 until size) {
                val idx = row + x
                if (!componentMask[idx]) continue
                val isBorder = x == 0 || x == size - 1 || y == 0 || y == size - 1 ||
                    !componentMask[idx - 1] || !componentMask[idx + 1] ||
                    !componentMask[idx - size] || !componentMask[idx + size]
                if (isBorder) {
                    boundary.add(PointF(x.toFloat() * invAspect, y.toFloat()))
                }
            }
        }
        if (boundary.size < 24) return null

        val hull = convexHull(boundary)
        if (hull.size < 4) return null

        // Fit dominant 4-corner quad from convex hull + boundary TLS refinement
        val rawCorners = fitQuadFromHullAndBoundary(hull, boundary) ?: return null

        // Convert back to normalized [0..1] upright coordinates
        val maxX = (size - 1).toFloat().coerceAtLeast(1f)
        val maxY = (size - 1).toFloat().coerceAtLeast(1f)
        val normalized = rawCorners.map { p ->
            PointF(
                (p.x / (invAspect * maxX)).coerceIn(0f, 1f),
                (p.y / maxY).coerceIn(0f, 1f)
            )
        }
        val ordered = orderCornersClockwise(normalized)
        if (!isValidQuad(ordered, sourceAspect)) return null

        val confidence = scoreQuadAgainstProbMap(ordered, probs, size)
        return DocQuad(
            topLeft = ordered[0],
            topRight = ordered[1],
            bottomRight = ordered[2],
            bottomLeft = ordered[3],
            confidence = confidence,
            sourceAspect = sourceAspect
        )
    }

    private fun extractLargestComponent(
        src: BooleanArray,
        size: Int,
        outMask: BooleanArray
    ): BooleanArray? {
        val total = size * size
        val stamp = ++visitStamp
        if (stamp == Int.MAX_VALUE) {
            visited.fill(0)
            visitStamp = 1
        }
        val curStamp = visitStamp
        var bestStart = -1
        var bestCount = 0

        for (i in 0 until total) {
            if (!src[i] || visited[i] == curStamp) continue
            var head = 0
            var tail = 0
            bfsQueue[tail++] = i
            visited[i] = curStamp
            while (head < tail) {
                val cur = bfsQueue[head++]
                val x = cur % size
                val y = cur / size
                if (x > 0) {
                    val n = cur - 1
                    if (src[n] && visited[n] != curStamp) {
                        visited[n] = curStamp
                        bfsQueue[tail++] = n
                    }
                }
                if (x + 1 < size) {
                    val n = cur + 1
                    if (src[n] && visited[n] != curStamp) {
                        visited[n] = curStamp
                        bfsQueue[tail++] = n
                    }
                }
                if (y > 0) {
                    val n = cur - size
                    if (src[n] && visited[n] != curStamp) {
                        visited[n] = curStamp
                        bfsQueue[tail++] = n
                    }
                }
                if (y + 1 < size) {
                    val n = cur + size
                    if (src[n] && visited[n] != curStamp) {
                        visited[n] = curStamp
                        bfsQueue[tail++] = n
                    }
                }
            }
            if (tail > bestCount) {
                bestCount = tail
                bestStart = i
            }
        }

        // Reject tiny noise components (< 4% of frame)
        if (bestStart < 0 || bestCount < (total * 0.04f).toInt()) return null

        // Rebuild only the winning component into outMask
        outMask.fill(false)
        val rebuildStamp = ++visitStamp
        var head = 0
        var tail = 0
        bfsQueue[tail++] = bestStart
        visited[bestStart] = rebuildStamp
        outMask[bestStart] = true
        while (head < tail) {
            val cur = bfsQueue[head++]
            val x = cur % size
            val y = cur / size
            if (x > 0) {
                val n = cur - 1
                if (src[n] && visited[n] != rebuildStamp) {
                    visited[n] = rebuildStamp
                    outMask[n] = true
                    bfsQueue[tail++] = n
                }
            }
            if (x + 1 < size) {
                val n = cur + 1
                if (src[n] && visited[n] != rebuildStamp) {
                    visited[n] = rebuildStamp
                    outMask[n] = true
                    bfsQueue[tail++] = n
                }
            }
            if (y > 0) {
                val n = cur - size
                if (src[n] && visited[n] != rebuildStamp) {
                    visited[n] = rebuildStamp
                    outMask[n] = true
                    bfsQueue[tail++] = n
                }
            }
            if (y + 1 < size) {
                val n = cur + size
                if (src[n] && visited[n] != rebuildStamp) {
                    visited[n] = rebuildStamp
                    outMask[n] = true
                    bfsQueue[tail++] = n
                }
            }
        }
        return outMask
    }

    private fun dilate(src: BooleanArray, dst: BooleanArray, size: Int, radius: Int) {
        for (y in 0 until size) {
            val y0 = max(0, y - radius)
            val y1 = min(size - 1, y + radius)
            val row = y * size
            for (x in 0 until size) {
                if (src[row + x]) {
                    dst[row + x] = true
                    continue
                }
                val x0 = max(0, x - radius)
                val x1 = min(size - 1, x + radius)
                var found = false
                var yy = y0
                while (yy <= y1 && !found) {
                    val rr = yy * size
                    var xx = x0
                    while (xx <= x1) {
                        if (src[rr + xx]) {
                            found = true
                            break
                        }
                        xx++
                    }
                    yy++
                }
                dst[row + x] = found
            }
        }
    }

    private fun erode(src: BooleanArray, dst: BooleanArray, size: Int, radius: Int) {
        for (y in 0 until size) {
            val y0 = max(0, y - radius)
            val y1 = min(size - 1, y + radius)
            val row = y * size
            for (x in 0 until size) {
                if (!src[row + x]) {
                    dst[row + x] = false
                    continue
                }
                val x0 = max(0, x - radius)
                val x1 = min(size - 1, x + radius)
                var allSet = true
                var yy = y0
                while (yy <= y1 && allSet) {
                    val rr = yy * size
                    var xx = x0
                    while (xx <= x1) {
                        if (!src[rr + xx]) {
                            allSet = false
                            break
                        }
                        xx++
                    }
                    yy++
                }
                dst[row + x] = allSet
            }
        }
    }

    /**
     * Andrew's monotone chain convex hull (returns CCW points).
     */
    private fun convexHull(points: List<PointF>): List<PointF> {
        if (points.size <= 3) return points
        val sorted = points.sortedWith(compareBy({ it.x }, { it.y }))
        val lower = ArrayList<PointF>(sorted.size / 2)
        for (p in sorted) {
            while (lower.size >= 2 && cross(lower[lower.size - 2], lower[lower.size - 1], p) <= 0f) {
                lower.removeAt(lower.size - 1)
            }
            lower.add(p)
        }
        val upper = ArrayList<PointF>(sorted.size / 2)
        for (i in sorted.lastIndex downTo 0) {
            val p = sorted[i]
            while (upper.size >= 2 && cross(upper[upper.size - 2], upper[upper.size - 1], p) <= 0f) {
                upper.removeAt(upper.size - 1)
            }
            upper.add(p)
        }
        lower.removeAt(lower.size - 1)
        upper.removeAt(upper.size - 1)
        lower.addAll(upper)
        return lower
    }

    private fun cross(o: PointF, a: PointF, b: PointF): Float =
        (a.x - o.x) * (b.y - o.y) - (a.y - o.y) * (b.x - o.x)

    /**
     * Fits the 4 true geometric edges of a document from its convex hull and boundary pixels:
     * 1. Simplifies the convex hull down to 4 vertices by repeatedly collapsing the vertex
     *    whose removal causes the smallest triangle area loss (very robust to fingers/rounded corners).
     * 2. Refines each of the 4 sides via Total Least Squares (PCA) on boundary pixels lying
     *    close to that side, then intersects adjacent lines for sub-pixel corner accuracy.
     */
    private fun fitQuadFromHullAndBoundary(
        hull: List<PointF>,
        boundary: List<PointF>
    ): List<PointF>? {
        val poly = hull.toMutableList()
        if (poly.size < 4) return null

        // Reduce hull to 4 dominant vertices via minimum-area-loss vertex elimination
        while (poly.size > 4) {
            var minArea = Float.MAX_VALUE
            var removeIdx = 0
            val n = poly.size
            for (i in 0 until n) {
                val prev = poly[(i + n - 1) % n]
                val cur = poly[i]
                val next = poly[(i + 1) % n]
                val area = abs(cross(prev, cur, next)) * 0.5f
                if (area < minArea) {
                    minArea = area
                    removeIdx = i
                }
            }
            poly.removeAt(removeIdx)
        }

        // Refine each of the 4 edges using PCA / TLS line fit on nearby boundary pixels
        val lines = Array(4) { i ->
            val a = poly[i]
            val b = poly[(i + 1) % 4]
            val dx = b.x - a.x
            val dy = b.y - a.y
            val len = hypot(dx, dy).coerceAtLeast(1e-3f)
            val nx = -dy / len
            val ny = dx / len
            val sideDist = max(3.5f, len * 0.035f)
            val support = ArrayList<PointF>(64)
            for (p in boundary) {
                // Signed distance to segment line
                val d = abs((p.x - a.x) * nx + (p.y - a.y) * ny)
                if (d > sideDist) continue
                // Projection along segment within trimmed interior [0.06..0.94] to ignore rounded corners
                val t = ((p.x - a.x) * dx + (p.y - a.y) * dy) / (len * len)
                if (t in 0.06f..0.94f) {
                    support.add(p)
                }
            }
            if (support.size >= 8) {
                fitLineTls(support) ?: Line(a.x, a.y, dx / len, dy / len)
            } else {
                Line(a.x, a.y, dx / len, dy / len)
            }
        }

        val refined = ArrayList<PointF>(4)
        for (i in 0 until 4) {
            val l1 = lines[(i + 3) % 4]
            val l2 = lines[i]
            val pt = intersectLines(l1, l2)
            if (pt == null || !pt.x.isFinite() || !pt.y.isFinite()) {
                return poly
            }
            refined.add(pt)
        }
        return refined
    }

    private data class Line(val px: Float, val py: Float, val dx: Float, val dy: Float)

    private fun fitLineTls(pts: List<PointF>): Line? {
        val n = pts.size.toFloat()
        var mx = 0f
        var my = 0f
        for (p in pts) {
            mx += p.x
            my += p.y
        }
        mx /= n
        my /= n
        var sxx = 0f
        var sxy = 0f
        var syy = 0f
        for (p in pts) {
            val vx = p.x - mx
            val vy = p.y - my
            sxx += vx * vx
            sxy += vx * vy
            syy += vy * vy
        }
        val theta = 0.5f * atan2(2f * sxy, sxx - syy)
        val dx = cos(theta)
        val dy = sin(theta)
        return if (dx.isFinite() && dy.isFinite()) Line(mx, my, dx, dy) else null
    }

    private fun intersectLines(l1: Line, l2: Line): PointF? {
        val denom = l1.dx * l2.dy - l1.dy * l2.dx
        if (abs(denom) < 1e-4f) return null
        val t = ((l2.px - l1.px) * l2.dy - (l2.py - l1.py) * l2.dx) / denom
        return PointF(l1.px + t * l1.dx, l1.py + t * l1.dy)
    }

    private fun orderCornersClockwise(pts: List<PointF>): List<PointF> {
        var cx = 0f
        var cy = 0f
        for (p in pts) {
            cx += p.x
            cy += p.y
        }
        cx /= pts.size
        cy /= pts.size
        // Sort clockwise around centroid starting near top-left
        val sorted = pts.sortedBy { atan2(it.y - cy, it.x - cx) }
        val tlIdx = sorted.indices.minByOrNull { sorted[it].x + sorted[it].y } ?: 0
        return List(4) { i -> sorted[(tlIdx + i) % 4] }
    }

    private fun isValidQuad(pts: List<PointF>, sourceAspect: Float): Boolean {
        if (pts.size != 4) return false
        var area = 0f
        var pos = 0
        var neg = 0
        for (i in 0 until 4) {
            val a = pts[i]
            val b = pts[(i + 1) % 4]
            val c = pts[(i + 2) % 4]
            area += (a.x * b.y - b.x * a.y)
            val cp = cross(a, b, c)
            if (cp > 0f) pos++ else if (cp < 0f) neg++

            // Angle check in true aspect space
            val v1x = (a.x - b.x) * sourceAspect
            val v1y = a.y - b.y
            val v2x = (c.x - b.x) * sourceAspect
            val v2y = c.y - b.y
            val l1 = hypot(v1x, v1y)
            val l2 = hypot(v2x, v2y)
            if (l1 < 0.08f || l2 < 0.08f) return false
            val cosAng = ((v1x * v2x + v1y * v2y) / (l1 * l2)).coerceIn(-1f, 1f)
            val deg = acos(cosAng) * (180.0 / PI)
            if (deg < 35.0 || deg > 145.0) return false
        }
        if (pos > 0 && neg > 0) return false // must be convex
        val normArea = abs(area) * 0.5f
        return normArea in 0.05f..0.99f
    }

    /**
     * Scores a candidate quadrilateral directly against the FairScan neural probability map
     * using soft IoU + inside/outside probability contrast. Produces a true calibrated
     * confidence in [0f..1f].
     */
    private fun scoreQuadAgainstProbMap(
        quad: List<PointF>,
        probs: FloatArray,
        size: Int
    ): Float {
        var intersection = 0f
        var union = 0f
        var insideSum = 0f
        var insideCount = 0
        var outsideSum = 0f
        var outsideCount = 0

        val step = 4 // 64x64 grid = 4,096 samples (< 0.2 ms)
        val inv = 1f / size.toFloat()
        var y = step / 2
        while (y < size) {
            val ny = (y + 0.5f) * inv
            val row = y * size
            var x = step / 2
            while (x < size) {
                val nx = (x + 0.5f) * inv
                val p = probs[row + x]
                val inside = pointInConvexQuad(nx, ny, quad)
                if (inside) {
                    intersection += p
                    union += 1f
                    insideSum += p
                    insideCount++
                } else {
                    union += p
                    outsideSum += p
                    outsideCount++
                }
                x += step
            }
            y += step
        }

        if (union <= 1e-3f || insideCount == 0) return 0f
        val softIoU = (intersection / union).coerceIn(0f, 1f)
        val insideMean = insideSum / insideCount
        val outsideMean = if (outsideCount > 0) outsideSum / outsideCount else 0f
        val contrast = (insideMean - outsideMean).coerceIn(0f, 1f)

        return (softIoU * 0.70f + contrast * 0.30f).coerceIn(0f, 1f)
    }

    private fun pointInConvexQuad(px: Float, py: Float, q: List<PointF>): Boolean {
        var sign = 0
        for (i in 0 until 4) {
            val a = q[i]
            val b = q[(i + 1) % 4]
            val cp = (b.x - a.x) * (py - a.y) - (b.y - a.y) * (px - a.x)
            if (abs(cp) < 1e-6f) continue
            val s = if (cp > 0f) 1 else -1
            if (sign == 0) sign = s else if (sign != s) return false
        }
        return true
    }
}
