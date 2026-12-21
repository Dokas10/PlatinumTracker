# Phase 1B — Android planning and design system

**Status** — Block A (1B.1–1B.3) approved technically and visually. The Product Owner approved all eight 1B.4 screens. The 1B.5 local handoff review is complete. Publication and Phase 1C remain separate approvals. The starting point and candidate file map below describe the original plan against `b36961d`.

### Block A decisions

- **D53 — Account boundary.** Without an authenticated internal UUID, follow System with no writable preference namespace. Never use a guest key or a previous account's theme.
- **D54 — Interactive validation.** Use Android Studio Run Preview for the synthetic gallery. If insufficient, propose a debug-only alternative and obtain approval before implementing it. The device walkthrough and visual acceptance remain separate from compilation and automated tests.
- **D55 — Experimental identity.** Preserve the Platinum Tracker name and current launcher icon. The approved visual tokens now apply in production. See the [design system reference](design-system.md).

Follow the [working agreement](../AGENTS.md), [project specification](../PROJECT_SPEC.md), [product decisions](../PRODUCT_VISION.md#6-approved-technical-decisions), [roadmap](../ROADMAP.md), [ADR-008](decisions/ADR-008-android-design-system.md) and [M42 decision register](real-steam-integration-proposal.md#8-approved-decisions-and-specification-gates). File names outside ADR-008 and numerical design values below are candidates for validation.

### Block B handoff

The [design system reference](design-system.md) records the approved tokens, historical palette and emulator walkthrough. Use `DemoShellPreview` in the debug source set. Screen choices and sample changes are in-memory only. The interactive shell does not change application navigation or enable authentication.

## 1. Starting point

- [MainActivity](../android/app/src/main/java/com/platinumtracker/app/MainActivity.kt) passes three activity-scoped ViewModels to HomeScreen inside MaterialTheme and Surface. [TrackerApplication](../android/app/src/main/java/com/platinumtracker/app/TrackerApplication.kt) builds factories lazily. Preserve manual injection, MVVM, coroutines and the single `:app` module.
- [HomeScreen](../android/app/src/main/java/com/platinumtracker/app/home/ui/HomeScreen.kt) collects health, game and achievement StateFlows with lifecycle awareness in a scrolling diagnostic surface with literal spacing. This fixture-backed catalog does not represent an owned Library or a personalized Home. HomeViewModel refreshes health and GameCatalogViewModel loads on construction. Previews must never construct either.
- Retrofit sits behind repositories. Room caches backend health only. There is no account preference store, session gate, four-destination shell or app theme wrapper. The main manifest uses a light platform launch theme, disables backup and cleartext, and labels the app Platinum Tracker. Preserve debug-only TLS trust. Check for bright startup frames when testing dark mode.
- [Gradle](../android/app/build.gradle.kts) already supplies Material 3, Compose previews, debug tooling, lifecycle, JUnit, coroutine tests and Android instrumentation. Existing tests cover repositories, ViewModels and Room. Compose UI testing and Navigation Compose are not declared.

## 2. File map and data flow

Paths below are relative to `android/app/src/main/java/com/platinumtracker/app/` unless stated otherwise. The Android developer owns each proposed increment. Keep domain work inside feature packages and persistence behind repositories.

| Area | Proposed files and responsibilities |
| --- | --- |
| Build | Modify `android/gradle/libs.versions.toml` and `android/app/build.gradle.kts` only when authorized to implement. Add AndroidX Preferences DataStore, the sole dependency approved by ADR-008, for durable local preferences. Select a compatible version then. |
| Local preferences | Create `core/preferences/{ThemeMode,ThemePreferenceRepository,DataStoreThemePreferenceRepository,PreferencesModule}.kt`. One process store owned by PreferencesModule. Bind repositories to an immutable account scope. Keep the ADR Flow and suspend setter interface. |
| Presentation | Create `settings/ui/{ThemePreferenceViewModel,ThemePreferenceViewModelFactory}.kt`. Expose immutable StateFlow and accept events. Modify TrackerApplication for factory wiring and MainActivity for lifecycle collection and the theme wrapper. Defer the real selector to Settings. |
| Tokens | Create `ui/theme/{PlatinumTrackerTheme,Color,ExtendedColors,Type,Shape,Spacing,Dimensions,GameAccents}.kt`. Resolve scheme first, then optional scoped accents. Expose semantic pairs through LocalPlatinumColors. |
| Controls | Create `ui/components/{PtButton,PtCard,PtSectionHeader,PtStatusChip,PtLoadingContent,PtEmptyContent,PtErrorContent}.kt`. Include PtOutlinedButton in PtButton.kt. Use Material 3 internally, accept Modifier and hoist actions. No repository or navigation access. |
| Demonstration | Add `ui/preview/{DesignGallery,DemoShell,SyntheticSamples}.kt` under the corresponding `src/debug/java` package. Use paired @Preview functions and interactive preview without a launcher, exported activity or production route. |
| Tests | Mirror packages under `src/test` for ThemeModeTest, ThemePreferenceViewModelTest and GameAccentsTest, and `src/androidTest` for DataStoreThemePreferenceRepositoryTest. Use isolated temporary storage. |

**State ownership.** Repository Flow → ViewModel StateFlow → lifecycle-aware route → immutable values and callbacks → stateless content. A user action returns via the ViewModel. Keep transient demo selection local to the preview host. Avoid I/O during composition and propagate cancellation. Preserve the existing diagnostic behavior during initial theme wiring. Migrate feature screens only after visual review.

**T07 isolation.** Persist stable SYSTEM, DARK and LIGHT names. Missing or invalid values resolve to SYSTEM through isSystemInDarkTheme(). Until an authenticated UUID exists use System without a writable namespace. Exercise account behavior with synthetic UUIDs only. Propose keys scoped by environment and internal UUID within the isolated app store. Never infer identity from display name or SteamID. On a scope change remove the prior state immediately, cancel its collection and reject stale emissions. Fence pending writes against deletion so a late write cannot recreate erased preferences.

Inventory theme, pin, last viewed game, individual spoiler reveals, onboarding completion and celebration controls now. Bind each to its owning feature later. No cross-device preference sync. Reinstallation may reset preferences. Keep tokens, progress and outbox outside DataStore. Preserve backup exclusions. Specify account isolation, secure erasure and switch ordering before enabling personal writes.

## 3. Premium Gaming visual language

Use a quiet neutral canvas, one strong heading and a clearly visible next action. Use negative space and controlled highlights for cinematic depth. Keep the global purple and silver identity across destinations. The following RGB samples are exploration inputs, never text contrast guarantees.

| Token family | Candidate treatment |
| --- | --- |
| Global | Violet (139, 92, 246) for brand emphasis, silver (209, 213, 219) for secondary detail. Test near-black blue (13, 16, 26) and cool white (248, 249, 253) as scheme canvases. Derive separate accessible on-colors for each surface. |
| Decorative | Cyan (34, 211, 238) to blue (59, 130, 246) or violet to magenta (217, 70, 239) on a narrow accent edge. Gold (245, 190, 65) for sparse highlights. Avoid simultaneous rainbow fills. Keep glow outside glyphs and use an opaque text surface if contrast varies. |
| Game scope | Hades 1145360 red/gold, Portal 2 620 cyan/orange, Stardew Valley 413150 green/gold, Terraria 105600 purple/green. Fall back to global for absent, unknown or unusable pairs. Limit overrides to primary actions, progress, selected detail tabs and subtle surfaces. |
| Semantic | Pair foreground and container for unlocked, success, warning, error, info and unknown. Keep status meaning, top-level navigation, type and component geometry stable across games. Pair color with text or a recognizable symbol. |
| Type and geometry | Start with system fonts and Material typography roles for headlines, titles, body and labels. Use scalable sp, wrapping and flexible heights. Try xs through xl at 4/8/16/24/32 dp, small/medium/large radii at 8/12/20 dp plus pill. Centralize insets and dimensions. |
| Icons and motion | Use simple consistent silhouettes, 24 dp glyphs in targets of at least 48 dp. Label actions, suppress decorative descriptions and avoid duplicate TalkBack announcements. Prefer brief state transitions. Respect system motion reduction and account celebration controls. Provide static equivalents and no continuous effects. |

The RGB-lit controller with a crown is a provisional launcher-icon study only. P29's The Ascension brand concept remains intact. No final artwork, font acquisition, launcher replacement or name change. Use geometric placeholders in previews.

## 4. Synthetic walkthrough

Mark every sample **Synthetic demo**. Use invented labels and placeholder shapes without real player data, guide claims, licensed artwork, network calls, database access or production ViewModels. Use an interactive Material 3 NavigationBar with visible labels and selected semantics. Hoist selection and keep Back within the demonstration. Production navigation belongs to Phase 2.

1. **Home** shows a continuation card. Exercise active pin → last viewed active game → most recently added active game → start prompt. Skip a paused or archived pin temporarily, restore on resume and clear on removal.
2. **Library** contrasts an owned supported sample with a visible “Not yet supported” entry without Tracking, achievement sync or guides. Distinguish an empty result from unavailable data.
3. **Tracking** shows active, paused and archived examples. At five active games illustrate manual pause selection. Keep historical verified completion distinct from current progress. New achievements never reactivate archives.
4. **Profile** previews theme and celebration choices without saving. A detail sample opens on Journey with Achievements and Overview available. T08 recommendations remain optional. Conceal minor and major spoilers in images, text and accessibility semantics. Demonstrate individual reversible reveal with dummy content only.

| State | Expected behavior in the gallery |
| --- | --- |
| Loading | Announce progress once, suppress duplicate actions and offer a static alternative. |
| Empty | Explain a confirmed empty result and offer a relevant next action. |
| Error | Show safe text with optional retry. A fake callback changes the sample state only. |
| Offline | Mark cached content and unavailable actions. Show no invented freshness or completion. Demonstrate offline with and without cached data. |
| Signed out | Hide personal content and navigation. Show a static first-sign-in connectivity requirement and disclose four-game support before authentication. No guest access or functional sign-in. |

## 5. Incremental acceptance

Each increment requires implementation authorization. Demonstrate its exit criteria before building on it.

| Step | Scope | Evidence required |
| --- | --- | --- |
| 1B.1 | Preference seam and isolated test store | Unit tests for invalid/missing values. Verify round trip after reopen, A/B isolation, late writes, logout retention and deletion. Verify the real store in instrumentation. |
| 1B.2 | Theme, tokens and manual wiring | Forced modes survive simulated recreation. System follows device changes. Unknown game falls back. No account data appears on cold start or switching. |
| 1B.3 | Foundational components | Show enabled/disabled buttons, card, header with optional action, all status pairs and state variants in light and dark. Verify callbacks and accessible labels. |
| 1B.4 | Synthetic shell and visual review | Walk all destinations and states, switch palettes and test spoiler concealment. Confirm no I/O or release entry point. Record visual issues before feature migration. |
| 1B.5 | Handoff review | Confirm accessible pairs, test evidence, open design choices and 1C boundaries with QA and the Product Owner. Keep implementation of authentication separate. |

**Verification during implementation.** From `android/`, run `gradlew.bat testDebugUnitTest assembleDebug compileDebugAndroidTestKotlin`, then `gradlew.bat connectedDebugAndroidTest` with an emulator or device. Verify release compilation excludes gallery references. Preserve existing tests. No screenshot framework, new DI container, navigation library, icon pack or Compose test dependency is needed for this plan.

For each review record build, device or preview size, scheme, font scale, selected palette, state, expected and actual result. Compare light/dark pairs and System changes, compact portrait and landscape, default and 200% font, long labels and inset handling. Measure final composited colors at the weakest gradient point. Require 4.5:1 normal text and 3:1 large text and meaningful graphics. Check TalkBack order, focus, selected states, touch targets, clipping and motion disabled on device using deployed components or Studio Run Preview where supported. Record unavailable checks as pending. Do not treat static previews as device evidence.

### 1B.5 handoff evidence

The local audit used the Phase 1B working tree on `feature/phase1b-design-system` at baseline `b36961d`. Independent QA requested corrections and approved the second static review. No hosted CI result is implied.

| Check | Evidence and result |
| --- | --- |
| Automated Android checks | Gradle test and both APK builds succeeded. 42 JVM tests passed, including wrong-type preference recovery, environment and UUID isolation, late writes, erasure, sample state and contrast. The debug test APK ran both instrumentation tests on API 37 (Room and real Preferences DataStore). |
| Debug Run Preview, normal portrait | At 1280 × 2856 px, default density and 100% text, the Scene menu exposed loading, empty, retryable error, offline and signed-out samples. Signed Out hid personal navigation. The gallery separately demonstrates missing offline content. Earlier 1B.4 walkthroughs covered Home, Library, Tracking, Profile and the three detail tabs in both schemes, including game selection, reversible spoilers, filters, manual capacity handling and simulated account actions. |
| Compact and landscape inspection | On API 37 at 480 dpi, 320 × 640 dp and 640 × 320 dp, 200% text and animator scale zero, the old header or navigation consumed the viewport. After reflow the Home content and navigation were reachable in both orientations. The Tracking card now measures wrapped content, with a fully visible 264 × 53 dp Continue target in compact portrait. The menu and Scene targets measured 48 dp high. Landscape navigation targets measured 151 × 82 dp. Partial items at scroll boundaries are excluded. |
| Spoilers and focus | On Portal 2 at 200% in compact portrait, the guide scrolled to Hide spoiler after expansion. UI Automator confirmed the private title disappeared again. Home now uses the same steps as Journey. TalkBack showed initial focus. In a separate keyboard check at default scale, successive Tab presses focused Continue, View guide, Portal 2, Home and Library. Sequential speech, the full swipe order and every target at every size remain unverified. Repeat with a human reader before production screen migration. |
| Color and motion | Automated token checks cover both themes, all four scoped gradients and progress pairs. The rendered System theme on Signed Out followed Light and Dark. White on the sampled left edge of the enabled button measured 4.67:1 and 5.38:1 respectively. See [design system](design-system.md) for the token calculations. Static content remains usable without animation. Celebration controls are preview choices only. |
| Packaging | DEX inspection located the preview package and sample labels only in Debug. Both APKs launch MainActivity and declare the existing INTERNET and app-specific receiver permissions. Source inspection found no new provider, transport or demo I/O. No live network or production authentication exercise was performed. |

The earlier plan describes intended coverage. Device sampling does not certify every font, locale, accessibility service or physical device. No account is bound in the production diagnostic screen. Only the theme repository is wired. Preview selections reset on recreation and do not test restoration of a signed-in session. Keep the existing diagnostic behavior until the separately approved gate and restoration order are specified.

## 6. Phase boundaries and open specifications

- **1C, T03/T06 and M42-01–02.** Specify session validation, secure storage, callback restoration and cleanup before implementation. Gate account-scoped ViewModel creation before initialization, including process restoration. First login requires connectivity. Allow offline access only until local session expiry. Preserve verified HTTPS, PKCE S256 and reference-only callbacks. Use mock authentication only. No mock-to-real conversion or fallback.
- **M42-07.** Warn on pending changes. Logout retains preferences and protected pending work, clears token and reconstructible personal cache and cannot confirm remote revocation offline. A bare 401 suspends delivery until the original UUID reauthenticates. Confirmed deletion clears personal data. Preserve separate M3 incomplete and uncertain outcomes, including session and queue cleanup on deletion_incomplete. Foreground delivery must never trigger Steam.
- **1D and beyond, M42-03–06 and M42-08.** Multi-user deletion barriers precede separately authorized experiments. Quota enforcement, evidence hashing, schema freshness and sync ordering belong behind backend boundaries. Unknown evidence stays unknown. Keep Steam, manual and guide progress separate. No experiments, credentials, sync jobs or live integration in 1B.
- **Before moving on.** Validate concrete color pairs, typography, motion, startup theme and layouts. Specify storage isolation and erasure before personal persistence. Choose production back-stack mechanics only when needed. These are implementation details. T01–T09 stand, T10–T12 stay deferred and P34 remains pending.
