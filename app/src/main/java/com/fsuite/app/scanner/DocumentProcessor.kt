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
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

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
        val src = decodeFileBounded(page.rawFile, maxDim = maxDim) ?: return null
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

        var outW = max(topW, botW).roundToInt().coerceAtLeast(100)
        var outH = max(leftH, rightH).roundToInt().coerceAtLeast(100)

        val scale = min(1f, maxDim.toFloat() / max(outW, outH).toFloat())
        outW = (outW * scale).roundToInt().coerceAtLeast(100)
        outH = (outH * scale).roundToInt().coerceAtLeast(100)

        val srcPts = floatArrayOf(tl.x, tl.y, tr.x, tr.y, br.x, br.y, bl.x, bl.y)
        val dstPts = floatArrayOf(0f, 0f, outW.toFloat(), 0f, outW.toFloat(), outH.toFloat(), 0f, outH.toFloat())

        val matrix = Matrix()
        val ok = matrix.setPolyToPoly(srcPts, 0, dstPts, 0, 4)
        if (!ok) {
            return Bitmap.createScaledBitmap(src, outW, outH, true)
        }

        val out = Bitmap.createBitmap(outW, outH, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        canvas.drawColor(Color.WHITE)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        canvas.drawBitmap(src, matrix, paint)
        return out
    }

    /**
     * Adobe Scan-grade document filters:
     * - MAGIC_COLOR: Local background illumination normalization (removes shadows & turns paper crisp white
     *   while keeping blue ink, stamps, highlights, and logos rich and vivid!).
     * - AUTO_BW: Adaptive crisp black-and-white document scan.
     * - GRAYSCALE: Balanced clean monochrome.
     * - HIGH_CONTRAST: Punchy readability for receipts & faint pencil.
     * - ORIGINAL: Clean untouched perspective crop.
     */
    fun applyFilter(src: Bitmap, filter: ScanFilter): Bitmap {
        return when (filter) {
            ScanFilter.ORIGINAL -> src.copy(Bitmap.Config.ARGB_8888, false)
            ScanFilter.GRAYSCALE -> applyColorMatrix(src, grayscaleContrastMatrix(1.18f, -12f))
            ScanFilter.HIGH_CONTRAST -> applyColorMatrix(src, highContrastMatrix(1.62f, -45f))
            ScanFilter.MAGIC_COLOR -> applyMagicColor(src)
            ScanFilter.AUTO_BW -> applyAdaptiveBw(src)
        }
    }

    /**
     * Ink-preserving Magic Color enhancement:
     * - Estimates local paper illumination using the 85th percentile (never fragile max pixel)
     * - Gently lifts shadows without overexposing or washing out faint handwriting
     * - Explicitly DARKENS & sharpens pen, pencil, stamps, and printed text relative to paper
     * - Zero harsh white blowout!
     */
    private fun applyMagicColor(src: Bitmap): Bitmap {
        val w = src.width
        val h = src.height
        val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val pixels = IntArray(w * h)
        src.getPixels(pixels, 0, w, 0, 0, w, h)

        val gridW = 12
        val gridH = 12
        val cellW = max(1, w / gridW)
        val cellH = max(1, h / gridH)
        val bgR = FloatArray(gridW * gridH)
        val bgG = FloatArray(gridW * gridH)
        val bgB = FloatArray(gridW * gridH)
        val bgLum = FloatArray(gridW * gridH)

        val sampleList = ArrayList<Int>(100)
        for (gy in 0 until gridH) {
            val y0 = gy * cellH
            val y1 = min(h, if (gy == gridH - 1) h else y0 + cellH)
            for (gx in 0 until gridW) {
                val x0 = gx * cellW
                val x1 = min(w, if (gx == gridW - 1) w else x0 + cellW)
                val step = max(1, min(x1 - x0, y1 - y0) / 9)
                sampleList.clear()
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
                        val l = (r * 30 + g * 59 + b * 11) / 100
                        sampleList.add(l)
                    }
                }
                sampleList.sort()
                val p85 = if (sampleList.isNotEmpty()) sampleList[(sampleList.size * 85 / 100).coerceAtMost(sampleList.lastIndex)] else 210
                val p75 = if (sampleList.isNotEmpty()) sampleList[(sampleList.size * 75 / 100).coerceAtMost(sampleList.lastIndex)] else 195
                for (y in y0 until y1 step step) {
                    val row = y * w
                    for (x in x0 until x1 step step) {
                        val p = pixels[row + x]
                        val r = (p shr 16) and 0xFF
                        val g = (p shr 8) and 0xFF
                        val b = p and 0xFF
                        val l = (r * 30 + g * 59 + b * 11) / 100
                        if (l >= p75 && l <= p85 + 12) {
                            accR += r; accG += g; accB += b; brightCnt++
                        }
                    }
                }
                val idx = gy * gridW + gx
                val baseR = if (brightCnt > 0) accR.toFloat() / brightCnt else p85.toFloat()
                val baseG = if (brightCnt > 0) accG.toFloat() / brightCnt else p85.toFloat()
                val baseB = if (brightCnt > 0) accB.toFloat() / brightCnt else p85.toFloat()
                // Conservative floor prevents dim areas from blowing out
                bgR[idx] = baseR.coerceIn(135f, 255f)
                bgG[idx] = baseG.coerceIn(135f, 255f)
                bgB[idx] = baseB.coerceIn(135f, 255f)
                bgLum[idx] = bgR[idx] * 0.299f + bgG[idx] * 0.587f + bgB[idx] * 0.114f
            }
        }

        // Smooth 3x3 illumination map to avoid blocky patches
        val sR = smoothGrid(bgR, gridW, gridH)
        val sG = smoothGrid(bgG, gridW, gridH)
        val sB = smoothGrid(bgB, gridW, gridH)
        val sLum = smoothGrid(bgLum, gridW, gridH)

        for (y in 0 until h) {
            val fy = (y.toFloat() / cellH - 0.5f).coerceIn(0f, (gridH - 1).toFloat())
            val gy0 = fy.toInt()
            val gy1 = min(gridH - 1, gy0 + 1)
            val wy = fy - gy0
            val row = y * w

            for (x in 0 until w) {
                val fx = (x.toFloat() / cellW - 0.5f).coerceIn(0f, (gridW - 1).toFloat())
                val gx0 = fx.toInt()
                val gx1 = min(gridW - 1, gx0 + 1)
                val wx = fx - gx0

                val i00 = gy0 * gridW + gx0
                val i10 = gy0 * gridW + gx1
                val i01 = gy1 * gridW + gx0
                val i11 = gy1 * gridW + gx1

                val lr = lerp2(sR[i00], sR[i10], sR[i01], sR[i11], wx, wy)
                val lg = lerp2(sG[i00], sG[i10], sG[i01], sG[i11], wx, wy)
                val lb = lerp2(sB[i00], sB[i10], sB[i01], sB[i11], wx, wy)
                val localPaperLum = lerp2(sLum[i00], sLum[i10], sLum[i01], sLum[i11], wx, wy)

                val p = pixels[row + x]
                val origR = ((p shr 16) and 0xFF).toFloat()
                val origG = ((p shr 8) and 0xFF).toFloat()
                val origB = (p and 0xFF).toFloat()
                val origLum = origR * 0.299f + origG * 0.587f + origB * 0.114f

                // Ratio relative to local paper surface: 1.0 = paper, < 0.88 = handwriting / ink / print!
                val ratio = (origLum / localPaperLum.coerceAtLeast(1f)).coerceIn(0f, 1.3f)

                // Natural white-balanced paper target (off-white 246 instead of blinding clipped 255)
                val normR = (origR / lr) * 246f
                val normG = (origG / lg) * 246f
                val normB = (origB / lb) * 246f

                // Partial gentle lift: keeps document natural and NEVER washes out light ink
                var nr = normR * 0.58f + origR * 0.42f
                var ng = normG * 0.58f + origG * 0.42f
                var nb = normB * 0.58f + origB * 0.42f

                // Explicit ink-preservation curve: darken handwriting/pencil/text cleanly!
                if (ratio < 0.90f) {
                    val inkStrength = ((0.90f - ratio) / 0.55f).coerceIn(0f, 1f)
                    val darken = 1f - inkStrength * 0.34f
                    nr *= darken
                    ng *= darken
                    nb *= darken
                    // Preserve & slightly enrich blue/red pen ink & stamps
                    val avg = (nr + ng + nb) / 3f
                    nr = avg + (nr - avg) * 1.18f
                    ng = avg + (ng - avg) * 1.18f
                    nb = avg + (nb - avg) * 1.18f
                }

                pixels[row + x] = Color.rgb(
                    nr.toInt().coerceIn(0, 255),
                    ng.toInt().coerceIn(0, 255),
                    nb.toInt().coerceIn(0, 255)
                )
            }
        }

        out.setPixels(pixels, 0, w, 0, 0, w, h)
        return out
    }

    private fun smoothGrid(src: FloatArray, gw: Int, gh: Int): FloatArray {
        val out = FloatArray(src.size)
        for (y in 0 until gh) {
            for (x in 0 until gw) {
                var sum = 0f
                var cnt = 0
                for (yy in max(0, y - 1)..min(gh - 1, y + 1)) {
                    for (xx in max(0, x - 1)..min(gw - 1, x + 1)) {
                        sum += src[yy * gw + xx]
                        cnt++
                    }
                }
                out[y * gw + x] = sum / cnt
            }
        }
        return out
    }

    /**
     * Handwriting-safe adaptive B&W (Bradley-Roth integral threshold tuned to keep
     * pencil, light ballpoint pen, and small text crisp and dark without fading).
     */
    private fun applyAdaptiveBw(src: Bitmap): Bitmap {
        val w = src.width
        val h = src.height
        val pixels = IntArray(w * h)
        src.getPixels(pixels, 0, w, 0, 0, w, h)

        val lum = IntArray(w * h)
        for (i in pixels.indices) {
            val p = pixels[i]
            val r = (p shr 16) and 0xFF
            val g = (p shr 8) and 0xFF
            val b = p and 0xFF
            lum[i] = (r * 30 + g * 59 + b * 11) / 100
        }

        val integral = LongArray((w + 1) * (h + 1))
        val iw = w + 1
        for (y in 0 until h) {
            var rowSum = 0L
            val srcRow = y * w
            val dstRow = (y + 1) * iw
            val prevRow = y * iw
            for (x in 0 until w) {
                rowSum += lum[srcRow + x]
                integral[dstRow + x + 1] = integral[prevRow + x + 1] + rowSum
            }
        }

        val radius = max(14, min(w, h) / 24)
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
                val v = lum[srcRow + x]
                // Higher dark threshold keeps light pencil & thin pen strokes richly readable
                val outVal = when {
                    v < localMean * 0.84f -> 14
                    v > localMean * 0.96f -> 252
                    else -> {
                        val t = ((v - localMean * 0.84f) / (localMean * 0.12f)).coerceIn(0f, 1f)
                        (14 + t * 238).toInt()
                    }
                }
                pixels[srcRow + x] = Color.rgb(outVal, outVal, outVal)
            }
        }

        val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        out.setPixels(pixels, 0, w, 0, 0, w, h)
        return out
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
