package com.platinumtracker.app.home.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.platinumtracker.app.home.data.HealthCheckResult
import com.platinumtracker.app.home.data.HealthRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

class HomeViewModel(
    private val repository: HealthRepository,
) : ViewModel() {
    private val _uiState = MutableStateFlow<HomeUiState>(HomeUiState.Loading)
    val uiState: StateFlow<HomeUiState> = _uiState.asStateFlow()
    private var checkJob: Job? = null

    init {
        refresh()
    }

    fun refresh() {
        checkJob?.cancel()
        checkJob = viewModelScope.launch {
            _uiState.value = HomeUiState.Loading
            try {
                _uiState.value = when (val result = repository.checkBackend()) {
                    is HealthCheckResult.Success ->
                        HomeUiState.Connected(
                            status = result.status,
                            checkedAtEpochMillis = result.checkedAtEpochMillis,
                        )

                    is HealthCheckResult.Failure ->
                        HomeUiState.Error(
                            message = result.message,
                            lastKnownStatus = result.lastKnownStatus,
                        )
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                _uiState.value = HomeUiState.Error(
                    message = "Unable to reach the backend. Check that it is running and try again.",
                    lastKnownStatus = null,
                )
            }
        }
    }
}
