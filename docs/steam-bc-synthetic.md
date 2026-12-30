# Steam B/C — approved decisions and synthetic preparation

Baseline d87946b. These decisions refine M42-04/05/06/08 and ADRs 002, 004–007.
Approval covers planning and the offline lab only. No live experiment, key
registration, integration, or production performance commitment is authorized.

## D92–D94 — Evidence

- **D92.** Distinguish ownership and temporary access only on unambiguous,
  explicit evidence for that title. Otherwise report unknown. A listing,
  achievement or DLC definition alone proves neither ownership nor access.
  Keep Library visibility independent of schema and player availability.
- **D93.** SHA-256 over versioned canonical identifier sets, scoped externally
  by game. The BC.0.1 v1 test encoding starts with ASCII PT-SET-v1 followed
  by a zero byte. Sort original case-sensitive UTF-8 bytes lexicographically,
  without normalization or trimming. Prefix each with its unsigned 64-bit
  big-endian byte length. Reject empty, blank, malformed and duplicate names,
  including duplicates across base and DLC. A changed set with the same count
  is distinct. Future milestones remain unique by account, game and set.
- **D94.** Distinguish complete, explicitly empty, private, unavailable, stale,
  unsupported, partial and contradictory evidence. Only a fresh complete
  nonempty schema covering base and all DLC (including unowned DLC), with
  exactly one explicit boolean per identifier, yields a synthetic fraction.
  Missing rows do not mean locked. Zero requires explicit evidence. Unknown
  current completion does not erase historical milestones. No synthetic
  result verifies Steam progress or alters manual or guide state.

## D95 — Privacy and shutdown

Start with the Product Owner alone. Two or three volunteers require separate
approval. Before participation publish the notice, document purpose, lawful
basis, recipients, transfers, safeguards, withdrawal and retention. Verify
operator eligibility, terms, registration, accounting window and zero cost.
Obtain separate authorization for one operator key. Keep it backend-only,
outside source control, Android, diagnostics and reports. Never solicit
participant keys. Stop on withdrawal, risk, incompatible terms or cost.

Each experiment has its own persistent seven-day maximum including verified
cleanup. No automatic renewal or restart reset. Fail closed on missing,
corrupt or inconsistent active-cycle records, clock regression or anomalous
time. Before admission reserve a separate margin for B and for C covering
remaining mandatory retention, shutdown, deletion and verification. Block
admission at or below that margin. Quantify and approve each margin before
live use based on that experiment's data and obligations. Never reuse A's
clock or margin. Minimize collection, avoid storing raw responses, revoke
access, purge experimental data and verify absence including temporary copies.
Retain only anonymous results. Revoke the key at final closure unless reuse
is explicitly approved. Never claim closure while cleanup is uncertain.

## D96–D97 — Global quota and outcomes

Reserve each outbound call atomically and durably before dispatch across
workers, retries and restarts. Never refund uncertain reservations. Warn at
50,000, alert at 75,000 and suspend at 90,000 per validated daily window.
Before admission, exhaustion returns HTTP 503 steam_quota_exhausted, with
retry_at only if determinable. No run, cooldown or bypass consumption.
Once admitted, normal cooldown, bypass and idempotency rules stand. Preserve
completed items and mark undispatched work not_processed with quota reason.
Apply ADR-004 completed, partially_completed or failed by actual outcomes.
Keep 429 sync_cooldown distinct. Preserve local reads, stale snapshots,
eligible online Tracking management, manual progress and guides under existing
session and ownership rules. No automatic catch-up or extra sync triggers.

## D98 — Exploratory targets

After B, confirm scenarios and sampling against cooldown and quota constraints.
Explore at least 20 authorized runs per representative scenario, separating
warm and expired schemas. Report sample size, median, p95, maximum, calls,
retries and partial results. Explore at least 95% complete runs and p95 at
most 25 seconds under normal conditions. These are not production guarantees.
Require zero deadline violations. Keep the 30-second budget, sequential order,
5-second call timeout and at most one transient retry if it fits.

## BC.0 — Offline preparation

1. **BC.0.1** exercises D92–D94 with invented per-title fixtures, fixed
   hash vectors, contradictory responses, privacy and DLC cases. Run from
   the lab root with Python 3.14 and no installed packages:
   `python -I -S -B -m unittest discover -s experiments/steam_bc -v`.
   Acceptance requires deterministic results, unknown fractions on insufficient
   evidence and no provider, account, credential, network or application access.
2. **BC.0.2** implemented in the isolated lab. Simulated provider, controlled clock and isolated
   SQLite for quota boundaries, concurrency, restart and degradation.
3. **BC.0.3** implemented offline. Deterministic latency, retries, deadlines, cooldown,
   idempotency and concurrent deletion scenarios. Require independent QA.

### Unverified assumptions

Inputs are normalized, same-game observations, not Steam payloads. The lab
assumes a trustworthy completeness signal, explicit unlock states, known DLC
coverage and nonnegative schema age in whole seconds (stale from 86,400).
The source objects retain independent statuses. The assessment reports one
blocking status. B must establish whether ownership, temporary access, privacy,
empty responses, missing unlocks, hidden definitions, stable names, DLC coverage
and freshness can actually be distinguished. C must measure real latency.
No fixture establishes provider feasibility or satisfies the integration gate.

### BC.0.2 — Global reservation simulation

Run the discovery command above with `-p test_quota_lab.py` for quota tests alone.
Each test uses a fresh temporary SQLite directory. All workers for a scenario
share that file. Fixed windows are half-open, with explicit synthetic origin
100 and width 3,600 seconds in tests. Neither value predicts Valve accounting.
A different configuration on reopen or a clock below the persisted floor
fails closed. Production accounting boundaries still require validation.

BEGIN IMMEDIATE serializes admission, the first reservation, the cooldown
and any threshold event. Further calls and retries commit separate reservations
before dispatch. The scripted provider runs outside transactions. Reservation
90,000 is the last available slot. The threshold events are durable local
observations only. No external alert delivery occurs. A lost commit acknowledgement
does not authorize dispatch or a refund. A committed unfinished key stays running
without automatic replay. Worker lifecycle recovery is outside this simulator.

A rejected new run consumes neither cooldown nor bypass. An admitted run keeps
both rules even when later work cannot start. A denied retry leaves the attempted
item failed, while untouched items are not processed. Earlier success records
remain readable under their original keys, including after process exit.
The model uses normalized synthetic string labels and serializable outcomes,
not application endpoints, personal data or production snapshots.
Tests exercise competing connections, interpreter exit, rollback, uncertain
dispatch and acknowledgement, fixed-window rollover and degraded outcomes.
BC.0.3 reuses this admission transaction and quota accounting.

### BC.0.3 — Sequential synchronization scenarios

Run the discovery command above for all three milestones or add
`-p test_sync_lab.py` for the scheduling scenarios. The synthetic window
(origin 0, width 200,000 seconds) is deliberately unrelated to Valve time.
Only scripted events advance the shared integer clock. No wall-clock latency
measurements, HTTP handlers, background jobs or application data are involved.

- App open snapshots eligible games in SQLite, then calls Library first.
  Never-successful games precede previously successful games. Within a group
  unattempted games precede older then newer attempts, with position as tie
  breaker. A persisted add or reactivation targets one active game. Manual
  refresh is allowed in any tracked state. No membership changes are inferred.
- Cold or expired shared schemas cost one additional call per game. Warm
  schemas skip this call. Player data is assessed separately via BC.0.1.
  A schema turning stale before the response cannot replace valid progress.
  This lab uses a fixed synthetic schema, language and version. Ownership
  and support are explicit fixture inputs, never inferred from Library errors.
- Each dispatch requires positive remaining time. Initial calls are capped
  at min(5s, remaining). A response exactly at the limit succeeds if valid.
  A timeout or transient failure permits one retry only with at least 5s
  left. At 30s no further calls or reservations start. Timeout and failure
  survive lost eligibility before retry. Deletion overrides both outcomes.
- The SQLite admission transaction serializes requests per UUID. Equivalent
  in-flight keys share the original result. Conflicting requests do not spend
  quota. A 15-minute cooldown permits one explicit manual bypass which resets
  the interval already consumed. A replay is resolved before quota checks.
- Scripts inject changes after dispatch but before delivery. The model
  rechecks eligibility before further calls and fences responses on deletion.
  Account removal represents the deletion barrier, not a production cleanup
  worker. Previously issued observations may finish after Tracking removal.
  No test reuses a deleted UUID. Snapshots are synthetic version markers and
  fractions, not raw payloads. An unsuccessful refresh preserves the last
  successful version and time. No prior snapshot is distinct from an empty one.
- The threaded test synchronizes two clients at a fixed event boundary.
  Costs for database work, process scheduling and transport are not modeled.
  This is not a proof of real network cancellation, crash recovery of active
  runs, live accounting boundaries, or D98 performance. B/C and integration
  remain separately gated under M42-08.

### BC.0 acceptance

All 39 offline tests passed on Python 3.14 (10 evidence, 12 quota and
17 synchronization tests). Independent QA approved the suite after confirming
that lost eligibility suppresses retries without erasing a prior timeout or
failure, and account deletion still takes precedence. Acceptance applies only
to the experimental branch. Live B/C validation and integration remain pending.
