package com.platinumtracker.app.achievements.data

import com.platinumtracker.app.core.network.AchievementCatalogApi
import kotlinx.coroutines.CancellationException

class AchievementCatalogRepositoryImpl(
    private val api: AchievementCatalogApi,
) : AchievementCatalogRepository {
    override suspend fun loadCatalog(appId: Int): AchievementCatalogResult {
        return try {
            val response = api.getCatalog(appId)
            if (response.dataSource != FIXTURE_MARKER || response.schemaStatus != FIXTURE_MARKER) {
                AchievementCatalogResult.Failure(
                    "The backend returned an unsupported achievement catalog source.",
                )
            } else {
                AchievementCatalogResult.Success(
                    AchievementCatalog(
                        appId = appId,
                        dataSource = response.dataSource,
                        schemaStatus = response.schemaStatus,
                        achievements = response.achievements
                            .sortedBy { it.displayOrder }
                            .map { definition ->
                                AchievementDefinition(
                                    apiName = definition.apiName,
                                    displayName = definition.displayName,
                                    description = definition.description,
                                    iconUrl = definition.iconUrl,
                                    hidden = definition.hidden,
                                    displayOrder = definition.displayOrder,
                                )
                            },
                    ),
                )
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            AchievementCatalogResult.Failure(
                "Unable to load synthetic achievement definitions. Check the backend connection and retry.",
            )
        }
    }

    private companion object {
        const val FIXTURE_MARKER = "fixture"
    }
}
