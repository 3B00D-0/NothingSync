package com.nothingsync.app.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

object NothingColors {
    val Background = Color(0xFF0A0A0A)
    val CardSurface = Color(0xFF161616)
    val CardElevated = Color(0xFF1E1E1E)
    val Border = Color(0xFF2A2A2A)
    val BorderStrong = Color(0xFF3D3D3D)
    val TextPrimary = Color(0xFFFFFFFF)
    val TextSecondary = Color(0xFF9E9E9E)
    val TextMuted = Color(0xFF6B6B6B)
    val NothingRed = Color(0xFFD71921)
    val NothingRedDim = Color(0x33D71921)
    val StatusGreen = Color(0xFF22C55E)
    val StatusGreenDim = Color(0x2622C55E)
    val StatusAmber = Color(0xFFF59E0B)
}

private val NothingDarkColorScheme = darkColorScheme(
    primary = NothingColors.NothingRed,
    onPrimary = NothingColors.TextPrimary,
    secondary = NothingColors.TextPrimary,
    onSecondary = NothingColors.Background,
    background = NothingColors.Background,
    onBackground = NothingColors.TextPrimary,
    surface = NothingColors.CardSurface,
    onSurface = NothingColors.TextPrimary,
    surfaceVariant = NothingColors.CardElevated,
    onSurfaceVariant = NothingColors.TextSecondary,
    outline = NothingColors.Border,
    error = NothingColors.NothingRed
)

val NothingTypography = Typography(
    headlineMedium = TextStyle(
        fontFamily = FontFamily.Monospace,
        fontWeight = FontWeight.Bold,
        fontSize = 20.sp,
        letterSpacing = 2.sp,
        color = NothingColors.TextPrimary
    ),
    titleMedium = TextStyle(
        fontFamily = FontFamily.Monospace,
        fontWeight = FontWeight.SemiBold,
        fontSize = 14.sp,
        letterSpacing = 1.4.sp,
        color = NothingColors.TextPrimary
    ),
    titleSmall = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 15.sp,
        color = NothingColors.TextPrimary
    ),
    bodyMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Normal,
        fontSize = 13.sp,
        lineHeight = 18.sp,
        color = NothingColors.TextSecondary
    ),
    labelMedium = TextStyle(
        fontFamily = FontFamily.Monospace,
        fontWeight = FontWeight.Medium,
        fontSize = 11.sp,
        letterSpacing = 1.1.sp,
        color = NothingColors.TextSecondary
    ),
    labelSmall = TextStyle(
        fontFamily = FontFamily.Monospace,
        fontWeight = FontWeight.SemiBold,
        fontSize = 10.sp,
        letterSpacing = 0.9.sp,
        color = NothingColors.TextPrimary
    )
)

@Composable
fun NothingSyncTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = NothingDarkColorScheme,
        typography = NothingTypography,
        content = content
    )
}
