package com.platinumtracker.app.ui.theme

import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color

val Ink = Color(0xFF0D101A)
val White = Color(0xFFFFFFFF)
val Cloud = Color(0xFFF8F9FD)
val Silver = Color(0xFFD1D5DB)
val Slate = Color(0xFF43495C)
val Night = Color(0xFF151928)
val Panel = Color(0xFF2B3146)
val Ash = Color(0xFFDFE3EF)
val Black = Color(0xFF000000)
val Cyan = Color(0xFF22D3EE)
val Gold = Color(0xFFF5BE41)
val Purple = Color(0xFF6431AF)
val Lilac = Color(0xFFD4B5FF)
val Plum = Color(0xFF412270)
val Lavender = Color(0xFFEBDDFF)
val Ocean = Color(0xFF134264)
val Sky = Color(0xFFA1DCFF)
val Frost = Color(0xFFD8F3FF)
val Ruby = Color(0xFFA52336)
val Coral = Color(0xFFFFADB3)
val Maroon = Color(0xFF641524)
val Blush = Color(0xFFFFDADF)
val Pine = Color(0xFF105335)
val Mint = Color(0xFF8CEBB2)
val Ochre = Color(0xFF613F00)
val Honey = Color(0xFFFFECB8)
val Teal = Color(0xFF00647A)
val Rust = Color(0xFF9F4400)
val Orange = Color(0xFFFFB276)

private val NightCanvas = Color(0xFF100B1E)
private val Crimson = Color(0xFFB91C35)
private val ProgressGold = Color(0xFFB58B20)

internal class PlatinumPalette(
    val dark: Boolean,
    val actionStops: List<Color>,
    val background: Color,
    val surface: Color,
    val elevated: Color,
    val primary: Color,
    val secondary: Color,
    val tertiary: Color,
    val accent: Color,
    val outline: Color,
    val text: Color,
    val muted: Color,
    val midpoint: Color,
    success: StatusColors,
) {
    val actionGradient = Brush.horizontalGradient(actionStops)
    val onPrimary = if (dark) background else surface
    val onSecondary = if (dark) background else NightCanvas
    val progress = if (dark) accent else ProgressGold
    // Outlined buttons use Material primary as text, unlike filled PtButton.
    val link = if (dark) tertiary else primary
    val gradient = listOf(primary, midpoint, if (dark) secondary else accent)
    val statuses = PlatinumColors(
        warning = if (dark) StatusColors(Honey, Ochre) else StatusColors(Ochre, Honey),
        error = if (dark) StatusColors(Blush, Maroon) else StatusColors(Maroon, Blush),
        info = if (dark) StatusColors(Frost, Ocean) else StatusColors(Ocean, Frost),
        unlocked = StatusColors(if (dark) background else text, accent),
        success = success,
        unknown = StatusColors(muted, elevated),
    )

    // Retain the tested Material error, fixed and scrim roles.
    val scheme = (if (dark) darkColorScheme() else lightColorScheme()).copy(
        error = if (dark) Coral else Ruby,
        onError = if (dark) Ink else White,
        errorContainer = if (dark) Maroon else Blush,
        onErrorContainer = if (dark) Blush else Maroon,
        scrim = Black,
        primaryFixed = Lavender,
        primaryFixedDim = Lilac,
        onPrimaryFixed = Ink,
        onPrimaryFixedVariant = Plum,
        secondaryFixed = Ash,
        secondaryFixedDim = Silver,
        onSecondaryFixed = Ink,
        onSecondaryFixedVariant = Slate,
        tertiaryFixed = Frost,
        tertiaryFixedDim = Sky,
        onTertiaryFixed = Ink,
        onTertiaryFixedVariant = Ocean,
        primary = link, onPrimary = onPrimary,
        primaryContainer = primary, onPrimaryContainer = onPrimary,
        inversePrimary = onPrimary,
        secondary = secondary, onSecondary = onSecondary,
        secondaryContainer = accent, onSecondaryContainer = if (dark) background else text,
        tertiary = tertiary, onTertiary = onPrimary,
        tertiaryContainer = elevated, onTertiaryContainer = tertiary,
        background = background, onBackground = text,
        surface = surface, onSurface = text,
        surfaceVariant = elevated, onSurfaceVariant = muted,
        surfaceTint = primary,
        inverseSurface = text, inverseOnSurface = background,
        outline = muted, outlineVariant = outline,
        surfaceBright = if (dark) elevated else surface,
        surfaceDim = if (dark) background else elevated,
        surfaceContainerLowest = background,
        surfaceContainerLow = surface,
        surfaceContainer = surface,
        surfaceContainerHigh = elevated,
        surfaceContainerHighest = elevated,
    )
}

internal val MysticNeon = PlatinumPalette(
    dark = true,
    actionStops = listOf(Color(0xFF9333EA), Color(0xFF6D28D9), Color(0xFF4C1D95)),
    background = NightCanvas,
    surface = Color(0xFF1C142E),
    elevated = Color(0xFF2A1D40),
    primary = Color(0xFFA855F7),
    secondary = Color(0xFF2DD4BF),
    tertiary = Color(0xFFC4B5FD),
    accent = Color(0xFF00F5D4),
    outline = Color(0xFF49365F),
    text = Color(0xFFF5F0FF),
    muted = Color(0xFFB8A9CE),
    midpoint = Color(0xFF6366F1),
    success = StatusColors(foreground = Color(0xFF6EE7B7), container = Color(0xFF123D30)),
)

internal val CrimsonGold = PlatinumPalette(
    dark = false,
    actionStops = listOf(Color(0xFFD43D25), Crimson, Color(0xFF800020)),
    background = Color(0xFFFAF7F2),
    surface = Color(0xFFFFFDF9),
    elevated = Color(0xFFF3EBDF),
    primary = Crimson,
    secondary = Color(0xFFA67C28),
    tertiary = Color(0xFF7F1D35),
    accent = Color(0xFFD4AF37),
    outline = Color(0xFFD8C9B6),
    text = Color(0xFF291A1D),
    muted = Color(0xFF74615B),
    midpoint = Color(0xFFC65D35),
    success = StatusColors(foreground = Color(0xFF14532D), container = Color(0xFFDCFCE7)),
)

val LightColorScheme = CrimsonGold.scheme
val DarkColorScheme = MysticNeon.scheme

internal fun platinumPalette(dark: Boolean) = if (dark) MysticNeon else CrimsonGold
