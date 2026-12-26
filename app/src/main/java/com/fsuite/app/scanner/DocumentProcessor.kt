package com.fsuite.app.scanner

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.PointF
import androidx.exifinterface.media.ExifInterface
import com.fsuite.app.data.ScanFilter
import java.io.ByteArrayInputStream
import java.io.File
import java.io.FileOutputStream
import java.util.UUID
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt

data class ScannedPage(
    val id: String = UUID.randomUUID().toString(),
    val rawFile: File,
    val quad: DocQuad,
    val filter: ScanFilter = ScanFilter.ORIGINAL,
    val rotationSteps: Int = 0, // multiples of 90 deg
    val brightness: Float = 0f, // -0.5..0.5
    val contrast: Float = 0f,   // -0.5..0.5
    val eraseStrokes: List<List<Pair<Float, Float>>> = emptyList() // Magic Eraser brush strokes in normalized [0..1]
)

object DocumentProcessor {

    private const val MAX_DECODE_DIM = 2200
    private const val MAX_ENHANCED_DIM = 2000

    fun saveRawCapture(
        jpegBytes: ByteArray,
        rotationHintDegrees: Int,
        outputDir: File
    ): File {
        if (!outputDir.exists()) outputDir.mkdirs()
        val decoded = decodeUprightBitmap(jpegBytes, rotationHintDegrees, MAX_DECODE_DIM)
        val outFile = File(outputDir, "raw_${System.currentTimeMillis()}_${UUID.randomUUID().toString().take(6)}.jpg")
        FileOutputStream(outFile).use { fos ->
            decoded.compress(Bitmap.CompressFormat.JPEG, 94, fos)
        }
        decoded.recycle()
        return outFile
    }

    fun decodeUprightBitmap(
        jpegBytes: ByteArray,
        rotationHintDegrees: Int = 0,
        maxDim: Int = MAX_DECODE_DIM
    ): Bitmap {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(jpegBytes, 0, jpegBytes.size, bounds)
        val sample = computeInSampleSize(bounds.outWidth, bounds.outHeight, maxDim)
        val opts = BitmapFactory.Options().apply {
            inSampleSize = sample
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        val raw = BitmapFactory.decodeByteArray(jpegBytes, 0, jpegBytes.size, opts)
            ?: throw IllegalStateException("Could not decode image")

        val exifRot = try {
            val exif = ExifInterface(ByteArrayInputStream(jpegBytes))
            when (exif.getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)) {
                ExifInterface.ORIENTATION_ROTATE_90 -> 90
                ExifInterface.ORIENTATION_ROTATE_180 -> 180
                ExifInterface.ORIENTATION_ROTATE_270 -> 270
                else -> 0
            }
        } catch (_: Exception) {
            0
        }
        val totalRot = if (exifRot != 0) exifRot else rotationHintDegrees
        return if (totalRot != 0) rotateBitmap(raw, totalRot.toFloat(), recycleSource = true) else raw
    }

    fun decodeFileBounded(file: File, maxDim: Int = MAX_DECODE_DIM): Bitmap? {
        if (!file.exists()) return null
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.absolutePath, bounds)
        val opts = BitmapFactory.Options().apply {
            inSampleSize = computeInSampleSize(bounds.outWidth, bounds.outHeight, maxDim)
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        return BitmapFactory.decodeFile(file.absolutePath, opts)
    }

    private fun computeInSampleSize(w: Int, h: Int, maxDim: Int): Int {
        var sample = 1
        val largest = max(w, h)
        while (largest / sample > maxDim * 1.4f) {
            sample *= 2
        }
        return sample.coerceAtLeast(1)
    }

    fun rotateBitmap(source: Bitmap, degrees: Float, recycleSource: Boolean = false): Bitmap {
        val norm = ((degrees % 360f) + 360f) % 360f
        if (norm == 0f) return source
        val m = Matrix().apply { postRotate(norm) }
        val rotated = Bitmap.createBitmap(source, 0, 0, source.width, source.height, m, true)
        if (recycleSource && rotated !== source) source.recycle()
        return rotated
    }

    /**
     * Performs a crisp 4-point perspective warp (homography) from normalized [0..1] quad
     * into a flat rectangular bitmap, followed by rotation, enhancement filter, and tone adjustments.
     */
    fun renderProcessedPage(
        page: ScannedPage,
        maxDim: Int = MAX_ENHANCED_DIM
    ): Bitmap? {
        // Decode with headroom when cropping/warping so sub-region crops retain full target resolution,
        // and let warpPerspective perform crisp 2-stage downsampling when >2x reduction is needed.
        val decodeBound = (maxDim * 1.6f).roundToInt().coerceIn(maxDim, 2400)
        val src = decodeFileBounded(page.rawFile, maxDim = decodeBound) ?: return null
        val warped = warpPerspective(src, page.quad, maxDim)
        if (warped !== src) src.recycle()

        val rotated = if (page.rotationSteps % 4 != 0) {
            rotateBitmap(warped, (page.rotationSteps % 4) * 90f, recycleSource = true)
        } else {
            warped
        }

        val filtered = applyFilter(rotated, page.filter)
        if (filtered !== rotated) rotated.recycle()

        val toned = if (page.brightness != 0f || page.contrast != 0f) {
            applyBrightnessContrast(filtered, page.brightness, page.contrast).also {
                if (it !== filtered) filtered.recycle()
            }
        } else {
            filtered
        }

        if (page.eraseStrokes.isNotEmpty()) {
            applyEraseStrokes(toned, page.eraseStrokes)
        }
        return toned
    }

    private fun applyEraseStrokes(bitmap: Bitmap, strokes: List<List<Pair<Float, Float>>>) {
        val mutable = if (bitmap.isMutable) bitmap else return
        val canvas = Canvas(mutable)
        val w = mutable.width.toFloat()
        val h = mutable.height.toFloat()
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
            strokeWidth = (w * 0.042f).coerceAtLeast(18f)
        }
        // Sample clean paper color from near-bright pixels to blend naturally
        val paperColor = samplePaperColor(mutable)
        paint.color = paperColor
        strokes.forEach { pts ->
            if (pts.size < 2) return@forEach
            val p = android.graphics.Path().apply {
                moveTo(pts[0].first * w, pts[0].second * h)
                for (i in 1 until pts.size) lineTo(pts[i].first * w, pts[i].second * h)
            }
            canvas.drawPath(p, paint)
        }
    }

    private fun samplePaperColor(bitmap: Bitmap): Int {
        val w = bitmap.width
        val h = bitmap.height
        val samples = mutableListOf<Int>()
        for (y in h / 8 until h * 7 / 8 step max(1, h / 10)) {
            for (x in w / 8 until w * 7 / 8 step max(1, w / 10)) {
                val c = bitmap.getPixel(x, y)
                val lum = ((c shr 16) and 0xFF) * 30 + ((c shr 8) and 0xFF) * 59 + (c and 0xFF) * 11
                if (lum > 15000) samples.add(c)
            }
        }
        return if (samples.isNotEmpty()) {
            samples.sortedBy { c ->
                ((c shr 16) and 0xFF) + ((c shr 8) and 0xFF) + (c and 0xFF)
            }[samples.size * 7 / 10]
        } else {
            Color.rgb(245, 245, 245)
        }
    }

    fun warpPerspective(src: Bitmap, quad: DocQuad, maxDim: Int = MAX_ENHANCED_DIM): Bitmap {
        val w = src.width.toFloat()
        val h = src.height.toFloat()

        val tl = PointF(quad.topLeft.x * w, quad.topLeft.y * h)
        val tr = PointF(quad.topRight.x * w, quad.topRight.y * h)
        val br = PointF(quad.bottomRight.x * w, quad.bottomRight.y * h)
        val bl = PointF(quad.bottomLeft.x * w, quad.bottomLeft.y * h)

        val topW = hypot(tr.x - tl.x, tr.y - tl.y)
        val botW = hypot(br.x - bl.x, br.y - bl.y)
        val leftH = hypot(bl.x - tl.x, bl.y - tl.y)
        val rightH = hypot(br.x - tr.x, br.y - tr.y)

        val rawOutW = max(topW, botW).roundToInt().coerceAtLeast(100)
        val rawOutH = max(leftH, rightH).roundToInt().coerceAtLeast(100)

        val scale = min(1f, maxDim.toFloat() / max(rawOutW, rawOutH).toFloat())
        val outW = (rawOutW * scale).roundToInt().coerceAtLeast(100)
        val outH = (rawOutH * scale).roundToInt().coerceAtLeast(100)

        // Stage 1: When downscaling >2x from a large capture, progressively pre-filter in <=2x steps
        // so every source pixel contributes cleanly before perspective homography (prevents text aliasing).
        var workSrc = src
        var remReduction = max(rawOutW.toFloat() / outW.toFloat(), rawOutH.toFloat() / outH.toFloat())
        while (remReduction > 2.0f && min(workSrc.width, workSrc.height) > 220) {
            val stepScale = (1.35f / remReduction).coerceIn(0.5f, 0.72f)
            val nextW = (workSrc.width * stepScale).roundToInt().coerceAtLeast(100)
            val nextH = (workSrc.height * stepScale).roundToInt().coerceAtLeast(100)
            if (nextW >= workSrc.width || nextH >= workSrc.height) break
            val actualScale = nextW.toFloat() / workSrc.width.toFloat()
            val scaled = Bitmap.createScaledBitmap(workSrc, nextW, nextH, true)
            if (workSrc !== src) workSrc.recycle()
            workSrc = scaled
            remReduction *= actualScale
        }

        // Stage 2: Perspective homography from the filtered working bitmap onto exact target bounds.
        val ww = workSrc.width.toFloat()
        val wh = workSrc.height.toFloat()
        val srcPts = floatArrayOf(
            quad.topLeft.x * ww, quad.topLeft.y * wh,
            quad.topRight.x * ww, quad.topRight.y * wh,
            quad.bottomRight.x * ww, quad.bottomRight.y * wh,
            quad.bottomLeft.x * ww, quad.bottomLeft.y * wh
        )
        val dstPts = floatArrayOf(
            0f, 0f,
            outW.toFloat(), 0f,
            outW.toFloat(), outH.toFloat(),
            0f, outH.toFloat()
        )

        val matrix = Matrix()
        val ok = matrix.setPolyToPoly(srcPts, 0, dstPts, 0, 4)
        if (!ok) {
            val fallback = Bitmap.createScaledBitmap(workSrc, outW, outH, true)
            if (workSrc !== src) workSrc.recycle()
            return fallback
        }

        val out = Bitmap.createBitmap(outW, outH, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        canvas.drawColor(Color.WHITE)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        canvas.drawBitmap(workSrc, matrix, paint)
        if (workSrc !== src) workSrc.recycle()
        return out
    }

    /**
     * Adobe Scan-grade document filters:
     * - MAGIC_COLOR: 16x16 smoothed quantile illumination normalization (levels shadows smoothly into
     *   clean uniform paper while keeping blue/black/red ink, stamps, highlights, and faint pencil vivid!).
     * - AUTO_BW: Shadow-leveled adaptive crisp black-and-white document scan without halos.
     * - GRAYSCALE: Balanced clean monochrome with ink crispness.
     * - HIGH_CONTRAST: Punchy readability for receipts & faint pencil.
     * - ORIGINAL: Faithful natural color & lighting with subtle ink-only crispness and sensor-noise calming.
     */
    fun applyFilter(src: Bitmap, filter: ScanFilter): Bitmap {
        return when (filter) {
            ScanFilter.ORIGINAL -> applyOriginalNatural(src)
            ScanFilter.GRAYSCALE -> applyColorMatrix(src, grayscaleContrastMatrix(1.18f, -12f)).also {
                refineBitmapInkCrispness(it, inkAmount = 0.30f, coring = 4, noiseSmooth = 0.22f)
            }
            ScanFilter.HIGH_CONTRAST -> applyColorMatrix(src, highContrastMatrix(1.62f, -45f)).also {
                refineBitmapInkCrispness(it, inkAmount = 0.32f, coring = 4, noiseSmooth = 0.22f)
            }
            ScanFilter.MAGIC_COLOR -> applyMagicColor(src)
            ScanFilter.AUTO_BW -> applyAdaptiveBw(src)
        }
    }

    /**
     * Preserves 100% natural color, exposure, and lighting while sharpening dark ink strokes slightly
     * and gently calming flat sensor grain so JPEG/DCT encoding compresses cleanly.
     */
    private fun applyOriginalNatural(src: Bitmap): Bitmap {
        val out = src.copy(Bitmap.Config.ARGB_8888, true)
        refineBitmapInkCrispness(out, inkAmount = 0.26f, coring = 4, noiseSmooth = 0.20f)
        return out
    }

    private class IlluminationGrid(
        val r: FloatArray,
        val g: FloatArray,
        val b: FloatArray,
        val lum: FloatArray,
        val gw: Int,
        val gh: Int
    )

    /**
     * Estimates a smooth 16x16 local paper-illumination field using upper-quantile luminance
     * sampling, dark-figure/photo outlier rejection, and 2-pass Gaussian grid smoothing.
     */
    private fun estimatePaperIlluminationGrid(
        pixels: IntArray,
        w: Int,
        h: Int,
        gridW: Int = 16,
        gridH: Int = 16
    ): IlluminationGrid {
        val size = gridW * gridH
        val bgR = FloatArray(size)
        val bgG = FloatArray(size)
        val bgB = FloatArray(size)
        val bgLum = FloatArray(size)

        val sampleList = ArrayList<Int>(256)
        for (gy in 0 until gridH) {
            val y0 = (gy * h) / gridH
            val y1 = max(y0 + 1, ((gy + 1) * h) / gridH).coerceAtMost(h)
            for (gx in 0 until gridW) {
                val x0 = (gx * w) / gridW
                val x1 = max(x0 + 1, ((gx + 1) * w) / gridW).coerceAtMost(w)
                val step = max(1, min(x1 - x0, y1 - y0) / 14)

                sampleList.clear()
                for (y in y0 until y1 step step) {
                    val row = y * w
                    for (x in x0 until x1 step step) {
                        val p = pixels[row + x]
                        val r = (p shr 16) and 0xFF
                        val g = (p shr 8) and 0xFF
                        val b = p and 0xFF
                        sampleList.add((r * 77 + g * 150 + b * 29) shr 8)
                    }
                }
                sampleList.sort()
                val p72 = if (sampleList.isNotEmpty()) sampleList[(sampleList.size * 72 / 100).coerceAtMost(sampleList.lastIndex)] else 195
                val p92 = if (sampleList.isNotEmpty()) sampleList[(sampleList.size * 92 / 100).coerceAtMost(sampleList.lastIndex)] else 220
                val hiBound = max(p72 + 4, p92)

                var accR = 0L
                var accG = 0L
                var accB = 0L
                var brightCnt = 0
                for (y in y0 until y1 step step) {
                    val row = y * w
                    for (x in x0 until x1 step step) {
                        val p = pixels[row + x]
                        val r = (p shr 16) and 0xFF
                        val g = (p shr 8) and 0xFF
                        val b = p and 0xFF
                        val l = (r * 77 + g * 150 + b * 29) shr 8
                        if (l in p72..hiBound) {
                            accR += r
                            accG += g
                            accB += b
                            brightCnt++
                        }
                    }
                }

                val idx = gy * gridW + gx
                val fallback = p92.toFloat()
                val baseR = if (brightCnt > 0) accR.toFloat() / brightCnt else fallback
                val baseG = if (brightCnt > 0) accG.toFloat() / brightCnt else fallback
                val baseB = if (brightCnt > 0) accB.toFloat() / brightCnt else fallback

                bgR[idx] = baseR.coerceIn(75f, 255f)
                bgG[idx] = baseG.coerceIn(75f, 255f)
                bgB[idx] = baseB.coerceIn(75f, 255f)
                bgLum[idx] = bgR[idx] * 0.299f + bgG[idx] * 0.587f + bgB[idx] * 0.114f
            }
        }

        // Reject dark figure/photo outliers while preserving real gradual shadow gradients across the page
        val nextR = bgR.copyOf()
        val nextG = bgG.copyOf()
        val nextB = bgB.copyOf()
        val nextLum = bgLum.copyOf()
        repeat(3) {
            for (gy in 0 until gridH) {
                for (gx in 0 until gridW) {
                    val idx = gy * gridW + gx
                    var maxNbLum = bgLum[idx]
                    for (yy in max(0, gy - 1)..min(gridH - 1, gy + 1)) {
                        for (xx in max(0, gx - 1)..min(gridW - 1, gx + 1)) {
                            val nl = bgLum[yy * gridW + xx]
                            if (nl > maxNbLum) maxNbLum = nl
                        }
                    }
                    if (bgLum[idx] < maxNbLum * 0.72f) {
                        var sumR = 0f
                        var sumG = 0f
                        var sumB = 0f
                        var cnt = 0
                        val thresh = maxNbLum * 0.78f
                        for (yy in max(0, gy - 1)..min(gridH - 1, gy + 1)) {
                            for (xx in max(0, gx - 1)..min(gridW - 1, gx + 1)) {
                                val nIdx = yy * gridW + xx
                                if (bgLum[nIdx] >= thresh) {
                                    sumR += bgR[nIdx]
                                    sumG += bgG[nIdx]
                                    sumB += bgB[nIdx]
                                    cnt++
                                }
                            }
                        }
                        if (cnt > 0) {
                            val blend = 0.72f
                            nextR[idx] = bgR[idx] * (1f - blend) + (sumR / cnt) * blend
                            nextG[idx] = bgG[idx] * (1f - blend) + (sumG / cnt) * blend
                            nextB[idx] = bgB[idx] * (1f - blend) + (sumB / cnt) * blend
                            nextLum[idx] = nextR[idx] * 0.299f + nextG[idx] * 0.587f + nextB[idx] * 0.114f
                        }
                    } else {
                        nextR[idx] = bgR[idx]
                        nextG[idx] = bgG[idx]
                        nextB[idx] = bgB[idx]
                        nextLum[idx] = bgLum[idx]
                    }
                }
            }
            System.arraycopy(nextR, 0, bgR, 0, size)
            System.arraycopy(nextG, 0, bgG, 0, size)
            System.arraycopy(nextB, 0, bgB, 0, size)
            System.arraycopy(nextLum, 0, bgLum, 0, size)
        }

        // Two Gaussian smoothing passes eliminate grid seams and halos
        val sR = smoothGridGaussian(smoothGridGaussian(bgR, gridW, gridH), gridW, gridH)
        val sG = smoothGridGaussian(smoothGridGaussian(bgG, gridW, gridH), gridW, gridH)
        val sB = smoothGridGaussian(smoothGridGaussian(bgB, gridW, gridH), gridW, gridH)
        val sLum = smoothGridGaussian(smoothGridGaussian(bgLum, gridW, gridH), gridW, gridH)
        return IlluminationGrid(sR, sG, sB, sLum, gridW, gridH)
    }

    private fun smoothGridGaussian(src: FloatArray, gw: Int, gh: Int): FloatArray {
        val out = FloatArray(src.size)
        for (y in 0 until gh) {
            for (x in 0 until gw) {
                var sum = 0f
                var wSum = 0f
                for (dy in -1..1) {
                    val yy = y + dy
                    if (yy !in 0 until gh) continue
                    val wy = if (dy == 0) 2f else 1f
                    for (dx in -1..1) {
                        val xx = x + dx
                        if (xx !in 0 until gw) continue
                        val weight = wy * if (dx == 0) 2f else 1f
                        sum += src[yy * gw + xx] * weight
                        wSum += weight
                    }
                }
                out[y * gw + x] = sum / wSum
            }
        }
        return out
    }

    private class GridXMap(
        val gx0: IntArray,
        val gx1: IntArray,
        val wx: FloatArray
    )

    private fun precomputeGridX(w: Int, gw: Int): GridXMap {
        val gx0Arr = IntArray(w)
        val gx1Arr = IntArray(w)
        val wxArr = FloatArray(w)
        for (x in 0 until w) {
            val fx = ((x + 0.5f) * gw / w - 0.5f).coerceIn(0f, (gw - 1).toFloat())
            val gx0 = fx.toInt()
            gx0Arr[x] = gx0
            gx1Arr[x] = min(gw - 1, gx0 + 1)
            wxArr[x] = fx - gx0
        }
        return GridXMap(gx0Arr, gx1Arr, wxArr)
    }

    /**
     * Ink-preserving Magic Color enhancement:
     * - Estimates local paper illumination via a 16x16 smoothed quantile grid
     * - Smoothly levels uneven shadows into clean uniform paper tones without halos
     * - Preserves & enriches blue/black/red ink, highlighters, stamps, and faint pencil strokes
     */
    private fun applyMagicColor(src: Bitmap): Bitmap {
        val w = src.width
        val h = src.height
        val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val pixels = IntArray(w * h)
        src.getPixels(pixels, 0, w, 0, 0, w, h)

        val grid = estimatePaperIlluminationGrid(pixels, w, h, gridW = 16, gridH = 16)
        val gw = grid.gw
        val gh = grid.gh
        val sR = grid.r
        val sG = grid.g
        val sB = grid.b
        val sLum = grid.lum

        val xMap = precomputeGridX(w, gw)
        val gx0Arr = xMap.gx0
        val gx1Arr = xMap.gx1
        val wxArr = xMap.wx

        val targetPaper = 248f
        val cleanPaper = 249f

        for (y in 0 until h) {
            val fy = ((y + 0.5f) * gh / h - 0.5f).coerceIn(0f, (gh - 1).toFloat())
            val gy0 = fy.toInt()
            val gy1 = min(gh - 1, gy0 + 1)
            val wy = fy - gy0
            val row = y * w
            val r0 = gy0 * gw
            val r1 = gy1 * gw

            for (x in 0 until w) {
                val gx0 = gx0Arr[x]
                val gx1 = gx1Arr[x]
                val wx = wxArr[x]

                val i00 = r0 + gx0
                val i10 = r0 + gx1
                val i01 = r1 + gx0
                val i11 = r1 + gx1

                val lr = lerp2(sR[i00], sR[i10], sR[i01], sR[i11], wx, wy)
                val lg = lerp2(sG[i00], sG[i10], sG[i01], sG[i11], wx, wy)
                val lb = lerp2(sB[i00], sB[i10], sB[i01], sB[i11], wx, wy)
                val localPaperLum = lerp2(sLum[i00], sLum[i10], sLum[i01], sLum[i11], wx, wy)

                val p = pixels[row + x]
                val origR = ((p shr 16) and 0xFF).toFloat()
                val origG = ((p shr 8) and 0xFF).toFloat()
                val origB = (p and 0xFF).toFloat()
                val origLum = origR * 0.299f + origG * 0.587f + origB * 0.114f

                val ratio = (origLum / localPaperLum.coerceAtLeast(1f)).coerceIn(0f, 1.3f)

                val normR = (origR / lr) * targetPaper
                val normG = (origG / lg) * targetPaper
                val normB = (origB / lb) * targetPaper

                val maxC = max(normR, max(normG, normB))
                val minC = min(normR, min(normG, normB))
                val dev = maxC - minC

                var nr: Float
                var ng: Float
                var nb: Float

                if (ratio >= 0.925f) {
                    // Pure neutral paper levels smoothly to uniform off-white; chromatic highlighters stay vivid
                    val neutralFactor = 1f - ((dev - 6f) / 22f).coerceIn(0f, 1f)
                    val t = ((ratio - 0.925f) / 0.045f).coerceIn(0f, 1f)
                    val smoothT = t * t * (3f - 2f * t) * neutralFactor
                    nr = normR + (cleanPaper - normR) * smoothT
                    ng = normG + (cleanPaper - normG) * smoothT
                    nb = normB + (cleanPaper - normB) * smoothT
                    if (dev > 16f) {
                        val avg = (nr + ng + nb) / 3f
                        nr = avg + (nr - avg) * 1.15f
                        ng = avg + (ng - avg) * 1.15f
                        nb = avg + (nb - avg) * 1.15f
                    }
                } else {
                    // Ink, printed text, stamps, and faint pencil strokes
                    val rawInk = ((0.925f - ratio) / 0.50f).coerceIn(0f, 1f)
                    val inkCurve = sqrt(rawInk)
                    val chromaWeight = ((dev - 16f) / 72f).coerceIn(0f, 1f)
                    val darken = 1f - inkCurve * 0.37f * (1f - 0.50f * chromaWeight)
                    nr = normR * darken
                    ng = normG * darken
                    nb = normB * darken
                    val avg = (nr + ng + nb) / 3f
                    nr = avg + (nr - avg) * 1.24f
                    ng = avg + (ng - avg) * 1.24f
                    nb = avg + (nb - avg) * 1.24f
                }

                val ri = nr.toInt().coerceIn(0, 255)
                val gi = ng.toInt().coerceIn(0, 255)
                val bi = nb.toInt().coerceIn(0, 255)
                pixels[row + x] = (0xFF shl 24) or (ri shl 16) or (gi shl 8) or bi
            }
        }

        refineInkCrispnessInPlace(pixels, w, h, inkAmount = 0.34f, coring = 4, noiseSmooth = 0.24f)
        out.setPixels(pixels, 0, w, 0, 0, w, h)
        return out
    }

    /**
     * Handwriting-safe adaptive B&W:
     * - Levels uneven shadows first via the 16x16 smoothed quantile paper-illumination grid (zero halos)
     * - Combines paper-normalized luminance with a fine-scale local integral mean so faint pencil,
     *   thin ballpoint pen, and small 8pt text remain crisp and dark on clean uniform white paper.
     */
    private fun applyAdaptiveBw(src: Bitmap): Bitmap {
        val w = src.width
        val h = src.height
        val pixels = IntArray(w * h)
        src.getPixels(pixels, 0, w, 0, 0, w, h)

        val grid = estimatePaperIlluminationGrid(pixels, w, h, gridW = 16, gridH = 16)
        val gw = grid.gw
        val gh = grid.gh
        val sLum = grid.lum

        val xMap = precomputeGridX(w, gw)
        val gx0Arr = xMap.gx0
        val gx1Arr = xMap.gx1
        val wxArr = xMap.wx

        // Shadow-leveled luminance relative to uniform 250 paper
        val normLum = IntArray(w * h)
        for (y in 0 until h) {
            val fy = ((y + 0.5f) * gh / h - 0.5f).coerceIn(0f, (gh - 1).toFloat())
            val gy0 = fy.toInt()
            val gy1 = min(gh - 1, gy0 + 1)
            val wy = fy - gy0
            val row = y * w
            val r0 = gy0 * gw
            val r1 = gy1 * gw
            for (x in 0 until w) {
                val gx0 = gx0Arr[x]
                val gx1 = gx1Arr[x]
                val wx = wxArr[x]
                val localPaperLum = lerp2(
                    sLum[r0 + gx0], sLum[r0 + gx1],
                    sLum[r1 + gx0], sLum[r1 + gx1],
                    wx, wy
                ).coerceAtLeast(1f)
                val p = pixels[row + x]
                val r = (p shr 16) and 0xFF
                val g = (p shr 8) and 0xFF
                val b = p and 0xFF
                val origLum = (r * 77 + g * 150 + b * 29) shr 8
                normLum[row + x] = ((origLum / localPaperLum) * 250f).roundToInt().coerceIn(0, 255)
            }
        }

        val iw = w + 1
        val integral = LongArray((w + 1) * (h + 1))
        for (y in 0 until h) {
            var rowSum = 0L
            val srcRow = y * w
            val dstRow = (y + 1) * iw
            val prevRow = y * iw
            for (x in 0 until w) {
                rowSum += normLum[srcRow + x]
                integral[dstRow + x + 1] = integral[prevRow + x + 1] + rowSum
            }
        }

        val radius = max(10, min(w, h) / 48)
        for (y in 0 until h) {
            val y1 = max(0, y - radius)
            val y2 = min(h - 1, y + radius)
            val srcRow = y * w
            for (x in 0 until w) {
                val x1 = max(0, x - radius)
                val x2 = min(w - 1, x + radius)
                val count = ((x2 - x1 + 1) * (y2 - y1 + 1)).toLong()
                val sum = integral[(y2 + 1) * iw + (x2 + 1)] -
                    integral[y1 * iw + (x2 + 1)] -
                    integral[(y2 + 1) * iw + x1] +
                    integral[y1 * iw + x1]
                val localMean = sum.toFloat() / count
                val v = normLum[srcRow + x].toFloat()

                val lowThresh = min(195f, localMean * 0.87f)
                val highThresh = max(lowThresh + 12f, min(234f, localMean * 0.965f))
                val outVal = when {
                    v <= lowThresh -> 16
                    v >= highThresh -> 255
                    else -> {
                        val t = ((v - lowThresh) / (highThresh - lowThresh)).coerceIn(0f, 1f)
                        val shaped = t * (0.55f + 0.45f * t)
                        (16f + shaped * 239f).toInt().coerceIn(16, 255)
                    }
                }
                pixels[srcRow + x] = (0xFF shl 24) or (outVal shl 16) or (outVal shl 8) or outVal
            }
        }

        refineInkCrispnessInPlace(pixels, w, h, inkAmount = 0.20f, coring = 5, noiseSmooth = 0.15f)
        val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        out.setPixels(pixels, 0, w, 0, 0, w, h)
        return out
    }

    private fun refineBitmapInkCrispness(
        bitmap: Bitmap,
        inkAmount: Float,
        coring: Int,
        noiseSmooth: Float
    ) {
        if (!bitmap.isMutable || bitmap.width < 3 || bitmap.height < 3) return
        val w = bitmap.width
        val h = bitmap.height
        val pixels = IntArray(w * h)
        bitmap.getPixels(pixels, 0, w, 0, 0, w, h)
        refineInkCrispnessInPlace(pixels, w, h, inkAmount, coring, noiseSmooth)
        bitmap.setPixels(pixels, 0, w, 0, 0, w, h)
    }

    /**
     * Asymmetric ink-aware unsharp & bilateral flat-noise calming pass:
     * - Darkens/sharpens ink & text strokes relative to local 3x3 Gaussian neighborhood (never brightens paper!)
     * - Gently smooths tiny sensor grain on flat surfaces only where 4-neighbors stay within +/-10 lum,
     *   preserving faint pencil strokes and crisp edges while improving JPEG/DCT compressibility.
     */
    private fun refineInkCrispnessInPlace(
        pixels: IntArray,
        w: Int,
        h: Int,
        inkAmount: Float,
        coring: Int,
        noiseSmooth: Float
    ) {
        if (w < 3 || h < 3) return
        val lum = IntArray(w * h)
        for (i in pixels.indices) {
            val p = pixels[i]
            val r = (p shr 16) and 0xFF
            val g = (p shr 8) and 0xFF
            val b = p and 0xFF
            lum[i] = (r * 77 + g * 150 + b * 29) shr 8
        }

        val srcPixels = pixels.copyOf()
        for (y in 1 until h - 1) {
            val row = y * w
            val top = row - w
            val bot = row + w
            for (x in 1 until w - 1) {
                val idx = row + x
                val cLum = lum[idx]
                val blurLum = (
                    lum[top + x - 1] + 2 * lum[top + x] + lum[top + x + 1] +
                        2 * lum[idx - 1] + 4 * cLum + 2 * lum[idx + 1] +
                        lum[bot + x - 1] + 2 * lum[bot + x] + lum[bot + x + 1] + 8
                    ) shr 4
                val diff = cLum - blurLum

                if (diff < -coring && cLum > 2) {
                    val excess = diff + coring // negative
                    val targetLum = (cLum + excess * inkAmount).coerceIn(0f, cLum.toFloat())
                    val scale = targetLum / cLum.toFloat()
                    val p = srcPixels[idx]
                    val r = (((p shr 16) and 0xFF) * scale).roundToInt().coerceIn(0, 255)
                    val g = (((p shr 8) and 0xFF) * scale).roundToInt().coerceIn(0, 255)
                    val b = ((p and 0xFF) * scale).roundToInt().coerceIn(0, 255)
                    pixels[idx] = (0xFF shl 24) or (r shl 16) or (g shl 8) or b
                } else if (noiseSmooth > 0f && abs(diff) <= coring) {
                    // Edge-preserving 4-neighbor bilateral blend for flat-region sensor noise
                    val pC = srcPixels[idx]
                    var rSum = ((pC shr 16) and 0xFF) * 2
                    var gSum = ((pC shr 8) and 0xFF) * 2
                    var bSum = (pC and 0xFF) * 2
                    var wSum = 2

                    val lL = lum[idx - 1]
                    if (abs(lL - cLum) <= 10) {
                        val p = srcPixels[idx - 1]
                        rSum += (p shr 16) and 0xFF; gSum += (p shr 8) and 0xFF; bSum += p and 0xFF; wSum++
                    }
                    val lR = lum[idx + 1]
                    if (abs(lR - cLum) <= 10) {
                        val p = srcPixels[idx + 1]
                        rSum += (p shr 16) and 0xFF; gSum += (p shr 8) and 0xFF; bSum += p and 0xFF; wSum++
                    }
                    val lU = lum[top + x]
                    if (abs(lU - cLum) <= 10) {
                        val p = srcPixels[top + x]
                        rSum += (p shr 16) and 0xFF; gSum += (p shr 8) and 0xFF; bSum += p and 0xFF; wSum++
                    }
                    val lD = lum[bot + x]
                    if (abs(lD - cLum) <= 10) {
                        val p = srcPixels[bot + x]
                        rSum += (p shr 16) and 0xFF; gSum += (p shr 8) and 0xFF; bSum += p and 0xFF; wSum++
                    }

                    if (wSum > 3) {
                        val avgR = rSum.toFloat() / wSum
                        val avgG = gSum.toFloat() / wSum
                        val avgB = bSum.toFloat() / wSum
                        val r0 = (pC shr 16) and 0xFF
                        val g0 = (pC shr 8) and 0xFF
                        val b0 = pC and 0xFF
                        val r = (r0 + (avgR - r0) * noiseSmooth).roundToInt().coerceIn(0, 255)
                        val g = (g0 + (avgG - g0) * noiseSmooth).roundToInt().coerceIn(0, 255)
                        val b = (b0 + (avgB - b0) * noiseSmooth).roundToInt().coerceIn(0, 255)
                        pixels[idx] = (0xFF shl 24) or (r shl 16) or (g shl 8) or b
                    }
                }
            }
        }
    }

    private fun lerp2(v00: Float, v10: Float, v01: Float, v11: Float, wx: Float, wy: Float): Float {
        val top = v00 + (v10 - v00) * wx
        val bot = v01 + (v11 - v01) * wx
        return top + (bot - top) * wy
    }

    private fun grayscaleContrastMatrix(contrast: Float, brightness: Float): ColorMatrix {
        val gray = ColorMatrix().apply { setSaturation(0f) }
        val c = contrast
        val t = (1f - c) * 128f + brightness
        val bc = ColorMatrix(
            floatArrayOf(
                c, 0f, 0f, 0f, t,
                0f, c, 0f, 0f, t,
                0f, 0f, c, 0f, t,
                0f, 0f, 0f, 1f, 0f
            )
        )
        gray.postConcat(bc)
        return gray
    }

    private fun highContrastMatrix(contrast: Float, brightness: Float): ColorMatrix {
        val t = (1f - contrast) * 128f + brightness
        return ColorMatrix(
            floatArrayOf(
                contrast, 0f, 0f, 0f, t,
                0f, contrast, 0f, 0f, t,
                0f, 0f, contrast, 0f, t,
                0f, 0f, 0f, 1f, 0f
            )
        ).also {
            val sat = ColorMatrix().apply { setSaturation(1.22f) }
            it.postConcat(sat)
        }
    }

    private fun applyBrightnessContrast(src: Bitmap, brightness: Float, contrast: Float): Bitmap {
        val c = (1f + contrast).coerceIn(0.4f, 2.0f)
        val b = brightness * 255f
        val t = (1f - c) * 128f + b
        val cm = ColorMatrix(
            floatArrayOf(
                c, 0f, 0f, 0f, t,
                0f, c, 0f, 0f, t,
                0f, 0f, c, 0f, t,
                0f, 0f, 0f, 1f, 0f
            )
        )
        return applyColorMatrix(src, cm)
    }

    private fun applyColorMatrix(src: Bitmap, matrix: ColorMatrix): Bitmap {
        val out = Bitmap.createBitmap(src.width, src.height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            colorFilter = ColorMatrixColorFilter(matrix)
        }
        canvas.drawBitmap(src, 0f, 0f, paint)
        return out
    }
}
