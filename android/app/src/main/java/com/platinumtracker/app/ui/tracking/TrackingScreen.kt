package com.platinumtracker.app.ui.tracking

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.dp
import com.platinumtracker.app.library.*
import com.platinumtracker.app.tracking.*
import com.platinumtracker.app.ui.auth.GameLandscape
import com.platinumtracker.app.ui.components.*
import com.platinumtracker.app.ui.theme.*

internal fun TrackingSnapshot.moveInTab(id: Long, delta: Int): TrackingChange.Order {
    val index = items.indexOfFirst { it.appId == id }
    val positions = items.indices.filter { items[it].state == items[index].state }
    val target = positions[positions.indexOf(index) + delta]
    val ids = items.map { it.appId }.toMutableList()
    ids[index] = ids[target]
    ids[target] = id
    return TrackingChange.Order(version, ids)
}

internal class TrackingControls(
    val state: TrackingState,
    library: LibraryState,
    offline: Boolean,
    val retry: () -> Unit,
    val send: (TrackingChange) -> Unit,
) {
    private val games = library.snapshot?.games.orEmpty().associateBy { it.appId.toLong() }
    private val current = library.status == LibraryStatus.Available &&
        library.snapshot?.let { !it.stale && it.dataSource == "synthetic" } == true
    val writable = !offline && state.writable
    val active = state.snapshot?.items.orEmpty().filter { it.state == JourneyState.Active }
    val members = state.snapshot?.items?.associateBy { it.appId }
    fun inLibrary(id: Long) = games[id]?.supported == true && members?.get(id)?.supported != false
    fun name(id: Long) = games[id]?.name ?: "App ID $id"
    fun eligible(id: Long) = current && games[id]?.supported == true && members?.get(id)?.supported != false
}

@Composable
internal fun TrackingNotice(controls: TrackingControls) {
    val state = controls.state
    val message = when (state.status) {
        TrackingStatus.Available -> return
        TrackingStatus.Loading -> "Loading journeys…"
        TrackingStatus.Offline -> if (state.snapshot == null) "Offline · No saved journeys available."
            else "Offline · Saved journeys are read-only."
        TrackingStatus.Conflict -> when (state.reason) {
            "active_limit_reached" -> "All five slots are in use. Choose a journey to pause."
            "invalid_pause_choice" -> "That pause choice is no longer available."
            "ineligible_game", "library_unavailable" -> "A current, supported Library entry is required."
            "tracking_version_conflict" -> "Tracking changed. Review the list before trying again."
            else -> "Change rejected. Review your journeys."
        }
        TrackingStatus.Uncertain -> "Change not confirmed. Review your journeys before trying again."
        else -> "Tracking unavailable."
    }
    Column(Modifier.fillMaxWidth()) {
        Text(message, Modifier.semantics { liveRegion = LiveRegionMode.Polite },
            style = MaterialTheme.typography.bodyMedium)
        if (state.status != TrackingStatus.Loading) {
            if (!state.writable && state.snapshot != null && state.status != TrackingStatus.Offline)
                Text("Last saved copy · Read-only", style = MaterialTheme.typography.labelLarge)
            PtOutlinedButton(controls.retry) {
                Text(if (state.status == TrackingStatus.Offline) "Check connection" else "Reload journeys")
            }
        }
    }
}

@Composable
internal fun ActivateJourney(id: Long, controls: TrackingControls, modifier: Modifier = Modifier) {
    val snapshot = controls.state.snapshot ?: return
    val previous = controls.members?.get(id)
    val label = if (previous == null) "Track" else "Resume"
    val enabled = controls.writable && controls.eligible(id)
    var choosing by remember(snapshot.version, id, enabled) { mutableStateOf(false) }
    fun activate(pause: Long?) {
        choosing = false
        controls.send(TrackingChange.Put(snapshot.version, id, JourneyState.Active, pause))
    }
    PtButton({
        if (controls.active.size >= 5) choosing = true else activate(null)
    }, modifier.semantics { contentDescription = "$label ${controls.name(id)}" }, enabled) { Text(label) }
    if (choosing) AlertDialog(
        onDismissRequest = { choosing = false },
        title = { Text("Choose a journey to pause") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Text("All five slots are full. Pause one to start ${controls.name(id)}.")
                controls.active.forEach { item ->
                    PtOutlinedButton({ activate(item.appId) }, Modifier.fillMaxWidth()) {
                        Text("Pause ${controls.name(item.appId)}")
                    }
                }
            }
        },
        confirmButton = { TextButton({ choosing = false }) { Text("Cancel") } },
    )
}

@Composable
internal fun TrackingScreen(controls: TrackingControls, modifier: Modifier = Modifier, open: (Long) -> Unit) {
    val snapshot = controls.state.snapshot
    var tab by remember { mutableStateOf(JourneyState.Active) }
    val rows = snapshot?.items.orEmpty().filter { it.state == tab }
    LazyColumn(modifier, contentPadding = PaddingValues(PlatinumDimensions.inset),
        verticalArrangement = Arrangement.spacedBy(PlatinumSpacing.md)) {
        item {
            Text("Your journeys", Modifier.semantics { heading() }, style = MaterialTheme.typography.headlineLarge)
            Text("Synthetic tracking", style = MaterialTheme.typography.labelLarge)
            if (snapshot != null) {
                Spacer(Modifier.height(PlatinumSpacing.sm))
                Row(verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(PlatinumSpacing.sm)) {
                    Text("${controls.active.size} / 5 active", Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                        style = MaterialTheme.typography.labelLarge)
                    repeat(5) {
                        Surface(Modifier.weight(1f).height(6.dp), shape = PlatinumShapes.pill,
                            color = if (it < controls.active.size) MaterialTheme.colorScheme.primary
                            else MaterialTheme.colorScheme.surfaceContainerHighest) {}
                    }
                }
            }
        }
        if (controls.state.status != TrackingStatus.Available) item { TrackingNotice(controls) }
        item {
            FlowRow(Modifier.selectableGroup(), horizontalArrangement = Arrangement.spacedBy(PlatinumSpacing.sm)) {
                JourneyState.entries.forEach { state ->
                    PtChoice(state.name, tab == state) { tab = state }
                }
            }
        }
        if (snapshot == null) return@LazyColumn
        if (rows.isEmpty()) item {
            PtEmptyContent("No ${tab.name.lowercase()} journeys", when (tab) {
                JourneyState.Active -> "Track a game from Library or resume a journey."
                JourneyState.Paused -> "Journeys you pause will appear here."
                JourneyState.Archived -> "Archiving requires a Steam-verified 100% milestone."
            })
        }
        itemsIndexed(rows, key = { _, game -> game.appId }) { index, game ->
            JourneyCard(game, controls, index, rows.lastIndex, snapshot, open)
        }
    }
}

@Composable
private fun JourneyCard(game: TrackedGame, controls: TrackingControls, index: Int, last: Int,
    snapshot: TrackingSnapshot, open: (Long) -> Unit) {
    val id = game.appId
    val title = controls.name(id)
    val scheme = MaterialTheme.colorScheme
    val large = LocalDensity.current.fontScale > 1.3f
    val accent = gameAccents(id.toInt(), scheme.background == DarkColorScheme.background)
    var expanded by remember(snapshot.version, controls.writable) { mutableStateOf(false) }
    var removing by remember(snapshot.version, controls.writable) { mutableStateOf(false) }
    CompositionLocalProvider(LocalGameAccents provides accent) {
        Card(Modifier.fillMaxWidth().ptCardOutline(), shape = PlatinumShapes.large,
            colors = CardDefaults.cardColors(containerColor = scheme.surface, contentColor = scheme.onSurface)) {
            Box(Modifier.fillMaxWidth()) {
                if (!large) Box(Modifier.matchParentSize()) {
                    GameLandscape(id.toInt(), Modifier.fillMaxWidth(.28f).fillMaxHeight().clipToBounds())
                }
                Column(Modifier.align(Alignment.TopEnd).fillMaxWidth(if (large) 1f else .72f)
                    .padding(PlatinumSpacing.md), verticalArrangement = Arrangement.spacedBy(PlatinumSpacing.sm)) {
                    if (large) GameLandscape(id.toInt(), Modifier.fillMaxWidth().height(80.dp).clipToBounds())
                    if (controls.inLibrary(id)) {
                        TextButton({ open(id) }, Modifier.heightIn(min = PlatinumDimensions.touch)
                            .semantics { contentDescription = "Open $title" }) {
                            Text(title, style = MaterialTheme.typography.titleLarge, color = scheme.onSurface)
                        }
                    } else Text(title, Modifier.semantics { heading() }, style = MaterialTheme.typography.titleLarge)
                    if (!controls.eligible(id)) Text(
                        if (!game.supported) "Not yet supported" else "Current ownership unavailable",
                        style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(PlatinumSpacing.sm)) {
                        if (game.state == JourneyState.Active) {
                            PtButton({ controls.send(TrackingChange.Put(snapshot.version, id, JourneyState.Paused)) },
                                Modifier.semantics { contentDescription = "Pause $title" }, controls.writable) {
                                Text("Pause")
                            }
                        } else ActivateJourney(id, controls)
                        Box {
                            TextButton({ expanded = true }, Modifier.heightIn(min = PlatinumDimensions.touch)
                                .semantics { contentDescription = "Manage $title" }, enabled = controls.writable) {
                                Text("Manage")
                            }
                            DropdownMenu(expanded, { expanded = false }) {
                                listOf(-1 to "Move up", 1 to "Move down").forEach { (delta, label) ->
                                    DropdownMenuItem(text = { Text(label) }, modifier = Modifier.heightIn(min = PlatinumDimensions.touch), enabled = index + delta in 0..last,
                                        onClick = {
                                            expanded = false
                                            controls.send(snapshot.moveInTab(id, delta))
                                        })
                                }
                                DropdownMenuItem(text = { Text("Remove from Tracking") }, modifier = Modifier.heightIn(min = PlatinumDimensions.touch),
                                    onClick = { expanded = false; removing = true })
                            }
                        }
                    }
                }
            }
        }
    }
    if (removing) AlertDialog(
        onDismissRequest = { removing = false },
        title = { Text("Remove $title?") },
        text = { Text("Only the journey is removed from Tracking. Your Library and progress are preserved.") },
        confirmButton = { TextButton({
            removing = false
            controls.send(TrackingChange.Remove(snapshot.version, id))
        }) { Text("Remove", color = scheme.error) } },
        dismissButton = { TextButton({ removing = false }) { Text("Cancel") } },
    )
}
