# ADR-008: Android Design System

**Status:** Accepted by human approval
**Date:** 2026-12-14

## Decision

Build the Dark Neon design system in the existing Android `:app` module using Kotlin, Jetpack Compose, and Material 3. Preserve MVVM, StateFlow, and the existing manual dependency wiring through `TrackerApplication` and ViewModel factories. Do not add a design-system module or a DI framework. Use foundational, feature-neutral components first; defer feature-specific components and all gradients/glow effects.

Use Preferences DataStore for the theme preference. This explicitly approves adding its AndroidX dependency when implementation begins; it does not authorize other dependency additions.

## Package structure

```text
com.platinumtracker.app
├── core/preferences/
│   ├── ThemeMode.kt
│   ├── ThemePreferenceRepository.kt
│   ├── DataStoreThemePreferenceRepository.kt
│   └── PreferencesModule.kt
├── settings/ui/
│   ├── ThemePreferenceViewModel.kt
│   └── ThemePreferenceViewModelFactory.kt
└── ui/
    ├── components/
    │   ├── PtButton.kt
    │   ├── PtCard.kt
    │   ├── PtSectionHeader.kt
    │   ├── PtStatusChip.kt
    │   ├── PtLoadingContent.kt
    │   ├── PtEmptyContent.kt
    │   └── PtErrorContent.kt
    └── theme/
        ├── PlatinumTrackerTheme.kt
        ├── Color.kt
        ├── ExtendedColors.kt
        ├── Type.kt
        ├── Shape.kt
        ├── Spacing.kt
        └── Dimensions.kt
```

Feature-specific UI components remain in their feature packages when adopted.

## Theme preference and wiring

Define `ThemeMode.SYSTEM`, `DARK`, and `LIGHT`. Store stable enum names in Preferences DataStore; missing or unrecognized values resolve to `SYSTEM`.

```kotlin
interface ThemePreferenceRepository {
    val themeMode: Flow<ThemeMode>
    suspend fun setThemeMode(mode: ThemeMode)
}
```

`PreferencesModule` owns one DataStore instance and constructs the repository. `TrackerApplication` wires it to a `ThemePreferenceViewModelFactory`. The ViewModel exposes `StateFlow<ThemeMode>` and `setThemeMode`; `MainActivity` collects with lifecycle awareness and passes the mode to `PlatinumTrackerTheme`. System mode resolves using `isSystemInDarkTheme()`. A selector is added when the Settings surface is introduced; UI never writes DataStore directly.

## Tokens and Material 3 schemes

`Color.kt` defines provisional palette primitives and paired `LightColorScheme` / `DarkColorScheme` mappings. Standard UI uses Material 3 semantic roles. `ExtendedColors.kt` provides product-specific foreground/container pairs for `unlocked`, `success`, `warning`, `error`, `info`, and `unknown`, exposed through a small `LocalPlatinumColors` composition local.

Use semantic names in components: `PlatinumSpacing.xs/sm/md/lg/xl` on a 4 dp-based scale; `PlatinumDimensions` for icon sizes, insets, and control dimensions; `PlatinumShapes` for small/medium/large/pill; and `MaterialTheme.typography` roles for type. Components should not use literal colors, spacing, or shapes. Do not add gradient or glow tokens initially.

Palette values remain provisional until foreground/background pairs are checked in both themes. Target WCAG AA contrast: 4.5:1 for normal text and 3:1 for large text and meaningful graphics. Status meaning must also be conveyed with text or icons.

## Initial foundational component APIs

Keep components stateless, accept `Modifier`, expose callbacks, and use Material 3 internally:

- `PtButton(onClick, modifier, enabled, content)` and `PtOutlinedButton(...)`
- `PtCard(modifier, content)`
- `PtSectionHeader(title, modifier, action?)`
- `PtStatusChip(label, status, modifier)`
- `PtLoadingContent(message, modifier)`
- `PtEmptyContent(title, message, modifier, action?)`
- `PtErrorContent(title, message, modifier, onRetry?)`

Maintain at least 48 dp interactive targets and support system text scaling.

## Verification and incremental implementation

1. Add Preferences DataStore and test `ThemeMode` parsing/fallback and repository default, write, and read behavior. Use an isolated temporary store for context-based persistence tests.
2. Add provisional Material 3 schemes, theme wrapper, and centralized typography, shape, spacing, and dimension tokens.
3. Wire the theme ViewModel through existing manual factories and `MainActivity`; verify system, forced-dark, and forced-light modes.
4. Add foundational components with paired light/dark previews, including enabled/disabled controls, status variants, loading, empty, and retryable error states.
5. Review contrast, TalkBack descriptions, touch targets, and text scaling; finalize palette before migrating current screens.
6. Add a minimal theme selector when Settings is implemented.

Run unit tests for preference mapping and theme resolution, and appropriate Compose previews/UI checks for components and themes. Do not add screenshot-test dependencies solely for this work.

## Consequences

The app remains a single module with no DI framework. Preferences DataStore is one approved production dependency. Exact palette values remain open for accessibility review; feature-specific components and visual effects are deferred.
