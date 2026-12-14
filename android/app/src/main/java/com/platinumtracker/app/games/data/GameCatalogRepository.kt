package com.platinumtracker.app.games.data

interface GameCatalogRepository {
    suspend fun loadCatalog(): GameCatalogResult
}
