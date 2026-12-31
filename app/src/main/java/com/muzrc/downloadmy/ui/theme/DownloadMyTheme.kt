package com.muzrc.downloadmy.ui.theme

import android.app.Activity
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat

@Immutable
data class DownloadMyExtendedColors(
    val success: Color,
    val warning: Color,
    val danger: Color,
    val info: Color,
    val cardBorder: Color,
    val surfaceElevated: Color
)

private val CyberSapphireColorScheme = darkColorScheme(
    primary = Color(0xFF38BDF8),
    onPrimary = Color(0xFF062033),
    primaryContainer = Color(0xFF0E3A5D),
    onPrimaryContainer = Color(0xFFE0F2FE),
    secondary = Color(0xFF0EA5E9),
    onSecondary = Color(0xFF041C2C),
    secondaryContainer = Color(0xFF152946),
    onSecondaryContainer = Color(0xFFBAE6FD),
    background = Color(0xFF0B1221),
    onBackground = Color(0xFFF1F5F9),
    surface = Color(0xFF121D33),
    onSurface = Color(0xFFF1F5F9),
    surfaceVariant = Color(0xFF1B2B48),
    onSurfaceVariant = Color(0xFFA8BCD8),
    outline = Color(0xFF2B4166),
    error = Color(0xFFF87171),
    onError = Color(0xFF3B0A0A)
)

private val SoftDayColorScheme = lightColorScheme(
    primary = Color(0xFF0284C7),
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFFE0F2FE),
    onPrimaryContainer = Color(0xFF082F49),
    secondary = Color(0xFF0369A1),
    onSecondary = Color(0xFFFFFFFF),
    secondaryContainer = Color(0xFFE2ECF7),
    onSecondaryContainer = Color(0xFF0F172A),
    background = Color(0xFFF4F7FB),
    onBackground = Color(0xFF0F172A),
    surface = Color(0xFFFFFFFF),
    onSurface = Color(0xFF0F172A),
    surfaceVariant = Color(0xFFE8EFF7),
    onSurfaceVariant = Color(0xFF475569),
    outline = Color(0xFFCBD5E1),
    error = Color(0xFFDC2626),
    onError = Color(0xFFFFFFFF)
)

private val DarkExtendedColors = DownloadMyExtendedColors(
    success = Color(0xFF34D399),
    warning = Color(0xFFFBBF24),
    danger = Color(0xFFF87171),
    info = Color(0xFF38BDF8),
    cardBorder = Color(0xFF223557),
    surfaceElevated = Color(0xFF172540)
)

private val LightExtendedColors = DownloadMyExtendedColors(
    success = Color(0xFF059669),
    warning = Color(0xFFD97706),
    danger = Color(0xFFDC2626),
    info = Color(0xFF0284C7),
    cardBorder = Color(0xFFD7E2EE),
    surfaceElevated = Color(0xFFF8FAFC)
)

val LocalDownloadMyColors = staticCompositionLocalOf { DarkExtendedColors }

@Composable
fun DownloadMyTheme(
    darkTheme: Boolean,
    content: @Composable () -> Unit
) {
    val colorScheme = if (darkTheme) CyberSapphireColorScheme else SoftDayColorScheme
    val extended = if (darkTheme) DarkExtendedColors else LightExtendedColors

    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val window = (view.context as? Activity)?.window ?: return@SideEffect
            val insetsController = WindowCompat.getInsetsController(window, view)
            insetsController.isAppearanceLightStatusBars = !darkTheme
            insetsController.isAppearanceLightNavigationBars = !darkTheme
        }
    }

    CompositionLocalProvider(LocalDownloadMyColors provides extended) {
        MaterialTheme(
            colorScheme = colorScheme,
            content = content
        )
    }
}
