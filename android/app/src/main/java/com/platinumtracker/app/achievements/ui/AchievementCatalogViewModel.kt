package com.platinumtracker.app.achievements.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.platinumtracker.app.achievements.data.AchievementCatalogRepository
import com.platinumtracker.app.achievements.data.AchievementCatalogResult
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

class AchievementCatalogViewModel(
    private val repository: AchievementCatalogRepository,
) : ViewModel() {
    private val _uiState = MutableStateFlow<AchievementCatalogUiState>(AchievementCatalogUiState.Unselected)
    val uiState: StateFlow<AchievementCatalogUiState> = _uiState.asStateFlow()

    private var selectedAppId: Int? = null
    private var loadJob: Job? = null

    fun selectGame(appId: Int) {
        selectedAppId = appId
        load(appId)
    }

    fun retry() {
        selectedAppId?.let(::load)
    }

    private fun load(appId: Int) {
        loadJob?.cancel()
        loadJob = viewModelScope.launch {
            _uiState.value = AchievementCatalogUiState.Loading(appId)
            try {
                _uiState.value = when (val result = repository.loadCatalog(appId)) {
                    is AchievementCatalogResult.Failure ->
                        AchievementCatalogUiState.Error(appId, result.message)

                    is AchievementCatalogResult.Success -> {
                        val catalog = result.catalog
                        if (catalog.achievements.isEmpty()) {
                            AchievementCatalogUiState.Empty(
                                appId = catalog.appId,
                                dataSource = catalog.dataSource,
                                schemaStatus = catalog.schemaStatus,
                            )
                        } else {
                            AchievementCatalogUiState.Success(catalog)
                        }
                    }
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                _uiState.value = AchievementCatalogUiState.Error(
                    appId,
                    "Unable to load synthetic achievement definitions. Check the backend connection and retry.",
                )
            }
        }
    }
}
