package com.platinumtracker.app.ui.components

import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.platinumtracker.app.ui.theme.LocalPlatinumColors
import com.platinumtracker.app.ui.theme.PlatinumColors
import com.platinumtracker.app.ui.theme.PlatinumShapes
import com.platinumtracker.app.ui.theme.PlatinumSpacing

enum class PtStatus { UNLOCKED, SUCCESS, WARNING, ERROR, INFO, UNKNOWN }

internal fun PtStatus.colors(palette: PlatinumColors) = when (this) {
    PtStatus.UNLOCKED -> palette.unlocked
    PtStatus.SUCCESS -> palette.success
    PtStatus.WARNING -> palette.warning
    PtStatus.ERROR -> palette.error
    PtStatus.INFO -> palette.info
    PtStatus.UNKNOWN -> palette.unknown
}

@Composable
fun PtStatusChip(label: String, status: PtStatus, modifier: Modifier = Modifier) {
    val colors = status.colors(LocalPlatinumColors.current)
    Surface(
        modifier = modifier,
        color = colors.container,
        contentColor = colors.foreground,
        shape = PlatinumShapes.pill,
    ) {
        Text(
            label,
            Modifier.padding(horizontal = PlatinumSpacing.sm, vertical = PlatinumSpacing.xs),
            style = MaterialTheme.typography.labelLarge,
        )
    }
}
