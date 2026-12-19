# Platinum Tracker — Product Vision

**Milestone:** M4.1.2 — Technical and Product Documentation Reconciliation
**Decision owner:** Product Owner
**Status:** P01–P33 approved as product direction. P34 remains open.

Platinum Tracker helps Steam players return to a game, see what remains for 100% completion and choose what to do next without spoiling the experience. A player can follow a suggested route, pursue several objectives together or browse independently.

## 1. How to read these decisions

The register records the intended experience. Explicit MVP commitments and future work are identified below. Other decisions describe direction without assigning a release. Product approval alone does not authorize implementation, a new integration or a change to an accepted contract.

[PROJECT_SPEC](PROJECT_SPEC.md) defines the technical baseline. The [ROADMAP](ROADMAP.md) describes delivery plans and proposals. Accepted [ADRs](docs/decisions/) remain authoritative until explicitly reconciled. Section 6 records the approved T01–T09 changes. These supersede conflicting earlier proposals only within their stated scope. T10–T12 are deferred.

## 2. Audience and purpose

| ID | Approved product decision |
| --- | --- |
| P01 | The primary identity is a gaming companion that helps players pursue completion throughout their journey. |
| P20 | Design primarily for **Casual Completionists**. **Hardcore Completionists** and **Explorers** are also relevant audiences. Consider **Competitive Collectors** in the future. |
| P21 | The MVP goal is **100% completion**. Future predefined and custom goals remain separate from the Steam completion percentage. |
| P19 | Keep essential functionality free. Start with cosmetics and voluntary support for financial sustainability. Evaluate other models later. Pricing and launch timing remain open. |

## 3. The player journey

### Getting started and returning

| ID | Approved product decision |
| --- | --- |
| P09 | Import the player's Steam Library and make journey personalization optional. |
| P22 | Offer optional, contextual onboarding. Explain on the authentication screen that initial achievement and guide support covers only **Portal 2**, **Stardew Valley**, **Hades** and **Terraria**. |
| P03 | Center Home on continuing the current journey. |
| P04 | Prefer the pinned active game, then the last active game viewed. See T07 for fallback and pin removal. |
| P05 | Use four primary destinations in this order — **Home**, **Library**, **Tracking**, **Profile**. |
| P06 | Open Game Detail on **Journey** by default, with **Achievements** and **Overview** freely accessible. |

### Choosing the next objective

| ID | Approved product decision |
| --- | --- |
| P02 | Lead with intelligent recommendations by default. Keep navigation free and the suggested roadmap optional. |
| P07 | Explain dependencies and show which objectives can be pursued in parallel. Players may ignore suggestions. |
| P08 | Hide spoiler content by default. Reveal each spoiler individually only when the player explicitly requests it. |
| P11 | Make guides interactive, with short steps and expandable details. |
| P33 | Review guides rigorously. Show how current the guidance is and disclose known limitations. Distinguish factual review, source and reuse rights checks, and community validation. None substitutes for the others. |

### Managing progress

| ID | Approved product decision |
| --- | --- |
| P23 | In the MVP, a journey can be **active**, **paused** or **archived** independently of the current completion percentage. Allow up to five active journeys and preserve progress across state changes. Limit app-open achievement synchronization to active supported journeys. Completion does not automatically archive a journey. |
| P10 | Count base-game and DLC achievements. Only Steam evidence can verify completion. Preserve verified completions when the current total changes. Never invent historical dates. Leave the completion date unknown when the evidence cannot establish it. |
| P24 | Automatically cache tracked game content including guides so they can read guides and mark steps offline. Prioritize performance and low resource use. |
| P16 | Keep celebrations brief, proportionate to the accomplishment and unobtrusive. |

For example, a player who reached a verified 100% before a DLC release can retain that achievement in their history even if new achievements lower today's percentage. Historical completion and current progress answer different questions.

## 4. Brand and visual direction

| ID | Approved product decision |
| --- | --- |
| P26 | The commercial name may change. |
| P28 | **Questbound** is a finalist subject to commercial validation. **Platinum Tracker** remains the technical project name. |
| P27 | Build the brand around gaming and adventure. |
| P29 | The logo concept, **The Ascension**, combines a trophy, a mountain and a star. |
| P30 | Use a hybrid visual identity with cinematic, simplified and monochrome versions. |
| P13 | Pursue a **Premium Gaming** aesthetic with cinematic influences. |
| P14 | Keep purple as the global brand color. Start with curated palettes for individual games. Keep semantic colors consistent and accessible across palettes. |
| P31 | Use modern, premium typography with a cinematic character. |
| P32 | Adapt information density to each screen and to accessibility needs. |
| P15 | The mockups establish the approved visual direction. Final layouts remain open. |

## 5. Future direction and open decisions

| ID | Horizon | Decision |
| --- | --- | --- |
| P12 | Post-MVP | Introduce **Full**, **Basic** and **Not yet supported** catalog tiers. The four-game MVP support boundary remains unchanged. |
| P17 | Post-MVP | Recognize personal accomplishments through distinctions. Avoid XP and artificial streaks. |
| P18 | Gradual evolution | Keep individual tracking central. Begin with achievement sharing, then introduce profiles and friends, followed by community contributions. |
| P25 | Post-MVP | Offer useful, configurable notifications. The MVP excludes push notifications. |
| P34 | **Pending** | Launch strategy remains undecided. |

## 6. Approved technical decisions

### T01 — Journey lifecycle (P23)

Keep one tracking record per account and game. Only owned, supported games qualify. Other games stay in the complete accessible Library as `Not yet supported`. An interest list is deferred. Tracking state and completion are independent. The backend enforces at most five active journeys per account transactionally across devices.

| From | To | Condition |
| --- | --- | --- |
| Untracked | Active | Supported game and a free active slot |
| Active | Paused | Always allowed |
| Active or paused | Archived | At least one historical 100% completion verified by Steam for this account and game (T04), regardless of the current percentage |
| Paused or archived | Active | A free active slot |
| Any tracked state | Untracked | Non-destructive removal |

Without a verified historical milestone, an active journey can be paused and either state can be removed from Tracking, but neither can be archived. Completion never archives automatically. New achievements never reactivate an archived journey. Removal stops eligibility for new achievement requests. Keep manual progress, guide steps and verified milestones available on re-addition. Destructive reset is only a future possibility.

### T02 — Steam synchronization (P23)

- On app open, refresh the complete accessible Library separately. Select only active supported games for achievements.
- On addition or reactivation, request an achievement refresh for that game. Manual refresh works in any tracked state without changing state or taking an active slot.
- Recheck eligibility for the trigger before each new achievement request, including retries. Already issued requests may finish and persist results after pause, archive or removal. Continue other games. Sync never recreates or reactivates tracking.
- Account deletion takes precedence over dispatch and persistence. Never recreate deleted data. Preserve snapshots, ownership checks, budgets, cooldowns, concurrency limits and idempotency under [ADR-004](docs/decisions/ADR-004-sync.md) and [ADR-005](docs/decisions/ADR-005-api-contract.md). No periodic or background Steam sync.

### T03 — Authentication disclosure (P09, P22)

Display static text on the authentication screen explaining initial support for Portal 2, Stardew Valley, Hades and Terraria. Authentication is mandatory before access. Onboarding is optional. Import the complete accessible Library after authentication.

### T04 — Verified completion history (P10, P21)

Record one milestone per account, game and distinct achievement set, only on complete verified Steam evidence of 100%. Compare achievement identifiers, not counts. Repeated syncs cannot duplicate a milestone. Record when the app verified it. Never fabricate a historical completion date. Keep history separate from the current base-game plus DLC percentage, including known unowned DLC. Incomplete evidence leaves the current percentage unknown. Preserve milestones through pause, archive and removal. Delete them with the account. A Trophy Room is not required for the MVP.

### T05 — Offline cache (P24)

Automatically cache tracked game content. Give active games highest priority, keep existing paused content at lower priority and retain archived content while space allows. Removed games become eligible for eviction. Cache clearing never removes progress or pending operations.

Offline, show the last cached Library, achievements, guides and history. Allow checking and unchecking guide steps. Flag stale Steam data and isolate accounts. Tracking changes, Steam sync and fetching new guides require connectivity. Version content updates, prioritize text and progress, compress and lazily load images and exclude video downloads. Measure storage before setting limits. Manual guide downloads are deferred.

### T06 — Offline sessions and pending operations (P24)

First authentication requires connectivity. Allow offline access until the local 30-day session expires, then require reauthentication. The backend remains authoritative. Devices cannot immediately detect remote revocation offline.

Persist step changes locally and reflect them immediately in the UI. Retain the account-specific queue across shutdown and transient failures. Deliver automatically only in the foreground on reconnection or online reopen with a validated session. Never initiate Steam sync. Preserve server authority, version isolation, operation identity, replay, conflict resolution and retention.

An invalid session suspends delivery. A `401 invalid_session` ends the local session without proving deletion. Keep pending operations isolated until the same original account reauthenticates. Never deliver through a different identity. Confirmed account deletion clears local account data and pending operations. Preserve the existing `503 deletion_incomplete` rule to clear session and pending operations without claiming success. Other deletion responses retain their distinct handling.

### T07 — Navigation and preferences (P03–P06)

Use Home, Library, Tracking and Profile. Open Game Detail on Journey, alongside Achievements and Overview. Store Dark/Light/System, pinned game, last viewed game, revealed spoilers, onboarding completion and celebration reduction or disabling locally per account in Preferences DataStore. No cross-device preference sync in the MVP. Reinstallation may reset preferences.

Home selects the active pin, then the last active game viewed, then the most recently added active game, then a prompt to start a journey. Pausing or archiving temporarily skips the pin. Resuming restores it. Removing the game from Tracking clears the pin.

### T08 — Guidance and trust (P02, P07–P09, P11, P33)

Use rules and verified editorial dependencies to suggest next steps from missing achievements, prerequisites, missables, guide steps, parallel objectives and editorial priorities. Keep navigation free. Use conditional advice where internal game state is unknown.

Editors classify spoilers as `none`, `minor` or `major`. Hide minor and major by default across names, images, descriptions, guides, search and recommendations. Each reveal must be explicit, individual and reversible.

Curate English guides with traceable sources, last review, version, known limitations and a way to report problems. Keep factual review, rights clearance and community validation distinct. AI may assist internal editors only. No automatic publishing, production AI, live game monitoring or advanced route optimization in the MVP.

### T09 — Adaptive design (P13–P16, P27–P32)

Evolve Dark Neon and Material 3 toward cinematic Premium Gaming. Use curated global and game tokens with global fallback in Dark/Light/System. Indicative pairs are purple/silver globally, red/gold for Hades, cyan/orange for Portal 2, green/gold for Stardew Valley and purple/green for Terraria.

Adapt primary buttons, progress, selected tabs and subtle backgrounds or surfaces. Keep navigation, typography, component structure and semantic colors consistent. Reuse Compose and Material 3 components. No new Gradle module or external library solely for this system.

Allow subtle gradients, controlled glow, imagery with readable overlays, microanimations and proportionate celebrations. Avoid permanent animated backgrounds, constant particles and costly effects. Respect reduced motion, accessibility, contrast and image rights. Final colors, fonts, layouts and animation details require prototyping and validation.

## 7. Specification dependencies and deferred decisions

Before implementation, define the journey transition and reactivation API details, milestone schema and set identification method, queue structure and retries, local data security, account isolation, logout and local erasure policy, and guide reporting mechanism. Measure cache needs and validate prototypes. See the [roadmap](ROADMAP.md) for sequencing.

- **T10 — Deferred.** Future catalog tiers and predefined or custom goals remain separate from the MVP Steam percentage.
- **T11 — Deferred.** Personal distinctions without XP or artificial streaks, gradual social features and configurable notifications remain future work.
- **T12 — Deferred.** Cosmetics and voluntary support are the first funding options to explore. Questbound remains a finalist subject to commercial validation. Platinum Tracker remains the technical name.

P34 remains pending. Documentation approval grants no implementation or live integration permission.
