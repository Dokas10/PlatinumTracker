package com.platinumtracker.app.core.preferences

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.preferencesDataStore
import java.io.IOException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.retryWhen
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

private val Context.preferences by preferencesDataStore(name = "tracker_preferences")

// One application-owned coordinator serializes writes, invalidation and erasure.
class PreferencesModule internal constructor(
    private val scope: CoroutineScope,
    private val store: () -> DataStore<Preferences>,
) {
    constructor(context: Context) : this(
        CoroutineScope(SupervisorJob() + Dispatchers.IO),
        { context.applicationContext.preferences },
    )

    private val lock = Mutex()
    private val current = MutableStateFlow(ThemeMode.SYSTEM)
    val themeMode = current.asStateFlow()
    private val failed = MutableStateFlow(false)
    val saveFailed = failed.asStateFlow()
    private var observer: Job? = null
    @Volatile private var active: DataStoreThemePreferenceRepository? = null

    suspend fun bind(account: PreferenceAccount?) = lock.withLock {
        detach()
        if (account == null) return@withLock
        val binding = DataStoreThemePreferenceRepository(store(), account)
        active = binding
        observer = scope.launch {
            binding.themeMode.retryWhen { error, attempt ->
                if (error !is IOException) return@retryWhen false
                emit(ThemeMode.SYSTEM)
                delay(1_000L shl attempt.coerceAtMost(5).toInt())
                true
            }.collect { mode ->
                lock.withLock {
                    if (active === binding) current.value = mode
                }
            }
        }
    }

    private fun detach() {
        active = null
        observer?.cancel()
        observer = null
        current.value = ThemeMode.SYSTEM
        failed.value = false
    }

    // Capture synchronously at the UI boundary, before any coroutine dispatch.
    fun prepareWrite(mode: ThemeMode): suspend () -> Unit {
        val binding = active
        return {
            lock.withLock {
                if (binding != null && active === binding) {
                    failed.value = try {
                        binding.setThemeMode(mode)
                        false
                    } catch (_: IOException) {
                        true
                    }
                }
            }
        }
    }

    suspend fun erase(account: PreferenceAccount) {
        lock.withLock {
            if (active?.account == account) detach()
            store().edit { it.remove(account.themeKey) }
        }
    }
}
