"""Transactional account deletion and recovery for one shared SQLite database."""

from collections.abc import Callable
from dataclasses import dataclass
import random
import sqlite3
from uuid import uuid4

from app.auth_errors import AccountStateError, InvalidSessionError
from app.persistence.auth_repository import MOCK_SUBJECTS
from app.persistence.database import Database


LEASE_MS = 300_000
EXPIRATION_WINDOW_MS = 900_000


@dataclass(frozen=True)
class Lease:
    operation_id: str
    user_id: str
    owner: str
    generation: int
    alert_pending: bool = False


class DeletionError(Exception):
    def __init__(self, code: str):
        super().__init__(code)
        self.code = code


def _state(conn: sqlite3.Connection, user_id: str) -> sqlite3.Row | None:
    # All callers hold a transaction, including fresh-connection reconciliation.
    user = conn.execute("SELECT status FROM users WHERE user_id = ?", (user_id,)).fetchone()
    pending = conn.execute(
        "SELECT * FROM pending_account_deletions WHERE user_id = ?", (user_id,)
    ).fetchone()
    if (user is not None and user["status"] == "deleting") != (pending is not None):
        raise AccountStateError
    return pending


def _owns(row: sqlite3.Row | None, lease: Lease, now: int) -> bool:
    return bool(
        row is not None
        and row["operation_id"] == lease.operation_id
        and row["state"] == "leased"
        and row["lease_owner"] == lease.owner
        and row["lease_generation"] == lease.generation
        and row["lease_expires_at_ms"] > now
    )


def _invalidate_attempts(conn: sqlite3.Connection, user_id: str, now: int) -> None:
    subject = conn.execute(
        "SELECT mock_subject FROM users WHERE user_id = ? AND identity_source = 'mock'",
        (user_id,),
    ).fetchone()
    if subject is None or subject[0] not in MOCK_SUBJECTS:
        raise AccountStateError

    # Count only live proofs crossing this barrier. Rollback includes these counters.
    conn.execute(
        """UPDATE auth_barrier_metrics SET
           anonymous_invalidations = anonymous_invalidations + (
               SELECT COUNT(*) FROM login_attempts
               WHERE completed_at_ms IS NULL AND expires_at_ms > ?
                 AND generation = (SELECT generation FROM auth_generation)
           ),
           bound_invalidations = bound_invalidations + (
               SELECT COUNT(*) FROM mock_handoff_bindings b
               JOIN auth_handoffs h USING(attempt_id)
               JOIN login_attempts a USING(attempt_id)
               WHERE b.mock_subject = ? AND h.consumed_at_ms IS NULL
                 AND h.expires_at_ms > ? AND a.expires_at_ms > ?
           )""",
        (now, subject[0], now, now),
    )
    conn.execute(
        "DELETE FROM auth_handoffs WHERE attempt_id IN "
        "(SELECT attempt_id FROM mock_handoff_bindings WHERE mock_subject = ?)",
        (subject[0],),
    )
    if conn.execute(
        "SELECT 1 FROM mock_handoff_bindings WHERE mock_subject = ?", (subject[0],)
    ).fetchone():
        raise AccountStateError

    if conn.execute(
        "UPDATE auth_generation SET generation = generation + 1 WHERE singleton_id = 1"
    ).rowcount != 1:
        raise AccountStateError


class DeletionRepository:
    def __init__(self, database: Database, clock: Callable[[], int]):
        self._database = database
        self._clock = clock

    def begin(self, token_hash: bytes) -> Lease | None:
        committing = False
        try:
            with self._database.connect() as conn:
                conn.execute("BEGIN IMMEDIATE")
                now = self._clock()
                session = conn.execute(
                    "SELECT user_id FROM app_sessions JOIN users USING(user_id) "
                    "WHERE token_hash = ? AND identity_source = 'mock' "
                    "AND mock_subject IN (?, ?) "
                    "AND revoked_at_ms IS NULL AND expires_at_ms > ?",
                    (token_hash, *MOCK_SUBJECTS, now),
                ).fetchone()
                if session is None:
                    raise InvalidSessionError
                user_id = session["user_id"]
                if _state(conn, user_id) is not None:
                    raise InvalidSessionError
                lease = Lease(str(uuid4()), user_id, str(uuid4()), 1)
                conn.execute(
                    "UPDATE users SET status = 'deleting', deletion_requested_at_ms = ? "
                    "WHERE user_id = ?", (now, user_id),
                )
                # Revocation and physical removal share the same commit (D52).
                conn.execute(
                    "UPDATE app_sessions SET revoked_at_ms = ? "
                    "WHERE user_id = ? AND revoked_at_ms IS NULL", (now, user_id),
                )
                conn.execute("DELETE FROM app_sessions WHERE user_id = ?", (user_id,))
                _invalidate_attempts(conn, user_id, now)
                conn.execute(
                    """INSERT INTO pending_account_deletions (
                        operation_id, user_id, state, created_at_ms, updated_at_ms,
                        attempt_count, last_attempt_at_ms, lease_owner,
                        lease_expires_at_ms, lease_generation
                    ) VALUES (?, ?, 'leased', ?, ?, 1, ?, ?, ?, 1)""",
                    (lease.operation_id, user_id, now, now, now, lease.owner, now + LEASE_MS),
                )
                committing = True
            return lease
        except (sqlite3.Error, OSError):
            if not committing:
                raise DeletionError("deletion_not_started") from None
        return self._reconcile(lease, initial=True)

    def _reconcile(self, lease: Lease, *, initial: bool) -> Lease | None:
        # Never use the mock subject here. A fresh login may own a different UUID.
        try:
            with self._database.connect() as conn:
                conn.execute("BEGIN")
                row = _state(conn, lease.user_id)
                if row is None:
                    if conn.execute(
                        "SELECT 1 FROM users WHERE user_id = ?", (lease.user_id,)
                    ).fetchone() is None:
                        return None
                    if initial:
                        raise DeletionError("deletion_not_started")
                    raise AccountStateError
                # A concurrent request or recovery worker can own the operation.
                if initial and _owns(row, lease, self._clock()):
                    return lease
                raise DeletionError("deletion_incomplete")
        except (sqlite3.Error, OSError):
            code = "deletion_status_unknown" if initial else "deletion_finalization_unknown"
            raise DeletionError(code) from None

    def claim(self, operation_id: str) -> Lease | None:
        with self._database.connect() as conn:
            conn.execute("BEGIN IMMEDIATE")
            now = self._clock()
            row = conn.execute(
                "SELECT * FROM pending_account_deletions WHERE operation_id = ?", (operation_id,)
            ).fetchone()
            if row is None:
                return None
            _state(conn, row["user_id"])
            expired = row["state"] == "leased"
            due = row["lease_expires_at_ms"] if expired else row["next_attempt_at_ms"]
            if now < due:
                return None

            # Replacing the expired generation in this same transaction is the
            # deduplication point. Compare expiry timestamps, never poll times.
            previous = row["last_lease_expired_at_ms"]
            repeat = expired and previous is not None and 0 <= due - previous <= EXPIRATION_WINDOW_MS
            pending = bool(row["alert_pending"] or repeat)
            owner = str(uuid4())
            generation = row["lease_generation"] + 1
            conn.execute(
                """UPDATE pending_account_deletions SET state = 'leased', updated_at_ms = ?,
                    attempt_count = attempt_count + 1, last_attempt_at_ms = ?,
                    next_attempt_at_ms = NULL, lease_owner = ?, lease_expires_at_ms = ?,
                    lease_generation = ?, lease_expiration_count = lease_expiration_count + ?,
                    last_lease_expired_at_ms = ?, alert_pending = ?
                    WHERE operation_id = ? AND lease_generation = ?""",
                (now, now, owner, now + LEASE_MS, generation, int(expired),
                 due if expired else previous, pending, operation_id, row["lease_generation"]),
            )
            return Lease(operation_id, row["user_id"], owner, generation, pending)

    def renew(self, lease: Lease) -> bool:
        with self._database.connect() as conn:
            conn.execute("BEGIN IMMEDIATE")
            now = self._clock()
            if not _owns(_state(conn, lease.user_id), lease, now):
                return False
            conn.execute(
                "UPDATE pending_account_deletions SET updated_at_ms = ?, "
                "lease_expires_at_ms = ? WHERE operation_id = ?",
                (now, now + LEASE_MS, lease.operation_id),
            )
            return True

    def fail(self, lease: Lease, code: str) -> None:
        if code != "cleanup_failed":
            raise ValueError("Invalid deletion failure category")
        with self._database.connect() as conn:
            conn.execute("BEGIN IMMEDIATE")
            now = self._clock()
            row = _state(conn, lease.user_id)
            if not _owns(row, lease, now):
                return
            # Saturate before exponentiation. Retries have no attempt limit.
            interval = min(3_600_000, 30_000 << min(7, row["failure_count"]))
            retry = now + random.randint(interval // 2, interval)
            conn.execute(
                """UPDATE pending_account_deletions SET state = 'retry_wait', updated_at_ms = ?,
                    failure_count = failure_count + 1, last_failure_at_ms = ?,
                    last_failure_code = ?, next_attempt_at_ms = ?, lease_owner = NULL,
                    lease_expires_at_ms = NULL WHERE operation_id = ?""",
                (now, now, code, retry, lease.operation_id),
            )

    def acknowledge_alert(self, lease: Lease) -> bool:
        with self._database.connect() as conn:
            conn.execute("BEGIN IMMEDIATE")
            row = _state(conn, lease.user_id)
            now = self._clock()
            if not _owns(row, lease, now) or not row["alert_pending"]:
                return False
            conn.execute(
                "UPDATE pending_account_deletions SET alert_pending = 0, updated_at_ms = ? "
                "WHERE operation_id = ?", (now, lease.operation_id),
            )
            return True

    def finalize(self, lease: Lease, *, lost: Callable[[], bool] | None = None) -> None:
        committing = False
        try:
            with self._database.connect() as conn:
                conn.execute("BEGIN IMMEDIATE")
                row = _state(conn, lease.user_id)
                if lost is not None and lost():
                    raise DeletionError("deletion_incomplete")
                now = self._clock()
                if not _owns(row, lease, now) or row["alert_pending"]:
                    raise DeletionError("deletion_incomplete")
                _invalidate_attempts(conn, lease.user_id, now)
                # Account-owned rows, including the operation, cascade atomically.
                conn.execute("DELETE FROM users WHERE user_id = ?", (lease.user_id,))
                # Roll back the cascade and generation change if renewal failed
                # or the lease expired during the final writes.
                if (lost is not None and lost()) or self._clock() >= row["lease_expires_at_ms"]:
                    raise DeletionError("deletion_incomplete")
                committing = True
        except (sqlite3.Error, OSError):
            if not committing:
                raise DeletionError("deletion_incomplete") from None
            self._reconcile(lease, initial=False)
