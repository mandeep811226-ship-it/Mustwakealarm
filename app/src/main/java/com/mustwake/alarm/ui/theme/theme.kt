package com.mustwake.alarm.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.material3.Typography
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

enum class MustWakeThemeMode { LIGHT }

object MustWakePalette {
    val Ivory = Color(0xFFFFF9F3)
    val WarmCanvas = Color(0xFFF7EEE6)
    val Nude = Color(0xFFE8D2C2)
    val SoftRose = Color(0xFFF1DDD4)
    val Terracotta = Color(0xFF9D5142)
    val DeepTerracotta = Color(0xFF713A32)
    val Cocoa = Color(0xFF3C302B)
    val MutedCocoa = Color(0xFF75665F)
    val Olive = Color(0xFF657653)
    val PaleOlive = Color(0xFFE6EBDD)
    val Border = Color(0xFFDCCBC0)
}

val OledBlack: Color @Composable get() = MaterialTheme.colorScheme.background
val SurfaceDark: Color @Composable get() = MaterialTheme.colorScheme.surface
val SurfaceCard: Color @Composable get() = MaterialTheme.colorScheme.surfaceVariant
val ElectricCoral: Color @Composable get() = MaterialTheme.colorScheme.primary
val WarmAmber: Color @Composable get() = MaterialTheme.colorScheme.secondary
val MintSuccess: Color @Composable get() = MaterialTheme.colorScheme.tertiary
val TextPrimary: Color @Composable get() = MaterialTheme.colorScheme.onBackground
val TextSecondary: Color @Composable get() = MaterialTheme.colorScheme.onSurfaceVariant

private val MustWakeLightColorScheme = lightColorScheme(
    primary = MustWakePalette.Terracotta,
    onPrimary = Color.White,
    primaryContainer = MustWakePalette.SoftRose,
    onPrimaryContainer = MustWakePalette.DeepTerracotta,
    secondary = Color(0xFF9A6B42),
    onSecondary = Color.White,
    secondaryContainer = MustWakePalette.Nude,
    onSecondaryContainer = MustWakePalette.Cocoa,
    tertiary = MustWakePalette.Olive,
    onTertiary = Color.White,
    tertiaryContainer = MustWakePalette.PaleOlive,
    onTertiaryContainer = Color(0xFF35442A),
    background = MustWakePalette.Ivory,
    onBackground = MustWakePalette.Cocoa,
    surface = Color.White,
    onSurface = MustWakePalette.Cocoa,
    surfaceVariant = MustWakePalette.WarmCanvas,
    onSurfaceVariant = MustWakePalette.MutedCocoa,
    outline = MustWakePalette.Border,
    outlineVariant = Color(0xFFE9DDD5),
    error = Color(0xFFB3261E),
    onError = Color.White
)

val AppTypography = Typography(
    displayLarge = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.Bold, fontSize = 56.sp, lineHeight = 62.sp, letterSpacing = (-1.5).sp),
    headlineMedium = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.SemiBold, fontSize = 26.sp, lineHeight = 32.sp, letterSpacing = (-0.4).sp),
    titleLarge = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.SemiBold, fontSize = 20.sp, lineHeight = 26.sp, letterSpacing = (-0.2).sp),
    bodyLarge = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.Normal, fontSize = 16.sp, lineHeight = 24.sp),
    labelMedium = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.Medium, fontSize = 12.sp, letterSpacing = 0.5.sp)
)

@Composable
fun MustWakeAlarmTheme(
    themeMode: MustWakeThemeMode = MustWakeThemeMode.LIGHT,
    content: @Composable () -> Unit
) {
    MaterialTheme(colorScheme = MustWakeLightColorScheme, typography = AppTypography, content = content)
}
