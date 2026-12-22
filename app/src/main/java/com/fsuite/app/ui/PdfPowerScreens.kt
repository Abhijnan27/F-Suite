package com.fsuite.app.ui

import android.graphics.Bitmap
import android.graphics.Canvas as AndroidCanvas
import android.graphics.Color as AndroidColor
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.LockOpen
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.fsuite.app.scanner.PdfPageTools
import com.fsuite.app.scanner.WatermarkOptions
import com.fsuite.app.scanner.WatermarkStyle
import com.fsuite.app.ui.theme.BrandVolt
import com.fsuite.app.ui.theme.BrandVoltDarkText
import com.fsuite.app.ui.theme.LocalExtendedColors
import com.fsuite.app.ui.theme.PdfAccent
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

@Composable
fun DeletePdfPagesScreen(
    file: File,
    docName: String,
    isBusy: Boolean,
    onSaveKeptPages: (keepIndices: List<Int>, outputName: String) -> Unit,
    onBack: () -> Unit
) {
    val colors = MaterialTheme.colorScheme
    val ext = LocalExtendedColors.current
    val density = LocalDensity.current

    var pageCount by remember { mutableIntStateOf(0) }
    val selectedForDelete = remember { mutableStateMapOf<Int, Boolean>() }
    val thumbCache = remember { mutableStateMapOf<Int, Bitmap>() }
    var pfd by remember { mutableStateOf<ParcelFileDescriptor?>(null) }
    var renderer by remember { mutableStateOf<PdfRenderer?>(null) }

    DisposableEffect(file.absolutePath) {
        try {
            val fd = ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
            val r = PdfRenderer(fd)
            pfd = fd
            renderer = r
            pageCount = r.pageCount
        } catch (_: Exception) {
        }
        onDispose {
            try { renderer?.close() } catch (_: Exception) {}
            try { pfd?.close() } catch (_: Exception) {}
            thumbCache.values.forEach { if (!it.isRecycled) it.recycle() }
            thumbCache.clear()
        }
    }

    val deleteCount = selectedForDelete.values.count { it }
    val remainCount = (pageCount - deleteCount).coerceAtLeast(0)
    val canSave = pageCount > 0 && deleteCount > 0 && remainCount >= 1 && !isBusy

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.background)
            .imePadding()
    ) {
        // Header
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(colors.background)
                .statusBarsPadding()
                .padding(horizontal = 6.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onBack, modifier = Modifier.size(40.dp)) {
                Icon(Icons.AutoMirrored.Outlined.ArrowBack, "Back", tint = colors.onBackground)
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Delete PDF Pages",
                    color = colors.onBackground,
                    fontSize = with(density) { 16.5.dp.toSp() },
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1
                )
                Text(
                    text = docName,
                    color = ext.subtleValueText,
                    fontSize = with(density) { 11.dp.toSp() },
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            if (deleteCount > 0) {
                TextButton(onClick = { selectedForDelete.clear() }) {
                    Text("Clear", color = colors.onSurface, fontSize = with(density) { 12.5.dp.toSp() })
                }
            }
        }
        HorizontalDivider(color = ext.dividerColor)

        if (pageCount <= 0) {
            Box(modifier = Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                Text("Could not load pages", color = ext.subtleValueText, fontSize = with(density) { 13.dp.toSp() })
            }
        } else {
            LazyVerticalGrid(
                columns = GridCells.Fixed(3),
                modifier = Modifier.weight(1f).fillMaxWidth(),
                contentPadding = PaddingValues(12.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                items((0 until pageCount).toList(), key = { it }) { idx ->
                    val marked = selectedForDelete[idx] == true
                    LaunchedEffect(renderer, idx) {
                        val r = renderer ?: return@LaunchedEffect
                        if (thumbCache.containsKey(idx)) return@LaunchedEffect
                        val bmp = withContext(Dispatchers.IO) {
                            try {
                                synchronized(r) {
                                    r.openPage(idx).use { p ->
                                        val w = 260
                                        val h = (w * (p.height.toFloat() / p.width.coerceAtLeast(1))).toInt().coerceIn(160, 460)
                                        Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).also { b ->
                                            b.eraseColor(AndroidColor.WHITE)
                                            p.render(b, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                                        }
                                    }
                                }
                            } catch (_: Exception) { null }
                        }
                        if (bmp != null) thumbCache[idx] = bmp
                    }

                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .aspectRatio(0.74f)
                            .clip(RoundedCornerShape(10.dp))
                            .background(Color.White)
                            .border(
                                width = if (marked) 2.5.dp else 1.dp,
                                color = if (marked) PdfAccent else ext.cardBorder,
                                shape = RoundedCornerShape(10.dp)
                            )
                            .clickable { selectedForDelete[idx] = !marked }
                    ) {
                        val bmp = thumbCache[idx]
                        if (bmp != null && !bmp.isRecycled) {
                            Image(
                                bitmap = bmp.asImageBitmap(),
                                contentDescription = "Page ${idx + 1}",
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.fillMaxSize()
                            )
                        }
                        if (marked) {
                            Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .background(PdfAccent.copy(alpha = 0.24f)),
                                contentAlignment = Alignment.Center
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(32.dp)
                                        .clip(CircleShape)
                                        .background(PdfAccent),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(Icons.Outlined.DeleteOutline, null, tint = Color.White, modifier = Modifier.size(18.dp))
                                }
                            }
                        }
                        Box(
                            modifier = Modifier
                                .align(Alignment.BottomCenter)
                                .padding(bottom = 6.dp)
                                .clip(RoundedCornerShape(6.dp))
                                .background(if (marked) PdfAccent else Color.Black.copy(alpha = 0.65f))
                                .padding(horizontal = 7.dp, vertical = 2.dp)
                        ) {
                            Text(
                                text = "${idx + 1}",
                                color = Color.White,
                                fontSize = with(density) { 10.5.dp.toSp() },
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }
                }
            }
        }

        // Sticky bottom action bar
        HorizontalDivider(color = ext.dividerColor)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(colors.surface)
                .navigationBarsPadding()
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column {
                Text(
                    text = if (deleteCount == 0) "Tap pages to remove"
                    else "$deleteCount selected  •  $remainCount left",
                    color = if (deleteCount > 0 && remainCount == 0) PdfAccent else colors.onSurface,
                    fontSize = with(density) { 12.5.dp.toSp() },
                    fontWeight = FontWeight.SemiBold
                )
            }
            Button(
                onClick = {
                    val keep = (0 until pageCount).filter { selectedForDelete[it] != true }
                    val outName = "${docName.substringBeforeLast('.')}_trimmed"
                    onSaveKeptPages(keep, outName)
                },
                enabled = canSave,
                shape = RoundedCornerShape(12.dp),
                colors = ButtonDefaults.buttonColors(containerColor = BrandVolt, contentColor = BrandVoltDarkText)
            ) {
                Text("Save PDF", fontWeight = FontWeight.Bold, fontSize = with(density) { 13.dp.toSp() })
            }
        }
    }
}

private val WatermarkPresets = listOf("CONFIDENTIAL", "DRAFT", "COPY", "ORIGINAL", "DO NOT COPY")
private val WatermarkSwatches = listOf(
    Color(0xFF475569),
    Color(0xFFDC2626),
    Color(0xFF1D4ED8),
    Color(0xFF0F172A),
    Color(0xFF15803D)
)

@Composable
fun WatermarkPdfScreen(
    file: File,
    docName: String,
    isBusy: Boolean,
    onApply: (options: WatermarkOptions, outputName: String) -> Unit,
    onBack: () -> Unit
) {
    val colors = MaterialTheme.colorScheme
    val ext = LocalExtendedColors.current
    val density = LocalDensity.current

    var text by remember { mutableStateOf("CONFIDENTIAL") }
    var style by remember { mutableStateOf(WatermarkStyle.DIAGONAL) }
    var opacity by remember { mutableFloatStateOf(0.28f) }
    var sizeScale by remember { mutableFloatStateOf(1.0f) }
    var swatchIdx by remember { mutableIntStateOf(0) }

    var basePageBmp by remember { mutableStateOf<Bitmap?>(null) }
    var previewBmp by remember { mutableStateOf<Bitmap?>(null) }

    LaunchedEffect(file.absolutePath) {
        basePageBmp = withContext(Dispatchers.IO) {
            try {
                ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY).use { pfd ->
                    PdfRenderer(pfd).use { r ->
                        if (r.pageCount <= 0) return@withContext null
                        r.openPage(0).use { p ->
                            val w = 720
                            val h = (w * (p.height.toFloat() / p.width.coerceAtLeast(1))).toInt().coerceIn(400, 1100)
                            Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).also { b ->
                                b.eraseColor(AndroidColor.WHITE)
                                p.render(b, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                            }
                        }
                    }
                }
            } catch (_: Exception) { null }
        }
    }

    val currentOptions = WatermarkOptions(
        text = text,
        style = style,
        opacity = opacity,
        sizeScale = sizeScale,
        colorArgb = WatermarkSwatches[swatchIdx].toArgb()
    )

    LaunchedEffect(basePageBmp, currentOptions) {
        val base = basePageBmp ?: return@LaunchedEffect
        if (base.isRecycled) return@LaunchedEffect
        previewBmp = withContext(Dispatchers.Default) {
            val copy = base.copy(Bitmap.Config.ARGB_8888, true)
            PdfPageTools.drawWatermark(AndroidCanvas(copy), copy.width.toFloat(), copy.height.toFloat(), currentOptions)
            copy
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.background)
            .imePadding()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(colors.background)
                .statusBarsPadding()
                .padding(horizontal = 6.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onBack, modifier = Modifier.size(40.dp)) {
                Icon(Icons.AutoMirrored.Outlined.ArrowBack, "Back", tint = colors.onBackground)
            }
            Text(
                text = "Watermark PDF",
                color = colors.onBackground,
                fontSize = with(density) { 16.5.dp.toSp() },
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.weight(1f)
            )
            Button(
                onClick = {
                    val outName = "${docName.substringBeforeLast('.')}_watermarked"
                    onApply(currentOptions, outName)
                },
                enabled = !isBusy && text.isNotBlank(),
                shape = RoundedCornerShape(10.dp),
                colors = ButtonDefaults.buttonColors(containerColor = BrandVolt, contentColor = BrandVoltDarkText),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 6.dp),
                modifier = Modifier.padding(end = 6.dp)
            ) {
                Text("Apply", fontWeight = FontWeight.Bold, fontSize = with(density) { 12.5.dp.toSp() })
            }
        }
        HorizontalDivider(color = ext.dividerColor)

        // Live Page 1 preview
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .background(colors.surfaceVariant)
                .padding(16.dp),
            contentAlignment = Alignment.Center
        ) {
            val bmp = previewBmp ?: basePageBmp
            if (bmp != null && !bmp.isRecycled) {
                Image(
                    bitmap = bmp.asImageBitmap(),
                    contentDescription = "Watermark preview",
                    contentScale = ContentScale.Fit,
                    modifier = Modifier
                        .fillMaxSize()
                        .clip(RoundedCornerShape(8.dp))
                        .border(1.dp, ext.cardBorder, RoundedCornerShape(8.dp))
                )
            }
        }

        val neutralInk = if (ext.isDark) Color(0xFFECEEF2) else Color(0xFF0F172A)

        // Compact controls panel — text field sits right under preview so keyboard never hides it
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(colors.surface)
                .navigationBarsPadding()
                .padding(horizontal = 16.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            OutlinedTextField(
                value = text,
                onValueChange = { text = it.take(36) },
                label = { Text("Watermark text", fontSize = with(density) { 12.dp.toSp() }) },
                singleLine = true,
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = neutralInk,
                    focusedLabelColor = neutralInk,
                    cursorColor = neutralInk,
                    unfocusedBorderColor = ext.cardBorder
                ),
                modifier = Modifier.fillMaxWidth()
            )

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {

            LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                items(WatermarkPresets) { preset ->
                    val selected = text.equals(preset, ignoreCase = true)
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .background(if (selected) Color(0xFF0F172A) else colors.surfaceVariant)
                            .clickable { text = preset }
                            .padding(horizontal = 10.dp, vertical = 6.dp)
                    ) {
                        Text(
                            text = preset,
                            color = if (selected) Color.White else colors.onSurface,
                            fontSize = with(density) { 10.5.dp.toSp() },
                            fontWeight = FontWeight.Medium
                        )
                    }
                }
            }

            LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                items(WatermarkStyle.entries) { st ->
                    val selected = style == st
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .background(if (selected) BrandVolt else colors.surfaceVariant)
                            .clickable { style = st }
                            .padding(horizontal = 11.dp, vertical = 6.dp)
                    ) {
                        Text(
                            text = st.label,
                            color = if (selected) BrandVoltDarkText else colors.onSurface,
                            fontSize = with(density) { 11.5.dp.toSp() },
                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium
                        )
                    }
                }
            }

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text("Color", color = ext.subtleValueText, fontSize = with(density) { 11.5.dp.toSp() })
                WatermarkSwatches.forEachIndexed { idx, sw ->
                    Box(
                        modifier = Modifier
                            .size(26.dp)
                            .clip(CircleShape)
                            .background(sw)
                            .border(
                                width = if (swatchIdx == idx) 2.5.dp else 1.dp,
                                color = if (swatchIdx == idx) BrandVolt else ext.cardBorder,
                                shape = CircleShape
                            )
                            .clickable { swatchIdx = idx },
                        contentAlignment = Alignment.Center
                    ) {
                        if (swatchIdx == idx) {
                            Icon(Icons.Outlined.Check, null, tint = Color.White, modifier = Modifier.size(14.dp))
                        }
                    }
                }
            }

            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = "Opacity ${(opacity * 100).toInt()}%",
                    color = ext.subtleValueText,
                    fontSize = with(density) { 11.dp.toSp() },
                    modifier = Modifier.width(84.dp)
                )
                Slider(
                    value = opacity,
                    onValueChange = { opacity = it },
                    valueRange = 0.08f..0.75f,
                    colors = SliderDefaults.colors(thumbColor = Color(0xFF0F172A), activeTrackColor = BrandVolt),
                    modifier = Modifier.weight(1f).height(28.dp)
                )
            }

            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = "Size ${(sizeScale * 100).toInt()}%",
                    color = ext.subtleValueText,
                    fontSize = with(density) { 11.dp.toSp() },
                    modifier = Modifier.width(84.dp)
                )
                Slider(
                    value = sizeScale,
                    onValueChange = { sizeScale = it },
                    valueRange = 0.55f..1.8f,
                    colors = SliderDefaults.colors(thumbColor = neutralInk, activeTrackColor = neutralInk),
                    modifier = Modifier.weight(1f).height(28.dp)
                )
            }
            }
        }
    }
}

@Composable
fun ProtectPdfDialog(
    docName: String,
    onDismiss: () -> Unit,
    onProtect: (password: String, allowPrinting: Boolean, allowCopying: Boolean) -> Unit
) {
    val colors = MaterialTheme.colorScheme
    val ext = LocalExtendedColors.current
    val density = LocalDensity.current

    var password by remember { mutableStateOf("") }
    var confirm by remember { mutableStateOf("") }
    var showPw by remember { mutableStateOf(false) }
    var allowPrinting by remember { mutableStateOf(true) }
    var allowCopying by remember { mutableStateOf(false) }

    val mismatch = confirm.isNotEmpty() && password != confirm
    val valid = password.length >= 4 && password == confirm

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = colors.surface,
        icon = { Icon(Icons.Outlined.Lock, null, tint = colors.onSurface) },
        title = {
            Text(
                "Protect PDF",
                color = colors.onSurface,
                fontSize = with(density) { 16.dp.toSp() },
                fontWeight = FontWeight.SemiBold
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = docName,
                    color = ext.subtleValueText,
                    fontSize = with(density) { 11.5.dp.toSp() },
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                OutlinedTextField(
                    value = password,
                    onValueChange = { password = it },
                    label = { Text("Password (min 4 chars)") },
                    singleLine = true,
                    visualTransformation = if (showPw) VisualTransformation.None else PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                    trailingIcon = {
                        IconButton(onClick = { showPw = !showPw }) {
                            Icon(if (showPw) Icons.Outlined.VisibilityOff else Icons.Outlined.Visibility, null, tint = ext.subtleValueText)
                        }
                    },
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = if (ext.isDark) Color(0xFFECEEF2) else Color(0xFF0F172A),
                        focusedLabelColor = if (ext.isDark) Color(0xFFECEEF2) else Color(0xFF0F172A),
                        cursorColor = if (ext.isDark) Color(0xFFECEEF2) else Color(0xFF0F172A),
                        unfocusedBorderColor = ext.cardBorder
                    ),
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = confirm,
                    onValueChange = { confirm = it },
                    label = { Text("Confirm password") },
                    isError = mismatch,
                    singleLine = true,
                    visualTransformation = if (showPw) VisualTransformation.None else PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = if (ext.isDark) Color(0xFFECEEF2) else Color(0xFF0F172A),
                        focusedLabelColor = if (ext.isDark) Color(0xFFECEEF2) else Color(0xFF0F172A),
                        cursorColor = if (ext.isDark) Color(0xFFECEEF2) else Color(0xFF0F172A),
                        unfocusedBorderColor = ext.cardBorder
                    ),
                    modifier = Modifier.fillMaxWidth()
                )
                if (mismatch) {
                    Text("Passwords don't match", color = PdfAccent, fontSize = with(density) { 11.dp.toSp() })
                }
                Spacer(Modifier.height(2.dp))
                CompactCheckboxRow(
                    label = "Allow printing",
                    checked = allowPrinting,
                    onToggle = { allowPrinting = !allowPrinting }
                )
                CompactCheckboxRow(
                    label = "Allow copying text",
                    checked = allowCopying,
                    onToggle = { allowCopying = !allowCopying }
                )
            }
        },
        confirmButton = {
            Button(
                onClick = { onProtect(password, allowPrinting, allowCopying) },
                enabled = valid,
                colors = ButtonDefaults.buttonColors(containerColor = BrandVolt, contentColor = BrandVoltDarkText)
            ) { Text("Lock PDF", fontWeight = FontWeight.Bold) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel", color = colors.onSurface, fontWeight = FontWeight.Medium)
            }
        }
    )
}

@Composable
private fun CompactCheckboxRow(
    label: String,
    checked: Boolean,
    onToggle: () -> Unit
) {
    val colors = MaterialTheme.colorScheme
    val ext = LocalExtendedColors.current
    val density = LocalDensity.current
    val boxFill = if (checked) {
        if (ext.isDark) Color(0xFFECEEF2) else Color(0xFF0F172A)
    } else Color.Transparent
    val tickColor = if (ext.isDark) Color(0xFF0A0C10) else Color.White
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .clickable(onClick = onToggle)
            .padding(vertical = 6.dp, horizontal = 2.dp)
    ) {
        Box(
            modifier = Modifier
                .size(20.dp)
                .clip(RoundedCornerShape(5.dp))
                .background(boxFill)
                .border(
                    width = 1.5.dp,
                    color = if (checked) boxFill else ext.subtleValueText,
                    shape = RoundedCornerShape(5.dp)
                ),
            contentAlignment = Alignment.Center
        ) {
            if (checked) {
                Icon(
                    imageVector = Icons.Outlined.Check,
                    contentDescription = null,
                    tint = tickColor,
                    modifier = Modifier.size(14.dp)
                )
            }
        }
        Spacer(Modifier.width(10.dp))
        Text(
            text = label,
            color = colors.onSurface,
            fontSize = with(density) { 13.dp.toSp() },
            fontWeight = FontWeight.Normal
        )
    }
}

@Composable
fun UnlockPdfDialog(
    docName: String,
    errorText: String?,
    onDismiss: () -> Unit,
    onUnlock: (password: String) -> Unit
) {
    val colors = MaterialTheme.colorScheme
    val ext = LocalExtendedColors.current
    val density = LocalDensity.current

    var password by remember { mutableStateOf("") }
    var showPw by remember { mutableStateOf(false) }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = colors.surface,
        icon = { Icon(Icons.Outlined.LockOpen, null, tint = colors.onSurface) },
        title = {
            Text(
                "Unlock PDF",
                color = colors.onSurface,
                fontSize = with(density) { 16.dp.toSp() },
                fontWeight = FontWeight.SemiBold
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = docName,
                    color = ext.subtleValueText,
                    fontSize = with(density) { 11.5.dp.toSp() },
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                OutlinedTextField(
                    value = password,
                    onValueChange = { password = it },
                    label = { Text("Enter PDF password") },
                    isError = errorText != null,
                    singleLine = true,
                    visualTransformation = if (showPw) VisualTransformation.None else PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                    trailingIcon = {
                        IconButton(onClick = { showPw = !showPw }) {
                            Icon(if (showPw) Icons.Outlined.VisibilityOff else Icons.Outlined.Visibility, null, tint = ext.subtleValueText)
                        }
                    },
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = if (ext.isDark) Color(0xFFECEEF2) else Color(0xFF0F172A),
                        focusedLabelColor = if (ext.isDark) Color(0xFFECEEF2) else Color(0xFF0F172A),
                        cursorColor = if (ext.isDark) Color(0xFFECEEF2) else Color(0xFF0F172A),
                        unfocusedBorderColor = ext.cardBorder
                    ),
                    modifier = Modifier.fillMaxWidth()
                )
                if (errorText != null) {
                    Text(errorText, color = PdfAccent, fontSize = with(density) { 11.5.dp.toSp() })
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { onUnlock(password) },
                enabled = password.isNotEmpty(),
                colors = ButtonDefaults.buttonColors(containerColor = BrandVolt, contentColor = BrandVoltDarkText)
            ) { Text("Unlock", fontWeight = FontWeight.Bold) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel", color = colors.onSurface, fontWeight = FontWeight.Medium)
            }
        }
    )
}
