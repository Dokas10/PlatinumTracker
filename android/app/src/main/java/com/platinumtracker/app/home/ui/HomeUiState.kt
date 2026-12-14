package com.platinumtracker.app.home.ui

sealed interface HomeUiState {
    data object Loading : HomeUiState

    data class Connected(
        val status: String,
        val checkedAtEpochMillis: Long,
    ) : HomeUiState

    data class Error(
        val message: String,
        val lastKnownStatus: String?,
    ) : HomeUiState
}
