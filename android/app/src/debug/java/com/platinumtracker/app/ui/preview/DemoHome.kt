package com.platinumtracker.app.ui.preview

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.platinumtracker.app.ui.components.*
import com.platinumtracker.app.ui.theme.*

@Composable
internal fun DemoHome(
    journey: DemoJourney,
    open: (DemoGame) -> Unit,
    library: () -> Unit,
    update: (DemoJourney) -> Unit,
) {
    val game = journey.featured
    Column {
        Text("Welcome back, Nova", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
        Text("Continue your journey", style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    if (game == null) {
        PtEmptyContent("Start a journey", "Choose a supported game.") {
            PtButton(library) { Text("Open Library") }
        }
        return
    }

    JourneyCover(game, compact = false) { open(game) }
    key(game) { Recommendation(game, journey, update) }
    val others = journey.otherActive
    if (others.isNotEmpty()) {
        PtSectionHeader("Your Active Journeys")
        LazyRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(PlatinumSpacing.sm)) {
            items(others, key = { it.appId }) { item ->
                JourneyCover(item, compact = true) { open(item) }
            }
        }
    }
}

@Composable
private fun JourneyCover(game: DemoGame, compact: Boolean, open: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val accent = gameAccents(game.appId, scheme.background == DarkColorScheme.background)
    val ratio = game.earned.toFloat() / game.total
    val inset = if (compact) PlatinumSpacing.sm else PlatinumSpacing.md
    val percent = "${game.earned * 100 / game.total}%"
    val card = if (compact) {
        Modifier.width(172.dp).clickable(role = Role.Button, onClickLabel = "Open ${game.title}", onClick = open)
    } else Modifier.fillMaxWidth()
    CompositionLocalProvider(LocalGameAccents provides accent) {
        Card(
            modifier = card.ptCardOutline(),
            shape = PlatinumShapes.large,
            colors = CardDefaults.cardColors(containerColor = scheme.surface, contentColor = scheme.onSurface),
        ) {
            Box(Modifier.fillMaxWidth().heightIn(min = (if (compact) 88.dp else 156.dp) + inset)) {
                DemoLandscape(game, Modifier.matchParentSize())
                // Keep a dark scrim behind the entire title even when it wraps.
                Text(
                    game.title,
                    Modifier.align(Alignment.BottomStart).fillMaxWidth()
                        .padding(bottom = inset * 2)
                        .background(Brush.verticalGradient(listOf(Ink.copy(alpha = 0f), Ink.copy(alpha = .92f)),
                            endY = with(androidx.compose.ui.platform.LocalDensity.current) { PlatinumSpacing.md.toPx() }))
                        .padding(start = PlatinumSpacing.md, end = PlatinumSpacing.md, top = PlatinumSpacing.md,
                            bottom = PlatinumSpacing.sm),
                    style = if (compact) MaterialTheme.typography.titleMedium else MaterialTheme.typography.headlineLarge,
                    fontWeight = FontWeight.Bold, color = White,
                )
                Box(
                    Modifier.align(Alignment.BottomCenter).fillMaxWidth()
                        .height(inset * 2)
                        .background(Brush.verticalGradient(
                            listOf(0f, .05f, .2f, .5f, .8f, .95f, 1f).map { fraction ->
                                lerp(Ink, scheme.surface, fraction)
                            },
                        ))
                )
            }
            Column(Modifier.padding(start = inset, end = inset, bottom = inset),
                verticalArrangement = Arrangement.spacedBy(PlatinumSpacing.sm)) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(PlatinumSpacing.sm),
                    verticalArrangement = Arrangement.Center) {
                    Text(percent, fontWeight = FontWeight.Bold, color = accent.primary,
                        style = if (compact) MaterialTheme.typography.labelLarge else MaterialTheme.typography.headlineMedium)
                    Text(if (compact) "${game.earned} / ${game.total}" else "${game.earned} of ${game.total} achievements",
                        Modifier.align(Alignment.CenterVertically), style = MaterialTheme.typography.bodyMedium,
                        color = scheme.onSurfaceVariant)
                }
                LinearProgressIndicator(progress = { ratio }, modifier = Modifier.fillMaxWidth(),
                    color = accent.progress, trackColor = accent.track)
                if (!compact) {
                    PtButton(open, Modifier.fillMaxWidth()) { Text("Continue") }
                }
            }
        }
    }
}

@Composable
private fun Recommendation(game: DemoGame, journey: DemoJourney, update: (DemoJourney) -> Unit) {
    var guide by remember { mutableStateOf(false) }
    val hidden = game.spoilerObjective && game !in journey.revealed
    val name = if (hidden) "Hidden achievement" else game.objective
    val color = MaterialTheme.colorScheme.primary
    PtCard(Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Canvas(Modifier.size(PlatinumDimensions.icon)) {
                val w = size.width
                val outline = Path().apply {
                    moveTo(.5f*w, .05f*w); lineTo(.9f*w, .5f*w); lineTo(.5f*w, .95f*w)
                    lineTo(.1f*w, .5f*w); close()
                }
                drawPath(outline, color, style = Stroke(w * .075f))
                drawCircle(color, w * .11f)
            }
            Spacer(Modifier.width(PlatinumSpacing.sm))
            Text("Next Objective", color = color, style = MaterialTheme.typography.labelLarge)
        }
        Spacer(Modifier.height(PlatinumSpacing.xs))
        Text(name, style = MaterialTheme.typography.titleLarge)
        Text(if (hidden) "Optional suggestion. Details are hidden." else game.summary,
            color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
        Spacer(Modifier.height(PlatinumSpacing.sm))
        PtOutlinedButton({ guide = true }) { Text("View guide") }
    }
    if (guide) {
        AlertDialog(
            onDismissRequest = { guide = false },
            title = { Text(name) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(PlatinumSpacing.sm)) {
                    Text("Synthetic guide · ${game.title}")
                    Text("Optional practice. You can choose a different objective at any time.")
                    if (!hidden) {
                        Text(game.summary)
                        Goal(game, 0).tasks.forEachIndexed { index, task -> Text("${index + 1}. $task") }
                    }
                    if (game.spoilerObjective) {
                        PtOutlinedButton({ update(journey.toggleSpoiler(game)) }) {
                            Text(if (hidden) "Reveal spoiler" else "Hide spoiler")
                        }
                    }
                }
            },
            confirmButton = { TextButton({ guide = false }) { Text("Close") } },
        )
    }
}
