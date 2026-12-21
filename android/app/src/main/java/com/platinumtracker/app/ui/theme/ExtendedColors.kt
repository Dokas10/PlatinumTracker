package com.platinumtracker.app.ui.theme

import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color

data class StatusColors(val foreground: Color, val container: Color)

data class PlatinumColors(
    val unlocked: StatusColors,
    val success: StatusColors,
    val warning: StatusColors,
    val error: StatusColors,
    val info: StatusColors,
    val unknown: StatusColors,
)

val LightStatuses get() = CrimsonGold.statuses
val DarkStatuses get() = MysticNeon.statuses

val LocalPlatinumColors = staticCompositionLocalOf { LightStatuses }
