package com.platinumtracker.app.ui.preview

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.platinumtracker.app.ui.auth.GameLandscape

@Composable
internal fun DemoLandscape(game: DemoGame, modifier: Modifier) = GameLandscape(game.appId, modifier)
