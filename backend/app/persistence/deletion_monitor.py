"""Durable worker heartbeat and a consistent view of deletion eligibility."""

from collections.abc import Callable
from dataclasses import dataclass

from app.persistence.database import Database


@dataclass(frozen=True)
class Poll:
    due: tuple[str, ...]
    pending: int
    age_ms: int
    failures: int
    delay_ms: int
    expired_ms: int
    heartbeat_gap_ms: int
    inconsistent: bool


class DeletionMonitor:
    def __init__(self, database: Database, clock: Callable[[], int]):
        self._database = database
        self._clock = clock

    def poll(self) -> Poll:
        with self._database.connect() as conn:
            conn.execute("BEGIN IMMEDIATE")
            now = self._clock()
            previous = conn.execute(
                "SELECT last_poll_at_ms FROM deletion_worker_health WHERE singleton_id = 1"
            ).fetchone()
            conn.execute(
                """INSERT INTO deletion_worker_health(singleton_id, last_poll_at_ms)
                   VALUES (1, ?) ON CONFLICT(singleton_id) DO UPDATE SET
                   last_poll_at_ms = excluded.last_poll_at_ms""", (now,),
            )
            # Neither inconsistent state may dispatch work. Detect missing
            # operations too, including when there are no due rows to claim.
            inconsistent = conn.execute(
                """SELECT 1 FROM users u LEFT JOIN pending_account_deletions p USING(user_id)
                   WHERE (u.status = 'deleting') != (p.operation_id IS NOT NULL) LIMIT 1"""
            ).fetchone()
            total, created, failures, retry, expiry = conn.execute(
                """SELECT COUNT(*), MIN(created_at_ms), MAX(failure_count),
                          MIN(next_attempt_at_ms), MIN(lease_expires_at_ms)
                   FROM pending_account_deletions"""
            ).fetchone()
            due = conn.execute(
                """SELECT p.operation_id FROM pending_account_deletions p
                   JOIN users u USING(user_id) WHERE u.status = 'deleting' AND
                   ((p.state = 'retry_wait' AND p.next_attempt_at_ms <= ?) OR
                    (p.state = 'leased' AND p.lease_expires_at_ms <= ?))""", (now, now),
            ).fetchall()

        def elapsed(timestamp: int | None) -> int:
            return 0 if timestamp is None else max(0, now - timestamp)

        return Poll(
            tuple(row[0] for row in due), total, elapsed(created), failures or 0,
            max(elapsed(retry), elapsed(expiry)), elapsed(expiry),
            elapsed(previous[0] if previous else None), inconsistent is not None,
        )

    def record_result(self, recovered: bool, failed: bool) -> None:
        with self._database.connect() as conn:
            conn.execute(
                """UPDATE deletion_worker_health SET
                   last_successful_recovery_at_ms = COALESCE(?, last_successful_recovery_at_ms),
                   last_error_code = ? WHERE singleton_id = 1""",
                (self._clock() if recovered else None, "recovery_failed" if failed else None),
            )
