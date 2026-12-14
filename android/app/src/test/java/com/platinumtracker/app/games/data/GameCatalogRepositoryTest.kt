package com.platinumtracker.app.games.data

import com.google.gson.Gson
import com.platinumtracker.app.core.network.GameCatalogApi
import com.platinumtracker.app.core.network.GameCatalogItemDto
import com.platinumtracker.app.core.network.GameCatalogResponseDto
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.IOException

class GameCatalogRepositoryTest {
    @Test
    fun loadCatalog_mapsFixtureMarkerAndGameFields() = runBlocking {
        val api = FakeGameCatalogApi(
            GameCatalogResponseDto(
                dataSource = "fixture",
                items = listOf(
                    GameCatalogItemDto(
                        appId = 620,
                        name = "Portal 2",
                        artworkUrl = null,
                        metadataUpdatedAt = null,
                    ),
                ),
            ),
        )

        assertEquals(
            GameCatalogResult.Success(
                GameCatalog(
                    source = GameCatalogSource.FIXTURE,
                    games = listOf(
                        CatalogGame(
                            appId = 620,
                            name = "Portal 2",
                            artworkUrl = null,
                            metadataUpdatedAt = null,
                        ),
                    ),
                ),
            ),
            GameCatalogRepositoryImpl(api).loadCatalog(),
        )
    }

    @Test
    fun responseDto_mapsTheBackendSnakeCaseJsonContract() {
        val response = Gson().fromJson(
            """{"data_source":"fixture","items":[{"app_id":413150,"name":"Stardew Valley","artwork_url":null,"metadata_updated_at":null}]}""",
            GameCatalogResponseDto::class.java,
        )

        assertEquals("fixture", response.dataSource)
        assertEquals(413150, response.items.single().appId)
        assertEquals("Stardew Valley", response.items.single().name)
        assertEquals(null, response.items.single().artworkUrl)
        assertEquals(null, response.items.single().metadataUpdatedAt)
    }

    @Test
    fun loadCatalog_rejectsUnrecognizedDataSource() = runBlocking {
        val api = FakeGameCatalogApi(GameCatalogResponseDto("steam", emptyList()))

        assertEquals(
            GameCatalogResult.Failure("The backend returned an unsupported game data source."),
            GameCatalogRepositoryImpl(api).loadCatalog(),
        )
    }

    @Test
    fun loadCatalog_returnsErrorOnApiFailure() = runBlocking {
        val api = FakeGameCatalogApi(failure = IOException("offline"))

        assertEquals(
            GameCatalogResult.Failure(
                "Unable to load games. Check the backend connection and retry.",
            ),
            GameCatalogRepositoryImpl(api).loadCatalog(),
        )
    }

    private class FakeGameCatalogApi(
        private val response: GameCatalogResponseDto? = null,
        private val failure: Exception? = null,
    ) : GameCatalogApi {
        override suspend fun getGames(): GameCatalogResponseDto {
            failure?.let { throw it }
            return requireNotNull(response)
        }
    }
}
