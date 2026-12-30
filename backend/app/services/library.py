"""Mock-only Library. Login seeds missing snapshots, reads never do."""
import logging
import re
from dataclasses import dataclass

from app.persistence.library_repository import InvalidCursor, LibraryRepository, SnapshotChanged
from app.services.synthetic_library import LibraryScenario, SyntheticGame, SyntheticLibraryService

logger = logging.getLogger(__name__)


class InvalidLimit(Exception):
    pass


@dataclass(frozen=True)
class LibraryPage:
    snapshot_id: str | None
    checked_at_ms: int | None
    items: tuple[SyntheticGame, ...] | None
    next_cursor: str | None


class LibraryService:
    def __init__(self, repository: LibraryRepository):
        self.repository = repository

    def after_login(self, token: str) -> None:
        # Authentication has already committed. No retries on this login or on GET.
        try:
            self.materialize(token)
        except Exception:
            logger.error("event=library_materialization_failed")

    def materialize(
        self, token: str, *, scenario: LibraryScenario = LibraryScenario.SMALL,
        replace: bool = False,
    ) -> str:
        with self.repository.transaction(token, write=True) as (conn, identity):
            current = self.repository.current(conn, identity.user_id)
            if not replace and current["snapshot_id"] is not None:
                return current["snapshot_id"]
            fixture = SyntheticLibraryService.for_identity(identity, scenario)
            return self.repository.replace(
                conn, identity.user_id,
                ((g.app_id, g.name, g.support_status) for g in fixture.items),
            )

    def read(
        self, token: str, snapshot_id: str | None, cursor: str | None, limit: str
    ) -> LibraryPage:
        with self.repository.transaction(token) as (conn, identity):
            if not re.fullmatch(r"[1-9][0-9]?|100", limit):
                raise InvalidLimit
            row = self.repository.current(conn, identity.user_id)
            current = row["snapshot_id"]
            if snapshot_id is not None and current is not None and current != snapshot_id:
                raise SnapshotChanged(current)
            if cursor is not None and (not current or not snapshot_id):
                raise InvalidCursor
            checked = row["checked_at_ms"]
            if current is None:
                return LibraryPage(None, checked, None, None)
            rows, following = self.repository.entries(
                conn, identity.user_id, current, cursor, int(limit)
            )
            games = tuple(SyntheticGame(r["app_id"], r["name"], r["support_status"]) for r in rows)
            return LibraryPage(current, checked, games, following)
