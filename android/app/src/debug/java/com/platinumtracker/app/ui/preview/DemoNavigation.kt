package com.platinumtracker.app.ui.preview

import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import com.platinumtracker.app.core.preferences.ThemeMode
import com.platinumtracker.app.ui.theme.*

import com.platinumtracker.app.ui.auth.Brand

@Composable
internal fun HomeBrand(modifier: Modifier) = Brand(modifier, "Synthetic demo")

@Composable
internal fun HomeAvatar() {
    Surface(shape = PlatinumShapes.pill, color = MaterialTheme.colorScheme.primaryContainer) {
        Box(Modifier.size(36.dp), contentAlignment = Alignment.Center) {
            Text("N", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
        }
    }
}
