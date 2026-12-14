"""Deterministic, explicitly synthetic provider data for the pilot titles."""

from ...catalog import PILOT_CATALOG
from .models import (
    AchievementSchemaResult,
    LibraryResult,
    PlayerAchievementsResult,
    SteamAchievement,
    SteamPlayerAchievement,
    SteamGame,
)

PILOT_GAMES: tuple[SteamGame, ...] = tuple(
    SteamGame(app_id=game.app_id, name=game.name) for game in PILOT_CATALOG
)

# Synthetic identifiers/states exercise mappings; they are not game facts.
_FIXTURE_SCHEMAS = {
    game.app_id: (
        SteamAchievement(
            api_name=f"FIXTURE_{game.app_id}_ACHIEVEMENT",
            name="Sample achievement 1 (synthetic)",
            description=(
                "Synthetic sample data for UI and API testing. "
                "Not a real game achievement or unlock instruction."
            ),
            icon_url=None,
            hidden=False,
            display_order=0,
        ),
    )
    for game in PILOT_GAMES
}
_FIXTURE_PLAYER_STATES = {
    app_id: (SteamPlayerAchievement(api_name=items[0].api_name, unlocked=False),)
    for app_id, items in _FIXTURE_SCHEMAS.items()
}


class MockSteamProvider:
    """Returns stable, synthetic fixture-only data for pilot titles."""

    def get_library(self) -> LibraryResult:
        return LibraryResult(
            data_status="fixture", games=PILOT_GAMES, fixture_only=True
        )

    def get_achievement_schema(self, app_id: int) -> AchievementSchemaResult:
        if app_id not in {game.app_id for game in PILOT_GAMES}:
            return AchievementSchemaResult(
                app_id=app_id,
                data_status="unavailable",
                achievements=(),
                fixture_only=True,
            )
        return AchievementSchemaResult(
            app_id=app_id,
            data_status="fixture",
            achievements=_FIXTURE_SCHEMAS[app_id],
            fixture_only=True,
        )

    def get_player_achievements(self, app_id: int) -> PlayerAchievementsResult:
        if app_id not in {game.app_id for game in PILOT_GAMES}:
            return PlayerAchievementsResult(
                app_id=app_id,
                data_status="unavailable",
                achievements=(),
                fixture_only=True,
            )
        return PlayerAchievementsResult(
            app_id=app_id,
            data_status="fixture",
            achievements=_FIXTURE_PLAYER_STATES[app_id],
            fixture_only=True,
        )
