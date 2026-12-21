package com.platinumtracker.app.settings.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.platinumtracker.app.core.preferences.PreferencesModule
import com.platinumtracker.app.core.preferences.ThemeMode
import kotlinx.coroutines.launch

class ThemePreferenceViewModel(private val preferences: PreferencesModule) : ViewModel() {
    val themeMode = preferences.themeMode
    val saveFailed = preferences.saveFailed

    fun setThemeMode(mode: ThemeMode) {
        val save = preferences.prepareWrite(mode)
        viewModelScope.launch { save() }
    }
}
