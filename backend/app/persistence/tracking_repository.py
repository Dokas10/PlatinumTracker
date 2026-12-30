"""Account-scoped Tracking. The authenticated transaction owns the complete mutation."""
import hashlib
import json
import sqlite3
from collections.abc import Iterator
from contextlib import contextmanager
from dataclasses import dataclass

from app.auth_errors import InvalidSessionError
from app.catalog import FixtureGameCatalogRepository
from app.persistence.library_repository import LibraryRepository


class TrackingConflict(Exception):
    """Domain reason only, without account or session data."""


@dataclass(frozen=True)
class Membership:
    app_id: int
    state: str
    added_at_ms: int
    supported: bool


@dataclass(frozen=True)
class TrackingList:
    version: str
    items: tuple[Membership, ...]  # tuple index is the global position


class TrackingRepository:
    def __init__(self, library: LibraryRepository):
        self.library = library
        self.catalog = FixtureGameCatalogRepository()

    @contextmanager
    def _transaction(self, *, token: str, write: bool) -> Iterator["TrackingTransaction"]:
        with self.library.transaction(token, write=write) as (conn, account):
            if account.identity_source != "mock" or account.steamid64 is not None:
                raise InvalidSessionError
            snapshot = self.library.current(conn, account.user_id)["snapshot_id"]
            yield TrackingTransaction(conn, account.user_id, snapshot, self.catalog)

    def read(self, token: str) -> TrackingList:
        with self._transaction(token=token, write=False) as tx:
            return tx.read()

    @contextmanager
    def edit(self, token: str, version: str) -> Iterator[tuple["TrackingTransaction", TrackingList]]:
        # BEGIN IMMEDIATE precedes session validation, eligibility and the capacity check.
        with self._transaction(token=token, write=True) as tx:
            current = tx.read()
            if current.version != version:
                raise TrackingConflict("tracking_version_conflict")
            yield tx, current


@dataclass(frozen=True)
class TrackingTransaction:
    conn: sqlite3.Connection
    owner: str
    snapshot: str | None
    catalog: FixtureGameCatalogRepository

    def read(self) -> TrackingList:
        row = self.conn.execute(
            "SELECT revision FROM tracking_versions WHERE user_id=?", (self.owner,)
        ).fetchone()
        rows = self.conn.execute(
            "SELECT app_id, state, added_at_ms FROM tracked_games WHERE user_id=? ORDER BY position",
            (self.owner,),
        )
        items = tuple(Membership(app, state, added, self.catalog.get_game(app) is not None)
                      for app, state, added in rows)
        binding = (self.owner, row[0] if row else 0, self.snapshot,
                   [(item.app_id, item.supported) for item in items])
        version = hashlib.sha256(json.dumps(binding).encode()).hexdigest()
        return TrackingList(version, items)

    def require_eligible(self, app_id: int) -> None:
        # D79–D85 persist only complete, available snapshots. Never use a client page.
        if self.snapshot is None:
            raise TrackingConflict("library_unavailable")
        owned = self.conn.execute(
            """SELECT 1 FROM library_entries
               WHERE user_id=? AND snapshot_id=? AND app_id=? AND support_status='supported'""",
            (self.owner, self.snapshot, app_id),
        ).fetchone()
        if not owned or self.catalog.get_game(app_id) is None:
            raise TrackingConflict("ineligible_game")

    def advance(self) -> None:
        self.conn.execute(
            """INSERT INTO tracking_versions(user_id, revision) VALUES (?,1)
               ON CONFLICT(user_id) DO UPDATE SET revision=revision+1""", (self.owner,)
        )

    def add(self, app_id: int, position: int, now: int) -> None:
        self.conn.execute(
            """INSERT INTO tracked_games(user_id, app_id, state, position, added_at_ms)
               VALUES (?,?,'active',?,?)""", (self.owner, app_id, position, now)
        )

    def set_state(self, app_id: int, state: str) -> None:
        self.conn.execute(
            "UPDATE tracked_games SET state=? WHERE user_id=? AND app_id=?",
            (state, self.owner, app_id),
        )

    def remove(self, app_id: int) -> None:
        self.conn.execute(
            "DELETE FROM tracked_games WHERE user_id=? AND app_id=?", (self.owner, app_id)
        )

    def order(self, ids: tuple[int, ...]) -> None:
        # Move above the old range first to avoid transient unique-position collisions.
        self.conn.execute(
            "UPDATE tracked_games SET position=position+? WHERE user_id=?",
            (len(ids) + 1, self.owner),
        )
        self.conn.executemany(
            "UPDATE tracked_games SET position=? WHERE user_id=? AND app_id=?",
            ((index, self.owner, app) for index, app in enumerate(ids)),
        )
