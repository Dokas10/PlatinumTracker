package com.platinumtracker.app.games.ui

import com.platinumtracker.app.games.data.CatalogGame
import com.platinumtracker.app.games.data.GameCatalogSource

sealed interface GameCatalogUiState {
    data object Loading : GameCatalogUiState

    data class Success(
        val source: GameCatalogSource,
        val games: List<CatalogGame>,
    ) : GameCatalogUiState

    data class Error(val message: String) : GameCatalogUiState
}
