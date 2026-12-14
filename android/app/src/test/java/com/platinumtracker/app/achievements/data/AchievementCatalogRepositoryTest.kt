package com.platinumtracker.app.achievements.data

import com.google.gson.Gson
import com.platinumtracker.app.core.network.AchievementCatalogApi
import com.platinumtracker.app.core.network.AchievementCatalogResponseDto
import com.platinumtracker.app.core.network.AchievementDefinitionDto
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test

class AchievementCatalogRepositoryTest {
    @Test
    fun responseDto_mapsTheExactSnakeCaseContract() {
        val response = Gson().fromJson(
            """{"data_source":"fixture","schema_status":"fixture","achievements":[{"api_name":"ACH_WIN","display_name":"Winner","description":"Win once","icon_url":null,"hidden":false,"display_order":2}]}""",
            AchievementCatalogResponseDto::class.java,
        )

        assertEquals("fixture", response.dataSource)
        assertEquals("fixture", response.schemaStatus)
        assertEquals("ACH_WIN", response.achievements.single().apiName)
        assertEquals(null, response.achievements.single().iconUrl)
        assertEquals(2, response.achievements.single().displayOrder)
    }

    @Test
    fun loadCatalog_mapsAndOrdersSyntheticDefinitions() = runBlocking {
        val api = FakeAchievementCatalogApi(
            AchievementCatalogResponseDto(
                "fixture", "fixture", listOf(definition("LATER", 3), definition("FIRST", 0)),
            ),
        )

        assertEquals(
            AchievementCatalogResult.Success(
                AchievementCatalog(
                    appId = 620,
                    dataSource = "fixture",
                    schemaStatus = "fixture",
                    achievements = listOf(
                        AchievementDefinition("FIRST", "FIRST title", "description", null, false, 0),
                        AchievementDefinition("LATER", "LATER title", "description", null, false, 3),
                    ),
                ),
            ),
            AchievementCatalogRepositoryImpl(api).loadCatalog(620),
        )
        assertEquals(620, api.requestedAppId)
    }

    @Test
    fun loadCatalog_rejectsNonFixtureMarkers() = runBlocking {
        val api = FakeAchievementCatalogApi(AchievementCatalogResponseDto("steam", "fixture", emptyList()))

        assertEquals(
            AchievementCatalogResult.Failure("The backend returned an unsupported achievement catalog source."),
            AchievementCatalogRepositoryImpl(api).loadCatalog(620),
        )
    }

    private fun definition(name: String, order: Int) =
        AchievementDefinitionDto(name, "$name title", "description", null, false, order)

    private class FakeAchievementCatalogApi(
        private val response: AchievementCatalogResponseDto,
    ) : AchievementCatalogApi {
        var requestedAppId: Int? = null
        override suspend fun getCatalog(appId: Int): AchievementCatalogResponseDto {
            requestedAppId = appId
            return response
        }
    }
}
