package com.fsuite.app.scanner

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.pdf.PdfDocument
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.util.LruCache
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream

enum class CompressLevel(
    val label: String,
    val maxDim: Int,
    val jpegQuality: Int,
    val hint: String,
    val approxReductionPercent: Int
) {
    LIGHT("Light", 1800, 82, "~20% smaller  •  Best quality", 20),
    BALANCED("Balanced", 1400, 65, "~50% smaller  •  Recommended", 50),
    STRONG("Strong", 1050, 45, "~75% smaller  •  Smallest size", 75)
}

data class StrokeAnnotation(
    val points: List<Pair<Float, Float>>, // normalized [0..1] on page
    val colorArgb: Int,
    val widthFrac: Float,
    val isHighlighter: Boolean = false
)

data class TextAnnotation(
    val text: String,
    val xFrac: Float,
    val yFrac: Float,
    val colorArgb: Int,
    val sizeFrac: Float = 0.032f
)

data class SignatureAnnotation(
    val strokes: List<List<Pair<Float, Float>>>, // normalized [0..1] inside box
    val xFrac: Float,
    val yFrac: Float,
    val widthFrac: Float = 0.34f,
    val heightFrac: Float = 0.12f,
    val colorArgb: Int = Color.rgb(15, 23, 42)
)

data class PageAnnotations(
    val strokes: List<StrokeAnnotation> = emptyList(),
    val texts: List<TextAnnotation> = emptyList(),
    val signatures: List<SignatureAnnotation> = emptyList()
)

data class PdfThumbResult(
    val bitmap: Bitmap,
    val pageCount: Int
)

object PdfThumbnailCache {
    private val cache = object : LruCache<String, PdfThumbResult>(36) {}

    suspend fun getFirstPage(context: Context, uriString: String, targetWidth: Int = 320): PdfThumbResult? =
        withContext(Dispatchers.IO) {
            cache.get(uriString)?.let { existing ->
                if (!existing.bitmap.isRecycled) return@withContext existing
            }
            var pfd: ParcelFileDescriptor? = null
            var renderer: PdfRenderer? = null
            try {
                val uri = Uri.parse(uriString)
                pfd = if (uri.scheme == "file") {
                    val f = uri.path?.let { File(it) } ?: return@withContext null
                    if (!f.exists() || !f.canRead()) return@withContext null
                    ParcelFileDescriptor.open(f, ParcelFileDescriptor.MODE_READ_ONLY)
                } else {
                    context.contentResolver.openFileDescriptor(uri, "r") ?: return@withContext null
                }
                renderer = PdfRenderer(pfd)
                val count = renderer.pageCount
                if (count <= 0) return@withContext null
                val page = renderer.openPage(0)
                val bmp = page.use { p ->
                    val ratio = p.width.toFloat() / p.height.coerceAtLeast(1)
                    val w = targetWidth
                    val h = (w / ratio).toInt().coerceIn(120, 560)
                    Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).also { b ->
                        b.eraseColor(Color.WHITE)
                        p.render(b, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                    }
                }
                val result = PdfThumbResult(bmp, count)
                cache.put(uriString, result)
                result
            } catch (_: Exception) {
                null
            } finally {
                try { renderer?.close() } catch (_: Exception) {}
                try { pfd?.close() } catch (_: Exception) {}
            }
        }
}

object PdfTools {

    /**
     * Reduces PDF file size by rendering each page cleanly at target DPI and
     * re-encoding as compact JPEG before writing into a fresh PDF document.
     */
    suspend fun compressPdf(
        inputFile: File,
        outputFile: File,
        level: CompressLevel,
        onProgress: (current: Int, total: Int) -> Unit = { _, _ -> }
    ): Pair<Long, Long> = withContext(Dispatchers.IO) {
        val originalBytes = inputFile.length()
        val outDoc = PdfDocument()
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)

        val pfd = ParcelFileDescriptor.open(inputFile, ParcelFileDescriptor.MODE_READ_ONLY)
        try {
            pfd.use {
                val renderer = PdfRenderer(it)
                renderer.use { r ->
                    val total = r.pageCount.coerceAtLeast(1)
                    for (i in 0 until r.pageCount) {
                        withContext(Dispatchers.Main) { onProgress(i + 1, total) }
                        val page = r.openPage(i)
                        page.use { p ->
                            val origW = p.width
                            val origH = p.height
                            val maxOrig = maxOf(origW, origH).coerceAtLeast(1)
                            val scale = level.maxDim.toFloat() / maxOrig.toFloat()
                            val rw = (origW * scale).toInt().coerceIn(200, level.maxDim)
                            val rh = (origH * scale).toInt().coerceIn(200, level.maxDim)

                            val bmp = Bitmap.createBitmap(rw, rh, Bitmap.Config.ARGB_8888)
                            bmp.eraseColor(Color.WHITE)
                            p.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_PRINT)

                            // JPEG re-encode to shrink embedded raster stream dramatically
                            val baos = ByteArrayOutputStream()
                            bmp.compress(Bitmap.CompressFormat.JPEG, level.jpegQuality, baos)
                            bmp.recycle()
                            val jpgBytes = baos.toByteArray()
                            val compactBmp = BitmapFactory.decodeByteArray(jpgBytes, 0, jpgBytes.size)

                            val outInfo = PdfDocument.PageInfo.Builder(origW, origH, i + 1).create()
                            val outPage = outDoc.startPage(outInfo)
                            outPage.canvas.drawColor(Color.WHITE)
                            if (compactBmp != null) {
                                outPage.canvas.drawBitmap(
                                    compactBmp,
                                    null,
                                    RectF(0f, 0f, origW.toFloat(), origH.toFloat()),
                                    paint
                                )
                                compactBmp.recycle()
                            }
                            outDoc.finishPage(outPage)
                        }
                    }
                }
            }
            outputFile.parentFile?.mkdirs()
            FileOutputStream(outputFile).use { fos -> outDoc.writeTo(fos) }
        } finally {
            outDoc.close()
        }
        originalBytes to outputFile.length()
    }

    /**
     * Flattens pen strokes, highlights, text notes, and drawn signatures cleanly
     * into a crisp saved PDF.
     */
    suspend fun saveAnnotatedPdf(
        inputFile: File,
        outputFile: File,
        annotationsByPage: Map<Int, PageAnnotations>,
        onProgress: (current: Int, total: Int) -> Unit = { _, _ -> }
    ): File = withContext(Dispatchers.IO) {
        val outDoc = PdfDocument()
        val imgPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)

        val pfd = ParcelFileDescriptor.open(inputFile, ParcelFileDescriptor.MODE_READ_ONLY)
        try {
            pfd.use {
                val renderer = PdfRenderer(it)
                renderer.use { r ->
                    val total = r.pageCount.coerceAtLeast(1)
                    for (i in 0 until r.pageCount) {
                        withContext(Dispatchers.Main) { onProgress(i + 1, total) }
                        val page = r.openPage(i)
                        page.use { p ->
                            val origW = p.width
                            val origH = p.height
                            val renderScale = (1600f / maxOf(origW, origH).coerceAtLeast(1)).coerceIn(1f, 2.5f)
                            val rw = (origW * renderScale).toInt().coerceAtLeast(1)
                            val rh = (origH * renderScale).toInt().coerceAtLeast(1)
                            val bmp = Bitmap.createBitmap(rw, rh, Bitmap.Config.ARGB_8888)
                            bmp.eraseColor(Color.WHITE)
                            p.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_PRINT)

                            val outInfo = PdfDocument.PageInfo.Builder(origW, origH, i + 1).create()
                            val outPage = outDoc.startPage(outInfo)
                            val canvas = outPage.canvas
                            canvas.drawColor(Color.WHITE)
                            canvas.drawBitmap(bmp, null, RectF(0f, 0f, origW.toFloat(), origH.toFloat()), imgPaint)
                            bmp.recycle()

                            // Draw annotations onto this page
                            val ann = annotationsByPage[i]
                            if (ann != null) {
                                drawAnnotationsOnCanvas(canvas, origW.toFloat(), origH.toFloat(), ann)
                            }
                            outDoc.finishPage(outPage)
                        }
                    }
                }
            }
            outputFile.parentFile?.mkdirs()
            FileOutputStream(outputFile).use { fos -> outDoc.writeTo(fos) }
        } finally {
            outDoc.close()
        }
        outputFile
    }

    private fun drawAnnotationsOnCanvas(canvas: Canvas, w: Float, h: Float, ann: PageAnnotations) {
        // Freehand pen & highlighter strokes
        ann.strokes.forEach { stroke ->
            if (stroke.points.size < 2) return@forEach
            val path = Path().apply {
                moveTo(stroke.points[0].first * w, stroke.points[0].second * h)
                for (k in 1 until stroke.points.size) {
                    lineTo(stroke.points[k].first * w, stroke.points[k].second * h)
                }
            }
            val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = stroke.colorArgb
                alpha = if (stroke.isHighlighter) 92 else 255
                style = Paint.Style.STROKE
                strokeCap = Paint.Cap.ROUND
                strokeJoin = Paint.Join.ROUND
                strokeWidth = (stroke.widthFrac * w).coerceAtLeast(1.5f)
            }
            canvas.drawPath(path, p)
        }

        // Crisp text annotations
        ann.texts.forEach { t ->
            val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = t.colorArgb
                textSize = (t.sizeFrac * w).coerceAtLeast(10f)
                isFakeBoldText = false
            }
            canvas.drawText(t.text, t.xFrac * w, t.yFrac * h, p)
        }

        // Signatures
        ann.signatures.forEach { sig ->
            val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = sig.colorArgb
                style = Paint.Style.STROKE
                strokeCap = Paint.Cap.ROUND
                strokeJoin = Paint.Join.ROUND
                strokeWidth = (w * 0.0055f).coerceAtLeast(2f)
            }
            sig.strokes.forEach { s ->
                if (s.size < 2) return@forEach
                val path = Path().apply {
                    moveTo((sig.xFrac + s[0].first * sig.widthFrac) * w, (sig.yFrac + s[0].second * sig.heightFrac) * h)
                    for (k in 1 until s.size) {
                        lineTo((sig.xFrac + s[k].first * sig.widthFrac) * w, (sig.yFrac + s[k].second * sig.heightFrac) * h)
                    }
                }
                canvas.drawPath(path, p)
            }
        }
    }
}
