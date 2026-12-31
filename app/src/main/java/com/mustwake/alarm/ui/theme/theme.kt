package com.mustwake.alarm.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat
import android.app.Activity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.shape.RoundedCornerShape

enum class MustWakeThemeMode { LIGHT, DARK, SYSTEM }

private val LocalMustWakeDark = staticCompositionLocalOf { false }

/**
 * Semantic Warm Ritual palette. Every token follows the active Material color
 * scheme, so screens that use the palette automatically adapt to Light and Dark.
 */
object MustWakePalette {
    val Ivory: Color @Composable get() = MaterialTheme.colorScheme.background
    val WarmCanvas: Color @Composable get() = MaterialTheme.colorScheme.surfaceVariant
    val CardCream: Color @Composable get() = MaterialTheme.colorScheme.surface
    val Nude: Color @Composable get() = MaterialTheme.colorScheme.surfaceVariant
    val SoftRose: Color @Composable get() = MaterialTheme.colorScheme.primaryContainer
    val Terracotta: Color @Composable get() = MaterialTheme.colorScheme.primary
    val OnTerracotta: Color @Composable get() = MaterialTheme.colorScheme.onPrimary
    val DeepTerracotta: Color @Composable get() = MaterialTheme.colorScheme.onPrimaryContainer
    val Cocoa: Color @Composable get() = MaterialTheme.colorScheme.onSurface
    val MutedCocoa: Color @Composable get() = MaterialTheme.colorScheme.onSurfaceVariant
    val Olive: Color @Composable get() = MaterialTheme.colorScheme.tertiary
    val OnOlive: Color @Composable get() = MaterialTheme.colorScheme.onTertiary
    val OnOliveContainer: Color @Composable get() = MaterialTheme.colorScheme.onTertiaryContainer
    val PaleOlive: Color @Composable get() = MaterialTheme.colorScheme.tertiaryContainer
    val Border: Color @Composable get() = MaterialTheme.colorScheme.outlineVariant
    val Gold: Color @Composable get() = MaterialTheme.colorScheme.secondary
    val SoftGold: Color @Composable get() = MaterialTheme.colorScheme.secondaryContainer

    // High-emphasis illustrated/hero cards have a dedicated foreground/background
    // pair; don't reuse an on-surface text token as a card background.
    val HeroSurface: Color @Composable get() =
        if (LocalMustWakeDark.current) Color(0xFF35251F) else Color(0xFF713A2B)
    val HeroOnSurface: Color @Composable get() =
        if (LocalMustWakeDark.current) Color(0xFFFFF2E9) else Color.White
    val HeroAccent: Color @Composable get() =
        if (LocalMustWakeDark.current) Color(0xFFE8C27F) else Color(0xFFF3E6D1)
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
    primary = Color(0xFFAD573F),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFF4E1D8),
    onPrimaryContainer = Color(0xFF713A2B),
    secondary = Color(0xFF95622F),
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFF3E6D1),
    onSecondaryContainer = Color(0xFF382A24),
    tertiary = Color(0xFF637447),
    onTertiary = Color.White,
    tertiaryContainer = Color(0xFFE8EBDD),
    onTertiaryContainer = Color(0xFF35442A),
    background = Color(0xFFFFF8F1),
    onBackground = Color(0xFF382A24),
    surface = Color(0xFFFFFCF8),
    onSurface = Color(0xFF382A24),
    surfaceVariant = Color(0xFFF7EEE5),
    onSurfaceVariant = Color(0xFF705E54),
    outline = Color(0xFF9A8376),
    outlineVariant = Color(0xFFE5D6CB),
    error = Color(0xFFB3261E),
    onError = Color.White
)

private val MustWakeDarkColorScheme = darkColorScheme(
    primary = Color(0xFFCD7359),
    onPrimary = Color(0xFF24130E),
    primaryContainer = Color(0xFF60382D),
    onPrimaryContainer = Color(0xFFFFDAD0),
    secondary = Color(0xFFD9AE70),
    onSecondary = Color(0xFF38240D),
    secondaryContainer = Color(0xFF574126),
    onSecondaryContainer = Color(0xFFF7DDB7),
    tertiary = Color(0xFFB3C58C),
    onTertiary = Color(0xFF27351A),
    tertiaryContainer = Color(0xFF3A492F),
    onTertiaryContainer = Color(0xFFD4E6B1),
    background = Color(0xFF17120F),
    onBackground = Color(0xFFF3E8E0),
    surface = Color(0xFF211A16),
    onSurface = Color(0xFFF3E8E0),
    surfaceVariant = Color(0xFF332821),
    onSurfaceVariant = Color(0xFFD4C1B5),
    outline = Color(0xFF9C877A),
    outlineVariant = Color(0xFF514139),
    error = Color(0xFFFFB4AB),
    onError = Color(0xFF690005)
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
    themeMode: MustWakeThemeMode = MustWakeThemeMode.SYSTEM,
    content: @Composable () -> Unit
) {
    val darkTheme = when (themeMode) {
        MustWakeThemeMode.LIGHT -> false
        MustWakeThemeMode.DARK -> true
        MustWakeThemeMode.SYSTEM -> isSystemInDarkTheme()
    }
    val view = LocalView.current
    SideEffect {
        val activity = view.context as? Activity
        activity?.window?.let { window ->
            WindowCompat.getInsetsController(window, view).apply {
                isAppearanceLightStatusBars = !darkTheme
                isAppearanceLightNavigationBars = !darkTheme
            }
        }
    }
    CompositionLocalProvider(LocalMustWakeDark provides darkTheme) {
        MaterialTheme(
            colorScheme = if (darkTheme) MustWakeDarkColorScheme else MustWakeLightColorScheme,
            typography = AppTypography,
            shapes = MustWakeShapes,
            content = content
        )
    }
}
