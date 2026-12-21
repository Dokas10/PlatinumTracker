package com.platinumtracker.app.ui.components

import androidx.compose.foundation.background
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.LocalRippleConfiguration
import androidx.compose.material3.RippleConfiguration
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.graphics.Color
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.platinumtracker.app.ui.theme.LocalGameAccents
import com.platinumtracker.app.ui.theme.Black
import com.platinumtracker.app.ui.theme.White
import com.platinumtracker.app.ui.theme.PlatinumDimensions
import com.platinumtracker.app.ui.theme.PlatinumShapes

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PtButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    content: @Composable RowScope.() -> Unit,
) {
    val accent = LocalGameAccents.current
    val gradient = accent.actionGradient.takeIf { enabled }
    val ripple = if (gradient == null) LocalRippleConfiguration.current else RippleConfiguration(color = Black)
    CompositionLocalProvider(LocalRippleConfiguration provides ripple) {
        Button(
            onClick = onClick,
            modifier = modifier.heightIn(min = PlatinumDimensions.touch).then(
                if (gradient == null) Modifier else Modifier.background(gradient, PlatinumShapes.medium),
            ),
            enabled = enabled,
            shape = PlatinumShapes.medium,
            colors = ButtonDefaults.buttonColors(
                containerColor = if (gradient == null) accent.primary else Color.Transparent,
                contentColor = if (gradient == null) accent.onPrimary else White,
            ),
            content = content,
        )
    }
}

@Composable
fun PtOutlinedButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    content: @Composable RowScope.() -> Unit,
) {
    OutlinedButton(
        onClick = onClick,
        modifier = modifier.heightIn(min = PlatinumDimensions.touch),
        enabled = enabled,
        shape = PlatinumShapes.medium,
        content = content,
    )
}
