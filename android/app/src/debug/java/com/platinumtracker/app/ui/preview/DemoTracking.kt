package com.platinumtracker.app.ui.preview

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.platinumtracker.app.ui.components.*
import com.platinumtracker.app.ui.theme.*

@Composable
internal fun ColumnScope.DemoTracking(
    journey: DemoJourney, offline: Boolean, section: Membership, select: (Membership) -> Unit,
    open: (DemoGame) -> Unit, update: (DemoJourney) -> Unit,
) {
    var simulate by remember { mutableStateOf(false) }
    val games = journey.tracked.filterValues { it == section }.keys
    val scheme = MaterialTheme.colorScheme
    androidx.compose.foundation.lazy.LazyColumn(
        Modifier.weight(1f).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(PlatinumSpacing.md),
    ) {
        item {
            Text("Your journeys", style = MaterialTheme.typography.headlineLarge)
            Spacer(Modifier.height(PlatinumSpacing.sm))
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("${journey.active.size} / $ActiveLimit active", style = MaterialTheme.typography.labelLarge)
                repeat(ActiveLimit) { i ->
                    Surface(Modifier.weight(1f).height(6.dp), shape = PlatinumShapes.pill,
                        color = if (i < journey.active.size) scheme.primary else scheme.surfaceContainerHighest) {}
                }
            }
        }
        item {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(PlatinumSpacing.sm)) {
                listOf(Membership.Active, Membership.Paused, Membership.Archived).forEach { state ->
                    DemoChoice(state.name, section == state) { select(state) }
                }
            }
        }
        if (games.isEmpty()) item {
            PtEmptyContent("No ${section.name.lowercase()} journeys", when (section) {
                Membership.Active -> "Track a game from Library or resume a journey."
                Membership.Paused -> "Journeys you pause will appear here."
                else -> "Only journeys with a verified 100% milestone can be archived."
            })
        }
        games.forEach { game ->
            item(key = game.appId) {
                JourneyRow(game, journey, offline, { open(game) }, update)
            }
        }
        if (section == Membership.Active && !offline) item {
            TextButton({ simulate = !simulate }) {
                Text(if (simulate) "Close simulation" else "Simulate full capacity")
            }
            if (simulate) SlotPreview()
        }
    }
}

@Composable
private fun JourneyRow(
    game: DemoGame, journey: DemoJourney, offline: Boolean, open: () -> Unit, update: (DemoJourney) -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val accent = gameAccents(game.appId, scheme.background == DarkColorScheme.background)
    val ratio = game.earned.toFloat() / game.total
    CompositionLocalProvider(LocalGameAccents provides accent) {
        Card(
            modifier = Modifier.fillMaxWidth().ptCardOutline(), shape = PlatinumShapes.large,
            colors = CardDefaults.cardColors(containerColor = scheme.surface, contentColor = scheme.onSurface),
        ) {
            // Let the actual wrapped button and labels determine the card height.
            val largeText = LocalDensity.current.fontScale > 1.3f
            Box(Modifier.fillMaxWidth()) {
                if (!largeText) {
                    Box(Modifier.matchParentSize()) {
                        DemoLandscape(game, Modifier.fillMaxWidth(.28f).fillMaxHeight().clipToBounds())
                    }
                }
                Column(Modifier.align(Alignment.TopEnd).fillMaxWidth(if (largeText) 1f else .72f)
                    .padding(horizontal = 12.dp).padding(bottom = 12.dp)) {
                    if (largeText) DemoLandscape(game, Modifier.fillMaxWidth().height(80.dp).clipToBounds())
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(game.title, Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
                        JourneyMenu(game, journey, offline, update)
                    }
                    if (journey.pin == game && game in journey.active) Text("Pinned", style = MaterialTheme.typography.labelMedium)
                    FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text("${game.earned}/${game.total} achievements", Modifier.align(Alignment.CenterVertically),
                            style = MaterialTheme.typography.labelMedium, color = scheme.onSurfaceVariant)
                        Text("${100 * game.earned / game.total}%", color = accent.primary,
                            style = MaterialTheme.typography.titleMedium)
                    }
                    LinearProgressIndicator(progress = { ratio }, modifier = Modifier.fillMaxWidth().padding(vertical = 10.dp),
                        color = accent.progress, trackColor = accent.track)
                    if (game.historical) {
                        Text("Previous set · 100% verified", Modifier.padding(bottom = 8.dp),
                            style = MaterialTheme.typography.labelMedium)
                    }
                    PtButton(open, Modifier.fillMaxWidth().semantics { onClick(label = "Continue ${game.title}", action = null) }) { Text("Continue") }
                }
            }
        }
    }
}

@Composable
private fun JourneyMenu(game: DemoGame, journey: DemoJourney, offline: Boolean, update: (DemoJourney) -> Unit) {
    var show by remember { mutableStateOf(false) }
    val state = journey.tracked.getValue(game)
    Box {
        IconButton({ show = true }, Modifier.semantics { contentDescription = "Manage ${game.title}" }) {
            val ink = LocalContentColor.current
            Canvas(Modifier.size(24.dp)) {
                for (i in -1..1) drawCircle(ink, 2.dp.toPx(), center + Offset(i * 7.dp.toPx(), 0f))
            }
        }
        DropdownMenu(show, { show = false }) {
            if (state == Membership.Active) {
                val pinned = journey.pin == game
                DropdownMenuItem(text = { Text(if (pinned) "Unpin from Home" else "Pin to Home") }, onClick = {
                    show = false
                    update(journey.copy(pin = if (pinned) null else game))
                })
            }
            if (offline) DropdownMenuItem(text = { Text("Reconnect to change tracking") }, enabled = false, onClick = {})
            Membership.entries.forEach { next ->
                val changed = journey.change(game, next)
                if (changed != journey) {
                    val label = when (next) {
                        Membership.Active -> "Resume journey"
                        Membership.Paused -> "Pause"
                        Membership.Archived -> "Archive"
                        Membership.Untracked -> "Remove and keep progress"
                    }
                    DropdownMenuItem(text = { Text(label) }, enabled = !offline, onClick = {
                        show = false
                        update(changed)
                    })
                }
            }
        }
    }
}
