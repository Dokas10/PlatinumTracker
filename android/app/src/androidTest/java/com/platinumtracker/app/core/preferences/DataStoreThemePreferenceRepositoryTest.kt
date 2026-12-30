package com.platinumtracker.app.core.preferences

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import java.time.Instant
import com.platinumtracker.app.tracking.*
import java.util.UUID
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.runner.RunWith
import org.junit.Test

@RunWith(AndroidJUnit4::class)
class DataStoreThemePreferenceRepositoryTest {
    @Test
    fun reopenAfterWriteAndErasure() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val file = File(context.cacheDir, "${UUID.randomUUID()}.preferences_pb")
        val account = PreferenceAccount(PreferenceEnvironment.MOCK, UUID.randomUUID())
        try {
            repeat(3) { step ->
                val job = SupervisorJob()
                val scope = CoroutineScope(job + Dispatchers.IO)
                try {
                    val store = PreferenceDataStoreFactory.create(scope = scope) { file }
                    val module = PreferencesModule(scope) { store }
                    module.bind(account)
                    val game = TrackedGame(620, true, JourneyState.Active, Instant.EPOCH)
                    val snapshot = TrackingSnapshot("test", listOf(game), "synthetic")
                    when (step) {
                        0 -> {
                            module.prepareWrite(ThemeMode.DARK)()
                            module.prepareHome(account, snapshot, game, HomeAction.Pin)()
                            module.prepareHome(account, snapshot, game, HomeAction.View)()
                        }
                        1 -> {
                            withTimeout(5000) { module.themeMode.first { it == ThemeMode.DARK } }
                            withTimeout(5000) { module.home.first { it == HomeSelection(game.membershipKey, game.membershipKey) } }
                            val latePin = module.prepareHome(account, snapshot, game, HomeAction.Pin)
                            module.bind(account.copy(uuid = UUID.randomUUID()))
                            assertEquals(HomeSelection(), module.home.value)
                            module.bind(account)
                            module.prepareHome(account, snapshot, game, HomeAction.Unpin)()
                            latePin()
                            assertEquals(null, module.home.value.pin)
                            val late = module.prepareWrite(ThemeMode.LIGHT)
                            module.erase(account)
                            late()
                        }
                        else -> assertEquals(emptyMap<Any, Any>(), store.data.first().asMap())
                    }
                } finally {
                    job.cancelAndJoin()
                }
            }
        } finally {
            file.delete()
        }
    }
}
