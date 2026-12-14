package com.platinumtracker.app.home.data

import com.platinumtracker.app.core.database.BackendHealthDao
import com.platinumtracker.app.core.database.BackendHealthEntity
import com.platinumtracker.app.core.network.HealthApi
import com.platinumtracker.app.core.network.HealthResponse
import com.platinumtracker.app.core.network.BackendUrlNotConfiguredException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.IOException

class HealthRepositoryTest {
    @Test
    fun checkBackend_savesSuccessfulResponse() = runBlocking {
        val dao = FakeHealthDao()
        val repository = HealthRepositoryImpl(
            healthApi = FakeHealthApi(HealthResponse("ok")),
            healthDao = dao,
            clock = { 123L },
        )

        assertEquals(HealthCheckResult.Success("ok", 123L), repository.checkBackend())
        assertEquals(BackendHealthEntity(status = "ok", checkedAtEpochMillis = 123L), dao.saved)
    }

    @Test
    fun checkBackend_returnsErrorAndCachedStatusOnNetworkFailure() = runBlocking {
        val dao = FakeHealthDao().apply {
            saved = BackendHealthEntity(status = "ok", checkedAtEpochMillis = 100L)
        }
        val repository = HealthRepositoryImpl(
            healthApi = FakeHealthApi(failure = IOException("offline")),
            healthDao = dao,
        )

        assertEquals(
            HealthCheckResult.Failure(
                message = "Unable to reach the backend. Check that it is running and try again.",
                lastKnownStatus = "ok",
            ),
            repository.checkBackend(),
        )
    }

    @Test
    fun checkBackend_reportsMissingReleaseUrlClearly() = runBlocking {
        val repository = HealthRepositoryImpl(
            healthApi = FakeHealthApi(failure = BackendUrlNotConfiguredException()),
            healthDao = FakeHealthDao(),
        )

        assertEquals(
            HealthCheckResult.Failure(
                message = "Backend URL is not configured for this build.",
                lastKnownStatus = null,
            ),
            repository.checkBackend(),
        )
    }

    @Test(expected = CancellationException::class)
    fun checkBackend_propagatesCoroutineCancellation() {
        runBlocking {
            val repository = HealthRepositoryImpl(
                healthApi = FakeHealthApi(failure = CancellationException("cancelled")),
                healthDao = FakeHealthDao(),
            )
            repository.checkBackend()
        }
    }

    private class FakeHealthApi(
        private val response: HealthResponse? = null,
        private val failure: Exception? = null,
    ) : HealthApi {
        override suspend fun getHealth(): HealthResponse {
            failure?.let { throw it }
            return requireNotNull(response)
        }
    }

    private class FakeHealthDao : BackendHealthDao {
        var saved: BackendHealthEntity? = null

        override suspend fun getById(id: Int): BackendHealthEntity? = saved

        override suspend fun save(health: BackendHealthEntity) {
            saved = health
        }
    }
}
