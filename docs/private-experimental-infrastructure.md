# Private experimental infrastructure

**D99–D104 | Architecture direction approved by the Product Owner | Baseline d87946b**

The Product Owner approved temporary D101 strategy A exclusively for their
own private experimental use and explicitly accepted the risk of irreversible
personal data loss. Strategy C remains a candidate. All INF milestones remain
pending. This decision grants no operational or deployment authorization.

The [roadmap](../ROADMAP.md), [M42 decisions](real-steam-integration-proposal.md),
[ADR-003](decisions/ADR-003-auth-session.md),
[ADR-006](decisions/ADR-006-persistence-provenance.md) and
[ADR-007](decisions/ADR-007-privacy-operations.md) remain binding. The production
design does not change local HTTPS, Android offline policy, M3 deletion,
or the scope and retention clocks of separate experiments.

## Approved direction

- **D99 — Cost.** Prefer Oracle Cloud Always Free in an EU home region subject
  to eligibility, capacity and applicable terms. Exclude billable resources,
  paid upgrades and any dependency on trial credits. Include networking,
  addresses, storage, backup, monitoring, certificates and DNS in the cost
  check. Budget alerts do not cap charges. Stop if zero cost cannot be shown.
- **D100 — Runtime.** Start with one Linux ARM64 VM, targeting 1 OCPU and
  6 GB RAM, a 50 GB boot volume and a separate 50 GB persistent SQLite data
  volume. Supervise one Uvicorn/FastAPI process with systemd. Use Caddy for
  HTTPS with verified renewal, strict host checks, trusted proxy boundaries
  and no direct external backend port. Qualify actual ARM dependencies first.
- **D101 — Recovery objectives.** Seven-day rolling retention, a recovery
  point objective of 24 hours and a recovery time objective of four hours
  are experimental targets for recoverable material. No personal recovery
  objective or guarantee applies under A. The recovery mechanism remains open.
- **D102 — Security and monitoring.** Require MFA, least privilege, restricted
  administration, firewall rules, patching, isolated secrets and sanitized
  logs. Preserve M3 startup recovery, 30-second polling, 120-second heartbeat
  threshold, lease renewal, fencing, durable alerts and retries. Validate
  outage detection independent of the VM, storage health and TLS expiry.
  Any external monitoring or alert delivery requires separate approval.
- **D103 — Privacy.** Restrict participation to the Product Owner by backend
  authorization. Confirm applicable GDPR obligations, legal grounds, notice,
  recipients, processor terms, subprocessors, retention and international
  transfers before processing real data. EU hosting alone is insufficient.
- **D104 — Contingency.** If capacity is unavailable or the VM is reclaimed,
  suspend access and reassess capacity. Consider existing private equipment
  only after cost, security and availability review. No automatic failover,
  paid upgrade or artificial load. PostgreSQL migration requires its own
  decision and tests for transactions, concurrency and recovery.

## D101 recovery options

### A — Approved temporary strategy for the Product Owner only

The Product Owner explicitly accepts that all personal data may be permanently
and irreversibly lost, including account state, progress, preferences and
verified history. Neither personal RPO nor personal RTO is guaranteed.
This acceptance does not waive privacy, deletion or security obligations.
No volunteers or other participants are permitted under A.

Use an allowlist limited to reviewed, non-personal rebuild instructions,
sanitized configuration templates and redistributable non-personal catalog
material. Keep encrypted copies independent of the VM and primary storage.
Verify integrity and expiry, including older versions. Do not copy the live
SQLite file, its WAL or journals, personal exports, identifiers, session or
replay state, secrets, request logs, crash dumps or device data. Exclusion
also applies to automated snapshots, disk images and recovery artifacts.
Encryption alone does not qualify personal data for inclusion. Verify provider
defaults, temporary storage and backup policies. If exclusion cannot be
demonstrated, block real use.

After loss, rebuild in quarantine with empty personal storage. Never import
old sessions, replay records or device caches to reconstruct accounts. Block
traffic until old credentials and in-flight attempts cannot authorize access,
quota and replay safety are re-established, and outstanding deletion or
cleanup obligations can be reconciled. Unknown state blocks reopening.
Fresh authentication cannot establish continuity with a lost UUID. Never
replay operations from an earlier account. This is not a change to T06.

### C — Candidate for wider participation

Qualify an independent, durable, monotonic recovery generation without
identifying tombstones. Invalidate older generations before confirming
deletion. Fence restores during pending or uncertain deletion. Require
consistent post-cleanup copies, verified purge of superseded copies and
quarantined recovery with all authentication material invalidated.
A generation change alone does not erase backups. Missing, rolled-back or
inconsistent evidence must block personal recovery. Test crashes on both
sides of each SQLite and independent-store commit, concurrent restores,
and simultaneous loss of VM and primary storage. A gap before a safe new
copy may still cause data loss.

Resolve atomicity, retention, cost and M3 reconciliation explicitly before
implementation. Never repurpose the non-identifying residual Steam cleanup
record or report mandatory deletion complete on uncertainty. Qualify C and
obtain explicit approval before admitting anyone else to this environment.
Participation itself also requires separate authorization.

## Infrastructure milestones and transition criteria

| Stage | Evidence required to progress |
|---|---|
| INF.0 — Feasibility | Recheck eligibility, region, provider terms, zero-cost limits, privacy risks and recovery exclusions. Record blockers and obtain permission for synthetic qualification. |
| INF.1 — ARM qualification | On an authorized isolated ARM environment, validate Python 3.14 dependencies, SQLite migrations, backend suite, coverage gates, Caddy and systemd using synthetic data. Require passing results before hosting trials. |
| INF.2 — Isolated infrastructure | After separate operational approval, demonstrate TLS renewal, access controls, protected secrets, restart, independent alarms, snapshot exclusions and zero billable usage using synthetic data. |
| INF.3 — Failure rehearsal | With synthetic data, simulate joint VM and disk loss, deletion during failure, stale restore, disk exhaustion and clock anomalies. Demonstrate no account resurrection or revoked access, M3 recovery where state survives, safe blocking otherwise, backup expiry and measured non-personal RPO/RTO. Require independent QA. |
| INF.4 — Private go/no-go | Strategy A and loss acceptance are recorded for the owner alone. Still require security and privacy clearance, A/B/C evidence and separate integration and deployment approvals. Verify owner-only access, shutdown and cleanup before launch. Any unresolved gate keeps the environment closed. |

Passing a milestone never grants permission to create an account, submit a
card, provision infrastructure, expose endpoints, activate monitoring, obtain
keys, call Steam or process real data. Recheck each authorization before use.
