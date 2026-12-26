package com.fsuite.app.scanner

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.pdf.LoadParams
import android.graphics.pdf.PdfRenderer
import android.os.Build
import android.os.ParcelFileDescriptor
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import com.fsuite.app.viewer.OfficeParsers
import com.fsuite.app.viewer.WordBlock
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.OutputStream
import java.security.MessageDigest
import java.util.Locale
import javax.crypto.Cipher
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min

enum class WatermarkStyle(val label: String) {
    DIAGONAL("Diagonal"),
    TILED("Tiled"),
    CENTER("Center"),
    TOP_RIGHT("Top-Right"),
    BOTTOM("Bottom")
}

data class WatermarkOptions(
    val text: String = "CONFIDENTIAL",
    val style: WatermarkStyle = WatermarkStyle.DIAGONAL,
    val opacity: Float = 0.28f,
    val sizeScale: Float = 1.0f,
    val colorArgb: Int = Color.rgb(71, 85, 105)
)

sealed interface UnlockResult {
    data class Success(val file: File, val pageCount: Int) : UnlockResult
    data object AlreadyUnlocked : UnlockResult
    data object WrongPassword : UnlockResult
    data object UnsupportedEncryption : UnlockResult
    data class Error(val message: String) : UnlockResult
}

/**
 * Pure-Kotlin RC4 cipher used by ISO 32000-1 PDF Standard Security Handler (V=1/2/3).
 */
private object Rc4 {
    fun crypt(key: ByteArray, data: ByteArray): ByteArray {
        val s = IntArray(256) { it }
        var j = 0
        for (i in 0..255) {
            j = (j + s[i] + (key[i % key.size].toInt() and 0xFF)) and 0xFF
            val tmp = s[i]; s[i] = s[j]; s[j] = tmp
        }
        val out = ByteArray(data.size)
        var i = 0
        j = 0
        for (k in data.indices) {
            i = (i + 1) and 0xFF
            j = (j + s[i]) and 0xFF
            val tmp = s[i]; s[i] = s[j]; s[j] = tmp
            val t = s[(s[i] + s[j]) and 0xFF]
            out[k] = ((data[k].toInt() and 0xFF) xor t).toByte()
        }
        return out
    }
}

private fun md5(vararg parts: ByteArray): ByteArray {
    val md = MessageDigest.getInstance("MD5")
    for (p in parts) md.update(p)
    return md.digest()
}

private val PDF_PASSWORD_PADDING = byteArrayOf(
    0x28, 0xBF.toByte(), 0x4E, 0x5E, 0x4E, 0x75, 0x8A.toByte(), 0x41,
    0x64, 0x00, 0x4E, 0x56, 0xFF.toByte(), 0xFA.toByte(), 0x01, 0x08,
    0x2E, 0x2E, 0x00, 0xB6.toByte(), 0xD0.toByte(), 0x68, 0x3E, 0x80.toByte(),
    0x2F, 0x0C, 0xA9.toByte(), 0xFE.toByte(), 0x64, 0x53, 0x69, 0x7A
)

private fun padPassword(password: String): ByteArray {
    val raw = password.toByteArray(Charsets.ISO_8859_1)
    val out = ByteArray(32)
    val copyLen = min(raw.size, 32)
    System.arraycopy(raw, 0, out, 0, copyLen)
    if (copyLen < 32) {
        System.arraycopy(PDF_PASSWORD_PADDING, 0, out, copyLen, 32 - copyLen)
    }
    return out
}

private fun intToLe4(v: Int): ByteArray = byteArrayOf(
    (v and 0xFF).toByte(),
    ((v ushr 8) and 0xFF).toByte(),
    ((v ushr 16) and 0xFF).toByte(),
    ((v ushr 24) and 0xFF).toByte()
)

private fun ByteArray.toHexUpper(): String {
    val sb = StringBuilder(size * 2)
    for (b in this) sb.append(String.format(Locale.US, "%02X", b.toInt() and 0xFF))
    return sb.toString()
}

private fun hexToBytes(hex: String): ByteArray {
    val clean = hex.filter { it.isDigit() || it in 'a'..'f' || it in 'A'..'F' }
    val len = clean.length / 2
    val out = ByteArray(len)
    for (i in 0 until len) {
        out[i] = clean.substring(i * 2, i * 2 + 2).toInt(16).toByte()
    }
    return out
}

private fun objectKey(fileKey: ByteArray, objNum: Int, genNum: Int, aes: Boolean = false): ByteArray {
    val suffix = byteArrayOf(
        (objNum and 0xFF).toByte(),
        ((objNum ushr 8) and 0xFF).toByte(),
        ((objNum ushr 16) and 0xFF).toByte(),
        (genNum and 0xFF).toByte(),
        ((genNum ushr 8) and 0xFF).toByte()
    )
    val hash = if (aes) {
        md5(fileKey, suffix, byteArrayOf(0x73, 0x41, 0x6C, 0x54)) // "sAlT"
    } else {
        md5(fileKey, suffix)
    }
    return hash.copyOf(min(fileKey.size + 5, 16))
}

/**
 * Pure-Kotlin PDF 1.4 writer supporting /Filter /DCTDecode JPEG streams
 * and optional ISO 32000-1 Standard Security Handler (V=2, R=3, 128-bit RC4) encryption.
 */
class CompactJpegPdfWriter(
    private val out: OutputStream,
    private val encryptKey: ByteArray? = null,
    private val encryptDictBody: String? = null,
    private val fileIdHex: String? = null
) {
    private var offset = 0L
    private val objectOffsets = ArrayList<Long>()
    private val pageObjIds = ArrayList<Int>()
    private var nextObjId = 3 // 1 = Catalog, 2 = Pages

    init {
        writeAscii("%PDF-1.4\n%\u00E2\u00E3\u00CF\u00D3\n")
        objectOffsets.add(0L) // 0 unused
        objectOffsets.add(0L) // 1 Catalog
        objectOffsets.add(0L) // 2 Pages
    }

    fun addJpegPage(jpegBytes: ByteArray, imgW: Int, imgH: Int, pageWpt: Int, pageHpt: Int) {
        val imgId = allocObj()
        val contentId = allocObj()
        val pageId = allocObj()

        val imgStream = if (encryptKey != null) {
            Rc4.crypt(objectKey(encryptKey, imgId, 0), jpegBytes)
        } else jpegBytes

        markObj(imgId)
        writeAscii(
            "$imgId 0 obj\n<< /Type /XObject /Subtype /Image /Width $imgW /Height $imgH " +
                "/ColorSpace /DeviceRGB /BitsPerComponent 8 /Filter /DCTDecode /Length ${imgStream.size} >>\nstream\n"
        )
        writeBytes(imgStream)
        writeAscii("\nendstream\nendobj\n")

        val rawContent = String.format(Locale.US, "q %d 0 0 %d 0 0 cm /Im0 Do Q\n", pageWpt, pageHpt)
            .toByteArray(Charsets.US_ASCII)
        val contentStream = if (encryptKey != null) {
            Rc4.crypt(objectKey(encryptKey, contentId, 0), rawContent)
        } else rawContent

        markObj(contentId)
        writeAscii("$contentId 0 obj\n<< /Length ${contentStream.size} >>\nstream\n")
        writeBytes(contentStream)
        writeAscii("\nendstream\nendobj\n")

        markObj(pageId)
        writeAscii(
            "$pageId 0 obj\n<< /Type /Page /Parent 2 0 R /MediaBox [0 0 $pageWpt $pageHpt] " +
                "/Resources << /XObject << /Im0 $imgId 0 R >> >> /Contents $contentId 0 R >>\nendobj\n"
        )
        pageObjIds.add(pageId)
    }

    fun finish() {
        val kids = pageObjIds.joinToString(" ") { "$it 0 R" }
        objectOffsets[2] = offset
        writeAscii("2 0 obj\n<< /Type /Pages /Kids [$kids] /Count ${pageObjIds.size} >>\nendobj\n")

        objectOffsets[1] = offset
        writeAscii("1 0 obj\n<< /Type /Catalog /Pages 2 0 R >>\nendobj\n")

        val encryptObjId = if (encryptDictBody != null) {
            val id = allocObj()
            markObj(id)
            writeAscii("$id 0 obj\n$encryptDictBody\nendobj\n")
            id
        } else null

        val xrefOffset = offset
        val totalObjs = objectOffsets.size
        writeAscii("xref\n0 $totalObjs\n")
        writeAscii("0000000000 65535 f \n")
        for (i in 1 until totalObjs) {
            writeAscii(String.format(Locale.US, "%010d 00000 n \n", objectOffsets[i]))
        }
        val trailerExtra = if (encryptObjId != null && fileIdHex != null) {
            " /Encrypt $encryptObjId 0 R /ID [<$fileIdHex> <$fileIdHex>]"
        } else ""
        writeAscii("trailer\n<< /Size $totalObjs /Root 1 0 R$trailerExtra >>\nstartxref\n$xrefOffset\n%%EOF\n")
        out.flush()
    }

    private fun allocObj(): Int {
        val id = nextObjId++
        objectOffsets.add(0L)
        return id
    }

    private fun markObj(id: Int) {
        objectOffsets[id] = offset
    }

    private fun writeAscii(s: String) {
        writeBytes(s.toByteArray(Charsets.ISO_8859_1))
    }

    private fun writeBytes(b: ByteArray) {
        out.write(b)
        offset += b.size
    }
}

object PdfSecurityTools {

    /**
     * Encrypts any PDF with real ISO 32000-1 Standard Security Handler (V=2, R=3, 128-bit RC4).
     * Universally recognized by Adobe Acrobat, Google Drive, Chrome, iOS Preview, and Android viewers.
     */
    suspend fun protectPdf(
        inputFile: File,
        outputFile: File,
        password: String,
        allowPrinting: Boolean = true,
        allowCopying: Boolean = false,
        onProgress: (Int, Int) -> Unit = { _, _ -> }
    ): File = withContext(Dispatchers.IO) {
        require(password.isNotEmpty()) { "Password cannot be empty" }
        outputFile.parentFile?.mkdirs()

        // Primary: Lossless ISO 32000-1 AES-128 encryption via TomRoush/PdfBox-Android (zero rasterization!)
        try {
            com.tom_roush.pdfbox.pdmodel.PDDocument.load(inputFile).use { doc ->
                val ap = com.tom_roush.pdfbox.pdmodel.encryption.AccessPermission().apply {
                    setCanPrint(allowPrinting)
                    setCanExtractContent(allowCopying)
                    setCanModify(false)
                    setCanModifyAnnotations(false)
                    setCanFillInForm(true)
                    setCanAssembleDocument(false)
                }
                val spp = com.tom_roush.pdfbox.pdmodel.encryption.StandardProtectionPolicy(
                    password, password, ap
                ).apply {
                    encryptionKeyLength = 128
                    setPreferAES(true)
                }
                withContext(Dispatchers.Main) { onProgress(1, 2) }
                doc.protect(spp)
                doc.save(outputFile)
                withContext(Dispatchers.Main) { onProgress(2, 2) }
            }
            if (outputFile.exists() && outputFile.length() > 0L) {
                return@withContext outputFile
            }
        } catch (_: Throwable) {
            outputFile.delete()
        }

        // Fallback: Permission bits per ISO 32000-1 Table 22 (1-based bits: 3=print, 5=copy, 7-8=reserved)
        var perm = -3904 // base locked (bits 7..32 set properly for R=3)
        if (allowPrinting) perm = perm or (1 shl 2) or (1 shl 11) // bits 3 & 12
        if (allowCopying) perm = perm or (1 shl 4) or (1 shl 9)   // bits 5 & 10

        val fileId = md5(
            "${outputFile.name}_${System.currentTimeMillis()}_${inputFile.length()}".toByteArray(Charsets.UTF_8)
        )
        val paddedUser = padPassword(password)
        val paddedOwner = padPassword(password)

        // Algorithm 3: compute /O (Owner key)
        var ownerHash = md5(paddedOwner)
        repeat(50) { ownerHash = md5(ownerHash) }
        val ownerKey16 = ownerHash.copyOf(16)
        var oVal = Rc4.crypt(ownerKey16, paddedUser)
        for (i in 1..19) {
            val k = ByteArray(16) { idx -> (ownerKey16[idx].toInt() xor i).toByte() }
            oVal = Rc4.crypt(k, oVal)
        }

        // Algorithm 2: compute 128-bit file encryption key
        var encKey = md5(paddedUser, oVal, intToLe4(perm), fileId)
        repeat(50) { encKey = md5(encKey.copyOf(16)) }
        val fileKey = encKey.copyOf(16)

        // Algorithm 5: compute /U (User key)
        var uVal = Rc4.crypt(fileKey, md5(PDF_PASSWORD_PADDING, fileId))
        for (i in 1..19) {
            val k = ByteArray(16) { idx -> (fileKey[idx].toInt() xor i).toByte() }
            uVal = Rc4.crypt(k, uVal)
        }
        val uFull = ByteArray(32)
        System.arraycopy(uVal, 0, uFull, 0, 16)

        val encryptDict = "<< /Filter /Standard /V 2 /R 3 /Length 128 /P $perm " +
            "/O <${oVal.toHexUpper()}> /U <${uFull.toHexUpper()}> >>"

        val pfd = ParcelFileDescriptor.open(inputFile, ParcelFileDescriptor.MODE_READ_ONLY)
        FileOutputStream(outputFile).buffered(64 * 1024).use { fos ->
            val writer = CompactJpegPdfWriter(
                out = fos,
                encryptKey = fileKey,
                encryptDictBody = encryptDict,
                fileIdHex = fileId.toHexUpper()
            )
            pfd.use {
                PdfRenderer(it).use { r ->
                    val total = r.pageCount.coerceAtLeast(1)
                    val baos = ByteArrayOutputStream(256 * 1024)
                    for (i in 0 until r.pageCount) {
                        withContext(Dispatchers.Main) { onProgress(i + 1, total) }
                        r.openPage(i).use { p ->
                            val origW = p.width
                            val origH = p.height
                            val scale = (1550f / maxOf(origW, origH).coerceAtLeast(1)).coerceIn(1f, 2.5f)
                            val rw = (origW * scale).toInt().coerceAtLeast(1)
                            val rh = (origH * scale).toInt().coerceAtLeast(1)
                            val bmp = Bitmap.createBitmap(rw, rh, Bitmap.Config.ARGB_8888)
                            bmp.eraseColor(Color.WHITE)
                            p.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_PRINT)
                            baos.reset()
                            bmp.compress(Bitmap.CompressFormat.JPEG, 86, baos)
                            bmp.recycle()
                            writer.addJpegPage(baos.toByteArray(), rw, rh, origW, origH)
                        }
                    }
                }
            }
            writer.finish()
        }
        outputFile
    }

    /**
     * Checks if a PDF file appears to require a password / has an /Encrypt entry.
     */
    fun isPdfEncrypted(file: File): Boolean {
        return try {
            val bytes = file.readBytes()
            val latin = String(bytes, Charsets.ISO_8859_1)
            latin.contains("/Encrypt")
        } catch (_: Exception) {
            false
        }
    }

    /**
     * Unlocks a password-protected PDF:
     * - On Android 15 (API 35+): uses native PdfRenderer(LoadParams) supporting RC4 & AES-256.
     * - On Android 8–14 (API 26–34): uses pure-Kotlin Standard Security Handler decryptor (RC4-40/128, AES-128).
     */
    suspend fun unlockPdf(
        inputFile: File,
        outputFile: File,
        password: String,
        onProgress: (Int, Int) -> Unit = { _, _ -> }
    ): UnlockResult = withContext(Dispatchers.IO) {
        outputFile.parentFile?.mkdirs()

        // Quick check if PDF opens without password
        try {
            ParcelFileDescriptor.open(inputFile, ParcelFileDescriptor.MODE_READ_ONLY).use { pfd ->
                PdfRenderer(pfd).use { r ->
                    if (r.pageCount > 0) return@withContext UnlockResult.AlreadyUnlocked
                }
            }
        } catch (_: SecurityException) {
            // Expected for password-protected PDFs
        } catch (e: Exception) {
            if (!isPdfEncrypted(inputFile)) {
                return@withContext UnlockResult.Error(e.message ?: "Unable to read PDF")
            }
        }

        // Primary: Lossless decryption via TomRoush/PdfBox-Android (RC4-40/128, AES-128, AND AES-256 on API 26+!)
        try {
            withContext(Dispatchers.Main) { onProgress(1, 2) }
            var unlockedPages = 0
            com.tom_roush.pdfbox.pdmodel.PDDocument.load(inputFile, password).use { doc ->
                unlockedPages = doc.numberOfPages
                doc.isAllSecurityToBeRemoved = true
                doc.save(outputFile)
            }
            withContext(Dispatchers.Main) { onProgress(2, 2) }
            if (outputFile.exists() && outputFile.length() > 0L) {
                return@withContext UnlockResult.Success(outputFile, unlockedPages)
            }
        } catch (e: com.tom_roush.pdfbox.pdmodel.encryption.InvalidPasswordException) {
            outputFile.delete()
            return@withContext UnlockResult.WrongPassword
        } catch (_: Throwable) {
            outputFile.delete()
        }

        // Fast native path on Android 15+ (handles RC4-40, RC4-128, AES-128, AND AES-256!)
        if (Build.VERSION.SDK_INT >= 35) {
            when (val nativeRes = unlockPdfApi35(inputFile, outputFile, password, onProgress)) {
                is UnlockResult.Success, UnlockResult.WrongPassword -> return@withContext nativeRes
                else -> Unit // Fall through to pure-Kotlin decryptor
            }
        }

        // Pure-Kotlin PDF Standard Security Handler decryptor (RC4-40, RC4-128, AES-128)
        return@withContext unlockPdfPureKotlin(inputFile, outputFile, password, onProgress)
    }

    @androidx.annotation.RequiresApi(35)
    private suspend fun unlockPdfApi35(
        inputFile: File,
        outputFile: File,
        password: String,
        onProgress: (Int, Int) -> Unit
    ): UnlockResult {
        return try {
            val loadParams = LoadParams.Builder().setPassword(password).build()
            var count = 0
            ParcelFileDescriptor.open(inputFile, ParcelFileDescriptor.MODE_READ_ONLY).use { pfd ->
                PdfRenderer(pfd, loadParams).use { r ->
                    count = r.pageCount.coerceAtLeast(1)
                    FileOutputStream(outputFile).buffered(64 * 1024).use { fos ->
                        val writer = CompactJpegPdfWriter(fos)
                        val baos = ByteArrayOutputStream(256 * 1024)
                        for (i in 0 until r.pageCount) {
                            withContext(Dispatchers.Main) { onProgress(i + 1, count) }
                            r.openPage(i).use { p ->
                                val origW = p.width
                                val origH = p.height
                                val scale = (1550f / maxOf(origW, origH).coerceAtLeast(1)).coerceIn(1f, 2.5f)
                                val rw = (origW * scale).toInt().coerceAtLeast(1)
                                val rh = (origH * scale).toInt().coerceAtLeast(1)
                                val bmp = Bitmap.createBitmap(rw, rh, Bitmap.Config.ARGB_8888)
                                bmp.eraseColor(Color.WHITE)
                                p.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_PRINT)
                                baos.reset()
                                bmp.compress(Bitmap.CompressFormat.JPEG, 88, baos)
                                bmp.recycle()
                                writer.addJpegPage(baos.toByteArray(), rw, rh, origW, origH)
                            }
                        }
                        writer.finish()
                    }
                }
            }
            UnlockResult.Success(outputFile, count)
        } catch (_: SecurityException) {
            outputFile.delete()
            UnlockResult.WrongPassword
        } catch (e: Exception) {
            outputFile.delete()
            UnlockResult.Error(e.message ?: "Unlock failed")
        }
    }

    private suspend fun unlockPdfPureKotlin(
        inputFile: File,
        outputFile: File,
        password: String,
        onProgress: (Int, Int) -> Unit
    ): UnlockResult {
        try {
            val raw = inputFile.readBytes()
            val latin = String(raw, Charsets.ISO_8859_1)

            val encRefMatch = Regex("/Encrypt\\s+(\\d+)\\s+\\d+\\s+R").find(latin)
                ?: return UnlockResult.UnsupportedEncryption
            val encObjId = encRefMatch.groupValues[1].toInt()

            val encObjMatch = Regex("\\b$encObjId\\s+0\\s+obj\\s*<<(.*?)>>\\s*endobj", RegexOption.DOT_MATCHES_ALL)
                .find(latin) ?: return UnlockResult.UnsupportedEncryption
            val encDict = encObjMatch.groupValues[1]

            val v = Regex("/V\\s+(\\d+)").find(encDict)?.groupValues?.get(1)?.toIntOrNull() ?: return UnlockResult.UnsupportedEncryption
            val r = Regex("/R\\s+(\\d+)").find(encDict)?.groupValues?.get(1)?.toIntOrNull() ?: return UnlockResult.UnsupportedEncryption
            val p = Regex("/P\\s+(-?\\d+)").find(encDict)?.groupValues?.get(1)?.toIntOrNull() ?: return UnlockResult.UnsupportedEncryption
            val lengthBits = Regex("/Length\\s+(\\d+)").find(encDict)?.groupValues?.get(1)?.toIntOrNull()
                ?: if (v == 1) 40 else 128

            if (v !in listOf(1, 2, 4) || r !in 2..4) {
                return UnlockResult.UnsupportedEncryption
            }
            val keyLenBytes = (lengthBits / 8).coerceIn(5, 16)
            val useAes = v == 4 && encDict.contains("/AESV2")

            val oBytes = extractPdfStringBytes(encDict, "/O") ?: return UnlockResult.UnsupportedEncryption
            val uBytes = extractPdfStringBytes(encDict, "/U") ?: return UnlockResult.UnsupportedEncryption
            val idMatch = Regex("/ID\\s*\\[\\s*<([0-9A-Fa-f]+)>").find(latin)
                ?: return UnlockResult.UnsupportedEncryption
            val fileId = hexToBytes(idMatch.groupValues[1])

            // Verify password (try as user password, then owner password)
            val fileKey = computeKeyForUserPassword(password, oBytes, uBytes, p, fileId, r, keyLenBytes)
                ?: computeKeyForOwnerPassword(password, oBytes, uBytes, p, fileId, r, keyLenBytes)
                ?: return UnlockResult.WrongPassword

            withContext(Dispatchers.Main) { onProgress(1, 2) }

            // Rebuild PDF with every indirect object stream decrypted and /Encrypt removed
            val out = ByteArrayOutputStream(raw.size)
            val objRegex = Regex("(\\d+)\\s+(\\d+)\\s+obj\\b")
            var cursor = 0
            while (cursor < raw.size) {
                val match = objRegex.find(latin, cursor) ?: break
                val objStart = match.range.first
                val objNum = match.groupValues[1].toInt()
                val genNum = match.groupValues[2].toInt()
                out.write(raw, cursor, objStart - cursor)

                val endObjIdx = latin.indexOf("endobj", match.range.last)
                if (endObjIdx < 0) {
                    out.write(raw, objStart, raw.size - objStart)
                    cursor = raw.size
                    break
                }
                val objEnd = endObjIdx + 6
                if (objNum == encObjId) {
                    // Replace Encrypt object with harmless null object so offsets don't break xref
                    out.write("$objNum $genNum obj\nnull\nendobj".toByteArray(Charsets.ISO_8859_1))
                } else {
                    val objBytes = raw.copyOfRange(objStart, objEnd)
                    val objStr = String(objBytes, Charsets.ISO_8859_1)
                    val streamKwIdx = objStr.indexOf("stream")
                    val endStreamIdx = objStr.lastIndexOf("endstream")
                    if (streamKwIdx >= 0 && endStreamIdx > streamKwIdx) {
                        var dataStart = streamKwIdx + 6
                        if (dataStart < objStr.length && objStr[dataStart] == '\r') dataStart++
                        if (dataStart < objStr.length && objStr[dataStart] == '\n') dataStart++
                        var dataEnd = endStreamIdx
                        if (dataEnd > dataStart && objStr[dataEnd - 1] == '\n') dataEnd--
                        if (dataEnd > dataStart && objStr[dataEnd - 1] == '\r') dataEnd--

                        val encryptedStream = objBytes.copyOfRange(dataStart, dataEnd)
                        val k = objectKey(fileKey, objNum, genNum, aes = useAes)
                        val decrypted = if (useAes && encryptedStream.size >= 16) {
                            try {
                                val iv = encryptedStream.copyOfRange(0, 16)
                                val ct = encryptedStream.copyOfRange(16, encryptedStream.size)
                                val cipher = Cipher.getInstance("AES/CBC/PKCS5Padding")
                                cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(k, "AES"), IvParameterSpec(iv))
                                cipher.doFinal(ct)
                            } catch (_: Exception) {
                                encryptedStream
                            }
                        } else {
                            Rc4.crypt(k, encryptedStream)
                        }

                        // Update /Length in header if needed
                        val header = objStr.substring(0, dataStart)
                            .replace(Regex("/Length\\s+\\d+"), "/Length ${decrypted.size}")
                        out.write(header.toByteArray(Charsets.ISO_8859_1))
                        out.write(decrypted)
                        out.write("\nendstream\nendobj".toByteArray(Charsets.ISO_8859_1))
                    } else {
                        out.write(objBytes)
                    }
                }
                cursor = objEnd
            }
            if (cursor < raw.size) out.write(raw, cursor, raw.size - cursor)

            // Strip /Encrypt reference from trailer
            val cleanedBytes = String(out.toByteArray(), Charsets.ISO_8859_1)
                .replace(Regex("/Encrypt\\s+\\d+\\s+\\d+\\s+R"), "")
                .toByteArray(Charsets.ISO_8859_1)

            // Re-render through PdfRenderer so xref table is guaranteed 100% clean and compact
            val tmpDecrypted = File(outputFile.parentFile, "${outputFile.name}.dec.tmp")
            tmpDecrypted.writeBytes(cleanedBytes)
            try {
                ParcelFileDescriptor.open(tmpDecrypted, ParcelFileDescriptor.MODE_READ_ONLY).use { pfd ->
                    PdfRenderer(pfd).use { rdr ->
                        val count = rdr.pageCount.coerceAtLeast(1)
                        FileOutputStream(outputFile).buffered(64 * 1024).use { fos ->
                            val writer = CompactJpegPdfWriter(fos)
                            val baos = ByteArrayOutputStream(256 * 1024)
                            for (i in 0 until rdr.pageCount) {
                                withContext(Dispatchers.Main) { onProgress(i + 1, count) }
                                rdr.openPage(i).use { pg ->
                                    val origW = pg.width
                                    val origH = pg.height
                                    val scale = (1550f / maxOf(origW, origH).coerceAtLeast(1)).coerceIn(1f, 2.5f)
                                    val rw = (origW * scale).toInt().coerceAtLeast(1)
                                    val rh = (origH * scale).toInt().coerceAtLeast(1)
                                    val bmp = Bitmap.createBitmap(rw, rh, Bitmap.Config.ARGB_8888)
                                    bmp.eraseColor(Color.WHITE)
                                    pg.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_PRINT)
                                    baos.reset()
                                    bmp.compress(Bitmap.CompressFormat.JPEG, 88, baos)
                                    bmp.recycle()
                                    writer.addJpegPage(baos.toByteArray(), rw, rh, origW, origH)
                                }
                            }
                            writer.finish()
                        }
                        tmpDecrypted.delete()
                        return UnlockResult.Success(outputFile, count)
                    }
                }
            } catch (_: Exception) {
                tmpDecrypted.delete()
                return UnlockResult.UnsupportedEncryption
            }
        } catch (e: Exception) {
            return UnlockResult.Error(e.message ?: "Unlock failed")
        }
    }

    private fun extractPdfStringBytes(dict: String, key: String): ByteArray? {
        // Hex string form: /O <...>
        Regex("$key\\s*<([0-9A-Fa-f\\s]+)>").find(dict)?.let {
            return hexToBytes(it.groupValues[1])
        }
        // Literal string form: /O (...)
        val idx = dict.indexOf("$key(").takeIf { it >= 0 } ?: dict.indexOf("$key (").takeIf { it >= 0 } ?: return null
        val start = dict.indexOf('(', idx) + 1
        val out = ByteArrayOutputStream()
        var i = start
        var depth = 1
        while (i < dict.length && depth > 0) {
            val c = dict[i]
            when {
                c == '\\' && i + 1 < dict.length -> {
                    val next = dict[i + 1]
                    when (next) {
                        'n' -> { out.write('\n'.code); i += 2 }
                        'r' -> { out.write('\r'.code); i += 2 }
                        't' -> { out.write('\t'.code); i += 2 }
                        'b' -> { out.write('\b'.code); i += 2 }
                        'f' -> { out.write('\u000C'.code); i += 2 }
                        '(', ')', '\\' -> { out.write(next.code); i += 2 }
                        in '0'..'7' -> {
                            var oct = next.toString()
                            var k = i + 2
                            while (k < dict.length && oct.length < 3 && dict[k] in '0'..'7') {
                                oct += dict[k]; k++
                            }
                            out.write(oct.toInt(8) and 0xFF)
                            i = k
                        }
                        else -> { out.write(next.code); i += 2 }
                    }
                }
                c == '(' -> { depth++; out.write(c.code); i++ }
                c == ')' -> { depth--; if (depth > 0) out.write(c.code); i++ }
                else -> { out.write(c.code); i++ }
            }
        }
        return out.toByteArray()
    }

    private fun computeKeyForUserPassword(
        pw: String, o: ByteArray, u: ByteArray, p: Int, id: ByteArray, r: Int, keyLen: Int
    ): ByteArray? {
        val padded = padPassword(pw)
        var hash = md5(padded, o.copyOf(32), intToLe4(p), id)
        if (r >= 3) repeat(50) { hash = md5(hash.copyOf(keyLen)) }
        val key = hash.copyOf(keyLen)

        return if (r == 2) {
            val expected = Rc4.crypt(key, PDF_PASSWORD_PADDING)
            if (expected.contentEquals(u.copyOf(32))) key else null
        } else {
            var computed = Rc4.crypt(key, md5(PDF_PASSWORD_PADDING, id))
            for (i in 1..19) {
                val tk = ByteArray(key.size) { idx -> (key[idx].toInt() xor i).toByte() }
                computed = Rc4.crypt(tk, computed)
            }
            if (computed.copyOf(16).contentEquals(u.copyOf(16))) key else null
        }
    }

    private fun computeKeyForOwnerPassword(
        pw: String, o: ByteArray, u: ByteArray, p: Int, id: ByteArray, r: Int, keyLen: Int
    ): ByteArray? {
        var hash = md5(padPassword(pw))
        if (r >= 3) repeat(50) { hash = md5(hash.copyOf(keyLen)) }
        val ownerKey = hash.copyOf(keyLen)
        val userPadded = if (r == 2) {
            Rc4.crypt(ownerKey, o.copyOf(32))
        } else {
            var tmp = o.copyOf(32)
            for (i in 19 downTo 0) {
                val tk = ByteArray(ownerKey.size) { idx -> (ownerKey[idx].toInt() xor i).toByte() }
                tmp = Rc4.crypt(tk, tmp)
            }
            tmp
        }
        val userPw = String(userPadded, Charsets.ISO_8859_1)
        return computeKeyForUserPassword(userPw, o, u, p, id, r, keyLen)
    }
}

object OfficeToPdfConverter {

    /**
     * Converts .docx (or .txt/.md/.rtf/.doc plain text) into crisp A4 portrait PDF pages.
     */
    suspend fun wordToPdf(
        inputFile: File,
        outputFile: File,
        onProgress: (Int, Int) -> Unit = { _, _ -> }
    ): File = withContext(Dispatchers.IO) {
        outputFile.parentFile?.mkdirs()
        val ext = inputFile.extension.lowercase(Locale.US)
        require(ext != "doc") { "Legacy .doc format is not supported. Please save as .docx first." }
        val blocks: List<WordBlock> = if (ext == "docx") {
            try {
                OfficeParsers.parseDocx(inputFile)
            } catch (_: Exception) {
                emptyList()
            }
        } else {
            inputFile.readText(Charsets.UTF_8)
                .lines()
                .map { WordBlock.Paragraph(it) }
        }.ifEmpty {
            listOf(WordBlock.Paragraph("(Empty document)"))
        }

        val pageW = 1240
        val pageH = 1754 // A4 @ 150 DPI
        val marginX = 88f
        val marginTop = 96f
        val marginBottom = 96f
        val contentW = (pageW - marginX * 2).toInt()
        val maxContentY = pageH - marginBottom

        val bodyPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(30, 41, 59)
            textSize = 24f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.NORMAL)
        }
        val boldPaint = TextPaint(bodyPaint).apply {
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            color = Color.rgb(15, 23, 42)
        }
        val headingPaints = mapOf(
            1 to TextPaint(boldPaint).apply { textSize = 38f; color = Color.rgb(15, 23, 42) },
            2 to TextPaint(boldPaint).apply { textSize = 31f; color = Color.rgb(30, 41, 59) },
            3 to TextPaint(boldPaint).apply { textSize = 26f; color = Color.rgb(51, 65, 85) }
        )
        val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(203, 213, 225)
            style = Paint.Style.STROKE
            strokeWidth = 1.5f
        }
        val headerBgPaint = Paint().apply { color = Color.rgb(241, 245, 249) }
        val footerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(100, 116, 139)
            textSize = 18f
        }

        val pageBitmaps = ArrayList<Bitmap>()
        var bmp = Bitmap.createBitmap(pageW, pageH, Bitmap.Config.ARGB_8888).also { it.eraseColor(Color.WHITE) }
        var canvas = Canvas(bmp)
        var y = marginTop

        fun newPage() {
            pageBitmaps.add(bmp)
            bmp = Bitmap.createBitmap(pageW, pageH, Bitmap.Config.ARGB_8888).also { it.eraseColor(Color.WHITE) }
            canvas = Canvas(bmp)
            y = marginTop
        }

        for (block in blocks) {
            when (block) {
                is WordBlock.Heading -> {
                    val tp = headingPaints[block.level] ?: headingPaints[2]!!
                    val layout = StaticLayout.Builder.obtain(block.text, 0, block.text.length, tp, contentW)
                        .setAlignment(Layout.Alignment.ALIGN_NORMAL)
                        .setLineSpacing(6f, 1.1f)
                        .build()
                    val needed = layout.height + 24f
                    if (y + needed > maxContentY && y > marginTop) newPage()
                    y += 14f
                    canvas.save()
                    canvas.translate(marginX, y)
                    layout.draw(canvas)
                    canvas.restore()
                    y += layout.height + 14f
                }
                is WordBlock.Paragraph -> {
                    val text = if (block.isBullet) "•  ${block.text}" else block.text
                    if (text.isBlank()) {
                        y += 16f
                        continue
                    }
                    val tp = if (block.isBold) boldPaint else bodyPaint
                    val indent = if (block.isBullet) 24f else 0f
                    val width = (contentW - indent).toInt().coerceAtLeast(100)
                    val layout = StaticLayout.Builder.obtain(text, 0, text.length, tp, width)
                        .setAlignment(Layout.Alignment.ALIGN_NORMAL)
                        .setLineSpacing(6f, 1.22f)
                        .build()
                    if (y + layout.height > maxContentY && y > marginTop) newPage()
                    canvas.save()
                    canvas.translate(marginX + indent, y)
                    layout.draw(canvas)
                    canvas.restore()
                    y += layout.height + 12f
                }
                is WordBlock.Table -> {
                    if (block.rows.isEmpty()) continue
                    val cols = block.rows.maxOf { it.size }.coerceAtLeast(1)
                    val colW = contentW.toFloat() / cols
                    val cellPaint = TextPaint(bodyPaint).apply { textSize = 19f }
                    val cellBold = TextPaint(boldPaint).apply { textSize = 19f }
                    block.rows.forEachIndexed { rIdx, row ->
                        val isHeader = rIdx == 0
                        val layouts = (0 until cols).map { cIdx ->
                            val txt = row.getOrNull(cIdx) ?: ""
                            StaticLayout.Builder.obtain(txt, 0, txt.length, if (isHeader) cellBold else cellPaint, (colW - 16f).toInt().coerceAtLeast(40))
                                .build()
                        }
                        val rowH = max(40f, (layouts.maxOfOrNull { it.height } ?: 20) + 18f)
                        if (y + rowH > maxContentY && y > marginTop) newPage()
                        if (isHeader) canvas.drawRect(marginX, y, marginX + contentW, y + rowH, headerBgPaint)
                        for (cIdx in 0 until cols) {
                            val left = marginX + cIdx * colW
                            canvas.drawRect(left, y, left + colW, y + rowH, borderPaint)
                            canvas.save()
                            canvas.translate(left + 8f, y + 9f)
                            layouts[cIdx].draw(canvas)
                            canvas.restore()
                        }
                        y += rowH
                    }
                    y += 18f
                }
            }
        }
        pageBitmaps.add(bmp)

        val total = pageBitmaps.size
        FileOutputStream(outputFile).buffered(64 * 1024).use { fos ->
            val writer = CompactJpegPdfWriter(fos)
            val baos = ByteArrayOutputStream(256 * 1024)
            pageBitmaps.forEachIndexed { idx, pBmp ->
                withContext(Dispatchers.Main) { onProgress(idx + 1, total) }
                val c = Canvas(pBmp)
                val footer = "${idx + 1} / $total"
                c.drawText(footer, pageW - marginX - footerPaint.measureText(footer), pageH - 42f, footerPaint)
                baos.reset()
                pBmp.compress(Bitmap.CompressFormat.JPEG, 88, baos)
                pBmp.recycle()
                writer.addJpegPage(baos.toByteArray(), pageW, pageH, 595, 842)
            }
            writer.finish()
        }
        outputFile
    }

    /**
     * Converts .pptx presentation into crisp 16:9 widescreen PDF slides.
     */
    suspend fun pptToPdf(
        inputFile: File,
        outputFile: File,
        onProgress: (Int, Int) -> Unit = { _, _ -> }
    ): File = withContext(Dispatchers.IO) {
        outputFile.parentFile?.mkdirs()
        val ext = inputFile.extension.lowercase(Locale.US)
        require(ext != "ppt") { "Legacy .ppt format is not supported. Please save as .pptx first." }
        val slides = try { OfficeParsers.parsePptx(inputFile) } catch (_: Exception) { emptyList() }
        require(slides.isNotEmpty()) { "Could not read slides from this PowerPoint file." }

        val slideW = 1600
        val slideH = 900
        val marginX = 96f

        val bgPaint = Paint().apply { color = Color.rgb(255, 255, 255) }
        val accentBarPaint = Paint().apply { color = Color.rgb(183, 241, 11) } // F-Suite BrandVolt accent
        val darkBarPaint = Paint().apply { color = Color.rgb(15, 23, 42) }
        val titlePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(15, 23, 42)
            textSize = 48f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        }
        val bulletPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(51, 65, 85)
            textSize = 28f
        }
        val footerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(100, 116, 139)
            textSize = 20f
        }
        val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(203, 213, 225)
            style = Paint.Style.STROKE
            strokeWidth = 1.5f
        }
        val headerBg = Paint().apply { color = Color.rgb(241, 245, 249) }

        val total = slides.size
        FileOutputStream(outputFile).buffered(64 * 1024).use { fos ->
            val writer = CompactJpegPdfWriter(fos)
            val baos = ByteArrayOutputStream(256 * 1024)
            slides.forEachIndexed { idx, slide ->
                withContext(Dispatchers.Main) { onProgress(idx + 1, total) }
                val bmp = Bitmap.createBitmap(slideW, slideH, Bitmap.Config.ARGB_8888)
                val c = Canvas(bmp)
                c.drawRect(0f, 0f, slideW.toFloat(), slideH.toFloat(), bgPaint)
                c.drawRect(0f, 0f, slideW.toFloat(), 14f, darkBarPaint)
                c.drawRect(0f, 0f, 220f, 14f, accentBarPaint)

                var y = 84f
                val titleText = slide.title.ifBlank { "Slide ${slide.number}" }
                val titleLayout = StaticLayout.Builder.obtain(titleText, 0, titleText.length, titlePaint, (slideW - marginX * 2).toInt())
                    .setMaxLines(2)
                    .build()
                c.save()
                c.translate(marginX, y)
                titleLayout.draw(c)
                c.restore()
                y += titleLayout.height + 28f

                // Subtle divider under title
                c.drawRect(marginX, y, marginX + 120f, y + 4f, accentBarPaint)
                y += 32f

                for (bullet in slide.bullets) {
                    if (y > slideH - 96f) break
                    val text = "•  $bullet"
                    val layout = StaticLayout.Builder.obtain(text, 0, text.length, bulletPaint, (slideW - marginX * 2 - 20).toInt())
                        .setLineSpacing(6f, 1.15f)
                        .build()
                    c.save()
                    c.translate(marginX + 12f, y)
                    layout.draw(c)
                    c.restore()
                    y += layout.height + 16f
                }

                for (table in slide.tables) {
                    if (table.isEmpty() || y > slideH - 120f) break
                    val cols = table.maxOf { it.size }.coerceAtLeast(1)
                    val colW = (slideW - marginX * 2) / cols
                    val tp = TextPaint(bulletPaint).apply { textSize = 20f }
                    table.take(8).forEachIndexed { rIdx, row ->
                        val rh = 42f
                        if (y + rh > slideH - 76f) return@forEachIndexed
                        if (rIdx == 0) c.drawRect(marginX, y, slideW - marginX, y + rh, headerBg)
                        for (cIdx in 0 until cols) {
                            val left = marginX + cIdx * colW
                            c.drawRect(left, y, left + colW, y + rh, borderPaint)
                            val cell = row.getOrNull(cIdx) ?: ""
                            c.drawText(cell.take(28), left + 10f, y + 28f, tp)
                        }
                        y += rh
                    }
                    y += 18f
                }

                val slideLabel = "${slide.number} / $total"
                c.drawText(slideLabel, slideW - marginX - footerPaint.measureText(slideLabel), slideH - 34f, footerPaint)

                baos.reset()
                bmp.compress(Bitmap.CompressFormat.JPEG, 88, baos)
                bmp.recycle()
                writer.addJpegPage(baos.toByteArray(), slideW, slideH, 842, 474)
            }
            writer.finish()
        }
        outputFile
    }

    /**
     * Converts .xlsx / .csv / .tsv spreadsheets into crisp A4 landscape PDF pages.
     */
    suspend fun excelToPdf(
        inputFile: File,
        outputFile: File,
        onProgress: (Int, Int) -> Unit = { _, _ -> }
    ): File = withContext(Dispatchers.IO) {
        outputFile.parentFile?.mkdirs()
        val ext = inputFile.extension.lowercase(Locale.US)
        require(ext != "xls") { "Legacy .xls format is not supported. Please save as .xlsx or .csv first." }
        val workbook = when (ext) {
            "csv" -> OfficeParsers.parseCsv(inputFile, ',')
            "tsv" -> OfficeParsers.parseCsv(inputFile, '\t')
            else -> OfficeParsers.parseXlsx(inputFile)
        }
        require(workbook.sheets.isNotEmpty()) { "No sheets found in this spreadsheet." }

        val pageW = 1684
        val pageH = 1190 // A4 landscape @ 150 DPI
        val marginX = 56f
        val marginTop = 86f
        val marginBottom = 56f
        val tableW = pageW - marginX * 2
        val rowH = 38f
        val rowsPerPage = ((pageH - marginTop - marginBottom - rowH) / rowH).toInt().coerceAtLeast(1)

        val titlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(15, 23, 42)
            textSize = 26f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        }
        val headerTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(15, 23, 42)
            textSize = 18f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        }
        val cellTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(30, 41, 59)
            textSize = 17f
        }
        val headerBg = Paint().apply { color = Color.rgb(226, 232, 240) }
        val zebraBg = Paint().apply { color = Color.rgb(248, 250, 252) }
        val borderPaint = Paint().apply {
            color = Color.rgb(203, 213, 225)
            style = Paint.Style.STROKE
            strokeWidth = 1.2f
        }
        val footerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(100, 116, 139)
            textSize = 16f
        }

        val pages = ArrayList<Bitmap>()
        val maxColsPerPage = 10

        for (sheet in workbook.sheets) {
            val totalCols = max(1, sheet.columnCount)
            val rows = sheet.rows.ifEmpty { listOf(emptyList()) }
            val colChunks = ceil(totalCols / maxColsPerPage.toFloat()).toInt().coerceAtLeast(1)
            val rowChunks = ceil(rows.size / rowsPerPage.toFloat()).toInt().coerceAtLeast(1)

            for (rChunk in 0 until rowChunks) {
                val rStart = rChunk * rowsPerPage
                val rEnd = min(rows.size, rStart + rowsPerPage)
                for (cChunk in 0 until colChunks) {
                    val cStart = cChunk * maxColsPerPage
                    val cEnd = min(totalCols, cStart + maxColsPerPage)
                    val colsHere = max(1, cEnd - cStart)
                    val colW = tableW / colsHere

                    val bmp = Bitmap.createBitmap(pageW, pageH, Bitmap.Config.ARGB_8888).also { it.eraseColor(Color.WHITE) }
                    val c = Canvas(bmp)

                    val partLabel = if (colChunks > 1) "  (Cols ${cStart + 1}–$cEnd)" else ""
                    c.drawText("${sheet.name}$partLabel", marginX, 54f, titlePaint)

                    var y = marginTop
                    for (rIdx in rStart until rEnd) {
                        val row = rows[rIdx]
                        val isHeader = rIdx == 0
                        when {
                            isHeader -> c.drawRect(marginX, y, marginX + tableW, y + rowH, headerBg)
                            (rIdx - rStart) % 2 == 1 -> c.drawRect(marginX, y, marginX + tableW, y + rowH, zebraBg)
                        }
                        for (ci in 0 until colsHere) {
                            val left = marginX + ci * colW
                            c.drawRect(left, y, left + colW, y + rowH, borderPaint)
                            val txt = row.getOrNull(cStart + ci) ?: ""
                            if (txt.isNotEmpty()) {
                                val p = if (isHeader) headerTextPaint else cellTextPaint
                                c.save()
                                c.clipRect(left + 6f, y, left + colW - 6f, y + rowH)
                                c.drawText(txt, left + 8f, y + 25f, p)
                                c.restore()
                            }
                        }
                        y += rowH
                    }
                    pages.add(bmp)
                }
            }
        }

        val total = pages.size
        FileOutputStream(outputFile).buffered(64 * 1024).use { fos ->
            val writer = CompactJpegPdfWriter(fos)
            val baos = ByteArrayOutputStream(256 * 1024)
            pages.forEachIndexed { idx, pBmp ->
                withContext(Dispatchers.Main) { onProgress(idx + 1, total) }
                val c = Canvas(pBmp)
                val footer = "Page ${idx + 1} / $total"
                c.drawText(footer, pageW - marginX - footerPaint.measureText(footer), pageH - 22f, footerPaint)
                baos.reset()
                pBmp.compress(Bitmap.CompressFormat.JPEG, 88, baos)
                pBmp.recycle()
                writer.addJpegPage(baos.toByteArray(), pageW, pageH, 842, 595)
            }
            writer.finish()
        }
        outputFile
    }
}

object PdfPageTools {

    /**
     * Rebuilds a PDF keeping only the specified 0-based page indices.
     */
    suspend fun deletePages(
        inputFile: File,
        outputFile: File,
        keepIndices: List<Int>,
        onProgress: (Int, Int) -> Unit = { _, _ -> }
    ): File = withContext(Dispatchers.IO) {
        require(keepIndices.isNotEmpty()) { "At least one page must remain" }
        outputFile.parentFile?.mkdirs()

        // Primary: Lossless page removal via TomRoush/PdfBox-Android (keeps selectable text & vectors!)
        try {
            val keepSet = keepIndices.toSet()
            com.tom_roush.pdfbox.pdmodel.PDDocument.load(inputFile).use { doc ->
                val origCount = doc.numberOfPages
                for (i in (origCount - 1) downTo 0) {
                    if (i !in keepSet) {
                        doc.removePage(i)
                    }
                }
                if (doc.numberOfPages > 0) {
                    withContext(Dispatchers.Main) { onProgress(keepIndices.size, keepIndices.size) }
                    doc.save(outputFile)
                    if (outputFile.exists() && outputFile.length() > 0L) {
                        return@withContext outputFile
                    }
                }
            }
        } catch (_: Throwable) {
            outputFile.delete()
        }

        ParcelFileDescriptor.open(inputFile, ParcelFileDescriptor.MODE_READ_ONLY).use { pfd ->
            PdfRenderer(pfd).use { r ->
                val total = keepIndices.size
                FileOutputStream(outputFile).buffered(64 * 1024).use { fos ->
                    val writer = CompactJpegPdfWriter(fos)
                    val baos = ByteArrayOutputStream(256 * 1024)
                    keepIndices.forEachIndexed { pos, pageIdx ->
                        if (pageIdx !in 0 until r.pageCount) return@forEachIndexed
                        withContext(Dispatchers.Main) { onProgress(pos + 1, total) }
                        r.openPage(pageIdx).use { p ->
                            val origW = p.width
                            val origH = p.height
                            val scale = (1600f / maxOf(origW, origH).coerceAtLeast(1)).coerceIn(1f, 2.5f)
                            val rw = (origW * scale).toInt().coerceAtLeast(1)
                            val rh = (origH * scale).toInt().coerceAtLeast(1)
                            val bmp = Bitmap.createBitmap(rw, rh, Bitmap.Config.ARGB_8888)
                            bmp.eraseColor(Color.WHITE)
                            p.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_PRINT)
                            baos.reset()
                            bmp.compress(Bitmap.CompressFormat.JPEG, 88, baos)
                            bmp.recycle()
                            writer.addJpegPage(baos.toByteArray(), rw, rh, origW, origH)
                        }
                    }
                    writer.finish()
                }
            }
        }
        outputFile
    }

    /**
     * Stamps a clean, customizable watermark onto every page of a PDF.
     */
    suspend fun watermarkPdf(
        inputFile: File,
        outputFile: File,
        options: WatermarkOptions,
        onProgress: (Int, Int) -> Unit = { _, _ -> }
    ): File = withContext(Dispatchers.IO) {
        val label = options.text.trim().ifEmpty { "CONFIDENTIAL" }
        outputFile.parentFile?.mkdirs()

        // Primary: Lossless vector transparent watermark overlay via TomRoush/PdfBox-Android
        val isWinAnsiSafe = label.all { it.code in 32..126 || it.code in 160..255 }
        if (isWinAnsiSafe) {
            try {
                com.tom_roush.pdfbox.pdmodel.PDDocument.load(inputFile).use { doc ->
                    val total = doc.numberOfPages.coerceAtLeast(1)
                    val font = com.tom_roush.pdfbox.pdmodel.font.PDType1Font.HELVETICA_BOLD
                    val rCol = (options.colorArgb shr 16) and 0xFF
                    val gCol = (options.colorArgb shr 8) and 0xFF
                    val bCol = options.colorArgb and 0xFF
                    val gs = com.tom_roush.pdfbox.pdmodel.graphics.state.PDExtendedGraphicsState().apply {
                        nonStrokingAlphaConstant = options.opacity.coerceIn(0.05f, 0.9f)
                    }
                    for (i in 0 until doc.numberOfPages) {
                        withContext(Dispatchers.Main) { onProgress(i + 1, total) }
                        val page = doc.getPage(i)
                        val box = page.mediaBox
                        val w = box.width
                        val h = box.height
                        val baseSize = (min(w, h) * 0.085f * options.sizeScale).coerceIn(12f, min(w, h) * 0.28f)
                        com.tom_roush.pdfbox.pdmodel.PDPageContentStream(
                            doc,
                            page,
                            com.tom_roush.pdfbox.pdmodel.PDPageContentStream.AppendMode.APPEND,
                            true,
                            true
                        ).use { cs ->
                            cs.saveGraphicsState()
                            cs.setGraphicsStateParameters(gs)
                            cs.setNonStrokingColor(rCol, gCol, bCol)
                            when (options.style) {
                                WatermarkStyle.DIAGONAL -> {
                                    val textW = font.getStringWidth(label) / 1000f * baseSize
                                    val angle = Math.toRadians(35.0)
                                    val cx = w / 2f - (textW / 2f) * kotlin.math.cos(angle).toFloat()
                                    val cy = h / 2f - (textW / 2f) * kotlin.math.sin(angle).toFloat()
                                    cs.beginText()
                                    cs.setFont(font, baseSize)
                                    cs.setTextMatrix(com.tom_roush.pdfbox.util.Matrix.getRotateInstance(angle, cx, cy))
                                    cs.showText(label)
                                    cs.endText()
                                }
                                WatermarkStyle.TILED -> {
                                    val tileSize = baseSize * 0.62f
                                    val textW = font.getStringWidth(label) / 1000f * tileSize
                                    val stepX = (textW + w * 0.18f).coerceAtLeast(w * 0.34f)
                                    val stepY = (h * 0.22f).coerceAtLeast(tileSize * 2.6f)
                                    val angle = Math.toRadians(30.0)
                                    var y = -h * 0.2f
                                    var row = 0
                                    while (y < h * 1.2f) {
                                        var x = -w * 0.2f + (if (row % 2 == 1) stepX / 2f else 0f)
                                        while (x < w * 1.2f) {
                                            cs.beginText()
                                            cs.setFont(font, tileSize)
                                            cs.setTextMatrix(com.tom_roush.pdfbox.util.Matrix.getRotateInstance(angle, x, y))
                                            cs.showText(label)
                                            cs.endText()
                                            x += stepX
                                        }
                                        y += stepY
                                        row++
                                    }
                                }
                                WatermarkStyle.CENTER -> {
                                    val textW = font.getStringWidth(label) / 1000f * baseSize
                                    cs.beginText()
                                    cs.setFont(font, baseSize)
                                    cs.newLineAtOffset((w - textW) / 2f, h / 2f)
                                    cs.showText(label)
                                    cs.endText()
                                }
                                WatermarkStyle.TOP_RIGHT -> {
                                    val sz = baseSize * 0.58f
                                    val textW = font.getStringWidth(label) / 1000f * sz
                                    cs.beginText()
                                    cs.setFont(font, sz)
                                    cs.newLineAtOffset(w * 0.94f - textW, h * 0.92f)
                                    cs.showText(label)
                                    cs.endText()
                                }
                                WatermarkStyle.BOTTOM -> {
                                    val sz = baseSize * 0.58f
                                    val textW = font.getStringWidth(label) / 1000f * sz
                                    cs.beginText()
                                    cs.setFont(font, sz)
                                    cs.newLineAtOffset((w - textW) / 2f, h * 0.06f)
                                    cs.showText(label)
                                    cs.endText()
                                }
                            }
                            cs.restoreGraphicsState()
                        }
                    }
                    doc.save(outputFile)
                }
                if (outputFile.exists() && outputFile.length() > 0L) {
                    return@withContext outputFile
                }
            } catch (_: Throwable) {
                outputFile.delete()
            }
        }

        // Fallback: Raster watermark (handles Unicode / Hindi / Emoji labels)
        ParcelFileDescriptor.open(inputFile, ParcelFileDescriptor.MODE_READ_ONLY).use { pfd ->
            PdfRenderer(pfd).use { r ->
                val total = r.pageCount.coerceAtLeast(1)
                FileOutputStream(outputFile).buffered(64 * 1024).use { fos ->
                    val writer = CompactJpegPdfWriter(fos)
                    val baos = ByteArrayOutputStream(256 * 1024)
                    for (i in 0 until r.pageCount) {
                        withContext(Dispatchers.Main) { onProgress(i + 1, total) }
                        r.openPage(i).use { p ->
                            val origW = p.width
                            val origH = p.height
                            val scale = (1550f / maxOf(origW, origH).coerceAtLeast(1)).coerceIn(1f, 2.5f)
                            val rw = (origW * scale).toInt().coerceAtLeast(1)
                            val rh = (origH * scale).toInt().coerceAtLeast(1)
                            val bmp = Bitmap.createBitmap(rw, rh, Bitmap.Config.ARGB_8888)
                            bmp.eraseColor(Color.WHITE)
                            p.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_PRINT)
                            drawWatermark(Canvas(bmp), rw.toFloat(), rh.toFloat(), options.copy(text = label))
                            baos.reset()
                            bmp.compress(Bitmap.CompressFormat.JPEG, 86, baos)
                            bmp.recycle()
                            writer.addJpegPage(baos.toByteArray(), rw, rh, origW, origH)
                        }
                    }
                    writer.finish()
                }
            }
        }
        outputFile
    }

    fun drawWatermark(canvas: Canvas, w: Float, h: Float, options: WatermarkOptions) {
        val label = options.text.trim()
        if (label.isEmpty()) return
        val baseSize = (min(w, h) * 0.085f * options.sizeScale).coerceIn(14f, min(w, h) * 0.28f)
        val alphaInt = (options.opacity.coerceIn(0.05f, 0.9f) * 255).toInt()
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = options.colorArgb
            alpha = alphaInt
            textSize = baseSize
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            textAlign = Paint.Align.CENTER
        }
        val fm = paint.fontMetrics
        val baselineOffset = -(fm.ascent + fm.descent) / 2f

        when (options.style) {
            WatermarkStyle.DIAGONAL -> {
                canvas.save()
                canvas.translate(w / 2f, h / 2f)
                canvas.rotate(-35f)
                canvas.drawText(label, 0f, baselineOffset, paint)
                canvas.restore()
            }
            WatermarkStyle.TILED -> {
                val tilePaint = Paint(paint).apply { textSize = baseSize * 0.62f }
                val stepX = (tilePaint.measureText(label) + w * 0.18f).coerceAtLeast(w * 0.34f)
                val stepY = (h * 0.22f).coerceAtLeast(baseSize * 2.6f)
                canvas.save()
                canvas.rotate(-30f, w / 2f, h / 2f)
                var y = -h * 0.4f
                var row = 0
                while (y < h * 1.4f) {
                    var x = -w * 0.4f + (if (row % 2 == 1) stepX / 2f else 0f)
                    while (x < w * 1.4f) {
                        canvas.drawText(label, x, y, tilePaint)
                        x += stepX
                    }
                    y += stepY
                    row++
                }
                canvas.restore()
            }
            WatermarkStyle.CENTER -> {
                canvas.drawText(label, w / 2f, h / 2f + baselineOffset, paint)
            }
            WatermarkStyle.TOP_RIGHT -> {
                paint.textAlign = Paint.Align.RIGHT
                paint.textSize = baseSize * 0.58f
                canvas.drawText(label, w * 0.94f, h * 0.08f + baselineOffset, paint)
            }
            WatermarkStyle.BOTTOM -> {
                paint.textSize = baseSize * 0.58f
                canvas.drawText(label, w / 2f, h * 0.94f, paint)
            }
        }
    }
}
