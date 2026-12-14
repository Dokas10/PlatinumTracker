package com.platinumtracker.app.games.ui

import com.platinumtracker.app.games.data.CatalogGame
import com.platinumtracker.app.games.data.GameCatalog
import com.platinumtracker.app.games.data.GameCatalogRepository
import com.platinumtracker.app.games.data.GameCatalogResult
import com.platinumtracker.app.games.data.GameCatalogSource
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class GameCatalogViewModelTest {
    private val dispatcher: TestDispatcher = StandardTestDispatcher()

    @Before
    fun setMainDispatcher() {
        Dispatchers.setMain(dispatcher)
    }

    @After
    fun resetMainDispatcher() {
        Dispatchers.resetMain()
    }

    @Test
    fun initialLoad_emitsFixtureSuccess() = runTest(dispatcher) {
        val catalog = GameCatalog(
            source = GameCatalogSource.FIXTURE,
            games = listOf(CatalogGame(620, "Portal 2", null, null)),
        )
        val viewModel = GameCatalogViewModel(
            FakeGameCatalogRepository(GameCatalogResult.Success(catalog)),
        )

        assertEquals(GameCatalogUiState.Loading, viewModel.uiState.value)
        advanceUntilIdle()

        assertEquals(
            GameCatalogUiState.Success(GameCatalogSource.FIXTURE, catalog.games),
            viewModel.uiState.value,
        )
    }

    @Test
    fun initialLoad_emitsErrorState() = runTest(dispatcher) {
        val viewModel = GameCatalogViewModel(
            FakeGameCatalogRepository(GameCatalogResult.Failure("offline")),
        )

        advanceUntilIdle()

        assertEquals(GameCatalogUiState.Error("offline"), viewModel.uiState.value)
    }

    private class FakeGameCatalogRepository(
        private val result: GameCatalogResult,
    ) : GameCatalogRepository {
        override suspend fun loadCatalog(): GameCatalogResult = result
    }
}
