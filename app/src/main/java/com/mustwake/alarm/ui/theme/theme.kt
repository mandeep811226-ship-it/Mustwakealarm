package com.mustwake.alarm.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.material3.Typography
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

enum class MustWakeThemeMode {
    SYSTEM, LIGHT, DARK
}

// Screens use semantic Material color tokens through these composable aliases.
val OledBlack: Color @Composable get() = MaterialTheme.colorScheme.background
val SurfaceDark: Color @Composable get() = MaterialTheme.colorScheme.surface
val SurfaceCard: Color @Composable get() = MaterialTheme.colorScheme.surfaceVariant
val ElectricCoral: Color @Composable get() = MaterialTheme.colorScheme.primary
val WarmAmber: Color @Composable get() = MaterialTheme.colorScheme.secondary
val MintSuccess: Color @Composable get() = MaterialTheme.colorScheme.tertiary
val TextPrimary: Color @Composable get() = MaterialTheme.colorScheme.onBackground
val TextSecondary: Color @Composable get() = MaterialTheme.colorScheme.onSurfaceVariant

private val DarkColorScheme = darkColorScheme(
    primary = Color(0xFFFF625F),
    onPrimary = Color(0xFF2B0808),
    secondary = Color(0xFFFFBE55),
    onSecondary = Color(0xFF241500),
    tertiary = Color(0xFF65DDB0),
    background = Color(0xFF090A0D),
    onBackground = Color(0xFFF5F5F7),
    surface = Color(0xFF14161B),
    onSurface = Color(0xFFF5F5F7),
    surfaceVariant = Color(0xFF20232A),
    onSurfaceVariant = Color(0xFFB2B7C2),
    outline = Color(0xFF454B55)
)

private val LightColorScheme = lightColorScheme(
    primary = Color(0xFFB92F35),
    onPrimary = Color.White,
    secondary = Color(0xFF805000),
    onSecondary = Color.White,
    tertiary = Color(0xFF087A55),
    background = Color(0xFFF6F4F1),
    onBackground = Color(0xFF17191D),
    surface = Color(0xFFFFFFFF),
    onSurface = Color(0xFF17191D),
    surfaceVariant = Color(0xFFECE9E5),
    onSurfaceVariant = Color(0xFF555B65),
    outline = Color(0xFF858B94)
)

val AppTypography = Typography(
    displayLarge = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Bold,
        fontSize = 56.sp,
        lineHeight = 62.sp,
        letterSpacing = (-1.5).sp
    ),
    headlineMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 26.sp,
        lineHeight = 32.sp,
        letterSpacing = (-0.4).sp
    ),
    titleLarge = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 20.sp,
        lineHeight = 26.sp,
        letterSpacing = (-0.2).sp
    ),
    bodyLarge = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Normal,
        fontSize = 16.sp,
        lineHeight = 24.sp
    ),
    labelMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Medium,
        fontSize = 12.sp,
        letterSpacing = 0.5.sp
    )
)

@Composable
fun MustWakeAlarmTheme(
    themeMode: MustWakeThemeMode = MustWakeThemeMode.SYSTEM,
    content: @Composable () -> Unit
) {
    val useDarkTheme = when (themeMode) {
        MustWakeThemeMode.SYSTEM -> androidx.compose.foundation.isSystemInDarkTheme()
        MustWakeThemeMode.LIGHT -> false
        MustWakeThemeMode.DARK -> true
    }
    MaterialTheme(
        colorScheme = if (useDarkTheme) DarkColorScheme else LightColorScheme,
        typography = AppTypography,
        content = content
    )
}
