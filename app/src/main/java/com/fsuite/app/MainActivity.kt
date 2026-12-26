package com.fsuite.app

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import com.google.mlkit.vision.documentscanner.GmsDocumentScannerOptions
import com.google.mlkit.vision.documentscanner.GmsDocumentScanning
import com.google.mlkit.vision.documentscanner.GmsDocumentScanningResult
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.DocumentScanner
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.GridView
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.ui.text.style.TextOverflow
import com.fsuite.app.model.DocCategory
import com.fsuite.app.model.formatBytes
import com.fsuite.app.scanner.CompressLevel
import com.fsuite.app.scanner.OfficeToPdfConverter
import com.fsuite.app.scanner.PdfPageTools
import com.fsuite.app.scanner.PdfSecurityTools
import com.fsuite.app.scanner.PdfTools
import com.fsuite.app.scanner.UnlockResult
import com.fsuite.app.ui.DeletePdfPagesScreen
import com.fsuite.app.ui.DeviceFilePickerScreen
import com.fsuite.app.ui.GmailSignInGateScreen
import com.fsuite.app.ui.PdfEditorScreen
import com.fsuite.app.ui.PickerFileType
import com.fsuite.app.ui.ProtectPdfDialog
import com.fsuite.app.ui.UnlockPdfDialog
import com.fsuite.app.ui.WatermarkPdfScreen
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import androidx.core.view.WindowCompat
import com.fsuite.app.data.AppThemeMode
import com.fsuite.app.data.AppSettingsRepository
import com.fsuite.app.data.DocumentRepository
import com.fsuite.app.data.DriveBackupResult
import com.fsuite.app.data.GoogleDriveBackup
import com.fsuite.app.data.PdfPageSize
import com.fsuite.app.data.ScanLook
import com.fsuite.app.model.DocItem
import com.fsuite.app.scanner.DocQuad
import com.fsuite.app.scanner.DocumentEdgeDetector
import com.fsuite.app.scanner.DocumentProcessor
import com.fsuite.app.scanner.PdfBuilder
import com.fsuite.app.scanner.ScannedPage
import com.fsuite.app.ui.FilesVaultScreen
import com.fsuite.app.ui.HomeScreen
import com.fsuite.app.ui.ScanReviewScreen
import com.fsuite.app.ui.ScannerScreen
import com.fsuite.app.ui.SettingsScreen
import com.fsuite.app.ui.ToolsScreen
import com.fsuite.app.ui.components.UpdateDialog
import com.fsuite.app.ui.theme.BrandVolt
import com.fsuite.app.ui.theme.BrandVoltDarkText
import com.fsuite.app.ui.theme.FSuiteTheme
import com.fsuite.app.ui.theme.LocalExtendedColors
import com.fsuite.app.update.AppUpdater
import com.fsuite.app.update.UpdateCheckResult
import com.fsuite.app.update.UpdateInfo
import com.fsuite.app.update.UpdateNotifier
import com.fsuite.app.viewer.UniversalFileViewerScreen
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

private enum class MainTab { HOME, TOOLS, FILES, SETTINGS }

private sealed interface ActiveScreen {
    data object Tabs : ActiveScreen
    data object Scanner : ActiveScreen
    data object ScanReview : ActiveScreen
    data class FilePicker(
        val toolTitle: String,
        val fileType: PickerFileType,
        val multiSelect: Boolean = false,
        val minSelection: Int = 2,
        val onSingle: (Uri) -> Unit = {},
        val onMultiple: (List<Uri>) -> Unit = {},
        val onBrowseSystem: () -> Unit
    ) : ActiveScreen
    data class PdfEditor(val doc: DocItem, val file: File, val initialSignMode: Boolean = false) : ActiveScreen
    data class DeletePages(val doc: DocItem, val file: File) : ActiveScreen
    data class WatermarkPdf(val doc: DocItem, val file: File) : ActiveScreen
    data class Viewer(val doc: DocItem) : ActiveScreen
}

class MainActivity : ComponentActivity() {

    private val incomingUri = mutableStateOf<Uri?>(null)
    private val triggerUpdateFromNotification = mutableStateOf(false)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        try {
            com.tom_roush.pdfbox.android.PDFBoxResourceLoader.init(applicationContext)
        } catch (_: Throwable) {
        }
        enableEdgeToEdge()
        handleIntent(intent)

        setContent {
            val context = LocalContext.current
            val scope = rememberCoroutineScope()
            val settingsRepo = remember { AppSettingsRepository(context.applicationContext) }
            val docRepo = remember { DocumentRepository(context.applicationContext) }

            val settings by settingsRepo.settings.collectAsState()
            val documents by docRepo.documents.collectAsState()

            var currentTab by remember { mutableStateOf(MainTab.HOME) }
            var activeScreen by remember { mutableStateOf<ActiveScreen>(ActiveScreen.Tabs) }

            // Multi-page scan session
            val scanPages = remember { mutableStateListOf<ScannedPage>() }
            var retakePageIndex by remember { mutableIntStateOf(-1) }
            // After tapping "Keep scan", stay inside the camera so users can capture multiple pages back-to-back
            var continuousMultiPageMode by remember { mutableStateOf(false) }
            var isSavingPdf by remember { mutableStateOf(false) }
            var saveProgressText by remember { mutableStateOf("") }
            var saveProgressFraction by remember { mutableFloatStateOf(0f) }

            // Viewer state
            var viewerFile by remember { mutableStateOf<File?>(null) }
            var viewerLoading by remember { mutableStateOf(false) }
            var viewerError by remember { mutableStateOf<String?>(null) }

            // PDF Power Tools state
            var showMergeDialog by remember { mutableStateOf(false) }
            val pendingMergeDocs = remember { mutableStateListOf<DocItem>() }
            var compressTargetDoc by remember { mutableStateOf<DocItem?>(null) }
            var showCompressDialog by remember { mutableStateOf(false) }
            var isToolBusy by remember { mutableStateOf(false) }
            var toolProgress by remember { mutableFloatStateOf(0f) }
            var isSavingEdit by remember { mutableStateOf(false) }
            var editProgress by remember { mutableFloatStateOf(0f) }

            // Extra PDF Power Tools state
            var protectTarget by remember { mutableStateOf<Pair<DocItem, File>?>(null) }
            var unlockTarget by remember { mutableStateOf<Pair<DocItem, File>?>(null) }
            var unlockError by remember { mutableStateOf<String?>(null) }
            var busyOverlayText by remember { mutableStateOf<String?>(null) }
            var busyOverlayProgress by remember { mutableFloatStateOf(0f) }

            // OTA Update state
            var availableUpdate by remember { mutableStateOf<UpdateInfo?>(null) }
            var dismissedVersionCode by remember { mutableIntStateOf(-1) }
            var isCheckingUpdate by remember { mutableStateOf(false) }
            var updateStatusMsg by remember { mutableStateOf<String?>(null) }

            fun openDoc(doc: DocItem) {
                activeScreen = ActiveScreen.Viewer(doc)
                viewerFile = null
                viewerError = null
                viewerLoading = true
                scope.launch {
                    val file = docRepo.materializeToCache(Uri.parse(doc.uriString), doc.name)
                    if (file != null && file.exists()) {
                        viewerFile = file
                    } else {
                        viewerError = "Could not access this file. It may have been moved or deleted."
                    }
                    viewerLoading = false
                }
            }

            fun openUri(uri: Uri) {
                scope.launch {
                    val item = docRepo.registerOpenedUri(uri)
                    openDoc(item)
                }
            }

            fun shareDoc(doc: DocItem, cachedFile: File? = null) {
                try {
                    val f = cachedFile ?: docRepo.getFileForDoc(doc)
                    val uri = if (f != null && f.exists()) {
                        FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", f)
                    } else {
                        Uri.parse(doc.uriString)
                    }
                    val shareIntent = Intent(Intent.ACTION_SEND).apply {
                        type = doc.mimeType.ifBlank { "*/*" }
                        putExtra(Intent.EXTRA_STREAM, uri)
                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    }
                    context.startActivity(Intent.createChooser(shareIntent, "Share ${doc.name}"))
                } catch (_: Exception) {
                    Toast.makeText(context, "Unable to share this file.", Toast.LENGTH_SHORT).show()
                }
            }

            val filePickerLauncher = rememberLauncherForActivityResult(
                contract = ActivityResultContracts.OpenDocument()
            ) { uri: Uri? ->
                if (uri != null) openUri(uri)
            }

            // Pending scan file waiting for first-time Google Drive OAuth consent
            var pendingDriveBackupFile by remember { mutableStateOf<File?>(null) }

            val driveConsentLauncher = rememberLauncherForActivityResult(
                contract = ActivityResultContracts.StartActivityForResult()
            ) { result ->
                val fileToUpload = pendingDriveBackupFile
                pendingDriveBackupFile = null
                if (result.resultCode == Activity.RESULT_OK && fileToUpload != null && settings.backupEmail.isNotBlank()) {
                    scope.launch(Dispatchers.IO) {
                        when (val res = GoogleDriveBackup.backupPdfForAccount(context, settings.backupEmail, fileToUpload)) {
                            is DriveBackupResult.Uploaded -> {
                                withContext(Dispatchers.Main) {
                                    Toast.makeText(context, "Backed up to Drive/${GoogleDriveBackup.FOLDER_NAME}", Toast.LENGTH_SHORT).show()
                                }
                            }
                            DriveBackupResult.InsufficientSpace -> {
                                withContext(Dispatchers.Main) {
                                    Toast.makeText(context, "Drive backup skipped: not enough space", Toast.LENGTH_LONG).show()
                                }
                            }
                            else -> Unit
                        }
                    }
                }
            }

            // Photos -> PDF multi-select launcher
            val photosToPdfLauncher = rememberLauncherForActivityResult(
                contract = ActivityResultContracts.GetMultipleContents()
            ) { uris: List<Uri> ->
                if (uris.isEmpty()) return@rememberLauncherForActivityResult
                scope.launch {
                    val pages = withContext(Dispatchers.IO) {
                        uris.mapNotNull { u ->
                            try {
                                val bytes = context.contentResolver.openInputStream(u)?.use { it.readBytes() }
                                    ?: return@mapNotNull null
                                val raw = DocumentProcessor.saveRawCapture(bytes, 0, docRepo.tempScansDir)
                                ScannedPage(rawFile = raw, quad = DocQuad.defaultInset(0f), filter = settings.defaultFilter)
                            } catch (_: Exception) {
                                null
                            }
                        }
                    }
                    if (pages.isNotEmpty()) {
                        scanPages.clear()
                        scanPages.addAll(pages)
                        activeScreen = ActiveScreen.ScanReview
                    }
                }
            }

            fun openPdfEditor(doc: DocItem, signMode: Boolean = false) {
                scope.launch {
                    val f = docRepo.materializeToCache(Uri.parse(doc.uriString), doc.name)
                    if (f != null && f.exists()) {
                        activeScreen = ActiveScreen.PdfEditor(doc, f, initialSignMode = signMode)
                    } else {
                        Toast.makeText(context, "Could not open PDF for editing.", Toast.LENGTH_SHORT).show()
                    }
                }
            }

            fun makeUniqueOutputFile(baseName: String): File {
                val clean = baseName.replace(Regex("[\\\\/:*?\"<>|]"), "_").ifBlank { "F-Suite_PDF" }
                var outFile = File(docRepo.scansDir, "$clean.pdf")
                var n = 1
                while (outFile.exists()) {
                    outFile = File(docRepo.scansDir, "$clean ($n).pdf")
                    n++
                }
                return outFile
            }

            fun nowStamp(): String = SimpleDateFormat("yyyy-MM-dd_hh.mma", Locale.US).format(Date())

            fun runOfficeConvert(uri: Uri, prefix: String, converter: suspend (File, File, (Int, Int) -> Unit) -> File) {
                scope.launch {
                    busyOverlayText = "Converting to PDF..."
                    busyOverlayProgress = 0.05f
                    try {
                        val doc = docRepo.registerOpenedUri(uri)
                        val cached = docRepo.materializeToCache(Uri.parse(doc.uriString), doc.name)
                            ?: error("Could not read file")
                        val outFile = makeUniqueOutputFile("F-Suite_${prefix}_${nowStamp()}")
                        converter(cached, outFile) { cur, total ->
                            busyOverlayProgress = cur.toFloat() / total.coerceAtLeast(1)
                        }
                        val savedDoc = docRepo.registerSavedScan(outFile)
                        Toast.makeText(context, "Saved ${outFile.name}", Toast.LENGTH_SHORT).show()
                        openDoc(savedDoc)
                    } catch (e: Exception) {
                        Toast.makeText(context, "Conversion failed: ${e.message}", Toast.LENGTH_LONG).show()
                    } finally {
                        busyOverlayText = null
                        busyOverlayProgress = 0f
                    }
                }
            }

            // Convert to PDF launchers
            val wordToPdfLauncher = rememberLauncherForActivityResult(
                contract = ActivityResultContracts.OpenDocument()
            ) { uri: Uri? ->
                if (uri != null) runOfficeConvert(uri, "Word") { src, dst, prog ->
                    OfficeToPdfConverter.wordToPdf(src, dst, prog)
                }
            }
            val pptToPdfLauncher = rememberLauncherForActivityResult(
                contract = ActivityResultContracts.OpenDocument()
            ) { uri: Uri? ->
                if (uri != null) runOfficeConvert(uri, "PPT") { src, dst, prog ->
                    OfficeToPdfConverter.pptToPdf(src, dst, prog)
                }
            }
            val excelToPdfLauncher = rememberLauncherForActivityResult(
                contract = ActivityResultContracts.OpenDocument()
            ) { uri: Uri? ->
                if (uri != null) runOfficeConvert(uri, "Excel") { src, dst, prog ->
                    OfficeToPdfConverter.excelToPdf(src, dst, prog)
                }
            }

            // Delete PDF Pages launcher
            val deletePagesPickerLauncher = rememberLauncherForActivityResult(
                contract = ActivityResultContracts.OpenDocument()
            ) { uri: Uri? ->
                if (uri == null) return@rememberLauncherForActivityResult
                scope.launch {
                    val doc = docRepo.registerOpenedUri(uri)
                    val f = docRepo.materializeToCache(Uri.parse(doc.uriString), doc.name)
                    if (f != null && f.exists()) {
                        activeScreen = ActiveScreen.DeletePages(doc, f)
                    } else {
                        Toast.makeText(context, "Could not open PDF.", Toast.LENGTH_SHORT).show()
                    }
                }
            }

            // Sign PDF launcher (opens PdfEditor straight in Signature mode!)
            val signPdfPickerLauncher = rememberLauncherForActivityResult(
                contract = ActivityResultContracts.OpenDocument()
            ) { uri: Uri? ->
                if (uri == null) return@rememberLauncherForActivityResult
                scope.launch {
                    val doc = docRepo.registerOpenedUri(uri)
                    openPdfEditor(doc, signMode = true)
                }
            }

            // Watermark PDF launcher
            val watermarkPickerLauncher = rememberLauncherForActivityResult(
                contract = ActivityResultContracts.OpenDocument()
            ) { uri: Uri? ->
                if (uri == null) return@rememberLauncherForActivityResult
                scope.launch {
                    val doc = docRepo.registerOpenedUri(uri)
                    val f = docRepo.materializeToCache(Uri.parse(doc.uriString), doc.name)
                    if (f != null && f.exists()) {
                        activeScreen = ActiveScreen.WatermarkPdf(doc, f)
                    } else {
                        Toast.makeText(context, "Could not open PDF.", Toast.LENGTH_SHORT).show()
                    }
                }
            }

            // Protect PDF launcher
            val protectPickerLauncher = rememberLauncherForActivityResult(
                contract = ActivityResultContracts.OpenDocument()
            ) { uri: Uri? ->
                if (uri == null) return@rememberLauncherForActivityResult
                scope.launch {
                    val doc = docRepo.registerOpenedUri(uri)
                    val f = docRepo.materializeToCache(Uri.parse(doc.uriString), doc.name)
                    if (f != null && f.exists()) {
                        protectTarget = doc to f
                    } else {
                        Toast.makeText(context, "Could not open PDF.", Toast.LENGTH_SHORT).show()
                    }
                }
            }

            // Unlock PDF launcher
            val unlockPickerLauncher = rememberLauncherForActivityResult(
                contract = ActivityResultContracts.OpenDocument()
            ) { uri: Uri? ->
                if (uri == null) return@rememberLauncherForActivityResult
                scope.launch {
                    val doc = docRepo.registerOpenedUri(uri)
                    val f = docRepo.materializeToCache(Uri.parse(doc.uriString), doc.name)
                    if (f != null && f.exists()) {
                        unlockError = null
                        unlockTarget = doc to f
                    } else {
                        Toast.makeText(context, "Could not open PDF.", Toast.LENGTH_SHORT).show()
                    }
                }
            }

            // System PDF picker for Merge PDF (opens phone storage filtered strictly to PDFs)
            val mergePdfPickerLauncher = rememberLauncherForActivityResult(
                contract = ActivityResultContracts.OpenMultipleDocuments()
            ) { uris: List<Uri> ->
                if (uris.isEmpty()) return@rememberLauncherForActivityResult
                if (uris.size < 2) {
                    Toast.makeText(context, "Select at least 2 PDFs to merge.", Toast.LENGTH_SHORT).show()
                    return@rememberLauncherForActivityResult
                }
                scope.launch {
                    val picked = uris.map { docRepo.registerOpenedUri(it) }
                    pendingMergeDocs.clear()
                    pendingMergeDocs.addAll(picked)
                    showMergeDialog = true
                }
            }

            // System PDF picker for Compress PDF
            val compressPdfPickerLauncher = rememberLauncherForActivityResult(
                contract = ActivityResultContracts.OpenDocument()
            ) { uri: Uri? ->
                if (uri == null) return@rememberLauncherForActivityResult
                scope.launch {
                    val doc = docRepo.registerOpenedUri(uri)
                    compressTargetDoc = doc
                    showCompressDialog = true
                }
            }

            // System PDF picker for Edit PDF
            val editPdfPickerLauncher = rememberLauncherForActivityResult(
                contract = ActivityResultContracts.OpenDocument()
            ) { uri: Uri? ->
                if (uri == null) return@rememberLauncherForActivityResult
                scope.launch {
                    val doc = docRepo.registerOpenedUri(uri)
                    openPdfEditor(doc)
                }
            }

            val cameraPermissionLauncher = rememberLauncherForActivityResult(
                contract = ActivityResultContracts.RequestPermission()
            ) { granted ->
                if (granted) {
                    activeScreen = ActiveScreen.Scanner
                } else {
                    Toast.makeText(context, "Camera permission is required to scan documents.", Toast.LENGTH_LONG).show()
                }
            }

            val mlKitScannerLauncher = rememberLauncherForActivityResult(
                contract = ActivityResultContracts.StartIntentSenderForResult()
            ) { result ->
                if (result.resultCode == Activity.RESULT_OK) {
                    val scanResult = GmsDocumentScanningResult.fromActivityResultIntent(result.data)
                    val capturedPages = scanResult?.pages.orEmpty()
                    if (capturedPages.isNotEmpty()) {
                        scope.launch {
                            try {
                                val added = withContext(Dispatchers.IO) {
                                    capturedPages.mapNotNull { mlPage ->
                                        try {
                                            val bytes = context.contentResolver.openInputStream(mlPage.imageUri)?.use { it.readBytes() }
                                                ?: return@mapNotNull null
                                            val rawFile = DocumentProcessor.saveRawCapture(bytes, 0, docRepo.tempScansDir)
                                            ScannedPage(
                                                rawFile = rawFile,
                                                quad = DocQuad.defaultInset(0f),
                                                filter = settings.defaultFilter
                                            )
                                        } catch (_: Exception) {
                                            null
                                        }
                                    }
                                }
                                if (added.isNotEmpty()) {
                                    scanPages.addAll(added)
                                    activeScreen = ActiveScreen.ScanReview
                                }
                            } catch (e: Exception) {
                                Toast.makeText(context, "Could not load scan: ${e.message}", Toast.LENGTH_LONG).show()
                            }
                        }
                    }
                }
            }

            fun startCameraXFallback() {
                val hasPerm = ContextCompat.checkSelfPermission(
                    context, Manifest.permission.CAMERA
                ) == PackageManager.PERMISSION_GRANTED
                if (hasPerm) {
                    activeScreen = ActiveScreen.Scanner
                } else {
                    cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
                }
            }

            fun startScanner() {
                // Fresh scan session: capture 1 page then auto-open edge adjustment review
                continuousMultiPageMode = false
                startCameraXFallback()
            }

            val notifPermissionLauncher = rememberLauncherForActivityResult(
                contract = ActivityResultContracts.RequestPermission()
            ) { }

            // Request notification permission once on Android 13+, schedule check, restore interrupted scan, and prune old caches
            LaunchedEffect(Unit) {
                val restored = withContext(Dispatchers.IO) { docRepo.loadPendingScanSession() }
                if (restored.isNotEmpty() && scanPages.isEmpty()) {
                    scanPages.addAll(restored)
                    activeScreen = ActiveScreen.ScanReview
                } else {
                    docRepo.cleanupOldCaches()
                }
                UpdateNotifier.ensureChannel(context)
                UpdateNotifier.schedulePeriodicCheck(context)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                    ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
                ) {
                    notifPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                }
            }

            // Load vault & check for updates on launch AND whenever returning to foreground
            val lifecycleOwner = LocalLifecycleOwner.current
            DisposableEffect(lifecycleOwner) {
                val observer = LifecycleEventObserver { _, event ->
                    if (event == Lifecycle.Event.ON_RESUME) {
                        scope.launch {
                            docRepo.refresh()
                            val update = AppUpdater.checkForUpdate(BuildConfig.VERSION_CODE)
                            if (update != null) {
                                UpdateNotifier.showUpdateNotification(context, update)
                                if (update.versionCode != dismissedVersionCode || triggerUpdateFromNotification.value) {
                                    triggerUpdateFromNotification.value = false
                                    availableUpdate = update
                                }
                            }
                        }
                    }
                }
                lifecycleOwner.lifecycle.addObserver(observer)
                onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
            }

            // Clear notification if user opens update dialog from notification tap
            val fromNotif = triggerUpdateFromNotification.value
            LaunchedEffect(fromNotif) {
                if (fromNotif) {
                    UpdateNotifier.cancel(context)
                    dismissedVersionCode = -1
                    val update = AppUpdater.checkForUpdate(BuildConfig.VERSION_CODE)
                    if (update != null) {
                        availableUpdate = update
                    }
                    triggerUpdateFromNotification.value = false
                }
            }

            // Handle external ACTION_VIEW file opens
            val extUri = incomingUri.value
            LaunchedEffect(extUri) {
                if (extUri != null) {
                    incomingUri.value = null
                    openUri(extUri)
                }
            }

            // Clean back navigation (ScanReview handles its own Continue/Discard BackHandler)
            BackHandler(enabled = activeScreen != ActiveScreen.Tabs && activeScreen != ActiveScreen.ScanReview) {
                activeScreen = when (activeScreen) {
                    ActiveScreen.ScanReview -> ActiveScreen.ScanReview
                    ActiveScreen.Scanner -> if (scanPages.isNotEmpty()) ActiveScreen.ScanReview else ActiveScreen.Tabs
                    is ActiveScreen.FilePicker -> ActiveScreen.Tabs
                    is ActiveScreen.PdfEditor -> ActiveScreen.Tabs
                    is ActiveScreen.DeletePages -> ActiveScreen.Tabs
                    is ActiveScreen.WatermarkPdf -> ActiveScreen.Tabs
                    is ActiveScreen.Viewer -> ActiveScreen.Tabs
                    ActiveScreen.Tabs -> ActiveScreen.Tabs
                }
            }
            BackHandler(enabled = activeScreen == ActiveScreen.Tabs && currentTab != MainTab.HOME) {
                currentTab = MainTab.HOME
            }

            val isDark = settings.themeMode == AppThemeMode.DARK
            val view = LocalView.current
            SideEffect {
                val controller = WindowCompat.getInsetsController(window, view)
                controller.isAppearanceLightStatusBars = !isDark && activeScreen != ActiveScreen.Scanner
                controller.isAppearanceLightNavigationBars = !isDark && activeScreen != ActiveScreen.Scanner
            }

            FSuiteTheme(darkTheme = isDark) {
                Box(modifier = Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
                    when (val screen = activeScreen) {
                        ActiveScreen.Tabs -> {
                            Box(modifier = Modifier.fillMaxSize()) {
                                Box(modifier = Modifier.fillMaxSize()) {
                                    when (currentTab) {
                                        MainTab.HOME -> HomeScreen(
                                            documents = documents,
                                            onStartScan = { startScanner() },
                                            onPhotosToPdf = { photosToPdfLauncher.launch("image/*") },
                                            onMergePdfs = {
                                                activeScreen = ActiveScreen.FilePicker(
                                                    toolTitle = "Merge PDF",
                                                    fileType = PickerFileType.PDF,
                                                    multiSelect = true,
                                                    minSelection = 2,
                                                    onMultiple = { uris ->
                                                        scope.launch {
                                                            val picked = uris.map { docRepo.registerOpenedUri(it) }
                                                            pendingMergeDocs.clear()
                                                            pendingMergeDocs.addAll(picked)
                                                            activeScreen = ActiveScreen.Tabs
                                                            showMergeDialog = true
                                                        }
                                                    },
                                                    onBrowseSystem = {
                                                        activeScreen = ActiveScreen.Tabs
                                                        mergePdfPickerLauncher.launch(arrayOf("application/pdf"))
                                                    }
                                                )
                                            },
                                            onCompressPdf = { target ->
                                                if (target != null) {
                                                    compressTargetDoc = target
                                                    showCompressDialog = true
                                                } else {
                                                    activeScreen = ActiveScreen.FilePicker(
                                                        toolTitle = "Compress PDF",
                                                        fileType = PickerFileType.PDF,
                                                        onSingle = { uri ->
                                                            scope.launch {
                                                                val doc = docRepo.registerOpenedUri(uri)
                                                                activeScreen = ActiveScreen.Tabs
                                                                compressTargetDoc = doc
                                                                showCompressDialog = true
                                                            }
                                                        },
                                                        onBrowseSystem = {
                                                            activeScreen = ActiveScreen.Tabs
                                                            compressPdfPickerLauncher.launch(arrayOf("application/pdf"))
                                                        }
                                                    )
                                                }
                                            },
                                            onEditPdf = { target ->
                                                if (target != null) {
                                                    openPdfEditor(target)
                                                } else {
                                                    activeScreen = ActiveScreen.FilePicker(
                                                        toolTitle = "Edit PDF",
                                                        fileType = PickerFileType.PDF,
                                                        onSingle = { uri ->
                                                            scope.launch {
                                                                val doc = docRepo.registerOpenedUri(uri)
                                                                openPdfEditor(doc)
                                                            }
                                                        },
                                                        onBrowseSystem = {
                                                            activeScreen = ActiveScreen.Tabs
                                                            editPdfPickerLauncher.launch(arrayOf("application/pdf"))
                                                        }
                                                    )
                                                }
                                            },
                                            onWordToPdf = {
                                                activeScreen = ActiveScreen.FilePicker(
                                                    toolTitle = "Word to PDF",
                                                    fileType = PickerFileType.WORD,
                                                    onSingle = { uri ->
                                                        activeScreen = ActiveScreen.Tabs
                                                        runOfficeConvert(uri, "Word") { src, dst, prog ->
                                                            OfficeToPdfConverter.wordToPdf(src, dst, prog)
                                                        }
                                                    },
                                                    onBrowseSystem = {
                                                        activeScreen = ActiveScreen.Tabs
                                                        wordToPdfLauncher.launch(PickerFileType.WORD.mimeTypes)
                                                    }
                                                )
                                            },
                                            onPptToPdf = {
                                                activeScreen = ActiveScreen.FilePicker(
                                                    toolTitle = "PPT to PDF",
                                                    fileType = PickerFileType.PPT,
                                                    onSingle = { uri ->
                                                        activeScreen = ActiveScreen.Tabs
                                                        runOfficeConvert(uri, "PPT") { src, dst, prog ->
                                                            OfficeToPdfConverter.pptToPdf(src, dst, prog)
                                                        }
                                                    },
                                                    onBrowseSystem = {
                                                        activeScreen = ActiveScreen.Tabs
                                                        pptToPdfLauncher.launch(PickerFileType.PPT.mimeTypes)
                                                    }
                                                )
                                            },
                                            onExcelToPdf = {
                                                activeScreen = ActiveScreen.FilePicker(
                                                    toolTitle = "Excel to PDF",
                                                    fileType = PickerFileType.EXCEL,
                                                    onSingle = { uri ->
                                                        activeScreen = ActiveScreen.Tabs
                                                        runOfficeConvert(uri, "Excel") { src, dst, prog ->
                                                            OfficeToPdfConverter.excelToPdf(src, dst, prog)
                                                        }
                                                    },
                                                    onBrowseSystem = {
                                                        activeScreen = ActiveScreen.Tabs
                                                        excelToPdfLauncher.launch(PickerFileType.EXCEL.mimeTypes)
                                                    }
                                                )
                                            },
                                            onSignPdf = {
                                                activeScreen = ActiveScreen.FilePicker(
                                                    toolTitle = "Sign PDF",
                                                    fileType = PickerFileType.PDF,
                                                    onSingle = { uri ->
                                                        scope.launch {
                                                            val doc = docRepo.registerOpenedUri(uri)
                                                            openPdfEditor(doc, signMode = true)
                                                        }
                                                    },
                                                    onBrowseSystem = {
                                                        activeScreen = ActiveScreen.Tabs
                                                        signPdfPickerLauncher.launch(arrayOf("application/pdf"))
                                                    }
                                                )
                                            },
                                            onOpenAnyFile = { filePickerLauncher.launch(arrayOf("*/*")) },
                                            onOpenDoc = { openDoc(it) },
                                            onShareDoc = { shareDoc(it) },
                                            onRenameDoc = { doc, name ->
                                                scope.launch { docRepo.renameInternalScan(doc, name) }
                                            },
                                            onDeleteDoc = { doc ->
                                                scope.launch { docRepo.deleteDocument(doc) }
                                            },
                                            onSeeAllFiles = { currentTab = MainTab.FILES },
                                            onOpenAccount = { currentTab = MainTab.SETTINGS }
                                        )
                                        MainTab.TOOLS -> ToolsScreen(
                                            onStartScan = { startScanner() },
                                            onPhotosToPdf = { photosToPdfLauncher.launch("image/*") },
                                            onWordToPdf = {
                                                activeScreen = ActiveScreen.FilePicker(
                                                    toolTitle = "Word to PDF",
                                                    fileType = PickerFileType.WORD,
                                                    onSingle = { uri ->
                                                        activeScreen = ActiveScreen.Tabs
                                                        runOfficeConvert(uri, "Word") { src, dst, prog ->
                                                            OfficeToPdfConverter.wordToPdf(src, dst, prog)
                                                        }
                                                    },
                                                    onBrowseSystem = {
                                                        activeScreen = ActiveScreen.Tabs
                                                        wordToPdfLauncher.launch(PickerFileType.WORD.mimeTypes)
                                                    }
                                                )
                                            },
                                            onPptToPdf = {
                                                activeScreen = ActiveScreen.FilePicker(
                                                    toolTitle = "PPT to PDF",
                                                    fileType = PickerFileType.PPT,
                                                    onSingle = { uri ->
                                                        activeScreen = ActiveScreen.Tabs
                                                        runOfficeConvert(uri, "PPT") { src, dst, prog ->
                                                            OfficeToPdfConverter.pptToPdf(src, dst, prog)
                                                        }
                                                    },
                                                    onBrowseSystem = {
                                                        activeScreen = ActiveScreen.Tabs
                                                        pptToPdfLauncher.launch(PickerFileType.PPT.mimeTypes)
                                                    }
                                                )
                                            },
                                            onExcelToPdf = {
                                                activeScreen = ActiveScreen.FilePicker(
                                                    toolTitle = "Excel to PDF",
                                                    fileType = PickerFileType.EXCEL,
                                                    onSingle = { uri ->
                                                        activeScreen = ActiveScreen.Tabs
                                                        runOfficeConvert(uri, "Excel") { src, dst, prog ->
                                                            OfficeToPdfConverter.excelToPdf(src, dst, prog)
                                                        }
                                                    },
                                                    onBrowseSystem = {
                                                        activeScreen = ActiveScreen.Tabs
                                                        excelToPdfLauncher.launch(PickerFileType.EXCEL.mimeTypes)
                                                    }
                                                )
                                            },
                                            onMergePdfs = {
                                                activeScreen = ActiveScreen.FilePicker(
                                                    toolTitle = "Merge PDF",
                                                    fileType = PickerFileType.PDF,
                                                    multiSelect = true,
                                                    minSelection = 2,
                                                    onMultiple = { uris ->
                                                        scope.launch {
                                                            val picked = uris.map { docRepo.registerOpenedUri(it) }
                                                            pendingMergeDocs.clear()
                                                            pendingMergeDocs.addAll(picked)
                                                            activeScreen = ActiveScreen.Tabs
                                                            showMergeDialog = true
                                                        }
                                                    },
                                                    onBrowseSystem = {
                                                        activeScreen = ActiveScreen.Tabs
                                                        mergePdfPickerLauncher.launch(arrayOf("application/pdf"))
                                                    }
                                                )
                                            },
                                            onCompressPdf = {
                                                activeScreen = ActiveScreen.FilePicker(
                                                    toolTitle = "Compress PDF",
                                                    fileType = PickerFileType.PDF,
                                                    onSingle = { uri ->
                                                        scope.launch {
                                                            val doc = docRepo.registerOpenedUri(uri)
                                                            activeScreen = ActiveScreen.Tabs
                                                            compressTargetDoc = doc
                                                            showCompressDialog = true
                                                        }
                                                    },
                                                    onBrowseSystem = {
                                                        activeScreen = ActiveScreen.Tabs
                                                        compressPdfPickerLauncher.launch(arrayOf("application/pdf"))
                                                    }
                                                )
                                            },
                                            onEditPdf = {
                                                activeScreen = ActiveScreen.FilePicker(
                                                    toolTitle = "Edit PDF",
                                                    fileType = PickerFileType.PDF,
                                                    onSingle = { uri ->
                                                        scope.launch {
                                                            val doc = docRepo.registerOpenedUri(uri)
                                                            openPdfEditor(doc)
                                                        }
                                                    },
                                                    onBrowseSystem = {
                                                        activeScreen = ActiveScreen.Tabs
                                                        editPdfPickerLauncher.launch(arrayOf("application/pdf"))
                                                    }
                                                )
                                            },
                                            onDeletePages = {
                                                activeScreen = ActiveScreen.FilePicker(
                                                    toolTitle = "Delete PDF Pages",
                                                    fileType = PickerFileType.PDF,
                                                    onSingle = { uri ->
                                                        scope.launch {
                                                            val doc = docRepo.registerOpenedUri(uri)
                                                            val f = docRepo.materializeToCache(Uri.parse(doc.uriString), doc.name)
                                                            if (f != null && f.exists()) {
                                                                activeScreen = ActiveScreen.DeletePages(doc, f)
                                                            } else {
                                                                Toast.makeText(context, "Could not open PDF.", Toast.LENGTH_SHORT).show()
                                                                activeScreen = ActiveScreen.Tabs
                                                            }
                                                        }
                                                    },
                                                    onBrowseSystem = {
                                                        activeScreen = ActiveScreen.Tabs
                                                        deletePagesPickerLauncher.launch(arrayOf("application/pdf"))
                                                    }
                                                )
                                            },
                                            onSignPdf = {
                                                activeScreen = ActiveScreen.FilePicker(
                                                    toolTitle = "Sign PDF",
                                                    fileType = PickerFileType.PDF,
                                                    onSingle = { uri ->
                                                        scope.launch {
                                                            val doc = docRepo.registerOpenedUri(uri)
                                                            openPdfEditor(doc, signMode = true)
                                                        }
                                                    },
                                                    onBrowseSystem = {
                                                        activeScreen = ActiveScreen.Tabs
                                                        signPdfPickerLauncher.launch(arrayOf("application/pdf"))
                                                    }
                                                )
                                            },
                                            onWatermarkPdf = {
                                                activeScreen = ActiveScreen.FilePicker(
                                                    toolTitle = "Watermark PDF",
                                                    fileType = PickerFileType.PDF,
                                                    onSingle = { uri ->
                                                        scope.launch {
                                                            val doc = docRepo.registerOpenedUri(uri)
                                                            val f = docRepo.materializeToCache(Uri.parse(doc.uriString), doc.name)
                                                            if (f != null && f.exists()) {
                                                                activeScreen = ActiveScreen.WatermarkPdf(doc, f)
                                                            } else {
                                                                Toast.makeText(context, "Could not open PDF.", Toast.LENGTH_SHORT).show()
                                                                activeScreen = ActiveScreen.Tabs
                                                            }
                                                        }
                                                    },
                                                    onBrowseSystem = {
                                                        activeScreen = ActiveScreen.Tabs
                                                        watermarkPickerLauncher.launch(arrayOf("application/pdf"))
                                                    }
                                                )
                                            },
                                            onProtectPdf = {
                                                activeScreen = ActiveScreen.FilePicker(
                                                    toolTitle = "Protect PDF",
                                                    fileType = PickerFileType.PDF,
                                                    onSingle = { uri ->
                                                        scope.launch {
                                                            val doc = docRepo.registerOpenedUri(uri)
                                                            val f = docRepo.materializeToCache(Uri.parse(doc.uriString), doc.name)
                                                            activeScreen = ActiveScreen.Tabs
                                                            if (f != null && f.exists()) {
                                                                protectTarget = doc to f
                                                            } else {
                                                                Toast.makeText(context, "Could not open PDF.", Toast.LENGTH_SHORT).show()
                                                            }
                                                        }
                                                    },
                                                    onBrowseSystem = {
                                                        activeScreen = ActiveScreen.Tabs
                                                        protectPickerLauncher.launch(arrayOf("application/pdf"))
                                                    }
                                                )
                                            },
                                            onUnlockPdf = {
                                                activeScreen = ActiveScreen.FilePicker(
                                                    toolTitle = "Unlock PDF",
                                                    fileType = PickerFileType.PDF,
                                                    onSingle = { uri ->
                                                        scope.launch {
                                                            val doc = docRepo.registerOpenedUri(uri)
                                                            val f = docRepo.materializeToCache(Uri.parse(doc.uriString), doc.name)
                                                            activeScreen = ActiveScreen.Tabs
                                                            if (f != null && f.exists()) {
                                                                unlockError = null
                                                                unlockTarget = doc to f
                                                            } else {
                                                                Toast.makeText(context, "Could not open PDF.", Toast.LENGTH_SHORT).show()
                                                            }
                                                        }
                                                    },
                                                    onBrowseSystem = {
                                                        activeScreen = ActiveScreen.Tabs
                                                        unlockPickerLauncher.launch(arrayOf("application/pdf"))
                                                    }
                                                )
                                            },
                                            onOpenAnyFile = { filePickerLauncher.launch(arrayOf("*/*")) },
                                            onSeeAllFiles = { currentTab = MainTab.FILES }
                                        )
                                        MainTab.FILES -> FilesVaultScreen(
                                            documents = documents,
                                            onOpenAnyFile = { filePickerLauncher.launch(arrayOf("*/*")) },
                                            onOpenDoc = { openDoc(it) },
                                            onShareDoc = { shareDoc(it) },
                                            onRenameDoc = { doc, name ->
                                                scope.launch { docRepo.renameInternalScan(doc, name) }
                                            },
                                            onDeleteDoc = { doc ->
                                                scope.launch { docRepo.deleteDocument(doc) }
                                            }
                                        )
                                        MainTab.SETTINGS -> {
                                            var cacheLabel by remember { mutableStateOf("") }
                                            LaunchedEffect(Unit) {
                                                cacheLabel = formatBytes(docRepo.getCacheSizeBytes())
                                            }
                                            SettingsScreen(
                                                settings = settings,
                                                isCheckingUpdate = isCheckingUpdate,
                                                updateStatusMessage = updateStatusMsg,
                                                cacheSizeLabel = cacheLabel,
                                                onClearCache = {
                                                    scope.launch {
                                                        val left = docRepo.clearAllCache()
                                                        cacheLabel = formatBytes(left)
                                                        Toast.makeText(context, "Cache cleared", Toast.LENGTH_SHORT).show()
                                                    }
                                                },
                                                onUpdateSettings = { settingsRepo.update(it) },
                                                onCheckUpdates = {
                                                    isCheckingUpdate = true
                                                    updateStatusMsg = "Checking..."
                                                    scope.launch {
                                                        when (val res = AppUpdater.checkForUpdateResult(BuildConfig.VERSION_CODE)) {
                                                            is UpdateCheckResult.Available -> {
                                                                availableUpdate = res.info
                                                                updateStatusMsg = "v${res.info.versionName}"
                                                            }
                                                            UpdateCheckResult.UpToDate -> {
                                                                updateStatusMsg = "Up to date"
                                                            }
                                                            UpdateCheckResult.Error -> {
                                                                updateStatusMsg = "Error"
                                                            }
                                                        }
                                                        isCheckingUpdate = false
                                                    }
                                                },
                                                onBack = { currentTab = MainTab.HOME }
                                            )
                                        }
                                    }
                                }

                                // Transparently overlapping bottom dock with large center Scan button
                                if (currentTab != MainTab.SETTINGS) {
                                    BottomDockBar(
                                        currentTab = currentTab,
                                        onTabSelected = { currentTab = it },
                                        onScanClick = { startScanner() },
                                        modifier = Modifier.align(Alignment.BottomCenter)
                                    )
                                }
                            }
                        }

                        ActiveScreen.Scanner -> {
                            ScannerScreen(
                                settings = settings,
                                pages = scanPages,
                                tempDir = docRepo.tempScansDir,
                                onPageCaptured = { page ->
                                    val wasRetake = retakePageIndex in scanPages.indices
                                    if (wasRetake) {
                                        scanPages[retakePageIndex] = page
                                        retakePageIndex = -1
                                    } else {
                                        scanPages.add(page)
                                    }
                                    docRepo.savePendingScanSession(scanPages.toList())
                                    // First scan or retake: open edge-adjustment screen immediately.
                                    // After "Keep scan": stay in camera for fast continuous multi-page capture.
                                    if (wasRetake || !continuousMultiPageMode) {
                                        activeScreen = ActiveScreen.ScanReview
                                    }
                                },
                                onReviewPages = {
                                    retakePageIndex = -1
                                    activeScreen = ActiveScreen.ScanReview
                                },
                                onClose = {
                                    retakePageIndex = -1
                                    activeScreen = if (scanPages.isNotEmpty()) ActiveScreen.ScanReview else ActiveScreen.Tabs
                                }
                            )
                        }

                        ActiveScreen.ScanReview -> {
                            ScanReviewScreen(
                                pages = scanPages,
                                defaultPageSize = settings.defaultPageSize,
                                isSavingPdf = isSavingPdf,
                                saveProgressText = saveProgressText,
                                saveProgressFraction = saveProgressFraction,
                                onUpdatePage = { updated ->
                                    val idx = scanPages.indexOfFirst { it.id == updated.id }
                                    if (idx >= 0) scanPages[idx] = updated
                                    docRepo.savePendingScanSession(scanPages.toList())
                                },
                                onDeletePage = { id ->
                                    val idx = scanPages.indexOfFirst { it.id == id }
                                    if (idx >= 0) scanPages.removeAt(idx)
                                    docRepo.savePendingScanSession(scanPages.toList())
                                    if (scanPages.isEmpty()) {
                                        docRepo.clearPendingScanSession()
                                        activeScreen = ActiveScreen.Tabs
                                    }
                                },
                                onDiscardAll = {
                                    scanPages.clear()
                                    retakePageIndex = -1
                                    continuousMultiPageMode = false
                                    docRepo.clearPendingScanSession()
                                    scope.launch { docRepo.clearScanTempFiles() }
                                    activeScreen = ActiveScreen.Tabs
                                },
                                onKeepScanning = {
                                    retakePageIndex = -1
                                    continuousMultiPageMode = true
                                    startCameraXFallback()
                                },
                                onRetakePage = { idx ->
                                    retakePageIndex = idx
                                    startCameraXFallback()
                                },
                                onSavePdf = { baseName, pageSize, destTreeUri ->
                                    if (scanPages.isEmpty() || isSavingPdf) return@ScanReviewScreen
                                    isSavingPdf = true
                                    saveProgressFraction = 0.05f
                                    saveProgressText = "Enhancing pages..."
                                    scope.launch {
                                        try {
                                            val clean = baseName.replace(Regex("[\\\\/:*?\"<>|]"), "_").ifBlank { "FSuite_Scan" }
                                            var outFile = File(docRepo.scansDir, "$clean.pdf")
                                            var n = 1
                                            while (outFile.exists()) {
                                                outFile = File(docRepo.scansDir, "$clean ($n).pdf")
                                                n++
                                            }
                                            val snapshot = scanPages.toList()
                                            PdfBuilder.createPdfFromPages(
                                                pages = snapshot,
                                                outputFile = outFile,
                                                pageSize = pageSize
                                            ) { cur, total ->
                                                saveProgressText = "Building PDF ($cur / $total)..."
                                                saveProgressFraction = cur.toFloat() / total.coerceAtLeast(1)
                                            }
                                            val savedDoc = docRepo.registerSavedScan(outFile, snapshot.size)

                                            var savedNotice = "Saved to Documents/F-Suite/${outFile.name}"
                                            if (destTreeUri != null) {
                                                val copied = withContext(Dispatchers.IO) {
                                                    try {
                                                        val docId = android.provider.DocumentsContract.getTreeDocumentId(destTreeUri)
                                                        val parentDocUri = android.provider.DocumentsContract.buildDocumentUriUsingTree(destTreeUri, docId)
                                                        val targetUri = android.provider.DocumentsContract.createDocument(
                                                            context.contentResolver,
                                                            parentDocUri,
                                                            "application/pdf",
                                                            outFile.name
                                                        ) ?: return@withContext false
                                                        context.contentResolver.openOutputStream(targetUri)?.use { out ->
                                                            outFile.inputStream().use { input -> input.copyTo(out) }
                                                        }
                                                        true
                                                    } catch (_: Exception) {
                                                        false
                                                    }
                                                }
                                                if (copied) {
                                                    val folderLabel = Uri.decode(destTreeUri.lastPathSegment ?: "")
                                                        .substringAfter(':')
                                                        .ifBlank { "selected folder" }
                                                    savedNotice = "Saved to $folderLabel/${outFile.name}"
                                                }
                                            }

                                            scanPages.clear()
                                            continuousMultiPageMode = false
                                            docRepo.clearPendingScanSession()
                                            docRepo.clearScanTempFiles()
                                            Toast.makeText(context, savedNotice, Toast.LENGTH_SHORT).show()
                                            // Auto-backup ONLY newly scanned PDFs when Drive backup is enabled
                                            if (settings.driveBackupEnabled && settings.backupEmail.isNotBlank()) {
                                                val pdfToBackup = outFile
                                                val accountEmail = settings.backupEmail
                                                scope.launch(Dispatchers.IO) {
                                                    when (val res = GoogleDriveBackup.backupPdfForAccount(context, accountEmail, pdfToBackup)) {
                                                        is DriveBackupResult.Uploaded -> {
                                                            withContext(Dispatchers.Main) {
                                                                Toast.makeText(context, "Backed up to Drive/${GoogleDriveBackup.FOLDER_NAME}", Toast.LENGTH_SHORT).show()
                                                            }
                                                        }
                                                        DriveBackupResult.InsufficientSpace -> {
                                                            withContext(Dispatchers.Main) {
                                                                Toast.makeText(context, "Drive backup skipped: not enough space", Toast.LENGTH_LONG).show()
                                                            }
                                                        }
                                                        is DriveBackupResult.ConsentRequired -> {
                                                            withContext(Dispatchers.Main) {
                                                                pendingDriveBackupFile = pdfToBackup
                                                                try {
                                                                    driveConsentLauncher.launch(res.recoveryIntent)
                                                                } catch (_: Exception) {
                                                                    pendingDriveBackupFile = null
                                                                }
                                                            }
                                                        }
                                                        DriveBackupResult.AuthRequired -> Unit
                                                        is DriveBackupResult.Error -> Unit
                                                    }
                                                }
                                            }
                                            openDoc(savedDoc)
                                        } catch (e: Exception) {
                                            Toast.makeText(context, "Failed to save PDF: ${e.message}", Toast.LENGTH_LONG).show()
                                        } finally {
                                            isSavingPdf = false
                                            saveProgressFraction = 0f
                                        }
                                    }
                                },
                                onBack = { activeScreen = ActiveScreen.Tabs }
                            )
                        }

                        is ActiveScreen.FilePicker -> {
                            DeviceFilePickerScreen(
                                fileType = screen.fileType,
                                toolTitle = screen.toolTitle,
                                multiSelect = screen.multiSelect,
                                minSelection = screen.minSelection,
                                appScansDir = docRepo.scansDir,
                                indexedDocs = documents,
                                onFilePicked = screen.onSingle,
                                onFilesPicked = screen.onMultiple,
                                onBrowseSystem = screen.onBrowseSystem,
                                onBack = { activeScreen = ActiveScreen.Tabs }
                            )
                        }

                        is ActiveScreen.PdfEditor -> {
                            PdfEditorScreen(
                                file = screen.file,
                                docName = screen.doc.name,
                                isSaving = isSavingEdit,
                                saveProgress = editProgress,
                                initialSignMode = screen.initialSignMode,
                                onSave = { anns, outName ->
                                    if (isSavingEdit) return@PdfEditorScreen
                                    isSavingEdit = true
                                    editProgress = 0.05f
                                    scope.launch {
                                        try {
                                            val clean = outName.replace(Regex("[\\\\/:*?\"<>|]"), "_").ifBlank { "F-Suite_Edited" }
                                            var outFile = File(docRepo.scansDir, "$clean.pdf")
                                            var n = 1
                                            while (outFile.exists()) {
                                                outFile = File(docRepo.scansDir, "$clean ($n).pdf")
                                                n++
                                            }
                                            PdfTools.saveAnnotatedPdf(screen.file, outFile, anns) { cur, total ->
                                                editProgress = cur.toFloat() / total.coerceAtLeast(1)
                                            }
                                            val savedDoc = docRepo.registerSavedScan(outFile)
                                            Toast.makeText(context, "Saved to Documents/F-Suite/${outFile.name}", Toast.LENGTH_SHORT).show()
                                            openDoc(savedDoc)
                                        } catch (e: Exception) {
                                            Toast.makeText(context, "Failed to save edited PDF: ${e.message}", Toast.LENGTH_LONG).show()
                                        } finally {
                                            isSavingEdit = false
                                            editProgress = 0f
                                        }
                                    }
                                },
                                onBack = { activeScreen = ActiveScreen.Tabs }
                            )
                        }

                        is ActiveScreen.DeletePages -> {
                            DeletePdfPagesScreen(
                                file = screen.file,
                                docName = screen.doc.name,
                                isBusy = busyOverlayText != null,
                                onSaveKeptPages = { keepIndices, outName ->
                                    scope.launch {
                                        busyOverlayText = "Removing pages..."
                                        busyOverlayProgress = 0.05f
                                        try {
                                            val outFile = makeUniqueOutputFile(outName)
                                            PdfPageTools.deletePages(screen.file, outFile, keepIndices) { cur, total ->
                                                busyOverlayProgress = cur.toFloat() / total.coerceAtLeast(1)
                                            }
                                            val savedDoc = docRepo.registerSavedScan(outFile)
                                            Toast.makeText(context, "Saved ${outFile.name}", Toast.LENGTH_SHORT).show()
                                            openDoc(savedDoc)
                                        } catch (e: Exception) {
                                            Toast.makeText(context, "Failed: ${e.message}", Toast.LENGTH_LONG).show()
                                        } finally {
                                            busyOverlayText = null
                                            busyOverlayProgress = 0f
                                        }
                                    }
                                },
                                onBack = { activeScreen = ActiveScreen.Tabs }
                            )
                        }

                        is ActiveScreen.WatermarkPdf -> {
                            WatermarkPdfScreen(
                                file = screen.file,
                                docName = screen.doc.name,
                                isBusy = busyOverlayText != null,
                                onApply = { opts, outName ->
                                    scope.launch {
                                        busyOverlayText = "Applying watermark..."
                                        busyOverlayProgress = 0.05f
                                        try {
                                            val outFile = makeUniqueOutputFile(outName)
                                            PdfPageTools.watermarkPdf(screen.file, outFile, opts) { cur, total ->
                                                busyOverlayProgress = cur.toFloat() / total.coerceAtLeast(1)
                                            }
                                            val savedDoc = docRepo.registerSavedScan(outFile)
                                            Toast.makeText(context, "Saved ${outFile.name}", Toast.LENGTH_SHORT).show()
                                            openDoc(savedDoc)
                                        } catch (e: Exception) {
                                            Toast.makeText(context, "Failed: ${e.message}", Toast.LENGTH_LONG).show()
                                        } finally {
                                            busyOverlayText = null
                                            busyOverlayProgress = 0f
                                        }
                                    }
                                },
                                onBack = { activeScreen = ActiveScreen.Tabs }
                            )
                        }

                        is ActiveScreen.Viewer -> {
                            UniversalFileViewerScreen(
                                doc = screen.doc,
                                cachedFile = viewerFile,
                                isLoading = viewerLoading,
                                errorMessage = viewerError,
                                onBack = { activeScreen = ActiveScreen.Tabs },
                                onShare = { d, f -> shareDoc(d, f) },
                                onConvertImageToPdf = { imgFile ->
                                    scope.launch {
                                        val page = withContext(Dispatchers.IO) {
                                            val bytes = imgFile.readBytes()
                                            val raw = DocumentProcessor.saveRawCapture(bytes, 0, docRepo.tempScansDir)
                                            val bmp = DocumentProcessor.decodeFileBounded(raw, 480)
                                            val quad = if (bmp != null) {
                                                DocumentEdgeDetector.detectFromBitmap(bmp).also { bmp.recycle() }
                                            } else DocQuad.defaultInset(0.03f)
                                            ScannedPage(rawFile = raw, quad = quad, filter = settings.defaultFilter)
                                        }
                                        scanPages.clear()
                                        scanPages.add(page)
                                        activeScreen = ActiveScreen.ScanReview
                                    }
                                },
                                onEditPdf = { pdfDoc, pdfFile ->
                                    activeScreen = ActiveScreen.PdfEditor(pdfDoc, pdfFile)
                                }
                            )
                        }
                    }

                    // Merge PDFs Dialog (shows PDFs selected directly from phone storage)
                    if (showMergeDialog && pendingMergeDocs.isNotEmpty()) {
                        var mergeName by remember {
                            mutableStateOf("F-Suite_Merged_${SimpleDateFormat("yyyy-MM-dd_hh.mma", Locale.US).format(Date())}")
                        }
                        AlertDialog(
                            onDismissRequest = { if (!isToolBusy) showMergeDialog = false },
                            containerColor = MaterialTheme.colorScheme.surface,
                            title = { Text("Merge PDFs", fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSurface) },
                            text = {
                                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    OutlinedTextField(
                                        value = mergeName,
                                        onValueChange = { mergeName = it },
                                        label = { Text("Output PDF name") },
                                        singleLine = true,
                                        modifier = Modifier.fillMaxWidth()
                                    )
                                    Text(
                                        text = "${pendingMergeDocs.size} PDFs selected",
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.Medium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    pendingMergeDocs.forEachIndexed { idx, pdf ->
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .clip(RoundedCornerShape(10.dp))
                                                .background(MaterialTheme.colorScheme.surfaceVariant)
                                                .padding(horizontal = 12.dp, vertical = 8.dp),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Text(
                                                text = "${idx + 1}.",
                                                fontSize = 12.5.sp,
                                                fontWeight = FontWeight.Bold,
                                                color = MaterialTheme.colorScheme.onSurface,
                                                modifier = Modifier.padding(end = 8.dp)
                                            )
                                            Text(
                                                text = pdf.name,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                                fontSize = 13.sp,
                                                color = MaterialTheme.colorScheme.onSurface,
                                                modifier = Modifier.weight(1f)
                                            )
                                        }
                                    }
                                    if (isToolBusy) {
                                        LinearProgressIndicator(modifier = Modifier.fillMaxWidth(), color = BrandVolt)
                                    }
                                }
                            },
                            confirmButton = {
                                Button(
                                    enabled = pendingMergeDocs.size >= 2 && !isToolBusy,
                                    onClick = {
                                        isToolBusy = true
                                        scope.launch {
                                            try {
                                                val files = pendingMergeDocs.mapNotNull {
                                                    docRepo.materializeToCache(Uri.parse(it.uriString), it.name)
                                                }
                                                val clean = mergeName.trim().replace(Regex("[\\\\/:*?\"<>|]"), "_").ifBlank { "Merged_PDF" }
                                                var outFile = File(docRepo.scansDir, "$clean.pdf")
                                                var n = 1
                                                while (outFile.exists()) {
                                                    outFile = File(docRepo.scansDir, "$clean ($n).pdf")
                                                    n++
                                                }
                                                PdfBuilder.mergePdfs(files, outFile)
                                                val saved = docRepo.registerSavedScan(outFile)
                                                showMergeDialog = false
                                                pendingMergeDocs.clear()
                                                Toast.makeText(context, "Merged into ${outFile.name}", Toast.LENGTH_SHORT).show()
                                                openDoc(saved)
                                            } catch (e: Exception) {
                                                Toast.makeText(context, "Merge failed: ${e.message}", Toast.LENGTH_LONG).show()
                                            } finally {
                                                isToolBusy = false
                                            }
                                        }
                                    },
                                    colors = ButtonDefaults.buttonColors(containerColor = BrandVolt, contentColor = BrandVoltDarkText)
                                ) { Text("Merge", fontWeight = FontWeight.Bold) }
                            },
                            dismissButton = {
                                TextButton(
                                    enabled = !isToolBusy,
                                    onClick = { showMergeDialog = false }
                                ) {
                                    Text(
                                        text = "Cancel",
                                        color = MaterialTheme.colorScheme.onSurface,
                                        fontWeight = FontWeight.Medium
                                    )
                                }
                            }
                        )
                    }

                    // Compress PDF Dialog
                    val targetCompress = compressTargetDoc
                    if (showCompressDialog && targetCompress != null) {
                        var selectedLevel by remember { mutableStateOf(CompressLevel.BALANCED) }
                        AlertDialog(
                            onDismissRequest = { if (!isToolBusy) showCompressDialog = false },
                            containerColor = MaterialTheme.colorScheme.surface,
                            title = { Text("Compress PDF", fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSurface) },
                            text = {
                                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                    Text(
                                        text = "${targetCompress.name} (${targetCompress.formattedSize})",
                                        fontSize = 12.5.sp,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    CompressLevel.entries.forEach { lvl ->
                                        val chosen = lvl == selectedLevel
                                        val estBytes = if (targetCompress.sizeBytes > 0L) {
                                            (targetCompress.sizeBytes * (100 - lvl.approxReductionPercent) / 100L).coerceAtLeast(1024L)
                                        } else 0L
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .clip(RoundedCornerShape(12.dp))
                                                .background(
                                                    if (chosen) BrandVolt.copy(alpha = 0.18f)
                                                    else MaterialTheme.colorScheme.surfaceVariant
                                                )
                                                .border(
                                                    1.dp,
                                                    if (chosen) BrandVolt else Color.Transparent,
                                                    RoundedCornerShape(12.dp)
                                                )
                                                .clickable { selectedLevel = lvl }
                                                .padding(horizontal = 14.dp, vertical = 10.dp),
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Column(modifier = Modifier.weight(1f)) {
                                                Text(
                                                    text = lvl.label,
                                                    fontWeight = FontWeight.SemiBold,
                                                    fontSize = 13.5.sp,
                                                    color = MaterialTheme.colorScheme.onSurface
                                                )
                                                Text(
                                                    text = lvl.hint,
                                                    fontSize = 11.5.sp,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                                )
                                            }
                                            if (estBytes > 0L) {
                                                Text(
                                                    text = "~${formatBytes(estBytes)}",
                                                    fontSize = 12.sp,
                                                    fontWeight = FontWeight.SemiBold,
                                                    color = MaterialTheme.colorScheme.onSurface
                                                )
                                            }
                                        }
                                    }
                                    if (isToolBusy) {
                                        LinearProgressIndicator(progress = { toolProgress }, modifier = Modifier.fillMaxWidth(), color = BrandVolt)
                                    }
                                }
                            },
                            confirmButton = {
                                Button(
                                    enabled = !isToolBusy,
                                    onClick = {
                                        isToolBusy = true
                                        toolProgress = 0.05f
                                        scope.launch {
                                            try {
                                                val srcFile = docRepo.materializeToCache(Uri.parse(targetCompress.uriString), targetCompress.name)
                                                    ?: throw IllegalStateException("File unavailable")
                                                val base = targetCompress.name.substringBeforeLast('.')
                                                var outFile = File(docRepo.scansDir, "${base}_compressed.pdf")
                                                var n = 1
                                                while (outFile.exists()) {
                                                    outFile = File(docRepo.scansDir, "${base}_compressed_$n.pdf")
                                                    n++
                                                }
                                                val (before, after) = PdfTools.compressPdf(srcFile, outFile, selectedLevel) { c, t ->
                                                    toolProgress = c.toFloat() / t.coerceAtLeast(1)
                                                }
                                                val saved = docRepo.registerSavedScan(outFile)
                                                showCompressDialog = false
                                                Toast.makeText(
                                                    context,
                                                    "${formatBytes(before)} → ${formatBytes(after)}",
                                                    Toast.LENGTH_LONG
                                                ).show()
                                                openDoc(saved)
                                            } catch (e: Exception) {
                                                Toast.makeText(context, "Compress failed: ${e.message}", Toast.LENGTH_LONG).show()
                                            } finally {
                                                isToolBusy = false
                                                toolProgress = 0f
                                            }
                                        }
                                    },
                                    colors = ButtonDefaults.buttonColors(containerColor = BrandVolt, contentColor = BrandVoltDarkText)
                                ) { Text("Compress", fontWeight = FontWeight.Bold) }
                            },
                            dismissButton = {
                                TextButton(
                                    enabled = !isToolBusy,
                                    onClick = { showCompressDialog = false }
                                ) {
                                    Text(
                                        text = "Cancel",
                                        color = MaterialTheme.colorScheme.onSurface,
                                        fontWeight = FontWeight.Medium
                                    )
                                }
                            }
                        )
                    }

                    // Protect PDF Dialog
                    protectTarget?.let { (doc, srcFile) ->
                        ProtectPdfDialog(
                            docName = doc.name,
                            onDismiss = { protectTarget = null },
                            onProtect = { pw, allowPrint, allowCopy ->
                                protectTarget = null
                                scope.launch {
                                    busyOverlayText = "Encrypting PDF..."
                                    busyOverlayProgress = 0.05f
                                    try {
                                        val outFile = makeUniqueOutputFile("${doc.name.substringBeforeLast('.')}_protected")
                                        PdfSecurityTools.protectPdf(srcFile, outFile, pw, allowPrint, allowCopy) { cur, total ->
                                            busyOverlayProgress = cur.toFloat() / total.coerceAtLeast(1)
                                        }
                                        docRepo.registerSavedScan(outFile)
                                        Toast.makeText(context, "Protected PDF saved: ${outFile.name}", Toast.LENGTH_LONG).show()
                                    } catch (e: Exception) {
                                        Toast.makeText(context, "Protect failed: ${e.message}", Toast.LENGTH_LONG).show()
                                    } finally {
                                        busyOverlayText = null
                                        busyOverlayProgress = 0f
                                    }
                                }
                            }
                        )
                    }

                    // Unlock PDF Dialog
                    unlockTarget?.let { (doc, srcFile) ->
                        UnlockPdfDialog(
                            docName = doc.name,
                            errorText = unlockError,
                            onDismiss = {
                                unlockTarget = null
                                unlockError = null
                            },
                            onUnlock = { pw ->
                                scope.launch {
                                    busyOverlayText = "Unlocking PDF..."
                                    busyOverlayProgress = 0.1f
                                    val outFile = makeUniqueOutputFile("${doc.name.substringBeforeLast('.')}_unlocked")
                                    when (val res = PdfSecurityTools.unlockPdf(srcFile, outFile, pw) { cur, total ->
                                        busyOverlayProgress = cur.toFloat() / total.coerceAtLeast(1)
                                    }) {
                                        is UnlockResult.Success -> {
                                            unlockTarget = null
                                            unlockError = null
                                            val savedDoc = docRepo.registerSavedScan(res.file)
                                            Toast.makeText(context, "Unlocked PDF saved (${res.pageCount} pages)", Toast.LENGTH_SHORT).show()
                                            openDoc(savedDoc)
                                        }
                                        UnlockResult.AlreadyUnlocked -> {
                                            outFile.delete()
                                            unlockTarget = null
                                            unlockError = null
                                            Toast.makeText(context, "This PDF is already unlocked.", Toast.LENGTH_SHORT).show()
                                        }
                                        UnlockResult.WrongPassword -> {
                                            outFile.delete()
                                            unlockError = "Incorrect password. Try again."
                                        }
                                        UnlockResult.UnsupportedEncryption -> {
                                            outFile.delete()
                                            unlockError = "Encryption type not supported on this Android version."
                                        }
                                        is UnlockResult.Error -> {
                                            outFile.delete()
                                            unlockError = res.message
                                        }
                                    }
                                    busyOverlayText = null
                                    busyOverlayProgress = 0f
                                }
                            }
                        )
                    }

                    // Shared progress overlay for conversions / security / page ops
                    busyOverlayText?.let { label ->
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .background(Color.Black.copy(alpha = 0.45f))
                                .clickable(enabled = false) {},
                            contentAlignment = Alignment.Center
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth(0.76f)
                                    .clip(RoundedCornerShape(18.dp))
                                    .background(MaterialTheme.colorScheme.surface)
                                    .border(1.dp, LocalExtendedColors.current.cardBorder, RoundedCornerShape(18.dp))
                                    .padding(20.dp),
                                horizontalAlignment = Alignment.CenterHorizontally
                            ) {
                                Text(
                                    text = label,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    fontSize = 14.5.sp,
                                    fontWeight = FontWeight.SemiBold
                                )
                                Spacer(Modifier.height(12.dp))
                                LinearProgressIndicator(
                                    progress = { busyOverlayProgress.coerceIn(0f, 1f) },
                                    modifier = Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(999.dp)),
                                    color = BrandVolt,
                                    trackColor = MaterialTheme.colorScheme.surfaceVariant
                                )
                            }
                        }
                    }

                    // Dynamic OTA Update Dialog
                    availableUpdate?.let { info ->
                        UpdateDialog(
                            updateInfo = info,
                            onDismiss = {
                                dismissedVersionCode = info.versionCode
                                availableUpdate = null
                            }
                        )
                    }

                    // Mandatory one-click Gmail sign-in gate
                    if (settings.backupEmail.isBlank()) {
                        GmailSignInGateScreen(
                            onSignedIn = { email ->
                                settingsRepo.update { it.copy(backupEmail = email) }
                            }
                        )
                    }

                    // Brief sleek launch splash showing F-Suite logo & "By Abhijnan" for 1 full second
                    var showSplash by remember { mutableStateOf(true) }
                    LaunchedEffect(Unit) {
                        kotlinx.coroutines.delay(1000L)
                        showSplash = false
                    }
                    androidx.compose.animation.AnimatedVisibility(
                        visible = showSplash,
                        exit = androidx.compose.animation.fadeOut(androidx.compose.animation.core.tween(240)),
                        modifier = Modifier.fillMaxSize()
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .background(MaterialTheme.colorScheme.background)
                        ) {
                            Box(
                                modifier = Modifier
                                    .align(Alignment.Center)
                                    .size(92.dp)
                                    .clip(RoundedCornerShape(26.dp))
                                    .background(Color(0xFFF6F7F9))
                                    .border(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f), RoundedCornerShape(26.dp)),
                                contentAlignment = Alignment.Center
                            ) {
                                androidx.compose.foundation.Image(
                                    painter = androidx.compose.ui.res.painterResource(id = R.drawable.fsuite_logo),
                                    contentDescription = "F-Suite",
                                    contentScale = androidx.compose.ui.layout.ContentScale.Crop,
                                    modifier = Modifier.fillMaxSize()
                                )
                            }
                            Text(
                                text = "By Abhijnan",
                                color = MaterialTheme.colorScheme.onBackground,
                                fontSize = 17.sp,
                                fontWeight = FontWeight.SemiBold,
                                letterSpacing = 0.3.sp,
                                modifier = Modifier
                                    .align(Alignment.BottomCenter)
                                    .navigationBarsPadding()
                                    .padding(bottom = 84.dp)
                            )
                        }
                    }
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleIntent(intent)
    }

    private fun handleIntent(intent: Intent?) {
        if (intent?.getBooleanExtra(UpdateNotifier.EXTRA_TRIGGER_UPDATE, false) == true) {
            triggerUpdateFromNotification.value = true
        }
        if (intent?.action == Intent.ACTION_VIEW) {
            intent.data?.let { uri ->
                incomingUri.value = uri
            }
        }
    }
}

@Composable
private fun BottomDockBar(
    currentTab: MainTab,
    onTabSelected: (MainTab) -> Unit,
    onScanClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = MaterialTheme.colorScheme
    val ext = LocalExtendedColors.current
    val haptic = androidx.compose.ui.platform.LocalHapticFeedback.current

    // Transparently overlapping container so the prominent Scan button floats cleanly above the dock
    Box(
        modifier = modifier
            .fillMaxWidth()
            .background(Color.Transparent)
    ) {
        Column(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .background(colors.surface.copy(alpha = 0.96f))
        ) {
            HorizontalDivider(color = ext.dividerColor, thickness = 1.dp)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(horizontal = 18.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                DockTabItem(
                    icon = Icons.Outlined.Home,
                    label = "Home",
                    selected = currentTab == MainTab.HOME,
                    modifier = Modifier.weight(1f)
                ) { onTabSelected(MainTab.HOME) }

                // Generous center gap reserved for the 40% larger floating Scan button
                Spacer(Modifier.width(124.dp))

                DockTabItem(
                    icon = Icons.Outlined.GridView,
                    label = "Tools",
                    selected = currentTab == MainTab.TOOLS,
                    modifier = Modifier.weight(1f)
                ) { onTabSelected(MainTab.TOOLS) }
            }
        }

        // Flagship floating BrandVolt Scan button (+40%: 66dp -> 92dp) with crisp depth & tactile feedback
        Box(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .navigationBarsPadding()
                .padding(bottom = 14.dp)
                .size(92.dp)
                .background(
                    brush = androidx.compose.ui.graphics.Brush.verticalGradient(
                        colors = listOf(
                            BrandVolt.copy(alpha = 0.98f),
                            BrandVolt.copy(alpha = 0.88f)
                        )
                    ),
                    shape = androidx.compose.foundation.shape.CircleShape
                )
                .border(
                    width = 4.dp,
                    color = colors.surface.copy(alpha = 0.82f),
                    shape = androidx.compose.foundation.shape.CircleShape
                )
                .clip(androidx.compose.foundation.shape.CircleShape)
                .clickable {
                    haptic.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.LongPress)
                    onScanClick()
                },
            contentAlignment = Alignment.Center
        ) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center
            ) {
                Icon(
                    imageVector = Icons.Outlined.DocumentScanner,
                    contentDescription = "Scan",
                    tint = BrandVoltDarkText,
                    modifier = Modifier.size(34.dp)
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    text = "Scan",
                    color = BrandVoltDarkText,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 0.2.sp,
                    maxLines = 1,
                    softWrap = false
                )
            }
        }
    }
}

@Composable
private fun DockTabItem(
    icon: ImageVector,
    label: String,
    selected: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    val colors = MaterialTheme.colorScheme
    val ext = LocalExtendedColors.current
    val activeColor = if (ext.isDark) BrandVolt else Color(0xFF0F172A)
    val tint = if (selected) activeColor else ext.subtleValueText
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = modifier
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
            .padding(vertical = 6.dp)
    ) {
        Icon(icon, label, tint = tint, modifier = Modifier.size(22.dp))
        Spacer(Modifier.height(3.dp))
        Text(
            text = label,
            color = tint,
            fontSize = 11.sp,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
            maxLines = 1,
            softWrap = false
        )
    }
}
