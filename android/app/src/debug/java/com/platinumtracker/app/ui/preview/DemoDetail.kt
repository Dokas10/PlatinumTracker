package com.platinumtracker.app.ui.preview

import com.platinumtracker.app.ui.auth.*

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.Role
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.platinumtracker.app.ui.components.*
import com.platinumtracker.app.ui.theme.*

private enum class Detail { Journey, Achievements, Overview }

@Composable
internal fun ColumnScope.DemoDetail(
    game: DemoGame, page: Destination, state: DemoJourney, offline: Boolean,
    back: () -> Unit, update: (DemoJourney) -> Unit,
) {
    var tab by remember { mutableStateOf(Detail.Journey) }
    var guide by remember { mutableStateOf<Goal?>(null) }
    var query by remember { mutableStateOf("") }
    var filter by remember { mutableStateOf(GoalFilter.All) }
    val tracked = game in state.tracked
    val accent = LocalGameAccents.current
    key(tab) {
        LazyColumn(Modifier.weight(1f).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            item {
                TextButton(back) { Text("‹  Back to ${page.name}", color = accent.primary) }
                Panorama(game)
                Spacer(Modifier.height(8.dp))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Detail.entries.forEach { section ->
                        DemoChoice(section.name, section == tab, gameTab = true) { tab = section }
                    }
                }
            }
            when (tab) {
                Detail.Journey -> {
                    if (tracked) {
                        item { Suggested(Goal(game, 0), state, update) { guide = it } }
                        item {
                            val parallel = Goal(game, 1)
                            PtCard(Modifier.fillMaxWidth()) {
                                Text("Parallel objective", color = accent.primary, style = MaterialTheme.typography.labelLarge)
                                Text(game.route.parallel, style = MaterialTheme.typography.titleMedium)
                                Text("No prerequisites · optional", style = MaterialTheme.typography.bodyMedium)
                                PtOutlinedButton({ guide = parallel }) { Text("View guide") }
                            }
                        }
                    } else item { Text("Track this game to start a journey.") }
                    item {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            DemoActions(game, state, offline, update)
                        }
                    }
                }
                Detail.Achievements -> {
                    item {
                        OutlinedTextField(query, { query = it }, Modifier.fillMaxWidth(), singleLine = true,
                            shape = PlatinumShapes.medium, label = { Text("Search visible achievements") })
                        Spacer(Modifier.height(6.dp))
                        FlowRow {
                            GoalFilter.entries.forEach { option ->
                                DemoChoice(option.name, option == filter, gameTab = true) { filter = option }
                            }
                        }
                    }
                    val results = state.results(game, filter, query)
                    if (results.isEmpty()) item { PtEmptyContent("No matches", "Try another filter or search term.") }
                    items(results, key = { it.goal.index }) { row ->
                        Achievement(row, state, update) { guide = row.goal }
                    }
                }
                Detail.Overview -> item { Overview(game) }
            }
        }
    }
    guide?.let { goal ->
        if (!goal.view(state).hidden) Guide(goal, state, update) { guide = null }
    }
}

@Composable
private fun Panorama(game: DemoGame) {
    val accent = LocalGameAccents.current
    Card(Modifier.fillMaxWidth().ptCardOutline(), shape = PlatinumShapes.large) {
        Box(Modifier.fillMaxWidth().heightIn(min = 132.dp)) {
            DemoLandscape(game, Modifier.matchParentSize())
            Column(
                Modifier.fillMaxWidth().align(Alignment.BottomStart)
                    .background(Brush.verticalGradient(listOf(Ink.copy(alpha = 0f), Ink.copy(alpha = .94f)),
                        endY = with(androidx.compose.ui.platform.LocalDensity.current) { 38.dp.toPx() }))
                    .padding(horizontal = 16.dp).padding(top = 38.dp, bottom = 12.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(game.title, Modifier.weight(1f), color = White, style = MaterialTheme.typography.headlineSmall)
                    Text("${100 * game.earned / game.total}%", color = White, style = MaterialTheme.typography.titleLarge)
                }
                Text("${game.earned} / ${game.total} achievements · Steam sample", color = White,
                    style = MaterialTheme.typography.labelLarge)
            }
        }
        LinearProgressIndicator(progress = { game.earned.toFloat() / game.total },
            modifier = Modifier.fillMaxWidth(), color = accent.progress, trackColor = accent.track)
    }
}

@Composable
private fun Suggested(goal: Goal, state: DemoJourney, update: (DemoJourney) -> Unit, open: (Goal) -> Unit) {
    val row = goal.view(state)
    val color = LocalGameAccents.current.primary
    PtCard(Modifier.fillMaxWidth()) {
        Text("Next objective · optional", color = color, style = MaterialTheme.typography.labelLarge)
        Text(row.title, style = MaterialTheme.typography.titleLarge)
        if (!row.hidden) {
            Text(row.description, style = MaterialTheme.typography.bodyMedium)
            Spacer(Modifier.height(10.dp))
            Text("Guide · ${goal.done(state)}/${goal.tasks.size} steps", color = color,
                style = MaterialTheme.typography.labelLarge)
            goal.tasks.forEachIndexed { index, task ->
                val done = GuideCheck(goal, index) in state.checks
                Text(if (done) "✓  $task" else "${index + 1}.  $task", style = MaterialTheme.typography.bodyMedium)
            }
            Spacer(Modifier.height(8.dp))
            Text(goal.game.practice,
                style = MaterialTheme.typography.bodySmall)
            Spacer(Modifier.height(8.dp))
            PtButton({ open(goal) }, Modifier.fillMaxWidth()) { Text("View guide") }
        }
        Reveal(row, state, update)
    }
    if (!row.hidden) {
        Spacer(Modifier.height(12.dp))
        PtCard(Modifier.fillMaxWidth()) {
            PtStatusChip("Missable risk · simulation", PtStatus.WARNING)
            Text("${goal.game.route.caution}, check any unfinished steps. Actual missables unknown.",
                style = MaterialTheme.typography.bodyMedium)
        }
    }
}

@Composable
private fun Reveal(row: GoalView, state: DemoJourney, update: (DemoJourney) -> Unit) {
    if (row.goal.spoiler != Spoiler.None) {
        PtOutlinedButton({ update(state.reveal(row.goal)) }) {
            Text(if (row.hidden) "Reveal spoiler" else "Hide spoiler")
        }
    }
}

@Composable
private fun Achievement(row: GoalView, state: DemoJourney, update: (DemoJourney) -> Unit, open: () -> Unit) {
    val goal = row.goal
    val color = LocalGameAccents.current.primary
    PtCard(Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Canvas(Modifier.size(32.dp)) {
                drawCircle(color, size.width * .44f, style = Stroke(2.dp.toPx()))
                if (!row.hidden) {
                    val gem = Path().apply {
                        moveTo(center.x, size.height * .18f)
                        lineTo(size.width * .74f, center.y)
                        lineTo(center.x, size.height * .82f)
                        lineTo(size.width * .26f, center.y)
                        close()
                    }
                    if (goal.verified) drawPath(gem, color)
                    else drawPath(gem, color, style = Stroke(1.5.dp.toPx()))
                }
            }
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text(row.title, style = MaterialTheme.typography.titleMedium)
                Text(row.description, style = MaterialTheme.typography.bodySmall)
            }
        }
        Spacer(Modifier.height(6.dp))
        Text(if (goal.verified) "Steam · verified" else "Steam · missing", color = color,
            style = MaterialTheme.typography.labelLarge)
        if (!row.hidden) {
            FlowRow(horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                CheckLine("Manual", goal in state.manual) { update(state.mark(goal)) }
                TextButton(open) { Text("Guide  ${goal.done(state)}/${goal.tasks.size}", color = color) }
            }
        }
        Reveal(row, state, update)
    }
}

@Composable
private fun CheckLine(label: String, checked: Boolean, toggle: () -> Unit) {
    Row(Modifier.heightIn(min = 48.dp).toggleable(checked, role = Role.Checkbox) { toggle() },
        verticalAlignment = Alignment.CenterVertically) {
        Checkbox(checked, onCheckedChange = null)
        Spacer(Modifier.width(8.dp))
        Text(label, style = MaterialTheme.typography.labelLarge)
    }
}

@Composable
private fun Guide(goal: Goal, state: DemoJourney, update: (DemoJourney) -> Unit, close: () -> Unit) {
    var expanded by remember { mutableStateOf<Int?>(null) }
    AlertDialog(
        onDismissRequest = close,
        title = { Text(goal.view(state).title) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Text("Synthetic guide · ${goal.done(state)}/${goal.tasks.size} steps")
                Text("Practice only. No verified unlock instructions.", style = MaterialTheme.typography.bodySmall)
                goal.tasks.forEachIndexed { index, task ->
                    val step = GuideCheck(goal, index)
                    CheckLine(task, step in state.checks) { update(state.check(step)) }
                    TextButton({ expanded = if (expanded == index) null else index }) {
                        Text(if (expanded == index) "Hide details" else "Step ${index + 1} details")
                    }
                    if (expanded == index) {
                        Text(if (index == 0) "No prerequisite. Pick a starting point for this practice session."
                            else "Suggested prerequisite: ${goal.tasks[index - 1]}. Compare the result with your previous attempt. Skip this step if it does not apply.")
                    }
                }
                Text("Checking a step changes only this guide.", style = MaterialTheme.typography.bodySmall)
            }
        },
        confirmButton = { TextButton(close) { Text("Close") } },
    )
}

@Composable
private fun Overview(game: DemoGame) {
    val color = LocalGameAccents.current.primary
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        PtCard(Modifier.fillMaxWidth()) {
            Text("Current set · base + DLC", color = color, style = MaterialTheme.typography.labelLarge)
            Text("${game.earned} of ${game.total} verified in the sample", style = MaterialTheme.typography.titleMedium)
            Text("Manual marks and guide steps do not change Steam progress.", style = MaterialTheme.typography.bodyMedium)
        }
        PtCard(Modifier.fillMaxWidth()) {
            Text("Completion history", color = color, style = MaterialTheme.typography.labelLarge)
            Text(if (game.historical) "100% on a previous set · sample verification date unavailable"
                else "No verified milestones in this sample.")
        }
        PtCard(Modifier.fillMaxWidth()) {
            Text("Planning estimates · synthetic", style = MaterialTheme.typography.titleMedium)
            val estimates = listOf("Difficulty" to "Moderate", "Estimated time" to "12–18 h",
                "Missables" to "Unknown", "DLC ownership" to "Unavailable",
                "Extra requirements" to "Unknown")
            estimates.forEach { (name, value) ->
                Row(Modifier.fillMaxWidth().padding(vertical = 5.dp)) {
                    Text(name, Modifier.weight(1f), color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(value)
                }
            }
        }
    }
}
