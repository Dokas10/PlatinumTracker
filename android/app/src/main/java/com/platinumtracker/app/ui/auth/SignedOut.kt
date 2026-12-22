package com.platinumtracker.app.ui.auth

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.platinumtracker.app.ui.components.*
import com.platinumtracker.app.ui.theme.*

private val supported = listOf(1145360 to "Hades", 620 to "Portal 2", 413150 to "Stardew Valley", 105600 to "Terraria")

@Composable
internal fun SignedOutIntroduction() {
    val type = MaterialTheme.typography
    Box(Modifier.fillMaxWidth().ptCardOutline().clip(PlatinumShapes.large)) {
        Vista(Modifier.matchParentSize())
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
        Text("Tracking and guides initially support only these four games.",
            color = MaterialTheme.colorScheme.onSurfaceVariant, style = type.bodyMedium)
        Spacer(Modifier.height(12.dp))
        supported.chunked(2).forEach { pair ->
            Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                pair.forEach { game ->
                    Box(Modifier.weight(1f).clip(PlatinumShapes.medium)) {
                        GameLandscape(game.first, Modifier.matchParentSize())
                        Text(game.second, Modifier.fillMaxWidth().background(Brush.verticalGradient(
                            listOf(Ink.copy(alpha = .1f), Ink.copy(alpha = .8f)),
                            endY = with(LocalDensity.current) { 38.dp.toPx() }))
                            .padding(horizontal = 10.dp).padding(top = 38.dp, bottom = 8.dp),
                            color = White, style = type.labelLarge, fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
    }
}
