package com.fsuite.app.data

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

enum class AppThemeMode(val label: String) {
    DARK("Dark"),
    LIGHT("Light")
}

enum class ScanFilter(val label: String, val shortLabel: String) {
    MAGIC_COLOR("Magic Color", "Magic"),
    AUTO_BW("Auto B&W", "B&W"),
    GRAYSCALE("Grayscale", "Gray"),
    HIGH_CONTRAST("High Contrast", "Vivid"),
    ORIGINAL("Original", "Orig")
}

enum class ScanMode(val label: String) {
    DOCUMENT("Document"),
    ID_CARD("ID Card"),
    RECEIPT("Receipt"),
    WHITEBOARD("Board"),
    BOOK("Book")
}

enum class PdfPageSize(val label: String, val widthPt: Int, val heightPt: Int) {
    A4("A4", 595, 842),
    LETTER("Letter", 612, 792),
    FIT_IMAGE("Auto Fit", 0, 0)
}

enum class CameraQuality(val label: String, val jpegQuality: Int) {
    HIGH("High Quality", 95),
    BALANCED("Balanced (ZSL)", 88),
    FAST("Fast", 80)
}

enum class FileSortOrder(val label: String) {
    DATE_DESC("Newest"),
    NAME_ASC("Name A–Z"),
    SIZE_DESC("Largest"),
    TYPE("Type")
}

data class FSuiteSettings(
    val themeMode: AppThemeMode = AppThemeMode.LIGHT,
    val autoScanEnabled: Boolean = true,
    val autoCaptureDelayMs: Int = 1100,
    val defaultFilter: ScanFilter = ScanFilter.MAGIC_COLOR,
    val defaultPageSize: PdfPageSize = PdfPageSize.A4,
    val cameraQuality: CameraQuality = CameraQuality.HIGH,
    val hdrBoostEnabled: Boolean = true,
    val oisEnabled: Boolean = true,
    val hapticFeedback: Boolean = true,
    val showGridOverlay: Boolean = false
)

class AppSettingsRepository(context: Context) {
    private val prefs: SharedPreferences =
        context.getSharedPreferences("fsuite_settings", Context.MODE_PRIVATE)

    private val _settings = MutableStateFlow(load())
    val settings: StateFlow<FSuiteSettings> = _settings.asStateFlow()

    private fun load(): FSuiteSettings = FSuiteSettings(
        themeMode = enumByName(prefs.getString("theme_mode_v2", null), AppThemeMode.LIGHT),
        autoScanEnabled = prefs.getBoolean("auto_scan_enabled", true),
        autoCaptureDelayMs = prefs.getInt("auto_capture_delay_ms", 1100).coerceIn(600, 2200),
        defaultFilter = enumByName(prefs.getString("default_filter", null), ScanFilter.MAGIC_COLOR),
        defaultPageSize = enumByName(prefs.getString("default_page_size", null), PdfPageSize.A4),
        cameraQuality = enumByName(prefs.getString("camera_quality", null), CameraQuality.HIGH),
        hdrBoostEnabled = prefs.getBoolean("hdr_boost", true),
        oisEnabled = prefs.getBoolean("ois_enabled", true),
        hapticFeedback = prefs.getBoolean("haptic_feedback", true),
        showGridOverlay = prefs.getBoolean("show_grid", false)
    )

    fun update(transform: (FSuiteSettings) -> FSuiteSettings) {
        val next = transform(_settings.value)
        _settings.value = next
        prefs.edit()
            .putString("theme_mode_v2", next.themeMode.name)
            .putBoolean("auto_scan_enabled", next.autoScanEnabled)
            .putInt("auto_capture_delay_ms", next.autoCaptureDelayMs)
            .putString("default_filter", next.defaultFilter.name)
            .putString("default_page_size", next.defaultPageSize.name)
            .putString("camera_quality", next.cameraQuality.name)
            .putBoolean("hdr_boost", next.hdrBoostEnabled)
            .putBoolean("ois_enabled", next.oisEnabled)
            .putBoolean("haptic_feedback", next.hapticFeedback)
            .putBoolean("show_grid", next.showGridOverlay)
            .apply()
    }

    private inline fun <reified T : Enum<T>> enumByName(name: String?, fallback: T): T {
        if (name.isNullOrBlank()) return fallback
        return try {
            enumValueOf<T>(name)
        } catch (_: Exception) {
            fallback
        }
    }
}
