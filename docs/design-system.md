# Platinum Tracker — Android design system

**Phase 1B · Block B · Approved visual foundation**

The Product Owner approved Mystic Neon (Dark) and Crimson Gold (Light) for the application theme. This approval covers the Block A treatments below. The Product Owner approved all eight debug-only 1B.4 screens. See the [handoff review](phase1b-android-planning.md#1b5-handoff-evidence) for validation limits. The name and launcher icon are unchanged.

See [ADR-008](decisions/ADR-008-android-design-system.md), [T01–T09](../PRODUCT_VISION.md#6-approved-technical-decisions) and the [Phase 1B plan](phase1b-android-planning.md). Use the shared [theme](../android/app/src/main/java/com/platinumtracker/app/ui/theme/) and [components](../android/app/src/main/java/com/platinumtracker/app/ui/components/) in both builds. SYSTEM follows device appearance. An unbound account always uses SYSTEM without a writable namespace (D53). Preview choices live in memory only.

## Approved palettes

### Opaque sRGB tokens

| PlatinumPalette | Mystic Neon · HEX · RGB | Crimson Gold · HEX · RGB |
| --- | --- | --- |
| `background` | #100B1E · 16, 11, 30 | #FAF7F2 · 250, 247, 242 |
| `surface` | #1C142E · 28, 20, 46 | #FFFDF9 · 255, 253, 249 |
| `elevated` | #2A1D40 · 42, 29, 64 | #F3EBDF · 243, 235, 223 |
| `primary` | #A855F7 · 168, 85, 247 | #B91C35 · 185, 28, 53 |
| `secondary` | #2DD4BF · 45, 212, 191 | #A67C28 · 166, 124, 40 |
| `tertiary` | #C4B5FD · 196, 181, 253 | #7F1D35 · 127, 29, 53 |
| `accent` | #00F5D4 · 0, 245, 212 | #D4AF37 · 212, 175, 55 |
| `outline` | #49365F · 73, 54, 95 | #D8C9B6 · 216, 201, 182 |
| `text` | #F5F0FF · 245, 240, 255 | #291A1D · 41, 26, 29 |
| `muted` | #B8A9CE · 184, 169, 206 | #74615B · 116, 97, 91 |
| `midpoint` | #6366F1 · 99, 102, 241 | #C65D35 · 198, 93, 53 |
| `onSecondary` | #100B1E · 16, 11, 30 | #100B1E · 16, 11, 30 |
| `link` | #C4B5FD · 196, 181, 253 | #B91C35 · 185, 28, 53 |
| `progress` | #00F5D4 · 0, 245, 212 | #B58B20 · 181, 139, 32 |
| Global track | #2A1D40 · 42, 29, 64 | #FFFFFF · 255, 255, 255 |
| Global action start | #9333EA · 147, 51, 234 | #D43D25 · 212, 61, 37 |
| Global action center | #6D28D9 · 109, 40, 217 | #B91C35 · 185, 28, 53 |
| Global action end | #4C1D95 · 76, 29, 149 | #800020 · 128, 0, 32 |
| Global action label | #FFFFFF · 255, 255, 255 | #FFFFFF · 255, 255, 255 |
| `onPrimary` | #100B1E · 16, 11, 30 | #FFFDF9 · 255, 253, 249 |

### Material 3 and component mapping

- Mystic Neon uses a horizontal #A855F7 → #6366F1 → #2DD4BF edge. Crimson Gold uses #B91C35 → #C65D35 → #D4AF37. The top highlight is part of the single rounded outline. There is no second stripe. No blur, animation, extra padding or text overlay.
- The canvas uses background. Cards use surface. Container levels lowest, low, regular, high and highest use background, surface, surface, elevated and elevated respectively. Bright uses elevated in Dark and surface in Light. Dim uses background in Dark and elevated in Light. Use text on the canvas and cards, muted on the elevated surface variant.
- The Material primaryContainer role retains primary with onPrimary. Both enabled global buttons use the shared horizontal gradient and a white content color. Material primary uses link for outlined labels because the requested violet alone gives only 4.46:1 on the dark card. Tint uses primary. Inverse surface uses text with background as foreground and onPrimary for inverse actions.
- Secondary uses onSecondary. Secondary container and unlocked chips use accent with the scheme-specific foreground (Dark uses #100B1E, Light uses #291A1D). Tertiary uses onPrimary, and its container uses elevated with tertiary lettering. Unknown uses muted on elevated. Success uses the approved pair below. Retain the original fixed, error and scrim roles and remaining status pairs. Use muted for functional outlines and outline only for decorative outlineVariant.
- Active game palettes retain their progress colors and use scoped button gradients. Global progress and functional detail use turquoise in Dark and ProgressGold in Light. Light progress uses a white track. Gold #D4AF37 remains the unlocked fill and decorative border endpoint. White raises gold contrast from 2.66:1 on elevated to 3.14:1. Game tracks keep elevated.
- The 1 dp FadingOutline follows the existing large rounded shape. A vertical mask multiplies only the horizontal border shader. Opacity interpolates continuously between the following stops. The card fill, content and layout are unchanged.

| Card height | 0% | 25% | 50% | 75% | 100% |
| --- | --- | --- | --- | --- | --- |
| Border opacity | 100% | 65% | 30% | 10% | 0% |

- The shared horizontal brush uses three equally spaced stops. Mystic Neon runs from #9333EA (0%) through #6D28D9 (50%) to #4C1D95 (100%). Crimson Gold runs from #D43D25 (0%) through #B91C35 (50%) to #800020 (100%). Each enabled global button keeps PtButton interaction semantics and uses a black (#000000, RGB 0, 0, 0) Material ripple to darken the fill on press. Disabled buttons retain their original Material treatment.
- ThemeStatusBar in PlatinumTrackerTheme uses black icons in Light and white icons in Dark. System changes follow the resolved theme.

### Success

`PtStatus.SUCCESS` uses `PlatinumColors.success` in every build. The current pill uses text without an icon or border. The foreground is the content color. Ratios use relative luminance of the opaque sRGB tokens, checked against 7:1 before rounding.

| Palette | Foreground · HEX · RGB | Container · HEX · RGB | Contrast |
| --- | --- | --- | --- |
| Mystic Neon | #6EE7B7 · 110, 231, 183 | #123D30 · 18, 61, 48 | 7.94:1 |
| Crimson Gold | #14532D · 20, 83, 45 | #DCFCE7 · 220, 252, 231 | 8.30:1 |

### Contrast results

Relative luminance of opaque sRGB pairs, rounded for display. Game rows report the lowest ratio across all four games. Check normal text at 4.5:1 and meaningful graphics at 3:1. These measurements exclude disabled controls and transient interaction overlays. They do not replace device review.

| Pair | Dark | Light |
| --- | --- | --- |
| text / background | 17.26:1 | 15.60:1 |
| text / surface | 15.81:1 | 16.41:1 |
| text / elevated | 13.94:1 | 14.10:1 |
| muted / elevated | 7.12:1 | 4.93:1 |
| link / surface | 9.57:1 | 6.30:1 |
| link / background | 10.45:1 | 5.99:1 |
| onPrimary / primary | 4.88:1 | 6.30:1 |
| onSecondary / secondary | 10.36:1 | 5.08:1 |
| onPrimary / tertiary | 10.45:1 | 9.71:1 |
| Unlocked label / accent | 13.79:1 | 7.93:1 |
| Global action label / fill | 5.38–10.95:1 | 4.67–10.83:1 |
| Global progress / track | 11.13:1 | 3.14:1 |
| Game action / gradient (minimum) | 4.68:1 | 4.68:1 |
| Game progress / elevated | 8.62:1 | 5.72:1 |

### Verification

Across 65,537 uniformly spaced 8-bit sRGB samples of the two segments, white (#FFFFFF) on Mystic Neon measures 5.38:1 at the start, 7.10:1 at the center and 10.95:1 at the end. With the same 65,537 samples, white on Crimson Gold measures 4.67:1 at 0%, 6.40:1 at 50% and 10.83:1 at 100%. Both gradients exceed 4.5:1 throughout. The lowest sampled contrast occurs at the left edge of each gradient. For continuous sRGB interpolation, relative luminance is convex on each segment, so its maximum occurs at a stop. This is a calculation for the enabled fill. The pressed ripple darkens the background and the disabled example retains the standard Material state.

The Block A Compose PreviewActivity walkthrough cycled Dark → Light → System → Dark. System resolved to Light on this emulator. Window flags and rendered pixels confirmed white status glyphs on #100B1E and black glyphs on #FAF7F2. The sampled light progress fill and track were #B58B20 and #FFFFFF.

### Additional semantic colors

`PlatinumPalette.statuses` supplies `LocalPlatinumColors`. See the original inventory for shared named primitives. Unlocked and unknown use the approved accent and muted pairs above. The other retained pairs are:

| Status | Dark foreground / container | Light foreground / container |
| --- | --- | --- |
| Warning | Honey / Ochre | Ochre / Honey |
| Error | Blush / Maroon | Maroon / Blush |
| Info | Frost / Ocean | Ocean / Frost |

## Game accents

### Adaptive primary actions

[GameAccents.kt](../android/app/src/main/java/com/platinumtracker/app/ui/theme/GameAccents.kt) defines `gameActionStops`. Enabled `PtButton` actions reuse the same horizontal brush treatment in both modes. Label color is white (#FFFFFF · 255, 255, 255). The press ripple darkens the fill. Disabled controls retain the Material disabled appearance.

| Game | Left · HEX · RGB | Right · HEX · RGB | White contrast range |
| --- | --- | --- | --- |
| Hades | #C24135 · 194, 65, 53 | #800020 · 128, 0, 32 | 5.12–10.83:1 |
| Portal 2 | #087E9B · 8, 126, 155 | #164E63 · 22, 78, 99 | 4.70–9.11:1 |
| Stardew Valley | #34834A · 52, 131, 74 | #14532D · 20, 83, 45 | 4.68–9.11:1 |
| Terraria | #9333EA · 147, 51, 234 | #4C1D95 · 76, 29, 149 | 5.38–10.95:1 |

Measured at 65,537 uniformly spaced sRGB samples per game. All exceed 4.5:1. Portal 2 uses a darker cyan because the initial #0891B2 (8, 145, 178) gave 3.68:1. The minimum occurs at the left endpoint for each gradient. Neither global gradient changed.

### Accent and progress colors

The following pairs describe base tokens, not the label colors of enabled gradient buttons.

`gameAccents(appId, dark)` supplies `LocalGameAccents`. Each cell lists **onPrimary / primary** (text contrast), then **detail** for decoration on the scheme surface. Missing and unknown IDs use the global gradient and white label. The shared primitive names and RGB values are listed in the historical inventory below.

| Scope | Light | Dark |
| --- | --- | --- |
| Hades · 1145360 | White / Ruby (7.26:1), Ochre | Ink / Coral (10.74:1), Gold |
| Portal 2 · 620 | White / Teal (6.77:1), Rust | Ink / Cyan (10.51:1), Orange |
| Stardew Valley · 413150 | White / Pine (9.09:1), Ochre | Ink / Mint (13.24:1), Gold |
| Terraria · 105600 | White / Purple (8.08:1), Pine | Ink / Lilac (10.72:1), Mint |

The preview uses Material primary behind the selected destination icon with onPrimary for its strokes (10.45:1 Dark, 6.30:1 Light). The 3 dp `PlatinumDimensions.selectedIndicator` remains on scheme choices and detail tabs. It uses global primary for the scheme and scoped progress for game tabs.

## Geometry and type

| Kotlin identifier | Block A value | Use |
| --- | --- | --- |
| `PlatinumSpacing.xs / sm / md / lg / xl` | 4 / 8 / 16 / 24 / 32 dp | Related items through section separation |
| `PlatinumDimensions.icon / touch` | 24 / 48 dp | Glyph size and minimum interactive target |
| `PlatinumDimensions.inset` | 16 dp | Content inset |
| `PlatinumDimensions.cardBorder / cardTopInset` | 1 / 3 dp | Single outline and preserved internal top spacing |
| `PlatinumShapes.small / medium / large / pill` | 8 / 12 / 20 dp / 50% | Rounded corners. Material extraSmall maps to small and extraLarge to large. |
| `PlatinumTypography` | Material 3 `Typography()` | Platform fonts and scalable default role sizes, weights, tracking and line heights. No custom typeface or fixed pixel text. |

Keep text readable at 200% font scale. Prefer wrapping and flexible heights. Provide readable action names, selected states and predictable focus order. Check actual text against its rendered background at 4.5:1 or better for normal text and 3:1 for large text and meaningful graphics. Raw token contrast alone cannot certify the rendered UI.

## Component contracts

| Kotlin composable | Visual and interaction behavior |
| --- | --- |
| `PtButton` / `PtOutlinedButton` | Medium corners, at least 48 dp high. Use the global or scoped game gradient with white text. Outlined and disabled states follow Material 3. Material handles disabled opacity, interaction overlays and ripples. No independent opacity override. |
| `PtCard` | Large shape, surfaceContainer with onSurface content and a single fading outline around the inset content. |
| `PtSectionHeader` | titleLarge heading semantics and optional action below the title. |
| `PtStatusChip` | Non-interactive pill, labelLarge, sm horizontal and xs vertical padding. Each PtStatus maps to its namesake semantic pair. |
| `PtLoadingContent` | Static bodyLarge message, polite live region. |
| `PtEmptyContent` / `PtErrorContent` | Stacked title and explanation with sm gaps. Provide a relevant action or supply onRetry only if retry is available. |

No component initiates network or storage work. Keep callbacks at the caller boundary.

## Cinematic Home · debug preview only

The compact brand study, Nova avatar and Scene menu belong to the demonstration. The Home title uses titleMedium below the personalized greeting. The provisional mark does not replace the launcher. [DemoLandscape.kt](../android/app/src/debug/java/com/platinumtracker/app/ui/preview/DemoLandscape.kt) draws original geometric panoramas using game colors. The title sits over a dark Ink gradient with a dedicated scrim behind the text. The percentage, count, progress and Continue action share the game palette.

The full-width hero and 172 dp carousel cards reuse the 1 dp fading outline. The image fades from Ink into the scheme surface below the title. Home uses a 16 dp horizontal inset in both modes. The navigation surface blends 55% surfaceContainer with 45% background and retains the selected indicator.

The T07 hero is the active pin, last viewed active game, most recently added active game or start prompt, in that order. Your Active Journeys contains only other active games. Initially it shows Portal 2. Resume Stardew Valley or Terraria in Tracking to populate more cards. Selecting a card opens its detail and respects the pin on return.

Next Objective is optional. View guide opens a synthetic guide without changing progress. The Portal 2 suggestion shares its individual, reversible spoiler reveal with Achievements. Hidden content is omitted from the accessibility tree. Home and Journey use the same sample steps. Journey and Achievements open editable checklists. No authentication, guide service or network is involved.

The shared preview navigation uses drawn home, controller, target and profile icons with text labels, selected tab semantics and a raised surface. Preview system bars use the resolved scheme, including the bottom safe inset. Compact or enlarged layouts reserve space for scrolling by shortening the demo header. At large font sizes navigation wraps on narrow screens and stays in one row on wide screens. Tracking stacks its illustration above the controls at large font sizes.

## Review in Android Studio

Open `android`, select the debug variant and a running emulator, then sync and build. In Split or Design, use **Run Preview** on either entry below. Normal app launch still opens the existing diagnostic screen.

- [DesignGallery.kt](../android/app/src/debug/java/com/platinumtracker/app/ui/preview/DesignGallery.kt) — run `DesignGalleryDark` or `DesignGalleryLight`. Cycle Theme and Palette, inspect status labels, and use Retry and Reset error. The original comparison switch has been retired.
- [DemoShell.kt](../android/app/src/debug/java/com/platinumtracker/app/ui/preview/DemoShell.kt) — run `DemoShellPreview`. Open a journey from Home, reveal and hide the achievement spoiler, then check Overview. Search Library for Orbit Station. In Tracking, compare Terraria's historical milestone with its current percentage. Use the independent five-slot simulation to pause one slot before enabling the sixth. Only four pilot games qualify in the sample Library.
- In Profile, switch themes and celebration preferences. Use Scene for loading, empty, error, offline or signed out. Select Ready to return. The Steam button opens a local explanation and never signs the user in. Signed Out follows System. Preview state is synthetic, in memory and separate from account preferences. There are no provider calls, third-party illustrations or production destinations.

Review narrow and landscape displays, 200% font, TalkBack order, 48 dp targets and reduced motion. The landscape is drawn with Compose primitives. No continuous animation or celebration is required to understand progress. The preview resets its temporary choices on activity recreation. This does not exercise production account restoration.

## Historical reference — Original

The following inventory records the pre-approval Block A comparison palette. It is not a selectable production theme. Some primitives and semantic pairs remain in use. The original 3 dp vividEdge stripe, solid global buttons and old success pairs are superseded by the approved definitions above.

### Global color inventory

All original values are opaque sRGB.

| Kotlin | HEX | RGB |
| --- | --- | --- |
| `Ink` | #0D101A | 13, 16, 26 |
| `White` | #FFFFFF | 255, 255, 255 |
| `Cloud` | #F8F9FD | 248, 249, 253 |
| `Silver` | #D1D5DB | 209, 213, 219 |
| `Slate` | #43495C | 67, 73, 92 |
| `Edge` | #666D82 | 102, 109, 130 |
| `Mist` | #949DB3 | 148, 157, 179 |
| `Night` | #151928 | 21, 25, 40 |
| `Raised` | #202639 | 32, 38, 57 |
| `Panel` | #2B3146 | 43, 49, 70 |
| `High` | #373D53 | 55, 61, 83 |
| `Fog` | #EBEEF7 | 235, 238, 247 |
| `Pearl` | #F2F4FB | 242, 244, 251 |
| `Ash` | #DFE3EF | 223, 227, 239 |
| `Stone` | #D0D6E6 | 208, 214, 230 |
| `Black` | #000000 | 0, 0, 0 |
| `Violet` | #8B5CF6 | 139, 92, 246 |
| `Blue` | #3B82F6 | 59, 130, 246 |
| `Cyan` | #22D3EE | 34, 211, 238 |
| `Magenta` | #D946EF | 217, 70, 239 |
| `Gold` | #F5BE41 | 245, 190, 65 |
| `Purple` | #6431AF | 100, 49, 175 |
| `Lilac` | #D4B5FF | 212, 181, 255 |
| `Plum` | #412270 | 65, 34, 112 |
| `Lavender` | #EBDDFF | 235, 221, 255 |
| `Ocean` | #134264 | 19, 66, 100 |
| `Sky` | #A1DCFF | 161, 220, 255 |
| `Frost` | #D8F3FF | 216, 243, 255 |
| `Ruby` | #A52336 | 165, 35, 54 |
| `Coral` | #FFADB3 | 255, 173, 179 |
| `Maroon` | #641524 | 100, 21, 36 |
| `Blush` | #FFDADF | 255, 218, 223 |
| `Pine` | #105335 | 16, 83, 53 |
| `Mint` | #8CEBB2 | 140, 235, 178 |
| `Leaf` | #D0F9DF | 208, 249, 223 |
| `Ochre` | #613F00 | 97, 63, 0 |
| `Honey` | #FFECB8 | 255, 236, 184 |
| `Teal` | #00647A | 0, 100, 122 |
| `Rust` | #9F4400 | 159, 68, 0 |
| `Orange` | #FFB276 | 255, 178, 118 |

### Material 3 roles

Use the matching on-role for content, for example onPrimary over primary. Use inverseOnSurface over inverseSurface. Use onSurface on neutral container levels. The fixed roles keep their hue across modes. Decorative outlines do not substitute for status text.

| MaterialTheme.colorScheme | LightColorScheme | DarkColorScheme |
| --- | --- | --- |
| `primary` | Purple | Lilac |
| `onPrimary` | White | Ink |
| `primaryContainer` | Lavender | Plum |
| `onPrimaryContainer` | Plum | Lavender |
| `inversePrimary` | Lilac | Purple |
| `secondary` | Slate | Silver |
| `onSecondary` | White | Ink |
| `secondaryContainer` | Ash | Panel |
| `onSecondaryContainer` | Ink | Silver |
| `tertiary` | Teal | Sky |
| `onTertiary` | White | Ink |
| `tertiaryContainer` | Frost | Ocean |
| `onTertiaryContainer` | Ocean | Frost |
| `background` | Cloud | Ink |
| `onBackground` | Ink | Cloud |
| `surface` | Cloud | Ink |
| `onSurface` | Ink | Cloud |
| `surfaceVariant` | Ash | Panel |
| `onSurfaceVariant` | Slate | Silver |
| `surfaceTint` | Purple | Lilac |
| `inverseSurface` | Night | Fog |
| `inverseOnSurface` | Cloud | Ink |
| `error` | Ruby | Coral |
| `onError` | White | Ink |
| `errorContainer` | Blush | Maroon |
| `onErrorContainer` | Maroon | Blush |
| `outline` | Edge | Mist |
| `outlineVariant` | Stone | High |
| `scrim` | Black | Black |
| `surfaceBright` | White | High |
| `surfaceDim` | Stone | Ink |
| `surfaceContainer` | White | Raised |
| `surfaceContainerHigh` | Fog | Panel |
| `surfaceContainerHighest` | Ash | High |
| `surfaceContainerLow` | Pearl | Night |
| `surfaceContainerLowest` | White | Black |
| `primaryFixed` | Lavender | Lavender |
| `primaryFixedDim` | Lilac | Lilac |
| `onPrimaryFixed` | Ink | Ink |
| `onPrimaryFixedVariant` | Plum | Plum |
| `secondaryFixed` | Ash | Ash |
| `secondaryFixedDim` | Silver | Silver |
| `onSecondaryFixed` | Ink | Ink |
| `onSecondaryFixedVariant` | Slate | Slate |
| `tertiaryFixed` | Frost | Frost |
| `tertiaryFixedDim` | Sky | Sky |
| `onTertiaryFixed` | Ink | Ink |
| `onTertiaryFixedVariant` | Ocean | Ocean |

### Semantic status pairs

`LocalPlatinumColors` supplies `StatusColors(foreground, container)`. Ratios below are calculated from opaque sRGB, rounded only for display. In Light, unlocked and warning share a pair. Always show a distinct label.

| PlatinumColors | LightStatuses · foreground / container | DarkStatuses · foreground / container |
| --- | --- | --- |
| unlocked | Ochre / Honey (8.08:1) | Gold / Ochre (5.55:1) |
| success | Pine / Leaf (7.92:1) | Mint / Pine (6.34:1) |
| warning | Ochre / Honey (8.08:1) | Honey / Ochre (8.08:1) |
| error | Maroon / Blush (9.76:1) | Blush / Maroon (9.76:1) |
| info | Ocean / Frost (9.13:1) | Frost / Ocean (9.13:1) |
| unknown | Slate / Ash (6.98:1) | Silver / Panel (8.74:1) |

### Game accents

`gameAccents(appId, dark)` supplies `LocalGameAccents`. Each cell lists **onPrimary / primary** (text contrast), then **detail** for decoration on the scheme surface. Missing and unknown IDs use the global pair.

| Scope | Light | Dark |
| --- | --- | --- |
| Hades · 1145360 | White / Ruby (7.26:1), Ochre | Ink / Coral (10.74:1), Gold |
| Portal 2 · 620 | White / Teal (6.77:1), Rust | Ink / Cyan (10.51:1), Orange |
| Stardew Valley · 413150 | White / Pine (9.09:1), Ochre | Ink / Mint (13.24:1), Gold |
| Terraria · 105600 | White / Purple (8.08:1), Pine | Ink / Lilac (10.72:1), Mint |
| Global fallback | White / Purple (8.08:1), Slate | Ink / Lilac (10.72:1), Silver |
