package com.platinumtracker.app.ui.preview

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.unit.dp
import com.platinumtracker.app.core.preferences.ThemeMode
import com.platinumtracker.app.ui.components.*
import com.platinumtracker.app.ui.theme.*

internal enum class Celebrations { Full, Reduced, Off }
internal enum class DemoExit(val label: String) { Logout("Logout"), Delete("Delete Account") }

internal val pilots = DemoGame.entries.filterNot { it == DemoGame.Other }

internal data class DemoStats(
    val verified: Int, val manual: Int, val steps: Int, val history: List<DemoGame>,
)

internal fun DemoJourney.stats() = DemoStats(
    pilots.sumOf { it.earned }, manual.size, checks.size, pilots.filter { it.historical },
)

@Composable
internal fun DemoProfile(
    journey: DemoJourney, offline: Boolean, mode: ThemeMode, setMode: (ThemeMode) -> Unit,
    celebrations: Celebrations, setCelebrations: (Celebrations) -> Unit, exit: (DemoExit) -> Unit,
) {
    val stats = journey.stats()
    val scheme = MaterialTheme.colorScheme
    val type = MaterialTheme.typography
    var pending by remember { mutableStateOf<DemoExit?>(null) }
    Box(Modifier.fillMaxWidth().ptCardOutline().clip(PlatinumShapes.large)) {
        DemoVista(Modifier.matchParentSize())
        Row(Modifier.fillMaxWidth().background(Brush.horizontalGradient(listOf(Ink, Ink.copy(alpha = .8f),
            Ink.copy(alpha = .62f)))).padding(20.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(64.dp).background(Brush.linearGradient(LocalCardGradient.current), PlatinumShapes.pill)
                .padding(3.dp).background(Ink, PlatinumShapes.pill), contentAlignment = Alignment.Center) {
                Text("N", color = White, style = type.headlineLarge, fontWeight = FontWeight.Bold)
            }
            Spacer(Modifier.width(16.dp))
            Column {
                Text("Nova", color = White, style = type.headlineMedium, fontWeight = FontWeight.Bold)
                Text("Sample player · ${journey.active.size} active", color = White, style = type.bodyMedium)
            }
        }
    }
    PtCard(Modifier.fillMaxWidth()) {
        PtSectionHeader("Personal progress")
        Spacer(Modifier.height(10.dp))
        FlowRow(Modifier.fillMaxWidth(), maxItemsInEachRow = if (LocalDensity.current.fontScale > 1.3f) 1 else 3) {
            listOf("Steam verified" to stats.verified, "Manual marks" to stats.manual,
                "Guide steps" to stats.steps).forEach { (label, value) ->
                Column(Modifier.weight(1f).padding(end = 4.dp)) {
                    Text("$value", color = scheme.primary, style = type.headlineSmall, fontWeight = FontWeight.Bold)
                    Text(label, style = type.labelMedium)
                }
            }
        }
        HorizontalDivider(Modifier.padding(vertical = 14.dp))
        Text("Verified history", style = type.titleMedium)
        stats.history.forEach { game ->
            Text("${game.title} · 100% on a previous set", style = type.bodyMedium)
            Text("Current set · ${game.earned * 100 / game.total}% · ${game.earned}/${game.total} achievements",
                color = scheme.onSurfaceVariant, style = type.bodySmall)
        }
        if (stats.history.isEmpty()) Text("No verified milestones.")
    }
    PtCard(Modifier.fillMaxWidth()) {
        Text("Appearance", style = type.titleMedium)
        FlowRow(Modifier.selectableGroup(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(ThemeMode.DARK, ThemeMode.LIGHT, ThemeMode.SYSTEM).forEach { option ->
                DemoChoice(option.name.lowercase().replaceFirstChar { it.uppercase() }, mode == option) { setMode(option) }
            }
        }
        Spacer(Modifier.height(12.dp))
        Text("Celebrations", style = type.titleMedium)
        FlowRow(Modifier.selectableGroup(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Celebrations.entries.forEach { option ->
                DemoChoice(option.name, celebrations == option) { setCelebrations(option) }
            }
        }
        Text("Preview preferences only · no animations play here.", color = scheme.onSurfaceVariant, style = type.bodySmall)
    }
    PtCard(Modifier.fillMaxWidth()) {
        PtSectionHeader("Account")
        Text("Simulation only. No account is connected.", style = type.bodyMedium)
        Spacer(Modifier.height(8.dp))
        PtOutlinedButton({ pending = DemoExit.Logout }, Modifier.fillMaxWidth()) { Text("Logout") }
        Spacer(Modifier.height(8.dp))
        OutlinedButton({ pending = DemoExit.Delete }, Modifier.fillMaxWidth().heightIn(min = PlatinumDimensions.touch),
            enabled = !offline, shape = PlatinumShapes.medium,
            border = BorderStroke(1.dp, if (offline) scheme.outline else scheme.error),
            colors = ButtonDefaults.outlinedButtonColors(contentColor = scheme.error)) {
            Text("Delete Account")
        }
        if (offline) Text("Deletion requires a connection.", style = type.bodySmall)
    }
    PtCard(Modifier.fillMaxWidth()) {
        PtSectionHeader("About")
        Text("Platinum Tracker · Phase 1B.4", style = type.titleMedium)
        Text("All profiles, Steam results and guides are synthetic.", style = type.bodyMedium)
    }
    pending?.let { action ->
        val deleting = action == DemoExit.Delete
        AlertDialog(
            onDismissRequest = { pending = null },
            title = { Text("Simulate ${action.label}?") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    Text(if (deleting) "This resets the demo profile, preferences and progress. You cannot undo this reset. No real account is affected."
                        else "Only this preview signs out. Preferences and pending changes stay with the same profile. No real session is revoked.")
                    if (!deleting && offline) Text("Offline logout cannot confirm remote revocation.")
                }
            },
            dismissButton = { TextButton({ pending = null }) { Text("Cancel") } },
            confirmButton = {
                Button({ pending = null; exit(action) }, colors = if (deleting)
                    ButtonDefaults.buttonColors(containerColor = scheme.error, contentColor = scheme.onError)
                    else ButtonDefaults.buttonColors()) { Text("Simulate ${action.label}") }
            },
        )
    }
}

@Composable
internal fun DemoSignedOut() {
    val type = MaterialTheme.typography
    var notice by remember { mutableStateOf(false) }
    Box(Modifier.fillMaxWidth().ptCardOutline().clip(PlatinumShapes.large)) {
        DemoVista(Modifier.matchParentSize())
        val tagline = "Every achievement. Every journey."
        Text(tagline.replace(". ", ".\n"),
            Modifier.fillMaxWidth().clearAndSetSemantics { contentDescription = tagline }.background(Brush.verticalGradient(listOf(Ink.copy(alpha = 0f),
                Ink.copy(alpha = .84f), Ink))).padding(horizontal = 20.dp).padding(top = 120.dp, bottom = 22.dp),
            color = White, style = type.headlineMedium, fontWeight = FontWeight.Bold)
    }
    Text("Find your next achievement, follow spoiler-safe guides and keep your progress in one place.",
        style = type.bodyLarge)
    PtCard(Modifier.fillMaxWidth()) {
        PtSectionHeader("Four supported games")
        Text("Import your full accessible Steam library. Tracking and guides start with these four games.",
            color = MaterialTheme.colorScheme.onSurfaceVariant, style = type.bodyMedium)
        Spacer(Modifier.height(12.dp))
        pilots.chunked(2).forEach { pair ->
            Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                pair.forEach { game ->
                    Box(Modifier.weight(1f).clip(PlatinumShapes.medium)) {
                        DemoLandscape(game, Modifier.matchParentSize())
                        Text(game.title, Modifier.fillMaxWidth().background(Brush.verticalGradient(
                            listOf(Ink.copy(alpha = .1f), Ink.copy(alpha = .8f)),
                            endY = with(LocalDensity.current) { 38.dp.toPx() }))
                            .padding(horizontal = 10.dp).padding(top = 38.dp, bottom = 8.dp),
                            color = White, style = type.labelLarge, fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
    }
    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
        PtButton({ notice = true }, Modifier.fillMaxWidth()) { Text("Sign in with Steam") }
        Spacer(Modifier.height(8.dp))
        Text("Demo only · First sign-in requires a connection.", style = type.bodySmall)
    }
    if (notice) AlertDialog(
        onDismissRequest = { notice = false },
        title = { Text("Sign-in preview") },
        text = { Text("This demo does not connect to Steam or sign you in.") },
        confirmButton = { TextButton({ notice = false }) { Text("Close") } },
    )
}
