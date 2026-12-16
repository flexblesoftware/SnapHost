package com.snaphost.pro.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

object SnapHostColors {
    val DarkCanvas = Color(0xFF07070B)
    val DarkCard = Color(0xFF101018)
    val DarkCardElevated = Color(0xFF161622)
    val DarkBorder = Color(0xFF1E1E2E)
    val DarkTextPrimary = Color(0xFFF4F4F6)
    val DarkTextSecondary = Color(0xFFA1A1B5)

    val LightCanvas = Color(0xFFF8FAFC)
    val LightCard = Color(0xFFFFFFFF)
    val LightCardElevated = Color(0xFFF1F5F9)
    val LightBorder = Color(0xFFE2E8F0)
    val LightTextPrimary = Color(0xFF0F172A)
    val LightTextSecondary = Color(0xFF475569)

    val Indigo = Color(0xFF6366F1)
    val IndigoSoft = Color(0xFF818CF8)
    val Emerald = Color(0xFF10B981)
    val Rose = Color(0xFFF43F5E)
    val Amber = Color(0xFFF59E0B)
}

private val DarkColors = darkColorScheme(
    primary = SnapHostColors.Indigo,
    onPrimary = Color.White,
    secondary = SnapHostColors.IndigoSoft,
    background = SnapHostColors.DarkCanvas,
    onBackground = SnapHostColors.DarkTextPrimary,
    surface = SnapHostColors.DarkCard,
    onSurface = SnapHostColors.DarkTextPrimary,
    surfaceVariant = SnapHostColors.DarkCardElevated,
    onSurfaceVariant = SnapHostColors.DarkTextSecondary,
    outline = SnapHostColors.DarkBorder,
    error = SnapHostColors.Rose,
    onError = Color.White
)

private val LightColors = lightColorScheme(
    primary = Color(0xFF4F46E5),
    onPrimary = Color.White,
    secondary = SnapHostColors.Indigo,
    background = SnapHostColors.LightCanvas,
    onBackground = SnapHostColors.LightTextPrimary,
    surface = SnapHostColors.LightCard,
    onSurface = SnapHostColors.LightTextPrimary,
    surfaceVariant = SnapHostColors.LightCardElevated,
    onSurfaceVariant = SnapHostColors.LightTextSecondary,
    outline = SnapHostColors.LightBorder,
    error = Color(0xFFE11D48),
    onError = Color.White
)

@Composable
fun SnapHostTheme(
    darkTheme: Boolean,
    content: @Composable () -> Unit
) {
    MaterialTheme(
        colorScheme = if (darkTheme) DarkColors else LightColors,
        content = content
    )
}
