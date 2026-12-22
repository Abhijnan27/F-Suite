package com.fsuite.app.scanner

import android.graphics.Bitmap
import android.graphics.PointF
import androidx.camera.core.ImageProxy
import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min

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

    fun reset() {
        lockedQuad = null
        candidateQuad = null
        candidateHits = 0
        droppedFrames = 0
    }

    fun update(detected: DocQuad?): DocQuad? {
        if (detected == null) {
            droppedFrames++
            if (droppedFrames > maxDroppedFrames) {
                lockedQuad = null
                candidateQuad = null
                candidateHits = 0
            }
            return lockedQuad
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
            return lockedQuad
        }

        val maxDelta = current.maxCornerDelta(detected)
        // Small noise jitter: keep quad literally glued in place
        if (maxDelta < deadzoneThreshold) {
            return current.copy(confidence = detected.confidence)
        }

        // Moderate movement: adaptive smooth tracking
        if (maxDelta < 0.16f) {
            val alpha = when {
                maxDelta < 0.03f -> 0.16f
                maxDelta < 0.07f -> 0.28f
                else -> 0.44f
            }
            val next = DocQuad.lerp(current, detected, alpha)
            lockedQuad = next
            candidateQuad = null
            candidateHits = 0
            return next
        }

        // Sudden huge jump (likely glitch OR user pointed at a totally new page):
        // require 3 consistent frames before switching!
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
        }
        return lockedQuad
    }
}

/**
 * Upgraded pure-Kotlin document boundary detector:
 * - Gaussian pre-smoothing kills sensor noise and dense handwriting texture
 * - Otsu adaptive thresholding separates paper sheet from desk/background
 * - Central connected-component isolation ignores lamps, windows & bright corners
 * - Trimmed linear edge regression + strict convexity/angle/aspect validation
 */
object DocumentEdgeDetector {

    private const val TARGET_MAX = 152

    fun detectFromImageProxy(image: ImageProxy): DocQuad? {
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
            outH = (TARGET_MAX / aspect).toInt().coerceIn(72, TARGET_MAX)
        } else {
            outH = TARGET_MAX
            outW = (TARGET_MAX * aspect).toInt().coerceIn(72, TARGET_MAX)
        }

        val lum = IntArray(outW * outH)
        val cap = buffer.capacity()

        for (oy in 0 until outH) {
            val ny = oy.toFloat() / (outH - 1).coerceAtLeast(1)
            for (ox in 0 until outW) {
                val nx = ox.toFloat() / (outW - 1).coerceAtLeast(1)
                val (sx, sy) = when (rot) {
                    90 -> ny to (1f - nx)
                    180 -> (1f - nx) to (1f - ny)
                    270 -> (1f - ny) to nx
                    else -> nx to ny
                }
                val px = (sx * (srcW - 1)).toInt().coerceIn(0, srcW - 1)
                val py = (sy * (srcH - 1)).toInt().coerceIn(0, srcH - 1)
                val idx = py * rowStride + px * pixelStride
                lum[oy * outW + ox] = if (idx in 0 until cap) buffer.get(idx).toInt() and 0xFF else 0
            }
        }
        return detectFromLuminance(lum, outW, outH, aspect)
    }

    fun detectFromBitmap(bitmap: Bitmap): DocQuad {
        val aspect = bitmap.width.toFloat() / bitmap.height.coerceAtLeast(1)
        val w = if (aspect >= 1f) TARGET_MAX else (TARGET_MAX * aspect).toInt().coerceIn(72, TARGET_MAX)
        val h = if (aspect >= 1f) (TARGET_MAX / aspect).toInt().coerceIn(72, TARGET_MAX) else TARGET_MAX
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

    private fun detectFromLuminance(rawLum: IntArray, w: Int, h: Int, sourceAspect: Float): DocQuad? {
        if (w < 40 || h < 40) return null

        // 1. 3x3 smoothing to erase sensor grain and handwritten pen strokes inside the page
        val smooth = boxBlur3x3(rawLum, w, h)

        // 2. Measure center vs border brightness
        var centerSum = 0L
        var centerCount = 0
        for (y in (h * 3 / 10) until (h * 7 / 10)) {
            for (x in (w * 3 / 10) until (w * 7 / 10)) {
                centerSum += smooth[y * w + x]
                centerCount++
            }
        }
        val centerAvg = centerSum.toFloat() / centerCount.coerceAtLeast(1)

        var borderSum = 0L
        var borderCount = 0
        for (x in 0 until w) {
            borderSum += smooth[x] + smooth[w + x] + smooth[(h - 1) * w + x] + smooth[(h - 2) * w + x]
            borderCount += 4
        }
        for (y in 2 until h - 2) {
            borderSum += smooth[y * w] + smooth[y * w + 1] + smooth[y * w + w - 1] + smooth[y * w + w - 2]
            borderCount += 4
        }
        val borderAvg = borderSum.toFloat() / borderCount.coerceAtLeast(1)

        // 3. Connected-component paper sheet detection (using Otsu threshold!)
        if (centerAvg - borderAvg > 14f && centerAvg > 95f) {
            val otsu = computeOtsuThreshold(smooth)
            val blendedThreshold = (otsu * 0.55f + (borderAvg + (centerAvg - borderAvg) * 0.42f) * 0.45f)
                .toInt().coerceIn(60, 230)
            val blobQuad = detectCentralBrightBlob(smooth, w, h, blendedThreshold, sourceAspect)
            if (blobQuad != null) return blobQuad
        }

        // 4. Fallback: Strong outer Sobel gradient lines (great for colored books, screens, receipts)
        return detectFromOuterGradients(smooth, w, h, sourceAspect)
    }

    private fun detectCentralBrightBlob(
        lum: IntArray,
        w: Int,
        h: Int,
        threshold: Int,
        sourceAspect: Float
    ): DocQuad? {
        val total = w * h
        val mask = BooleanArray(total)
        for (i in 0 until total) {
            mask[i] = lum[i] >= threshold
        }

        // Find the largest bright connected component that overlaps the center region
        val visited = BooleanArray(total)
        val queue = IntArray(total)
        var bestComponent: BooleanArray? = null
        var bestScore = 0f

        val cx1 = w * 3 / 10
        val cx2 = w * 7 / 10
        val cy1 = h * 3 / 10
        val cy2 = h * 7 / 10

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
                if (areaFrac < 0.14f || areaFrac > 0.94f) continue
                // Heavily penalize blobs that flood the entire frame border
                val borderFrac = touchesBorder.toFloat() / (2 * (w + h))
                val avgX = (sumX.toFloat() / count) / w
                val avgY = (sumY.toFloat() / count) / h
                val centerDist = hypot(avgX - 0.5f, avgY - 0.5f)
                val score = areaFrac * (1f - centerDist * 0.7f) * (1f - borderFrac * 0.8f)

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
            if (lx >= 0 && rx - lx > w * 0.22f) {
                leftPts.add(y.toFloat() to lx.toFloat())
                rightPts.add(y.toFloat() to rx.toFloat())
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
            if (ty >= 0 && by - ty > h * 0.22f) {
                topPts.add(x.toFloat() to ty.toFloat())
                bottomPts.add(x.toFloat() to by.toFloat())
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

        val candidate = DocQuad(tl, tr, br, bl, confidence = 0.92f, sourceAspect = sourceAspect)
        return if (isValidDocumentQuad(candidate)) candidate else null
    }

    private fun detectFromOuterGradients(
        lum: IntArray,
        w: Int,
        h: Int,
        sourceAspect: Float
    ): DocQuad? {
        val rowScore = FloatArray(h)
        val colScore = FloatArray(w)
        var strongCount = 0

        for (y in 3 until h - 3) {
            for (x in 3 until w - 3) {
                val gx = abs(
                    (lum[(y - 1) * w + x + 1] + 2 * lum[y * w + x + 1] + lum[(y + 1) * w + x + 1]) -
                        (lum[(y - 1) * w + x - 1] + 2 * lum[y * w + x - 1] + lum[(y + 1) * w + x - 1])
                )
                val gy = abs(
                    (lum[(y + 1) * w + x - 1] + 2 * lum[(y + 1) * w + x] + lum[(y + 1) * w + x + 1]) -
                        (lum[(y - 1) * w + x - 1] + 2 * lum[(y - 1) * w + x] + lum[(y - 1) * w + x + 1])
                )
                if (gx > 64) { colScore[x] += gx.toFloat(); strongCount++ }
                if (gy > 64) { rowScore[y] += gy.toFloat(); strongCount++ }
            }
        }
        if (strongCount < 40) return null

        val maxRow = rowScore.maxOrNull() ?: return null
        val maxCol = colScore.maxOrNull() ?: return null
        if (maxRow < w * 14f || maxCol < h * 14f) return null

        val top = findStrongOuterPeak(rowScore, 3, h * 45 / 100, maxRow * 0.48f) ?: return null
        val bottom = findStrongOuterPeak(rowScore, h - 4, h * 55 / 100, maxRow * 0.48f, reverse = true) ?: return null
        val left = findStrongOuterPeak(colScore, 3, w * 45 / 100, maxCol * 0.48f) ?: return null
        val right = findStrongOuterPeak(colScore, w - 4, w * 55 / 100, maxCol * 0.48f, reverse = true) ?: return null

        val nx1 = left.toFloat() / (w - 1)
        val nx2 = right.toFloat() / (w - 1)
        val ny1 = top.toFloat() / (h - 1)
        val ny2 = bottom.toFloat() / (h - 1)

        val candidate = DocQuad(
            topLeft = PointF(nx1, ny1),
            topRight = PointF(nx2, ny1),
            bottomRight = PointF(nx2, ny2),
            bottomLeft = PointF(nx1, ny2),
            confidence = 0.76f,
            sourceAspect = sourceAspect
        )
        return if (isValidDocumentQuad(candidate)) candidate else null
    }

    private fun isValidDocumentQuad(q: DocQuad): Boolean {
        val pts = q.asList()
        if (q.topLeft.x >= q.topRight.x || q.bottomLeft.x >= q.bottomRight.x) return false
        if (q.topLeft.y >= q.bottomLeft.y || q.topRight.y >= q.bottomRight.y) return false

        val area = q.areaFraction()
        if (area < 0.16f || area > 0.94f) return false

        val topLen = hypot(q.topRight.x - q.topLeft.x, q.topRight.y - q.topLeft.y)
        val botLen = hypot(q.bottomRight.x - q.bottomLeft.x, q.bottomRight.y - q.bottomLeft.y)
        val leftLen = hypot(q.bottomLeft.x - q.topLeft.x, q.bottomLeft.y - q.topLeft.y)
        val rightLen = hypot(q.bottomRight.x - q.topRight.x, q.bottomRight.y - q.topRight.y)

        if (min(min(topLen, botLen), min(leftLen, rightLen)) < 0.22f) return false
        if (max(topLen, botLen) / min(topLen, botLen) > 2.0f) return false
        if (max(leftLen, rightLen) / min(leftLen, rightLen) > 2.0f) return false

        // Convexity + interior angle check (45°..135°)
        for (i in 0 until 4) {
            val prev = pts[(i + 3) % 4]
            val curr = pts[i]
            val next = pts[(i + 1) % 4]
            val ax = prev.x - curr.x
            val ay = prev.y - curr.y
            val bx = next.x - curr.x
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

    private fun boxBlur3x3(src: IntArray, w: Int, h: Int): IntArray {
        val out = IntArray(w * h)
        for (y in 0 until h) {
            val y0 = max(0, y - 1)
            val y1 = min(h - 1, y + 1)
            for (x in 0 until w) {
                val x0 = max(0, x - 1)
                val x1 = min(w - 1, x + 1)
                var sum = 0
                var cnt = 0
                for (yy in y0..y1) {
                    val row = yy * w
                    for (xx in x0..x1) {
                        sum += src[row + xx]
                        cnt++
                    }
                }
                out[y * w + x] = sum / cnt
            }
        }
        return out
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

    private fun findStrongOuterPeak(
        scores: FloatArray,
        start: Int,
        limit: Int,
        threshold: Float,
        reverse: Boolean = false
    ): Int? {
        if (!reverse) {
            for (i in start until limit) {
                if (scores[i] >= threshold) {
                    var best = i
                    for (j in i until min(i + 5, limit)) {
                        if (scores[j] > scores[best]) best = j
                    }
                    return best
                }
            }
        } else {
            for (i in start downTo limit) {
                if (scores[i] >= threshold) {
                    var best = i
                    for (j in i downTo max(i - 5, limit)) {
                        if (scores[j] > scores[best]) best = j
                    }
                    return best
                }
            }
        }
        return null
    }

    private fun robustFit(points: List<Pair<Float, Float>>): Pair<Float, Float>? {
        if (points.size < 6) return null
        val sortedVals = points.map { it.second }.sorted()
        val median = sortedVals[sortedVals.size / 2]
        val mad = sortedVals.map { abs(it - median) }.sorted()[sortedVals.size / 2].coerceAtLeast(2.5f)
        val inliers = points.filter { abs(it.second - median) <= mad * 2.0f }
        val use = if (inliers.size >= 5) inliers else points

        var sumX = 0.0
        var sumY = 0.0
        for ((x, y) in use) {
            sumX += x
            sumY += y
        }
        val meanX = sumX / use.size
        val meanY = sumY / use.size
        var num = 0.0
        var den = 0.0
        for ((x, y) in use) {
            val dx = x - meanX
            num += dx * (y - meanY)
            den += dx * dx
        }
        if (den < 1e-4) return 0f to meanY.toFloat()
        val m = (num / den).toFloat().coerceIn(-0.42f, 0.42f)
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
        val nx = (x / (w - 1).coerceAtLeast(1)).coerceIn(0.01f, 0.99f)
        val ny = (y / (h - 1).coerceAtLeast(1)).coerceIn(0.01f, 0.99f)
        return PointF(nx, ny)
    }
}
