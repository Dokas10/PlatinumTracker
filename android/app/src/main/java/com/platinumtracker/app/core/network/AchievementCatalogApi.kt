package com.platinumtracker.app.core.network

import com.google.gson.annotations.SerializedName
import retrofit2.http.GET
import retrofit2.http.Path

interface AchievementCatalogApi {
    @GET("api/v1/games/{app_id}/achievements/catalog")
    suspend fun getCatalog(@Path("app_id") appId: Int): AchievementCatalogResponseDto
}

data class AchievementCatalogResponseDto(
    @SerializedName("data_source") val dataSource: String,
    @SerializedName("schema_status") val schemaStatus: String,
    val achievements: List<AchievementDefinitionDto>,
)

data class AchievementDefinitionDto(
    @SerializedName("api_name") val apiName: String,
    @SerializedName("display_name") val displayName: String,
    val description: String,
    @SerializedName("icon_url") val iconUrl: String?,
    val hidden: Boolean,
    @SerializedName("display_order") val displayOrder: Int,
)
