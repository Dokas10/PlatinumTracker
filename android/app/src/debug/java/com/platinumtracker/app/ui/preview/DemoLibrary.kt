package com.platinumtracker.app.ui.preview

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.lazy.grid.*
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

@Composable
internal fun ColumnScope.DemoLibrary(
    journey: DemoJourney, offline: Boolean, search: String, onSearch: (String) -> Unit,
    filter: LibraryFilter, select: (LibraryFilter) -> Unit,
    open: (DemoGame) -> Unit, update: (DemoJourney) -> Unit,
) {
    val results = journey.games(search, filter)
    val grid = rememberLazyGridState()
    LaunchedEffect(search, filter) { grid.scrollToItem(0) }
    LazyVerticalGrid(
        columns = GridCells.Adaptive(148.dp), state = grid, modifier = Modifier.weight(1f),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item(span = { GridItemSpan(maxLineSpan) }) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Library", Modifier.weight(1f), style = MaterialTheme.typography.headlineLarge)
                val count = if (results.size == librarySize) "$librarySize" else "${results.size} of $librarySize"
                Text("$count games", color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        item(span = { GridItemSpan(maxLineSpan) }) {
            OutlinedTextField(
                search, onSearch, Modifier.fillMaxWidth(), singleLine = true,
                label = { Text("Search games") }, shape = PlatinumShapes.medium,
                leadingIcon = {
                    val ink = LocalContentColor.current
                    Canvas(Modifier.size(22.dp)) {
                        drawCircle(ink, size.width * .31f, center * .83f, style = Stroke(2.dp.toPx()))
                        drawLine(ink, center * 1.28f, center * 1.9f, 2.dp.toPx())
                    }
                },
                trailingIcon = if (search.isEmpty()) null else {
                    { TextButton({ onSearch("") }) { Text("Clear") } }
                },
            )
        }
        item(span = { GridItemSpan(maxLineSpan) }) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(PlatinumSpacing.sm)) {
                LibraryFilter.entries.forEach { option ->
                    DemoChoice(option.name, filter == option) { select(option) }
                }
            }
        }
        if (results.isEmpty()) item(span = { GridItemSpan(maxLineSpan) }) {
            PtEmptyContent("No matches", "Try another title or filter.")
        }
        items(results, key = { it.title }) { entry ->
            val game = entry.pilot
            val scheme = MaterialTheme.colorScheme
            val action = if (game == null) Modifier else Modifier.clickable(
                role = Role.Button, onClickLabel = "Open ${entry.title}",
            ) { open(game) }
            Card(
                modifier = action.ptCardOutline(), shape = PlatinumShapes.large,
                colors = CardDefaults.cardColors(containerColor = scheme.surface, contentColor = scheme.onSurface),
            ) {
                val art = Modifier.fillMaxWidth().height(88.dp)
                if (game == null) LibraryArt(entry.title, art) else DemoLandscape(game, art)
                Row(Modifier.padding(start = 12.dp, end = 6.dp).heightIn(min = 68.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f).padding(vertical = 8.dp)) {
                        Text(entry.title, style = MaterialTheme.typography.titleMedium)
                        Text(if (game == null) "Not yet supported" else "Supported",
                            style = MaterialTheme.typography.labelMedium,
                            color = if (game == null) scheme.onSurfaceVariant else scheme.primary)
                    }
                    if (game != null) {
                        val state = journey.tracked[game]
                        val label = if (state == null) "Track ${game.title}" else "${game.title} · $state · Manage"
                        IconButton(
                            onClick = {
                                if (state == null) update(journey.change(game, Membership.Active, offline))
                                else open(game)
                            },
                            modifier = Modifier.semantics { contentDescription = label },
                            enabled = state != null || (!offline && journey.active.size < ActiveLimit),
                        ) {
                            Text(if (state == null) "+" else "✓", style = MaterialTheme.typography.titleLarge)
                        }
                    }
                }
            }
        }
    }
}
