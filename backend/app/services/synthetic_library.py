"""D78 mock membership fixtures. No provider, snapshots or verified ownership."""

from dataclasses import dataclass, field
from enum import Enum
from typing import TYPE_CHECKING, Literal

from app.auth_errors import InvalidSessionError
from app.catalog import FixtureGameCatalogRepository
from app.persistence.auth_repository import AuthenticatedIdentity

if TYPE_CHECKING:
    from app.services.auth import AuthService


class LibraryScenario(Enum):
    SMALL = "small"
    EMPTY = "empty"
    LARGE = "large"


@dataclass(frozen=True, slots=True)
class SyntheticGame:
    app_id: int
    name: str
    support_status: Literal["supported", "unsupported"]


@dataclass(frozen=True, slots=True)
class SyntheticLibrary:
    user_id: str
    items: tuple[SyntheticGame, ...]
    data_source: Literal["synthetic"] = field(default="synthetic", init=False)
    data_status: Literal["available"] = field(default="available", init=False)


# Membership is explicit, never inferred from the public support registry.
# The 9_000_000 range is local test data, never a provider lookup key.
_MEMBERSHIP = {
    "fixture-user-001": (620, 1145360, 9000000, 9000001),
    "fixture-user-002": (620, 413150, 105600, 9000000, 9000002),
}


class SyntheticLibraryService:
    def __init__(self, auth: "AuthService"):
        self._auth = auth

    def load(
        self, access_token: str, *, scenario: LibraryScenario = LibraryScenario.SMALL
    ) -> SyntheticLibrary:
        return self.for_identity(self._auth.authenticate(access_token), scenario)

    @classmethod
    def for_identity(
        cls, identity: AuthenticatedIdentity, scenario: LibraryScenario
    ) -> SyntheticLibrary:
        """Only for identities validated by the caller inside its transaction."""
        subject = identity.mock_subject
        if (
            identity.identity_source != "mock"
            or identity.steamid64 is not None
            or subject is None
            or subject not in _MEMBERSHIP
        ):
            raise InvalidSessionError

        ids = _MEMBERSHIP[subject]
        if scenario is LibraryScenario.EMPTY:
            ids = ()
        elif scenario is LibraryScenario.LARGE:
            ids += tuple(range(9000100, 9000612))
        elif scenario is not LibraryScenario.SMALL:
            raise ValueError("Unknown synthetic library scenario")

        catalog = FixtureGameCatalogRepository()
        return SyntheticLibrary(identity.user_id, tuple(cls._game(catalog, app_id) for app_id in ids))

    @staticmethod
    def _game(catalog: FixtureGameCatalogRepository, app_id: int) -> SyntheticGame:
        game = catalog.get_game(app_id)
        if game is not None:
            return SyntheticGame(app_id, game.name, "supported")
        return SyntheticGame(app_id, f"Synthetic Game {app_id}", "unsupported")
