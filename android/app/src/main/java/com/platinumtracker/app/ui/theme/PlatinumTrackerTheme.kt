package com.platinumtracker.app.ui.theme

import androidx.activity.compose.LocalActivity
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import com.platinumtracker.app.core.preferences.ThemeMode

fun ThemeMode.useDark(systemDark: Boolean): Boolean = when (this) {
    ThemeMode.SYSTEM -> systemDark
    ThemeMode.DARK -> true
    ThemeMode.LIGHT -> false
}

@Composable
fun PlatinumTrackerTheme(
    mode: ThemeMode = ThemeMode.SYSTEM,
    gameId: Int? = null,
    content: @Composable () -> Unit,
) {
    val dark = mode.useDark(isSystemInDarkTheme())
    val palette = platinumPalette(dark)
    ThemeStatusBar(dark, palette.background)
    CompositionLocalProvider(
        LocalCardGradient provides palette.gradient,
        LocalPlatinumColors provides palette.statuses,
        LocalGameAccents provides gameAccents(gameId, dark),
    ) {
        MaterialTheme(
            colorScheme = palette.scheme,
            typography = PlatinumTypography,
            shapes = PlatinumShapes.material,
            content = content,
        )
    }
}

internal val LocalCardGradient = androidx.compose.runtime.staticCompositionLocalOf { CrimsonGold.gradient }

@Suppress("DEPRECATION")
@Composable
private fun ThemeStatusBar(dark: Boolean, canvas: Color) {
    val window = LocalActivity.current?.window ?: return
    val view = LocalView.current
    DisposableEffect(window, view, dark, canvas) {
        val controller = WindowCompat.getInsetsController(window, view)
        val oldLight = controller.isAppearanceLightStatusBars
        val oldColor = window.statusBarColor
        // Newer edge-to-edge windows show the gallery canvas behind the icons.
        window.statusBarColor = canvas.toArgb()
        controller.isAppearanceLightStatusBars = !dark
        onDispose {
            controller.isAppearanceLightStatusBars = oldLight
            window.statusBarColor = oldColor
        }
    }
}
