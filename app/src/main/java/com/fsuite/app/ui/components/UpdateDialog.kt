package com.fsuite.app.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.SystemUpdate
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.fsuite.app.ui.theme.BrandVolt
import com.fsuite.app.ui.theme.BrandVoltDarkText
import com.fsuite.app.ui.theme.LocalExtendedColors
import com.fsuite.app.update.AppUpdater
import com.fsuite.app.update.UpdateInfo
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import java.io.File

private val DialogSurface = Color(0xFF101319)
private val DialogCardSurface = Color(0xFF171B24)
private val DialogBorder = Color(0x1FFFFFFF)
private val DialogTextPrimary = Color(0xFFF1F5F9)
private val DialogTextSecondary = Color(0xFF94A3B8)
private val ProgressTrackColor = Color(0xFF232936)
private val ErrorTint = Color(0xFFF87171)

private enum class DownloadPhase {
    IDLE, DOWNLOADING, READY_TO_INSTALL, FAILED
}

@Composable
fun UpdateDialog(
    updateInfo: UpdateInfo,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val colors = MaterialTheme.colorScheme
    val ext = LocalExtendedColors.current

    var phase by remember { mutableStateOf(DownloadPhase.IDLE) }
    var progressPercent by remember { mutableIntStateOf(0) }
    var downloadedBytes by remember { mutableLongStateOf(0L) }
    var totalBytes by remember { mutableLongStateOf(updateInfo.sizeBytes) }
    var downloadedFile by remember { mutableStateOf<File?>(null) }
    var downloadJob by remember { mutableStateOf<Job?>(null) }

    val formattedSize = remember(updateInfo.sizeBytes) {
        AppUpdater.formatFileSize(updateInfo.sizeBytes)
    }

    DisposableEffect(Unit) {
        onDispose { downloadJob?.cancel() }
    }

    fun startDownload() {
        phase = DownloadPhase.DOWNLOADING
        progressPercent = 0
        downloadedBytes = 0L
        totalBytes = updateInfo.sizeBytes
        downloadJob?.cancel()
        downloadJob = scope.launch {
            val file = AppUpdater.downloadApk(context, updateInfo) { pct, done, total ->
                progressPercent = pct
                downloadedBytes = done
                if (total > 0L) totalBytes = total
            }
            if (file != null) {
                downloadedFile = file
                phase = DownloadPhase.READY_TO_INSTALL
                AppUpdater.installApk(context, file)
            } else {
                phase = DownloadPhase.FAILED
            }
        }
    }

    Dialog(
        onDismissRequest = { if (phase != DownloadPhase.DOWNLOADING) onDismiss() },
        properties = DialogProperties(
            dismissOnBackPress = phase != DownloadPhase.DOWNLOADING,
            dismissOnClickOutside = phase != DownloadPhase.DOWNLOADING
        )
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(22.dp))
                .background(colors.surface)
                .border(1.dp, ext.cardBorder, RoundedCornerShape(22.dp))
                .padding(22.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                Box(
                    modifier = Modifier
                        .size(44.dp)
                        .clip(CircleShape)
                        .background(if (ext.isDark) BrandVolt.copy(alpha = 0.14f) else Color(0xFF0F172A)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Outlined.SystemUpdate,
                        contentDescription = null,
                        tint = BrandVolt,
                        modifier = Modifier.size(22.dp)
                    )
                }
                Spacer(Modifier.width(14.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text("Update available", color = colors.onSurface, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
                    Spacer(Modifier.height(2.dp))
                    Text(
                        "F-Suite v${updateInfo.versionName}  •  $formattedSize",
                        color = ext.accentInteractive,
                        fontSize = 12.5.sp,
                        fontWeight = FontWeight.Medium
                    )
                }
            }

            if (updateInfo.releaseNotes.isNotBlank()) {
                Spacer(Modifier.height(14.dp))
                Text("What's new", color = ext.subtleValueText, fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.height(6.dp))
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 140.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(colors.surfaceVariant)
                        .padding(horizontal = 14.dp, vertical = 10.dp)
                        .verticalScroll(rememberScrollState())
                ) {
                    Text(updateInfo.releaseNotes, color = colors.onSurface.copy(alpha = 0.92f), fontSize = 13.sp, lineHeight = 19.sp)
                }
            }

            if (phase == DownloadPhase.DOWNLOADING) {
                Spacer(Modifier.height(16.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = if (totalBytes > 0L) {
                            "${AppUpdater.formatFileSize(downloadedBytes)} / ${AppUpdater.formatFileSize(totalBytes)}"
                        } else "Downloading update...",
                        color = DialogTextSecondary,
                        fontSize = 12.sp
                    )
                    Text("$progressPercent%", color = BrandVolt, fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold)
                }
                Spacer(Modifier.height(8.dp))
                LinearProgressIndicator(
                    progress = { (progressPercent / 100f).coerceIn(0f, 1f) },
                    modifier = Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(999.dp)),
                    color = BrandVolt,
                    trackColor = ProgressTrackColor,
                    strokeCap = StrokeCap.Round
                )
            } else if (phase == DownloadPhase.FAILED) {
                Spacer(Modifier.height(12.dp))
                Text("Download failed. Check your connection and retry.", color = ErrorTint, fontSize = 12.5.sp)
            }

            Spacer(Modifier.height(20.dp))

            Button(
                onClick = {
                    when (phase) {
                        DownloadPhase.IDLE, DownloadPhase.FAILED -> startDownload()
                        DownloadPhase.READY_TO_INSTALL -> {
                            val f = downloadedFile
                            if (f != null && f.exists()) AppUpdater.installApk(context, f) else startDownload()
                        }
                        DownloadPhase.DOWNLOADING -> Unit
                    }
                },
                enabled = phase != DownloadPhase.DOWNLOADING,
                shape = RoundedCornerShape(14.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = BrandVolt,
                    contentColor = BrandVoltDarkText,
                    disabledContainerColor = BrandVolt.copy(alpha = 0.45f),
                    disabledContentColor = BrandVoltDarkText
                ),
                modifier = Modifier.fillMaxWidth().height(48.dp)
            ) {
                val label = when (phase) {
                    DownloadPhase.IDLE -> "Update Now"
                    DownloadPhase.DOWNLOADING -> "Downloading $progressPercent%..."
                    DownloadPhase.READY_TO_INSTALL -> "Install Update"
                    DownloadPhase.FAILED -> "Retry Update"
                }
                Icon(Icons.Outlined.Download, null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text(label, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
            }

            Spacer(Modifier.height(4.dp))
            TextButton(
                onClick = {
                    if (phase == DownloadPhase.DOWNLOADING) downloadJob?.cancel()
                    onDismiss()
                },
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = if (phase == DownloadPhase.DOWNLOADING) "Cancel" else "Later",
                    color = DialogTextSecondary,
                    fontSize = 13.sp
                )
            }
        }
    }
}
