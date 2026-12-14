package com.platinumtracker.app.core.network

import retrofit2.http.GET

interface HealthApi {
    @GET("health")
    suspend fun getHealth(): HealthResponse
}
