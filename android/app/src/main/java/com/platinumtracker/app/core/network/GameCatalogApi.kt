package com.platinumtracker.app.core.network

import com.google.gson.annotations.SerializedName
import retrofit2.http.GET

interface GameCatalogApi {
    @GET("api/v1/games")
    suspend fun getGames(): GameCatalogResponseDto
}

data class GameCatalogResponseDto(
    @SerializedName("data_source") val dataSource: String,
    val items: List<GameCatalogItemDto>,
)

data class GameCatalogItemDto(
    @SerializedName("app_id") val appId: Int,
    val name: String,
    @SerializedName("artwork_url") val artworkUrl: String?,
    @SerializedName("metadata_updated_at") val metadataUpdatedAt: String?,
)
