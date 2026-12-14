package com.platinumtracker.app.games.data

import com.platinumtracker.app.core.network.GameCatalogApi
import kotlinx.coroutines.CancellationException

class GameCatalogRepositoryImpl(
    private val api: GameCatalogApi,
) : GameCatalogRepository {
    override suspend fun loadCatalog(): GameCatalogResult {
        return try {
            val response = api.getGames()
            val source = GameCatalogSource.entries.firstOrNull { it.marker == response.dataSource }
            if (source == null) {
                GameCatalogResult.Failure("The backend returned an unsupported game data source.")
            } else {
                GameCatalogResult.Success(
                    GameCatalog(
                        source = source,
                        games = response.items.map { item ->
                            CatalogGame(
                                appId = item.appId,
                                name = item.name,
                                artworkUrl = item.artworkUrl,
                                metadataUpdatedAt = item.metadataUpdatedAt,
                            )
                        },
                    ),
                )
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            GameCatalogResult.Failure("Unable to load games. Check the backend connection and retry.")
        }
    }
}
