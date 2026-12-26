package com.fsuite.app.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import com.fsuite.app.R

// Official colors directly inherited from My GPS Camera
val BrandVolt = Color(0xFFB7F10B)
val BrandVoltSubtle = Color(0xFFA6DA0B)
val BrandVoltDarkText = Color(0xFF0A0D04)

// File-type semantic accent colors (restrained, corporate-grade)
val PdfAccent = Color(0xFFEF4444)
val ExcelAccent = Color(0xFF22C55E)
val WordAccent = Color(0xFF3B82F6)
val SlidesAccent = Color(0xFFF97316)
val TextAccent = Color(0xFF94A3B8)
val ImageAccent = Color(0xFFA855F7)
val ArchiveAccent = Color(0xFFEAB308)

val AppFontFamily = FontFamily(
    Font(R.font.inter_regular, FontWeight.Normal),
    Font(R.font.inter_medium, FontWeight.Medium),
    Font(R.font.inter_semibold, FontWeight.SemiBold),
    Font(R.font.inter_bold, FontWeight.Bold)
)

val AppTypography = Typography(
    headlineLarge = TextStyle(
        fontFamily = AppFontFamily,
        fontWeight = FontWeight.Bold,
        fontSize = 26.sp,
        letterSpacing = (-0.5).sp
    ),
    headlineMedium = TextStyle(
        fontFamily = AppFontFamily,
        fontWeight = FontWeight.SemiBold,
        fontSize = 22.sp,
        letterSpacing = (-0.4).sp
    ),
    titleLarge = TextStyle(
        fontFamily = AppFontFamily,
        fontWeight = FontWeight.SemiBold,
        fontSize = 18.sp,
        letterSpacing = (-0.25).sp
    ),
    titleMedium = TextStyle(
        fontFamily = AppFontFamily,
        fontWeight = FontWeight.Medium,
        fontSize = 15.sp,
        letterSpacing = (-0.15).sp
    ),
    bodyLarge = TextStyle(
        fontFamily = AppFontFamily,
        fontWeight = FontWeight.Medium,
        fontSize = 14.sp
    ),
    bodyMedium = TextStyle(
        fontFamily = AppFontFamily,
        fontWeight = FontWeight.Normal,
        fontSize = 13.sp
    ),
    labelMedium = TextStyle(
        fontFamily = AppFontFamily,
        fontWeight = FontWeight.Medium,
        fontSize = 11.5.sp
    ),
    labelSmall = TextStyle(
        fontFamily = AppFontFamily,
        fontWeight = FontWeight.Normal,
        fontSize = 10.5.sp
    )
)

data class ExtendedColors(
    val isDark: Boolean,
    val rowIconTint: Color,
    val dividerColor: Color,
    val cardBorder: Color,
    val subtleValueText: Color,
    val accentInteractive: Color,
    val switchCheckedTrack: Color,
    val switchCheckedThumb: Color,
    val elevatedSurface: Color
)

val LocalExtendedColors = staticCompositionLocalOf {
    ExtendedColors(
        isDark = true,
        rowIconTint = Color(0xFFCBD5E1),
        dividerColor = Color(0xFF1D222D),
        cardBorder = Color(0xFF232834),
        subtleValueText = Color(0xFF94A0B4),
        accentInteractive = BrandVolt,
        switchCheckedTrack = BrandVolt,
        switchCheckedThumb = BrandVoltDarkText,
        elevatedSurface = Color(0xFF171B24)
    )
}

private val SubtleDarkScheme = darkColorScheme(
    primary = BrandVolt,
    onPrimary = BrandVoltDarkText,
    secondary = Color(0xFFE2E8F0),
    onSecondary = Color(0xFF0A0C10),
    background = Color(0xFF0A0C10),
    onBackground = Color(0xFFF3F4F6),
    surface = Color(0xFF12151C),
    onSurface = Color(0xFFECEEF2),
    surfaceVariant = Color(0xFF1A1E28),
    onSurfaceVariant = Color(0xFF94A0B4),
    error = Color(0xFFF87171)
)

private val SubtleLightScheme = lightColorScheme(
    primary = BrandVolt,
    onPrimary = BrandVoltDarkText,
    secondary = Color(0xFF0F172A),
    onSecondary = Color(0xFFFFFFFF),
    background = Color(0xFFF6F7F9),
    onBackground = Color(0xFF0F172A),
    surface = Color(0xFFFFFFFF),
    onSurface = Color(0xFF0F172A),
    surfaceVariant = Color(0xFFEEF1F5),
    onSurfaceVariant = Color(0xFF64748B),
    error = Color(0xFFDC2626)
)

private val DarkExtended = ExtendedColors(
    isDark = true,
    rowIconTint = Color(0xFFCBD5E1),
    dividerColor = Color(0xFF1D222D),
    cardBorder = Color(0xFF232834),
    subtleValueText = Color(0xFF94A0B4),
    accentInteractive = Color(0xFFCBD5E1), // Restrained slate instead of neon green everywhere
    switchCheckedTrack = BrandVolt,
    switchCheckedThumb = BrandVoltDarkText,
    elevatedSurface = Color(0xFF171B24)
)

private val LightExtended = ExtendedColors(
    isDark = false,
    rowIconTint = Color(0xFF334155),
    dividerColor = Color(0xFFECEFF4),
    cardBorder = Color(0xFFE5E9F0),
    subtleValueText = Color(0xFF6B7280),
    accentInteractive = Color(0xFF334155), // Crisp corporate slate instead of green everywhere
    switchCheckedTrack = Color(0xFF0F172A),
    switchCheckedThumb = Color(0xFFFFFFFF),
    elevatedSurface = Color(0xFFFFFFFF)
)

@Composable
fun FSuiteTheme(
    darkTheme: Boolean = false,
    content: @Composable () -> Unit
) {
    val extended = if (darkTheme) DarkExtended else LightExtended

    CompositionLocalProvider(
        LocalExtendedColors provides extended
    ) {
        MaterialTheme(
            colorScheme = if (darkTheme) SubtleDarkScheme else SubtleLightScheme,
            typography = AppTypography,
            content = content
        )
    }
}
