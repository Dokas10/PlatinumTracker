package com.platinumtracker.app.ui.theme

import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color

data class GameAccents(
    val primary: Color,
    val onPrimary: Color,
    val detail: Color,
    val track: Color,
    val progress: Color = primary,
    val actionGradient: Brush? = null,
)

internal val gameActionStops = mapOf(
    1145360 to listOf(Color(0xFFC24135), Color(0xFF800020)),
    620 to listOf(Color(0xFF087E9B), Color(0xFF164E63)),
    413150 to listOf(Color(0xFF34834A), Color(0xFF14532D)),
    105600 to listOf(Color(0xFF9333EA), Color(0xFF4C1D95)),
)

private val gameActions = gameActionStops.mapValues { (_, stops) -> Brush.horizontalGradient(stops) }

fun gameAccents(appId: Int?, dark: Boolean): GameAccents = with(platinumPalette(dark)) {
    val colors = when (appId) {
        1145360 -> if (dark) GameAccents(Coral, Ink, Gold, elevated) else GameAccents(Ruby, White, Ochre, elevated)
        620 -> if (dark) GameAccents(Cyan, Ink, Orange, elevated) else GameAccents(Teal, White, Rust, elevated)
        413150 -> if (dark) GameAccents(Mint, Ink, Gold, elevated) else GameAccents(Pine, White, Ochre, elevated)
        105600 -> if (dark) GameAccents(Lilac, Ink, Mint, elevated) else GameAccents(Purple, White, Pine, elevated)
        else -> return@with GameAccents(primary, onPrimary, progress, if (dark) elevated else White, progress, actionGradient)
    }
    colors.copy(actionGradient = gameActions.getValue(requireNotNull(appId)))
}

val LocalGameAccents = staticCompositionLocalOf { gameAccents(null, false) }
