package com.platinumtracker.app.ui.preview

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.tooling.preview.Preview
import com.platinumtracker.app.core.preferences.ThemeMode
import com.platinumtracker.app.ui.components.*
import com.platinumtracker.app.ui.theme.*

internal enum class Destination { Home, Library, Tracking, Profile }
private enum class Sample { Ready, Loading, Empty, Error, Offline, SignedOut }

@Preview(widthDp = 390, heightDp = 844, showSystemUi = true)
@Composable
fun DemoShellPreview() {
    var page by remember { mutableStateOf(Destination.Home) }
    var sample by remember { mutableStateOf(Sample.Ready) }
    var mode by remember { mutableStateOf(ThemeMode.DARK) }
    var journey by remember { mutableStateOf(DemoJourney()) }
    var selected by remember { mutableStateOf<DemoGame?>(null) }
    var filter by remember { mutableStateOf(LibraryFilter.All) }
    var section by remember { mutableStateOf(Membership.Active) }
    var search by remember { mutableStateOf("") }
    var menu by remember { mutableStateOf(false) }
    var celebrations by remember { mutableStateOf(Celebrations.Full) }
    val displayMode = if (sample == Sample.SignedOut) ThemeMode.SYSTEM else mode
    val compact = LocalDensity.current.fontScale > 1.3f || LocalConfiguration.current.screenWidthDp < 360 ||
        LocalConfiguration.current.screenHeightDp < 420
    val offline = sample == Sample.Offline
    val game = selected
    val home = page == Destination.Home && game == null && sample != Sample.SignedOut

    fun open(item: DemoGame) {
        if (item in journey.active) journey = journey.copy(last = item)
        selected = item
    }

    BackHandler(enabled = sample != Sample.SignedOut && (game != null || page != Destination.Home || sample != Sample.Ready)) {
        when {
            game != null -> selected = null
            sample != Sample.Ready -> sample = Sample.Ready
            else -> page = Destination.Home
        }
    }

    PlatinumTrackerTheme(displayMode, game?.appId) {
        DemoSystemBars(displayMode)
        Surface(color = MaterialTheme.colorScheme.background, modifier = Modifier.fillMaxSize()) {
            Column(Modifier.safeDrawingPadding()) {
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = PlatinumDimensions.inset),
                    verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
                ) {
                    when {
                        compact -> Text("Demo", Modifier.weight(1f), style = MaterialTheme.typography.labelLarge)
                        home || sample == Sample.SignedOut -> HomeBrand(Modifier.weight(1f))
                        else -> Text("SYNTHETIC DEMO", Modifier.weight(1f), style = MaterialTheme.typography.labelLarge)
                    }
                    Box {
                        if (compact) {
                            TextButton({ menu = true }) {
                                Text(if (offline) "Offline" else "Scene", style = MaterialTheme.typography.labelMedium)
                            }
                        } else if (home) {
                            TextButton({ menu = true }) {
                                Text("Scene · ${sample.name}", style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        } else {
                            PtOutlinedButton({ menu = true }) { Text("Scene · ${sample.name}") }
                        }
                        DropdownMenu(menu, { menu = false }) {
                            Sample.entries.forEach { scene ->
                                DropdownMenuItem(
                                    text = { Text(if (scene == Sample.SignedOut) "Signed out" else scene.name) },
                                    onClick = {
                                        sample = scene
                                        if (scene == Sample.SignedOut) {
                                            selected = null
                                            page = Destination.Home
                                        }
                                        menu = false
                                    },
                                )
                            }
                        }
                    }
                    if (home && !compact) HomeAvatar()
                }
                key(page, game, sample) {
                    val collection = (game != null || page == Destination.Library || page == Destination.Tracking) &&
                        (sample == Sample.Ready || offline)
                    Column(
                        Modifier.weight(1f).fillMaxWidth()
                            .then(if (collection) Modifier else Modifier.verticalScroll(rememberScrollState()))
                            .padding(PlatinumDimensions.inset),
                        verticalArrangement = Arrangement.spacedBy(PlatinumSpacing.md),
                    ) {
                        when (sample) {
                            Sample.SignedOut -> {
                                if (compact) HomeBrand(Modifier.fillMaxWidth())
                                DemoSignedOut()
                            }
                            Sample.Loading -> PtLoadingContent("Loading sample…")
                            Sample.Empty -> PtEmptyContent("Nothing here yet", "No entries in this sample.") {
                                PtButton({ sample = Sample.Ready }) { Text("Restore sample") }
                            }
                            Sample.Error -> PtErrorContent("Sample unavailable", "Try loading the demo again.") {
                                sample = Sample.Ready
                            }
                            else -> {
                                if (offline && !(compact && collection)) PtStatusChip("Offline · cached data may be stale", PtStatus.WARNING)
                                if (game != null) {
                                    DemoDetail(game, page, journey, offline, { selected = null }) { journey = it }
                                } else when (page) {
                                    Destination.Home -> DemoHome(
                                        journey = journey,
                                        open = ::open,
                                        library = { page = Destination.Library },
                                        update = { journey = it },
                                    )
                                    Destination.Library -> DemoLibrary(
                                        journey, offline, search, { search = it }, filter, { filter = it },
                                        ::open, { journey = it },
                                    )
                                    Destination.Tracking -> DemoTracking(
                                        journey, offline, section, { section = it }, ::open, { journey = it },
                                    )
                                    Destination.Profile -> DemoProfile(
                                        journey, offline, mode, { mode = it }, celebrations, { celebrations = it },
                                    ) { action ->
                                        if (action == DemoExit.Delete) {
                                            // Start any later debug scene with fresh fixtures.
                                            journey = DemoJourney()
                                            mode = ThemeMode.SYSTEM
                                            celebrations = Celebrations.Full
                                            filter = LibraryFilter.All
                                            search = ""
                                            section = Membership.Active
                                        }
                                        page = Destination.Home
                                        sample = Sample.SignedOut
                                    }
                                }
                            }
                        }
                    }
                }
                if (sample != Sample.SignedOut) {
                    DemoNavigation(page) { dest ->
                        selected = null
                        page = dest
                        if (!offline) sample = Sample.Ready
                    }
                }
            }
        }
    }
}
