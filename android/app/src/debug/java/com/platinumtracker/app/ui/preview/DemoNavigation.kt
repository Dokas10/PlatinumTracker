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

@Suppress("DEPRECATION")
@Composable
internal fun DemoSystemBars(mode: ThemeMode) {
    val window = LocalActivity.current?.window ?: return
    val view = LocalView.current
    val dark = mode.useDark(androidx.compose.foundation.isSystemInDarkTheme())
    val canvas = MaterialTheme.colorScheme.background
    // PlatinumTrackerTheme handles status icons. Match the lower safe inset as well.
    DisposableEffect(window, view, dark, canvas) {
        val controller = WindowCompat.getInsetsController(window, view)
        val oldLight = controller.isAppearanceLightNavigationBars
        val oldColor = window.navigationBarColor
        window.navigationBarColor = canvas.toArgb()
        controller.isAppearanceLightNavigationBars = !dark
        onDispose {
            window.navigationBarColor = oldColor
            controller.isAppearanceLightNavigationBars = oldLight
        }
    }
}

@Composable
internal fun HomeBrand(modifier: Modifier) {
    val color = MaterialTheme.colorScheme.primary
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        Canvas(Modifier.size(28.dp)) {
            scale(size.width / 24f, pivot = Offset.Zero) {
                val crest = Path().apply {
                    moveTo(1f, 20f); lineTo(9f, 5f); lineTo(12f, 10f)
                    lineTo(15f, 6f); lineTo(23f, 20f); lineTo(17f, 20f)
                    lineTo(14f, 14f); lineTo(10f, 20f); close()
                }
                drawPath(crest, color)
                drawCircle(color, 1.6f, Offset(17f, 2f))
            }
        }
        Spacer(Modifier.width(PlatinumSpacing.sm))
        Column {
            Text("Platinum Tracker", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
            Text("Synthetic demo", style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
internal fun HomeAvatar() {
    Surface(shape = PlatinumShapes.pill, color = MaterialTheme.colorScheme.primaryContainer) {
        Box(Modifier.size(36.dp), contentAlignment = Alignment.Center) {
            Text("N", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
        }
    }
}

@Composable
internal fun DemoNavigation(page: Destination, select: (Destination) -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val large = LocalDensity.current.fontScale > 1.3f && LocalConfiguration.current.screenWidthDp < 560
    val navigation = lerp(scheme.background, scheme.surfaceContainer, 0.55f)
    Surface(color = navigation, shadowElevation = 2.dp) {
        FlowRow(Modifier.fillMaxWidth().selectableGroup(), maxItemsInEachRow = if (large) 2 else 4) {
            Destination.entries.forEach { dest ->
                val selected = page == dest
                val ink = if (selected) scheme.primary else scheme.onSurfaceVariant
                Column(
                    Modifier.weight(1f).selectable(selected, role = Role.Tab) { select(dest) }
                        .heightIn(min = PlatinumDimensions.touch).padding(vertical = PlatinumSpacing.sm),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(PlatinumSpacing.xs),
                ) {
                    Surface(
                        shape = PlatinumShapes.pill,
                        color = if (selected) scheme.primary else Color.Transparent,
                    ) {
                        Box(Modifier.size(52.dp, 30.dp), contentAlignment = Alignment.Center) {
                            NavigationSymbol(dest, if (selected) scheme.onPrimary else ink)
                        }
                    }
                    Text(dest.name, color = ink, style = MaterialTheme.typography.labelMedium,
                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium)
                }
            }
        }
    }
}

@Composable
private fun NavigationSymbol(dest: Destination, ink: Color) {
    Canvas(Modifier.size(PlatinumDimensions.icon)) {
        scale(size.width / 24f, pivot = Offset.Zero) {
            val stroke = Stroke(width = 1.8f, cap = StrokeCap.Round, join = StrokeJoin.Round)
            val path = Path()
            when (dest) {
                Destination.Home -> with(path) {
                    moveTo(3f, 10f); lineTo(12f, 2.5f); lineTo(21f, 10f); lineTo(21f, 21f)
                    lineTo(15f, 21f); lineTo(15f, 14f); lineTo(9f, 14f); lineTo(9f, 21f)
                    lineTo(3f, 21f); close()
                }
                Destination.Library -> {
                    with(path) {
                        moveTo(7f, 5f); lineTo(17f, 5f)
                        cubicTo(21f, 5f, 22f, 12f, 22f, 17f)
                        cubicTo(22f, 21f, 19f, 20f, 16f, 16f)
                        lineTo(8f, 16f)
                        cubicTo(5f, 20f, 2f, 21f, 2f, 17f)
                        cubicTo(2f, 12f, 3f, 5f, 7f, 5f)
                        moveTo(6f, 11f); lineTo(10f, 11f); moveTo(8f, 9f); lineTo(8f, 13f)
                    }
                    drawCircle(ink, 1.1f, Offset(15f, 12f))
                    drawCircle(ink, 1.1f, Offset(18f, 10f))
                }
                Destination.Tracking -> {
                    drawCircle(ink, 9.5f, Offset(12f, 12f), style = stroke)
                    drawCircle(ink, 5.5f, Offset(12f, 12f), style = stroke)
                    drawCircle(ink, 2f, Offset(12f, 12f))
                }
                Destination.Profile -> {
                    drawCircle(ink, 4f, Offset(12f, 7f), style = stroke)
                    path.moveTo(4f, 21f); path.cubicTo(4f, 11f, 20f, 11f, 20f, 21f)
                }
            }
            drawPath(path, ink, style = stroke)
        }
    }
}
