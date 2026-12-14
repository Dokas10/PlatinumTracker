package com.platinumtracker.app.achievements.data

interface AchievementCatalogRepository {
    suspend fun loadCatalog(appId: Int): AchievementCatalogResult
}
