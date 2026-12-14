package com.platinumtracker.app.games.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.platinumtracker.app.games.data.GameCatalogRepository
import com.platinumtracker.app.games.data.GameCatalogResult
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

class GameCatalogViewModel(
    private val repository: GameCatalogRepository,
) : ViewModel() {
    private val _uiState = MutableStateFlow<GameCatalogUiState>(GameCatalogUiState.Loading)
    val uiState: StateFlow<GameCatalogUiState> = _uiState.asStateFlow()
    private var loadJob: Job? = null

    init {
        load()
    }

    fun load() {
        loadJob?.cancel()
        loadJob = viewModelScope.launch {
            _uiState.value = GameCatalogUiState.Loading
            try {
                _uiState.value = when (val result = repository.loadCatalog()) {
                    is GameCatalogResult.Success -> GameCatalogUiState.Success(
                        source = result.catalog.source,
                        games = result.catalog.games,
                    )

                    is GameCatalogResult.Failure -> GameCatalogUiState.Error(result.message)
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                _uiState.value = GameCatalogUiState.Error(
                    "Unable to load games. Check the backend connection and retry.",
                )
            }
        }
    }
}
