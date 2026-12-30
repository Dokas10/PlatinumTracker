package com.platinumtracker.app.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import com.platinumtracker.app.ui.theme.*

@Composable
internal fun PtChoice(label: String, chosen: Boolean, gameTab: Boolean = false, action: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val accent = LocalGameAccents.current
    Surface(
        modifier = Modifier.clip(PlatinumShapes.pill).selectable(chosen, role = Role.Tab, onClick = action),
        shape = PlatinumShapes.pill,
        color = if (chosen) scheme.surfaceContainerHighest else scheme.background,
    ) {
        Column(
            Modifier.defaultMinSize(minWidth = PlatinumDimensions.touch, minHeight = PlatinumDimensions.touch)
                .padding(horizontal = PlatinumSpacing.sm),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            Text(label, color = scheme.onSurface, style = MaterialTheme.typography.labelLarge)
            if (chosen) {
                Canvas(Modifier.width(PlatinumDimensions.icon).height(PlatinumDimensions.selectedIndicator)) {
                    drawRect(if (gameTab) accent.progress else scheme.primary)
                }
            }
        }
    }
}
