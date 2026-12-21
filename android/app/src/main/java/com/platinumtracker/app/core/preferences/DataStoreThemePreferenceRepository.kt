package com.platinumtracker.app.core.preferences

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import java.util.UUID
import kotlinx.coroutines.flow.map

enum class PreferenceEnvironment { MOCK, STEAM }

data class PreferenceAccount(val environment: PreferenceEnvironment, val uuid: UUID) {
    internal val themeKey = stringPreferencesKey("${environment.name}.$uuid.theme")
}

// Each binding gets a distinct instance, even when returning to the same UUID.
internal class DataStoreThemePreferenceRepository(
    private val store: DataStore<Preferences>,
    val account: PreferenceAccount,
) : ThemePreferenceRepository {
    // DataStore keys compare by name, even if an older value used a different type.
    override val themeMode = store.data.map { ThemeMode.parse(it.asMap()[account.themeKey] as? String) }

    override suspend fun setThemeMode(mode: ThemeMode) {
        store.edit { it[account.themeKey] = mode.name }
    }
}
