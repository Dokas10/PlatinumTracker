package com.platinumtracker.app.achievements.ui

import com.platinumtracker.app.achievements.data.AchievementCatalog
import com.platinumtracker.app.achievements.data.AchievementCatalogRepository
import com.platinumtracker.app.achievements.data.AchievementCatalogResult
import com.platinumtracker.app.achievements.data.AchievementDefinition
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class AchievementCatalogViewModelTest {
    private val dispatcher: TestDispatcher = StandardTestDispatcher()

    @Before fun setMain() { Dispatchers.setMain(dispatcher) }
    @After fun resetMain() { Dispatchers.resetMain() }

    @Test
    fun selectGame_emitsLoadingThenSuccess() = runTest(dispatcher) {
        val catalog = sampleCatalog()
        val result = CompletableDeferred<AchievementCatalogResult>()
        val viewModel = AchievementCatalogViewModel(DeferredRepository(result))

        viewModel.selectGame(620)
        runCurrent()
        assertEquals(AchievementCatalogUiState.Loading(620), viewModel.uiState.value)
        result.complete(AchievementCatalogResult.Success(catalog))
        advanceUntilIdle()
        assertEquals(AchievementCatalogUiState.Success(catalog), viewModel.uiState.value)
    }

    @Test
    fun selectGame_emitsEmptyWhenDefinitionsAreAbsent() = runTest(dispatcher) {
        val catalog = sampleCatalog(achievements = emptyList())
        val viewModel = AchievementCatalogViewModel(FakeRepository(AchievementCatalogResult.Success(catalog)))

        viewModel.selectGame(620)
        advanceUntilIdle()
        assertEquals(AchievementCatalogUiState.Empty(620, "fixture", "fixture"), viewModel.uiState.value)
    }

    @Test
    fun selectGame_emitsErrorOnFailure() = runTest(dispatcher) {
        val viewModel = AchievementCatalogViewModel(FakeRepository(AchievementCatalogResult.Failure("offline")))

        viewModel.selectGame(620)
        advanceUntilIdle()
        assertEquals(AchievementCatalogUiState.Error(620, "offline"), viewModel.uiState.value)
    }

    private fun sampleCatalog(achievements: List<AchievementDefinition> = listOf(
        AchievementDefinition("ACH_WIN", "Winner", "Win", null, false, 0),
    )) = AchievementCatalog(620, "fixture", "fixture", achievements)

    private class FakeRepository(private val result: AchievementCatalogResult) : AchievementCatalogRepository {
        override suspend fun loadCatalog(appId: Int): AchievementCatalogResult = result
    }

    private class DeferredRepository(
        private val result: CompletableDeferred<AchievementCatalogResult>,
    ) : AchievementCatalogRepository {
        override suspend fun loadCatalog(appId: Int): AchievementCatalogResult = result.await()
    }
}
