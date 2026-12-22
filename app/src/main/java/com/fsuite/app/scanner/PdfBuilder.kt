package com.fsuite.app.scanner

import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.pdf.PdfDocument
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import com.fsuite.app.data.PdfPageSize
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import kotlin.math.min

object PdfBuilder {

    /**
     * Builds a crisp multi-page PDF from scanned pages into [outputFile].
     */
    suspend fun createPdfFromPages(
        pages: List<ScannedPage>,
        outputFile: File,
        pageSize: PdfPageSize = PdfPageSize.A4,
        onProgress: (current: Int, total: Int) -> Unit = { _, _ -> }
    ): File = withContext(Dispatchers.IO) {
        require(pages.isNotEmpty()) { "At least one scanned page is required." }
        outputFile.parentFile?.mkdirs()

        val document = PdfDocument()
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)

        try {
            pages.forEachIndexed { index, page ->
                withContext(Dispatchers.Main) { onProgress(index + 1, pages.size) }
                val bmp = DocumentProcessor.renderProcessedPage(page, maxDim = 2000)
                    ?: return@forEachIndexed

                val (pdfW, pdfH) = when (pageSize) {
                    PdfPageSize.FIT_IMAGE -> {
                        // Scale longest edge cleanly to ~842pt for consistent viewing & printing
                        val scale = 842f / maxOf(bmp.width, bmp.height).coerceAtLeast(1)
                        (bmp.width * scale).toInt().coerceAtLeast(200) to
                            (bmp.height * scale).toInt().coerceAtLeast(200)
                    }
                    else -> {
                        if (bmp.width > bmp.height) {
                            pageSize.heightPt to pageSize.widthPt
                        } else {
                            pageSize.widthPt to pageSize.heightPt
                        }
                    }
                }

                val info = PdfDocument.PageInfo.Builder(pdfW, pdfH, index + 1).create()
                val pdfPage = document.startPage(info)
                val canvas = pdfPage.canvas
                canvas.drawColor(Color.WHITE)

                val margin = if (pageSize == PdfPageSize.FIT_IMAGE) 0f else 18f
                val availW = (pdfW - margin * 2f).coerceAtLeast(1f)
                val availH = (pdfH - margin * 2f).coerceAtLeast(1f)
                val fitScale = min(availW / bmp.width, availH / bmp.height)
                val drawW = bmp.width * fitScale
                val drawH = bmp.height * fitScale
                val left = (pdfW - drawW) * 0.5f
                val top = (pdfH - drawH) * 0.5f
                canvas.drawBitmap(bmp, null, RectF(left, top, left + drawW, top + drawH), paint)

                document.finishPage(pdfPage)
                bmp.recycle()
            }

            FileOutputStream(outputFile).use { fos ->
                document.writeTo(fos)
            }
        } finally {
            document.close()
        }
        outputFile
    }

    /**
     * Merges multiple existing PDF files into one combined PDF.
     */
    suspend fun mergePdfs(inputFiles: List<File>, outputFile: File): File = withContext(Dispatchers.IO) {
        val outDoc = PdfDocument()
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        var pageNum = 1
        try {
            inputFiles.forEach { file ->
                if (!file.exists()) return@forEach
                val fd = ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
                fd.use {
                    val renderer = PdfRenderer(it)
                    renderer.use { r ->
                        for (i in 0 until r.pageCount) {
                            val srcPage = r.openPage(i)
                            srcPage.use { p ->
                                val w = p.width
                                val h = p.height
                                val renderScale = (1600f / maxOf(w, h).coerceAtLeast(1)).coerceIn(1f, 2.5f)
                                val bmp = Bitmap.createBitmap(
                                    (w * renderScale).toInt().coerceAtLeast(1),
                                    (h * renderScale).toInt().coerceAtLeast(1),
                                    Bitmap.Config.ARGB_8888
                                )
                                bmp.eraseColor(Color.WHITE)
                                p.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_PRINT)
                                val outInfo = PdfDocument.PageInfo.Builder(w, h, pageNum++).create()
                                val outPage = outDoc.startPage(outInfo)
                                outPage.canvas.drawBitmap(bmp, null, RectF(0f, 0f, w.toFloat(), h.toFloat()), paint)
                                outDoc.finishPage(outPage)
                                bmp.recycle()
                            }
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
}
