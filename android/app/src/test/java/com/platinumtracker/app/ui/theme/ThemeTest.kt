package com.platinumtracker.app.ui.theme

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import com.platinumtracker.app.core.preferences.ThemeMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ThemeTest {
    private fun contrast(a: Color, b: Color, minimum: Double = 4.5) {
        val x = a.luminance()
        val y = b.luminance()
        val ratio = (maxOf(x, y) + 0.05) / (minOf(x, y) + 0.05)
        assertTrue("Ratio $ratio below $minimum for $a and $b", ratio >= minimum)
    }

    @Test
    fun resolutionAndContrast() {
        for (dark in listOf(false, true)) {
            assertEquals(dark, ThemeMode.SYSTEM.useDark(dark))
            assertTrue(ThemeMode.DARK.useDark(dark))
            assertTrue(!ThemeMode.LIGHT.useDark(dark))
            val statuses = if (dark) DarkStatuses else LightStatuses
            with(if (dark) DarkColorScheme else LightColorScheme) {
                contrast(onPrimary, primary)
                contrast(onPrimaryContainer, primaryContainer)
                contrast(onSecondary, secondary)
                contrast(onSecondaryContainer, secondaryContainer)
                contrast(onTertiary, tertiary)
                contrast(onTertiaryContainer, tertiaryContainer)
                contrast(onBackground, background)
                contrast(onSurface, surface)
                contrast(onSurfaceVariant, surfaceVariant)
                contrast(onError, error)
                contrast(onErrorContainer, errorContainer)
                contrast(inverseOnSurface, inverseSurface)
                contrast(inversePrimary, inverseSurface)
                contrast(onSurface, surfaceContainerHighest)
                contrast(outline, surface, 3.0)
                for (id in listOf(null, 620, 413150, 1145360, 105600)) {
                    val accent = gameAccents(id, dark)
                    contrast(accent.onPrimary, accent.primary)
                    contrast(accent.primary, surface, 3.0)
                    contrast(accent.detail, surface, 3.0)
                }
            }
            val palette = platinumPalette(dark)
            val global = gameAccents(null, dark)
            contrast(statuses.success.foreground, statuses.success.container, 7.0)
            val gradients = listOf(palette.actionStops) + gameActionStops.values
            for ((a, b) in gradients.flatMap { it.zipWithNext() }) {
                for (step in 0..256) {
                    val t = step / 256f
                    val fill = Color(
                        a.red + (b.red - a.red) * t,
                        a.green + (b.green - a.green) * t,
                        a.blue + (b.blue - a.blue) * t,
                    )
                    contrast(Color.White, fill)
                }
            }
            contrast(global.progress, global.track, 3.0)
            assertTrue(global.actionGradient != null)
            for (id in listOf(620, 413150, 1145360, 105600)) {
                val game = gameAccents(id, dark)
                assertEquals(2, gameActionStops.getValue(id).size)
                assertEquals(androidx.compose.ui.graphics.Brush.horizontalGradient(gameActionStops.getValue(id)), game.actionGradient)
                contrast(game.progress, game.track, 3.0)
            }
            with(statuses) {
                for (status in listOf(unlocked, success, warning, error, info, unknown)) {
                    contrast(status.foreground, status.container)
                }
            }
            assertEquals(gameAccents(null, dark), gameAccents(-1, dark))
        }
    }
}
