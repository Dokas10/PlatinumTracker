"""Fixture-backed public game catalog, separate from user library data."""

from dataclasses import dataclass
from typing import Protocol


@dataclass(frozen=True, slots=True)
class CatalogGame:
    app_id: int
    name: str


PILOT_CATALOG: tuple[CatalogGame, ...] = (
    CatalogGame(app_id=620, name="Portal 2"),
    CatalogGame(app_id=413150, name="Stardew Valley"),
    CatalogGame(app_id=1145360, name="Hades"),
    CatalogGame(app_id=105600, name="Terraria"),
)


class GameCatalogRepository(Protocol):
    def list_games(self) -> tuple[CatalogGame, ...]: ...

    def get_game(self, app_id: int) -> CatalogGame | None: ...


class FixtureGameCatalogRepository:
    """Returns the fixed pilot catalog without making provider requests."""

    def list_games(self) -> tuple[CatalogGame, ...]:
        return PILOT_CATALOG

    def get_game(self, app_id: int) -> CatalogGame | None:
        return next((game for game in PILOT_CATALOG if game.app_id == app_id), None)
