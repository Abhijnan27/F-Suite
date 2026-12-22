package com.fsuite.app.viewer

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color as AndroidColor
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.webkit.WebSettings
import android.webkit.WebView
import android.widget.Toast
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.gestures.rememberTransformableState
import androidx.compose.foundation.gestures.transformable
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material.icons.outlined.ChevronLeft
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.FolderZip
import androidx.compose.material.icons.outlined.InsertDriveFile
import androidx.compose.material.icons.outlined.PictureAsPdf
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.outlined.WrapText
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.FileProvider
import com.fsuite.app.model.DocCategory
import com.fsuite.app.model.DocItem
import com.fsuite.app.model.formatBytes
import com.fsuite.app.ui.theme.BrandVolt
import com.fsuite.app.ui.theme.BrandVoltDarkText
import com.fsuite.app.ui.theme.LocalExtendedColors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.security.MessageDigest
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun UniversalFileViewerScreen(
    doc: DocItem,
    cachedFile: File?,
    isLoading: Boolean,
    errorMessage: String?,
    onBack: () -> Unit,
    onShare: (DocItem, File?) -> Unit,
    onConvertImageToPdf: (File) -> Unit,
    onEditPdf: (DocItem, File) -> Unit = { _, _ -> }
) {
    val context = LocalContext.current
    val colors = MaterialTheme.colorScheme
    val ext = LocalExtendedColors.current

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.background)
    ) {
        // Sleek compact top bar
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(colors.surface)
                .statusBarsPadding()
                .padding(horizontal = 8.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onBack) {
                Icon(
                    imageVector = Icons.AutoMirrored.Outlined.ArrowBack,
                    contentDescription = "Back",
                    tint = colors.onSurface
                )
            }
            Box(
                modifier = Modifier
                    .size(32.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(doc.category.accent.copy(alpha = 0.14f)),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = doc.category.badge.take(3),
                    color = doc.category.accent,
                    fontSize = 9.5.sp,
                    fontWeight = FontWeight.Bold
                )
            }
            Spacer(Modifier.width(10.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = doc.name,
                    color = colors.onSurface,
                    fontSize = 14.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = "${doc.extension.uppercase(Locale.US).ifBlank { "FILE" }}  •  ${doc.formattedSize}",
                    color = ext.subtleValueText,
                    fontSize = 11.sp
                )
            }
            if (cachedFile != null && doc.category == DocCategory.IMAGE) {
                IconButton(onClick = { onConvertImageToPdf(cachedFile) }) {
                    Icon(
                        imageVector = Icons.Outlined.PictureAsPdf,
                        contentDescription = "Convert to PDF",
                        tint = BrandVolt
                    )
                }
            }
            IconButton(onClick = { onShare(doc, cachedFile) }) {
                Icon(
                    imageVector = Icons.Outlined.Share,
                    contentDescription = "Share",
                    tint = colors.onSurface
                )
            }
            IconButton(onClick = { openExternally(context, doc, cachedFile) }) {
                Icon(
                    imageVector = Icons.AutoMirrored.Outlined.OpenInNew,
                    contentDescription = "Open with",
                    tint = colors.onSurface
                )
            }
        }
        HorizontalDivider(color = ext.dividerColor, thickness = 1.dp)

        // Content body
        Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
            when {
                isLoading -> {
                    Column(
                        modifier = Modifier.align(Alignment.Center),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        CircularProgressIndicator(color = BrandVolt, strokeWidth = 2.5.dp)
                        Spacer(Modifier.height(12.dp))
                        Text(
                            text = "Opening ${doc.extension.uppercase(Locale.US).ifBlank { "file" }}...",
                            color = ext.subtleValueText,
                            fontSize = 13.sp
                        )
                    }
                }
                errorMessage != null || cachedFile == null -> {
                    Column(
                        modifier = Modifier.align(Alignment.Center).padding(32.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.InsertDriveFile,
                            contentDescription = null,
                            tint = ext.subtleValueText,
                            modifier = Modifier.size(48.dp)
                        )
                        Spacer(Modifier.height(12.dp))
                        Text(
                            text = errorMessage ?: "Unable to read this file.",
                            color = colors.onSurface,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Medium
                        )
                        Spacer(Modifier.height(16.dp))
                        Button(
                            onClick = { openExternally(context, doc, cachedFile) },
                            colors = ButtonDefaults.buttonColors(
                                containerColor = BrandVolt,
                                contentColor = BrandVoltDarkText
                            )
                        ) {
                            Text("Open with system app", fontWeight = FontWeight.SemiBold)
                        }
                    }
                }
                doc.category == DocCategory.PDF -> PdfDocumentViewer(
                    file = cachedFile,
                    onEditClick = { onEditPdf(doc, cachedFile) }
                )
                doc.category == DocCategory.EXCEL -> ExcelSpreadsheetViewer(cachedFile, doc.extension)
                doc.category == DocCategory.WORD -> WordDocumentViewer(cachedFile, doc.extension)
                doc.category == DocCategory.SLIDES -> SlidesPresentationViewer(cachedFile, doc.extension)
                doc.category == DocCategory.IMAGE -> ImageZoomViewer(cachedFile)
                doc.category == DocCategory.ARCHIVE -> ZipArchiveViewer(cachedFile)
                doc.extension.lowercase(Locale.US) in setOf("html", "htm") -> HtmlWebViewer(cachedFile)
                doc.category == DocCategory.TEXT -> TextCodeViewer(cachedFile)
                else -> GenericFileInspector(doc, cachedFile) { openExternally(context, doc, cachedFile) }
            }
        }
    }
}

private data class PdfPageZoomState(
    val scale: Float = 1f,
    val offsetX: Float = 0f,
    val offsetY: Float = 0f
)

@Composable
private fun PdfDocumentViewer(
    file: File,
    onEditClick: () -> Unit = {}
) {
    val colors = MaterialTheme.colorScheme
    val ext = LocalExtendedColors.current

    var pageCount by remember { mutableIntStateOf(0) }
    var renderer by remember { mutableStateOf<PdfRenderer?>(null) }
    var fd by remember { mutableStateOf<ParcelFileDescriptor?>(null) }
    var errorText by remember { mutableStateOf<String?>(null) }
    var isSinglePageMode by remember { mutableStateOf(false) } // Default: Scroll view!
    var currentPageIdx by remember { mutableIntStateOf(0) }

    // Scroll view unified pinch-to-zoom & pan state
    var scrollScale by remember { mutableFloatStateOf(1f) }
    var scrollOffsetX by remember { mutableFloatStateOf(0f) }
    var scrollOffsetY by remember { mutableFloatStateOf(0f) }

    // Per-page independent zoom state (for Page view)
    val pageZooms = remember { androidx.compose.runtime.mutableStateMapOf<Int, PdfPageZoomState>() }

    DisposableEffect(file.absolutePath) {
        try {
            val pfd = ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
            val r = PdfRenderer(pfd)
            fd = pfd
            renderer = r
            pageCount = r.pageCount
        } catch (e: Exception) {
            errorText = "Could not render PDF (it may be password-protected or corrupted)."
        }
        onDispose {
            try { renderer?.close() } catch (_: Exception) {}
            try { fd?.close() } catch (_: Exception) {}
            renderer = null
            fd = null
        }
    }

    if (errorText != null) {
        Box(Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
            Text(errorText ?: "", color = colors.error, fontSize = 14.sp)
        }
        return
    }

    val activeRenderer = renderer ?: return
    if (pageCount <= 0) return

    val pagerState = rememberPagerState(initialPage = currentPageIdx.coerceIn(0, pageCount - 1)) { pageCount }
    val listState = rememberLazyListState()
    val activeZoom = pageZooms[currentPageIdx] ?: PdfPageZoomState()
    val displayedScale = if (isSinglePageMode) activeZoom.scale else scrollScale

    LaunchedEffect(pagerState.currentPage, isSinglePageMode) {
        if (isSinglePageMode) currentPageIdx = pagerState.currentPage
    }
    LaunchedEffect(listState.firstVisibleItemIndex, isSinglePageMode) {
        if (!isSinglePageMode) currentPageIdx = listState.firstVisibleItemIndex
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(if (ext.isDark) Color(0xFF07080B) else Color(0xFFE2E6EC))
    ) {
        if (isSinglePageMode) {
            HorizontalPager(
                state = pagerState,
                userScrollEnabled = activeZoom.scale <= 1.03f,
                modifier = Modifier.fillMaxSize()
            ) { index ->
                val state = pageZooms[index] ?: PdfPageZoomState()
                ZoomablePdfPage(
                    renderer = activeRenderer,
                    pageIndex = index,
                    zoomState = state,
                    onZoomChange = { next -> pageZooms[index] = next }
                )
            }
        } else {
            // Scroll view by default with smooth 2-finger pinch-to-zoom, 4-way pan when zoomed,
            // and effortless 1-finger vertical scrolling when at 1x!
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .pointerInput(Unit) {
                        detectTapGestures(
                            onDoubleTap = {
                                if (scrollScale > 1.05f) {
                                    scrollScale = 1f
                                    scrollOffsetX = 0f
                                    scrollOffsetY = 0f
                                } else {
                                    scrollScale = 2.2f
                                }
                            }
                        )
                    }
                    .pointerInput(Unit) {
                        awaitEachGesture {
                            awaitFirstDown(requireUnconsumed = false)
                            do {
                                val event = awaitPointerEvent()
                                val pressedCount = event.changes.count { it.pressed }
                                if (pressedCount >= 2 || scrollScale > 1.03f) {
                                    val zoomChange = event.calculateZoom()
                                    val panChange = event.calculatePan()
                                    if (zoomChange != 1f || (pressedCount == 1 && scrollScale > 1.03f)) {
                                        val nextScale = (scrollScale * zoomChange).coerceIn(1f, 4.0f)
                                        scrollScale = nextScale
                                        if (nextScale <= 1.02f) {
                                            scrollScale = 1f
                                            scrollOffsetX = 0f
                                            scrollOffsetY = 0f
                                        } else {
                                            val maxX = (size.width * (nextScale - 1f)) * 0.5f
                                            val maxY = (size.height * (nextScale - 1f)) * 0.5f
                                            scrollOffsetX = (scrollOffsetX + panChange.x).coerceIn(-maxX, maxX)
                                            scrollOffsetY = (scrollOffsetY + panChange.y).coerceIn(-maxY, maxY)
                                        }
                                        event.changes.forEach { it.consume() }
                                    }
                                }
                            } while (event.changes.any { it.pressed })
                        }
                    }
            ) {
                LazyColumn(
                    state = listState,
                    userScrollEnabled = scrollScale <= 1.03f,
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 14.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier
                        .fillMaxSize()
                        .graphicsLayer {
                            scaleX = scrollScale
                            scaleY = scrollScale
                            translationX = scrollOffsetX
                            translationY = scrollOffsetY
                        }
                ) {
                    items(count = pageCount, key = { it }) { index ->
                        PdfOverviewCard(
                            renderer = activeRenderer,
                            pageIndex = index,
                            onTap = {}
                        )
                    }
                    item { Spacer(Modifier.height(84.dp)) }
                }
            }
        }

        // Crisp floating bottom page indicator & mode toggle
        Surface(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(bottom = 14.dp),
            shape = RoundedCornerShape(999.dp),
            color = colors.surface.copy(alpha = 0.96f),
            tonalElevation = 6.dp
        ) {
            Row(
                modifier = Modifier
                    .border(1.dp, ext.cardBorder, RoundedCornerShape(999.dp))
                    .padding(horizontal = 14.dp, vertical = 7.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(
                    text = "Page ${currentPageIdx + 1} / $pageCount",
                    color = colors.onSurface,
                    fontSize = 12.5.sp,
                    fontWeight = FontWeight.SemiBold
                )
                Text(
                    text = if (isSinglePageMode) "Scroll view" else "Page view",
                    color = ext.accentInteractive,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.clickable {
                        pageZooms.clear()
                        scrollScale = 1f
                        scrollOffsetX = 0f
                        scrollOffsetY = 0f
                        isSinglePageMode = !isSinglePageMode
                    }
                )
                if (displayedScale > 1.05f) {
                    Text(
                        text = "${(displayedScale * 100).toInt()}% • Reset",
                        color = ext.accentInteractive,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.clickable {
                            if (isSinglePageMode) {
                                pageZooms[currentPageIdx] = PdfPageZoomState()
                            } else {
                                scrollScale = 1f
                                scrollOffsetX = 0f
                                scrollOffsetY = 0f
                            }
                        }
                    )
                }
            }
        }

        // Simple floating PDF Editor pen button at the bottom-right corner
        Box(
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .navigationBarsPadding()
                .padding(end = 16.dp, bottom = 68.dp)
                .size(50.dp)
                .clip(CircleShape)
                .background(BrandVolt)
                .border(1.dp, Color(0x22000000), CircleShape)
                .clickable { onEditClick() },
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = Icons.Outlined.Edit,
                contentDescription = "Edit PDF",
                tint = BrandVoltDarkText,
                modifier = Modifier.size(22.dp)
            )
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ZoomablePdfPage(
    renderer: PdfRenderer,
    pageIndex: Int,
    zoomState: PdfPageZoomState,
    onZoomChange: (PdfPageZoomState) -> Unit
) {
    var bitmap by remember(pageIndex) { mutableStateOf<Bitmap?>(null) }

    LaunchedEffect(renderer, pageIndex) {
        withContext(Dispatchers.IO) {
            bitmap = try {
                synchronized(renderer) {
                    val page = renderer.openPage(pageIndex)
                    page.use { p ->
                        val ratio = p.width.toFloat() / p.height.coerceAtLeast(1)
                        val targetW = 1600
                        val targetH = (targetW / ratio).toInt().coerceIn(240, 2800)
                        Bitmap.createBitmap(targetW, targetH, Bitmap.Config.ARGB_8888).also { b ->
                            b.eraseColor(AndroidColor.WHITE)
                            p.render(b, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                        }
                    }
                }
            } catch (_: Exception) {
                null
            }
        }
    }

    DisposableEffect(pageIndex) {
        onDispose {
            bitmap?.recycle()
            bitmap = null
        }
    }

    val transformState = rememberTransformableState { zoomChange, panChange, _ ->
        val nextScale = (zoomState.scale * zoomChange).coerceIn(1f, 4.5f)
        if (nextScale <= 1.02f) {
            onZoomChange(PdfPageZoomState())
        } else {
            onZoomChange(
                PdfPageZoomState(
                    scale = nextScale,
                    offsetX = (zoomState.offsetX + panChange.x).coerceIn(-1600f, 1600f),
                    offsetY = (zoomState.offsetY + panChange.y).coerceIn(-2200f, 2200f)
                )
            )
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 8.dp, vertical = 10.dp)
            .pointerInput(pageIndex, zoomState.scale) {
                detectTapGestures(
                    onDoubleTap = {
                        if (zoomState.scale > 1.05f) {
                            onZoomChange(PdfPageZoomState())
                        } else {
                            onZoomChange(PdfPageZoomState(scale = 2.4f))
                        }
                    }
                )
            }
            .transformable(
                state = transformState,
                canPan = { zoomState.scale > 1.03f }
            ),
        contentAlignment = Alignment.Center
    ) {
        val b = bitmap
        if (b != null && !b.isRecycled) {
            Image(
                bitmap = b.asImageBitmap(),
                contentDescription = "PDF Page ${pageIndex + 1}",
                contentScale = ContentScale.Fit,
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        scaleX = zoomState.scale
                        scaleY = zoomState.scale
                        translationX = zoomState.offsetX
                        translationY = zoomState.offsetY
                    }
                    .clip(RoundedCornerShape(6.dp))
                    .background(Color.White)
            )
        } else {
            CircularProgressIndicator(
                color = BrandVolt,
                strokeWidth = 2.5.dp,
                modifier = Modifier.size(30.dp)
            )
        }
    }
}

@Composable
private fun PdfOverviewCard(
    renderer: PdfRenderer,
    pageIndex: Int,
    onTap: () -> Unit
) {
    var bitmap by remember(pageIndex) { mutableStateOf<Bitmap?>(null) }
    var aspect by remember(pageIndex) { mutableFloatStateOf(0.707f) }

    LaunchedEffect(renderer, pageIndex) {
        withContext(Dispatchers.IO) {
            val result = try {
                synchronized(renderer) {
                    val page = renderer.openPage(pageIndex)
                    page.use { p ->
                        val ratio = p.width.toFloat() / p.height.coerceAtLeast(1)
                        val targetW = 1100
                        val targetH = (targetW / ratio).toInt().coerceIn(200, 2000)
                        val b = Bitmap.createBitmap(targetW, targetH, Bitmap.Config.ARGB_8888)
                        b.eraseColor(AndroidColor.WHITE)
                        p.render(b, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                        b to ratio
                    }
                }
            } catch (_: Exception) {
                null
            }
            if (result != null) {
                aspect = result.second
                bitmap = result.first
            }
        }
    }

    DisposableEffect(pageIndex) {
        onDispose {
            bitmap?.recycle()
            bitmap = null
        }
    }

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .aspectRatio(aspect)
            .clip(RoundedCornerShape(8.dp))
            .background(Color.White)
            .clickable(onClick = onTap),
        contentAlignment = Alignment.Center
    ) {
        val b = bitmap
        if (b != null && !b.isRecycled) {
            Image(
                bitmap = b.asImageBitmap(),
                contentDescription = "PDF Page ${pageIndex + 1}",
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Fit
            )
        } else {
            CircularProgressIndicator(
                color = BrandVolt,
                strokeWidth = 2.dp,
                modifier = Modifier.size(26.dp)
            )
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ExcelSpreadsheetViewer(file: File, extension: String) {
    val colors = MaterialTheme.colorScheme
    val ext = LocalExtendedColors.current

    var workbook by remember { mutableStateOf<WorkbookData?>(null) }
    var activeSheetIdx by remember { mutableIntStateOf(0) }
    var selectedCell by remember { mutableStateOf<Pair<String, String>?>(null) }
    var searchQuery by remember { mutableStateOf("") }
    var errorMsg by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(file.absolutePath) {
        withContext(Dispatchers.IO) {
            try {
                val e = extension.lowercase(Locale.US)
                workbook = when (e) {
                    "csv" -> OfficeParsers.parseCsv(file, ',')
                    "tsv" -> OfficeParsers.parseCsv(file, '\t')
                    "xlsx", "xlsm" -> OfficeParsers.parseXlsx(file)
                    else -> null
                }
                if (workbook == null) {
                    errorMsg = "Legacy .$e binary format detected. Tap \"Open with\" to view externally or save as .xlsx/.csv."
                }
            } catch (ex: Exception) {
                errorMsg = "Failed to parse spreadsheet: ${ex.message ?: "Unsupported format"}"
            }
        }
    }

    if (errorMsg != null) {
        Box(Modifier.fillMaxSize().padding(28.dp), contentAlignment = Alignment.Center) {
            Text(errorMsg ?: "", color = ext.subtleValueText, fontSize = 13.5.sp)
        }
        return
    }

    val wb = workbook
    if (wb == null) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            CircularProgressIndicator(color = BrandVolt, strokeWidth = 2.5.dp)
        }
        return
    }

    val sheet = wb.sheets.getOrNull(activeSheetIdx) ?: wb.sheets.firstOrNull()
    if (sheet == null) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Text("Empty workbook", color = ext.subtleValueText)
        }
        return
    }

    val hScroll = rememberScrollState()
    val filteredRows = remember(sheet, searchQuery) {
        val q = searchQuery.trim().lowercase(Locale.US)
        if (q.isEmpty()) sheet.rows.mapIndexed { idx, r -> idx to r }
        else sheet.rows.mapIndexedNotNull { idx, r ->
            if (idx == 0 || r.any { it.lowercase(Locale.US).contains(q) }) idx to r else null
        }
    }

    Column(modifier = Modifier.fillMaxSize()) {
        // Formula / active cell inspector bar
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(colors.surfaceVariant)
                .padding(horizontal = 12.dp, vertical = 7.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = selectedCell?.first ?: "A1",
                color = BrandVolt,
                fontSize = 11.5.sp,
                fontWeight = FontWeight.Bold,
                modifier = Modifier
                    .clip(RoundedCornerShape(6.dp))
                    .background(colors.surface)
                    .padding(horizontal = 8.dp, vertical = 3.dp)
            )
            Spacer(Modifier.width(8.dp))
            Text(
                text = selectedCell?.second ?: "Tap any cell to inspect value",
                color = colors.onSurface,
                fontSize = 12.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
        }

        // Compact search bar
        OutlinedTextField(
            value = searchQuery,
            onValueChange = { searchQuery = it },
            placeholder = { Text("Search rows...", fontSize = 12.5.sp) },
            leadingIcon = { Icon(Icons.Outlined.Search, null, modifier = Modifier.size(18.dp)) },
            singleLine = true,
            colors = OutlinedTextFieldDefaults.colors(
                focusedBorderColor = BrandVolt,
                unfocusedBorderColor = ext.cardBorder
            ),
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 8.dp)
        )

        // Sheet grid
        val colWidth = 116.dp
        val rowNumWidth = 44.dp
        Box(modifier = Modifier.weight(1f).fillMaxWidth().horizontalScroll(hScroll)) {
            LazyColumn(modifier = Modifier.fillMaxSize()) {
                stickyHeader {
                    Row(modifier = Modifier.background(colors.surfaceVariant)) {
                        Box(
                            modifier = Modifier
                                .width(rowNumWidth)
                                .height(32.dp)
                                .border(0.5.dp, ext.cardBorder),
                            contentAlignment = Alignment.Center
                        ) {
                            Text("#", color = ext.subtleValueText, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                        }
                        for (c in 0 until sheet.columnCount) {
                            Box(
                                modifier = Modifier
                                    .width(colWidth)
                                    .height(32.dp)
                                    .border(0.5.dp, ext.cardBorder),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = OfficeParsers.columnLetter(c),
                                    color = ext.subtleValueText,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }
                    }
                }

                items(filteredRows, key = { it.first }) { (origRowIdx, cells) ->
                    val isHeader = origRowIdx == 0
                    val bg = when {
                        isHeader -> colors.surfaceVariant.copy(alpha = 0.7f)
                        origRowIdx % 2 == 1 -> colors.surface
                        else -> colors.background
                    }
                    Row(modifier = Modifier.background(bg)) {
                        Box(
                            modifier = Modifier
                                .width(rowNumWidth)
                                .height(36.dp)
                                .background(colors.surfaceVariant.copy(alpha = 0.45f))
                                .border(0.5.dp, ext.cardBorder),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = "${origRowIdx + 1}",
                                color = ext.subtleValueText,
                                fontSize = 10.5.sp
                            )
                        }
                        for (c in 0 until sheet.columnCount) {
                            val valText = cells.getOrNull(c) ?: ""
                            val ref = "${OfficeParsers.columnLetter(c)}${origRowIdx + 1}"
                            val isSelected = selectedCell?.first == ref
                            val isMatch = searchQuery.isNotBlank() &&
                                valText.contains(searchQuery.trim(), ignoreCase = true)
                            Box(
                                modifier = Modifier
                                    .width(colWidth)
                                    .height(36.dp)
                                    .background(
                                        when {
                                            isSelected -> BrandVolt.copy(alpha = 0.18f)
                                            isMatch -> BrandVolt.copy(alpha = 0.10f)
                                            else -> Color.Transparent
                                        }
                                    )
                                    .border(
                                        width = if (isSelected) 1.5.dp else 0.5.dp,
                                        color = if (isSelected) BrandVolt else ext.cardBorder
                                    )
                                    .clickable { selectedCell = ref to valText }
                                    .padding(horizontal = 8.dp),
                                contentAlignment = Alignment.CenterStart
                            ) {
                                Text(
                                    text = valText,
                                    color = colors.onSurface,
                                    fontSize = 12.sp,
                                    fontWeight = if (isHeader) FontWeight.SemiBold else FontWeight.Normal,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }
            }
        }

        // Bottom sheet tabs bar
        if (wb.sheets.isNotEmpty()) {
            HorizontalDivider(color = ext.dividerColor)
            LazyRow(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(colors.surface)
                    .navigationBarsPadding()
                    .padding(horizontal = 10.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                itemsIndexed(wb.sheets) { idx, s ->
                    val selected = idx == activeSheetIdx
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .background(if (selected) BrandVolt else colors.surfaceVariant)
                            .clickable {
                                activeSheetIdx = idx
                                selectedCell = null
                            }
                            .padding(horizontal = 14.dp, vertical = 7.dp)
                    ) {
                        Text(
                            text = "${s.name} (${s.rows.size})",
                            color = if (selected) BrandVoltDarkText else colors.onSurface,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun WordDocumentViewer(file: File, extension: String) {
    val colors = MaterialTheme.colorScheme
    val ext = LocalExtendedColors.current
    var blocks by remember { mutableStateOf<List<WordBlock>?>(null) }
    var rawFallback by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(file.absolutePath) {
        withContext(Dispatchers.IO) {
            try {
                if (extension.lowercase(Locale.US) == "docx") {
                    blocks = OfficeParsers.parseDocx(file)
                } else {
                    // Clean readable extraction for .rtf / legacy .doc
                    val raw = file.readText(Charsets.UTF_8)
                    val cleaned = raw.replace(Regex("\\\\[a-zA-Z]+-?\\d* ?"), " ")
                        .replace(Regex("[{}]"), "")
                        .replace(Regex("\\s{2,}"), "\n")
                        .trim()
                    rawFallback = cleaned.take(50_000)
                }
            } catch (e: Exception) {
                rawFallback = "Could not parse document directly. Tap Open with to launch in an external viewer."
            }
        }
    }

    if (blocks == null && rawFallback == null) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            CircularProgressIndicator(color = BrandVolt, strokeWidth = 2.5.dp)
        }
        return
    }

    SelectionContainer {
        LazyColumn(
            modifier = Modifier.fillMaxSize().background(colors.background),
            contentPadding = PaddingValues(horizontal = 18.dp, vertical = 18.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            if (rawFallback != null) {
                item {
                    Text(
                        text = rawFallback ?: "",
                        color = colors.onSurface,
                        fontSize = 14.sp,
                        lineHeight = 22.sp
                    )
                }
            } else {
                val list = blocks.orEmpty()
                if (list.isEmpty()) {
                    item {
                        Text(
                            text = "No readable text found in this document.",
                            color = ext.subtleValueText,
                            fontSize = 14.sp
                        )
                    }
                } else {
                    items(list) { block ->
                        when (block) {
                            is WordBlock.Heading -> Text(
                                text = block.text,
                                color = colors.onSurface,
                                fontSize = when (block.level) {
                                    1 -> 21.sp
                                    2 -> 17.5.sp
                                    else -> 15.5.sp
                                },
                                fontWeight = FontWeight.Bold,
                                lineHeight = 26.sp,
                                modifier = Modifier.padding(top = 6.dp, bottom = 2.dp)
                            )
                            is WordBlock.Paragraph -> Row(modifier = Modifier.fillMaxWidth()) {
                                if (block.isBullet) {
                                    Text(
                                        text = "•  ",
                                        color = BrandVolt,
                                        fontSize = 15.sp,
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                                Text(
                                    text = block.text,
                                    color = colors.onSurface.copy(alpha = 0.92f),
                                    fontSize = 14.sp,
                                    fontWeight = if (block.isBold) FontWeight.SemiBold else FontWeight.Normal,
                                    lineHeight = 21.5.sp,
                                    modifier = Modifier.weight(1f)
                                )
                            }
                            is WordBlock.Table -> {
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(10.dp))
                                        .border(1.dp, ext.cardBorder, RoundedCornerShape(10.dp))
                                        .horizontalScroll(rememberScrollState())
                                ) {
                                    block.rows.forEachIndexed { rIdx, row ->
                                        Row(
                                            modifier = Modifier.background(
                                                if (rIdx == 0) colors.surfaceVariant else colors.surface
                                            )
                                        ) {
                                            row.forEach { cell ->
                                                Box(
                                                    modifier = Modifier
                                                        .width(132.dp)
                                                        .border(0.5.dp, ext.cardBorder)
                                                        .padding(horizontal = 10.dp, vertical = 8.dp)
                                                ) {
                                                    Text(
                                                        text = cell,
                                                        color = colors.onSurface,
                                                        fontSize = 12.sp,
                                                        fontWeight = if (rIdx == 0) FontWeight.SemiBold else FontWeight.Normal
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
            item { Spacer(Modifier.height(48.dp)) }
        }
    }
}

@Composable
private fun SlidesPresentationViewer(file: File, extension: String) {
    val colors = MaterialTheme.colorScheme
    val ext = LocalExtendedColors.current
    var slides by remember { mutableStateOf<List<SlideData>?>(null) }
    var currentIdx by remember { mutableIntStateOf(0) }
    var errorText by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(file.absolutePath) {
        withContext(Dispatchers.IO) {
            try {
                if (extension.lowercase(Locale.US) == "pptx") {
                    slides = OfficeParsers.parsePptx(file)
                } else {
                    errorText = "Legacy .$extension format. Tap Open with to view externally."
                }
            } catch (e: Exception) {
                errorText = "Could not parse presentation."
            }
        }
    }

    if (errorText != null) {
        Box(Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
            Text(errorText ?: "", color = ext.subtleValueText, fontSize = 14.sp)
        }
        return
    }
    val list = slides
    if (list == null) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            CircularProgressIndicator(color = BrandVolt, strokeWidth = 2.5.dp)
        }
        return
    }
    if (list.isEmpty()) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Text("No slides found", color = ext.subtleValueText)
        }
        return
    }

    val slide = list[currentIdx.coerceIn(0, list.lastIndex)]

    Column(
        modifier = Modifier.fillMaxSize().padding(16.dp),
        verticalArrangement = Arrangement.SpaceBetween
    ) {
        // Main slide card (16:9 feel)
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .clip(RoundedCornerShape(18.dp))
                .background(colors.surface)
                .border(1.dp, ext.cardBorder, RoundedCornerShape(18.dp))
                .padding(22.dp)
                .verticalScroll(rememberScrollState())
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = "SLIDE ${slide.number}",
                    color = BrandVolt,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 1.sp
                )
                Text(
                    text = "${currentIdx + 1} of ${list.size}",
                    color = ext.subtleValueText,
                    fontSize = 11.5.sp
                )
            }
            Spacer(Modifier.height(14.dp))
            Text(
                text = slide.title,
                color = colors.onSurface,
                fontSize = 21.sp,
                fontWeight = FontWeight.Bold,
                lineHeight = 27.sp
            )
            Spacer(Modifier.height(16.dp))
            HorizontalDivider(color = ext.dividerColor)
            Spacer(Modifier.height(16.dp))
            slide.bullets.forEach { bullet ->
                Row(modifier = Modifier.padding(bottom = 10.dp)) {
                    Text("•  ", color = BrandVolt, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                    Text(
                        text = bullet,
                        color = colors.onSurface.copy(alpha = 0.9f),
                        fontSize = 14.5.sp,
                        lineHeight = 22.sp
                    )
                }
            }
        }

        Spacer(Modifier.height(14.dp))
        Row(
            modifier = Modifier.fillMaxWidth().navigationBarsPadding(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(
                onClick = { if (currentIdx > 0) currentIdx-- },
                enabled = currentIdx > 0,
                modifier = Modifier
                    .size(44.dp)
                    .clip(CircleShape)
                    .background(colors.surfaceVariant)
            ) {
                Icon(Icons.Outlined.ChevronLeft, "Previous", tint = colors.onSurface)
            }
            Text(
                text = "${currentIdx + 1} / ${list.size}",
                color = colors.onSurface,
                fontSize = 13.5.sp,
                fontWeight = FontWeight.SemiBold
            )
            IconButton(
                onClick = { if (currentIdx < list.lastIndex) currentIdx++ },
                enabled = currentIdx < list.lastIndex,
                modifier = Modifier
                    .size(44.dp)
                    .clip(CircleShape)
                    .background(colors.surfaceVariant)
            ) {
                Icon(Icons.Outlined.ChevronRight, "Next", tint = colors.onSurface)
            }
        }
    }
}

@Composable
private fun TextCodeViewer(file: File) {
    val context = LocalContext.current
    val colors = MaterialTheme.colorScheme
    val ext = LocalExtendedColors.current
    var lines by remember { mutableStateOf<List<String>?>(null) }
    var wrap by remember { mutableStateOf(true) }

    LaunchedEffect(file.absolutePath) {
        withContext(Dispatchers.IO) {
            lines = try {
                file.bufferedReader(Charsets.UTF_8).useLines { seq ->
                    seq.take(5000).toList()
                }
            } catch (_: Exception) {
                listOf("Unable to decode text file.")
            }
        }
    }

    val loaded = lines
    if (loaded == null) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            CircularProgressIndicator(color = BrandVolt, strokeWidth = 2.5.dp)
        }
        return
    }

    Column(modifier = Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(colors.surfaceVariant)
                .padding(horizontal = 14.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = "${loaded.size} lines",
                color = ext.subtleValueText,
                fontSize = 11.5.sp
            )
            Row {
                IconButton(onClick = { wrap = !wrap }, modifier = Modifier.size(34.dp)) {
                    Icon(
                        imageVector = Icons.Outlined.WrapText,
                        contentDescription = "Wrap text",
                        tint = if (wrap) BrandVolt else ext.subtleValueText,
                        modifier = Modifier.size(18.dp)
                    )
                }
                IconButton(
                    onClick = {
                        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                        cm.setPrimaryClip(ClipData.newPlainText(file.name, loaded.joinToString("\n")))
                        Toast.makeText(context, "Copied to clipboard", Toast.LENGTH_SHORT).show()
                    },
                    modifier = Modifier.size(34.dp)
                ) {
                    Icon(
                        imageVector = Icons.Outlined.ContentCopy,
                        contentDescription = "Copy all",
                        tint = colors.onSurface,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
        }

        val hMod = if (wrap) Modifier else Modifier.horizontalScroll(rememberScrollState())
        SelectionContainer {
            LazyColumn(
                modifier = Modifier.fillMaxSize().then(hMod).padding(horizontal = 12.dp, vertical = 10.dp)
            ) {
                itemsIndexed(loaded) { idx, line ->
                    Row(modifier = Modifier.padding(vertical = 1.dp)) {
                        Text(
                            text = "${idx + 1}".padStart(4, ' '),
                            color = ext.subtleValueText.copy(alpha = 0.6f),
                            fontFamily = FontFamily.Monospace,
                            fontSize = 11.5.sp,
                            modifier = Modifier.padding(end = 10.dp)
                        )
                        Text(
                            text = line,
                            color = colors.onSurface,
                            fontFamily = FontFamily.Monospace,
                            fontSize = 12.sp,
                            lineHeight = 18.sp
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun HtmlWebViewer(file: File) {
    val htmlContent = remember(file.absolutePath) {
        try { file.readText(Charsets.UTF_8) } catch (_: Exception) { "<html><body>Unable to read HTML file.</body></html>" }
    }
    AndroidView(
        factory = { ctx ->
            WebView(ctx).apply {
                settings.apply {
                    javaScriptEnabled = false
                    allowFileAccess = false
                    allowContentAccess = false
                    cacheMode = WebSettings.LOAD_NO_CACHE
                    builtInZoomControls = true
                    displayZoomControls = false
                }
                loadDataWithBaseURL(null, htmlContent, "text/html", "UTF-8", null)
            }
        },
        modifier = Modifier.fillMaxSize()
    )
}

@Composable
private fun ImageZoomViewer(file: File) {
    val bmp = remember(file.absolutePath) {
        BitmapFactory.decodeFile(file.absolutePath)
    }
    var scale by remember { mutableFloatStateOf(1f) }
    var offset by remember { mutableStateOf(Offset.Zero) }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xFF07080B))
            .pointerInput(Unit) {
                detectTransformGestures { _, pan, zoom, _ ->
                    val next = (scale * zoom).coerceIn(1f, 5f)
                    scale = next
                    offset = if (next > 1.02f) offset + pan else Offset.Zero
                }
            },
        contentAlignment = Alignment.Center
    ) {
        if (bmp != null) {
            Image(
                bitmap = bmp.asImageBitmap(),
                contentDescription = file.name,
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        scaleX = scale
                        scaleY = scale
                        translationX = offset.x
                        translationY = offset.y
                    },
                contentScale = ContentScale.Fit
            )
        } else {
            Text("Unable to display image", color = Color(0xFF94A3B8))
        }
    }
}

@Composable
private fun ZipArchiveViewer(file: File) {
    val colors = MaterialTheme.colorScheme
    val ext = LocalExtendedColors.current
    var entries by remember { mutableStateOf<List<ZipEntryInfo>?>(null) }

    LaunchedEffect(file.absolutePath) {
        withContext(Dispatchers.IO) {
            entries = try { OfficeParsers.parseZipEntries(file) } catch (_: Exception) { emptyList() }
        }
    }

    val list = entries
    if (list == null) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            CircularProgressIndicator(color = BrandVolt, strokeWidth = 2.5.dp)
        }
        return
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(14.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        item {
            Text(
                text = "${list.size} items in archive",
                color = ext.subtleValueText,
                fontSize = 12.sp,
                modifier = Modifier.padding(bottom = 4.dp)
            )
        }
        items(list) { entry ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(colors.surface)
                    .border(1.dp, ext.cardBorder, RoundedCornerShape(12.dp))
                    .padding(horizontal = 14.dp, vertical = 11.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    imageVector = if (entry.isDirectory) Icons.Outlined.FolderZip else Icons.Outlined.Description,
                    contentDescription = null,
                    tint = if (entry.isDirectory) BrandVolt else ext.rowIconTint,
                    modifier = Modifier.size(20.dp)
                )
                Spacer(Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = entry.name,
                        color = colors.onSurface,
                        fontSize = 13.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (!entry.isDirectory) {
                        Text(
                            text = formatBytes(entry.sizeBytes),
                            color = ext.subtleValueText,
                            fontSize = 11.sp
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun GenericFileInspector(
    doc: DocItem,
    file: File,
    onOpenExternal: () -> Unit
) {
    val colors = MaterialTheme.colorScheme
    val ext = LocalExtendedColors.current
    var shaPrefix by remember { mutableStateOf("Calculating...") }
    var textPreview by remember { mutableStateOf("") }

    LaunchedEffect(file.absolutePath) {
        withContext(Dispatchers.IO) {
            try {
                val bytes = file.inputStream().use { ins ->
                    val buf = ByteArray(1024)
                    val n = ins.read(buf)
                    if (n > 0) buf.copyOf(n) else ByteArray(0)
                }
                val digest = MessageDigest.getInstance("SHA-256").digest(bytes)
                shaPrefix = digest.take(8).joinToString("") { "%02x".format(it) }
                textPreview = String(bytes, Charsets.UTF_8)
                    .map { ch -> if (ch.code in 32..126 || ch == '\n') ch else '.' }
                    .joinToString("")
            } catch (_: Exception) {
                shaPrefix = "Unavailable"
            }
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(16.dp))
                .background(colors.surface)
                .border(1.dp, ext.cardBorder, RoundedCornerShape(16.dp))
                .padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text("File Inspector", color = BrandVolt, fontSize = 12.sp, fontWeight = FontWeight.Bold)
            InfoRow("Name", doc.name)
            InfoRow("Extension", doc.extension.uppercase(Locale.US).ifBlank { "Unknown" })
            InfoRow("MIME Type", doc.mimeType)
            InfoRow("Size", formatBytes(file.length()))
            InfoRow(
                "Modified",
                SimpleDateFormat("MMM d, yyyy • h:mm a", Locale.US).format(Date(file.lastModified()))
            )
            InfoRow("SHA-256 (head)", shaPrefix)
        }

        if (textPreview.isNotBlank()) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(colors.surface)
                    .border(1.dp, ext.cardBorder, RoundedCornerShape(16.dp))
                    .padding(16.dp)
            ) {
                Text("Raw Preview", color = ext.subtleValueText, fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.height(8.dp))
                Text(
                    text = textPreview.take(800),
                    color = colors.onSurface,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 11.sp,
                    lineHeight = 16.sp
                )
            }
        }

        Button(
            onClick = onOpenExternal,
            shape = RoundedCornerShape(14.dp),
            colors = ButtonDefaults.buttonColors(
                containerColor = BrandVolt,
                contentColor = BrandVoltDarkText
            ),
            modifier = Modifier.fillMaxWidth().height(48.dp)
        ) {
            Text("Open with another app", fontWeight = FontWeight.SemiBold)
        }
    }
}

@Composable
private fun InfoRow(label: String, value: String) {
    val colors = MaterialTheme.colorScheme
    val ext = LocalExtendedColors.current
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(label, color = ext.subtleValueText, fontSize = 12.5.sp)
        Spacer(Modifier.width(12.dp))
        Text(
            text = value,
            color = colors.onSurface,
            fontSize = 12.5.sp,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

fun openExternally(context: Context, doc: DocItem, cachedFile: File?) {
    try {
        val uri = if (cachedFile != null && cachedFile.exists()) {
            FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", cachedFile)
        } else {
            Uri.parse(doc.uriString)
        }
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, doc.mimeType.ifBlank { "*/*" })
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(Intent.createChooser(intent, "Open ${doc.name}"))
    } catch (_: Exception) {
        Toast.makeText(context, "No compatible app found to open this file.", Toast.LENGTH_SHORT).show()
    }
}
