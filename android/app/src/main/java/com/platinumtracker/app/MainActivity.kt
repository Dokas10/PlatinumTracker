package com.platinumtracker.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.viewModels
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.platinumtracker.app.settings.ui.ThemePreferenceViewModel
import com.platinumtracker.app.ui.theme.PlatinumTrackerTheme
import androidx.compose.material3.Surface
import com.platinumtracker.app.home.ui.HomeViewModel
import com.platinumtracker.app.home.ui.HomeScreen
import com.platinumtracker.app.games.ui.GameCatalogViewModel
import com.platinumtracker.app.achievements.ui.AchievementCatalogViewModel

class MainActivity : ComponentActivity() {
    private val themePreferences: ThemePreferenceViewModel by viewModels {
        (application as TrackerApplication).themePreferenceViewModelFactory
    }

    private val viewModel: HomeViewModel by viewModels {
        (application as TrackerApplication).homeViewModelFactory
    }
    private val gameCatalogViewModel: GameCatalogViewModel by viewModels {
        (application as TrackerApplication).gameCatalogViewModelFactory
    }
    private val achievementCatalogViewModel: AchievementCatalogViewModel by viewModels {
        (application as TrackerApplication).achievementCatalogViewModelFactory
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            PlatinumTrackerTheme(mode = themePreferences.themeMode.collectAsStateWithLifecycle().value) {
                Surface {
                    HomeScreen(viewModel, gameCatalogViewModel, achievementCatalogViewModel)
                }
            }
        }
    }
}
