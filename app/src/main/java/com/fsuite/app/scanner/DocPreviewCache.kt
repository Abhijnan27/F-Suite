package com.fsuite.app.scanner

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.net.Uri
import android.util.LruCache
import com.fsuite.app.model.DocCategory
import com.fsuite.app.model.DocItem
import com.fsuite.app.viewer.OfficeParsers
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale

data class DocVisualPreview(
    val bitmap: Bitmap,
    val badgeCount: String? = null // e.g., "3p" for PDF, "12s" for PPTX, "2 sh" for Excel
)

/**
 * Lightweight LRU-cached thumbnail generator producing crisp miniature visual page previews
 * for PDFs, Images, Excel/CSV, Word, PowerPoint, Text/Code, and ZIP archives.
 */
object DocPreviewCache {

    private val cache = object : LruCache<String, DocVisualPreview>(40) {}

    suspend fun getPreview(context: Context, doc: DocItem): DocVisualPreview? =
        withContext(Dispatchers.IO) {
            cache.get(doc.uriString)?.let { existing ->
                if (!existing.bitmap.isRecycled) return@withContext existing
            }
            val result = when (doc.category) {
                DocCategory.PDF -> {
                    PdfThumbnailCache.getFirstPage(context, doc.uriString, targetWidth = 300)?.let {
                        DocVisualPreview(it.bitmap, if (it.pageCount > 0) "${it.pageCount}p" else null)
                    }
                }
                DocCategory.IMAGE -> loadImageThumb(context, doc.uriString)
                DocCategory.EXCEL -> loadExcelPreview(context, doc)
                DocCategory.WORD -> loadWordPreview(context, doc)
                DocCategory.SLIDES -> loadSlidesPreview(context, doc)
                DocCategory.TEXT -> loadTextPreview(context, doc)
                else -> null
            }
            if (result != null) {
                cache.put(doc.uriString, result)
            }
            result
        }

    private fun materializeTemp(context: Context, doc: DocItem): File? {
        val uri = Uri.parse(doc.uriString)
        if (uri.scheme == "file") {
            val f = uri.path?.let { File(it) }
            if (f != null && f.exists() && f.canRead()) return f
        }
        return try {
            val dir = File(context.cacheDir, "thumb_tmp").apply { mkdirs() }
            val ext = doc.extension.ifBlank { "bin" }
            val out = File(dir, "${doc.uriString.hashCode().toUInt()}.$ext")
            if (out.exists() && out.length() > 0L) return out
            context.contentResolver.openInputStream(uri)?.use { input ->
                out.outputStream().use { output -> input.copyTo(output) }
            } ?: return null
            out
        } catch (_: Exception) {
            null
        }
    }

    private fun loadImageThumb(context: Context, uriString: String): DocVisualPreview? {
        return try {
            val uri = Uri.parse(uriString)
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
            var sample = 1
            val maxDim = maxOf(bounds.outWidth, bounds.outHeight)
            while (maxDim / sample > 480) sample *= 2
            val opts = BitmapFactory.Options().apply { inSampleSize = sample.coerceAtLeast(1) }
            val bmp = context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, opts) }
                ?: return null
            DocVisualPreview(bmp)
        } catch (_: Exception) {
            null
        }
    }

    private fun loadExcelPreview(context: Context, doc: DocItem): DocVisualPreview? {
        val f = materializeTemp(context, doc) ?: return null
        return try {
            val e = doc.extension.lowercase(Locale.US)
            val wb = when (e) {
                "csv" -> OfficeParsers.parseCsv(f, ',')
                "tsv" -> OfficeParsers.parseCsv(f, '\t')
                "xlsx", "xlsm" -> OfficeParsers.parseXlsx(f)
                else -> return null
            }
            val sheet = wb.sheets.firstOrNull() ?: return null
            val bmp = Bitmap.createBitmap(240, 312, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(bmp)
            canvas.drawColor(Color.WHITE)

            // Green top Excel bar
            val barPaint = Paint().apply { color = Color.rgb(34, 197, 94) }
            canvas.drawRect(0f, 0f, 240f, 34f, barPaint)
            val titlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.WHITE
                textSize = 14f
                isFakeBoldText = true
            }
            canvas.drawText(sheet.name.take(18), 10f, 22f, titlePaint)

            // Mini grid rows
            val linePaint = Paint().apply { color = Color.rgb(226, 232, 240); strokeWidth = 1f }
            val headerBg = Paint().apply { color = Color.rgb(241, 245, 249) }
            val cellPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(30, 41, 59); textSize = 10f }
            val cols = 3
            val colW = 240f / cols
            val rowH = 26f
            val maxRows = minOf(10, sheet.rows.size)
            for (r in 0 until maxRows) {
                val y = 34f + r * rowH
                if (r == 0) canvas.drawRect(0f, y, 240f, y + rowH, headerBg)
                val row = sheet.rows[r]
                for (c in 0 until cols) {
                    val x = c * colW
                    val txt = row.getOrNull(c).orEmpty().take(9)
                    if (txt.isNotBlank()) {
                        cellPaint.isFakeBoldText = (r == 0)
                        canvas.drawText(txt, x + 5f, y + 17f, cellPaint)
                    }
                    canvas.drawLine(x, y, x, y + rowH, linePaint)
                }
                canvas.drawLine(0f, y + rowH, 240f, y + rowH, linePaint)
            }
            DocVisualPreview(bmp, "${wb.sheets.size} sh")
        } catch (_: Exception) {
            null
        }
    }

    private fun loadWordPreview(context: Context, doc: DocItem): DocVisualPreview? {
        val f = materializeTemp(context, doc) ?: return null
        return try {
            if (doc.extension.lowercase(Locale.US) != "docx") return null
            val blocks = OfficeParsers.parseDocx(f)
            val lines = blocks.take(10).mapNotNull {
                when (it) {
                    is com.fsuite.app.viewer.WordBlock.Heading -> it.text
                    is com.fsuite.app.viewer.WordBlock.Paragraph -> it.text
                    else -> null
                }
            }.filter { it.isNotBlank() }
            if (lines.isEmpty()) return null

            val bmp = Bitmap.createBitmap(240, 312, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(bmp)
            canvas.drawColor(Color.WHITE)
            // Blue Word accent bar
            canvas.drawRect(0f, 0f, 240f, 20f, Paint().apply { color = Color.rgb(59, 130, 246) })
            val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(15, 23, 42); textSize = 11f }
            var y = 44f
            lines.forEachIndexed { idx, line ->
                if (y > 296f) return@forEachIndexed
                p.isFakeBoldText = idx == 0
                p.textSize = if (idx == 0) 13f else 10.5f
                val snippet = line.replace('\n', ' ').take(if (idx == 0) 26 else 30)
                canvas.drawText(snippet, 12f, y, p)
                y += if (idx == 0) 24f else 19f
            }
            DocVisualPreview(bmp)
        } catch (_: Exception) {
            null
        }
    }

    private fun loadSlidesPreview(context: Context, doc: DocItem): DocVisualPreview? {
        val f = materializeTemp(context, doc) ?: return null
        return try {
            if (doc.extension.lowercase(Locale.US) != "pptx") return null
            val slides = OfficeParsers.parsePptx(f)
            val first = slides.firstOrNull() ?: return null

            val bmp = Bitmap.createBitmap(240, 312, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(bmp)
            canvas.drawColor(Color.rgb(248, 250, 252))
            // Orange slide card framed in center
            val card = RectF(10f, 68f, 230f, 232f)
            canvas.drawRoundRect(card, 12f, 12f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE })
            canvas.drawRect(10f, 68f, 230f, 82f, Paint().apply { color = Color.rgb(249, 115, 22) })

            val titleP = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.rgb(15, 23, 42)
                textSize = 13f
                isFakeBoldText = true
            }
            canvas.drawText(first.title.take(24), 20f, 112f, titleP)
            val bodyP = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(71, 85, 105); textSize = 10f }
            var y = 136f
            first.bullets.take(4).forEach { b ->
                canvas.drawText("• ${b.take(26)}", 20f, y, bodyP)
                y += 18f
            }
            DocVisualPreview(bmp, "${slides.size}s")
        } catch (_: Exception) {
            null
        }
    }

    private fun loadTextPreview(context: Context, doc: DocItem): DocVisualPreview? {
        val f = materializeTemp(context, doc) ?: return null
        return try {
            val lines = f.bufferedReader(Charsets.UTF_8).useLines { it.take(12).toList() }
            if (lines.isEmpty()) return null
            val bmp = Bitmap.createBitmap(240, 312, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(bmp)
            canvas.drawColor(Color.rgb(248, 250, 252))
            canvas.drawRect(0f, 0f, 240f, 14f, Paint().apply { color = Color.rgb(100, 116, 139) })
            val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.rgb(30, 41, 59)
                textSize = 9.5f
                typeface = android.graphics.Typeface.MONOSPACE
            }
            var y = 34f
            lines.forEach { l ->
                if (y > 296f) return@forEach
                canvas.drawText(l.take(30), 10f, y, p)
                y += 20f
            }
            DocVisualPreview(bmp)
        } catch (_: Exception) {
            null
        }
    }
}
