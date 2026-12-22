package com.platinumtracker.app.ui.preview

import com.platinumtracker.app.ui.auth.*

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import com.platinumtracker.app.core.preferences.ThemeMode
import com.platinumtracker.app.ui.components.PtButton
import com.platinumtracker.app.ui.components.PtCard
import com.platinumtracker.app.ui.components.PtEmptyContent
import com.platinumtracker.app.ui.components.PtErrorContent
import com.platinumtracker.app.ui.components.PtLoadingContent
import com.platinumtracker.app.ui.components.PtOutlinedButton
import com.platinumtracker.app.ui.components.PtSectionHeader
import com.platinumtracker.app.ui.components.PtStatus
import com.platinumtracker.app.ui.components.PtStatusChip
import com.platinumtracker.app.ui.theme.LocalGameAccents
import com.platinumtracker.app.ui.theme.PlatinumTrackerTheme
import com.platinumtracker.app.ui.theme.PlatinumDimensions
import com.platinumtracker.app.ui.theme.PlatinumSpacing

private val palettes = listOf(
    null to "Global",
    620 to "Portal 2",
    413150 to "Stardew Valley",
    1145360 to "Hades",
    105600 to "Terraria",
)

@Composable
private fun DesignGallery(initial: ThemeMode) {
    var mode by remember { mutableStateOf(initial) }
    var index by remember { mutableStateOf(0) }
    var recovered by remember { mutableStateOf(false) }
    val (id, name) = palettes[index]
    PlatinumTrackerTheme(mode, id) {
        SystemBars(mode)
        val style = LocalGameAccents.current
        Surface(
            Modifier.fillMaxSize(),
            color = MaterialTheme.colorScheme.background,
            contentColor = MaterialTheme.colorScheme.onBackground,
        ) {
            Column(
                Modifier.safeDrawingPadding().verticalScroll(rememberScrollState())
                    .padding(PlatinumDimensions.inset),
                verticalArrangement = Arrangement.spacedBy(PlatinumSpacing.md),
            ) {
                Text("PLATINUM TRACKER   /   Synthetic demo", style = MaterialTheme.typography.labelLarge)
                Text("Design gallery", style = MaterialTheme.typography.headlineLarge)
                PtSectionHeader("Appearance") {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(PlatinumSpacing.sm)) {
                        PtOutlinedButton({
                            mode = ThemeMode.entries[(mode.ordinal + 1) % ThemeMode.entries.size]
                        }) { Text("Theme: ${mode.name}") }
                        PtOutlinedButton({ index = (index + 1) % palettes.size }) {
                            Text("Palette: $name")
                        }
                    }
                }
                PtCard(Modifier.fillMaxWidth()) {
                    Text("DEMO CHALLENGE", style = MaterialTheme.typography.labelLarge)
                    Text("Beyond the ridge", style = MaterialTheme.typography.headlineMedium)
                    Spacer(Modifier.height(PlatinumSpacing.md))
                    Text("3 of 4 steps", style = MaterialTheme.typography.titleMedium)
                    Spacer(Modifier.height(PlatinumSpacing.sm))
                    LinearProgressIndicator(
                        progress = { 0.75f },
                        modifier = Modifier.fillMaxWidth(),
                        color = style.progress,
                        trackColor = style.track,
                    )
                    Spacer(Modifier.height(PlatinumSpacing.md))
                    PtButton({ index = (index + 1) % palettes.size }, Modifier.fillMaxWidth()) {
                        Text("Try next palette")
                    }
                }
                PtSectionHeader("Status labels")
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(PlatinumSpacing.sm),
                    verticalArrangement = Arrangement.spacedBy(PlatinumSpacing.sm),
                ) {
                    PtStatus.entries.forEach { status ->
                        PtStatusChip(status.name.lowercase().replaceFirstChar { it.uppercase() }, status)
                    }
                }
                PtSectionHeader("Interface states")
                PtCard(Modifier.fillMaxWidth()) {
                    PtLoadingContent("Loading sample…")
                    PtButton({}, enabled = false) { Text("Please wait") }
                }
                PtCard(Modifier.fillMaxWidth()) {
                    PtEmptyContent("Nothing here yet", "No items in this sample.")
                }
                PtCard(Modifier.fillMaxWidth()) {
                    if (recovered) {
                        PtStatusChip("Sample restored", PtStatus.SUCCESS)
                        PtOutlinedButton({ recovered = false }) { Text("Reset error") }
                    } else {
                        PtErrorContent("Could not load sample", "Try the simulated recovery.") {
                            recovered = true
                        }
                    }
                }
                PtCard(Modifier.fillMaxWidth()) {
                    PtStatusChip("Offline", PtStatus.WARNING)
                    Text("Showing saved examples. Updates are unavailable.")
                    PtOutlinedButton({}, enabled = false) { Text("Refresh") }
                }
                PtCard(Modifier.fillMaxWidth()) {
                    PtEmptyContent("Offline", "No saved examples on this device.")
                }
                PtCard(Modifier.fillMaxWidth()) {
                    PtEmptyContent(
                        "Signed out",
                        "First sign-in requires a connection. Achievements and guides support " +
                            "Portal 2, Stardew Valley, Hades and Terraria.",
                    )
                }
            }
        }
    }
}

@Preview(name = "Design Gallery • Dark", widthDp = 390, heightDp = 844)
@Composable
fun DesignGalleryDark() = DesignGallery(ThemeMode.DARK)

@Preview(name = "Design Gallery • Light", widthDp = 390, heightDp = 844)
@Composable
fun DesignGalleryLight() = DesignGallery(ThemeMode.LIGHT)
