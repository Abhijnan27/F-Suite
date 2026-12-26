package com.fsuite.app.scanner

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import com.fsuite.app.data.PdfPageSize
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import kotlin.math.min
import kotlin.math.roundToInt

object PdfBuilder {

    private const val SCAN_RENDER_MAX_DIM = 1800
    private const val PAGE_CANVAS_SCALE = 2.5f
    private const val PAGE_MARGIN_PT = 18f
    private const val ADAPTIVE_HIGH_RES_PIXELS = 3_000_000L
    private const val SCAN_JPEG_QUALITY_STANDARD = 78
    private const val SCAN_JPEG_QUALITY_LARGE = 75

    private const val MERGE_MAX_DIM = 1600
    private const val MERGE_JPEG_QUALITY = 82
    private const val STREAM_BUFFER_BYTES = 64 * 1024
    private const val JPEG_BUFFER_BYTES = 256 * 1024

    /**
     * Builds a crisp multi-page PDF from scanned pages into [outputFile] using direct
     * /Filter /DCTDecode JPEG embedding via [CompactJpegPdfWriter].
     */
    suspend fun createPdfFromPages(
        pages: List<ScannedPage>,
        outputFile: File,
        pageSize: PdfPageSize = PdfPageSize.A4,
        onProgress: (current: Int, total: Int) -> Unit = { _, _ -> }
    ): File = withContext(Dispatchers.IO) {
        require(pages.isNotEmpty()) { "At least one scanned page is required." }
        outputFile.parentFile?.mkdirs()

        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)

        try {
            FileOutputStream(outputFile).buffered(STREAM_BUFFER_BYTES).use { fos ->
                val writer = CompactJpegPdfWriter(fos)
                val baos = ByteArrayOutputStream(JPEG_BUFFER_BYTES)

                pages.forEachIndexed { index, page ->
                    withContext(Dispatchers.Main) { onProgress(index + 1, pages.size) }
                    val bmp = DocumentProcessor.renderProcessedPage(page, maxDim = SCAN_RENDER_MAX_DIM)
                        ?: return@forEachIndexed

                    val (pdfW, pdfH) = resolvePageDimensionsPt(bmp.width, bmp.height, pageSize)
                    val pageBmp = composePageBitmap(bmp, pdfW, pdfH, pageSize, paint)
                    val pixelCount = pageBmp.width.toLong() * pageBmp.height.toLong()
                    val quality = if (pixelCount > ADAPTIVE_HIGH_RES_PIXELS) {
                        SCAN_JPEG_QUALITY_LARGE
                    } else {
                        SCAN_JPEG_QUALITY_STANDARD
                    }
                    writeBitmapAsJpegPage(
                        writer = writer,
                        baos = baos,
                        bitmap = pageBmp,
                        pageWpt = pdfW,
                        pageHpt = pdfH,
                        quality = quality
                    )
                }

                writer.finish()
            }
        } catch (t: Throwable) {
            outputFile.delete()
            throw t
        }
        outputFile
    }

    /**
     * Merges multiple existing PDF files losslessly using TomRoush/PdfBox-Android (PDFMergerUtility),
     * preserving selectable text, vector graphics, hyperlinks, and metadata.
     * Falls back to compact raster merging only if a source PDF cannot be parsed structurally.
     */
    suspend fun mergePdfs(inputFiles: List<File>, outputFile: File): File = withContext(Dispatchers.IO) {
        outputFile.parentFile?.mkdirs()
        val validFiles = inputFiles.filter { it.exists() && it.length() > 0L }
        if (validFiles.isEmpty()) throw IllegalArgumentException("No valid PDF files to merge")

        // Primary: Lossless structural merge via PdfBox-Android
        try {
            val merger = com.tom_roush.pdfbox.multipdf.PDFMergerUtility()
            validFiles.forEach { merger.addSource(it) }
            merger.destinationFileName = outputFile.absolutePath
            merger.mergeDocuments(com.tom_roush.pdfbox.io.MemoryUsageSetting.setupTempFileOnly())
            if (outputFile.exists() && outputFile.length() > 0L) {
                return@withContext outputFile
            }
        } catch (_: Throwable) {
            outputFile.delete()
        }

        // Fallback: Compact raster merge via PdfRenderer + CompactJpegPdfWriter
        try {
            FileOutputStream(outputFile).buffered(STREAM_BUFFER_BYTES).use { fos ->
                val writer = CompactJpegPdfWriter(fos)
                val baos = ByteArrayOutputStream(JPEG_BUFFER_BYTES)

                validFiles.forEach { file ->
                    ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY).use { fd ->
                        PdfRenderer(fd).use { renderer ->
                            for (i in 0 until renderer.pageCount) {
                                renderer.openPage(i).use { p ->
                                    val origW = p.width.coerceAtLeast(1)
                                    val origH = p.height.coerceAtLeast(1)
                                    val renderScale = (MERGE_MAX_DIM.toFloat() / maxOf(origW, origH))
                                        .coerceAtMost(2.5f)
                                    val rw = (origW * renderScale).roundToInt().coerceAtLeast(1)
                                    val rh = (origH * renderScale).roundToInt().coerceAtLeast(1)
                                    val bmp = Bitmap.createBitmap(rw, rh, Bitmap.Config.ARGB_8888)
                                    try {
                                        bmp.eraseColor(Color.WHITE)
                                        p.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_PRINT)
                                    } catch (t: Throwable) {
                                        if (!bmp.isRecycled) bmp.recycle()
                                        throw t
                                    }
                                    writeBitmapAsJpegPage(
                                        writer = writer,
                                        baos = baos,
                                        bitmap = bmp,
                                        pageWpt = origW,
                                        pageHpt = origH,
                                        quality = MERGE_JPEG_QUALITY
                                    )
                                }
                            }
                        }
                    }
                }

                writer.finish()
            }
        } catch (t: Throwable) {
            outputFile.delete()
            throw t
        }
        outputFile
    }

    private fun resolvePageDimensionsPt(
        bmpW: Int,
        bmpH: Int,
        pageSize: PdfPageSize
    ): Pair<Int, Int> {
        return when (pageSize) {
            PdfPageSize.FIT_IMAGE -> {
                val scale = 842f / maxOf(bmpW, bmpH).coerceAtLeast(1)
                (bmpW * scale).roundToInt().coerceAtLeast(200) to
                    (bmpH * scale).roundToInt().coerceAtLeast(200)
            }
            else -> {
                if (bmpW > bmpH) {
                    pageSize.heightPt to pageSize.widthPt
                } else {
                    pageSize.widthPt to pageSize.heightPt
                }
            }
        }
    }

    private fun composePageBitmap(
        src: Bitmap,
        pdfW: Int,
        pdfH: Int,
        pageSize: PdfPageSize,
        paint: Paint
    ): Bitmap {
        if (pageSize == PdfPageSize.FIT_IMAGE) {
            return src
        }
        val pxW = (pdfW * PAGE_CANVAS_SCALE).roundToInt().coerceAtLeast(1)
        val pxH = (pdfH * PAGE_CANVAS_SCALE).roundToInt().coerceAtLeast(1)
        val out = Bitmap.createBitmap(pxW, pxH, Bitmap.Config.ARGB_8888)
        try {
            val canvas = Canvas(out)
            canvas.drawColor(Color.WHITE)

            val marginPx = PAGE_MARGIN_PT * PAGE_CANVAS_SCALE
            val availW = (pxW - marginPx * 2f).coerceAtLeast(1f)
            val availH = (pxH - marginPx * 2f).coerceAtLeast(1f)
            val fitScale = min(availW / src.width, availH / src.height)
            val drawW = src.width * fitScale
            val drawH = src.height * fitScale
            val left = (pxW - drawW) * 0.5f
            val top = (pxH - drawH) * 0.5f
            canvas.drawBitmap(src, null, RectF(left, top, left + drawW, top + drawH), paint)
        } catch (t: Throwable) {
            if (!out.isRecycled) out.recycle()
            throw t
        } finally {
            if (!src.isRecycled) src.recycle()
        }
        return out
    }

    private fun writeBitmapAsJpegPage(
        writer: CompactJpegPdfWriter,
        baos: ByteArrayOutputStream,
        bitmap: Bitmap,
        pageWpt: Int,
        pageHpt: Int,
        quality: Int
    ) {
        val pxW = bitmap.width.coerceAtLeast(1)
        val pxH = bitmap.height.coerceAtLeast(1)
        try {
            baos.reset()
            bitmap.compress(Bitmap.CompressFormat.JPEG, quality, baos)
        } finally {
            if (!bitmap.isRecycled) bitmap.recycle()
        }
        writer.addJpegPage(baos.toByteArray(), pxW, pxH, pageWpt, pageHpt)
    }
}
