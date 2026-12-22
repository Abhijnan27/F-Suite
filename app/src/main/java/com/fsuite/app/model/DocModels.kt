package com.fsuite.app.model

import androidx.compose.ui.graphics.Color
import com.fsuite.app.ui.theme.ArchiveAccent
import com.fsuite.app.ui.theme.BrandVolt
import com.fsuite.app.ui.theme.ExcelAccent
import com.fsuite.app.ui.theme.ImageAccent
import com.fsuite.app.ui.theme.PdfAccent
import com.fsuite.app.ui.theme.SlidesAccent
import com.fsuite.app.ui.theme.TextAccent
import com.fsuite.app.ui.theme.WordAccent
import java.util.Locale

enum class DocCategory(val label: String, val accent: Color, val badge: String) {
    ALL("All", BrandVolt, "ALL"),
    PDF("PDF", PdfAccent, "PDF"),
    EXCEL("Excel", ExcelAccent, "XLS"),
    WORD("Word", WordAccent, "DOC"),
    SLIDES("Slides", SlidesAccent, "PPT"),
    TEXT("Text", TextAccent, "TXT"),
    IMAGE("Images", ImageAccent, "IMG"),
    ARCHIVE("ZIP", ArchiveAccent, "ZIP"),
    OTHER("Other", TextAccent, "FILE")
}

data class DocItem(
    val id: String,
    val name: String,
    val uriString: String,
    val mimeType: String,
    val extension: String,
    val sizeBytes: Long,
    val lastModifiedMs: Long,
    val pageCount: Int = 0,
    val isInternalScan: Boolean = false
) {
    val category: DocCategory
        get() = classifyFile(extension, mimeType)

    val formattedSize: String
        get() = formatBytes(sizeBytes)
}

fun classifyFile(extension: String, mimeType: String = ""): DocCategory {
    val ext = extension.lowercase(Locale.US).trimStart('.')
    val mime = mimeType.lowercase(Locale.US)
    return when {
        ext == "pdf" || mime == "application/pdf" -> DocCategory.PDF
        ext in setOf("xlsx", "xlsm", "xls", "csv", "tsv", "ods") ||
            mime.contains("spreadsheet") || mime.contains("excel") || mime == "text/csv" -> DocCategory.EXCEL
        ext in setOf("docx", "doc", "rtf", "odt") ||
            mime.contains("wordprocessing") || mime == "application/msword" || mime == "application/rtf" -> DocCategory.WORD
        ext in setOf("pptx", "ppt", "odp") ||
            mime.contains("presentation") || mime.contains("powerpoint") -> DocCategory.SLIDES
        ext in setOf("jpg", "jpeg", "png", "webp", "bmp", "gif", "heic", "heif") ||
            mime.startsWith("image/") -> DocCategory.IMAGE
        ext in setOf("zip", "jar", "apk") ||
            mime == "application/zip" -> DocCategory.ARCHIVE
        ext in setOf(
            "txt", "md", "markdown", "json", "xml", "yaml", "yml", "log", "ini", "cfg", "conf",
            "html", "htm", "css", "js", "ts", "jsx", "tsx", "kt", "java", "py", "c", "cpp",
            "h", "cs", "go", "rs", "rb", "php", "sql", "sh", "bat", "ps1", "properties", "gradle"
        ) || mime.startsWith("text/") || mime == "application/json" || mime == "application/xml" -> DocCategory.TEXT
        else -> DocCategory.OTHER
    }
}

fun formatBytes(bytes: Long): String {
    if (bytes <= 0L) return "0 B"
    val kb = bytes / 1024.0
    val mb = kb / 1024.0
    val gb = mb / 1024.0
    return when {
        gb >= 1.0 -> String.format(Locale.US, "%.1f GB", gb)
        mb >= 1.0 -> String.format(Locale.US, "%.1f MB", mb)
        kb >= 1.0 -> String.format(Locale.US, "%.0f KB", kb)
        else -> "$bytes B"
    }
}

fun extractExtension(name: String): String {
    val dot = name.lastIndexOf('.')
    return if (dot >= 0 && dot < name.length - 1) {
        name.substring(dot + 1).lowercase(Locale.US)
    } else ""
}
