package com.platinumtracker.app.achievements.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import com.platinumtracker.app.achievements.data.AchievementCatalogRepository

class AchievementCatalogViewModelFactory(
    private val repository: AchievementCatalogRepository,
) : ViewModelProvider.Factory {
    @Suppress("UNCHECKED_CAST")
    override fun <T : ViewModel> create(modelClass: Class<T>): T {
        require(modelClass.isAssignableFrom(AchievementCatalogViewModel::class.java))
        return AchievementCatalogViewModel(repository) as T
    }
}
