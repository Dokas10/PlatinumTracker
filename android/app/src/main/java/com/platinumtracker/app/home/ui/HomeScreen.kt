package com.platinumtracker.app.home.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.platinumtracker.app.achievements.ui.AchievementCatalogUiState
import com.platinumtracker.app.achievements.ui.AchievementCatalogViewModel
import com.platinumtracker.app.games.ui.GameCatalogUiState
import com.platinumtracker.app.games.ui.GameCatalogViewModel
import java.text.DateFormat
import java.util.Date

@Composable
fun HomeScreen(
    healthViewModel: HomeViewModel,
    gameCatalogViewModel: GameCatalogViewModel,
    achievementCatalogViewModel: AchievementCatalogViewModel,
) {
    val healthState by healthViewModel.uiState.collectAsStateWithLifecycle()
    val gamesState by gameCatalogViewModel.uiState.collectAsStateWithLifecycle()
    val achievementState by achievementCatalogViewModel.uiState.collectAsStateWithLifecycle()
    HomeScreenContent(
        healthState = healthState,
        gamesState = gamesState,
        achievementState = achievementState,
        onHealthRetry = healthViewModel::refresh,
        onGamesRetry = gameCatalogViewModel::load,
        onGameSelected = achievementCatalogViewModel::selectGame,
        onAchievementsRetry = achievementCatalogViewModel::retry,
    )
}

@Composable
internal fun HomeScreenContent(
    healthState: HomeUiState,
    gamesState: GameCatalogUiState,
    achievementState: AchievementCatalogUiState,
    onHealthRetry: () -> Unit,
    onGamesRetry: () -> Unit,
    onGameSelected: (Int) -> Unit,
    onAchievementsRetry: () -> Unit,
) {
    Scaffold { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(24.dp),
            verticalArrangement = Arrangement.Top,
            horizontalAlignment = Alignment.Start,
        ) {
            Text("Platinum Tracker", style = MaterialTheme.typography.headlineMedium)
            Spacer(Modifier.height(24.dp))
            when (healthState) {
                HomeUiState.Loading -> {
                    CircularProgressIndicator(modifier = Modifier.align(Alignment.CenterHorizontally))
                    Spacer(Modifier.height(12.dp))
                    Text("Checking backend connection…")
                }

                is HomeUiState.Connected -> {
                    Text("Backend connected", style = MaterialTheme.typography.titleLarge)
                    Text("Status: ${healthState.status}")
                    Text("Checked ${formatTime(healthState.checkedAtEpochMillis)}")
                    Spacer(Modifier.height(16.dp))
                    Button(onClick = onHealthRetry) { Text("Check again") }
                }

                is HomeUiState.Error -> {
                    Text("Backend connection failed", style = MaterialTheme.typography.titleLarge)
                    Text(healthState.message)
                    healthState.lastKnownStatus?.let { Text("Last known status: $it") }
                    Spacer(Modifier.height(16.dp))
                    Button(onClick = onHealthRetry) { Text("Retry health check") }
                }
            }

            Spacer(Modifier.height(32.dp))
            Text("Games", style = MaterialTheme.typography.titleLarge)
            Spacer(Modifier.height(8.dp))
            when (gamesState) {
                GameCatalogUiState.Loading -> {
                    CircularProgressIndicator(modifier = Modifier.align(Alignment.CenterHorizontally))
                    Spacer(Modifier.height(12.dp))
                    Text("Loading games…")
                }

                is GameCatalogUiState.Success -> {
                    Text(gamesState.source.label, style = MaterialTheme.typography.bodySmall)
                    Spacer(Modifier.height(8.dp))
                    gamesState.games.forEach { game ->
                        TextButton(onClick = { onGameSelected(game.appId) }) {
                            Text("${game.name}  •  App ID ${game.appId}")
                        }
                    }
                }

                is GameCatalogUiState.Error -> {
                    Text(gamesState.message)
                    Spacer(Modifier.height(8.dp))
                    Button(onClick = onGamesRetry) { Text("Retry games") }
                }
            }

            Spacer(Modifier.height(32.dp))
            Text("Achievement definitions", style = MaterialTheme.typography.titleLarge)
            Text(
                "Synthetic sample definitions only. These are not Steam-confirmed achievements; no player progress is shown.",
                style = MaterialTheme.typography.bodySmall,
            )
            Spacer(Modifier.height(8.dp))
            when (achievementState) {
                AchievementCatalogUiState.Unselected ->
                    Text("Choose one of the pilot games above to view its sample definitions.")

                is AchievementCatalogUiState.Loading -> {
                    CircularProgressIndicator(modifier = Modifier.align(Alignment.CenterHorizontally))
                    Text("Loading synthetic definitions for App ID ${achievementState.appId}…")
                }

                is AchievementCatalogUiState.Success -> {
                    Text(
                        "Synthetic fixture data  •  App ID ${achievementState.catalog.appId}",
                        style = MaterialTheme.typography.bodySmall,
                    )
                    Spacer(Modifier.height(8.dp))
                    achievementState.catalog.achievements.forEach { definition ->
                        Text(
                            "${definition.displayOrder + 1}. ${definition.displayName}",
                            style = MaterialTheme.typography.titleMedium,
                        )
                        Text("API name: ${definition.apiName}")
                        Text(definition.description)
                        if (definition.hidden) Text("Hidden in fixture data")
                        Spacer(Modifier.height(12.dp))
                    }
                }

                is AchievementCatalogUiState.Empty -> {
                    Text("No synthetic sample definitions are available for App ID ${achievementState.appId}.")
                }

                is AchievementCatalogUiState.Error -> {
                    Text("App ID ${achievementState.appId}: ${achievementState.message}")
                    Spacer(Modifier.height(8.dp))
                    Button(onClick = onAchievementsRetry) { Text("Retry definitions") }
                }
            }
        }
    }
}

private fun formatTime(epochMillis: Long): String =
    DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT).format(Date(epochMillis))
