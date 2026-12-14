package com.platinumtracker.app.home.ui

import com.platinumtracker.app.home.data.HealthCheckResult
import com.platinumtracker.app.home.data.HealthRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class HomeViewModelTest {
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
    fun initialCheck_emitsConnectedStateOnSuccess() = runTest(dispatcher) {
        val viewModel = HomeViewModel(
            FakeHealthRepository(HealthCheckResult.Success("ok", 123L)),
        )

        assertEquals(HomeUiState.Loading, viewModel.uiState.value)
        advanceUntilIdle()

        assertEquals(HomeUiState.Connected("ok", 123L), viewModel.uiState.value)
    }

    @Test
    fun initialCheck_emitsErrorStateOnFailure() = runTest(dispatcher) {
        val viewModel = HomeViewModel(
            FakeHealthRepository(HealthCheckResult.Failure("offline", "ok")),
        )

        advanceUntilIdle()

        assertEquals(HomeUiState.Error("offline", "ok"), viewModel.uiState.value)
    }

    @Test
    fun retry_cancelsPreviousCheckAndShowsLoadingUntilComplete() = runTest(dispatcher) {
        val repository = BlockingFirstHealthRepository()
        val viewModel = HomeViewModel(repository)
        runCurrent()

        assertEquals(HomeUiState.Loading, viewModel.uiState.value)
        viewModel.refresh()
        advanceUntilIdle()

        assertEquals(1, repository.cancelledCalls)
        assertEquals(HomeUiState.Connected("ok", 456L), viewModel.uiState.value)
    }

    private class FakeHealthRepository(
        private val result: HealthCheckResult,
    ) : HealthRepository {
        override suspend fun checkBackend(): HealthCheckResult = result
    }

    private class BlockingFirstHealthRepository : HealthRepository {
        private var calls = 0
        var cancelledCalls = 0

        override suspend fun checkBackend(): HealthCheckResult {
            calls += 1
            if (calls == 1) {
                try {
                    awaitCancellation()
                } finally {
                    cancelledCalls += 1
                }
            }
            return HealthCheckResult.Success("ok", 456L)
        }
    }
}
