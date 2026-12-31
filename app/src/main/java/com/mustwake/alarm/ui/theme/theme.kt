package com.mustwake.alarm.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.lightColorScheme
import androidx.compose.material3.Typography
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.shape.RoundedCornerShape

enum class MustWakeThemeMode { LIGHT }

/**
 * Warm Ritual design system.
 * Keep colours semantic so every screen can share one coherent visual language.
 */
object MustWakePalette {
    val Ivory = Color(0xFFFFF8F1)
    val WarmCanvas = Color(0xFFF7EEE5)
    val CardCream = Color(0xFFFFFCF8)
    val Nude = Color(0xFFEBD7C7)
    val SoftRose = Color(0xFFF4E1D8)
    val Terracotta = Color(0xFFAD573F)
    val DeepTerracotta = Color(0xFF713A2B)
    val Cocoa = Color(0xFF382A24)
    val MutedCocoa = Color(0xFF806D63)
    val Olive = Color(0xFF718052)
    val PaleOlive = Color(0xFFE8EBDD)
    val Border = Color(0xFFE5D6CB)
    val Gold = Color(0xFFB9854E)
    val SoftGold = Color(0xFFF3E6D1)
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
    secondary = MustWakePalette.Gold,
    onSecondary = Color.White,
    secondaryContainer = MustWakePalette.SoftGold,
    onSecondaryContainer = MustWakePalette.Cocoa,
    tertiary = MustWakePalette.Olive,
    onTertiary = Color.White,
    tertiaryContainer = MustWakePalette.PaleOlive,
    onTertiaryContainer = Color(0xFF35442A),
    background = MustWakePalette.Ivory,
    onBackground = MustWakePalette.Cocoa,
    surface = MustWakePalette.CardCream,
    onSurface = MustWakePalette.Cocoa,
    surfaceVariant = MustWakePalette.WarmCanvas,
    onSurfaceVariant = MustWakePalette.MutedCocoa,
    outline = MustWakePalette.Border,
    outlineVariant = Color(0xFFEFE4DC),
    error = Color(0xFFB3261E),
    onError = Color.White
)

private val MustWakeShapes = Shapes(
    extraSmall = RoundedCornerShape(10.dp),
    small = RoundedCornerShape(14.dp),
    medium = RoundedCornerShape(20.dp),
    large = RoundedCornerShape(26.dp),
    extraLarge = RoundedCornerShape(32.dp)
)

val AppTypography = Typography(
    displayLarge = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.Bold, fontSize = 48.sp, lineHeight = 54.sp, letterSpacing = (-1.4).sp),
    displayMedium = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.Bold, fontSize = 40.sp, lineHeight = 46.sp, letterSpacing = (-1.1).sp),
    headlineLarge = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.Bold, fontSize = 30.sp, lineHeight = 36.sp, letterSpacing = (-0.7).sp),
    headlineMedium = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.SemiBold, fontSize = 25.sp, lineHeight = 31.sp, letterSpacing = (-0.5).sp),
    headlineSmall = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.SemiBold, fontSize = 22.sp, lineHeight = 28.sp, letterSpacing = (-0.3).sp),
    titleLarge = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.SemiBold, fontSize = 20.sp, lineHeight = 26.sp, letterSpacing = (-0.2).sp),
    titleMedium = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.SemiBold, fontSize = 16.sp, lineHeight = 22.sp),
    bodyLarge = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.Normal, fontSize = 16.sp, lineHeight = 24.sp),
    bodyMedium = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.Normal, fontSize = 14.sp, lineHeight = 21.sp),
    bodySmall = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.Normal, fontSize = 12.sp, lineHeight = 18.sp),
    labelLarge = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.SemiBold, fontSize = 13.sp, lineHeight = 18.sp),
    labelMedium = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.Medium, fontSize = 11.sp, lineHeight = 16.sp, letterSpacing = 0.65.sp)
)

@Composable
fun MustWakeAlarmTheme(
    themeMode: MustWakeThemeMode = MustWakeThemeMode.LIGHT,
    content: @Composable () -> Unit
) {
    MaterialTheme(
        colorScheme = MustWakeLightColorScheme,
        typography = AppTypography,
        shapes = MustWakeShapes,
        content = content
    )
}
