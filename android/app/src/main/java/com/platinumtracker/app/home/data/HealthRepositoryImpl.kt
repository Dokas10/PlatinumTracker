package com.platinumtracker.app.home.data

import com.platinumtracker.app.core.database.BackendHealthDao
import com.platinumtracker.app.core.database.BackendHealthEntity
import com.platinumtracker.app.core.network.HealthApi
import com.platinumtracker.app.core.network.BackendUrlNotConfiguredException
import kotlinx.coroutines.CancellationException

class HealthRepositoryImpl(
    private val healthApi: HealthApi,
    private val healthDao: BackendHealthDao,
    private val clock: () -> Long = System::currentTimeMillis,
) : HealthRepository {
    override suspend fun checkBackend(): HealthCheckResult {
        return try {
            val response = healthApi.getHealth()
            val checkedAt = clock()
            healthDao.save(
                BackendHealthEntity(
                    status = response.status,
                    checkedAtEpochMillis = checkedAt,
                ),
            )
            HealthCheckResult.Success(response.status, checkedAt)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: BackendUrlNotConfiguredException) {
            HealthCheckResult.Failure(
                message = "Backend URL is not configured for this build.",
                lastKnownStatus =
                    healthDao.getById(BackendHealthEntity.SINGLETON_ID)?.status,
            )
        } catch (_: Exception) {
            HealthCheckResult.Failure(
                message = "Unable to reach the backend. Check that it is running and try again.",
                lastKnownStatus =
                    healthDao.getById(BackendHealthEntity.SINGLETON_ID)?.status,
            )
        }
    }
}
