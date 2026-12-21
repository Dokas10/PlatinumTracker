package com.platinumtracker.app.ui.preview

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.semantics.Role
import com.platinumtracker.app.ui.components.*
import com.platinumtracker.app.ui.theme.*

@Composable
internal fun DemoChoice(label: String, chosen: Boolean, gameTab: Boolean = false, action: () -> Unit) {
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

// Original geometric landscape. Decorative only, with no external assets.
@Composable
internal fun DemoVista(modifier: Modifier) {
    val accent = LocalGameAccents.current
    val base = MaterialTheme.colorScheme.surface
    Canvas(modifier) {
        val w = size.width
        val h = size.height
        val star = Offset(w * .68f, h * .44f)
        drawRect(Brush.radialGradient(listOf(accent.detail, accent.primary, base), star, w * .67f))
        drawCircle(accent.detail, h * .29f, star)
        repeat(3) { drawCircle(base.copy(alpha = .4f), h * (.31f + it * .055f), star, style = androidx.compose.ui.graphics.drawscope.Stroke(h * .006f)) }
        repeat(34) { i ->
            drawCircle(accent.onPrimary, h * .006f, Offset(w * ((i * 43) % 97) / 97, h * ((i * 17) % 41) / 70))
        }
        listOf(
            listOf(.34f, .52f, .22f, .57f, .31f, .62f, .48f, .69f, .4f),
            listOf(.64f, .39f, .72f, .54f, .79f, .73f, .59f, .82f, .56f),
            listOf(.55f, .69f, .58f, .83f, .76f, .9f, .78f, .67f, .49f),
        ).forEachIndexed { index, heights ->
            val ridge = Path().apply {
                moveTo(0f, h)
                heights.forEachIndexed { i, y -> lineTo(w * i / heights.lastIndex, h * y) }
                lineTo(w, h)
                close()
            }
            drawPath(ridge, base.copy(alpha = .35f + .3f * index))
        }
    }
}

@Composable
internal fun DemoActions(item: DemoGame, journey: DemoJourney, offline: Boolean, update: (DemoJourney) -> Unit) {
    val state = journey.tracked[item] ?: Membership.Untracked
    PtSectionHeader("Tracking · ${state.name}")
    if (offline) Text("Reconnect to change tracking.")
    if (state == Membership.Active) {
        PtButton({
            update(journey.copy(pin = if (journey.pin == item) null else item))
        }) { Text(if (journey.pin == item) "Unpin from Home" else "Pin to Home") }
        PtOutlinedButton({ update(journey.change(item, Membership.Paused)) }, enabled = !offline) { Text("Pause") }
    } else {
        PtButton({ update(journey.change(item, Membership.Active)) }, enabled = !offline && journey.active.size < ActiveLimit) {
            Text(if (state == Membership.Untracked) "Start tracking" else "Resume journey")
        }
    }
    if (state == Membership.Active || state == Membership.Paused) {
        if (item.historical) {
            PtOutlinedButton({ update(journey.change(item, Membership.Archived)) }, enabled = !offline) { Text("Archive") }
        } else Text("Archive requires a previous verified 100% milestone.")
    }
    if (state != Membership.Untracked) {
        PtOutlinedButton({ update(journey.change(item, Membership.Untracked)) }, enabled = !offline) {
            Text("Remove and keep progress")
        }
    }
}

@Composable
internal fun SlotPreview() {
    var example by remember { mutableStateOf(SlotExample()) }
    PtCard(Modifier.fillMaxWidth()) {
        PtSectionHeader("Five-slot simulation")
        Text("Independent example only. The pilot has four games. Pause a slot before adding another journey.")
        Text("${example.occupied.size} / $ActiveLimit active")
        FlowRow(horizontalArrangement = Arrangement.spacedBy(PlatinumSpacing.sm)) {
            example.occupied.forEach { slot ->
                PtOutlinedButton({ example = example.pause(slot) }) { Text("Pause #$slot") }
            }
        }
        PtButton({ example = example.activate(6) }, enabled = example.occupied.size < ActiveLimit && 6 !in example.occupied) {
            Text(if (6 in example.occupied) "Journey #6 active" else "Activate #6")
        }
        PtOutlinedButton({ example = SlotExample() }) { Text("Reset simulation") }
    }
}
