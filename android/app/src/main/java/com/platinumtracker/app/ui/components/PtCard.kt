package com.platinumtracker.app.ui.components

import android.graphics.ComposeShader
import android.graphics.LinearGradient
import android.graphics.PorterDuff
import android.graphics.Shader
import androidx.compose.foundation.border
import androidx.compose.runtime.remember
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.toArgb
import com.platinumtracker.app.ui.theme.LocalCardGradient
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.platinumtracker.app.ui.theme.PlatinumDimensions
import com.platinumtracker.app.ui.theme.PlatinumShapes

@Composable
internal fun Modifier.ptCardOutline(): Modifier {
    val colors = LocalCardGradient.current
    val border = remember(colors) { FadingOutline(colors) }
    return border(PlatinumDimensions.cardBorder, border, PlatinumShapes.large)
}

@Composable
fun PtCard(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Card(
        modifier = modifier.ptCardOutline(),
        shape = PlatinumShapes.large,
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainer,
            contentColor = MaterialTheme.colorScheme.onSurface,
        ),
    ) {
        Spacer(Modifier.height(PlatinumDimensions.cardTopInset))
        Column(Modifier.padding(PlatinumDimensions.inset), content = content)
    }
}

// Mask the horizontal color shader, never the card layer or its contents.
private class FadingOutline(colors: List<Color>) : ShaderBrush() {
    private val stops = colors.map { it.toArgb() }.toIntArray()

    override fun createShader(size: Size): Shader {
        val hues = LinearGradient(
            0f, 0f, size.width, 0f, stops, null, Shader.TileMode.CLAMP,
        )
        // Evenly spaced stops at 0%, 25%, 50%, 75% and 100% of this card's height.
        val opacity = LinearGradient(
            0f, 0f, 0f, size.height,
            floatArrayOf(1f, 0.65f, 0.30f, 0.10f, 0f)
                .map { Color.White.copy(alpha = it).toArgb() }.toIntArray(),
            null, Shader.TileMode.CLAMP,
        )
        return ComposeShader(hues, opacity, PorterDuff.Mode.DST_IN)
    }
}
