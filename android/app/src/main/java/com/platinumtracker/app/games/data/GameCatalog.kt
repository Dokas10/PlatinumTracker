package com.platinumtracker.app.games.data

data class GameCatalog(
    val source: GameCatalogSource,
    val games: List<CatalogGame>,
)

enum class GameCatalogSource(val marker: String, val label: String) {
    FIXTURE(marker = "fixture", label = "Fixture catalog — sample data, not a Steam library"),
}

data class CatalogGame(
    val appId: Int,
    val name: String,
    val artworkUrl: String?,
    val metadataUpdatedAt: String?,
)

sealed interface GameCatalogResult {
    data class Success(val catalog: GameCatalog) : GameCatalogResult

    data class Failure(val message: String) : GameCatalogResult
}
