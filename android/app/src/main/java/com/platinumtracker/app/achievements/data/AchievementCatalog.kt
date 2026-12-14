package com.platinumtracker.app.achievements.data

data class AchievementCatalog(
    val appId: Int,
    val dataSource: String,
    val schemaStatus: String,
    val achievements: List<AchievementDefinition>,
)

data class AchievementDefinition(
    val apiName: String,
    val displayName: String,
    val description: String,
    val iconUrl: String?,
    val hidden: Boolean,
    val displayOrder: Int,
)

sealed interface AchievementCatalogResult {
    data class Success(val catalog: AchievementCatalog) : AchievementCatalogResult

    data class Failure(val message: String) : AchievementCatalogResult
}
