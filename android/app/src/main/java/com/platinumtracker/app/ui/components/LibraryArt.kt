package com.platinumtracker.app.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Path
import com.platinumtracker.app.ui.theme.*

// Deterministic poster illustrations for titles without a pilot palette.
@Composable
internal fun LibraryArt(title: String, modifier: Modifier) {
    val seed = title.hashCode().ushr(1)
    val colors = DarkColorScheme
    val sky = listOf(colors.primary, colors.secondary, colors.tertiary, LightColorScheme.primary)
    Canvas(modifier) {
        val w = size.width
        val h = size.height
        val light = sky[(seed ushr 8) % sky.size]
        val sun = Offset(w * (.22f + seed % 55 / 100f), h * .41f)
        drawRect(Brush.radialGradient(listOf(light, colors.background), sun, w * .73f))
        repeat(23) { i ->
            drawCircle(colors.onSurface, h * .007f, Offset(w * ((i * 13 + seed % 71) % 97) / 97, h * ((i * 17) % 57) / 100))
        }
        val radius = h * (.14f + seed % 13 / 100f)
        drawCircle(colors.onSurface, radius, sun)
        if (seed % 3 == 0) drawCircle(light, radius * .9f, sun + Offset(radius * .35f, -radius * .15f))
        repeat(3) { layer ->
            val ridge = Path().apply {
                moveTo(0f, h)
                for (i in 0..10) {
                    val elevation = (seed ushr ((i + layer * 3) % 24)) % 32
                    val top = h * (.32f + layer * .19f + elevation / 100f)
                    if (seed % 3 == 1 && i > 0) lineTo(w * (i - 1) / 10, top)
                    lineTo(w * i / 10, top)
                }
                lineTo(w, h)
                close()
            }
            drawPath(ridge, colors.background.copy(alpha = .4f + layer * .3f))
        }
    }
}
