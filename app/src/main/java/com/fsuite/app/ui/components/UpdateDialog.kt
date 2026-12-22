package com.fsuite.app.ui.components

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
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
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.fsuite.app.R
import com.fsuite.app.ui.theme.BrandVolt
import com.fsuite.app.ui.theme.BrandVoltDarkText
import com.fsuite.app.ui.theme.LocalExtendedColors
import com.fsuite.app.update.AppUpdater
import com.fsuite.app.update.UpdateInfo
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import java.io.File

private val ErrorTint = Color(0xFFDC2626)

private enum class DownloadPhase {
    IDLE, CONNECTING, DOWNLOADING, READY_TO_INSTALL, FAILED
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
    var downloadedFile by remember { mutableStateOf<File?>(null) }
    var downloadJob by remember { mutableStateOf<Job?>(null) }

    DisposableEffect(Unit) {
        onDispose { downloadJob?.cancel() }
    }

    fun startDownload() {
        phase = DownloadPhase.CONNECTING
        progressPercent = 0
        downloadedBytes = 0L
        downloadJob?.cancel()
        downloadJob = scope.launch {
            val file = AppUpdater.downloadApk(context, updateInfo) { pct, done, _ ->
                downloadedBytes = done
                progressPercent = pct
                if (done > 0L) {
                    phase = DownloadPhase.DOWNLOADING
                }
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

    val isBusy = phase == DownloadPhase.CONNECTING || phase == DownloadPhase.DOWNLOADING

    Dialog(
        onDismissRequest = { if (!isBusy) onDismiss() },
        properties = DialogProperties(
            dismissOnBackPress = !isBusy,
            dismissOnClickOutside = !isBusy
        )
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(22.dp))
                .background(colors.surface)
                .border(1.dp, ext.cardBorder, RoundedCornerShape(22.dp))
                .padding(22.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            // App logo badge
            Box(
                modifier = Modifier
                    .size(56.dp)
                    .clip(RoundedCornerShape(16.dp))
                    .background(Color(0xFF0D1015)),
                contentAlignment = Alignment.Center
            ) {
                Image(
                    painter = painterResource(id = R.drawable.ic_launcher_foreground),
                    contentDescription = "F-Suite",
                    modifier = Modifier.size(52.dp)
                )
            }

            Spacer(Modifier.height(14.dp))

            Text(
                text = "New update available",
                color = colors.onSurface,
                fontSize = 18.sp,
                fontWeight = FontWeight.SemiBold
            )
            Spacer(Modifier.height(4.dp))
            Text(
                text = "F-Suite v${updateInfo.versionName}",
                color = ext.subtleValueText,
                fontSize = 13.sp,
                fontWeight = FontWeight.Medium
            )

            // Live status + progress bar when connecting/downloading
            if (phase == DownloadPhase.CONNECTING || phase == DownloadPhase.DOWNLOADING) {
                Spacer(Modifier.height(18.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = if (phase == DownloadPhase.CONNECTING) "Connecting..." else "Downloading...",
                        color = colors.onSurface,
                        fontSize = 12.5.sp,
                        fontWeight = FontWeight.Medium
                    )
                    if (phase == DownloadPhase.DOWNLOADING) {
                        Text(
                            text = "$progressPercent%",
                            color = colors.onSurface,
                            fontSize = 12.5.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
                Spacer(Modifier.height(8.dp))
                if (phase == DownloadPhase.CONNECTING) {
                    LinearProgressIndicator(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(6.dp)
                            .clip(RoundedCornerShape(999.dp)),
                        color = BrandVolt,
                        trackColor = colors.surfaceVariant,
                        strokeCap = StrokeCap.Round
                    )
                } else {
                    LinearProgressIndicator(
                        progress = { (progressPercent / 100f).coerceIn(0f, 1f) },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(6.dp)
                            .clip(RoundedCornerShape(999.dp)),
                        color = BrandVolt,
                        trackColor = colors.surfaceVariant,
                        strokeCap = StrokeCap.Round
                    )
                }
            } else if (phase == DownloadPhase.FAILED) {
                Spacer(Modifier.height(12.dp))
                Text(
                    text = "Download failed. Please try again.",
                    color = ErrorTint,
                    fontSize = 12.5.sp
                )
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
                        DownloadPhase.CONNECTING, DownloadPhase.DOWNLOADING -> Unit
                    }
                },
                enabled = !isBusy,
                shape = RoundedCornerShape(14.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = BrandVolt,
                    contentColor = BrandVoltDarkText,
                    disabledContainerColor = BrandVolt.copy(alpha = 0.55f),
                    disabledContentColor = BrandVoltDarkText
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
            ) {
                val label = when (phase) {
                    DownloadPhase.IDLE -> "Update Now"
                    DownloadPhase.CONNECTING -> "Connecting..."
                    DownloadPhase.DOWNLOADING -> "Downloading $progressPercent%..."
                    DownloadPhase.READY_TO_INSTALL -> "Install Update"
                    DownloadPhase.FAILED -> "Retry"
                }
                Text(label, fontSize = 14.5.sp, fontWeight = FontWeight.Bold)
            }

            Spacer(Modifier.height(2.dp))
            TextButton(
                onClick = {
                    if (isBusy) downloadJob?.cancel()
                    onDismiss()
                },
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = if (isBusy) "Cancel" else "Later",
                    color = colors.onSurface,
                    fontSize = 13.5.sp,
                    fontWeight = FontWeight.Medium
                )
            }
        }
    }
}
