package com.platinumtracker.app.home.data

sealed interface HealthCheckResult {
    data class Success(val status: String, val checkedAtEpochMillis: Long) : HealthCheckResult

    data class Failure(
        val message: String,
        val lastKnownStatus: String?,
    ) : HealthCheckResult
}
