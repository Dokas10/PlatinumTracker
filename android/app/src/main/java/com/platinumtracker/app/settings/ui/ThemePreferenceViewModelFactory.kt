package com.platinumtracker.app.settings.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import com.platinumtracker.app.core.preferences.PreferencesModule

class ThemePreferenceViewModelFactory(
    private val preferences: PreferencesModule,
) : ViewModelProvider.Factory {
    @Suppress("UNCHECKED_CAST")
    override fun <T : ViewModel> create(modelClass: Class<T>): T {
        require(modelClass.isAssignableFrom(ThemePreferenceViewModel::class.java))
        return ThemePreferenceViewModel(preferences) as T
    }
}
