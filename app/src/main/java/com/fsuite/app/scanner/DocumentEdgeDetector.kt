package com.fsuite.app.scanner

import android.graphics.Bitmap
import android.graphics.PointF
import androidx.camera.core.ImageProxy
import kotlin.math.abs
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
    val confidence: Float = 0f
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

    companion object {
        fun defaultInset(inset: Float = 0.08f): DocQuad = DocQuad(
            topLeft = PointF(inset, inset),
            topRight = PointF(1f - inset, inset),
            bottomRight = PointF(1f - inset, 1f - inset),
            bottomLeft = PointF(inset, 1f - inset),
            confidence = 0f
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
                confidence = to.confidence
            )
        }
    }
}

/**
 * Pure-Kotlin real-time document boundary detector.
 * Zero native/OpenCV bloat, runs in ~2-5ms per frame on a downsampled luminance grid.
 */
object DocumentEdgeDetector {

    private const val TARGET_SIZE = 128

    /**
     * Detects a document quadrilateral from a live CameraX ImageProxy (YUV_420_888),
     * automatically mapping coordinates to upright display orientation.
     */
    fun detectFromImageProxy(image: ImageProxy): DocQuad? {
        val plane = image.planes.firstOrNull() ?: return null
        val buffer = plane.buffer
        val rowStride = plane.rowStride
        val pixelStride = plane.pixelStride
        val srcW = image.width
        val srcH = image.height
        if (srcW <= 0 || srcH <= 0) return null

        val rot = ((image.imageInfo.rotationDegrees % 360) + 360) % 360
        val outW = if (rot == 90 || rot == 270) TARGET_SIZE else ((TARGET_SIZE * srcW.toFloat() / srcH).toInt().coerceIn(72, 160))
        val outH = if (rot == 90 || rot == 270) ((TARGET_SIZE * srcW.toFloat() / srcH).toInt().coerceIn(72, 160)) else TARGET_SIZE

        val lum = IntArray(outW * outH)
        val cap = buffer.capacity()

        for (oy in 0 until outH) {
            val ny = oy.toFloat() / (outH - 1).coerceAtLeast(1)
            for (ox in 0 until outW) {
                val nx = ox.toFloat() / (outW - 1).coerceAtLeast(1)
                // Inverse rotate from upright (nx, ny) to raw sensor (sx, sy)
                val (sx, sy) = when (rot) {
                    90 -> ny to (1f - nx)
                    180 -> (1f - nx) to (1f - ny)
                    270 -> (1f - ny) to nx
                    else -> nx to ny
                }
                val px = (sx * (srcW - 1)).toInt().coerceIn(0, srcW - 1)
                val py = (sy * (srcH - 1)).toInt().coerceIn(0, srcH - 1)
                val idx = py * rowStride + px * pixelStride
                val v = if (idx in 0 until cap) buffer.get(idx).toInt() and 0xFF else 0
                lum[oy * outW + ox] = v
            }
        }
        return detectFromLuminance(lum, outW, outH)
    }

    /**
     * Detects a document quad from an already-upright Bitmap (used for initial crop on capture/import).
     */
    fun detectFromBitmap(bitmap: Bitmap): DocQuad {
        val aspect = bitmap.width.toFloat() / bitmap.height.coerceAtLeast(1)
        val w = if (aspect >= 1f) TARGET_SIZE else (TARGET_SIZE * aspect).toInt().coerceIn(64, TARGET_SIZE)
        val h = if (aspect >= 1f) (TARGET_SIZE / aspect).toInt().coerceIn(64, TARGET_SIZE) else TARGET_SIZE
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
        return detectFromLuminance(lum, w, h) ?: DocQuad.defaultInset(0.05f)
    }

    private fun detectFromLuminance(lum: IntArray, w: Int, h: Int): DocQuad? {
        if (w < 32 || h < 32) return null

        // 1. Sample center region brightness vs border brightness to detect paper sheet contrast
        var centerSum = 0L
        var centerCount = 0
        for (y in (h * 3 / 10) until (h * 7 / 10)) {
            for (x in (w * 3 / 10) until (w * 7 / 10)) {
                centerSum += lum[y * w + x]
                centerCount++
            }
        }
        val centerAvg = (centerSum / centerCount.coerceAtLeast(1)).toFloat()

        // Simple 3-pixel edge border average
        var borderSum = 0L
        var borderCount = 0
        for (x in 0 until w) {
            borderSum += lum[x] + lum[w + x] + lum[(h - 1) * w + x] + lum[(h - 2) * w + x]
            borderCount += 4
        }
        for (y in 2 until h - 2) {
            borderSum += lum[y * w] + lum[y * w + 1] + lum[y * w + w - 1] + lum[y * w + w - 2]
            borderCount += 4
        }
        val borderAvg = (borderSum / borderCount.coerceAtLeast(1)).toFloat()

        val contrastDiff = centerAvg - borderAvg
        // If there is a clear bright sheet on a darker surface, use adaptive luminance mask first
        if (contrastDiff > 16f && centerAvg > 105f) {
            val threshold = borderAvg + contrastDiff * 0.44f
            val maskQuad = detectFromBrightMask(lum, w, h, threshold)
            if (maskQuad != null && maskQuad.areaFraction() in 0.14f..0.94f) {
                return maskQuad
            }
        }

        // 2. Fallback: Sobel gradient projection for lower-contrast / colorful backgrounds
        return detectFromGradient(lum, w, h)
    }

    private fun detectFromBrightMask(lum: IntArray, w: Int, h: Int, threshold: Float): DocQuad? {
        val leftX = ArrayList<Pair<Float, Float>>()
        val rightX = ArrayList<Pair<Float, Float>>()
        val topY = ArrayList<Pair<Float, Float>>()
        val bottomY = ArrayList<Pair<Float, Float>>()

        val t = threshold.toInt()
        val yStart = h / 14
        val yEnd = h - h / 14
        val xStart = w / 14
        val xEnd = w - w / 14

        for (y in yStart until yEnd step 2) {
            var lx = -1
            var rx = -1
            val rowOff = y * w
            for (x in 1 until w - 2) {
                if (lum[rowOff + x] >= t && lum[rowOff + x + 1] >= t) {
                    lx = x
                    break
                }
            }
            for (x in w - 2 downTo 1) {
                if (lum[rowOff + x] >= t && lum[rowOff + x - 1] >= t) {
                    rx = x
                    break
                }
            }
            if (lx >= 0 && rx - lx > w * 0.25f) {
                leftX.add(y.toFloat() to lx.toFloat())
                rightX.add(y.toFloat() to rx.toFloat())
            }
        }

        for (x in xStart until xEnd step 2) {
            var ty = -1
            var by = -1
            for (y in 1 until h - 2) {
                if (lum[y * w + x] >= t && lum[(y + 1) * w + x] >= t) {
                    ty = y
                    break
                }
            }
            for (y in h - 2 downTo 1) {
                if (lum[y * w + x] >= t && lum[(y - 1) * w + x] >= t) {
                    by = y
                    break
                }
            }
            if (ty >= 0 && by - ty > h * 0.25f) {
                topY.add(x.toFloat() to ty.toFloat())
                bottomY.add(x.toFloat() to by.toFloat())
            }
        }

        if (leftX.size < 8 || rightX.size < 8 || topY.size < 8 || bottomY.size < 8) return null

        // Robust linear fit (trimmed least squares): x = m*y + b for vertical edges, y = m*x + b for horizontal
        val lLine = robustFit(leftX) ?: return null
        val rLine = robustFit(rightX) ?: return null
        val tLine = robustFit(topY) ?: return null
        val bLine = robustFit(bottomY) ?: return null

        val tl = intersectHV(tLine, lLine, w, h) ?: return null
        val tr = intersectHV(tLine, rLine, w, h) ?: return null
        val br = intersectHV(bLine, rLine, w, h) ?: return null
        val bl = intersectHV(bLine, lLine, w, h) ?: return null

        // Sanity checks: must be properly ordered convex quad
        if (tl.x >= tr.x || bl.x >= br.x || tl.y >= bl.y || tr.y >= br.y) return null
        val quad = DocQuad(tl, tr, br, bl, confidence = 0.88f)
        val area = quad.areaFraction()
        return if (area in 0.14f..0.95f) quad else null
    }

    private fun detectFromGradient(lum: IntArray, w: Int, h: Int): DocQuad? {
        val rowScore = FloatArray(h)
        val colScore = FloatArray(w)
        var maxG = 0f

        for (y in 2 until h - 2) {
            for (x in 2 until w - 2) {
                val gx = abs(lum[y * w + x + 1] - lum[y * w + x - 1])
                val gy = abs(lum[(y + 1) * w + x] - lum[(y - 1) * w + x])
                if (gx > 22) colScore[x] += gx.toFloat()
                if (gy > 22) rowScore[y] += gy.toFloat()
                val g = (gx + gy).toFloat()
                if (g > maxG) maxG = g
            }
        }
        if (maxG < 40f) return null

        val maxRow = rowScore.maxOrNull() ?: return null
        val maxCol = colScore.maxOrNull() ?: return null
        if (maxRow < w * 6f || maxCol < h * 6f) return null

        val top = findOuterPeak(rowScore, 2, h / 2, maxRow * 0.42f) ?: return null
        val bottom = findOuterPeak(rowScore, h - 3, h / 2, maxRow * 0.42f, reverse = true) ?: return null
        val left = findOuterPeak(colScore, 2, w / 2, maxCol * 0.42f) ?: return null
        val right = findOuterPeak(colScore, w - 3, w / 2, maxCol * 0.42f, reverse = true) ?: return null

        val widthFrac = (right - left).toFloat() / w
        val heightFrac = (bottom - top).toFloat() / h
        if (widthFrac < 0.35f || heightFrac < 0.35f) return null
        val area = widthFrac * heightFrac
        if (area < 0.18f || area > 0.94f) return null

        val nx1 = left.toFloat() / (w - 1)
        val nx2 = right.toFloat() / (w - 1)
        val ny1 = top.toFloat() / (h - 1)
        val ny2 = bottom.toFloat() / (h - 1)
        val conf = min(0.75f, (maxRow / (w * 20f) + maxCol / (h * 20f)) * 0.4f).coerceIn(0.45f, 0.78f)
        return DocQuad(
            topLeft = PointF(nx1, ny1),
            topRight = PointF(nx2, ny1),
            bottomRight = PointF(nx2, ny2),
            bottomLeft = PointF(nx1, ny2),
            confidence = conf
        )
    }

    private fun findOuterPeak(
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

    // Line: dependent = m * independent + b
    private fun robustFit(points: List<Pair<Float, Float>>): Pair<Float, Float>? {
        if (points.size < 4) return null
        val sortedVals = points.map { it.second }.sorted()
        val median = sortedVals[sortedVals.size / 2]
        val mad = sortedVals.map { abs(it - median) }.sorted()[sortedVals.size / 2].coerceAtLeast(3f)
        val inliers = points.filter { abs(it.second - median) <= mad * 2.2f }
        val use = if (inliers.size >= 4) inliers else points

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
        val m = (num / den).toFloat().coerceIn(-0.45f, 0.45f)
        val b = (meanY - m * meanX).toFloat()
        return m to b
    }

    // Horizontal line: y = mh * x + bh; Vertical line: x = mv * y + bv
    private fun intersectHV(
        hLine: Pair<Float, Float>,
        vLine: Pair<Float, Float>,
        w: Int,
        h: Int
    ): PointF? {
        val (mh, bh) = hLine
        val (mv, bv) = vLine
        val denom = 1f - mh * mv
        if (abs(denom) < 0.05f) return null
        val x = (mv * bh + bv) / denom
        val y = mh * x + bh
        val nx = (x / (w - 1).coerceAtLeast(1)).coerceIn(0.01f, 0.99f)
        val ny = (y / (h - 1).coerceAtLeast(1)).coerceIn(0.01f, 0.99f)
        return PointF(nx, ny)
    }
}
