from __future__ import annotations

import hmac
import sqlite3
from collections.abc import Callable
from dataclasses import dataclass

from app.auth_errors import (
    AccountStateError,
    DuplicateLoginStateError,
    InvalidPkceVerifierError,
    LoginAttemptExpiredError,
)
from app.persistence.database import Database

ATTEMPT_RETENTION_MS = 24 * 60 * 60 * 1000
HANDOFF_TTL_MS = 2 * 60 * 1000
SESSION_TTL_MS = 30 * 24 * 60 * 60 * 1000
MOCK_SUBJECT = "fixture-user-001"


@dataclass(frozen=True)
class AuthenticatedIdentity:
    user_id: str
    identity_source: str
    mock_subject: str | None
    steamid64: str | None


@dataclass(frozen=True)
class CreatedSession:
    expires_at_ms: int


def _active(row: sqlite3.Row) -> bool:
    deleting = row["status"] == "deleting"
    if deleting != (row["operation_id"] is not None):
        raise AccountStateError
    return not deleting


def _mock_user(connection: sqlite3.Connection) -> sqlite3.Row | None:
    user = connection.execute(
        """
        SELECT u.user_id, u.identity_source, u.mock_subject, u.steamid64, u.status,
               d.operation_id
        FROM users AS u
        LEFT JOIN pending_account_deletions AS d ON d.user_id = u.user_id
        WHERE u.mock_subject = ?
        """,
        (MOCK_SUBJECT,),
    ).fetchone()
    if user is not None and not _active(user):
        raise LoginAttemptExpiredError
    return user


class AuthRepository:
    def __init__(self, database: Database) -> None:
        self._database = database

    @staticmethod
    def _purge_expired(connection: sqlite3.Connection, now_ms: int) -> None:
        connection.execute(
            "DELETE FROM auth_handoffs WHERE expires_at_ms <= ? "
            "OR consumed_at_ms IS NOT NULL",
            (now_ms,),
        )
        connection.execute(
            "DELETE FROM login_attempts WHERE expires_at_ms <= ?",
            (now_ms - ATTEMPT_RETENTION_MS,),
        )

    def purge_expired_records(self, clock: Callable[[], int]) -> None:
        with self._database.connect() as connection:
            connection.execute("BEGIN IMMEDIATE")
            self._purge_expired(connection, clock())

    def create_login_attempt(
        self,
        *,
        attempt_id: str,
        state_hash: bytes,
        code_challenge: str,
        redirect_uri: str,
        clock: Callable[[], int],
        ttl_ms: int,
    ) -> int:
        self.purge_expired_records(clock)
        with self._database.connect() as connection:
            connection.execute("BEGIN IMMEDIATE")
            now_ms = clock()
            expires_at_ms = now_ms + ttl_ms
            inserted = connection.execute(
                """
                INSERT INTO login_attempts (
                    attempt_id, state_hash, code_challenge, redirect_uri,
                    created_at_ms, expires_at_ms, generation
                ) VALUES (?, ?, ?, ?, ?, ?, (SELECT generation FROM auth_generation))
                ON CONFLICT(state_hash) DO NOTHING
                """,
                (
                    attempt_id,
                    state_hash,
                    code_challenge,
                    redirect_uri,
                    now_ms,
                    expires_at_ms,
                ),
            )

            if inserted.rowcount == 0:
                raise DuplicateLoginStateError
            return expires_at_ms

    def complete_mock_authorization(
        self,
        *,
        attempt_id: str,
        clock: Callable[[], int],
    ) -> str:
        self.purge_expired_records(clock)
        with self._database.connect() as connection:
            connection.execute("BEGIN IMMEDIATE")
            attempt = connection.execute(
                """
                SELECT redirect_uri, expires_at_ms, completed_at_ms
                FROM login_attempts WHERE attempt_id = ?
                  AND generation = (SELECT generation FROM auth_generation)
                """,
                (attempt_id,),
            ).fetchone()
            now_ms = clock()
            if (
                attempt is None
                or attempt["expires_at_ms"] <= now_ms
                or attempt["completed_at_ms"] is not None
            ):
                raise LoginAttemptExpiredError

            _mock_user(connection)
            updated = connection.execute(
                """
                UPDATE login_attempts SET completed_at_ms = ?
                WHERE attempt_id = ? AND completed_at_ms IS NULL AND expires_at_ms > ?
                """,
                (now_ms, attempt_id, now_ms),
            )
            if updated.rowcount != 1:
                raise LoginAttemptExpiredError
            connection.execute(
                """
                INSERT INTO auth_handoffs (
                    attempt_id, created_at_ms, expires_at_ms
                ) VALUES (?, ?, ?)
                """,
                (attempt_id, now_ms, now_ms + HANDOFF_TTL_MS),
            )
            return attempt["redirect_uri"]

    def exchange_handoff(
        self,
        *,
        attempt_id: str,
        verifier_challenge: str,
        user_id: str,
        token_hash: bytes,
        clock: Callable[[], int],
    ) -> tuple[CreatedSession, AuthenticatedIdentity]:
        self.purge_expired_records(clock)
        with self._database.connect() as connection:
            connection.execute("BEGIN IMMEDIATE")
            row = connection.execute(
                """
                SELECT a.code_challenge, a.expires_at_ms AS attempt_expires_at_ms,
                       a.completed_at_ms, h.expires_at_ms AS handoff_expires_at_ms,
                       h.consumed_at_ms
                FROM login_attempts AS a
                JOIN auth_handoffs AS h ON h.attempt_id = a.attempt_id
                WHERE a.attempt_id = ? AND a.generation = (SELECT generation FROM auth_generation)
                """,
                (attempt_id,),
            ).fetchone()
            now_ms = clock()
            if (
                row is None
                or row["attempt_expires_at_ms"] <= now_ms
                or row["completed_at_ms"] is None
                or row["handoff_expires_at_ms"] <= now_ms
                or row["consumed_at_ms"] is not None
            ):
                raise LoginAttemptExpiredError
            user = _mock_user(connection)
            if not hmac.compare_digest(row["code_challenge"], verifier_challenge):
                raise InvalidPkceVerifierError

            if user is None:
                connection.execute(
                    """
                    INSERT INTO users (
                        user_id, identity_source, mock_subject, steamid64,
                        status, created_at_ms, last_login_at_ms
                    ) VALUES (?, 'mock', ?, NULL, 'active', ?, ?)
                    """,
                    (user_id, MOCK_SUBJECT, now_ms, now_ms),
                )
                user = connection.execute(
                    "SELECT user_id, identity_source, mock_subject, steamid64 "
                    "FROM users WHERE user_id = ?",
                    (user_id,),
                ).fetchone()
            else:
                connection.execute(
                    "UPDATE users SET last_login_at_ms = ? WHERE user_id = ?",
                    (now_ms, user["user_id"]),
                )

            consumed = connection.execute(
                """
                UPDATE auth_handoffs SET consumed_at_ms = ?
                WHERE attempt_id = ? AND consumed_at_ms IS NULL AND expires_at_ms > ?
                  AND EXISTS (
                      SELECT 1 FROM login_attempts AS a
                      WHERE a.attempt_id = auth_handoffs.attempt_id
                        AND a.expires_at_ms > ? AND a.completed_at_ms IS NOT NULL
                  )
                """,
                (now_ms, attempt_id, now_ms, now_ms),
            )
            if consumed.rowcount != 1:
                raise LoginAttemptExpiredError

            expires_at_ms = now_ms + SESSION_TTL_MS
            connection.execute(
                """
                INSERT INTO app_sessions (
                    token_hash, user_id, created_at_ms, expires_at_ms
                ) VALUES (?, ?, ?, ?)
                """,
                (token_hash, user["user_id"], now_ms, expires_at_ms),
            )
            return (
                CreatedSession(expires_at_ms=expires_at_ms),
                AuthenticatedIdentity(
                    user_id=user["user_id"],
                    identity_source=user["identity_source"],
                    mock_subject=user["mock_subject"],
                    steamid64=user["steamid64"],
                ),
            )

    def get_active_identity(
        self, *, token_hash: bytes, clock: Callable[[], int]
    ) -> AuthenticatedIdentity | None:
        with self._database.connect() as connection:
            return self._session_identity(connection, token_hash, clock)

    @staticmethod
    def _session_identity(
        connection: sqlite3.Connection, token_hash: bytes, clock: Callable[[], int]
    ) -> AuthenticatedIdentity | None:
        row = connection.execute(
            """
            SELECT u.user_id, u.identity_source, u.mock_subject, u.steamid64,
                   s.expires_at_ms, u.status, d.operation_id
            FROM app_sessions AS s
            JOIN users AS u ON u.user_id = s.user_id
            LEFT JOIN pending_account_deletions AS d ON d.user_id = u.user_id
            WHERE s.token_hash = ? AND s.revoked_at_ms IS NULL
            """,
            (token_hash,),
        ).fetchone()
        # A reader can wait for an exclusive lock before fetching the row.
        if row is None or row["expires_at_ms"] <= clock() or not _active(row):
            return None
        return AuthenticatedIdentity(
            user_id=row["user_id"],
            identity_source=row["identity_source"],
            mock_subject=row["mock_subject"],
            steamid64=row["steamid64"],
        )

    def revoke_active_session(self, *, token_hash: bytes, clock: Callable[[], int]) -> bool:
        with self._database.connect() as connection:
            connection.execute("BEGIN IMMEDIATE")
            if self._session_identity(connection, token_hash, clock) is None:
                return False
            now_ms = clock()
            updated = connection.execute(
                """
                UPDATE app_sessions SET revoked_at_ms = ?
                WHERE token_hash = ? AND revoked_at_ms IS NULL AND expires_at_ms > ?
                  AND user_id IN (SELECT user_id FROM users WHERE status = 'active')
                """,
                (now_ms, token_hash, now_ms),
            )
            return updated.rowcount == 1
