"""Account-scoped synthetic snapshots. One SQLite view per page or mutation."""
import hashlib
import secrets
import sqlite3
from collections.abc import Callable, Iterator
from contextlib import contextmanager
from uuid import uuid4

from app.auth_errors import InvalidSessionError
from app.persistence.auth_repository import AuthenticatedIdentity, AuthRepository
from app.persistence.database import Database


class InvalidCursor(Exception):
    pass


class SnapshotChanged(Exception):
    def __init__(self, current: str):
        super().__init__()
        self.current = current


class LibraryRepository:
    def __init__(self, database: Database, clock: Callable[[], int]):
        self.database = database
        self.clock = clock

    @contextmanager
    def transaction(
        self, token: str, *, write: bool = False
    ) -> Iterator[tuple[sqlite3.Connection, AuthenticatedIdentity]]:
        with self.database.connect() as conn:
            if not write:
                conn.execute("PRAGMA query_only=ON")
            conn.execute("BEGIN IMMEDIATE" if write else "BEGIN")
            identity = AuthRepository.session_identity(
                conn, hashlib.sha256(token.encode()).digest(), self.clock
            )
            if identity is None:
                raise InvalidSessionError
            yield conn, identity

    @staticmethod
    def current(conn: sqlite3.Connection, user_id: str) -> sqlite3.Row:
        return conn.execute(
            """SELECT s.snapshot_id, COALESCE(s.checked_at_ms, u.library_login_at_ms) AS checked_at_ms
               FROM users u LEFT JOIN library_snapshots s USING(user_id)
               WHERE u.user_id=?""",
            (user_id,),
        ).fetchone()

    def replace(
        self, conn: sqlite3.Connection, user_id: str, games: Iterator[tuple[int, str, str]]
    ) -> str:
        snapshot_id = str(uuid4())
        conn.execute("DELETE FROM library_snapshots WHERE user_id=?", (user_id,))
        conn.execute(
            "INSERT INTO library_snapshots VALUES (?,?,'synthetic',?)",
            (user_id, snapshot_id, self.clock()),
        )
        conn.executemany(
            "INSERT INTO library_entries VALUES (?,?,?,?,?,?)",
            ((user_id, snapshot_id, app_id, name, support, secrets.token_urlsafe(32))
             for app_id, name, support in games),
        )
        return snapshot_id

    @staticmethod
    def entries(
        conn: sqlite3.Connection, user_id: str, snapshot_id: str, cursor: str | None, limit: int
    ) -> tuple[list[sqlite3.Row], str | None]:
        after = 0
        if cursor is not None:
            # Random server-side handles survive restarts. Never accept a client offset.
            row = conn.execute(
                """SELECT app_id FROM library_entries
                   WHERE user_id=? AND snapshot_id=? AND page_token=?""",
                (user_id, snapshot_id, cursor),
            ).fetchone()
            if row is None:
                raise InvalidCursor
            after = row["app_id"]
        rows = conn.execute(
            """SELECT app_id, name, support_status, page_token FROM library_entries
               WHERE user_id=? AND snapshot_id=? AND app_id>? ORDER BY app_id LIMIT ?""",
            (user_id, snapshot_id, after, limit + 1),
        ).fetchall()
        return rows[:limit], rows[limit - 1]["page_token"] if len(rows) > limit else None
