package com.platinumtracker.app.core.preferences

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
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
                    when (step) {
                        0 -> module.prepareWrite(ThemeMode.DARK)()
                        1 -> {
                            withTimeout(5000) { module.themeMode.first { it == ThemeMode.DARK } }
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
