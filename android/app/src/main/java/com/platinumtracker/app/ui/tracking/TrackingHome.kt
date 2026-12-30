package com.platinumtracker.app.ui.tracking

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.dp
import com.platinumtracker.app.tracking.*
import com.platinumtracker.app.ui.auth.GameLandscape
import com.platinumtracker.app.ui.components.*
import com.platinumtracker.app.ui.theme.*

@Composable
internal fun PinButton(game: TrackedGame, home: HomeSelection, act: (TrackedGame, HomeAction) -> Unit) {
    val pinned = game.membershipKey == home.pin
    if (game.state == JourneyState.Active || pinned) {
        PtOutlinedButton({ act(game, if (pinned) HomeAction.Unpin else HomeAction.Pin) }) {
            Text(if (pinned) "Unpin" else "Pin to Home")
        }
    }
}

@Composable
internal fun TrackingHome(
    controls: TrackingControls, home: HomeSelection, act: (TrackedGame, HomeAction) -> Unit,
    open: (Long) -> Unit, library: () -> Unit, profile: () -> Unit, modifier: Modifier,
) {
    val snapshot = controls.state.snapshot
    val featured = snapshot?.let(home::featured)
    LazyColumn(modifier, contentPadding = PaddingValues(PlatinumDimensions.inset),
        verticalArrangement = Arrangement.spacedBy(PlatinumSpacing.md)) {
        item {
            Text("Welcome back", style = MaterialTheme.typography.titleLarge)
            Text("Continue your journey", Modifier.semantics { heading() },
                style = MaterialTheme.typography.titleMedium)
            Text("Synthetic tracking", style = MaterialTheme.typography.labelLarge)
            TrackingNotice(controls)
        }
        if (featured != null) {
            item {
                val id = featured.appId
                val accent = gameAccents(id.toInt(), MaterialTheme.colorScheme.background == DarkColorScheme.background)
                CompositionLocalProvider(LocalGameAccents provides accent) {
                    Card(Modifier.fillMaxWidth().ptCardOutline(), shape = PlatinumShapes.large) {
                        GameLandscape(id.toInt(), Modifier.fillMaxWidth().aspectRatio(2f))
                        Column(Modifier.padding(PlatinumDimensions.inset),
                            verticalArrangement = Arrangement.spacedBy(PlatinumSpacing.sm)) {
                            Text(controls.name(id), style = MaterialTheme.typography.headlineMedium)
                            if (home.pin == featured.membershipKey) Text("Pinned")
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(PlatinumSpacing.sm)) {
                                PtButton({ open(id) }, enabled = controls.inLibrary(id)) { Text("Continue") }
                                PinButton(featured, home, act)
                            }
                            if (!controls.inLibrary(id)) Text("Details unavailable in this Library.")
                        }
                    }
                }
            }
            val others = controls.active.filterNot { it == featured }
            if (others.isNotEmpty()) item {
                PtSectionHeader("Your active journeys")
                LazyRow(horizontalArrangement = Arrangement.spacedBy(PlatinumSpacing.sm)) {
                    items(others, key = { it.appId }) { game ->
                        Column(Modifier.width(164.dp)) {
                            GameLandscape(game.appId.toInt(), Modifier.fillMaxWidth().height(80.dp))
                            PtOutlinedButton({ open(game.appId) }, Modifier.fillMaxWidth(),
                                enabled = controls.inLibrary(game.appId)) { Text(controls.name(game.appId)) }
                        }
                    }
                }
            }
        } else if (snapshot != null) item {
            PtEmptyContent("Start a journey", "Choose a supported game or resume a paused journey.") {
                PtButton(library) { Text("Open Library") }
            }
        }
        item { PtOutlinedButton(profile) { Text("View profile") } }
    }
}
