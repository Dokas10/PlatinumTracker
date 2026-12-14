package com.platinumtracker.app.achievements.ui

import com.platinumtracker.app.achievements.data.AchievementCatalog

sealed interface AchievementCatalogUiState {
    data object Unselected : AchievementCatalogUiState

    data class Loading(val appId: Int) : AchievementCatalogUiState

    data class Success(val catalog: AchievementCatalog) : AchievementCatalogUiState

    data class Empty(
        val appId: Int,
        val dataSource: String,
        val schemaStatus: String,
    ) : AchievementCatalogUiState

    data class Error(val appId: Int, val message: String) : AchievementCatalogUiState
}
