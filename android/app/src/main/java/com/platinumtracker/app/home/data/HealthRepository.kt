package com.platinumtracker.app.home.data

interface HealthRepository {
    suspend fun checkBackend(): HealthCheckResult
}
