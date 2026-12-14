package com.platinumtracker.app.games.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import com.platinumtracker.app.games.data.GameCatalogRepository

class GameCatalogViewModelFactory(
    private val repository: GameCatalogRepository,
) : ViewModelProvider.Factory {
    @Suppress("UNCHECKED_CAST")
    override fun <T : ViewModel> create(modelClass: Class<T>): T {
        require(modelClass.isAssignableFrom(GameCatalogViewModel::class.java))
        return GameCatalogViewModel(repository) as T
    }
}
