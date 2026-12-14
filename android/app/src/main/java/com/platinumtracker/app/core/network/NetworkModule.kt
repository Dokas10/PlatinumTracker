package com.platinumtracker.app.core.network

import com.platinumtracker.app.BuildConfig
import retrofit2.Retrofit
import retrofit2.converter.gson.GsonConverterFactory

object NetworkModule {
    fun createHealthApi(baseUrl: String = BuildConfig.BACKEND_BASE_URL): HealthApi =
        createRetrofitOrNull(baseUrl)?.create(HealthApi::class.java) ?: UnconfiguredHealthApi

    fun createGameCatalogApi(baseUrl: String = BuildConfig.BACKEND_BASE_URL): GameCatalogApi =
        createRetrofitOrNull(baseUrl)?.create(GameCatalogApi::class.java) ?: UnconfiguredGameCatalogApi

    fun createAchievementCatalogApi(
        baseUrl: String = BuildConfig.BACKEND_BASE_URL,
    ): AchievementCatalogApi =
        createRetrofitOrNull(baseUrl)?.create(AchievementCatalogApi::class.java)
            ?: UnconfiguredAchievementCatalogApi

    private fun createRetrofitOrNull(baseUrl: String): Retrofit? {
        if (baseUrl.isBlank()) return null
        val normalizedUrl = if (baseUrl.endsWith('/')) baseUrl else "$baseUrl/"
        return try {
            Retrofit.Builder()
                .baseUrl(normalizedUrl)
                .addConverterFactory(GsonConverterFactory.create())
                .build()
        } catch (_: IllegalArgumentException) {
            null
        }
    }
}

private object UnconfiguredHealthApi : HealthApi {
    override suspend fun getHealth(): HealthResponse = throw BackendUrlNotConfiguredException()
}

private object UnconfiguredGameCatalogApi : GameCatalogApi {
    override suspend fun getGames(): GameCatalogResponseDto = throw BackendUrlNotConfiguredException()
}

private object UnconfiguredAchievementCatalogApi : AchievementCatalogApi {
    override suspend fun getCatalog(appId: Int): AchievementCatalogResponseDto =
        throw BackendUrlNotConfiguredException()
}

class BackendUrlNotConfiguredException : IllegalStateException("Backend URL is not configured.")
