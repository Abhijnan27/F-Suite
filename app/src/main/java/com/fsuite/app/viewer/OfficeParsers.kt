package com.fsuite.app.viewer

import android.util.Xml
import org.xmlpull.v1.XmlPullParser
import java.io.File
import java.io.InputStream
import java.util.zip.ZipFile
import kotlin.math.max

data class SheetData(
    val name: String,
    val rows: List<List<String>>,
    val columnCount: Int
)

data class WorkbookData(
    val sheets: List<SheetData>
)

sealed interface WordBlock {
    data class Heading(val text: String, val level: Int) : WordBlock
    data class Paragraph(val text: String, val isBullet: Boolean = false, val isBold: Boolean = false) : WordBlock
    data class Table(val rows: List<List<String>>) : WordBlock
}

data class SlideData(
    val number: Int,
    val title: String,
    val bullets: List<String>,
    val tables: List<List<List<String>>> = emptyList()
)

data class ZipEntryInfo(
    val name: String,
    val sizeBytes: Long,
    val compressedBytes: Long,
    val isDirectory: Boolean
)

object OfficeParsers {

    private const val MAX_SHEET_ROWS = 2000
    private const val MAX_SHEET_COLS = 100

    fun parseCsv(file: File, delimiter: Char = ','): WorkbookData {
        val rows = ArrayList<List<String>>()
        var maxCols = 0
        file.bufferedReader(Charsets.UTF_8).use { reader ->
            val currentRow = ArrayList<String>()
            val field = StringBuilder()
            var inQuotes = false
            while (rows.size < MAX_SHEET_ROWS) {
                val line = reader.readLine() ?: break
                var i = 0
                while (i < line.length) {
                    val c = line[i]
                    when {
                        c == '"' && inQuotes && i + 1 < line.length && line[i + 1] == '"' -> {
                            field.append('"')
                            i++
                        }
                        c == '"' -> inQuotes = !inQuotes
                        c == delimiter && !inQuotes -> {
                            currentRow.add(field.toString())
                            field.clear()
                        }
                        else -> field.append(c)
                    }
                    i++
                }
                if (inQuotes) {
                    field.append('\n')
                } else {
                    currentRow.add(field.toString())
                    field.clear()
                    if (currentRow.any { it.isNotBlank() } || rows.isNotEmpty()) {
                        maxCols = max(maxCols, currentRow.size.coerceAtMost(MAX_SHEET_COLS))
                        rows.add(currentRow.take(MAX_SHEET_COLS))
                    }
                    currentRow.clear()
                }
            }
        }
        return WorkbookData(listOf(SheetData(file.nameWithoutExtension, rows, maxCols.coerceAtLeast(1))))
    }

    fun parseXlsx(file: File): WorkbookData {
        ZipFile(file).use { zip ->
            val sharedStrings = readSharedStrings(zip)
            val sheetRefs = readWorkbookSheetRefs(zip)
            if (sheetRefs.isEmpty()) {
                // Fallback: find any xl/worksheets/sheet*.xml
                val entries = zip.entries().asSequence()
                    .filter { it.name.startsWith("xl/worksheets/sheet") && it.name.endsWith(".xml") }
                    .sortedBy { extractTrailingNumber(it.name) }
                    .toList()
                val sheets = entries.mapIndexed { idx, entry ->
                    zip.getInputStream(entry).use { stream ->
                        parseWorksheetXml(stream, "Sheet ${idx + 1}", sharedStrings)
                    }
                }
                return WorkbookData(sheets)
            }

            val sheets = sheetRefs.mapNotNull { (name, path) ->
                val normalized = path.trimStart('/').let {
                    if (it.startsWith("xl/")) it else "xl/$it"
                }
                val entry = zip.getEntry(normalized) ?: zip.getEntry(path.trimStart('/')) ?: return@mapNotNull null
                zip.getInputStream(entry).use { stream ->
                    parseWorksheetXml(stream, name, sharedStrings)
                }
            }
            return WorkbookData(sheets)
        }
    }

    private fun readSharedStrings(zip: ZipFile): List<String> {
        val entry = zip.getEntry("xl/sharedStrings.xml") ?: return emptyList()
        val list = ArrayList<String>()
        zip.getInputStream(entry).use { stream ->
            val parser = Xml.newPullParser().apply { setInput(stream, "UTF-8") }
            var inSi = false
            var inT = false
            val buf = StringBuilder()
            var event = parser.eventType
            while (event != XmlPullParser.END_DOCUMENT) {
                when (event) {
                    XmlPullParser.START_TAG -> when (parser.name.substringAfter(':')) {
                        "si" -> {
                            inSi = true
                            buf.clear()
                        }
                        "t" -> if (inSi) inT = true
                    }
                    XmlPullParser.TEXT -> if (inSi && inT) buf.append(parser.text)
                    XmlPullParser.END_TAG -> when (parser.name.substringAfter(':')) {
                        "t" -> inT = false
                        "si" -> {
                            list.add(buf.toString())
                            inSi = false
                        }
                    }
                }
                event = parser.next()
            }
        }
        return list
    }

    private fun readWorkbookSheetRefs(zip: ZipFile): List<Pair<String, String>> {
        val wbEntry = zip.getEntry("xl/workbook.xml") ?: return emptyList()
        val relsEntry = zip.getEntry("xl/_rels/workbook.xml.rels") ?: return emptyList()

        val relMap = HashMap<String, String>()
        zip.getInputStream(relsEntry).use { stream ->
            val parser = Xml.newPullParser().apply { setInput(stream, "UTF-8") }
            var event = parser.eventType
            while (event != XmlPullParser.END_DOCUMENT) {
                if (event == XmlPullParser.START_TAG && parser.name.substringAfter(':') == "Relationship") {
                    val id = parser.getAttributeValue(null, "Id")
                    val target = parser.getAttributeValue(null, "Target")
                    if (!id.isNullOrBlank() && !target.isNullOrBlank()) {
                        relMap[id] = target
                    }
                }
                event = parser.next()
            }
        }

        val refs = ArrayList<Pair<String, String>>()
        zip.getInputStream(wbEntry).use { stream ->
            val parser = Xml.newPullParser().apply { setInput(stream, "UTF-8") }
            var event = parser.eventType
            while (event != XmlPullParser.END_DOCUMENT) {
                if (event == XmlPullParser.START_TAG && parser.name.substringAfter(':') == "sheet") {
                    val name = parser.getAttributeValue(null, "name") ?: "Sheet ${refs.size + 1}"
                    val rId = parser.getAttributeValue("http://schemas.openxmlformats.org/officeDocument/2006/relationships", "id")
                        ?: parser.getAttributeValue(null, "r:id")
                    val target = rId?.let { relMap[it] }
                    if (!target.isNullOrBlank()) {
                        refs.add(name to target)
                    }
                }
                event = parser.next()
            }
        }
        return refs
    }

    private fun parseWorksheetXml(
        stream: InputStream,
        sheetName: String,
        sharedStrings: List<String>
    ): SheetData {
        val rows = ArrayList<List<String>>()
        var maxCols = 0
        val parser = Xml.newPullParser().apply { setInput(stream, "UTF-8") }
        var event = parser.eventType
        var currentRowCells: MutableMap<Int, String>? = null
        var currentColIdx = -1
        var currentType: String? = null
        var inValue = false
        var inInlineT = false
        val textBuf = StringBuilder()

        while (event != XmlPullParser.END_DOCUMENT && rows.size < MAX_SHEET_ROWS) {
            when (event) {
                XmlPullParser.START_TAG -> when (parser.name.substringAfter(':')) {
                    "row" -> currentRowCells = HashMap()
                    "c" -> {
                        val ref = parser.getAttributeValue(null, "r") ?: ""
                        currentColIdx = columnIndexFromRef(ref)
                        currentType = parser.getAttributeValue(null, "t")
                        textBuf.clear()
                    }
                    "v" -> inValue = true
                    "t" -> inInlineT = true
                }
                XmlPullParser.TEXT -> {
                    if (inValue || inInlineT) textBuf.append(parser.text)
                }
                XmlPullParser.END_TAG -> when (parser.name.substringAfter(':')) {
                    "v" -> inValue = false
                    "t" -> inInlineT = false
                    "c" -> {
                        val map = currentRowCells
                        if (map != null && currentColIdx in 0 until MAX_SHEET_COLS) {
                            val raw = textBuf.toString()
                            val resolved = when (currentType) {
                                "s" -> raw.toIntOrNull()?.let { sharedStrings.getOrNull(it) } ?: raw
                                "b" -> if (raw == "1") "TRUE" else "FALSE"
                                else -> raw
                            }
                            if (resolved.isNotEmpty()) {
                                map[currentColIdx] = resolved
                                maxCols = max(maxCols, currentColIdx + 1)
                            }
                        }
                        textBuf.clear()
                        currentType = null
                    }
                    "row" -> {
                        val map = currentRowCells
                        if (map != null) {
                            val rowMax = (map.keys.maxOrNull() ?: -1) + 1
                            if (rowMax > 0) {
                                val list = MutableList(rowMax) { idx -> map[idx] ?: "" }
                                rows.add(list)
                            } else {
                                rows.add(emptyList())
                            }
                        }
                        currentRowCells = null
                    }
                }
            }
            event = parser.next()
        }

        // Trim trailing empty rows
        while (rows.isNotEmpty() && rows.last().all { it.isBlank() }) {
            rows.removeAt(rows.lastIndex)
        }
        return SheetData(sheetName, rows, maxCols.coerceAtLeast(1))
    }

    fun columnLetter(index: Int): String {
        var i = index
        val sb = StringBuilder()
        while (i >= 0) {
            sb.insert(0, ('A'.code + (i % 26)).toChar())
            i = i / 26 - 1
        }
        return sb.toString()
    }

    private fun columnIndexFromRef(ref: String): Int {
        var result = 0
        var seenLetter = false
        for (c in ref) {
            if (c in 'A'..'Z') {
                result = result * 26 + (c - 'A' + 1)
                seenLetter = true
            } else if (c in 'a'..'z') {
                result = result * 26 + (c - 'a' + 1)
                seenLetter = true
            } else break
        }
        return if (seenLetter) result - 1 else -1
    }

    fun parseDocx(file: File): List<WordBlock> {
        ZipFile(file).use { zip ->
            val entry = zip.getEntry("word/document.xml") ?: return emptyList()
            zip.getInputStream(entry).use { stream ->
                val blocks = ArrayList<WordBlock>()
                val parser = Xml.newPullParser().apply { setInput(stream, "UTF-8") }
                var event = parser.eventType

                var inTable = false
                var tableRows = ArrayList<List<String>>()
                var currentRow = ArrayList<String>()
                var currentCellText = StringBuilder()
                var inCell = false

                var inP = false
                var inT = false
                var pText = StringBuilder()
                var headingLevel = 0
                var isBullet = false
                var isBold = false

                while (event != XmlPullParser.END_DOCUMENT) {
                    val tag = parser.name?.substringAfter(':') ?: ""
                    when (event) {
                        XmlPullParser.START_TAG -> when (tag) {
                            "tbl" -> {
                                inTable = true
                                tableRows = ArrayList()
                            }
                            "tr" -> if (inTable) currentRow = ArrayList()
                            "tc" -> if (inTable) {
                                inCell = true
                                currentCellText = StringBuilder()
                            }
                            "p" -> {
                                inP = true
                                pText = StringBuilder()
                                headingLevel = 0
                                isBullet = false
                                isBold = false
                            }
                            "pStyle" -> if (inP) {
                                val style = parser.getAttributeValue(null, "w:val")
                                    ?: parser.getAttributeValue("http://schemas.openxmlformats.org/wordprocessingml/2006/main", "val")
                                    ?: ""
                                when {
                                    style.contains("Title", ignoreCase = true) -> headingLevel = 1
                                    style.contains("Heading1", ignoreCase = true) -> headingLevel = 1
                                    style.contains("Heading2", ignoreCase = true) -> headingLevel = 2
                                    style.contains("Heading3", ignoreCase = true) -> headingLevel = 3
                                    style.contains("List", ignoreCase = true) -> isBullet = true
                                }
                            }
                            "numPr" -> if (inP) isBullet = true
                            "b" -> if (inP) isBold = true
                            "t" -> if (inP) inT = true
                            "tab" -> if (inP) pText.append("    ")
                            "br" -> if (inP) pText.append("\n")
                        }
                        XmlPullParser.TEXT -> {
                            if (inT) pText.append(parser.text)
                        }
                        XmlPullParser.END_TAG -> when (tag) {
                            "t" -> inT = false
                            "p" -> {
                                val text = pText.toString().trim()
                                if (inCell) {
                                    if (text.isNotEmpty()) {
                                        if (currentCellText.isNotEmpty()) currentCellText.append("\n")
                                        currentCellText.append(text)
                                    }
                                } else if (text.isNotEmpty()) {
                                    if (headingLevel > 0) {
                                        blocks.add(WordBlock.Heading(text, headingLevel))
                                    } else {
                                        blocks.add(WordBlock.Paragraph(text, isBullet = isBullet, isBold = isBold))
                                    }
                                }
                                inP = false
                            }
                            "tc" -> if (inTable) {
                                currentRow.add(currentCellText.toString().trim())
                                inCell = false
                            }
                            "tr" -> if (inTable && currentRow.isNotEmpty()) {
                                tableRows.add(currentRow.toList())
                            }
                            "tbl" -> {
                                if (tableRows.isNotEmpty()) {
                                    blocks.add(WordBlock.Table(tableRows.toList()))
                                }
                                inTable = false
                            }
                        }
                    }
                    event = parser.next()
                }
                return blocks
            }
        }
    }

    fun parsePptx(file: File): List<SlideData> {
        ZipFile(file).use { zip ->
            val slideEntries = zip.entries().asSequence()
                .filter { it.name.matches(Regex("ppt/slides/slide\\d+\\.xml")) }
                .sortedBy { extractTrailingNumber(it.name) }
                .toList()

            return slideEntries.mapIndexed { idx, entry ->
                zip.getInputStream(entry).use { stream ->
                    parseSlideXml(stream, idx + 1)
                }
            }
        }
    }

    private fun parseSlideXml(stream: InputStream, number: Int): SlideData {
        val parser = Xml.newPullParser().apply { setInput(stream, "UTF-8") }
        val paragraphs = ArrayList<String>()
        var inP = false
        var inT = false
        val pBuf = StringBuilder()
        var event = parser.eventType
        while (event != XmlPullParser.END_DOCUMENT) {
            val tag = parser.name?.substringAfter(':') ?: ""
            when (event) {
                XmlPullParser.START_TAG -> when (tag) {
                    "p" -> {
                        inP = true
                        pBuf.clear()
                    }
                    "t" -> if (inP) inT = true
                    "br" -> if (inP) pBuf.append("\n")
                }
                XmlPullParser.TEXT -> if (inT) pBuf.append(parser.text)
                XmlPullParser.END_TAG -> when (tag) {
                    "t" -> inT = false
                    "p" -> {
                        val txt = pBuf.toString().trim()
                        if (txt.isNotEmpty()) paragraphs.add(txt)
                        inP = false
                    }
                }
            }
            event = parser.next()
        }
        val title = paragraphs.firstOrNull() ?: "Slide $number"
        val body = if (paragraphs.size > 1) paragraphs.drop(1) else emptyList()
        return SlideData(number = number, title = title, bullets = body)
    }

    fun parseZipEntries(file: File): List<ZipEntryInfo> {
        ZipFile(file).use { zip ->
            return zip.entries().asSequence()
                .take(500)
                .map { e ->
                    ZipEntryInfo(
                        name = e.name,
                        sizeBytes = e.size.coerceAtLeast(0L),
                        compressedBytes = e.compressedSize.coerceAtLeast(0L),
                        isDirectory = e.isDirectory
                    )
                }
                .sortedWith(compareByDescending<ZipEntryInfo> { it.isDirectory }.thenBy { it.name.lowercase() })
                .toList()
        }
    }

    private fun extractTrailingNumber(path: String): Int {
        val m = Regex("(\\d+)\\.xml$").find(path)
        return m?.groupValues?.get(1)?.toIntOrNull() ?: 0
    }
}
