package com.chira.launch.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

val ChiraEmerald = Color(0xFF10B981)
val ChiraEmeraldDark = Color(0xFF059669)
val ObsidianBg = Color(0xFF0B0F14)
val ObsidianSurface = Color(0xFF111720)
val ObsidianSurfaceVariant = Color(0xFF171F2B)
val ObsidianBorder = Color(0xFF243041)

val SlateLightBg = Color(0xFFF5F7FA)
val SlateLightSurface = Color(0xFFFFFFFF)
val SlateLightVariant = Color(0xFFEEF2F6)
val SlateLightBorder = Color(0xFFDCE3EC)

private val DarkColors = darkColorScheme(
    primary = ChiraEmerald,
    onPrimary = Color(0xFF032018),
    secondary = Color(0xFF34D399),
    background = ObsidianBg,
    onBackground = Color(0xFFF1F5F9),
    surface = ObsidianSurface,
    onSurface = Color(0xFFF1F5F9),
    surfaceVariant = ObsidianSurfaceVariant,
    onSurfaceVariant = Color(0xFF94A3B8),
    outline = ObsidianBorder,
    error = Color(0xFFEF4444)
)

private val LightColors = lightColorScheme(
    primary = ChiraEmeraldDark,
    onPrimary = Color.White,
    secondary = ChiraEmerald,
    background = SlateLightBg,
    onBackground = Color(0xFF0F172A),
    surface = SlateLightSurface,
    onSurface = Color(0xFF0F172A),
    surfaceVariant = SlateLightVariant,
    onSurfaceVariant = Color(0xFF475569),
    outline = SlateLightBorder,
    error = Color(0xFFDC2626)
)

private val ChiraTypography = Typography(
    headlineMedium = TextStyle(fontSize = 24.sp, lineHeight = 30.sp, fontWeight = FontWeight.Bold),
    titleMedium = TextStyle(fontSize = 16.sp, lineHeight = 22.sp, fontWeight = FontWeight.SemiBold),
    bodyMedium = TextStyle(fontSize = 14.sp, lineHeight = 20.sp, fontWeight = FontWeight.Normal),
    labelMedium = TextStyle(fontSize = 12.sp, lineHeight = 16.sp, fontWeight = FontWeight.Medium)
)

@Composable
fun ChiraLaunchTheme(
    darkTheme: Boolean = true,
    content: @Composable () -> Unit
) {
    MaterialTheme(
        colorScheme = if (darkTheme) DarkColors else LightColors,
        typography = ChiraTypography,
        content = content
    )
}
