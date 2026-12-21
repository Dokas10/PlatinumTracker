package com.platinumtracker.app.core.preferences

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.preferencesOf
import com.platinumtracker.app.settings.ui.ThemePreferenceViewModel
import java.io.IOException
import java.util.UUID
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class ThemePreferenceViewModelTest {
    private val a = PreferenceAccount(PreferenceEnvironment.MOCK, UUID.randomUUID())
    private val b = a.copy(uuid = UUID.randomUUID())

    private class MemoryStore : DataStore<Preferences> {
        override val data = MutableStateFlow(emptyPreferences())
        override suspend fun updateData(transform: suspend (Preferences) -> Preferences): Preferences {
            return transform(data.value).also { data.value = it }
        }
    }

    @Test
    fun erasureWaitsForInFlightWriteAndClearsIt() = runTest {
        val entered = CompletableDeferred<Unit>()
        val resume = CompletableDeferred<Unit>()
        val store = object : DataStore<Preferences> {
            override val data = MutableStateFlow(emptyPreferences())
            override suspend fun updateData(transform: suspend (Preferences) -> Preferences): Preferences {
                entered.complete(Unit)
                resume.await()
                return transform(data.value).also { data.value = it }
            }
        }
        val module = PreferencesModule(backgroundScope) { store }
        module.bind(a)
        val write = module.prepareWrite(ThemeMode.DARK)
        val writing = launch { write() }
        entered.await()
        val deleting = launch { module.erase(a) }
        runCurrent()
        assertFalse(deleting.isCompleted)
        resume.complete(Unit)
        writing.join()
        deleting.join()
        runCurrent()
        assertFalse(store.data.value.contains(a.themeKey))
        assertEquals(ThemeMode.SYSTEM, module.themeMode.value)
    }

    @Test
    fun transientReadRecoversAndWriteFailureDoesNotLeakAcrossAccounts() = runTest {
        var firstRead = true
        val store = object : DataStore<Preferences> {
            override val data = flow {
                if (firstRead) {
                    firstRead = false
                    throw IOException()
                }
                emit(androidx.datastore.preferences.core.preferencesOf(a.themeKey to "DARK"))
            }

            override suspend fun updateData(transform: suspend (Preferences) -> Preferences): Preferences {
                throw IOException()
            }
        }
        val module = PreferencesModule(backgroundScope) { store }
        module.bind(a)
        runCurrent()
        assertEquals(ThemeMode.SYSTEM, module.themeMode.value)
        advanceTimeBy(1000)
        runCurrent()
        assertEquals(ThemeMode.DARK, module.themeMode.value)
        module.prepareWrite(ThemeMode.LIGHT)()
        assertTrue(module.saveFailed.value)
        module.bind(b)
        assertFalse(module.saveFailed.value)
        assertEquals(ThemeMode.SYSTEM, module.themeMode.value)
    }

    @Test
    fun wrongTypeFallsBackWithoutEndingObservation() = runTest {
        val store = MemoryStore()
        val module = PreferencesModule(backgroundScope) { store }
        module.bind(a)
        store.data.value = preferencesOf(a.themeKey to "DARK")
        runCurrent()
        assertEquals(ThemeMode.DARK, module.themeMode.value)
        store.data.value = preferencesOf(intPreferencesKey(a.themeKey.name) to 1)
        runCurrent()
        assertEquals(ThemeMode.SYSTEM, module.themeMode.value)
        module.prepareWrite(ThemeMode.LIGHT)()
        runCurrent()
        assertEquals(ThemeMode.LIGHT, module.themeMode.value)
    }

    @Test
    fun stableNamesAndFallback() {
        ThemeMode.entries.forEach { assertEquals(it, ThemeMode.parse(it.name)) }
        assertEquals(ThemeMode.SYSTEM, ThemeMode.parse(null))
        assertEquals(ThemeMode.SYSTEM, ThemeMode.parse("future"))
    }

    @Test
    fun signedOutHasNoStorage() = runTest {
        val module = PreferencesModule(backgroundScope) { error("Unexpected store access") }
        module.bind(null)
        module.prepareWrite(ThemeMode.DARK)()
        assertEquals(ThemeMode.SYSTEM, module.themeMode.value)
    }

    @Test
    fun queuedUiActionCannotCrossBindingsEvenForSameUuid() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        try {
            val store = MemoryStore()
            val module = PreferencesModule(backgroundScope) { store }
            val vm = ThemePreferenceViewModel(module)
            module.bind(a)
            vm.setThemeMode(ThemeMode.DARK)
            module.bind(b)
            module.bind(a)
            runCurrent()
            assertEquals(emptyPreferences(), store.data.value)
            vm.setThemeMode(ThemeMode.LIGHT)
            runCurrent()
            assertEquals(ThemeMode.LIGHT, vm.themeMode.value)
            module.prepareWrite(ThemeMode.DARK)()
            module.bind(b)
            assertEquals(ThemeMode.SYSTEM, vm.themeMode.value)
            runCurrent()
            assertEquals(ThemeMode.SYSTEM, vm.themeMode.value)
            assertEquals(1, store.data.subscriptionCount.value)
            module.bind(null)
            runCurrent()
            assertEquals(0, store.data.subscriptionCount.value)
        } finally {
            Dispatchers.resetMain()
        }
    }

    @Test
    fun logoutRetainsDeletionFencesAndOtherEnvironmentSurvives() = runTest {
        val store = MemoryStore()
        val module = PreferencesModule(backgroundScope) { store }
        val real = a.copy(environment = PreferenceEnvironment.STEAM)
        module.bind(a)
        module.prepareWrite(ThemeMode.DARK)()
        module.bind(null)
        module.bind(real)
        module.prepareWrite(ThemeMode.LIGHT)()
        module.bind(a)
        runCurrent()
        assertEquals(ThemeMode.DARK, module.themeMode.value)
        val delayed = module.prepareWrite(ThemeMode.LIGHT)
        module.erase(a)
        delayed()
        assertEquals(ThemeMode.SYSTEM, module.themeMode.value)
        assertFalse(store.data.value.contains(a.themeKey))
        assertEquals("LIGHT", store.data.value[real.themeKey])
    }
}
