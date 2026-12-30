package com.platinumtracker.app.ui.library

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.dp
import com.platinumtracker.app.library.*
import com.platinumtracker.app.ui.auth.GameLandscape
import com.platinumtracker.app.ui.components.*
import com.platinumtracker.app.ui.theme.*

private val gap = PlatinumSpacing.sm + PlatinumSpacing.xs

internal fun List<LibraryGame>.alphabetical() =
    sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER, LibraryGame::name).thenBy { it.appId })

internal fun List<LibraryGame>.matching(query: String, supported: Boolean): List<LibraryGame> {
    val term = query.trim()
    return if (!supported && term.isEmpty()) this
    else filter { (!supported || it.supported) && it.name.contains(term, ignoreCase = true) }
}

@Composable
internal fun LibraryScreen(state: LibraryState, modifier: Modifier = Modifier) {
    val snapshot = state.snapshot
    if (state.status == LibraryStatus.Locked || state.status == LibraryStatus.Invalid) return
    val notice = remember(state) { state.notice() }
    if (snapshot == null || snapshot.dataSource != "synthetic" || state.status == LibraryStatus.Loading) {
        Column(modifier.verticalScroll(rememberScrollState()).padding(PlatinumDimensions.inset),
            verticalArrangement = Arrangement.spacedBy(gap)) {
            PtSectionHeader("Library")
            Text("Synthetic library", style = MaterialTheme.typography.labelLarge)
            when {
                state.status == LibraryStatus.Loading -> PtLoadingContent("Loading library…")
                notice != null -> LibraryNoticePanel(notice)
                else -> PtErrorContent("Library error", "No verified synthetic snapshot is available.")
            }
        }
        return
    }
    key(snapshot.id) {
        val games = remember(snapshot.games) { snapshot.games.alphabetical() }
        var query by remember { mutableStateOf("") }
        var supported by remember { mutableStateOf(false) }
        var selected by remember { mutableStateOf<Int?>(null) }
        val grid = remember { LazyGridState() }
        val focus = LocalFocusManager.current
        val results = remember(games, query, supported) { games.matching(query, supported) }
        LaunchedEffect(query, supported) { grid.scrollToItem(0) }
        val detail = selected?.let { id -> games.find { it.appId == id } }
        val provenance = when {
            state.status == LibraryStatus.Offline -> "Synthetic library · Offline"
            snapshot.stale || state.status !in setOf(LibraryStatus.Available, LibraryStatus.Empty) ->
                "Synthetic library · Last saved copy"
            else -> "Synthetic library"
        }
        if (detail != null) {
            BackHandler { selected = null }
            GameDetail(detail, provenance, notice, modifier) { selected = null }
        } else LazyVerticalGrid(
            columns = GridCells.Adaptive(148.dp * LocalDensity.current.fontScale.coerceAtLeast(1f)), state = grid,
            modifier = modifier.imePadding(), contentPadding = PaddingValues(PlatinumDimensions.inset),
            verticalArrangement = Arrangement.spacedBy(gap), horizontalArrangement = Arrangement.spacedBy(gap),
        ) {
            item(span = { GridItemSpan(maxLineSpan) }) {
                Column {
                    FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween,
                        itemVerticalAlignment = Alignment.CenterVertically) {
                        Text("Library", Modifier.semantics { heading() }, style = MaterialTheme.typography.headlineLarge)
                        val count = if (results.size == games.size) "${games.size}" else "${results.size} of ${games.size}"
                        Text(if (games.size == 1) "$count game" else "$count games",
                            Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Text(provenance, style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            if (notice != null) item(span = { GridItemSpan(maxLineSpan) }) {
                LibraryNoticePanel(notice)
            }
            if (games.isEmpty()) {
                item(span = { GridItemSpan(maxLineSpan) }) {
                    if (notice == null) PtEmptyContent("No games", "This synthetic library is empty.")
                    else PtEmptyContent("No saved games", "The last successful snapshot was empty.")
                }
                return@LazyVerticalGrid
            }
            item(span = { GridItemSpan(maxLineSpan) }) {
                OutlinedTextField(query, { query = it }, Modifier.fillMaxWidth(), singleLine = true,
                    label = { Text("Search games") }, shape = PlatinumShapes.medium,
                    leadingIcon = {
                        val ink = LocalContentColor.current
                        Canvas(Modifier.size(PlatinumDimensions.icon)) {
                            drawCircle(ink, size.width * .31f, center * .83f, style = Stroke(2.dp.toPx()))
                            drawLine(ink, center * 1.28f, center * 1.9f, 2.dp.toPx())
                        }
                    },
                    trailingIcon = if (query.isEmpty()) null else {
                        { TextButton({ query = "" }) { Text("Clear") } }
                    })
            }
            item(span = { GridItemSpan(maxLineSpan) }) {
                FlowRow(Modifier.selectableGroup(), horizontalArrangement = Arrangement.spacedBy(PlatinumSpacing.sm)) {
                    PtChoice("All", !supported) { supported = false }
                    PtChoice("Supported", supported) { supported = true }
                    TextButton({}, enabled = false, modifier = Modifier.semantics {
                        stateDescription = "Tracking unavailable"
                    }, colors = ButtonDefaults.textButtonColors(
                        disabledContentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                    )) { Text("Tracked") }
                }
            }
            if (results.isEmpty()) item(span = { GridItemSpan(maxLineSpan) }) {
                PtEmptyContent("No matches", "Try another title or filter.")
            }
            items(results, key = { it.appId }, contentType = { "game" }) { game ->
                GameCard(game) {
                    focus.clearFocus()
                    selected = game.appId
                }
            }
        }
    }
}

@Composable
private fun Poster(game: LibraryGame, modifier: Modifier) {
    if (game.supported) GameLandscape(game.appId, modifier) else LibraryArt(game.name, modifier)
}

@Composable
private fun GameCard(game: LibraryGame, open: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    Card(
        modifier = Modifier.clip(PlatinumShapes.large).clickable(
            role = Role.Button, onClickLabel = "Open game details", onClick = open,
        ).ptCardOutline(), shape = PlatinumShapes.large,
        colors = CardDefaults.cardColors(containerColor = scheme.surface, contentColor = scheme.onSurface),
    ) {
        Poster(game, Modifier.fillMaxWidth().height(88.dp))
        Column(Modifier.heightIn(min = 68.dp).padding(horizontal = gap, vertical = PlatinumSpacing.sm),
            verticalArrangement = Arrangement.Center) {
            Text(game.name, style = MaterialTheme.typography.titleMedium)
            Text(game.supportLabel ?: "Supported", style = MaterialTheme.typography.labelMedium,
                color = if (game.supported) scheme.primary else scheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun GameDetail(game: LibraryGame, provenance: String, notice: LibraryNotice?, modifier: Modifier, back: () -> Unit) {
    Column(modifier.verticalScroll(rememberScrollState()).padding(PlatinumDimensions.inset),
        verticalArrangement = Arrangement.spacedBy(gap)) {
        PtOutlinedButton(back) { Text("Back to Library") }
        if (notice != null) LibraryNoticePanel(notice)
        Card(Modifier.fillMaxWidth().ptCardOutline(), shape = PlatinumShapes.large) {
            Poster(game, Modifier.fillMaxWidth().aspectRatio(2f))
            Column(Modifier.padding(PlatinumDimensions.inset)) {
                Text(game.name, Modifier.semantics { heading() }, style = MaterialTheme.typography.headlineMedium)
                Text(provenance, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(game.supportLabel ?: "Supported", style = MaterialTheme.typography.labelLarge)
            }
        }
        if (game.supported) {
            val tabs = listOf("Journey", "Achievements", "Overview")
            var tab by remember(game.appId) { mutableStateOf(tabs.first()) }
            FlowRow(Modifier.selectableGroup()) {
                tabs.forEach { label -> PtChoice(label, tab == label, gameTab = true) { tab = label } }
            }
            Text(when (tab) {
                "Journey" -> "Journey tracking is unavailable in this build."
                "Achievements" -> "No achievement data is available."
                else -> "Synthetic entry · App ID ${game.appId}"
            })
        }
    }
}
