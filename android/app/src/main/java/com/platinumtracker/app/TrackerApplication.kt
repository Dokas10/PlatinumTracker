package com.platinumtracker.app

import android.app.Application
import com.platinumtracker.app.auth.AuthViewModel
import com.platinumtracker.app.auth.platformAuth
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.platinumtracker.app.core.preferences.PreferencesModule
import com.platinumtracker.app.settings.ui.ThemePreferenceViewModelFactory
import com.platinumtracker.app.core.database.DatabaseModule
import com.platinumtracker.app.core.network.NetworkModule
import com.platinumtracker.app.home.data.HealthRepositoryImpl
import com.platinumtracker.app.home.ui.HomeViewModelFactory
import com.platinumtracker.app.games.data.GameCatalogRepositoryImpl
import com.platinumtracker.app.games.ui.GameCatalogViewModelFactory
import com.platinumtracker.app.achievements.data.AchievementCatalogRepositoryImpl
import com.platinumtracker.app.achievements.ui.AchievementCatalogViewModelFactory

class TrackerApplication : Application() {
    private val preferences by lazy { PreferencesModule(this) }
    private val auth by lazy { platformAuth(this, preferences) }
    internal val authFactory by lazy { viewModelFactory { initializer { AuthViewModel(auth, preferences) } } }
    val themePreferenceViewModelFactory by lazy { ThemePreferenceViewModelFactory(preferences) }

    val homeViewModelFactory: HomeViewModelFactory by lazy {
        val database = DatabaseModule.create(this)
        val healthApi = NetworkModule.createHealthApi()
        HomeViewModelFactory(
            HealthRepositoryImpl(
                healthApi = healthApi,
                healthDao = database.backendHealthDao(),
            ),
        )
    }

    val gameCatalogViewModelFactory: GameCatalogViewModelFactory by lazy {
        GameCatalogViewModelFactory(
            GameCatalogRepositoryImpl(NetworkModule.createGameCatalogApi()),
        )
    }

    val achievementCatalogViewModelFactory: AchievementCatalogViewModelFactory by lazy {
        AchievementCatalogViewModelFactory(
            AchievementCatalogRepositoryImpl(NetworkModule.createAchievementCatalogApi()),
        )
    }
}
